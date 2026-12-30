import java.nio.ByteBuffer;

import org.lwjgl.opengl.GL33C;

/**
 * Paints water for the two programs of the GPU renderer, {@link GlBackend}'s and {@link GlFarRing}'s, so that it looks the
 * same on both sides of the edge between them: the sea clear over sand at a beach, then turquoise, and blue further out,
 * with waves that drift, foam that rolls in and a glint of the sun. Rivers are calmer, swamps are murky, waterfalls run down
 * their slope into churned water, and fountains have falling water over a moving basin. Small splashes show fishing spots.
 *
 * <p>Only the colour changes. The surface stays as flat as the ground it is, so the waves have no height and what can be
 * clicked stays the same. How deep the water seems follows from a {@link ShoreMap}, because the map has no sea floor. What
 * counts as water is up to {@link WaterLook}.</p>
 */
final class GlWater {

    /** The kind that a face of water has in the shaders, also in the ring, whose vertices call it a textured one. */
    static final int WATER = GpuTriangleStream.WATER;

    private static final int RIPPLES_UNIT = 4;
    private static final int SHORE_UNIT = 5;
    private static final int SURROUNDINGS_UNIT = 6;
    private static final int BANKS_UNIT = 7;

    /**
     * The layers of waves, each {@link WaterRipples} turned, stretched and drifting on its own, so that nobody sees the
     * picture repeat: over how many tiles it goes, how many degrees it is turned, and how many tiles it drifts to the east
     * and to the north in a second. A long swell, a second one across it, small ripples, and patches of colour that are too
     * large to look like waves. The last three are for swamps: slow waves, slower scum and fine grain. Those the light falls
     * on are turned so that their waves run the way they drift.
     */
    private static final double[][] LAYERS = {{13, -24, 0.32, 0.14}, {7.3, -83, 0.03, 0.27}, {3.1, 31, 0.12, -0.07},
            {71, 31, 0.25, 0.1}, {8.3, -31, 0.05, 0.03}, {13, -61, -0.03, 0.02}, {2.9, -56, 0.02, 0.03}};
    /**
     * How often things that are not a layer repeat in a second: the broad and the fine streaks of falling water run through
     * the picture, and a line of foam rolls in at the shore.
     */
    private static final double[] RUNS = {0.28, 0.85, 0.16};
    /**
     * How many times in a second something splashes at a fishing spot, and after how many of them the count begins again, so
     * that it stays small enough for a float.
     */
    private static final double SPLASHES_A_SECOND = 0.7;
    private static final int SPLASHES = 1000;
    /** How many times the broad streaks of falling water repeat in a tile, across the slope and down the height. */
    private static final double STREAKS_ACROSS = 0.23;

    /** The brightness setting the colours in the shader are made for, the exponent of the client's second one of four. */
    private static final double NORMAL_BRIGHTNESS = BankColours.BRIGHTNESS;

    /** The kinds of water, for the ring's vertex shader and {@link #SHADER}. */
    static final String LOOKS = "const int SEA = " + WaterLook.SEA + ";\n"
            + "const int SWAMP = " + WaterLook.SWAMP + ";\n"
            + "const int FALL = " + WaterLook.FALL + ";\n"
            + "const int SPRAY = " + WaterLook.SPRAY + ";\n"
            + "const int BASIN = " + WaterLook.BASIN + ";\n"
            + "const int DRIFTING_TEXTURE = " + WaterLook.DRIFTING_TEXTURE + ";\n"
            + "const int DROPS_TEXTURE = " + WaterLook.DROPS_TEXTURE + ";\n"
            + "const int FALL_HUE = " + WaterLook.FALL_HUE + ";\n"
            + "const float FALL_LIGHTNESS = " + WaterLook.FALL_LIGHTNESS + ".0;\n";

