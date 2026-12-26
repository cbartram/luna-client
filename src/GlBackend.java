import java.nio.ByteBuffer;
import java.nio.FloatBuffer;

import org.lwjgl.opengl.GL33C;

/**
 * Draws the recorded triangles with OpenGL so that they cover the pixels and have the colours the fillers in
 * {@link ThreeDimensionalCanvas} would give them. It draws on the thread that created it, in a context of its own.
 *
 * <p>OpenGL draws the recorded triangles in the order they are in the buffer, which is the painter's order of the
 * software renderer, without a depth test and without culling. The world around the scene comes before them, so they
 * always cover it. {@link GlFarRing} draws that one, with a depth test and a camera.</p>
 *
 * <p>With anti aliasing the edges of triangles are smooth, because OpenGL tests several points of a pixel for being
 * inside. The colour is still worked out once for each pixel, so holes inside of a texture keep hard edges. NVIDIA's
 * driver works it out in four places of each pixel when there are 16 samples, which makes holes a little softer.</p>
 *
 * <p>The software has 128 steps of lightness for a colour and eight for a texture, which show as bands on large faces.
 * Without banding a pixel gets a colour between two of those steps. Where a face is in one shade that is the colour of
 * the step itself, apart from textures, whose eight steps are the middle of the shades they stand for.</p>
 */
final class GlBackend implements GpuBackend {

    /** The attributes. Those of {@link GlFarRing} have the same numbers for the same content. */
    static final int POSITION = 0;
    static final int VALUE = 1;
    static final int DATA = 2;
    static final int FACE = 3;
    static final int SECOND_VALUE = 4;
    static final int THIRD_VALUE = 5;
    /** The room behind the last vertex that {@link #SECOND_VALUE} and {@link #THIRD_VALUE} reach into. */
    private static final int PADDING = 2 * GpuTriangleStream.VERTEX_BYTES;

    private static final int PALETTE_SIDE = 256;

    /** The texture units, which are also what the shaders' samplers are set to. */
    private static final int PALETTE_UNIT = 0;
    private static final int TEXTURE_UNIT = 1;
    private static final int BASIS_UNIT = 2;
    /** For {@link GlFarRing} alone. */
    static final int DRAWN_TILES_UNIT = 3;

    private static final String HEADER = "#version 330 core\n"
            + "const int GOURAUD = " + GpuTriangleStream.GOURAUD + ";\n"
            + "const int TEXTURE = " + GpuTriangleStream.TEXTURE + ";\n"
            + "const int WATER = " + GlWater.WATER + ";\n";

    /**
     * How every vertex shader starts. {@code passFace()} hands on all that a vertex has besides its place, for the
     * fragment shader that starts with {@link #PAINT}.
     *
     * <p>The software fills a pixel (x, y) when the point (x + 1, y) is inside the triangle, and OpenGL when the pixel's
     * centre is. OFFSET moves the corners so that the centre lies where the software looks. x stays 1/64 short of it,
     * because a point exactly on an edge belongs to the triangle on its left in software and on its right in OpenGL.</p>
     *
     * <p>With anti aliasing {@code range} holds the lowest and the highest lightness of the corners, and otherwise
     * everything a lightness can be. Only the first corner of a triangle finds the values of the other two in
     * {@code secondValue} and {@code thirdValue}, and the flat varyings come from that one.</p>
     */
    static final String PASS_FACE = HEADER
            + "const int KIND_MASK = " + GpuTriangleStream.KIND_MASK + ";\n"
            + "const int TRANSPARENCY_SHIFT = " + GpuTriangleStream.TRANSPARENCY_SHIFT + ";\n"
            + "const int TRANSPARENCY_MASK = " + GpuTriangleStream.TRANSPARENCY_MASK + ";\n"
            + "layout(location = " + VALUE + ") in float value;\n"
            + "layout(location = " + DATA + ") in int data;\n"
            + "layout(location = " + FACE + ") in uint face;\n"
            + "layout(location = " + SECOND_VALUE + ") in float secondValue;\n"
            + "layout(location = " + THIRD_VALUE + ") in float thirdValue;\n"
            + """
            const vec2 OFFSET = vec2(-31.0 / 64.0, 1.0 / 2.0);

            uniform vec2 size;
            uniform bool multisampled;

            // Changes evenly over the screen, as in software, however far away the corners are. Of a textured face this is
            // the shade, which grows as the face gets darker.
            noperspective out float lightness;
            flat out vec2 range;
            flat out int hue;
            flat out vec4 colour;
            flat out int kind;
            flat out int layer;

            void passFace() {
                kind = int(face) & KIND_MASK;
                int transparency = int(face) >> TRANSPARENCY_SHIFT & TRANSPARENCY_MASK;
                colour.rgb = vec3(data >> 16 & 255, data >> 8 & 255, data & 255) / 255.0;
                colour.a = float(256 - transparency) / 256.0;
                layer = data;
                hue = kind == GOURAUD ? int(value) >> 7 : 0;
                lightness = value - float(hue << 7);
                vec2 corners = vec2(min(value, min(secondValue, thirdValue)), max(value, max(secondValue, thirdValue)));
                range = multisampled ? clamp(corners - float(hue << 7), 0.0, 127.0) : vec2(0.0, 127.0);
            }
            """;

