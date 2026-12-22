import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import luna.ClientConfigurationFixture;

/**
 * Checks when the client builds the world around its scene, when it lets go of it, and that a build that goes wrong leaves
 * the game as it was. First with a clock and a builder of the fixture's own, then with the real {@code client.loadRegion}
 * and the real frames of a client on the real cache. Needs no GPU.
 */
public final class FarRingLifecycleTest {

    private static final int LUMBRIDGE_X = 3222 >> 3;
    private static final int LUMBRIDGE_Y = 3218 >> 3;
    private static final int FALADOR_X = 2965 >> 3;
    private static final int FALADOR_Y = 3380 >> 3;

    /** What each build was asked for, and what went wrong in it if anything should. */
    private static final List<String> builds = new ArrayList<>();
    private static Throwable failure;
    /** The ring of the last build. */
    private static WeakReference<FarRing> last;
    private static boolean lastWasGone;
    /** Whether there was still a ring when another one was built. */
    private static boolean overlapping;

    private static long millis;
    private static FarRingLifecycle rings;
    private static Backend backend;

    public static void main(String[] args) throws Exception {
        try (ClientConfigurationFixture fixture = ClientConfigurationFixture.install()) {
            wanted();
            paddings();
            nothingWhileOff();
            drag();
            drops();
            loading();
            oneAtATime();
            failures();
            timed();
            if (FarSceneCache.exists()) {
                try (FarSceneCache cache = FarSceneCache.open()) {
                    client(cache);
                }
            } else {
                System.out.println("The part of FarRingLifecycleTest with the client skipped, there is no cache");
            }
        } finally {
            GpuRenderer.setBackend(null);
        }
        check(!overlapping, "a ring is let go of before the next one is built");
        System.out.println("FarRingLifecycleTest passed");
    }

    /** Starts over without a ring. */
    private static void reset() {
        backend = new Backend();
        // The client closes the backend whenever the GPU renderer is not wanted, and opens another one later.
        GpuRenderer.setOpener(() -> backend);
        builds.clear();
        failure = null;
        last = null;
        lastWasGone = true;
        rings = new FarRingLifecycle(FarRingLifecycleTest::build, () -> millis * 1_000_000);
    }

    private static FarRing build(int chunkX, int chunkY, int padding) {
        builds.add(chunkX + "," + chunkY + " +" + padding);
        // Not thrown here, because the client catches whatever a build throws.
        overlapping |= ring() != null;
        lastWasGone = last == null || last.get() == null;
        if (failure instanceof Error error) throw error;
        if (failure != null) throw (RuntimeException) failure;
        FarRing.Builder builder = new FarRing.Builder().chunk(chunkX, chunkY).terrain(0, 0).gouraud(0, 0);
        for (int corner = 0; corner < 3; corner++) builder.vertex(corner, 0, corner * corner, 0);
        FarRing ring = builder.build();
        last = new WeakReference<>(ring);
        return ring;
    }

    /** The ring that the renderer keeps for its backends. */
    private static FarRing ring() {
        try {
            Field field = GpuRenderer.class.getDeclaredField("farRing");
            field.setAccessible(true);
            return (FarRing) field.get(null);
        } catch (ReflectiveOperationException missing) {
            throw new AssertionError("the renderer keeps no ring", missing);
        }
    }

    /** Frames, 20 milliseconds apart, of a client that has its scene. */
    private static void frames(int count, int distance) {
        for (int frame = 0; frame < count; frame++) {
            millis += 20;
            rings.update(distance, true, 400, 402);
        }
    }

    /** Only one combination of the seven conditions gives a distance, and that is the one of the setting. */
    private static void wanted() {
        for (int conditions = 0; conditions < 128; conditions++) {
            boolean[] is = new boolean[7];
            for (int condition = 0; condition < 7; condition++) is[condition] = (conditions >> condition & 1) != 0;
            for (int distance : new int[] {0, 60, 150})
                check(FarRingLifecycle.wantedDistance(is[0], is[1], is[2], is[3], distance, is[4], is[5], is[6])
                        == (conditions == 0b0001111 ? distance : 0), "conditions " + Integer.toBinaryString(conditions));
        }
    }

