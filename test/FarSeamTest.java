import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.lang.reflect.Field;
import java.lang.reflect.Proxy;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

import luna.ClientConfigurationFixture;

/**
 * Verifies where the classic scene and the {@link FarRing} meet: which tiles the scene says it drew, the sums the ring
 * counts them with, that every object of the real map is drawn by exactly one of the two, and that the scene keeps to its
 * classic range exactly as long as a ring is drawn.
 *
 * <p>The rule of the ring is written down here a second time, in Java. {@code GlFarRingTest} checks the shader.</p>
 */
public final class FarSeamTest {

    private static final int SIDE = 104;
    private static final int PLANES = 4;
    private static final int CLASSIC_RADIUS = 25;
    private static final int WIDTH = 1210;
    private static final int HEIGHT = 833;
    /** The chunks of Lumbridge, Varrock, Falador, the bridge over the Lum, Draynor and the Wilderness. */
    private static final int[][] PLACES = {{402, 402}, {401, 428}, {370, 422}, {406, 404}, {385, 406}, {387, 462}};

    /** Takes the place of a model and remembers whether it would have been drawn. */
    private static final class Seen extends Entity {

        private boolean drawn;
        /** Whether it is a decoration on a wall, which only shows from one side. */
        private boolean oneSided;
        /** How far away it was. */
        private int depth;

        @Override
        public void render(int yaw, int sinPitch, int cosPitch, int sinYaw, int cosYaw, int x, int height, int y, int uid) {
            render(yaw, sinPitch, cosPitch, sinYaw, cosYaw, x, height, y, uid, 3500, true);
        }

        /** Leaves out what is too far away, as {@code Model.render} does. */
        @Override
        public void render(int yaw, int sinPitch, int cosPitch, int sinYaw, int cosYaw, int x, int height, int y, int uid,
                int farClip, boolean allowPicking) {
            depth = height * sinPitch + (y * cosYaw - x * sinYaw >> 16) * cosPitch >> 16;
            drawn |= depth < farClip;
        }
    }

    private record Camera(int x, int height, int y, int yaw, int pitch, int renderPlane) {

        void draw(SceneGraph scene) {
            scene.method280(x, renderPlane, 0, height, y, yaw, pitch);
        }
    }

    /** What stands on the same tiles of the same plane, in world tiles. */
    private record Place(int minX, int minY, int maxX, int maxY, int plane) { }

    private static int[] pixels;

    public static void main(String[] args) throws Exception {
        try (ClientConfigurationFixture configuration = ClientConfigurationFixture.install()) {
            pixels = new int[WIDTH * HEIGHT];
            Drawable.putPixels(WIDTH, HEIGHT, pixels);
            ThreeDimensionalCanvas.init3D(WIDTH, HEIGHT);
            SceneGraph.setResizableDrawDistanceIncrease(27);
            view(WIDTH, true);
            mask();
            sums();
            range();
            frames();
            groundOfRing();
            if (FarSceneCache.exists()) realMap();
            else System.out.println("The real map skipped, there is no cache");
        }
        System.out.println("FarSeamTest passed");
    }

    private static void view(int width, boolean resizable) {
        int[] heights = new int[9];
        for (int index = 0; index < heights.length; index++) {
            int angle = 128 + index * 32 + 15;
            heights[index] = (600 + angle * 3) * ThreeDimensionalCanvas.sineTable[angle] >> 16;
        }
        SceneGraph.preCalcFrustrumTable(heights, width, HEIGHT, 500, 800, resizable);
    }

