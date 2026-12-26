import java.nio.ByteBuffer;
import java.nio.IntBuffer;

import org.lwjgl.opengl.GL33C;

/**
 * Draws a {@link FarRing} with OpenGL: the program, its vertices and the copy of the ring in the memory of the GPU. It
 * belongs to a {@link GlBackend}, whose context has to be current for every call, whose palette and textures the program
 * reads, and which turns on blending and makes the first vertex of a triangle the one that flat varyings come from.
 *
 * <p>The corners of the triangles land on exactly the pixels that {@code SceneGraph.method282} and {@code Model.render}
 * would give them, because the vertex shader does the same calculation with the same integers. Faces that the software
 * leaves out for looking away are left out too, and a depth buffer takes the place of its painter's order. Only faces that
 * reach closer to the camera than {@value #NEAR} units differ: the software leaves out the whole tile there, and OpenGL
 * cuts it off.</p>
 *
 * <p>Only the chunks that a {@link FarRingView} picks are drawn. Transparent triangles come after all opaque ones, so that
 * they mix with whatever is behind them. They do not hide anything, not even each other, and are not sorted: where several
 * lie behind each other they mix in the order of the ring.</p>
 *
 * <p>The ground is drawn everywhere, also under the scene, whose own ground covers it. An object is only drawn if the scene
 * drew none of the tiles it stands on, because the scene knows better what stands there, such as a door that is open.</p>
 *
 * <p>The ring ends at exactly {@link GpuCamera#ringDistance} tiles to each side of the camera. Its last tiles fade into the
 * sky colour, which the framebuffer has to be cleared to.</p>
 */
final class GlFarRing {

    /** The attribute that the recorded triangles do not have. */
    private static final int PLACE = 6;
    private static final int FOOTPRINT = 7;
    /** The room behind the last vertex that the attributes for the values of the next two vertices reach into. */
    private static final int PADDING = 2 * FarRing.VERTEX_BYTES;

    /** The client draws nothing that is closer than this. */
    static final int NEAR = 50;
    /**
     * The fog does not start closer than this many tiles. The scene draws the tiles up to 25 away from the camera's own, so
     * from anywhere on that one it ends within 26, and its triangles have no fog that could go on from there.
     */
    static final int CLOSEST_FOG = 26;

    private static final long NO_RING = 0;
    /** For a frame whose scene drew nothing. */
    private static final int[] NO_TILES = new int[4 * GpuCamera.DRAWN_SIDE * GpuCamera.DRAWN_SIDE];