    /** The recorded triangles are projected already. */
    private static final String VERTEX_SHADER = PASS_FACE
            + "const int BASIS_SHIFT = " + GpuTriangleStream.BASIS_SHIFT + ";\n"
            + "layout(location = " + POSITION + ") in vec2 position;\n"
            + """

            // The place in the view, taken inside of the part of the pixel that the triangle covers.
            centroid out vec2 covered;
            flat out int basis;

            void main() {
                passFace();
                basis = int(face >> BASIS_SHIFT);
                covered = position + OFFSET;
                gl_Position = vec4(2.0 * (position + OFFSET) / size - 1.0, 0.0, 1.0);
            }
            """;

    /**
     * How every fragment shader starts. {@code paint} gives the pixel its colour, which follows from the kind of the face,
     * its lightness here and, if it has a texture, the place in that.
     *
     * <p>The top nine bits of a palette index are its hue and saturation, and the other seven its lightness. The client
     * lights a face by changing only the lightness of its corners, so only that is interpolated. A number that small
     * also keeps more digits than the whole index would: close to 65,535 a float has steps of 1/256.</p>
     *
     * <p>The pixel's centre lies at x + 63/64 of the software's picture, while the software gives the pixel the value of
     * a point between x and x + 1, depending on where the row enters the triangle. The shader takes the value in the
     * middle of those.</p>
     *
     * <p>In a texture u stops at the edges and v starts over. The shade picks one of eight levels, with the software's own
     * integer maths.</p>
     *
     * <p>With anti aliasing a triangle also gets pixels whose centre lies outside of it. There everything is taken where
     * the triangle covers the pixel instead, or a texture would show its opposite edge, and the lightness stays between
     * those of the corners. {@code shiftTo} says how far that is from the centre. A pixel that is covered as a whole looks
     * the same as without anti aliasing, as long as the driver works out only one colour for it.</p>
     *
     * <p>Without banding the lightness keeps its fraction. A Gouraud shaded pixel mixes the two palette entries around
     * it, so the colours still follow the palette and with it the brightness setting. A textured one is darkened by the
     * line through the middles of the software's eight levels. Which pixels are holes does not change.</p>
     */
    static final String PAINT = HEADER
            + "const int SIDE = " + GlTextures.SIDE + ";\n"
            + "const int COLOUR_MASK = " + GlTextures.COLOUR_MASK + ";\n"
            + """
            const float TO_MIDDLE = -31.0 / 64.0;
            // Interpolation can turn 5 into 4.99999.
            const float ROUNDING = 1.0 / 1024.0;
            // A smaller distance from the pixel's centre, squared, is only the inaccuracy of the interpolation.
            const float CENTRE = 1.0 / 1024.0;

            uniform sampler2D palette;
            uniform sampler2DArray textures;
            uniform bool multisampled;
            uniform bool removeBanding;

            noperspective in float lightness;
            flat in vec2 range;
            flat in int hue;
            flat in vec4 colour;
            flat in int kind;
            flat in int layer;

            out vec4 pixel;

            vec2 shiftTo(vec2 covered) {
                vec2 shift = covered - gl_FragCoord.xy;
                return !multisampled || dot(shift, shift) < CENTRE ? vec2(0.0) : shift;
            }

            vec4 texelAt(vec2 place) {
                return texelFetch(textures, ivec3(int(clamp(place.x, 0.0, float(SIDE - 1))),
                        int(floor(place.y)) & SIDE - 1, layer), 0);
            }

            int shaded(int rgb, int shade) {
                int level = shade >> 4 & 3;
                int less = level == 0 ? 0 : level == 1 ? rgb >> 3 : level == 2 ? rgb >> 2 : (rgb >> 2) + (rgb >> 3);
                return (rgb - less & COLOUR_MASK) >> (shade >> 6);
            }

            // How much of a texel's colour is left: 1 at level 0, 1/2 at level 4 and 5/16 at level 7.
            float remaining(float shade) {
                float level = clamp(shade / 16.0 - 0.5, 0.0, 7.0);
                return max(1.0 - level / 8.0, 0.75 - level / 16.0);
            }

            vec3 paletteColour(int light) {
                int index = hue << 7 | light;
                return texelFetch(palette, ivec2(index & 255, index >> 8 & 255), 0).rgb;
            }

            // The place is in texels. A shader has to call this for every pixel, not inside an if.
            void paint(vec2 shift, vec2 place) {
                pixel = colour;
                // Not inside the if, where the language does not define it. The step to the next place that gets a colour
                // is less than a pixel when a pixel has several of them.
                vec2 change = vec2(dFdx(lightness) / dFdx(gl_FragCoord.x), dFdy(lightness) / dFdy(gl_FragCoord.y));
                float middle = lightness + change.x * (shift.x + TO_MIDDLE) + change.y * shift.y;
                int light = int(clamp(middle + ROUNDING, range.x, range.y));
                float exact = clamp(middle, range.x, range.y);
                if (kind == GOURAUD) {
                    pixel.rgb = removeBanding
                            ? mix(paletteColour(int(exact)), paletteColour(min(int(exact) + 1, 127)), fract(exact))
                            : paletteColour(light);
                } else if (kind == TEXTURE) {
                    vec4 texel = texelAt(place);
                    ivec3 bytes = ivec3(texel.rgb * 255.0 + 0.5);
                    int rgb = shaded(bytes.r << 16 | bytes.g << 8 | bytes.b, light);
                    if (rgb == 0 && texel.a < 1.0) discard;
                    pixel = vec4(removeBanding ? texel.rgb * remaining(exact)
                            : vec3(rgb >> 16 & 255, rgb >> 8 & 255, rgb & 255) / 255.0, 1.0);
                }
            }
            """;