    /**
     * The mask is 1 where the object on a tile was drawn and 0 everywhere else, for one camera after the other. Some tiles
     * are missing, some have a higher logical plane, some lie far below and some are bridges.
     */
    private static void mask() {
        Random random = new Random(59);
        SceneGraph scene = scene(random);
        SceneGraph.setFarRingDrawn(true);
        int most = 0;
        int bridges = 0;
        int atTheEdge = 0;
        for (int count = 0; count < 300; count++) {
            Camera camera = camera(random, count % 3 == 0 ? 0 : 16, -1200, random.nextInt(4));
            forget(scene);
            camera.draw(scene);
            byte[] admitted = SceneGraph.admittedTiles();
            check(admitted.length == PLANES * SIDE * SIDE, "there is one entry for each tile");
            int drawn = 0;
            for (int plane = 0; plane < PLANES; plane++) {
                for (int x = 0; x < SIDE; x++) {
                    for (int y = 0; y < SIDE; y++) {
                        Tile tile = scene.tiles[plane][x][y];
                        boolean seen = tile != null && ((Seen) tile.class5[0].entity).drawn;
                        int entry = admitted[(plane * SIDE + x) * SIDE + y];
                        check(entry == (seen ? 1 : 0), "tile " + plane + "," + x + "," + y + " is " + entry
                                + " and was " + (seen ? "" : "not ") + "drawn from " + camera);
                        if (!seen) continue;
                        drawn++;
                        if (x == 0 || y == 0 || x == SIDE - 1 || y == SIDE - 1) atTheEdge++;
                        check(Math.abs(x - camera.x / 128) <= CLASSIC_RADIUS
                                && Math.abs(y - camera.y / 128) <= CLASSIC_RADIUS, "it is within 25 tiles");
                        if (tile.aClass50_Sub3_1419 == null) continue;
                        bridges++;
                        check(((Seen) tile.aClass50_Sub3_1419.class5[0].entity).drawn,
                                "what is under a bridge is drawn with the tile of the bridge");
                    }
                }
            }
            most = Math.max(most, drawn);
        }
        SceneGraph.setFarRingDrawn(false);
        check(SceneGraph.admittedTiles() == null, "nothing is written down without a ring");
        check(most > 500 && bridges > 100 && atTheEdge > 100, "the cameras see enough: " + most + ", " + bridges + ", "
                + atTheEdge);
        System.out.println("Mask: right for 300 cameras in a row, with up to " + most + " tiles, " + bridges
                + " times a bridge and " + atTheEdge + " times a tile at the edge of the scene");
    }

    private static SceneGraph scene(Random random) {
        int[][][] heights = new int[PLANES][SIDE + 1][SIDE + 1];
        for (int plane = 0; plane < PLANES; plane++)
            for (int[] row : heights[plane])
                for (int y = 0; y < row.length; y++) row[y] = random.nextInt(50) == 0 ? 3000 : -240 * plane;
        SceneGraph scene = new SceneGraph(heights, SIDE, PLANES, SIDE, (byte) 5);
        for (int plane = PLANES - 1; plane >= 0; plane--) {
            for (int x = 0; x < SIDE; x++) {
                for (int y = 0; y < SIDE; y++) {
                    if (scene.tiles[plane][x][y] == null && plane > 0 && random.nextInt(4) == 0) continue;
                    check(scene.method251(plane, 1, y, new Seen(), (byte) 0, 0, x, -1, 1, 0, 0x40000000 | y << 7 | x),
                            "an object fits on the tile");
                    scene.tiles[plane][x][y].anInt1411 = random.nextInt(5) == 0 ? random.nextInt(4) : plane;
                }
            }
        }
        for (int count = 0; count < 500; count++) {
            int x = random.nextInt(SIDE);
            int y = random.nextInt(SIDE);
            if (scene.tiles[1][x][y] != null && scene.tiles[0][x][y].aClass50_Sub3_1419 == null) scene.method243(true, x, y);
        }
        return scene;
    }

    /** @param edge how many tiles it stays away from the edge of the scene. */
    private static Camera camera(Random random, int edge, int height, int renderPlane) {
        int room = (SIDE - 2 * edge) * 128;
        return new Camera(edge * 128 + random.nextInt(room), height, edge * 128 + random.nextInt(room),
                random.nextInt(2048), 128 + random.nextInt(256), renderPlane);
    }