    /**
     * The functions for the fragment shaders, which come after {@link GlBackend#PAINT}. {@code water} gives the colour of a
     * pixel of the ground from the point on the screen it shows and the plane the surface lies on. {@code spray} and
     * {@code basin} are for objects, and go by the place in the texture.
     *
     * <p>All of {@code water} follows from the line of sight and not from anything the corners of the triangles hand on.
     * Those were rounded to whole pixels, so waves that hung on them would show every tile. The change to the next pixel is
     * worked out the same way, because the language does not define {@code dFdx} inside an if, and at an edge it is
     * wrong.</p>
     *
     * <p>In the distance the smaller versions of the ripples take over. They are flatter, so the water calms down instead
     * of flickering.</p>
     *
     * <p>The streaks of a waterfall move with the height of the surface. So they run down whatever way it slopes, without
     * anything that says which way that is.</p>
     */
    static final String SHADER = LOOKS
            + "const float REACH = " + ShoreMap.REACH + ".0;\n"
            + "const int LAYERS = " + LAYERS.length + ";\n"
            + "const float STREAKS_ACROSS = " + STREAKS_ACROSS + ";\n"
            + "const float SPLASHES = " + SPLASHES + ".0;\n"
            + "const int MOST_FISHING_SPOTS = " + GpuCamera.MOST_FISHING_SPOTS + ";\n"
            + """
            const vec3 SAND = vec3(0.80, 0.73, 0.54);
            const vec3 AQUA = vec3(0.40, 0.79, 0.78);
            const vec3 TURQUOISE = vec3(0.13, 0.58, 0.68);
            const vec3 BLUE = vec3(0.09, 0.34, 0.58);
            const vec3 RIVER_BED = vec3(0.60, 0.58, 0.44);
            const vec3 RIVER_EDGE = vec3(0.36, 0.63, 0.64);
            const vec3 RIVER = vec3(0.17, 0.43, 0.54);
            const vec3 MUD = vec3(0.24, 0.39, 0.28);
            const vec3 MURK = vec3(0.11, 0.34, 0.29);
            const vec3 SCUM = vec3(0.30, 0.44, 0.22);
            const vec3 FALLING = vec3(0.27, 0.53, 0.64);
            const vec3 FOAM = vec3(0.90, 0.96, 0.97);
            const vec3 SKY = vec3(0.68, 0.84, 0.92);
            const vec3 SUNLIGHT = vec3(1.0, 0.97, 0.86);
            // Towards the sun: east, up and north.
            const vec3 SUN = normalize(vec3(-0.55, 0.75, -0.45));
            // How far from the middle of a fishing spot its splashes go, in tiles.
            const float SPLASHES_REACH = 1.0;
            // The shade of level ground in the open.
            const float USUAL_SHADE = 31.0;

            uniform sampler2D ripples;
            uniform sampler2D shoreDistance;
            // How open the water is, and how much of what is close by is a waterfall.
            uniform sampler2D surroundings;
            // The colours of the land in the scene, which go on a little way below the water. No alpha means none.
            uniform sampler2D banks;
            // The camera's place in them, from 0 to 1, and how much of them is one tile. All of it is 0 without any.
            uniform vec3 bankArea;
            // The x and y of the projection's centre, and its scale.
            uniform vec3 view;
            // The sines and cosines of the camera's yaw and pitch.
            uniform vec4 turned;
            // The height of the camera, which grows downwards.
            uniform float eyeHeight;
            // The camera's place in the map of the shores, from 0 to 1, and how much of that map is one tile.
            uniform vec3 shoreArea;
            // For each layer the way through it for one tile to the east, and its place at the camera.
            uniform vec4 layers[LAYERS];
            // How far the broad and the fine streaks have run, and a line of foam, from 0 to 1.
            uniform vec3 runs;
            // How far they are to the east and north of the camera in tiles, and how far ahead of others their splashes are.
            uniform vec3 fishingSpots[MOST_FISHING_SPOTS];
            // How many splashes there were at a fishing spot, from 0 again after a while.
            uniform float splashes;
            uniform int fishingSpotCount;
            // The place of the camera across the streaks, from east to west and from north to south.
            uniform vec2 streaksAtEye;
            uniform float gamma;

            // All points p with dot(upright, p) == far. They are counted from the camera in units: east, down and north.
            struct Surface {
                vec3 upright;
                float far;
            };

            Surface level(float below) {
                return Surface(vec3(0.0, 1.0, 0.0), below);
            }

            // The surface through a spot. A nearly level one counts as level, which is the exact plane then.
            Surface surfaceAt(vec3 spot, vec3 upright) {
                float size = length(upright);
                if (size == 0.0 || abs(upright.y) > 0.9998 * size) return level(spot.y);
                upright /= size;
                return Surface(upright, dot(upright, spot));
            }

            // From the camera's right, down and ahead to east, down and north.
            vec3 toWorld(vec3 way) {
                float ahead = way.z * turned.w - way.y * turned.z;
                return vec3(way.x * turned.y - ahead * turned.x, way.y * turned.w + way.z * turned.z,
                        way.x * turned.x + ahead * turned.y);
            }

            // Where the line of sight through a point on the screen meets a surface, in tiles from the camera.
            vec3 seenAt(vec2 point, Surface surface) {
                vec3 line = toWorld(vec3(point - view.xy, view.z));
                float way = dot(surface.upright, line);
                return line * surface.far / (128.0 * (abs(way) < 1.0 ? way < 0.0 ? -1.0 : 1.0 : way));
            }

            vec2 along(vec2 way, vec4 layer) {
                return vec2(layer.x * way.x - layer.y * way.y, layer.y * way.x + layer.x * way.y);
            }

            // The slope of a layer to the east and north, its uneven pattern and its net of light.
            vec4 wave(int number, vec2 at, vec2 right, vec2 down) {
                vec4 layer = layers[number];
                vec4 texel = textureGrad(ripples, along(at, layer) + layer.zw, along(right, layer), along(down, layer));
                vec2 slope = texel.xy * 2.0 - 1.0;
                // Back from the turned picture to the world.
                vec2 turn = normalize(layer.xy);
                return vec4(turn.x * slope.x + turn.y * slope.y, turn.x * slope.y - turn.y * slope.x, texel.zw);
            }

            float streaks(vec2 at, vec2 right, vec2 down, float eye) {
                vec2 broad = vec2(STREAKS_ACROSS, 0.07);
                vec2 fine = vec2(5.0 * STREAKS_ACROSS, 0.19);
                return textureGrad(ripples, at * broad + vec2(eye, -runs.x), right * broad, down * broad).z * 0.45
                        + textureGrad(ripples, at * fine + vec2(5.0 * eye, -runs.y), right * fine, down * fine).z * 0.55;
            }

            vec3 lit(vec3 colour, float shade) {
                colour *= remaining(shade) / remaining(USUAL_SHADE);
                return pow(clamp(colour, 0.0, 1.0), vec3(gamma));
            }

            float random(vec2 seed) {
                return fract(sin(dot(seed, vec2(12.9898, 78.233))) * 43758.5453);
            }

            // Where a fish touches the surface near the middle of a fishing spot: one small ring that grows and fades, and
            // drops at first. It is at another place every time.
            float splash(vec2 way, float number, float own, float pixel) {
                float time = splashes + own * 7.0 + number * 0.5;
                vec2 seed = vec2(mod(floor(time), SPLASHES) + number * 31.0, own * 97.0);
                float age = fract(time);
                float turn = 6.2832 * random(seed);
                float far = length(way - vec2(cos(turn), sin(turn)) * (0.15 + 0.45 * random(seed + 3.7)));
                float wide = max(0.035, pixel);
                float ring = 1.0 - smoothstep(0.0, wide, abs(far - 0.30 * sqrt(age)));
                float drops = 1.0 - smoothstep(0.03, 0.03 + wide, far);
                return max(ring * (1.0 - age), drops * (1.0 - smoothstep(0.0, 0.25, age))) * 0.035 / wide;
            }

            // How much of the water is white from the splashes at fishing spots.
            float splashed(vec2 at, vec2 right, vec2 down) {
                float white = 0.0;
                for (int number = 0; number < fishingSpotCount; number++) {
                    vec2 way = at - fishingSpots[number].xy;
                    float far = length(way);
                    if (far >= SPLASHES_REACH) continue;
                    float own = fishingSpots[number].z;
                    vec2 outwards = way / max(far, 0.001);
                    float pixel = abs(dot(outwards, right)) + abs(dot(outwards, down));
                    white = max(white, max(splash(way, 0.0, own, pixel), splash(way, 1.0, own, pixel)));
                }
                return min(white, 1.0);
            }

            // The water thins out towards the land, so that the ground of the bank shows through and is wet. How far it
            // comes up differs from place to place and moves with the waves, from 0 to 1. The shore itself is made of
            // straight lines between tiles, which stay hidden as long as there is no water left on them.
            vec3 thinned(vec3 painted, vec2 at, float shore, float lapping) {
                vec2 place = bankArea.xy + at * bankArea.z;
                vec4 bank = textureLod(banks, place, 0.0);
                float left = smoothstep(0.12, 0.32, shore + (lapping - 0.5) * 0.14);
                if (bankArea.z == 0.0 || bank.a == 0.0 || left == 1.0) return painted;
                // Nothing is known beyond the scene, and the water gets there without a step.
                vec2 inside = clamp(min(place, 1.0 - place) / (4.0 * bankArea.z), 0.0, 1.0);
                vec3 ground = pow(bank.rgb / bank.a * (1.0 - 0.22 * smoothstep(0.02, 0.25, shore)), vec3(gamma));
                return mix(painted, ground, (1.0 - left) * inside.x * inside.y);
            }

            vec3 swamp(vec2 at, vec2 right, vec2 down, float shore, vec3 towardsEye) {
                vec4 slow = wave(4, at, right, down);
                vec4 scum = wave(5, at, right, down);
                vec4 grain = wave(6, at, right, down);
                vec3 colour = mix(MUD, MURK, smoothstep(0.0, 2.5, shore + slow.z - 0.5));
                float covered = smoothstep(0.52, 0.66, scum.z * 0.75 + grain.z * 0.25);
                vec3 upright = normalize(vec3(-slow.x, 3.0, -slow.y) + vec3(-grain.x, 0.0, -grain.y) * 0.5);
                colour *= 1.0 + 0.9 * (dot(upright, SUN) - SUN.y);
                float facing = clamp(dot(upright, towardsEye), 0.0, 1.0);
                colour = mix(colour, SKY * 0.75, 0.06 + 0.45 * pow(1.0 - facing, 3.5));
                colour += SUNLIGHT * pow(max(dot(upright, normalize(SUN + towardsEye)), 0.0), 90.0) * 0.12;
                colour = mix(colour, SCUM * (0.8 + 0.4 * grain.z), covered * 0.55);
                return mix(colour, FOAM * 0.8, splashed(at, right, down) * 0.45);
            }

            vec3 water(vec2 point, Surface surface, float shade) {
                vec3 spot = seenAt(point, surface);
                vec3 spotRight = seenAt(point + vec2(1.0, 0.0), surface) - spot;
                vec3 spotDown = seenAt(point + vec2(0.0, 1.0), surface) - spot;
                vec2 at = spot.xz;
                vec2 right = spotRight.xz;
                vec2 down = spotDown.xz;
                vec2 place = shoreArea.xy + at * shoreArea.z;
                vec3 towardsEye = normalize(vec3(-at.x, spot.y, -at.y));
                float toLand = textureLod(shoreDistance, place, 0.0).r * REACH;
                if (layer == SWAMP)
                    return thinned(lit(swamp(at, right, down, toLand, towardsEye), shade), at, toLand, 0.5);

                vec4 swell = wave(0, at, right, down);
                vec4 across = wave(1, at, right, down);
                vec4 small = wave(2, at, right, down);
                float patches = wave(3, at, right, down).z - 0.5;

                vec2 around = textureLod(surroundings, place, 0.0).rg;
                float open = smoothstep(0.36, 0.54, around.r);
                // The waves push the bands of colour about, which hides that the shore is made of tiles.
                vec2 pushed = place + (swell.xy + across.xy) * 0.35 * shoreArea.z;
                float shore = textureLod(shoreDistance, pushed, 0.0).r * REACH;
                vec2 slope = swell.xy * 0.5 + across.xy * 0.4 + small.xy * 0.38 * mix(0.7, 1.0, open);

                float deep = shore + patches * 4.0 * smoothstep(2.0, 6.0, shore);
                vec3 sea = mix(AQUA, TURQUOISE, smoothstep(0.3, 5.0, deep));
                sea = mix(sea, BLUE, smoothstep(4.0, REACH, deep));
                vec3 river = mix(RIVER_EDGE, RIVER, smoothstep(0.0, 3.5, deep));
                vec3 colour = mix(river, sea, open);

                // The ground shows through where it is shallow, moved about by the waves, with the net of light on it.
                float clear = exp(-shore * mix(1.5, 0.85, open));
                float light = (min(across.w, small.w) * 1.4 + swell.w * across.w * 0.6) * mix(0.4, 1.0, open);
                vec3 bed = mix(RIVER_BED, SAND, open) * (0.95 + 0.22 * light);
                colour = mix(colour, bed * mix(vec3(1.0), colour * 1.35, 0.55), clear * 0.8);
                colour += light * 0.05 * (1.0 - smoothstep(0.0, 6.0, shore)) * (1.0 - clear);

                // The sides of the waves that face the sun are lighter.
                vec3 upright = normalize(vec3(-slope.x, 2.2, -slope.y));
                colour *= 1.0 + 0.9 * (dot(upright, SUN) - SUN.y);

                float facing = clamp(dot(upright, towardsEye), 0.0, 1.0);
                colour = mix(colour, SKY, 0.03 + 0.55 * pow(1.0 - facing, 4.0));
                float glint = pow(max(dot(upright, normalize(SUN + towardsEye)), 0.0), 160.0);
                colour += SUNLIGHT * glint * 0.32;

                // Foam along the edge that comes and goes, and a line of it that rolls in. The patches make it arrive at
                // another time in every bay.
                float torn = small.z * 0.6 + across.z * 0.4;
                float edge = 1.0 - smoothstep(0.05, 0.22 + 0.35 * across.z, shore + (small.z - 0.5) * 0.45);
                float rolled = fract(runs.z + patches * 2.5);
                float line = (1.0 - smoothstep(0.0, 0.20, abs(shore - mix(1.9, 0.15, rolled)))) * sin(3.1416 * rolled)
                        * smoothstep(0.38, 0.62, torn);
                float foam = mix(edge * 0.25, max(edge * (0.25 + 0.6 * torn), line * 0.5), open);
                foam = max(foam, splashed(at, right, down) * 0.85);
                // Where a waterfall comes down, or leaves over its edge.
                if (layer != FALL) foam = max(foam, smoothstep(0.30, 0.75, around.g * 1.5 + (torn - 0.5) * 1.3) * 0.85
                        * smoothstep(0.0, 0.15, around.g));

                // How far it goes down for one tile. Falling water has streaks instead of waves.
                float steep = smoothstep(0.12, 1.2, length(surface.upright.xz) / max(abs(surface.upright.y), 0.001));
                if (steep > 0.0) {
                    vec2 sides = abs(surface.upright.zx);
                    float height = spot.y + eyeHeight / 128.0;
                    float eastWest = streaks(vec2(at.x, height), vec2(right.x, spotRight.y), vec2(down.x, spotDown.y),
                            streaksAtEye.x);
                    float northSouth = streaks(vec2(at.y, height), vec2(right.y, spotRight.y),
                            vec2(down.y, spotDown.y), streaksAtEye.y);
                    float streak = (eastWest * sides.x + northSouth * sides.y) / max(sides.x + sides.y, 0.001);
                    colour = mix(colour, FALLING * (0.75 + 0.5 * streak), steep);
                    foam = mix(foam, smoothstep(0.46, 0.72, streak) * 0.80, steep);
                }
                vec3 painted = lit(mix(colour, FOAM, foam), shade);
                return layer == FALL ? painted : mix(thinned(painted, at, toLand, swell.z), painted, steep);
            }

            // Drops that fall. The place is in texels, 128 to a texture, and so is the change to the next pixels.
            vec3 spray(vec2 place, vec2 right, vec2 down) {
                vec2 broad = vec2(0.9, 0.20) / 128.0;
                vec2 fine = vec2(2.3, 0.45) / 128.0;
                float drops = textureGrad(ripples, place * broad - vec2(0.0, runs.x), right * broad, down * broad).z * 0.5
                        + textureGrad(ripples, place * fine - vec2(0.4, runs.y), right * fine, down * fine).z * 0.5;
                if (drops < 0.57) discard;
                return pow(mix(FALLING * 1.25, FOAM * 0.92, smoothstep(0.57, 0.74, drops)), vec3(gamma));
            }

            // Water that stands in something small.
            vec3 basin(vec2 place, vec2 right, vec2 down, float shade) {
                vec2 size = vec2(0.45) / 128.0;
                vec4 first = textureGrad(ripples, place * size + layers[1].zw, right * size, down * size);
                vec4 second = textureGrad(ripples, place.yx * size * 1.7 - layers[2].zw, right.yx * size * 1.7,
                        down.yx * size * 1.7);
                vec3 colour = mix(RIVER, RIVER_EDGE, 0.25 + 0.6 * first.z);
                colour *= 1.0 + 0.35 * (first.x + second.y - 1.0);
                colour += vec3(0.75, 0.9, 0.9) * (first.w * second.w * 0.5 + smoothstep(0.62, 0.8, second.z) * 0.22);
                return lit(colour, shade);
            }
            """;