    /** At a corner of the scene that is as close to the player as it gets, the ring still reaches the distance. */
    private static void paddings() {
        int[] expected = {48, 56, 64, 80, 88, 96, 104, 120, 128, 136};
        for (int step = 0; step < expected.length; step++)
            check(FarRingLifecycle.padding(60 + step * 10) == expected[step], "the padding for " + (60 + step * 10)
                    + " tiles is " + FarRingLifecycle.padding(60 + step * 10));
    }

    private static void nothingWhileOff() {
        reset();
        rings.sceneLoaded(0, 400, 402);
        frames(200, 0);
        check(builds.isEmpty() && ring() == null && rings.ringDistance(0) == 0, "off means nothing is done: " + builds);
    }

    private static void drag() {
        reset();
        rings.sceneLoaded(100, 400, 402);
        check(builds.equals(List.of("400,402 +88")) && ring() != null && rings.ringDistance(100) == 100,
                "a scene gets its ring at once: " + builds);
        frames(100, 100);
        check(builds.size() == 1, "and keeps it");
        FarRing first = ring();
        // A slow drag. No step lasts half a second.
        for (int distance : new int[] {110, 120, 130, 120, 130, 140}) frames(24, distance);
        check(builds.size() == 1 && ring() == first && rings.ringDistance(140) == 100 && rings.ringDistance(90) == 90,
                "a drag builds nothing, and the ring is drawn as far as it goes: " + builds);
        frames(1, 140);
        check(builds.size() == 1, "nor does it 480 milliseconds after its last step");
        frames(1, 140);
        check(builds.equals(List.of("400,402 +88", "400,402 +128")) && ring() != first, "but it does after 500: "
                + builds);
        frames(200, 140);
        check(builds.size() == 2, "once");
        for (int distance : new int[] {130, 120, 130}) frames(5, distance);
        frames(100, 140);
        check(builds.size() == 2, "back at the same distance the ring still fits: " + builds);
    }

    /** Whatever makes the wanted distance 0 drops the ring with the next frame, and it comes back half a second later. */
    private static void drops() {
        reset();
        rings.sceneLoaded(60, 400, 402);
        for (int round = 1; round <= 3; round++) {
            frames(1, 0);
            check(ring() == null && rings.ringDistance(60) == 0, "the ring is gone");
            frames(40, 0);
            frames(24, 60);
            check(builds.size() == round && rings.ringDistance(60) == 0, "nothing is drawn before it is built: " + builds);
            frames(30, 60);
            check(builds.size() == round + 1 && ring() != null && rings.ringDistance(60) == 60, "the ring is back");
        }
        // The connection was lost, and the client logs in again to the same scene without loading it.
        rings.drop();
        check(ring() == null, "a ring can be dropped between two frames");
        frames(25, 60);
        check(ring() == null, "it is not built at once, because the server may send another region first");
        frames(1, 60);
        check(ring() != null && lastWasGone, "then it is, when the old one is not in memory any more");
    }

    /** While the map files of the next region are on their way, there is no scene to build around. */
    private static void loading() {
        reset();
        for (int frame = 0; frame < 100; frame++) {
            millis += 20;
            rings.update(60, false, 410, 402);
        }
        check(builds.isEmpty(), "nothing is built before the scene is: " + builds);
        rings.sceneLoaded(60, 410, 402);
        rings.sceneLoaded(60, 416, 402);
        check(builds.equals(List.of("410,402 +48", "416,402 +48")), "every scene gets its own ring: " + builds);
        rings.sceneLoaded(0, 416, 402);
        check(ring() == null && builds.size() == 2, "a scene that must not have one gets none");
    }

    /** A ring is so large that the old one has to be freed before the next is built. */
    private static void oneAtATime() {
        reset();
        rings.sceneLoaded(60, 400, 402);
        rings.sceneLoaded(60, 410, 402);
        check(builds.size() == 2 && lastWasGone, "also if the client did not collect the garbage before");
        frames(50, 100);
        check(builds.size() == 3 && lastWasGone, "the old ring is not in memory any more when the next one is built");
        frames(1, 0);
        check(last.get() == null, "nor is it once it is turned off");
    }