    private static void forget(SceneGraph scene) {
        for (Tile[][] plane : scene.tiles) {
            for (Tile[] row : plane) {
                for (Tile tile : row) {
                    if (tile == null) continue;
                    ((Seen) tile.class5[0].entity).drawn = false;
                    if (tile.aClass50_Sub3_1419 != null) ((Seen) tile.aClass50_Sub3_1419.class5[0].entity).drawn = false;
                }
            }
        }
    }

    /** The sums give the number of drawn tiles in any rectangle, also at the edges of the scene and of a plane. */
    private static void sums() {
        Random random = new Random(105);
        int[] sums = new int[PLANES * GpuCamera.DRAWN_SIDE * GpuCamera.DRAWN_SIDE];
        Arrays.fill(sums, 12345);
        // The first row and column are never written, because they are always 0.
        for (int plane = 0; plane < PLANES; plane++)
            for (int index = 0; index <= SIDE; index++) {
                sums[plane * GpuCamera.DRAWN_SIDE * GpuCamera.DRAWN_SIDE + index] = 0;
                sums[(plane * GpuCamera.DRAWN_SIDE + index) * GpuCamera.DRAWN_SIDE] = 0;
            }
        for (int density : new int[] {1, 2, 50, 10_000, 2}) {
            byte[] mask = new byte[PLANES * SIDE * SIDE];
            for (int index = 0; index < mask.length; index++) mask[index] = (byte) (random.nextInt(density) == 0 ? 1 : 0);
            GpuRenderer.sumUp(mask, sums);
            for (int count = 0; count < 4000; count++) {
                int plane = random.nextInt(PLANES);
                int[] x = {end(random), end(random)};
                int[] y = {end(random), end(random)};
                Arrays.sort(x);
                Arrays.sort(y);
                int expected = 0;
                for (int tileX = x[0]; tileX <= x[1]; tileX++)
                    for (int tileY = y[0]; tileY <= y[1]; tileY++) expected += mask[(plane * SIDE + tileX) * SIDE + tileY];
                int counted = count(sums, plane, x[0], y[0], x[1], y[1]);
                check(counted == expected, "plane " + plane + " has " + expected + " tiles in " + Arrays.toString(x)
                        + Arrays.toString(y) + ", not " + counted);
            }
        }
        System.out.println("Sums: right for 20,000 rectangles, many of them at the edges");
    }

    private static int end(Random random) {
        return switch (random.nextInt(6)) {
            case 0 -> 0;
            case 1 -> SIDE - 1;
            default -> random.nextInt(SIDE);
        };
    }

    /** The drawn tiles from the first to the last, both included, with four reads as in the shader. */
    private static int count(int[] sums, int plane, int minX, int minY, int maxX, int maxY) {
        return before(sums, plane, maxX + 1, maxY + 1) - before(sums, plane, minX, maxY + 1)
                - before(sums, plane, maxX + 1, minY) + before(sums, plane, minX, minY);
    }

    private static int before(int[] sums, int plane, int x, int y) {
        return sums[(plane * GpuCamera.DRAWN_SIDE + x) * GpuCamera.DRAWN_SIDE + y];
    }

