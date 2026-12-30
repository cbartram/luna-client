import java.nio.file.Files;
import java.nio.file.Path;

import luna.ClientConfigurationFixture;

/**
 * Verifies detailed water on a real GPU, in places of the real map: that nothing else in the picture changes, that the
 * scene and the far ring draw it alike, that it moves with the time, and that a slope is drawn like the same tile when it
 * is level. Leaves its pictures in {@code gl-water}.
 */
public final class GlWaterTest {

    private static final int WIDTH = 800;
    private static final int HEIGHT = 500;
    private static final int RING = 60;
    /** As the client numbers an NPC, the first of its list. */
    private static final int FISHING_SPOT_UID = 0x20000000;
    private static final int NEARLY = 3;
    /** At how many moments the splashes of a fishing spot are looked at. */
    private static final int SPLASH_PICTURES = 6;
    private static final Path PICTURES = Path.of("gl-water");

    private static final int[] pixels = new int[WIDTH * HEIGHT];
    private static final GpuCamera camera = new GpuCamera();
    private static FarSceneCache cache;

    public static void main(String[] args) throws Exception {
        boolean ran = false;
        try (ClientConfigurationFixture configuration = ClientConfigurationFixture.install()) {
            if (!FarSceneCache.exists()) System.out.println("GlWaterTest skipped, there is no cache");
            else ran = GpuTests.run("GlWaterTest", () -> {
                Files.createDirectories(PICTURES);
                try (FarSceneCache open = FarSceneCache.open()) {
                    cache = open;
                    prepare();
                    river();
                    sea();
                    openSea();
                    bank();
                    slope();
                    fishingSpot();
                    place("falls", 2511, 3457, 0, 200, 0.95);
                    place("rapids", 2505, 3466, 900, 170, 0.95);
                    place("swamp", 3190, 3180, 200, 200, 0.95);
                    place("fountain", 2532, 3155, 200, 220, 0.92);
                    check(GpuRenderer.available(), "nothing failed: " + GpuRenderer.status());
                } finally {
                    GpuRenderer.shutdown();
                }
            });
        }
        if (ran) System.out.println("GlWaterTest passed");
    }

    private static void prepare() {
        Drawable.putPixels(WIDTH, HEIGHT, pixels);
        ThreeDimensionalCanvas.init3D(WIDTH, HEIGHT);
        int[] heights = new int[9];
        for (int index = 0; index < heights.length; index++) {
            int angle = 128 + index * 32 + 15;
            heights[index] = (600 + angle * 3) * ThreeDimensionalCanvas.sineTable[angle] >> 16;
        }
        SceneGraph.setResizableDrawDistanceIncrease(27);
        SceneGraph.preCalcFrustrumTable(heights, WIDTH, HEIGHT, 500, 800, true);
    }

    /** The Lum with its banks, a bridge and houses. */
    private static void river() throws Exception {
        go(3239, 3246, 0, 220);
        int[] texture = picture(false, 0, false, 0);
        int[] water = picture(true, 0, false, 0);
        int[] later = picture(true, 1.5, false, 0);
        GpuTests.save(PICTURES, "river-texture", texture, WIDTH);
        GpuTests.save(PICTURES, "river-water", water, WIDTH);
        int changed = 0;
        int moved = 0;
        for (int index = 0; index < water.length; index++) {
            boolean isWater = texture[index] != water[index];
            if (isWater) changed++;
            if (water[index] == later[index]) continue;
            moved++;
            check(isWater, "only water moves, not the pixel " + index % WIDTH + "," + index / WIDTH);
        }
        check(changed > 40_000 && changed < 150_000, "the river changes, and not the land: " + changed + " pixels");
        check(moved > changed / 2, "it moves: " + moved + " of " + changed + " pixels");
        check(java.util.Arrays.equals(texture, picture(false, 1.5, false, 0)), "without it the picture is as it was");
        System.out.println("River: " + changed + " pixels changed, " + moved + " of them move");
    }

    /** Where the scene shows nothing but water, the picture is the same if the far ring draws all of it. */
    private static void sea() throws Exception {
        go(2890, 3225, 300, 200);
        for (int samples : new int[] {0, 4}) {
            int[] both = picture(true, 3, false, samples);
            int[] ring = picture(true, 3, true, samples);
            GpuTests.save(PICTURES, "sea-" + samples, both, WIDTH);
            int furthest = 0;
            int different = 0;
            for (int index = 0; index < both.length; index++) {
                int distance = GpuTests.distance(both[index], ring[index]);
                furthest = Math.max(furthest, distance);
                if (distance > NEARLY) different++;
            }
            check(different == 0, "with " + samples + " samples " + different + " pixels differ, by up to " + furthest);
            System.out.println("Sea with " + samples + " samples: scene and ring differ by at most " + furthest
                    + " of 255");
        }
    }