    /** The places of the uniforms in one program. */
    static final class Program {

        private final int view;
        private final int turned;
        private final int eyeHeight;
        private final int shoreArea;
        private final int bankArea;
        private final int layers;
        private final int runs;
        private final int streaksAtEye;
        private final int gamma;
        private final int splashes;
        private final int fishingSpots;
        private final int fishingSpotCount;

        /** For a program whose fragment shader holds {@link #SHADER}. Leaves it in use. */
        Program(int program) {
            GL33C.glUseProgram(program);
            view = GL33C.glGetUniformLocation(program, "view");
            turned = GL33C.glGetUniformLocation(program, "turned");
            eyeHeight = GL33C.glGetUniformLocation(program, "eyeHeight");
            shoreArea = GL33C.glGetUniformLocation(program, "shoreArea");
            bankArea = GL33C.glGetUniformLocation(program, "bankArea");
            layers = GL33C.glGetUniformLocation(program, "layers");
            runs = GL33C.glGetUniformLocation(program, "runs");
            streaksAtEye = GL33C.glGetUniformLocation(program, "streaksAtEye");
            gamma = GL33C.glGetUniformLocation(program, "gamma");
            splashes = GL33C.glGetUniformLocation(program, "splashes");
            fishingSpots = GL33C.glGetUniformLocation(program, "fishingSpots");
            fishingSpotCount = GL33C.glGetUniformLocation(program, "fishingSpotCount");
            GL33C.glUniform1i(GL33C.glGetUniformLocation(program, "ripples"), RIPPLES_UNIT);
            GL33C.glUniform1i(GL33C.glGetUniformLocation(program, "shoreDistance"), SHORE_UNIT);
            GL33C.glUniform1i(GL33C.glGetUniformLocation(program, "surroundings"), SURROUNDINGS_UNIT);
            GL33C.glUniform1i(GL33C.glGetUniformLocation(program, "banks"), BANKS_UNIT);
        }