    /** The scene draws 25 tiles while a ring is drawn, whatever happens meanwhile, and the chosen distance afterwards. */
    private static void range() {
        SceneGraph scene = scene(new Random(25));
        SceneGraph.setResizableDrawDistanceIncrease(27);
        check(reach(scene) > 45, "the chosen distance is used without a ring: " + reach(scene));
        SceneGraph.setFarRingDrawn(true);
        check(reach(scene) == CLASSIC_RADIUS && SceneGraph.getResizableDrawDistanceIncrease() == 27,
                "a ring brings the scene back to 25 tiles and leaves the setting alone");
        SceneGraph.setResizableDrawDistanceIncrease(12);
        check(reach(scene) == CLASSIC_RADIUS && SceneGraph.getResizableDrawDistanceIncrease() == 12,
                "a setting that changes meanwhile waits");
        view(WIDTH + 80, true);
        check(reach(scene) == CLASSIC_RADIUS, "another size of the window changes nothing");
        SceneGraph.setCameraZoom(300);
        check(reach(scene) == CLASSIC_RADIUS, "zooming out changes nothing");
        SceneGraph.setCameraZoom(512);
        SceneGraph.setFarRingDrawn(false);
        check(reach(scene) == CLASSIC_RADIUS + 12, "the chosen distance is back as soon as the ring is gone: " + reach(scene));
        view(WIDTH, false);
        check(reach(scene) == CLASSIC_RADIUS, "fixed mode has 25 tiles");
        SceneGraph.setFarRingDrawn(true);
        SceneGraph.setFarRingDrawn(false);
        check(reach(scene) == CLASSIC_RADIUS, "and keeps them after a ring");
        SceneGraph.setResizableDrawDistanceIncrease(27);
        view(WIDTH, true);
        System.out.println("Range: 25 tiles while a ring is drawn, and the chosen distance before and after it");
    }

    /** How many tiles away the furthest object is that was drawn, all around the middle of the scene. */
    private static int reach(SceneGraph scene) {
        int furthest = 0;
        for (int yaw = 0; yaw < 2048; yaw += 256) {
            forget(scene);
            new Camera(52 * 128 + 64, -1200, 52 * 128 + 64, yaw, 128, 3).draw(scene);
            for (int x = 0; x < SIDE; x++)
                for (int y = 0; y < SIDE; y++)
                    if (((Seen) scene.tiles[0][x][y].class5[0].entity).drawn)
                        furthest = Math.max(furthest, Math.max(Math.abs(x - 52), Math.abs(y - 52)));
        }
        return furthest;
    }

    /** The client's own frames: with a ring, without one, and one that the GPU fails to draw. */
    private static void frames() throws Exception {
        SceneGraph scene = scene(new Random(77));
        Field unsafe = sun.misc.Unsafe.class.getDeclaredField("theUnsafe");
        unsafe.setAccessible(true);
        client game = (client) ((sun.misc.Unsafe) unsafe.get(null)).allocateInstance(client.class);
        boolean lowMemory = Region.lowMemory;
        Region.lowMemory = false;
        JagImageProducer viewport = new JagImageProducer(WIDTH, HEIGHT, null);
        set(game, "gameViewportImage", viewport);
        ThreeDimensionalCanvas.init3D(WIDTH, HEIGHT);
        set(game, "sceneGraph", scene);
        set(game, "anInt1216", 52 * 128);
        set(game, "anInt1217", -1200);
        set(game, "anInt1218", 52 * 128);
        set(game, "anInt1219", 128);
        set(game, "anInt1220", 0);
        client.thisPlayer = new Player();
        game.layout = ClientLayout.create(true, WIDTH, HEIGHT);
        game.isLoggedIn = true;
        client.settings.gpuRenderer = true;
        client.settings.farDrawDistance = 60;
        List<int[]> tables = new ArrayList<>();
        RuntimeException[] failure = new RuntimeException[1];
        GpuRenderer.setBackend((GpuBackend) Proxy.newProxyInstance(FarSeamTest.class.getClassLoader(),
                new Class<?>[] {GpuBackend.class}, (proxy, method, arguments) -> switch (method.getName()) {
                    case "draw" -> {
                        if (failure[0] != null) throw failure[0];
                        for (Object argument : arguments) if (argument instanceof GpuCamera camera) tables.add(camera.drawnTiles);
                        yield null;
                    }
                    case "maxSamples", "samplesInUse" -> 0;
                    default -> method.getReturnType() == String.class ? "fake" : null;
                }));
        FarRing.Builder builder = new FarRing.Builder().chunk(1, 1).terrain(0, 0).flat(1, 0, 0);
        for (int corner = 0; corner < 3; corner++) builder.vertex(corner, 0, corner * corner);
        FarRing ring = builder.build();
        game.farRing = new FarRingLifecycle((chunkX, chunkY, padding) -> ring, () -> 0);
        game.farPicker = new FarRingPicker();

        check(reach(game, scene) == CLASSIC_RADIUS + 27 && tables.get(0) == null,
                "before there is a ring the client draws the chosen distance: " + reach(game, scene));
        game.farRing.sceneLoaded(60, 1, 1);
        check(reach(game, scene) == CLASSIC_RADIUS, "with a ring it draws 25 tiles");
        int[] table = tables.get(tables.size() - 1);
        byte[] admitted = SceneGraph.admittedTiles();
        int drawn = 0;
        for (int index = 0; index < SIDE * SIDE; index++) drawn += admitted[index];
        check(drawn > 0 && count(table, 0, 0, 0, SIDE - 1, SIDE - 1) == drawn, "the backend gets the sums of this frame");
        game.farRing.drop();
        check(reach(game, scene) == CLASSIC_RADIUS + 27 && tables.get(tables.size() - 1) == null,
                "without the ring the client is back at the chosen distance");
        game.farRing.sceneLoaded(60, 1, 1);
        check(reach(game, scene) == CLASSIC_RADIUS, "another ring");
        failure[0] = new IllegalStateException("the driver is gone");
        PrintStream errors = System.err;
        System.setErr(new PrintStream(new ByteArrayOutputStream(), true));
        int software;
        try {
            software = reach(game, scene);
        } finally {
            System.setErr(errors);
        }
        check(software == CLASSIC_RADIUS + 27 && !GpuRenderer.available(),
                "the software draws the frame that failed at the chosen distance: " + software);
        check(reach(game, scene) == CLASSIC_RADIUS + 27 && SceneGraph.admittedTiles() == null, "and the next one");
        check(SceneGraph.getResizableDrawDistanceIncrease() == 27, "the setting was never changed");
        GpuRenderer.setBackend(null);
        client.settings.gpuRenderer = false;
        client.settings.farDrawDistance = 0;
        Region.lowMemory = lowMemory;
        System.out.println("Frames: 25 tiles with a ring, and the chosen distance without one and from the frame on that fails");
    }