    /**
     * The texel of a recorded triangle is not interpolated. It follows from the pixel itself and the three vectors of the
     * triangle's basis, as {@link GpuTriangleStream} describes.
     */
    private static final String FRAGMENT_SHADER = PAINT + GlWater.SHADER
            + "const int BASIS_FLOATS = " + GpuTriangleStream.BASIS_FLOATS + ";\n"
            + """

            uniform samplerBuffer bases;
            // The x and y of the projection's centre, and its scale.
            uniform vec3 projection;

            centroid in vec2 covered;
            flat in int basis;

            vec3 basisVector(int number) {
                int at = basis * BASIS_FLOATS + number * 3;
                return vec3(texelFetch(bases, at).r, texelFetch(bases, at + 1).r, texelFetch(bases, at + 2).r);
            }

            vec2 placeInTexture(vec2 shift) {
                // The client's own pixel, without the offset of the corners.
                vec3 direction = vec3(gl_FragCoord.xy - 0.5 + shift - projection.xy, projection.z);
                float depth = dot(basisVector(2), direction);
                return depth == 0.0 ? vec2(0.0)
                        : float(SIDE) * vec2(dot(basisVector(0), direction), dot(basisVector(1), direction)) / depth;
            }

            // The surface of the water of a recorded triangle, see GpuTriangleStream.
            Surface surface() {
                vec3 first = basisVector(0);
                if (first.x != 0.0) return level(first.y - eyeHeight);
                vec3 second = basisVector(1);
                vec3 upright = vec3(first.z, second.xy);
                float size = length(upright);
                return Surface(toWorld(upright / size), second.z / size);
            }

            void main() {
                vec2 shift = shiftTo(covered);
                paint(shift, kind == TEXTURE ? placeInTexture(shift) : vec2(0.0));
                if (kind != WATER) return;
                float shade = clamp(lightness, range.x, range.y);
                if (layer < SPRAY) {
                    pixel = vec4(water(gl_FragCoord.xy - 0.5 + shift, surface(), shade), 1.0);
                    return;
                }
                vec2 place = placeInTexture(shift);
                vec2 right = placeInTexture(shift + vec2(1.0, 0.0)) - place;
                vec2 down = placeInTexture(shift + vec2(0.0, 1.0)) - place;
                pixel = vec4(layer == SPRAY ? spray(place, right, down) : basin(place, right, down, shade), 1.0);
            }
            """;