    /**
     * The turns and the projection are those of {@code SceneGraph.method282}, in integers, so they round as it does. The
     * camera is taken off before anything else, which leaves small numbers.
     *
     * <p>The client's integers have no room for points more than 32,767 units away, 256 tiles, and turn those that are
     * ahead of the camera into points behind it. A ring reaches further, so {@code turn} adds up the high and the low
     * bits of the products apart. The sum is the client's own wherever the client has one.</p>
     *
     * <p>A corner that is too close to be drawn has no pixel in software. It is projected without rounding, because OpenGL
     * only needs it to find where the triangle crosses the near plane. The depth becomes {@code w}, which OpenGL divides by.
     * {@code covered} is the place in the view times the depth, and the depth, so that their quotient is right everywhere
     * on the triangle. {@code cutOff} is what the pixel of a corner lost to the rounding.</p>
     *
     * <p>The client paints a decoration after its wall if the camera is on the side it looks to, so it shows even if it lies
     * a little inside of the wall. {@code inFront} gives it the depth of a plane right in front of the wall, on the same line
     * of sight, so its pixels stay where they are, and whatever stands in front of that plane still hides it. Where the wall
     * is seen from the side the plane comes close to the camera, so the depth changes by {@code FURTHEST_FORWARD} or eight
     * times the distance at most, which hides the decoration only at less than about 7 degrees. From behind, the wall hides
     * it.</p>
     *
     * <p>{@code drawnByScene} counts the drawn tiles under an object, because the client draws an object of several tiles as
     * soon as one of them is drawn. The client never loads objects whose first tile is on the outermost row of its scene,
     * nor any that reach past the edge, although it draws the tiles there. Those are up to the ring.</p>
     */
    private static final String VERTEX_SHADER = GlBackend.PASS_FACE
            + "const int NEAR = " + NEAR + ";\n"
            + "const int LOGICAL_PLANE_SHIFT = " + FarRing.LOGICAL_PLANE_SHIFT + ";\n"
            + "const int PLANE_MASK = " + FarRing.PLANE_MASK + ";\n"
            + "const ivec2 LOOKS_SHIFT = ivec2(" + FarRing.LOOKS_X_SHIFT + ", " + FarRing.LOOKS_Y_SHIFT + ");\n"
            + "const int FORWARD_SHIFT = " + FarRing.FORWARD_SHIFT + ";\n"
            + "const int FORWARD_MASK = " + FarRing.FORWARD_MASK + ";\n"
            + "const int SCENERY_BIT = " + FarRing.SCENERY_BIT + ";\n"
            + "const int ARRAY_PLANE_SHIFT = " + FarRing.ARRAY_PLANE_SHIFT + ";\n"
            + "const int SCENE_SIDE = " + SceneGraph.ADMITTED_SIDE + ";\n"
            + "const int DRAWN_SIDE = " + GpuCamera.DRAWN_SIDE + ";\n"
            + "const int ON_FALL_BIT = " + FarRing.ON_FALL_BIT + ";\n"
            + GlWater.LOOKS
            + "layout(location = " + FOOTPRINT + ") in ivec4 footprint;\n"
            + "layout(location = " + GlBackend.POSITION + ") in ivec3 position;\n"
            + "layout(location = " + PLACE + ") in vec2 placeInTexture;\n"
            + """
            const float FURTHEST_FORWARD = 96.0;

            // Like the position: the world x, the height and the world y.
            uniform ivec3 camera;
            // The sine and the cosine of the angle, times 65,536.
            uniform ivec2 yaw;
            uniform ivec2 pitch;
            // The x and y of the projection's centre, and its scale.
            uniform ivec3 projection;
            uniform float farPlane;
            uniform int renderPlane;
            // The world tile in the south west corner of the scene.
            uniform ivec2 scene;
            // GpuCamera.drawnTiles, with y across and x going up through all planes.
            uniform isampler2D drawnTiles;
            uniform bool detailedWater;

            bool leftOut;

            centroid out vec3 covered;
            // How many tiles east and north of the camera.
            centroid out vec2 tilesAway;
            // How many units below the camera.
            centroid out float below;
            out vec2 texel;
            noperspective out vec2 cutOff;

            // first * p + second * q >> 16
            int turn(int first, int p, int second, int q) {
                return (first >> 8) * p + (second >> 8) * q + ((first & 255) * p + (second & 255) * q >> 8) >> 8;
            }

            // How many times further away a decoration is than the depth it gets, and 1 for everything else.
            float inFront(float w, ivec3 away) {
                float forward = float(int(face) >> FORWARD_SHIFT & FORWARD_MASK);
                // The two bits of each as a number from -1 to 1.
                vec2 looks = vec2(ivec2(int(face)) << 30 - LOOKS_SHIFT >> 30);
                float before = -dot(looks, vec2(away.xz));
                if (forward == 0.0 || before <= 0.0 || w <= float(NEAR)) return 1.0;
                float most = max(FURTHEST_FORWARD, 8.0 * forward);
                return w / max(w - min(w * forward * length(looks) / before, most), float(NEAR));
            }

            int drawnBefore(int plane, int x, int y) {
                return texelFetch(drawnTiles, ivec2(y, plane * DRAWN_SIDE + x), 0).r;
            }

            bool drawnByScene() {
                if ((int(face) & SCENERY_BIT) == 0) return false;
                ivec2 first = footprint.xy - scene;
                ivec2 last = footprint.zw - scene;
                if (any(lessThan(first, ivec2(1))) || any(greaterThan(first, ivec2(SCENE_SIDE - 2)))
                        || any(greaterThan(last, ivec2(SCENE_SIDE - 1)))) return false;
                int plane = int(face) >> ARRAY_PLANE_SHIFT & PLANE_MASK;
                return drawnBefore(plane, last.x + 1, last.y + 1) - drawnBefore(plane, first.x, last.y + 1)
                        - drawnBefore(plane, last.x + 1, first.y) + drawnBefore(plane, first.x, first.y) != 0;
            }

            // Goes by the same rules as GpuRenderer. The corners of a tile all have one hue, so each finds the same. The
            // highest bit of the face is FarRing.DROPS_BIT.
            void findWater() {
                bool scenery = (int(face) & SCENERY_BIT) != 0;
                if (kind == TEXTURE) {
                    leftOut = scenery && layer == DROPS_TEXTURE && int(face) < 0 && (int(face) & ON_FALL_BIT) != 0;
                    int look = !scenery ? (layer == SEA || layer == SWAMP ? layer : 0)
                            : layer == SEA ? BASIN : layer == DRIFTING_TEXTURE ? SEA
                            : layer == DROPS_TEXTURE && int(face) < 0 ? SPRAY : 0;
                    if (look == 0) return;
                    layer = look;
                } else if (kind == GOURAUD && !scenery && hue == FALL_HUE) {
                    layer = FALL;
                    lightness = 127.0 - min(127.0, floor(lightness * 128.0 / FALL_LIGHTNESS));
                    range = vec2(0.0, 127.0);
                } else return;
                kind = WATER;
            }

            void main() {
                passFace();
                leftOut = false;
                if (detailedWater) findWater();
                texel = placeInTexture;
                ivec3 away = position - camera;
                tilesAway = vec2(away.xz) / 128.0;
                below = float(away.y);
                int level = turn(away.z, yaw.y, away.x, -yaw.x);
                ivec2 seen = ivec2(turn(away.z, yaw.x, away.x, yaw.y), turn(away.y, pitch.y, level, -pitch.x));
                int depth = turn(away.y, pitch.x, level, pitch.y);
                float w = float(depth);
                vec2 pixel = vec2(projection.xy) * w + vec2(seen) * float(projection.z);
                cutOff = vec2(0.0);
                if (depth >= NEAR) {
                    // The client's division cuts off towards 0.
                    ivec2 whole = abs(seen) * projection.z / depth;
                    pixel = vec2(projection.xy + sign(seen) * whole) * w;
                    cutOff = vec2(sign(seen) * (abs(seen) * projection.z - whole * depth)) / w;
                }
                covered = vec3(pixel + OFFSET * w, w);
                float near = float(NEAR);
                gl_Position = vec4(2.0 * covered.xy / size - w,
                        ((farPlane + near) * w - 2.0 * farPlane * near * inFront(w, away)) / (farPlane - near), w);
                // Behind the far plane, as all three corners of the triangle are then.
                if ((int(face) >> LOGICAL_PLANE_SHIFT & PLANE_MASK) > renderPlane || leftOut || drawnByScene())
                    gl_Position = vec4(0.0, 0.0, 2.0, 1.0);
            }
            """;