    private static void failures() {
        for (Throwable thrown : new Throwable[] {new IllegalStateException("broken"), new OutOfMemoryError("no room"),
                new StackOverflowError(), new NoClassDefFoundError("gone")}) {
            reset();
            rings.sceneLoaded(60, 400, 402);
            failure = thrown;
            List<String> lines = errorsOf(() -> {
                rings.sceneLoaded(60, 410, 402);
                check(ring() == null && rings.ringDistance(60) == 0, "a failed build leaves no ring");
                frames(500, 60);
            });
            check(builds.size() == 2 && lines.size() == 1 && lines.get(0).contains(thrown.toString()),
                    "it is tried once and gives one line: " + builds + lines);
            lines = errorsOf(() -> frames(100, 70));
            check(builds.size() == 3 && lines.size() == 1, "another distance is another try: " + builds + lines);
            failure = null;
            rings.sceneLoaded(70, 416, 402);
            check(ring() != null && rings.ringDistance(70) == 70, "the next scene has a ring again");
        }
        reset();
        failure = new IllegalStateException("broken");
        errorsOf(() -> rings.sceneLoaded(60, 400, 402));
        failure = null;
        frames(1, 0);
        frames(50, 60);
        check(builds.size() == 2 && ring() != null, "turning it off and on is another try too: " + builds);
    }

    private static void timed() {
        reset();
        ClientPerformance.start(10, "far", 50, "", "");
        rings.sceneLoaded(60, 400, 402);
        failure = new OutOfMemoryError("no room");
        errorsOf(() -> rings.sceneLoaded(60, 410, 402));
        rings.sceneLoaded(0, 410, 402);
        ClientPerformance.stop();
        String json = ClientPerformance.json();
        check(json.contains("\"farSceneBuild\":{\"samples\":2,"), "each build is a sample: "
                + json.substring(json.indexOf("gpuDrawing")).substring(0, 300));
    }

    /** The real client: its own loadRegion, frames and logout, first with the fixture's builder and then with its own. */
    private static void client(FarSceneCache cache) throws ReflectiveOperationException {
        client game = cache.game;
        JagImageProducer view = new JagImageProducer(1200, 800, null);
        set(game, "gameViewportImage", view);
        ThreeDimensionalCanvas.init3D(1200, 800);
        set(game, "gameViewportOffsets", ThreeDimensionalCanvas.lineOffsets);
        SceneGraph.preCalcFrustrumTable(new int[] {700, 750, 800, 850, 900, 950, 1000, 1050, 1100}, 1200, 800, 500, 800, true);
        ClientLayout fixed = game.layout;
        ClientLayout resizable = ClientLayout.create(true, 1200, 800);
        game.layout = resizable;
        client.settings.gpuRenderer = true;
        client.settings.farDrawDistance = 0;
        client.settings.fogDepth = 7;
        client.settings.skyColour = 0x123456;
        client.thisPlayer = new Player();
        client.thisPlayer.unitY = 52 * 128 + 64;
        game.isLoggedIn = true;
        reset();
        game.farRing = rings;

        load(cache, LUMBRIDGE_X, LUMBRIDGE_Y);
        frame(game, 0);
        check(builds.isEmpty() && backend.changes == 0, "with the setting off the client builds nothing: " + builds);
        client.settings.farDrawDistance = 60;
        load(cache, LUMBRIDGE_X, LUMBRIDGE_Y);
        check(builds.equals(List.of(LUMBRIDGE_X + "," + LUMBRIDGE_Y + " +48")), "a region gets its ring: " + builds);
        frame(game, 60);
        check(backend.fogDepth == 7 && backend.skyColour == 0x123456 && backend.baseX == game.topLeftTileX,
                "the camera has the fog, the sky and the scene");
        sky(game);
        clicks(game);
        load(cache, LUMBRIDGE_X + 4, LUMBRIDGE_Y);
        check(builds.size() == 2 && lastWasGone, "the ring of the last region is freed before the next is built");

        // Everything that must drop it, and what brings it back.
        around(game, "fixed mode", () -> game.layout = fixed, () -> game.layout = resizable);
        around(game, "the GPU renderer off", () -> client.settings.gpuRenderer = false, () -> client.settings.gpuRenderer = true);
        around(game, "the setting off", () -> client.settings.farDrawDistance = 0, () -> client.settings.farDrawDistance = 60);
        around(game, "low memory", () -> Region.lowMemory = true, () -> Region.lowMemory = false);
        around(game, "a constructed map", () -> game.aBoolean1163 = true, () -> game.aBoolean1163 = false);
        around(game, "Tutorial Island", () -> game.aBoolean1067 = true, () -> game.aBoolean1067 = false);
        // The error screen stands for the login screen, because it needs the least.
        around(game, "a frame without a player", () -> {
            game.isLoggedIn = false;
            game.aBoolean1016 = true;
        }, () -> {
            game.isLoggedIn = true;
            game.aBoolean1016 = false;
        });

        game.method124(true);
        check(!game.isLoggedIn && ring() == null, "a logout drops the ring before the next frame");
        // It empties the scene too, and the next login loads one.
        game.isLoggedIn = true;
        load(cache, LUMBRIDGE_X, LUMBRIDGE_Y);
        frame(game, 60);
        boolean[] kept = {true};
        cache.reconnecting(() -> {
            kept[0] = ring() != null;
            game.isLoggedIn = true;
        });
        game.method59(1);
        check(!kept[0], "a lost connection drops the ring before the client waits for the server");
        frame(game, 0);
        millis += 500;
        frame(game, 60);
        check(lastWasGone, "the old ring is freed before it is built again");

        // A renderer that fails while it draws. Nothing brings it back in this session.
        reset();
        game.farRing = rings;
        load(cache, LUMBRIDGE_X, LUMBRIDGE_Y);
        backend.failure = new IllegalStateException("the driver is gone");
        errorsOf(() -> frame(game, -1));
        check(!GpuRenderer.available(), "the renderer is off");
        millis += 1000;
        game.repaintGame();
        load(cache, LUMBRIDGE_X, LUMBRIDGE_Y);
        check(builds.size() == 1 && rings.ringDistance(60) == 0, "nothing is built for a renderer that failed: " + builds);

        for (Throwable thrown : new Throwable[] {new IllegalStateException("broken"), new OutOfMemoryError("no room")}) {
            reset();
            game.farRing = rings;
            failure = thrown;
            List<String> lines = errorsOf(() -> load(cache, LUMBRIDGE_X, LUMBRIDGE_Y));
            frame(game, 0);
            check(builds.size() == 1 && lines.size() == 1, "the region loads and is drawn without a ring: " + lines);
        }
        realBuilds(cache);
    }

