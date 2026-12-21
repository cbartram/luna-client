import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.function.Supplier;

import luna.ClientConfigurationFixture;

/**
 * Builds far scenes from the real cache and compares them, tile by tile, with the scenes that {@code client.loadRegion}
 * builds of the same places. Also checks that a build leaves the scene of the game as it was, asks the server for
 * nothing, and leaves out what the cache does not have.
 *
 * <p>With {@code LUNA_FAR_SCENE_TIMING=1} it also measures the builds and builds the whole map once. Close other programs
 * that use the CPU first.</p>
 */
public final class FarSceneTest {

    private static final int CLASSIC_SIZE = 104;
    /** The tiles at the edge of a scene, whose ground is blended with fewer neighbours. */
    private static final int EDGE = 5;

    /** A place by the world tile in the middle. */
    private record Place(String name, int x, int y) {

        int chunkX() {
            return x >> 3;
        }

        int chunkY() {
            return y >> 3;
        }
    }

    private static final Place LUMBRIDGE = new Place("Lumbridge", 3222, 3218);
    private static final Place VARROCK = new Place("Varrock", 3213, 3428);
    private static final Place FALADOR = new Place("Falador", 2965, 3380);
    private static final Place WILDERNESS = new Place("Wilderness", 3100, 3700);
    private static final Place VARROCK_SEWERS = new Place("Varrock sewers", 3237, 9858);
    /** Both have squares to the north and east that the map does not have. The client fills those only above ground. */
    private static final Place LAST_SQUARE = new Place("The end of the map", 2300, 4860);
    private static final Place LAST_SQUARE_BELOW = new Place("The end of the map below ground", 3132, 9340);

    private static FarSceneCache cache;

    public static void main(String[] args) throws Exception {
        if (!FarSceneCache.exists()) {
            System.out.println("FarSceneTest skipped, there is no cache in data/bootstrap");
            return;
        }
        try (ClientConfigurationFixture fixture = ClientConfigurationFixture.install();
             FarSceneCache opened = FarSceneCache.open()) {
            cache = opened;
            withoutPadding();
            everyTile();
            largest();
            belowGround();
            classicSceneStays();
            failedBuild();
            missingSquare();
            damagedModel();
            refused();
            if ("1".equals(System.getenv("LUNA_FAR_SCENE_TIMING"))) {
                measure();
                wholeMap();
            }
        }
        System.out.println("FarSceneTest passed");
    }

    private static FarScene far(Place place, int padding) {
        FarScene scene = FarScene.build(cache.files(), place.chunkX(), place.chunkY(), padding);
        check(cache.fetcher.method333() == 0, "a build requests nothing: " + cache.fetcher.method333());
        check(!Region.keepColourOffsets && Model.modelProvider == cache.fetcher, "the client builds as before afterwards");
        return scene;
    }

    /** The scene of the game with this chunk in its middle, built by the client itself. */
    private static SceneGraph classic(int chunkX, int chunkY) {
        client game = cache.game;
        FarSceneFiles files = cache.files();
        game.chunkX = chunkX;
        game.chunkY = chunkY;
        game.nextTopLeftTileX = (chunkX - 6) * 8;
        game.nextTopLeftTileY = (chunkY - 6) * 8;
        List<byte[]> terrain = new ArrayList<>();
        List<byte[]> objects = new ArrayList<>();
        List<Integer> squares = new ArrayList<>();
        for (int x = (chunkX - 6) / 8; x <= (chunkX + 6) / 8; x++) {
            for (int y = (chunkY - 6) / 8; y <= (chunkY + 6) / 8; y++) {
                squares.add((x << 8) + y);
                terrain.add(files.terrain(x, y));
                objects.add(files.objects(x, y));
                files.loadModelHeaders(objects.get(objects.size() - 1));
            }
        }
        game.coordinates = squares.stream().mapToInt(square -> square).toArray();
        game.aByteArrayArray838 = terrain.toArray(new byte[0][]);
        game.aByteArrayArray1232 = objects.toArray(new byte[0][]);
        game.aClass6_1210 = new LinkedList();
        game.projectileQueue = new LinkedList();
        game.gameObjectSpawnsRequestList = new LinkedList();
        game.groundItems = new LinkedList[4][CLASSIC_SIZE][CLASSIC_SIZE];
        game.outBuffer = new JagBuffer(new byte[5000]);
        game.outBuffer.random = new IsaacRandom(new int[4]);
        game.anInt1318 = 416;
        game.intGroundArray = new int[4][CLASSIC_SIZE + 1][CLASSIC_SIZE + 1];
        game.aByteArrayArrayArray1125 = new byte[4][CLASSIC_SIZE][CLASSIC_SIZE];
        game.clippingPlanes = new ClippingPlane[4];
        for (int plane = 0; plane < 4; plane++)
            game.clippingPlanes[plane] = new ClippingPlane(CLASSIC_SIZE, 0, CLASSIC_SIZE);
        game.sceneGraph = new SceneGraph(game.intGroundArray, CLASSIC_SIZE, 4, CLASSIC_SIZE, (byte) 5);
        game.loadRegion();
        // loadRegion ends quietly when something throws. Once the scene is built, it fills the lowest plane with tiles.
        check(game.sceneGraph.tiles[0][CLASSIC_SIZE - 1][CLASSIC_SIZE - 1] != null, "the client built its scene");
        return game.sceneGraph;
    }