    /**
     * The ground of the last row in the north and in the east has corners without light, and that of the first two rows in
     * the south and in the west would cover objects of the ring. While a ring is drawn it is left to the ring, on bridges
     * too, and a click still finds its tile. All other ground is recorded as ever.
     */
    private static void groundOfRing() {
        SceneGraph scene = new SceneGraph(new int[PLANES][SIDE + 1][SIDE + 1], SIDE, PLANES, SIDE, (byte) 5);
        for (int plane = 0; plane < 2; plane++) {
            for (int x = 1; x < SIDE - 1; x++) {
                for (int y = 1; y < SIDE - 1; y++) {
                    scene.tiles[plane][x][y] = new Tile(plane, x, y);
                    scene.tiles[plane][x][y].class3 = new ScenegraphMember3(x, y, x, y, -1, 0, false);
                }
            }
        }
        // Water with a bridge over it, which is one tile of the scene.
        for (int x = 60; x < 64; x++) for (int y = 95; y < SIDE - 1; y++) scene.method243(true, x, y);
        List<Set<Integer>> found = new ArrayList<>();
        int[] clicks = new int[2];
        GpuRenderer.setBackend((GpuBackend) Proxy.newProxyInstance(FarSeamTest.class.getClassLoader(),
                new Class<?>[] {GpuBackend.class}, (proxy, method, arguments) -> {
                    if (method.getName().equals("draw")) {
                        GpuTriangleStream stream = (GpuTriangleStream) arguments[0];
                        Set<Integer> values = new HashSet<>();
                        // The corners of a tile have its x and its y as their colours.
                        for (int at = 0; at < stream.vertices().limit(); at += 3 * GpuTriangleStream.VERTEX_BYTES) {
                            ByteBuffer vertices = stream.vertices();
                            int first = (int) vertices.getFloat(at + GpuTriangleStream.VALUE_OFFSET);
                            int second = (int) vertices.getFloat(at + GpuTriangleStream.VERTEX_BYTES
                                    + GpuTriangleStream.VALUE_OFFSET);
                            values.add(first << 8 | second);
                        }
                        found.add(values);
                    }
                    return method.getReturnType() == int.class ? 0 : method.getReturnType() == String.class ? "fake" : null;
                }));
        for (Camera camera : new Camera[] {new Camera(84 * 128, -1200, 84 * 128, 2048 - 256, 200, 3),
                new Camera(20 * 128, -1200, 20 * 128, 1024 - 256, 200, 3)}) {
            found.clear();
            for (boolean ring : new boolean[] {false, true}) {
                SceneGraph.setFarRingDrawn(ring);
                Set<Long> tiles = new HashSet<>();
                for (int point = 0; point < 400; point++) {
                    scene.method279(0, point % 20 * WIDTH / 20, point / 20 * HEIGHT / 20);
                    check(GpuRenderer.render(pixels, WIDTH, HEIGHT, 0, false, new GpuCamera(), () -> camera.draw(scene)),
                            GpuRenderer.status());
                    tiles.add((long) SceneGraph.anInt485 << 32 | SceneGraph.anInt486);
                }
                clicks[ring ? 1 : 0] = tiles.hashCode();
            }
            SceneGraph.setFarRingDrawn(false);
            Set<Integer> before = new HashSet<>(found.get(0));
            Set<Integer> after = found.get(found.size() - 1);
            check(before.stream().anyMatch(FarSeamTest::isGroundOfRing), "the camera sees those rows");
            before.removeIf(FarSeamTest::isGroundOfRing);
            check(before.size() > 200 && before.equals(after), "the ring shows the ground of those rows and nothing else: "
                    + before.size() + ", " + after.size());
            check(clicks[0] == clicks[1], "a click finds the same tiles");
        }
        GpuRenderer.setBackend(null);
        SceneGraph.setResizableDrawDistanceIncrease(27);
        System.out.println("Ground at the edge: one row in the north and in the east and two in the south and in the west are left to the ring,"
                + " and can be clicked");
    }