    /** The sky and the fog follow the settings from frame to frame, and the sky the place of the player, with the same ring. */
    private static void sky(client game) {
        int built = builds.size();
        int changes = backend.changes;
        client.settings.fogDepth = 0;
        client.settings.skyColour = 0x654321;
        frame(game, 60);
        check(backend.fogDepth == 0 && backend.skyColour == 0x654321, "the next frame has the new fog and sky");
        int base = game.topLeftTileY;
        int camera = game.anInt1218;
        // The player is on tile 52 of the scene, and the camera further south and then further north.
        for (int[] place : new int[][] {{4199, 0x654321}, {4200, 0}, {9600, 0}, {3218, 0x654321}}) {
            for (int tiles : new int[] {-20, 0, 20}) {
                game.topLeftTileY = place[0] - 52;
                game.anInt1218 = (52 + tiles) * 128;
                frame(game, 60);
                check(backend.skyColour == place[1], "the sky of a player at y " + place[0] + " is "
                        + Integer.toHexString(backend.skyColour) + " with the camera " + tiles + " tiles north");
            }
        }
        game.topLeftTileY = base;
        game.anInt1218 = camera;
        client.settings.farDrawDistance = 0;
        frame(game, 0);
        check(backend.skyColour == 0, "without a ring the sky is black");
        client.settings.farDrawDistance = 60;
        millis += 1000;
        frame(game, 0);
        millis += 500;
        frame(game, 60);
        check(builds.size() == built + 1 && backend.changes == changes + 2, "only turning the ring off and on builds one: "
                + builds);
        builds.remove(builds.size() - 1);
        client.settings.fogDepth = 7;
        client.settings.skyColour = 0x123456;
    }