    private static void withoutPadding() {
        for (Place place : new Place[] {LUMBRIDGE, FALADOR, LAST_SQUARE, LAST_SQUARE_BELOW}) {
            SceneGraph classic = classic(place.chunkX(), place.chunkY());
            FarScene far = far(place, 0);
            check(far.size() == CLASSIC_SIZE && far.baseX() == (place.chunkX() - 6) * 8
                    && far.baseY() == (place.chunkY() - 6) * 8, "without padding it covers the scene of the game");
            check(same(place.name(), classic, 0, 0, far, 0) > 1000, place.name() + " has ground and objects");
        }
    }

    /**
     * Scenes of the game side by side cover the whole far scene but its edge. The client moves the colours of the ground
     * with every scene, so they are kept for all of these.
     */
    private static void everyTile() {
        int padding = 88;
        for (Place place : new Place[] {LUMBRIDGE, VARROCK}) {
            FarScene far = far(place, padding);
            check(far.size() == 280 && far.baseX() == (place.chunkX() - 6) * 8 - padding, "the size of " + place.name());
            int[] objects = new int[9];
            for (int part = 0; part < 9; part++) {
                int x = part % 3 * padding;
                int y = part / 3 * padding;
                Region.keepColourOffsets = true;
                SceneGraph classic = classic((far.baseX() + x) / 8 + 6, (far.baseY() + y) / 8 + 6);
                Region.keepColourOffsets = false;
                same(place.name() + " part " + part, classic, x, y, far, EDGE);
                objects[part] = objects(far, x, y);
            }
            for (int corner : new int[] {0, 2, 6, 8})
                check(objects[corner] > 100, place.name() + " has objects in every corner: " + Arrays.toString(objects));
        }
    }

    /** The scene for the longest distance. Falador needs the most models and occluders of the towns. */
    private static void largest() {
        FarScene far = far(FALADOR, 136);
        check(far.size() == 376, "a draw distance of 150 tiles needs 376 tiles: " + far.size());
        int last = far.size() - CLASSIC_SIZE;
        for (int[] corner : new int[][] {{0, 0}, {last, 0}, {0, last}, {last, last}})
            check(objects(far, corner[0], corner[1]) > 100, "objects in the corner " + Arrays.toString(corner));
    }

    private static void belowGround() {
        SceneGraph classic = classic(VARROCK_SEWERS.chunkX(), VARROCK_SEWERS.chunkY());
        same("the sewers", classic, 48, 48, far(VARROCK_SEWERS, 48), EDGE);
    }

    /** The number of walls, decorations and objects among the 104 by 104 tiles from this one on. */
    private static int objects(FarScene far, int fromX, int fromY) {
        int count = 0;
        for (Tile[][] plane : far.sceneGraph().tiles)
            for (int x = fromX; x < fromX + CLASSIC_SIZE; x++)
                for (int y = fromY; y < fromY + CLASSIC_SIZE; y++) count += objects(plane[x][y], x, y);
        return count;
    }

    /** An object of several tiles counts on its first one only. */
    private static int objects(Tile tile, int x, int y) {
        if (tile == null) return 0;
        int count = objects(tile.aClass50_Sub3_1419, x, y);
        if (tile.aClass44_1403 != null) count++;
        if (tile.aClass35_1404 != null) count++;
        if (tile.aClass28_1405 != null) count++;
        for (int index = 0; index < tile.anInt1407; index++)
            if (tile.class5[index].anInt119 == x && tile.class5[index].anInt121 == y) count++;
        return count;
    }