        /** Sets what the water of this picture needs. The program has to be in use. */
        void set(GpuCamera camera, ShoreMap shores, int centreX, int centreY, int projectionScale) {
            GL33C.glUniform3f(view, centreX, centreY, projectionScale);
            GL33C.glUniform4f(turned, ThreeDimensionalCanvas.sineTable[camera.yaw] / 65536f,
                    ThreeDimensionalCanvas.cosineTable[camera.yaw] / 65536f,
                    ThreeDimensionalCanvas.sineTable[camera.pitch] / 65536f,
                    ThreeDimensionalCanvas.cosineTable[camera.pitch] / 65536f);
            GL33C.glUniform1f(eyeHeight, camera.height);
            double x = camera.baseX + camera.x / 128.0;
            double y = camera.baseY + camera.y / 128.0;
            GL33C.glUniform3f(shoreArea, (float) ((x - shores.baseX()) / shores.tiles()),
                    (float) ((y - shores.baseY()) / shores.tiles()), 1f / shores.tiles());
            if (shores.banks() == null) GL33C.glUniform3f(bankArea, 0, 0, 0);
            else GL33C.glUniform3f(bankArea, (float) ((x - shores.baseX() - shores.beforeScene()) / BankColours.TILES),
                    (float) ((y - shores.baseY() - shores.beforeScene()) / BankColours.TILES), 1f / BankColours.TILES);
            for (int layer = 0; layer < LAYERS.length; layer++) {
                double tiles = LAYERS[layer][0];
                double east = Math.cos(Math.toRadians(LAYERS[layer][1])) / tiles;
                double north = Math.sin(Math.toRadians(LAYERS[layer][1])) / tiles;
                // In doubles, since a float has too few digits for a place in the world and hours of drifting.
                double atX = x - LAYERS[layer][2] * camera.waterSeconds;
                double atY = y - LAYERS[layer][3] * camera.waterSeconds;
                GL33C.glUniform4f(layers + layer, (float) east, (float) north, fraction(east * atX - north * atY),
                        fraction(north * atX + east * atY));
            }
            GL33C.glUniform3f(runs, fraction(RUNS[0] * camera.waterSeconds), fraction(RUNS[1] * camera.waterSeconds),
                    fraction(RUNS[2] * camera.waterSeconds));
            GL33C.glUniform1f(splashes, (float) (SPLASHES_A_SECOND * camera.waterSeconds % SPLASHES));
            GL33C.glUniform3fv(fishingSpots, camera.fishingSpots);
            GL33C.glUniform1i(fishingSpotCount, camera.fishingSpotCount);
            GL33C.glUniform2f(streaksAtEye, fraction(x * STREAKS_ACROSS), fraction(y * STREAKS_ACROSS));
            GL33C.glUniform1f(gamma, (float) (ThreeDimensionalCanvas.brightness / NORMAL_BRIGHTNESS));
        }