    /** Far from land and falls there is no foam. The camera looks away from the sun, so nothing glints either. */
    private static void openSea() throws Exception {
        go(2890, 3225, 1000, 300);
        int brightest = 0;
        for (int moment = 0; moment < 4; moment++) {
            int[] water = picture(true, 12.5 + moment, false, 0);
            if (moment == 0) GpuTests.save(PICTURES, "open-sea", water, WIDTH);
            for (int pixel : water) brightest = Math.max(brightest, pixel >> 16 & 0xff);
        }
        check(brightest > 20 && brightest < 120, "nothing on the open sea is white: " + brightest + " of 255 red");
        System.out.println("Open sea: at most " + brightest + " of 255 red");
    }

    /**
     * Water that thins out has the colour of the land where the two meet, at any brightness. The step from land to water is
     * compared with that of a map without the colours of the land, where the water stays as it is up to its edge. What
     * stands in front of deeper water does not count, because that keeps its edge.
     */
    private static void bank() throws Exception {
        try {
            for (double brightness : new double[] {0.8, 0.6, 0.9}) {
                ThreeDimensionalCanvas.initColorTable(brightness, (byte) 6);
                go(3087, 3229, 300, 230);
                int[] texture = picture(false, 2, false, 0);
                int[] thin = picture(true, 2, false, 0);
                shores(3087, 3229, null);
                int[] full = picture(true, 2, false, 0);
                GpuTests.save(PICTURES, "bank-" + brightness, thin, WIDTH);
                long[] steps = new long[2];
                int edges = 0;
                for (int index = 1; index < full.length; index++) {
                    boolean isLand = texture[index] == full[index];
                    int water = isLand ? index - 1 : index;
                    if (index % WIDTH == 0 || isLand == (texture[index - 1] == full[index - 1])
                            || thin[water] == full[water]) continue;
                    edges++;
                    steps[0] += GpuTests.distance(full[index], full[index - 1]);
                    steps[1] += GpuTests.distance(thin[index], thin[index - 1]);
                }
                String result = "Bank at " + brightness + ": " + edges + " places where land and water meet, a step of "
                        + steps[1] / Math.max(edges, 1) + " and not " + steps[0] / Math.max(edges, 1) + " of 255";
                check(edges > 400 && steps[1] < 0.4 * steps[0], result);
                System.out.println(result);
            }
        } finally {
            ThreeDimensionalCanvas.initColorTable(0.8, (byte) 6);
        }
    }

    /**
     * The scene and the ring agree on the water of a place with land and objects. Only pixels count that both draw alike
     * without detailed water, because the ring leaves the edges of objects to other pixels.
     */
    private static void place(String name, int x, int y, int yaw, int pitch, double least) throws Exception {
        go(x, y, yaw, pitch);
        int[] texture = picture(false, 2, false, 0);
        int[] ringTexture = picture(false, 2, true, 0);
        int[] both = picture(true, 2, false, 0);
        int[] ring = picture(true, 2, true, 0);
        int[] later = picture(true, 3, false, 0);
        GpuTests.save(PICTURES, name, both, WIDTH);
        GpuTests.save(PICTURES, name + "-ring", ring, WIDTH);
        int water = 0;
        int alike = 0;
        int moved = 0;
        for (int index = 0; index < both.length; index++) {
            if (GpuTests.distance(texture[index], ringTexture[index]) > NEARLY || texture[index] == both[index]) continue;
            water++;
            if (GpuTests.distance(both[index], ring[index]) <= 4 * NEARLY) alike++;
            if (both[index] != later[index]) moved++;
        }
        String result = name + ": " + water + " pixels of water, " + 100L * alike / Math.max(water, 1)
                + "% alike in scene and ring, " + 100L * moved / Math.max(water, 1) + "% moved";
        check(water > 1000 && alike >= least * water && moved > water / 2, result);
        System.out.println(result);
    }