    /**
     * The software looks for the texel at the point (x, y), while the pixel's centre lies at (x + 63/64, y) of its
     * picture. It finds it on the plane of the face, which knows nothing of the pixels its corners were rounded to, so what
     * was cut off there is taken off here. On a face that leads away u and v do not change evenly over the screen, but u, v
     * and 1 divided by the depth do, so those are moved to that point.
     *
     * <p>The distance for the fog and for the end of the ring is the larger one of the ways along the two axes, so both are
     * squares, like the scene.</p>
     */
    private static final String FRAGMENT_SHADER = GlBackend.PAINT + GlWater.SHADER
            + """

            const float TO_POINT = -63.0 / 64.0;
            // Less than 1 divided by any depth that is drawn.
            const float FURTHEST = 1.0 / 1048576.0;

            // How many tiles away the fog starts, and where it is complete and the ring ends.
            uniform vec2 fog;
            uniform vec3 sky;

            centroid in vec3 covered;
            centroid in vec2 tilesAway;
            centroid in float below;
            in vec2 texel;
            noperspective in vec2 cutOff;

            void main() {
                vec2 shift = shiftTo(covered.xy / covered.z);
                vec2 way = shift + vec2(TO_POINT, 0.0) - cutOff;
                vec3 here = vec3(texel, 1.0) * gl_FragCoord.w;
                vec3 there = here + dFdx(here) / dFdx(gl_FragCoord.x) * way.x
                        + dFdy(here) / dFdy(gl_FragCoord.y) * way.y;
                vec2 place = there.xy / max(there.z, FURTHEST);
                paint(shift, place);
                // Not inside the if, as the language defines these only for all pixels alike.
                vec3 spot = vec3(tilesAway.x * 128.0, below, tilesAway.y * 128.0);
                vec3 upright = cross(dFdx(spot), dFdy(spot));
                vec3 nextRight = there + dFdx(here);
                vec3 nextDown = there + dFdy(here);
                if (kind == WATER) {
                    float shade = clamp(lightness, range.x, range.y);
                    vec2 right = nextRight.xy / max(nextRight.z, FURTHEST) - place;
                    vec2 down = nextDown.xy / max(nextDown.z, FURTHEST) - place;
                    pixel = vec4(layer == SPRAY ? spray(place, right, down)
                            : layer == BASIN ? basin(place, right, down, shade)
                            : water(gl_FragCoord.xy - 0.5 + shift, surfaceAt(spot, upright), shade), 1.0);
                }
                float tiles = max(abs(tilesAway.x), abs(tilesAway.y));
                if (tiles > fog.y) discard;
                if (tiles > fog.x) pixel.rgb = mix(pixel.rgb, sky, (tiles - fog.x) / (fog.y - fog.x));
            }
            """;