    private static boolean isGroundOfRing(int corners) {
        int x = corners >> 8;
        int y = corners & 255;
        return x == SIDE - 2 || y == SIDE - 2 || x <= 2 || y <= 2;
    }

    /** How far the client's next frame reaches to the north, where its camera looks. */
    private static int reach(client game, SceneGraph scene) {
        forget(scene);
        game.drawWorldScene(3);
        int furthest = 0;
        for (int x = 0; x < SIDE; x++)
            for (int y = 0; y < SIDE; y++)
                if (((Seen) scene.tiles[0][x][y].class5[0].entity).drawn)
                    furthest = Math.max(furthest, Math.max(Math.abs(x - 52), Math.abs(y - 52)));
        return furthest;
    }

    private static void set(client game, String name, Object value) throws ReflectiveOperationException {
        Field field = client.class.getDeclaredField(name);
        field.setAccessible(true);
        field.set(game, value);
    }

    /** Every object of the ring that lies on the client's scene is drawn by the scene or by the ring, and never by both. */
    private static void realMap() throws Exception {
        Drawable.putPixels(WIDTH, HEIGHT, pixels);
        ThreeDimensionalCanvas.init3D(WIDTH, HEIGHT);
        Random random = new Random(377);
        int[] sums = new int[PLANES * GpuCamera.DRAWN_SIDE * GpuCamera.DRAWN_SIDE];
        int byScene = 0;
        int byRing = 0;
        int past = 0;
        int severalTiles = 0;
        int edges = 0;
        int underBridges = 0;
        List<String> wrong = new ArrayList<>();
        try (FarSceneCache cache = FarSceneCache.open()) {
            for (int[] place : PLACES) {
                cache.loadRegion(place[0], place[1]);
                SceneGraph scene = cache.game.sceneGraph;
                Map<Place, Integer> ringObjects = ringObjects(FarSceneExtractor.extract(
                        FarScene.build(cache.files(), place[0], place[1], 16)).ring());
                int baseX = (place[0] - 6) * 8;
                int baseY = (place[1] - 6) * 8;
                Set<Place> bridged = new HashSet<>();
                Map<Place, List<Seen>> objects = watch(scene, baseX, baseY, bridged);
                // What an occluder hides is left out on purpose.
                Arrays.fill(SceneGraph.anIntArray488, 0);
                SceneGraph.setFarRingDrawn(true);
                for (int count = 0; count < 60; count++) {
                    SceneGraph.setCameraZoom(count % 4 == 0 ? 256 : 512);
                    ThreeDimensionalCanvas.projectionScale = SceneGraph.viewportProjectionScale();
                    int x = (count % 2 == 0 ? 8 : 16) * 128;
                    x += random.nextInt(SIDE * 128 - 2 * x);
                    int y = 16 * 128 + random.nextInt((SIDE - 32) * 128);
                    int pitch = 128 + random.nextInt(256);
                    int ground = cache.game.intGroundArray[0][x / 128][y / 128];
                    Camera camera = new Camera(x, ground - 300 - random.nextInt(1200), y, random.nextInt(2048), pitch,
                            random.nextInt(4));
                    for (List<Seen> seen : objects.values()) for (Seen object : seen) object.drawn = false;
                    camera.draw(scene);
                    GpuRenderer.sumUp(SceneGraph.admittedTiles(), sums);
                    for (Map.Entry<Place, Integer> entry : ringObjects.entrySet()) {
                        Place at = entry.getKey();
                        if (at.maxX < baseX || at.maxY < baseY || at.minX >= baseX + SIDE || at.minY >= baseY + SIDE) continue;
                        List<Seen> seen = objects.getOrDefault(at, List.of());
                        boolean left = leftOut(sums, at, baseX, baseY);
                        boolean hidden = entry.getValue() > camera.renderPlane;
                        long drawn = seen.stream().filter(object -> object.drawn).count();
                        boolean complete = !seen.isEmpty() && seen.stream().allMatch(object -> object.drawn || object.oneSided);
                        boolean right = hidden || !left ? drawn == 0 : complete;
                        if (!right) wrong.add(at + " of plane " + entry.getValue() + " in the scene at " + baseX + "," + baseY
                                + ": the ring " + (hidden ? "hides" : left ? "leaves out" : "draws") + " it and the scene draws " + drawn
                                + " of " + seen.size() + " from " + camera);
                        if (hidden) continue;
                        if (left) {
                            byScene++;
                            if (seen.stream().anyMatch(object -> object.depth >= 3500)) past++;
                            if (at.minX != at.maxX || at.minY != at.maxY) severalTiles++;
                            if (bridged.contains(at)) underBridges++;
                        } else {
                            byRing++;
                            if (seen.isEmpty()) edges++;
                        }
                    }
                }
                SceneGraph.setFarRingDrawn(false);
            }
        }
        SceneGraph.setCameraZoom(512);
        System.out.println("Real map: over 360 cameras the scene draws " + byScene + " times what stands on a place, " + past
                + " of them past its classic clip, " + severalTiles + " on several tiles and " + underBridges
                + " on a bridge. The ring draws " + byRing + ", " + edges + " of them on the edge where the scene has none");
        check(wrong.isEmpty(), wrong.size() + " are drawn twice or not at all, such as "
                + String.join("\n", wrong.subList(0, Math.min(12, wrong.size()))));
        check(past > 0 && severalTiles > 0 && underBridges > 0 && edges > 0, "every kind was seen");
    }