    /**
     * Compares the tiles of a scene of the game with those of the far scene that has its corner at this tile.
     *
     * @param edge how many tiles at the edge of the game's scene to leave out.
     * @return how many tiles have anything on them.
     */
    private static int same(String name, SceneGraph classic, int cornerX, int cornerY, FarScene far, int edge) {
        int filled = 0;
        for (int plane = 0; plane < 4; plane++) {
            for (int x = edge; x < CLASSIC_SIZE - edge; x++) {
                for (int y = edge; y < CLASSIC_SIZE - edge; y++) {
                    String expected = describe(classic.tiles[plane][x][y], classic.anIntArrayArrayArray455, plane, x, y, 0,
                            0);
                    String actual = describe(far.sceneGraph().tiles[plane][x + cornerX][y + cornerY], far.heights(), plane,
                            x + cornerX, y + cornerY, cornerX, cornerY);
                    if (!expected.equals(actual))
                        throw new AssertionError(name + ", plane " + plane + ", tile " + x + "," + y + " is\n" + actual
                                + "\nand in the scene of the game\n" + expected);
                    if (!expected.isEmpty()) filled++;
                }
            }
        }
        return filled;
    }

    /** Everything on a tile that decides how it looks, with places counted from the corner. Nothing for an empty tile. */
    private static String describe(Tile tile, int[][][] heights, int plane, int x, int y, int cornerX, int cornerY) {
        if (tile == null) return "";
        StringBuilder text = new StringBuilder();
        int left = cornerX * 128;
        int bottom = cornerY * 128;
        ScenegraphMember3 simple = tile.class3;
        if (simple != null)
            text.append("simple ").append(List.of(simple.anInt95, simple.anInt96, simple.anInt97, simple.anInt98,
                    simple.anInt99, simple.anInt101, simple.aBoolean100)).append('\n');
        ScenegraphMember20 complex = tile.class20;
        if (complex != null) {
            text.append("complex ").append(List.of(complex.anInt414, complex.anInt415, complex.anInt416, complex.anInt417,
                    complex.aBoolean413));
            for (int corner = 0; corner < complex.anIntArray403.length; corner++)
                text.append(' ').append(complex.anIntArray403[corner] - left).append(',')
                        .append(complex.anIntArray404[corner]).append(',').append(complex.anIntArray405[corner] - bottom);
            for (int[] faces : new int[][] {complex.anIntArray406, complex.anIntArray407, complex.anIntArray408,
                    complex.anIntArray409, complex.anIntArray410, complex.anIntArray411, complex.anIntArray412})
                text.append(' ').append(Arrays.toString(faces));
            text.append('\n');
        }
        ScenegraphMember44 wall = tile.aClass44_1403;
        if (wall != null)
            text.append("wall ").append(identity(wall.uid, x, y)).append(List.of(wall.aByte727, wall.anInt719,
                    wall.anInt720 - left, wall.anInt721 - bottom, wall.anInt722, wall.anInt723))
                    .append(describe(wall.aClass50_Sub1_Sub4_724)).append(describe(wall.aClass50_Sub1_Sub4_725))
                    .append('\n');
        ScenegraphMember35 decoration = tile.aClass35_1404;
        if (decoration != null)
            text.append("on a wall ").append(identity(decoration.anInt609, x, y)).append(List.of(decoration.aByte610,
                    decoration.anInt603, decoration.anInt604 - left, decoration.anInt605 - bottom, decoration.anInt606,
                    decoration.anInt607)).append(describe(decoration.aClass50_Sub1_Sub4_608)).append('\n');
        ScenegraphMember28 ground = tile.aClass28_1405;
        if (ground != null)
            text.append("on the ground ").append(identity(ground.anInt571, x, y)).append(List.of(ground.aByte572,
                    ground.anInt567, ground.anInt568 - left, ground.anInt569 - bottom))
                    .append(describe(ground.aClass50_Sub1_Sub4_570)).append('\n');
        for (int index = 0; index < tile.anInt1407; index++) {
            ScenegraphRelated5 object = tile.class5[index];
            text.append("object ").append(identity(object.anInt125, object.anInt119, object.anInt121))
                    .append(List.of(object.aByte126, object.anInt113, object.anInt114, object.anInt115 - left,
                            object.anInt116 - bottom, object.anInt118, object.anInt119 - cornerX,
                            object.anInt120 - cornerX, object.anInt121 - cornerY, object.anInt122 - cornerY,
                            tile.anIntArray1409[index])).append(describe(object.entity)).append('\n');
        }
        String below = describe(tile.aClass50_Sub3_1419, heights, plane, x, y, cornerX, cornerY);
        if (!below.isEmpty()) text.append("over a bridge's ground: ").append(below);
        if (text.isEmpty()) return "";
        int height = tile.anInt1400;
        return text.append("planes ").append(List.of(tile.anInt1397, height, tile.anInt1411)).append(" heights ")
                .append(List.of(heights[height][x][y], heights[height][x + 1][y], heights[height][x][y + 1],
                        heights[height][x + 1][y + 1])).toString();
    }