        private static float fraction(double value) {
            return (float) (value - Math.floor(value));
        }
    }

    private final int distances;
    private final int surroundings;
    private final int banks;
    private ShoreMap uploaded;

    /** Makes the textures in the current context and leaves them bound to their units. */
    GlWater() {
        texture(RIPPLES_UNIT, GL33C.GL_LINEAR_MIPMAP_LINEAR, GL33C.GL_REPEAT);
        GL33C.glTexImage2D(GL33C.GL_TEXTURE_2D, 0, GL33C.GL_RGBA8, WaterRipples.SIDE, WaterRipples.SIDE, 0, GL33C.GL_RGBA,
                GL33C.GL_UNSIGNED_BYTE, WaterRipples.paint());
        GL33C.glGenerateMipmap(GL33C.GL_TEXTURE_2D);
        distances = texture(SHORE_UNIT, GL33C.GL_LINEAR, GL33C.GL_CLAMP_TO_EDGE);
        surroundings = texture(SURROUNDINGS_UNIT, GL33C.GL_LINEAR, GL33C.GL_CLAMP_TO_EDGE);
        banks = texture(BANKS_UNIT, GL33C.GL_LINEAR, GL33C.GL_CLAMP_TO_EDGE);
    }

    private static int texture(int unit, int smaller, int beyond) {
        int texture = GL33C.glGenTextures();
        GL33C.glActiveTexture(GL33C.GL_TEXTURE0 + unit);
        GL33C.glBindTexture(GL33C.GL_TEXTURE_2D, texture);
        GL33C.glTexParameteri(GL33C.GL_TEXTURE_2D, GL33C.GL_TEXTURE_MIN_FILTER, smaller);
        GL33C.glTexParameteri(GL33C.GL_TEXTURE_2D, GL33C.GL_TEXTURE_MAG_FILTER, GL33C.GL_LINEAR);
        GL33C.glTexParameteri(GL33C.GL_TEXTURE_2D, GL33C.GL_TEXTURE_WRAP_S, beyond);
        GL33C.glTexParameteri(GL33C.GL_TEXTURE_2D, GL33C.GL_TEXTURE_WRAP_T, beyond);
        return texture;
    }