    /** The rule of the ring's shader. */
    private static boolean leftOut(int[] sums, Place at, int baseX, int baseY) {
        int minX = at.minX - baseX;
        int minY = at.minY - baseY;
        int maxX = at.maxX - baseX;
        int maxY = at.maxY - baseY;
        if (minX < 1 || minY < 1 || minX > SIDE - 2 || minY > SIDE - 2 || maxX >= SIDE || maxY >= SIDE) return false;
        return count(sums, at.plane, minX, minY, maxX, maxY) != 0;
    }

    /** Where the ring has scenery, with its logical plane. */
    private static Map<Place, Integer> ringObjects(FarRing ring) {
        Map<Place, Integer> places = new HashMap<>();
        ByteBuffer vertices = ring.vertices();
        for (int at = 0; at < vertices.limit(); at += 3 * FarRing.VERTEX_BYTES) {
            int face = vertices.getInt(at + FarRing.FACE_OFFSET);
            if ((face & FarRing.SCENERY_BIT) == 0) continue;
            int tiles = at + FarRing.FOOTPRINT_OFFSET;
            places.merge(new Place(vertices.getShort(tiles), vertices.getShort(tiles + 2), vertices.getShort(tiles + 4),
                    vertices.getShort(tiles + 6), face >> FarRing.ARRAY_PLANE_SHIFT & FarRing.PLANE_MASK),
                    face >> FarRing.LOGICAL_PLANE_SHIFT & FarRing.PLANE_MASK, Math::min);
        }
        return places;
    }