    private final int program;
    private final int vertexArray;
    private final int buffer;
    /** Where the uniforms of the same names are. */
    private final int size;
    private final int multisampled;
    private final int removeBanding;
    private final int cameraPosition;
    private final int yaw;
    private final int pitch;
    private final int projection;
    private final int farPlane;
    private final int renderPlane;
    private final int scene;
    private final int fog;
    private final int sky;
    private final int detailedWater;
    private final GlWater.Program water;

    /** The {@link FarRing#generation()} of the ring in the buffer, or {@link #NO_RING}. */
    private long generation = NO_RING;
    /** What is seen of that ring, or null without one. */
    private FarRingView view;

    /**
     * Makes everything but the copy of a ring in the current context. Leaves its own program, vertex array and buffer in
     * use.
     *
     * @throws IllegalStateException when the driver refuses the shaders, with a readable reason.
     */
    GlFarRing() {
        program = GlBackend.program(VERTEX_SHADER, FRAGMENT_SHADER);
        GL33C.glUseProgram(program);
        GlBackend.setSamplers(program);
        size = GL33C.glGetUniformLocation(program, "size");
        multisampled = GL33C.glGetUniformLocation(program, "multisampled");
        removeBanding = GL33C.glGetUniformLocation(program, "removeBanding");
        cameraPosition = GL33C.glGetUniformLocation(program, "camera");
        yaw = GL33C.glGetUniformLocation(program, "yaw");
        pitch = GL33C.glGetUniformLocation(program, "pitch");
        projection = GL33C.glGetUniformLocation(program, "projection");
        farPlane = GL33C.glGetUniformLocation(program, "farPlane");
        renderPlane = GL33C.glGetUniformLocation(program, "renderPlane");
        scene = GL33C.glGetUniformLocation(program, "scene");
        fog = GL33C.glGetUniformLocation(program, "fog");
        sky = GL33C.glGetUniformLocation(program, "sky");
        detailedWater = GL33C.glGetUniformLocation(program, "detailedWater");
        water = new GlWater.Program(program);
        GL33C.glUniform1i(GL33C.glGetUniformLocation(program, "drawnTiles"), GlBackend.DRAWN_TILES_UNIT);
        makeDrawnTiles();
        vertexArray = GL33C.glGenVertexArrays();
        buffer = GL33C.glGenBuffers();
        makeVertices();
        // The later one of two faces in the same place wins, as in software.
        GL33C.glDepthFunc(GL33C.GL_LEQUAL);
        // The front of a face is where frontFacing says so in the client's pixels. Those are OpenGL's too, because nothing
        // is flipped, and there it calls the corners of such a face clockwise.
        GL33C.glFrontFace(GL33C.GL_CW);
        GL33C.glCullFace(GL33C.GL_BACK);
    }

    /** Makes the texture for {@link GpuCamera#drawnTiles} and leaves it bound to its unit. */
    private static void makeDrawnTiles() {
        GL33C.glActiveTexture(GL33C.GL_TEXTURE0 + GlBackend.DRAWN_TILES_UNIT);
        GL33C.glBindTexture(GL33C.GL_TEXTURE_2D, GL33C.glGenTextures());
        GL33C.glTexParameteri(GL33C.GL_TEXTURE_2D, GL33C.GL_TEXTURE_MIN_FILTER, GL33C.GL_NEAREST);
        GL33C.glTexParameteri(GL33C.GL_TEXTURE_2D, GL33C.GL_TEXTURE_MAG_FILTER, GL33C.GL_NEAREST);
        GL33C.glTexImage2D(GL33C.GL_TEXTURE_2D, 0, GL33C.GL_R32I, GpuCamera.DRAWN_SIDE, 4 * GpuCamera.DRAWN_SIDE, 0,
                GL33C.GL_RED_INTEGER, GL33C.GL_INT, (IntBuffer) null);
    }