    private final GlContext context;
    private final GlTarget framebuffer;
    private final GlTextures textures;
    /** Made with the first ring that is drawn, or null, so nobody else needs a driver that takes its shaders. */
    private GlFarRing farRing;
    /** Made with the first picture that needs it, or null. */
    private GlWater water;
    /** What the recorded triangles are drawn with. The ring has its own. */
    private final int program;
    private final int vertexArray;
    private final int vertexBuffer;
    /** Where the shader's uniforms {@code size}, {@code projection}, {@code multisampled}, {@code removeBanding} are. */
    private final int sizeLocation;
    private final int projectionLocation;
    private final int multisampledLocation;
    private final int removeBandingLocation;
    private final GlWater.Program waterProgram;
    private final int maxBasisFloats;
    /** Asks the GPU for the time it spends on the drawing, only while a performance capture runs. */
    private final int drawingTimer;
    private boolean paletteStale = true;
    /** The world around the scene as it was given last, or null. The next picture that shows it uploads it. */
    private FarRing latestRing;
    /** The shores as they were given last, or null. The next picture with detailed water uploads them. */
    private ShoreMap latestShores;
    private boolean closed;

    /**
     * Opens the context and makes everything that does not depend on a picture.
     *
     * @throws IllegalStateException when there can be no context or the driver refuses the shaders, with a readable
     *         reason. Nothing is left open then.
     */
    GlBackend() {
        context = GlContext.open();
        try {
            framebuffer = new GlTarget(context);
            program = program(VERTEX_SHADER, FRAGMENT_SHADER);
            GL33C.glUseProgram(program);
            sizeLocation = GL33C.glGetUniformLocation(program, "size");
            projectionLocation = GL33C.glGetUniformLocation(program, "projection");
            multisampledLocation = GL33C.glGetUniformLocation(program, "multisampled");
            removeBandingLocation = GL33C.glGetUniformLocation(program, "removeBanding");
            waterProgram = new GlWater.Program(program);
            setSamplers(program);
            GL33C.glUniform1i(GL33C.glGetUniformLocation(program, "bases"), BASIS_UNIT);
            maxBasisFloats = GL33C.glGetInteger(GL33C.GL_MAX_TEXTURE_BUFFER_SIZE);
            drawingTimer = GL33C.glGenQueries();
            vertexArray = GL33C.glGenVertexArrays();
            vertexBuffer = GL33C.glGenBuffers();
            makeVertices();
            makePalette();
            makeBases();
            textures = new GlTextures(GL33C.GL_TEXTURE0 + TEXTURE_UNIT);
            GL33C.glEnable(GL33C.GL_BLEND);
            GL33C.glBlendFunc(GL33C.GL_SRC_ALPHA, GL33C.GL_ONE_MINUS_SRC_ALPHA);
            GL33C.glDisable(GL33C.GL_DITHER);
            GlTarget.checkError("Setting up the renderer");
        } catch (RuntimeException | Error failure) {
            context.close();
            throw failure;
        }
    }