    /**
     * A click finds the same tile and the same models with a ring as without one, although the scene draws only 25 tiles
     * beside a ring, and the picture of that frame has the same triangles as any other.
     */
    private static void clicks(client game) {
        int[] camera = {game.anInt1216, game.anInt1217, game.anInt1218, game.anInt1219, game.anInt1220};
        SceneGraph.setResizableDrawDistanceIncrease(27);
        game.anInt1216 = game.anInt1218 = 52 * 128 + 64;
        game.anInt1217 = game.intGroundArray[0][52][52] - 1500;
        int furthest = 0;
        int models = 0;
        int compared = 0;
        for (int yaw = 0; yaw < 2048; yaw += 512) {
            game.anInt1220 = yaw;
            game.anInt1219 = 150 + yaw / 16;
            int farX = -1;
            int farY = -1;
            for (int x = 0; x < 1200; x += 171) {
                for (int y = 3; y < 800; y += 79) {
                    client.settings.farDrawDistance = 0;
                    String expected = click(game, x, y);
                    client.settings.farDrawDistance = 60;
                    check(click(game, x, y).equals(expected), "a click on " + x + "," + y + " with yaw " + yaw
                            + " finds " + expected + " beside a ring too");
                    if (Model.hoveredCount > 0) models++;
                    if (SceneGraph.anInt485 == -1) continue;
                    int away = Math.max(Math.abs(SceneGraph.anInt485 - 52), Math.abs(SceneGraph.anInt486 - 52));
                    furthest = Math.max(furthest, away);
                    if (away <= 25) continue;
                    farX = x;
                    farY = y;
                }
            }
            if (farX == -1) continue;
            compared++;
            click(game, farX, farY);
            int clicked = GpuRenderer.trianglesDrawn();
            byte[] tiles = SceneGraph.admittedTiles().clone();
            Model.hoveredCount = 0;
            game.drawWorldScene(3);
            check(GpuRenderer.trianglesDrawn() == clicked && Arrays.equals(SceneGraph.admittedTiles(), tiles),
                    "a click far away changes nothing in the picture");
        }
        check(furthest > 40 && models > 10 && compared > 2, "the clicks reach far and hit things: " + furthest + ", "
                + models + ", " + compared);
        SceneGraph.anInt485 = -1;
        game.anInt1216 = camera[0];
        game.anInt1217 = camera[1];
        game.anInt1218 = camera[2];
        game.anInt1219 = camera[3];
        game.anInt1220 = camera[4];
    }

    /** Draws a frame for a click on this point of the view and gives the tile and the models it finds. */
    private static String click(client game, int x, int y) {
        Model.isPickingEnabled = true;
        Model.hoveredCount = 0;
        Model.mouseX = x;
        Model.mouseY = y;
        game.sceneGraph.method279(0, x, y);
        game.drawWorldScene(3);
        check(!SceneGraph.aBoolean482, "the click is dealt with");
        return SceneGraph.anInt485 + "," + SceneGraph.anInt486 + " and the models "
                + Arrays.toString(Arrays.copyOf(Model.hoveredModels, Model.hoveredCount));
    }

    /** The client's own builder. A ring of 150 tiles around Falador is larger than the memory a fixture gets. */
    private static void realBuilds(FarSceneCache cache) {
        client game = cache.game;
        reset();
        game.farRing = new FarRingLifecycle(game::buildFarRing, () -> millis * 1_000_000);
        load(cache, LUMBRIDGE_X, LUMBRIDGE_Y);
        check(ring() != null && ring().triangles() > 1_000_000, "the client builds the real ring");
        List<FarRing.Chunk> chunks = ring().chunks();
        check(chunks.stream().mapToInt(FarRing.Chunk::x).min().orElseThrow() == LUMBRIDGE_X - 12
                && chunks.stream().mapToInt(FarRing.Chunk::x).max().orElseThrow() == LUMBRIDGE_X + 12
                && chunks.stream().mapToInt(FarRing.Chunk::y).min().orElseThrow() == LUMBRIDGE_Y - 12
                && chunks.stream().mapToInt(FarRing.Chunk::y).max().orElseThrow() == LUMBRIDGE_Y + 12,
                "it reaches six chunks further than the scene on each side");
        chunks = null;
        frame(game, 60);
        check(cache.fetcher.method333() == 0, "it asks the server for nothing");

        long room = Runtime.getRuntime().maxMemory();
        if (room > 700_000_000L) {
            System.out.println("The part with too little memory skipped, it needs a heap of 512 MB");
            return;
        }
        client.settings.farDrawDistance = 150;
        long started = System.nanoTime();
        List<String> lines = errorsOf(() -> load(cache, FALADOR_X, FALADOR_Y));
        System.out.printf("With %d MB the client says after %d ms: %s%n", room >> 20, (System.nanoTime() - started) / 1_000_000,
                lines);
        check(lines.size() == 1 && lines.get(0).contains("OutOfMemoryError") && ring() == null,
                "a lack of memory leaves the client without a ring");
        frame(game, 0);
        check(Model.modelProvider == cache.fetcher && !Region.keepColourOffsets, "the client builds as before afterwards");
        client.settings.farDrawDistance = 60;
        load(cache, LUMBRIDGE_X, LUMBRIDGE_Y);
        check(ring() != null && ring().triangles() > 1_000_000, "the next region has its ring again");
        frame(game, 60);
    }