    /** The object id and the kind, after a check of the place, of which an identity keeps seven bits for x and for y. */
    private static String identity(int uid, int x, int y) {
        check((uid & 0x7f) == (x & 0x7f) && (uid >> 7 & 0x7f) == (y & 0x7f), "the identity of an object at " + x + "," + y
                + " has the place " + (uid & 0x7f) + "," + (uid >> 7 & 0x7f));
        return (uid >> 14 & 0x7fff) + " of kind " + (uid >>> 29);
    }

    private static String describe(Entity entity) {
        if (entity == null) return " nothing";
        if (entity instanceof GameObject object)
            return " animated or changing " + List.of(object.objectId, object.anInt1721, object.anInt1722, object.anInt1715,
                    object.anInt1716, object.anInt1717, object.anInt1718);
        Model model = (Model) entity;
        int hash = 0;
        for (int[] part : new int[][] {model.verticesX, model.verticesY, model.verticesZ, model.faceIndicesX,
                model.faceIndicesY, model.faceIndicesZ, model.faceColorsA, model.faceColorsB, model.faceColorsC,
                model.faceRenderTypes})
            hash = hash * 31 + Arrays.hashCode(part);
        return " model " + model.verticesCount + "," + model.faceCount + "," + Integer.toHexString(hash);
    }

    /** The shared state that the scene of the game relies on, and what a build must not replace. */
    private static List<Object> sharedState() {
        List<Object> state = new ArrayList<>();
        state.add(System.identityHashCode(SceneGraph.aClass39ArrayArray489));
        state.add(System.identityHashCode(SceneGraph.anIntArray488));
        state.add(Arrays.toString(SceneGraph.anIntArray488));
        for (CullingCluster[] plane : SceneGraph.aClass39ArrayArray489) {
            state.add(plane.length);
            for (CullingCluster cluster : plane)
                state.add(cluster == null ? "none" : List.of(cluster.anInt675, cluster.anInt676, cluster.anInt677,
                        cluster.anInt678, cluster.anInt679, cluster.anInt680, cluster.anInt681, cluster.anInt682,
                        cluster.anInt683, cluster.anInt684, cluster.anInt685));
        }
        state.add("hue " + Region.anInt141);
        state.add("lightness " + Region.anInt163);
        state.add("lowest plane " + Region.anInt150);
        state.add("colours kept " + Region.keepColourOffsets);
        state.add(Model.modelProvider == cache.fetcher ? "on demand" : "another provider");
        state.add(System.identityHashCode(Drawable.pixels));
        state.add(List.of(Drawable.width, Drawable.height, Drawable.startX, Drawable.startY, Drawable.endX, Drawable.endY));
        state.add(System.identityHashCode(ThreeDimensionalCanvas.lineOffsets));
        return state;
    }

    private static void classicSceneStays() {
        Drawable.putPixels(20, 10, new int[200]);
        ThreeDimensionalCanvas.setup493();
        SceneGraph classic = classic(VARROCK.chunkX(), VARROCK.chunkY());
        check(Arrays.stream(SceneGraph.anIntArray488).sum() > 20, "Varrock has occluders: "
                + Arrays.toString(SceneGraph.anIntArray488));
        Region.anInt141 = -3;
        Region.anInt163 = 5;
        // A number that no build leaves behind.
        Region.anInt150 = 42;
        List<Object> before = sharedState();
        int[] tiles = tiles(classic);
        for (int round = 0; round < 3; round++) {
            FarScene far = far(LUMBRIDGE, 88);
            check(far.cullingClusters() > 0, "a far scene makes occluders of its own");
            check(sharedState().equals(before), "a build leaves the scene of the game as it was");
        }
        check(Arrays.equals(tiles(classic), tiles), "the tiles of the game's scene are the same");
    }