    /**
     * Describes the vertices of a {@link FarRing} to the vertex array.
     */
    private void makeVertices() {
        GL33C.glBindVertexArray(vertexArray);
        GL33C.glBindBuffer(GL33C.GL_ARRAY_BUFFER, buffer);
        int stride = FarRing.VERTEX_BYTES;
        GL33C.glVertexAttribIPointer(GlBackend.POSITION, 3, GL33C.GL_INT, stride, FarRing.POSITION_OFFSET);
        GL33C.glVertexAttribPointer(GlBackend.VALUE, 1, GL33C.GL_FLOAT, false, stride, FarRing.VALUE_OFFSET);
        GL33C.glVertexAttribIPointer(GlBackend.DATA, 1, GL33C.GL_INT, stride, FarRing.DATA_OFFSET);
        GL33C.glVertexAttribIPointer(GlBackend.FACE, 1, GL33C.GL_UNSIGNED_INT, stride, FarRing.FACE_OFFSET);
        GL33C.glVertexAttribPointer(GlBackend.SECOND_VALUE, 1, GL33C.GL_FLOAT, false, stride,
                FarRing.VALUE_OFFSET + stride);
        GL33C.glVertexAttribPointer(GlBackend.THIRD_VALUE, 1, GL33C.GL_FLOAT, false, stride,
                FarRing.VALUE_OFFSET + 2 * stride);
        GL33C.glVertexAttribPointer(PLACE, 2, GL33C.GL_FLOAT, false, stride, FarRing.TEXEL_OFFSET);
        GL33C.glVertexAttribIPointer(FOOTPRINT, 4, GL33C.GL_SHORT, stride, FarRing.FOOTPRINT_OFFSET);
        for (int attribute : new int[] {GlBackend.POSITION, GlBackend.VALUE, GlBackend.DATA, GlBackend.FACE,
                GlBackend.SECOND_VALUE, GlBackend.THIRD_VALUE, PLACE, FOOTPRINT})
            GL33C.glEnableVertexAttribArray(attribute);
    }

    /**
     * Copies the ring into the memory of the GPU, unless it is the one that is there already. Changes which buffer is
     * bound.
     *
     * @param ring the ring to draw from now on, or null to free the memory.
     * @throws IllegalStateException when OpenGL reports an error, such as a lack of memory.
     */
    void upload(FarRing ring) {
        long wanted = ring == null ? NO_RING : ring.generation();
        if (wanted == generation) return;
        generation = NO_RING;
        view = null;
        int count = ring == null ? 0 : ring.triangles();
        GL33C.glBindBuffer(GL33C.GL_ARRAY_BUFFER, buffer);
        GL33C.glBufferData(GL33C.GL_ARRAY_BUFFER, count == 0 ? 0 : 3L * count * FarRing.VERTEX_BYTES + PADDING,
                GL33C.GL_STATIC_DRAW);
        if (count > 0 && !copy(ring.vertices())) GL33C.glBufferSubData(GL33C.GL_ARRAY_BUFFER, 0, ring.vertices());
        GlTarget.checkError("Uploading " + count + " triangles around the scene");
        generation = wanted;
        view = ring == null ? null : new FarRingView(ring.chunks());
    }

    /**
     * Writes the vertices straight into the memory of the buffer. For a million triangles NVIDIA's driver needs 24 ms this
     * way and 195 ms with {@code glBufferSubData}.
     *
     * @return false if the driver gives no access to that memory, or took it away meanwhile and the content is lost.
     */
    private static boolean copy(ByteBuffer vertices) {
        ByteBuffer memory = GL33C.glMapBufferRange(GL33C.GL_ARRAY_BUFFER, 0, vertices.remaining(),
                GL33C.GL_MAP_WRITE_BIT | GL33C.GL_MAP_INVALIDATE_BUFFER_BIT);
        if (memory == null) return false;
        memory.put(vertices);
        return GL33C.glUnmapBuffer(GL33C.GL_ARRAY_BUFFER);
    }