    /**
     * Puts a {@link Seen} in place of everything that stands in the scene, and lists them by their place as the ring has it.
     *
     * @param bridged receives the places on the tiles of bridges.
     */
    private static Map<Place, List<Seen>> watch(SceneGraph scene, int baseX, int baseY, Set<Place> bridged) {
        Map<Place, List<Seen>> objects = new HashMap<>();
        Map<ScenegraphRelated5, Seen> known = new IdentityHashMap<>();
        for (int plane = 0; plane < PLANES; plane++) {
            for (int x = 0; x < SIDE; x++) {
                for (int y = 0; y < SIDE; y++) {
                    Tile top = scene.tiles[plane][x][y];
                    if (top == null) continue;
                    Place here = new Place(baseX + x, baseY + y, baseX + x, baseY + y, plane);
                    if (top.aClass50_Sub3_1419 != null) bridged.add(here);
                    for (Tile tile : new Tile[] {top.aClass50_Sub3_1419, top}) {
                        if (tile == null) continue;
                        ScenegraphMember44 wall = tile.aClass44_1403;
                        if (wall != null && wall.aClass50_Sub1_Sub4_724 != null)
                            wall.aClass50_Sub1_Sub4_724 = add(objects, here);
                        if (wall != null && tile == top && wall.aClass50_Sub1_Sub4_725 != null)
                            wall.aClass50_Sub1_Sub4_725 = add(objects, here);
                        ScenegraphMember35 decoration = tile.aClass35_1404;
                        if (decoration != null && tile == top) {
                            Seen seen = add(objects, here);
                            seen.oneSided = true;
                            decoration.aClass50_Sub1_Sub4_608 = seen;
                        }
                        ScenegraphMember28 ground = tile.aClass28_1405;
                        if (ground != null && tile == top && (tile.class3 != null || tile.class20 != null))
                            ground.aClass50_Sub1_Sub4_570 = add(objects, here);
                        for (int index = 0; index < tile.anInt1407; index++) {
                            ScenegraphRelated5 object = tile.class5[index];
                            if (object.anInt119 != x || object.anInt121 != y || known.containsKey(object)) continue;
                            Seen seen = add(objects, new Place(baseX + x, baseY + y, baseX + object.anInt120,
                                    baseY + object.anInt122, plane));
                            object.entity = seen;
                            known.put(object, seen);
                        }
                    }
                }
            }
        }
        return objects;
    }

    private static Seen add(Map<Place, List<Seen>> objects, Place at) {
        Seen seen = new Seen();
        objects.computeIfAbsent(at, place -> new ArrayList<>()).add(seen);
        return seen;
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