    /**
     * Tells the program in use where the palette and the textures are, which every program that starts its fragment shader
     * with {@link #PAINT} reads from.
     */
    static void setSamplers(int program) {
        GL33C.glUniform1i(GL33C.glGetUniformLocation(program, "palette"), PALETTE_UNIT);
        GL33C.glUniform1i(GL33C.glGetUniformLocation(program, "textures"), TEXTURE_UNIT);
    }

    /**
     * Describes {@link GpuTriangleStream#vertices()} to the vertex array of the recorded triangles.
     */
    private void makeVertices() {
        GL33C.glBindVertexArray(vertexArray);
        GL33C.glBindBuffer(GL33C.GL_ARRAY_BUFFER, vertexBuffer);
        int stride = GpuTriangleStream.VERTEX_BYTES;
        GL33C.glVertexAttribPointer(POSITION, 2, GL33C.GL_FLOAT, false, stride, GpuTriangleStream.POSITION_OFFSET);
        GL33C.glVertexAttribPointer(VALUE, 1, GL33C.GL_FLOAT, false, stride, GpuTriangleStream.VALUE_OFFSET);
        GL33C.glVertexAttribIPointer(DATA, 1, GL33C.GL_INT, stride, GpuTriangleStream.DATA_OFFSET);
        GL33C.glVertexAttribIPointer(FACE, 1, GL33C.GL_UNSIGNED_INT, stride, GpuTriangleStream.FACE_OFFSET);
        GL33C.glVertexAttribPointer(SECOND_VALUE, 1, GL33C.GL_FLOAT, false, stride,
                GpuTriangleStream.VALUE_OFFSET + stride);
        GL33C.glVertexAttribPointer(THIRD_VALUE, 1, GL33C.GL_FLOAT, false, stride,
                GpuTriangleStream.VALUE_OFFSET + 2 * stride);
        for (int attribute : new int[] {POSITION, VALUE, DATA, FACE, SECOND_VALUE, THIRD_VALUE})
            GL33C.glEnableVertexAttribArray(attribute);
        GL33C.glProvokingVertex(GL33C.GL_FIRST_VERTEX_CONVENTION);
    }

    /**
     * Makes the texture that holds the palette and leaves it bound to its unit, where the shader looks for it.
     */
    private static void makePalette() {
        GL33C.glActiveTexture(GL33C.GL_TEXTURE0 + PALETTE_UNIT);
        GL33C.glBindTexture(GL33C.GL_TEXTURE_2D, GL33C.glGenTextures());
        GL33C.glTexParameteri(GL33C.GL_TEXTURE_2D, GL33C.GL_TEXTURE_MIN_FILTER, GL33C.GL_NEAREST);
        GL33C.glTexParameteri(GL33C.GL_TEXTURE_2D, GL33C.GL_TEXTURE_MAG_FILTER, GL33C.GL_NEAREST);
        GL33C.glTexImage2D(GL33C.GL_TEXTURE_2D, 0, GL33C.GL_RGBA8, PALETTE_SIDE, PALETTE_SIDE, 0, GL33C.GL_BGRA,
                GL33C.GL_UNSIGNED_INT_8_8_8_8_REV, (ByteBuffer) null);
    }