    /** Copies the shores into the memory of the GPU, unless they are there already. */
    void upload(ShoreMap shores) {
        if (shores == uploaded) return;
        GL33C.glPixelStorei(GL33C.GL_UNPACK_ALIGNMENT, 1);
        upload(SHORE_UNIT, distances, shores.tiles() * ShoreMap.CELLS, GL33C.GL_R8, GL33C.GL_RED, shores.distances());
        upload(SURROUNDINGS_UNIT, surroundings, shores.tiles(), GL33C.GL_RG8, GL33C.GL_RG, shores.surroundings());
        if (shores.banks() != null)
            upload(BANKS_UNIT, banks, BankColours.TILES * ShoreMap.CELLS, GL33C.GL_RGBA8, GL33C.GL_RGBA, shores.banks());
        GL33C.glPixelStorei(GL33C.GL_UNPACK_ALIGNMENT, 4);
        uploaded = shores;
    }

    private static void upload(int unit, int texture, int side, int stored, int given, ByteBuffer values) {
        GL33C.glActiveTexture(GL33C.GL_TEXTURE0 + unit);
        GL33C.glBindTexture(GL33C.GL_TEXTURE_2D, texture);
        GL33C.glTexImage2D(GL33C.GL_TEXTURE_2D, 0, stored, side, side, 0, given, GL33C.GL_UNSIGNED_BYTE, values);
    }
}