    /** A level tile that is recorded as a slope gets its place from the plane, and looks the same. */
    private static void slope() throws Exception {
        int below = 900;
        double pitch = 2 * Math.PI * camera.pitch / 2048;
        int[][] corners = new int[4][];
        int[][] place = {{-600, 1100}, {600, 1100}, {600, 2300}, {-600, 2300}};
        for (int corner = 0; corner < 4; corner++) {
            double ahead = place[corner][1];
            corners[corner] = new int[] {place[corner][0],
                    (int) Math.round(below * Math.cos(pitch) - ahead * Math.sin(pitch)),
                    (int) Math.round(below * Math.sin(pitch) + ahead * Math.cos(pitch))};
        }
        int[][] drawn = new int[2][];
        for (int kind = 0; kind < 2; kind++) {
            boolean level = kind == 0;
            camera.detailedWater = true;
            camera.ringDistance = 0;
            check(GpuRenderer.render(pixels, WIDTH, HEIGHT, 0, true, camera, () -> {
                int height = camera.height + below;
                GpuRenderer.groundStarts(new int[][] {{height, height}, {height, level ? height : height + 8}}, 0, 0);
                triangle(corners, 0, 1, 3);
                triangle(corners, 2, 3, 1);
                GpuRenderer.groundEnds();
            }), "the tile is drawn: " + GpuRenderer.status());
            drawn[kind] = pixels.clone();
        }
        int covered = 0;
        int furthest = 0;
        for (int index = 0; index < pixels.length; index++) {
            if (drawn[0][index] != 0) covered++;
            furthest = Math.max(furthest, GpuTests.distance(drawn[0][index], drawn[1][index]));
        }
        GpuTests.save(PICTURES, "level", drawn[0], WIDTH);
        GpuTests.save(PICTURES, "slope", drawn[1], WIDTH);
        check(covered > 20_000 && furthest <= 12, "level and slope differ by " + furthest + " on " + covered + " pixels");
        System.out.println("Slope: " + covered + " pixels, at most " + furthest + " of 255 from the level one");
    }

    private static void triangle(int[][] corners, int a, int b, int c) {
        int[] x = new int[4];
        int[] y = new int[4];
        for (int corner = 0; corner < 4; corner++) {
            x[corner] = WIDTH / 2 + corners[corner][0] * ThreeDimensionalCanvas.projectionScale / corners[corner][2];
            y[corner] = HEIGHT / 2 + corners[corner][1] * ThreeDimensionalCanvas.projectionScale / corners[corner][2];
        }
        ThreeDimensionalCanvas.textureTriangle(y[a], y[b], y[c], x[a], x[b], x[c], 31, 31, 31, corners[0][0], corners[1][0],
                corners[3][0], corners[0][1], corners[1][1], corners[3][1], corners[0][2], corners[1][2], corners[3][2],
                WaterLook.SEA);
    }

    /** The shore of Draynor with a fishing spot in the sea, and then with one on the grass. */
    private static void fishingSpot() throws Exception {
        // The aquarium of Catherby has the model of a fishing spot, which the pictures without detailed water need.
        cache.files().loadModelHeaders(cache.files().objects(44, 53));
        go(3087, 3229, 300, 230);
        int[] texture = picture(false, 0, false, 0);
        int[] water = picture(true, 0, false, 0);
        check(camera.fishingSpotCount == 0, "there is no fishing spot yet");
        int triangles = GpuRenderer.trianglesDrawn();
        addFishingSpot(3086, 3227);
        int[] drops = picture(false, 0, false, 0);
        check(camera.fishingSpotCount == 0 && different(texture, drops) > 0, "without detailed water it has its drops: "
                + different(texture, drops));
        int[] splashes = picture(true, 0, false, 0);
        check(camera.fishingSpotCount == 1 && GpuRenderer.trianglesDrawn() == triangles,
                "the water shows it, and nothing draws its drops");
        GpuTests.save(PICTURES, "fishing-spot-drops", drops, WIDTH);
        GpuTests.save(PICTURES, "fishing-spot-splashes", splashes, WIDTH);
        int[][] with = new int[SPLASH_PICTURES][];
        for (int moment = 0; moment < SPLASH_PICTURES; moment++) with[moment] = picture(true, 0.4 * moment, false, 0);
        cache.game.sceneGraph.method255(1);
        boolean[] before = new boolean[pixels.length];
        int changed = 0;
        int moved = 0;
        for (int moment = 0; moment < SPLASH_PICTURES; moment++) {
            int[] without = picture(true, 0.4 * moment, false, 0);
            check(camera.fishingSpotCount == 0, "the spot is gone");
            int now = 0;
            for (int index = 0; index < without.length; index++) {
                boolean splash = with[moment][index] != without[index];
                if (splash) {
                    now++;
                    check(texture[index] != water[index], "the splashes are on water at " + index % WIDTH + ","
                            + index / WIDTH);
                    if (moment > 0 && !before[index]) moved++;
                }
                before[index] = splash;
            }
            check(now < 500, "the splashes are small: " + now + " pixels");
            changed += now;
        }
        check(changed > 60 * SPLASH_PICTURES, "they are seen: " + changed + " pixels in all pictures");
        check(moved > changed / 3, "they come up in other places: " + moved + " of " + changed);
        addFishingSpot(3086, 3227);
        check(hovered(3086, 3227), "the mouse finds the spot under the splashes");
        cache.game.sceneGraph.method255(1);

        int[] shore = picture(true, 0, false, 0);
        addFishingSpot(3090, 3227);
        int[] onLand = picture(true, 0, false, 0);
        check(camera.fishingSpotCount == 0 && different(shore, onLand) > 0, "one on land keeps its drops: "
                + different(shore, onLand));
        System.out.println("Fishing spot: " + changed + " pixels changed, " + moved + " of them move");
    }