    /** One number for each tile of a scene, from all that is on it. */
    private static int[] tiles(SceneGraph scene) {
        int[] hashes = new int[4 * CLASSIC_SIZE * CLASSIC_SIZE];
        int index = 0;
        for (int plane = 0; plane < 4; plane++)
            for (int x = 0; x < CLASSIC_SIZE; x++)
                for (int y = 0; y < CLASSIC_SIZE; y++)
                    hashes[index++] = describe(scene.tiles[plane][x][y], scene.anIntArrayArrayArray455, plane, x, y, 0, 0)
                            .hashCode();
        return hashes;
    }

    private static void failedBuild() {
        classic(VARROCK.chunkX(), VARROCK.chunkY());
        List<Object> before = sharedState();
        TileDefinition[] definitions = TileDefinition.tiles;
        TileDefinition.tiles = null;
        try {
            FarScene.build(cache.files(), LUMBRIDGE.chunkX(), LUMBRIDGE.chunkY(), 48);
            throw new AssertionError("a build without floors cannot work");
        } catch (NullPointerException expected) {
            check(sharedState().equals(before), "a build that fails leaves the scene of the game as it was");
        } finally {
            TileDefinition.tiles = definitions;
        }
    }

    private static void missingSquare() {
        // the square north east of the one Lumbridge castle is in, well inside of the far scene
        int squareX = 51;
        int squareY = 51;
        int missing = cache.fetcher.method344(0, squareX, squareY, 0);
        FileStore maps = store(4, id -> id == missing ? null : cache.stores[4].get(id));
        FarSceneFiles files = new FarSceneFiles(maps, cache.stores[1], cache.fetcher);
        FarScene whole = far(LUMBRIDGE, 88);
        FarScene holed = FarScene.build(files, LUMBRIDGE.chunkX(), LUMBRIDGE.chunkY(), 88);
        check(files.failures() == 1, "one file could not be read: " + files.failures());
        check(cache.fetcher.method333() == 0, "a missing square is not requested");
        int fromX = squareX * 64 - holed.baseX();
        int fromY = squareY * 64 - holed.baseY();
        int filled = 0;
        for (int plane = 0; plane < 4; plane++) {
            for (int x = EDGE; x < holed.size() - EDGE; x++) {
                for (int y = EDGE; y < holed.size() - EDGE; y++) {
                    String before = describe(whole.sceneGraph().tiles[plane][x][y], whole.heights(), plane, x, y, 0, 0);
                    String after = describe(holed.sceneGraph().tiles[plane][x][y], holed.heights(), plane, x, y, 0, 0);
                    boolean inside = x >= fromX && x < fromX + 64 && y >= fromY && y < fromY + 64;
                    // An object can reach into the square from outside, and the ground around it is blended and shaded.
                    boolean near = x >= fromX - 8 && x < fromX + 72 && y >= fromY - 8 && y < fromY + 72;
                    if (inside && !before.isEmpty()) filled++;
                    if (inside && x >= fromX + 8 && y >= fromY + 8) check(after.isEmpty(), "the square is a hole: " + after);
                    if (!near) check(after.equals(before), "the rest is the same at " + x + "," + y + ":\n" + after);
                }
            }
        }
        check(filled > 3000, "the square is full otherwise: " + filled);
    }

    private static void damagedModel() {
        FarScene whole = far(LUMBRIDGE, 48);
        Tile first = null;
        for (Tile[][] plane : whole.sceneGraph().tiles)
            for (Tile[] column : plane)
                for (Tile tile : column)
                    if (first == null && tile != null && tile.aClass44_1403 != null
                            && tile.aClass44_1403.aClass50_Sub1_Sub4_724 instanceof Model) first = tile;
        int object = first.aClass44_1403.uid >> 14 & 0x7fff;
        int damaged = ObjectDefinition.forId(object).anIntArray763[0] & 0xffff;
        Arrays.fill(Model.modelHeaders, null);
        ObjectDefinition.aClass33_762.clear();
        FileStore models = store(1, id -> id == damaged ? new byte[50] : cache.stores[1].get(id));
        FarScene holed = FarScene.build(new FarSceneFiles(cache.stores[4], models, cache.fetcher), LUMBRIDGE.chunkX(),
                LUMBRIDGE.chunkY(), 48);
        check(cache.fetcher.method333() == 0, "a damaged model is not requested");
        check(Model.modelHeaders[damaged] == null, "the model has no header");
        Tile same = holed.sceneGraph().tiles[first.anInt1397][first.anInt1398][first.anInt1399];
        check(same.aClass44_1403 == null, "the wall made of the damaged model is left out");
        check(holed.modelHeaders() > 500, "the other models are there: " + holed.modelHeaders());
        ObjectDefinition.aClass33_762.clear();
        check(far(LUMBRIDGE, 48).modelHeaders() == 1, "the next build reads the one that is still missing");
        check(far(LUMBRIDGE, 48).modelHeaders() == 0, "and the one after that none");
    }