    /** Leaves a state in which the ring is wanted, and comes back. */
    private static void around(client game, String name, Runnable leave, Runnable comeBack) {
        check(ring() != null, "there is a ring before " + name);
        int before = builds.size();
        leave.run();
        millis += 20;
        game.repaintGame();
        check(ring() == null, name + " drops the ring");
        millis += 5000;
        game.repaintGame();
        check(builds.size() == before && ring() == null, name + " builds none");
        comeBack.run();
        game.repaintGame();
        check(builds.size() == before, "nothing is built at once after " + name);
        millis += 500;
        frame(game, 60);
        check(builds.size() == before + 1 && ring() != null, "the ring is back after " + name);
    }

    /** A frame of the client that shows the world. The ring is drawn this far, unless it is -1 and the frame fails. */
    private static void frame(client game, int distance) {
        int before = backend.pictures;
        game.repaintGame();
        if (distance == -1) return;
        check(backend.pictures == before + 1, "the GPU draws the frame: " + GpuRenderer.status());
        check(backend.ringDistance == distance, "the ring is drawn " + backend.ringDistance + " tiles far, not " + distance);
    }

    private static void load(FarSceneCache cache, int chunkX, int chunkY) {
        cache.game.loadingStage = 2;
        cache.loadRegion(chunkX, chunkY);
        cache.game.topLeftTileX = cache.game.nextTopLeftTileX;
        cache.game.topLeftTileY = cache.game.nextTopLeftTileY;
        set(cache.game, "anInt1216", 52 * 128);
        set(cache.game, "anInt1217", -1200);
        set(cache.game, "anInt1218", 52 * 128);
        set(cache.game, "anInt1219", 200);
    }

    private static void set(client game, String name, Object value) {
        try {
            Field field = client.class.getDeclaredField(name);
            field.setAccessible(true);
            field.set(game, value);
        } catch (ReflectiveOperationException missing) {
            throw new AssertionError("the client has no " + name, missing);
        }
    }

    /** The lines that the work prints as errors. */
    private static List<String> errorsOf(Runnable work) {
        PrintStream real = System.err;
        ByteArrayOutputStream text = new ByteArrayOutputStream();
        System.setErr(new PrintStream(text, true));
        try {
            work.run();
        } finally {
            System.setErr(real);
        }
        return text.toString().lines().toList();
    }

    /** Keeps the ring and what the last picture was asked for. */
    private static final class Backend implements GpuBackend {

        private FarRing ring;
        /** How often a ring was given or taken away. */
        private int changes;
        private int pictures;
        private int ringDistance;
        private int fogDepth;
        private int skyColour;
        private int baseX;
        private RuntimeException failure;

        @Override
        public String vendor() {
            return "Fake";
        }

        @Override
        public String renderer() {
            return "Fake 9000";
        }

        @Override
        public String version() {
            return "3.3.0 fake";
        }

        @Override
        public int maxSamples() {
            return 16;
        }

        @Override
        public int samplesInUse() {
            return 0;
        }

        @Override
        public void draw(GpuTriangleStream stream, int width, int height, int samples, boolean removeBanding, int centreX,
                int centreY, int projectionScale, GpuCamera camera, int[] target) {
            if (failure != null) throw failure;
            check(stream.triangles() > 1000, "the client's own scene is drawn too");
            check(camera.ringDistance == 0 || ring != null, "no ring is asked for without one");
            pictures++;
            ringDistance = camera.ringDistance;
            fogDepth = camera.fogDepth;
            skyColour = camera.skyColour;
            baseX = camera.baseX;
        }

        @Override
        public void setFarRing(FarRing ring) {
            this.ring = ring;
            changes++;
        }

        @Override
        public void textureChanged(int id) {
        }

        @Override
        public void paletteChanged() {
        }

        @Override
        public void close() {
            ring = null;
        }
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