    /**
     * Draws what the camera sees of the ring of the last {@link #upload} into the framebuffer that is bound, whose depth
     * buffer has to be clear. The textures of the chunks it draws count as used. Leaves its own program and vertex array in
     * use, and the depth test and the culling off.
     *
     * @param shores the shores that are uploaded, or null to draw water with its texture.
     * @param multisampled whether that framebuffer has several samples for each pixel.
     * @param centreX the x of the projection's centre, and the same for {@code centreY}.
     */
    void draw(GpuCamera camera, ShoreMap shores, int width, int height, boolean multisampled, boolean removeBanding,
            int centreX, int centreY, int projectionScale) {
        view.look(camera, width, height, centreX, centreY, projectionScale);
        for (long left = view.textures(); left != 0; left &= left - 1)
            GpuRenderer.textureUsed(Long.numberOfTrailingZeros(left));
        GL33C.glUseProgram(program);
        GL33C.glBindVertexArray(vertexArray);
        GL33C.glUniform2f(size, width, height);
        GL33C.glUniform1i(this.multisampled, multisampled ? GL33C.GL_TRUE : GL33C.GL_FALSE);
        GL33C.glUniform1i(this.removeBanding, removeBanding ? GL33C.GL_TRUE : GL33C.GL_FALSE);
        GL33C.glUniform3i(cameraPosition, camera.baseX * 128 + camera.x, camera.height, camera.baseY * 128 + camera.y);
        GL33C.glUniform2i(yaw, ThreeDimensionalCanvas.sineTable[camera.yaw],
                ThreeDimensionalCanvas.cosineTable[camera.yaw]);
        GL33C.glUniform2i(pitch, ThreeDimensionalCanvas.sineTable[camera.pitch],
                ThreeDimensionalCanvas.cosineTable[camera.pitch]);
        GL33C.glUniform3i(projection, centreX, centreY, projectionScale);
        GL33C.glUniform1f(farPlane, furthest(camera.ringDistance));
        GL33C.glUniform1i(renderPlane, camera.renderPlane);
        GL33C.glUniform2i(scene, camera.baseX, camera.baseY);
        GL33C.glUniform2f(fog, fogStart(camera.ringDistance, camera.fogDepth), camera.ringDistance);
        GL33C.glUniform3f(sky, (camera.skyColour >> 16 & 255) / 255f, (camera.skyColour >> 8 & 255) / 255f,
                (camera.skyColour & 255) / 255f);
        GL33C.glUniform1i(detailedWater, shores == null ? GL33C.GL_FALSE : GL33C.GL_TRUE);
        if (shores != null) water.set(camera, shores, centreX, centreY, projectionScale);
        GL33C.glActiveTexture(GL33C.GL_TEXTURE0 + GlBackend.DRAWN_TILES_UNIT);
        GL33C.glTexSubImage2D(GL33C.GL_TEXTURE_2D, 0, 0, 0, GpuCamera.DRAWN_SIDE, 4 * GpuCamera.DRAWN_SIDE,
                GL33C.GL_RED_INTEGER, GL33C.GL_INT, camera.drawnTiles == null ? NO_TILES : camera.drawnTiles);
        GL33C.glEnable(GL33C.GL_DEPTH_TEST);
        GL33C.glEnable(GL33C.GL_CULL_FACE);
        draw(view.opaque());
        GL33C.glDepthMask(false);
        draw(view.transparent());
        GL33C.glDepthMask(true);
        GL33C.glDisable(GL33C.GL_CULL_FACE);
        GL33C.glDisable(GL33C.GL_DEPTH_TEST);
    }

    private static void draw(FarRingView.Ranges ranges) {
        GL33C.glMultiDrawArrays(GL33C.GL_TRIANGLES, ranges.first(), ranges.count());
    }

    /** How many tiles away the fog starts. Without fog that is where the ring ends. */
    private static int fogStart(int ringDistance, int fogDepth) {
        return Math.min(ringDistance, Math.max(CLOSEST_FOG, ringDistance - fogDepth));
    }

    /**
     * The depth of the far plane, for a ring that reaches this many tiles from the camera to each side: the way to the
     * corner of that square, with a chunk to spare for what stands across its edge and for the height of the camera.
     */
    private static float furthest(int tiles) {
        return (float) ((tiles + FarRing.CHUNK_TILES) * 128 * Math.sqrt(2));
    }
}