    private static void refused() {
        for (int padding : new int[] {-8, 4, 84})
            fails(IllegalArgumentException.class, () -> FarScene.build(cache.files(), 400, 400, padding));
        Region.lowMemory = true;
        fails(IllegalStateException.class, () -> FarScene.build(cache.files(), 400, 400, 48));
        Region.lowMemory = false;
    }

    private static void fails(Class<? extends Exception> expected, Supplier<FarScene> build) {
        try {
            build.get();
        } catch (RuntimeException failure) {
            check(expected.isInstance(failure), "the build fails with a " + expected.getSimpleName() + ": " + failure);
            return;
        }
        throw new AssertionError("the build should be refused");
    }

    /** The files of a store, some of them changed. */
    private static FileStore store(int store, java.util.function.IntFunction<byte[]> files) {
        return new FileStore(store + 1, 0x927c0, null, null) {
            @Override
            public byte[] get(int id) {
                return files.apply(id);
            }
        };
    }

    private static final int[] PADDINGS = {48, 88, 136};

    /** Prints a table of what builds cost. The first build is slower, because Java has not compiled the code yet. */
    private static void measure() {
        System.out.println("| Place | S | Build | With models to read | Models read | Heap | Tiles | Objects | Occluders |");
        System.out.println("| --- | --- | --- | --- | --- | --- | --- | --- | --- |");
        for (Place place : new Place[] {LUMBRIDGE, VARROCK, FALADOR, WILDERNESS}) {
            for (int padding : PADDINGS) {
                double warm = medianMillis(place, padding, false);
                double cold = medianMillis(place, padding, true);
                Arrays.fill(Model.modelHeaders, null);
                int headers = far(place, padding).modelHeaders();
                ObjectDefinition.aClass33_762.clear();
                long before = usedHeap();
                FarScene far = far(place, padding);
                long heap = usedHeap() - before;
                int tiles = 0;
                int objects = 0;
                for (Tile[][] plane : far.sceneGraph().tiles) {
                    for (int x = 0; x < far.size(); x++) {
                        for (int y = 0; y < far.size(); y++) {
                            if (plane[x][y] != null) tiles++;
                            objects += objects(plane[x][y], x, y);
                        }
                    }
                }
                System.out.printf(Locale.ROOT, "| %s | %d | %.0f ms | %.0f ms | %d | %.0f MB | %d | %d | %d |%n",
                        place.name(), far.size(), warm, cold, headers, heap / 1e6, tiles, objects, far.cullingClusters());
            }
        }
    }

    private static double medianMillis(Place place, int padding, boolean readModels) {
        double[] millis = new double[9];
        for (int round = 0; round < millis.length; round++) {
            if (readModels) Arrays.fill(Model.modelHeaders, null);
            // loadRegion drops both caches of models and collects the garbage before it builds.
            ObjectDefinition.aClass33_762.clear();
            ObjectDefinition.lruHashTable.clear();
            System.gc();
            long start = System.nanoTime();
            FarScene.build(cache.files(), place.chunkX(), place.chunkY(), padding);
            millis[round] = (System.nanoTime() - start) / 1e6;
        }
        Arrays.sort(millis);
        return millis[millis.length / 2];
    }

    private static long usedHeap() {
        System.gc();
        Runtime runtime = Runtime.getRuntime();
        return runtime.totalMemory() - runtime.freeMemory();
    }

    /** Builds the largest far scene everywhere on the map, half overlapping, so that nothing on it can break a build. */
    private static void wholeMap() {
        int builds = 0;
        int most = 0;
        for (int squareX = 0; squareX < 128; squareX += 3) {
            for (int squareY = 0; squareY < 256; squareY += 3) {
                int x = squareX;
                int y = squareY;
                if (Arrays.stream(cache.fetcher.anIntArray1346).noneMatch(square -> Math.abs((square >> 8) - x) <= 2
                        && Math.abs((square & 0xff) - y) <= 2)) continue;
                most = Math.max(most, far(new Place("square " + x + "," + y, x * 64 + 32, y * 64 + 32), 136)
                        .cullingClusters());
                builds++;
            }
        }
        System.out.println("The whole map: " + builds + " builds, at most " + most + " occluders in one");
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