    /**
     * Makes the buffer for {@link GpuTriangleStream#bases()} and the texture through which the shader reads it. Both stay
     * bound.
     */
    private static void makeBases() {
        int buffer = GL33C.glGenBuffers();
        GL33C.glBindBuffer(GL33C.GL_TEXTURE_BUFFER, buffer);
        GL33C.glActiveTexture(GL33C.GL_TEXTURE0 + BASIS_UNIT);
        GL33C.glBindTexture(GL33C.GL_TEXTURE_BUFFER, GL33C.glGenTextures());
        GL33C.glTexBuffer(GL33C.GL_TEXTURE_BUFFER, GL33C.GL_R32F, buffer);
    }

    /**
     * Compiles and links a program in the current context.
     *
     * @throws IllegalStateException when the driver refuses it, with the driver's log.
     */
    static int program(String vertexShader, String fragmentShader) {
        int program = GL33C.glCreateProgram();
        GL33C.glAttachShader(program, shader(GL33C.GL_VERTEX_SHADER, "vertex", vertexShader));
        GL33C.glAttachShader(program, shader(GL33C.GL_FRAGMENT_SHADER, "fragment", fragmentShader));
        GL33C.glLinkProgram(program);
        if (GL33C.glGetProgrami(program, GL33C.GL_LINK_STATUS) == GL33C.GL_FALSE)
            throw new IllegalStateException("The driver does not link the shaders: "
                    + GL33C.glGetProgramInfoLog(program).strip());
        return program;
    }

    private static int shader(int type, String name, String source) {
        int shader = GL33C.glCreateShader(type);
        GL33C.glShaderSource(shader, source);
        GL33C.glCompileShader(shader);
        if (GL33C.glGetShaderi(shader, GL33C.GL_COMPILE_STATUS) == GL33C.GL_FALSE)
            throw new IllegalStateException("The driver does not compile the " + name + " shader: "
                    + GL33C.glGetShaderInfoLog(shader).strip());
        return shader;
    }

    @Override
    public String vendor() {
        return context.vendor();
    }

    @Override
    public String renderer() {
        return context.renderer();
    }

    @Override
    public String version() {
        return context.version();
    }

    @Override
    public int maxSamples() {
        return context.maxSamples();
    }

    @Override
    public int samplesInUse() {
        return framebuffer.samples();
    }

    @Override
    public void draw(GpuTriangleStream stream, int width, int height, int samples, boolean removeBanding, int centreX,
            int centreY, int projectionScale, GpuCamera camera, int[] target) {
        context.check();
        long uploadStarted = ClientPerformance.begin(ClientPerformance.GPU_UPLOAD);
        boolean timed = uploadStarted != 0;
        FloatBuffer bases = stream.bases();
        if (bases.remaining() > maxBasisFloats)
            throw new IllegalStateException("The driver takes no more than " + maxBasisFloats / GpuTriangleStream.BASIS_FLOATS
                    + " textured triangles at once.");
        // First, because it takes any OpenGL error that is waiting for a lack of memory.
        boolean withRing = latestRing != null && camera.ringDistance > 0;
        framebuffer.bind(width, height, samples, withRing);
        boolean multisampled = framebuffer.samples() != 0;
        if (paletteStale) uploadPalette();
        textures.upload();
        prepareFarRing(withRing);
        ShoreMap shores = camera.detailedWater ? prepareWater() : null;
        if (timed) GL33C.glBeginQuery(GL33C.GL_TIME_ELAPSED, drawingTimer);
        clear(withRing ? camera.skyColour : 0);
        if (withRing)
            farRing.draw(camera, shores, width, height, multisampled, removeBanding, centreX, centreY, projectionScale);
        GL33C.glUseProgram(program);
        GL33C.glBindVertexArray(vertexArray);
        GL33C.glBindBuffer(GL33C.GL_ARRAY_BUFFER, vertexBuffer);
        GL33C.glUniform2f(sizeLocation, width, height);
        GL33C.glUniform3f(projectionLocation, centreX, centreY, projectionScale);
        GL33C.glUniform1i(multisampledLocation, multisampled ? GL33C.GL_TRUE : GL33C.GL_FALSE);
        GL33C.glUniform1i(removeBandingLocation, removeBanding ? GL33C.GL_TRUE : GL33C.GL_FALSE);
        if (shores != null) waterProgram.set(camera, shores, centreX, centreY, projectionScale);
        // New storage for each picture, so the driver never waits for the one before.
        ByteBuffer vertices = stream.vertices();
        GL33C.glBufferData(GL33C.GL_ARRAY_BUFFER, (long) vertices.remaining() + PADDING, GL33C.GL_STREAM_DRAW);
        GL33C.glBufferSubData(GL33C.GL_ARRAY_BUFFER, 0, vertices);
        GL33C.glBufferData(GL33C.GL_TEXTURE_BUFFER, bases, GL33C.GL_STREAM_DRAW);
        GL33C.glDrawArrays(GL33C.GL_TRIANGLES, 0, 3 * stream.triangles());
        if (timed) GL33C.glEndQuery(GL33C.GL_TIME_ELAPSED);
        ClientPerformance.end(ClientPerformance.GPU_UPLOAD, uploadStarted);
        // The drawing above has only been asked for, so this waits for the GPU before it can read anything.
        long readbackStarted = ClientPerformance.begin(ClientPerformance.GPU_WAIT_AND_READBACK);
        framebuffer.read(target);
        ClientPerformance.end(ClientPerformance.GPU_WAIT_AND_READBACK, readbackStarted);
        // Without waiting a second time, because the picture could only be read after the drawing was finished.
        if (timed) ClientPerformance.addStageNanos(ClientPerformance.GPU_DRAWING,
                GL33C.glGetQueryObjectui64(drawingTimer, GL33C.GL_QUERY_RESULT));
    }

