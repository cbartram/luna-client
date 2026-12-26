import java.util.ArrayList;
import java.util.List;

/**
 * The world around the scene as a second, larger scene that is only looked at. It is built from the map files in the
 * client's cache with the classes that build the scene the game plays in, and that scene is the same before and after.
 *
 * <p>It holds what the map files say. Whatever the server changed, such as an open door, is not in it.</p>
 *
 * @param sceneGraph the tiles, terrain and objects, with their places counted from the corner of this scene. A tile with
 *         nothing on it can be null. The place in the identity of an object, such as {@link ScenegraphMember44#uid},
 *         wraps around every 128 tiles, and its object id is right. It has no occluders, and
 *         {@link SceneGraph#method241} must not be called on it, because that empties those of the game's scene.
 * @param heights the height of the corners of every tile, by plane, x and y.
 * @param baseX the world tile x of the corner of this scene.
 * @param baseY the world tile y of the corner of this scene.
 * @param size the tiles along one side.
 * @param modelHeaders how many models had to be read from the cache first.
 * @param cullingClusters how many occluders the build made, over all planes. None of them are kept.
 * @param collision where one can walk on each plane, with its places counted from the corner of this scene too.
 */
record FarScene(SceneGraph sceneGraph, int[][][] heights, int baseX, int baseY, int size, int modelHeaders,
        int cullingClusters, ClippingPlane[] collision) {

    /** The tiles along one side of the scene the game plays in. */
    private static final int CLASSIC_SIZE = 104;
    /** The occluders {@link SceneGraph} has room for on each plane of a scene of that size. */
    private static final int CLASSIC_CLUSTERS = 500;
    private static final int PLANES = 4;
    private static final int SQUARE_TILES = 64;
    /** From this chunk on the map is below ground, and the client leaves missing squares as they are. */
    private static final int UNDERGROUND_CHUNK = 800;

    /** The files of one square of the map, and where its corner lies in the scene. */
    private record Square(int x, int y, byte[] terrain, byte[] objects) { }

    /**
     * Builds the scene. Only for the game thread, and not while a scene is drawn.
     *
     * <p>Every load of the game's scene moves the colours of the ground a little, and this takes them as they are. So the
     * colours of the two only match if this runs after {@code client.loadRegion}.</p>
     *
     * <p>Squares and models that the cache does not have are left out, and nothing is requested from the server. If this
     * throws, the game's scene is still as it was.</p>
     *
     * @param chunkX the chunk in the middle of the scene the game plays in, {@code client.chunkX}.
     * @param chunkY the same for y.
     * @param padding the tiles to add on each side of that scene, a multiple of {@link FarRing#CHUNK_TILES}. With 0 it
     *         has the same tiles.
     * @throws IllegalStateException if the client runs in low memory mode, which builds a single plane.
     */
    static FarScene build(FarSceneFiles files, int chunkX, int chunkY, int padding) {
        if (Region.lowMemory) throw new IllegalStateException("A client in low memory mode builds only one plane.");
        if (padding < 0 || padding % FarRing.CHUNK_TILES != 0)
            throw new IllegalArgumentException("The padding is not a number of whole chunks: " + padding);
        int size = CLASSIC_SIZE + 2 * padding;
        int baseX = (chunkX - 6) * 8 - padding;
        int baseY = (chunkY - 6) * 8 - padding;

        List<Square> squares = new ArrayList<>();
        int modelHeaders = 0;
        for (int x = Math.floorDiv(baseX, SQUARE_TILES); x * SQUARE_TILES < baseX + size; x++) {
            for (int y = Math.floorDiv(baseY, SQUARE_TILES); y * SQUARE_TILES < baseY + size; y++) {
                byte[] terrain = files.terrain(x, y);
                // Without the ground there is no height to put them at.
                byte[] objects = terrain == null ? null : files.objects(x, y);
                modelHeaders += files.loadModelHeaders(objects);
                squares.add(new Square(x * SQUARE_TILES - baseX, y * SQUARE_TILES - baseY, terrain, objects));
            }
        }

        CullingCluster[][] classicClusters = SceneGraph.aClass39ArrayArray489;
        int[] classicClusterCounts = SceneGraph.anIntArray488;
        int classicLowestPlane = Region.anInt150;
        boolean colourOffsetsKept = Region.keepColourOffsets;
        ModelProvider onDemand = Model.modelProvider;
        try {
            // The constructor of SceneGraph empties the arrays that are set, so these have to be in place before it runs.
            int clusters = Math.ceilDiv(CLASSIC_CLUSTERS * size * size, CLASSIC_SIZE * CLASSIC_SIZE);
            SceneGraph.aClass39ArrayArray489 = new CullingCluster[PLANES][clusters];
            SceneGraph.anIntArray488 = new int[PLANES];
            Region.keepColourOffsets = true;
            // A provider that does nothing, because a model whose file is damaged would be requested.
            Model.modelProvider = new ModelProvider();

            int[][][] heights = new int[PLANES][size + 1][size + 1];
            SceneGraph sceneGraph = new SceneGraph(heights, size, PLANES, size, (byte) 5);
            ClippingPlane[] collision = new ClippingPlane[PLANES];
            for (int plane = 0; plane < PLANES; plane++) collision[plane] = new ClippingPlane(size, 0, size);
            decode(squares, sceneGraph, heights, collision, size, baseX, baseY, chunkY < UNDERGROUND_CHUNK);
            int used = 0;
            for (int count : SceneGraph.anIntArray488) used += count;
            return new FarScene(sceneGraph, heights, baseX, baseY, size, modelHeaders, used, collision);
        } finally {
            SceneGraph.aClass39ArrayArray489 = classicClusters;
            SceneGraph.anIntArray488 = classicClusterCounts;
            Region.anInt150 = classicLowestPlane;
            Region.keepColourOffsets = colourOffsetsKept;
            Model.modelProvider = onDemand;
            // The models as they are in the files. The scene has copies, and loadRegion drops them after a build too.
            ObjectDefinition.lruHashTable.clear();
        }
    }

    /** Fills the scene and its collision with the calls {@code client.loadRegion} does it with. */
    private static void decode(List<Square> squares, SceneGraph sceneGraph, int[][][] heights, ClippingPlane[] collision,
            int size, int baseX, int baseY, boolean fillMissing) {
        Region region = new Region(heights, 14290, new byte[PLANES][size][size], size, size);
        for (Square square : squares)
            if (square.terrain != null)
                region.method174(square.y, false, baseY, square.x, square.terrain, baseX, collision);
        if (fillMissing)
            for (Square square : squares)
                if (square.terrain == null) region.method180(square.x, square.y, SQUARE_TILES, -810, SQUARE_TILES);
        for (Square square : squares)
            if (square.objects != null)
                region.method179(square.y, collision, square.x, -571, sceneGraph, square.objects);
        region.method167(collision, 416, sceneGraph);
    }
}