    private static int different(int[] first, int[] second) {
        int different = 0;
        for (int index = 0; index < first.length; index++) if (first[index] != second[index]) different++;
        return different;
    }

    private static void addFishingSpot(int x, int y) {
        Npc spot = new Npc();
        spot.def = NpcDefinition.forId(316);
        spot.unitX = (x - camera.baseX) * 128 + 64;
        spot.unitY = (y - camera.baseY) * 128 + 64;
        check(cache.game.sceneGraph.method252(FISHING_SPOT_UID, spot, spot.unitX, cache.game.getFloorDrawHeight(spot.unitY,
                spot.unitX, 0), false, 0, 0, 60, spot.unitY, 0), "the scene takes the spot");
    }

    /** Whether the client finds the spot under a mouse that points at its middle, while the water shows it. */
    private static boolean hovered(int x, int y) {
        int east = (x - camera.baseX) * 128 + 64 - camera.x;
        int north = (y - camera.baseY) * 128 + 64 - camera.y;
        int down = cache.game.getFloorDrawHeight(north + camera.y, east + camera.x, 0) - camera.height;
        double yaw = 2 * Math.PI * camera.yaw / 2048;
        double pitch = 2 * Math.PI * camera.pitch / 2048;
        double right = north * Math.sin(yaw) + east * Math.cos(yaw);
        double ahead = north * Math.cos(yaw) - east * Math.sin(yaw);
        double depth = down * Math.sin(pitch) + ahead * Math.cos(pitch);
        double below = down * Math.cos(pitch) - ahead * Math.sin(pitch);
        Model.mouseX = ThreeDimensionalCanvas.halfParentWidth
                + (int) (right * ThreeDimensionalCanvas.projectionScale / depth);
        Model.mouseY = ThreeDimensionalCanvas.halfParentHeight
                + (int) (below * ThreeDimensionalCanvas.projectionScale / depth);
        Model.isPickingEnabled = true;
        Model.hoveredCount = 0;
        try {
            picture(true, 0, false, 0);
            for (int index = 0; index < Model.hoveredCount; index++)
                if (Model.hoveredModels[index] == FISHING_SPOT_UID) return true;
            return false;
        } finally {
            Model.isPickingEnabled = false;
            Model.hoveredCount = 0;
        }
    }

    /** Builds the scene, the ring and the shores around a tile and looks at it. */
    private static void go(int x, int y, int yaw, int pitch) {
        int chunkX = x >> 3;
        int chunkY = y >> 3;
        cache.loadRegion(chunkX, chunkY);
        int padding = FarRingLifecycle.padding(RING);
        GpuRenderer.setFarRing(cache.game.buildFarRing(chunkX, chunkY, padding));
        shores(x, y, cache.game.sceneGraph);
        int baseX = (chunkX - 6) * 8;
        int baseY = (chunkY - 6) * 8;
        int ground = cache.game.intGroundArray[0][x - baseX][y - baseY];
        cache.game.updateCamera94(ground - 50, (x - baseX) * 128 + 64, pitch, 600 + pitch * 3, yaw, (y - baseY) * 128 + 64,
                (byte) -103);
        camera.set(cache.game.anInt1216, cache.game.anInt1217, cache.game.anInt1218, cache.game.anInt1220,
                cache.game.anInt1219, 3, baseX, baseY);
        camera.fogDepth = 10;
        camera.skyColour = 0x73b4ce;
    }

    /** @param land the scene that has the colours of the land, or null for none. */
    private static void shores(int x, int y, SceneGraph land) {
        GpuRenderer.setShores(ShoreMap.ofMap(cache.files(), x >> 3, y >> 3, FarRingLifecycle.padding(RING), land));
    }

    /** @param ringOnly whether the scene draws nothing, so that the ring shows through. */
    private static int[] picture(boolean detailedWater, double seconds, boolean ringOnly, int samples) {
        camera.detailedWater = detailedWater;
        camera.waterSeconds = seconds;
        camera.ringDistance = RING;
        SceneGraph.setFarRingDrawn(true);
        boolean drawn = GpuRenderer.render(pixels, WIDTH, HEIGHT, samples, true, camera, () -> {
            if (!ringOnly)
                cache.game.sceneGraph.method280(camera.x, 3, 0, camera.height, camera.y, camera.yaw, camera.pitch);
        });
        SceneGraph.setFarRingDrawn(false);
        check(drawn, "the GPU draws: " + GpuRenderer.status());
        return pixels.clone();
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