    /** Fills the framebuffer with a colour, 0xRRGGBB, and its depth buffer with the largest depth. */
    private static void clear(int colour) {
        GL33C.glClearColor((colour >> 16 & 255) / 255f, (colour >> 8 & 255) / 255f, (colour & 255) / 255f, 0f);
        GL33C.glClear(GL33C.GL_COLOR_BUFFER_BIT | GL33C.GL_DEPTH_BUFFER_BIT);
    }

    /**
     * Uploads the ring if this picture shows it and it is a new one, and frees its memory once it was taken away. One that
     * is only not shown stays where it is.
     */
    private void prepareFarRing(boolean shown) {
        if (shown && farRing == null) farRing = new GlFarRing();
        if (farRing != null && (shown || latestRing == null)) farRing.upload(latestRing);
    }

    /** Uploads the shores if they are new ones and returns them. */
    private ShoreMap prepareWater() {
        if (latestShores == null) throw new IllegalStateException("There are no shores to draw the water with.");
        if (water == null) water = new GlWater();
        water.upload(latestShores);
        return latestShores;
    }

    private void uploadPalette() {
        GL33C.glActiveTexture(GL33C.GL_TEXTURE0 + PALETTE_UNIT);
        GL33C.glTexSubImage2D(GL33C.GL_TEXTURE_2D, 0, 0, 0, PALETTE_SIDE, PALETTE_SIDE, GL33C.GL_BGRA,
                GL33C.GL_UNSIGNED_INT_8_8_8_8_REV, ThreeDimensionalCanvas.anIntArray1548);
        paletteStale = false;
    }

    @Override
    public void setFarRing(FarRing ring) {
        latestRing = ring;
    }

    @Override
    public void setShores(ShoreMap shores) {
        latestShores = shores;
    }

    @Override
    public void textureChanged(int id) {
        textures.changed(id);
    }

    @Override
    public void paletteChanged() {
        paletteStale = true;
        textures.allChanged();
    }

    @Override
    public void answerMessages() {
        context.answerMessages();
    }

    /**
     * Closing the context frees everything that was made in it. The framebuffer also has memory outside of it.
     */
    @Override
    public void close() {
        if (closed) return;
        context.check();
        closed = true;
        try {
            framebuffer.close();
        } finally {
            context.close();
        }
    }
}
