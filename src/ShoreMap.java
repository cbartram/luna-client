import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.stream.IntStream;

/**
 * How far the water around the scene is from land, how open it is and where a waterfall churns it. The map has no sea
 * floor, so this is what tells the GPU renderer where water is shallow and where it is deep, and a river from the sea.
 *
 * <p>Its pictures cover the same square of the world, with the first row in the south and the first column in the west.
 * What the map does not know, such as squares it has no file for, counts as more water, so the end of the map does not look
 * like a shore.</p>
 */
final class ShoreMap {

    /** How many places along a side of a tile have a distance, as many as the shape of a shore tile can tell apart. */
    static final int CELLS = 4;
    /** The distance in tiles that the largest value stands for. Water that is further from land has it too. */
    static final int REACH = 14;
    /** The tiles beyond the edge of what is drawn whose land still counts. */
    private static final int MARGIN = 24;
    /**
     * The openness of a tile is that of the tiles up to three times this far away, the closer ones counting more. A river
     * has land on both sides within that, while a cove still finds the sea.
     */
    private static final int BLUR = 8;
    /** The same for how much of the surroundings is a waterfall, which only reaches the water at its foot and its top. */
    private static final int CHURN_BLUR = 1;

    private static final int CLASSIC_SIZE = 104;
    private static final int SQUARE_TILES = WorldMapTerrain.SIZE;
    /**
     * The rows of the map between the surface and the caves, with the places of minigames. The sea of the Fishing Trawler is
     * scenery that lies on land there, so these are the only ones whose objects are read.
     */
    private static final int FIRST_MINIGAME_SQUARE = 64;
    private static final int FIRST_CAVE_SQUARE = 100;

    /** Whether a place in a tile is water, land or unknown. A waterfall is water too. */
    static final byte UNKNOWN = 0;
    static final byte WATER = 1;
    static final byte LAND = 2;
    static final byte FALL = 3;

    /** The world tile in the south west corner. */
    private final int baseX;
    private final int baseY;
    private final int tiles;
    private final ByteBuffer distances;
    private final ByteBuffer surroundings;
    /** How many tiles there are before the scene along each axis. */
    private final int beforeScene;
    private final ByteBuffer banks;

    private ShoreMap(int baseX, int baseY, int tiles, byte[] cells, SceneGraph scene) {
        this.baseX = baseX;
        this.baseY = baseY;
        this.tiles = tiles;
        distances = distances(cells, tiles * CELLS);
        surroundings = surroundings(cells, tiles);
        beforeScene = (tiles - CLASSIC_SIZE) / 2;
        banks = scene == null ? null : BankColours.of(scene);
    }

    /**
     * Reads the shores from the map files in the cache. A few dozen files, which takes some milliseconds.
     *
     * @param chunkX the chunk in the middle of the scene, and the same for {@code chunkY}.
     * @param padding the tiles that are drawn on each side of the scene.
     * @param scene has the colours of the land, or null to do without them.
     */
    static ShoreMap ofMap(FarSceneFiles files, int chunkX, int chunkY, int padding, SceneGraph scene) {
        int tiles = CLASSIC_SIZE + 2 * (padding + MARGIN);
        int baseX = (chunkX - 6) * 8 - padding - MARGIN;
        int baseY = (chunkY - 6) * 8 - padding - MARGIN;
        byte[] cells = new byte[tiles * CELLS * tiles * CELLS];
        for (int squareX = Math.floorDiv(baseX, SQUARE_TILES); squareX * SQUARE_TILES < baseX + tiles; squareX++) {
            for (int squareY = Math.floorDiv(baseY, SQUARE_TILES); squareY * SQUARE_TILES < baseY + tiles; squareY++) {
                byte[] file = files.terrain(squareX, squareY);
                if (file == null) continue;
                WorldMapTerrain terrain = WorldMapTerrain.decode(file);
                int left = squareX * SQUARE_TILES - baseX;
                int bottom = squareY * SQUARE_TILES - baseY;
                for (int x = Math.max(0, -left); x < Math.min(SQUARE_TILES, tiles - left); x++)
                    for (int y = Math.max(0, -bottom); y < Math.min(SQUARE_TILES, tiles - bottom); y++)
                        read(terrain, x, y, cells, tiles, left + x, bottom + y);
                if (squareY < FIRST_MINIGAME_SQUARE || squareY >= FIRST_CAVE_SQUARE) continue;
                byte[] objects = files.objects(squareX, squareY);
                if (objects == null) continue;
                WorldMapRenderer.forEachPlacement(objects, (id, x, y, plane, type, rotation) -> {
                    int toX = left + x;
                    int toY = bottom + y;
                    if (WaterLook.isDrifting(id) && toX >= 0 && toY >= 0 && toX < tiles && toY < tiles)
                        fill(cells, tiles, toX, toY, 0, 0, WATER, WATER);
                });
            }
        }
        return new ShoreMap(baseX, baseY, tiles, cells, scene);
    }

    /**
     * Reads the shores from a scene that is put together from pieces of the map, which has nothing around it. A tile that
     * is partly water counts as water as a whole here, so its shore can be up to a tile off. Its floor is not known, so a
     * waterfall is like other water in that colour and churns nothing.
     *
     * @param baseX the world tile in the south west corner of the scene, and the same for {@code baseY}.
     */
    static ShoreMap ofScene(SceneGraph scene, int baseX, int baseY) {
        int tiles = CLASSIC_SIZE + 2 * MARGIN;
        byte[] cells = new byte[tiles * CELLS * tiles * CELLS];
        for (int x = 0; x < CLASSIC_SIZE; x++) {
            for (int y = 0; y < CLASSIC_SIZE; y++) {
                byte kind = UNKNOWN;
                for (Tile[][] plane : scene.tiles) {
                    kind = more(kind, kind(plane[x][y]));
                    if (plane[x][y] != null) kind = more(kind, kind(plane[x][y].aClass50_Sub3_1419));
                }
                fill(cells, tiles, MARGIN + x, MARGIN + y, 0, 0, kind, kind);
            }
        }
        return new ShoreMap(baseX - MARGIN, baseY - MARGIN, tiles, cells, scene);
    }

    /**
     * Water counts on whatever plane it is, also under a bridge or above a cellar, because it is the only ground that is
     * drawn with the map. Without any, a tile is land if it has ground on one of the planes.
     */
    private static void read(WorldMapTerrain terrain, int x, int y, byte[] cells, int tiles, int toX, int toY) {
        byte ground = UNKNOWN;
        for (int plane = 0; plane < WorldMapTerrain.PLANES; plane++) {
            int overlay = terrain.overlay(plane, x, y);
            byte under = terrain.underlay(plane, x, y) == 0 ? UNKNOWN : LAND;
            TileDefinition floor = overlay == 0 || overlay > TileDefinition.tileCount ? null
                    : TileDefinition.tiles[overlay - 1];
            if (floor != null && WaterLook.isWater(floor)) {
                fill(cells, tiles, toX, toY, terrain.shape(plane, x, y), terrain.rotation(plane, x, y),
                        WaterLook.isWaterfall(floor) ? FALL : WATER, under);
                return;
            }
            if (overlay != 0 || under != UNKNOWN) ground = LAND;
        }
        fill(cells, tiles, toX, toY, 0, 0, ground, ground);
    }

    private static byte kind(Tile tile) {
        if (tile == null) return UNKNOWN;
        if (tile.aClass28_1405 != null && WaterLook.isDrifting(tile.aClass28_1405.anInt571 >> 14 & 0x7fff)) return WATER;
        if (tile.class3 != null)
            return WaterLook.isGround(tile.class3.anInt99)
                    || tile.class3.anInt99 == -1 && WaterLook.isFall(tile.class3.anInt97) ? WATER : LAND;
        if (tile.class20 == null) return UNKNOWN;
        if (tile.class20.anIntArray412 != null)
            for (int texture : tile.class20.anIntArray412) if (WaterLook.isGround(texture)) return WATER;
        for (int colour : tile.class20.anIntArray406) if (WaterLook.isFall(colour)) return WATER;
        return LAND;
    }

    private static byte more(byte first, byte second) {
        return first == WATER || second == UNKNOWN ? first : second;
    }

    private static void fill(byte[] cells, int tiles, int x, int y, int shape, int rotation, byte over, byte under) {
        for (int north = 0; north < CELLS; north++)
            for (int east = 0; east < CELLS; east++)
                cells[(y * CELLS + north) * tiles * CELLS + x * CELLS + east] =
                        WorldMapRenderer.covers(shape, rotation, east, north) ? over : under;
    }

    /**
     * The way from the middle of each cell to the edge of the closest land, as the crow flies. It first looks along the
     * columns alone, and then finds the best of those results along each row (Meijster, Roerdink and Hesselink, 2000).
     */
    static ByteBuffer distances(byte[] cells, int side) {
        int furthest = REACH * CELLS + 1;
        int[] along = new int[side * side];
        int[] nearest = new int[side];
        Arrays.fill(nearest, furthest);
        for (int y = 0; y < side; y++)
            for (int x = 0; x < side; x++)
                along[y * side + x] = nearest[x] =
                        cells[y * side + x] == LAND ? 0 : Math.min(furthest, nearest[x] + 1);
        Arrays.fill(nearest, furthest);
        for (int y = side - 1; y >= 0; y--)
            for (int x = 0; x < side; x++)
                along[y * side + x] = nearest[x] = Math.min(along[y * side + x], nearest[x] + 1);
        byte[] result = new byte[side * side];
        IntStream.range(0, side).parallel().forEach(y -> row(along, y * side, side, result));
        return ByteBuffer.allocateDirect(result.length).put(result).flip();
    }

    private static void row(int[] along, int from, int side, byte[] result) {
        // The columns whose land is the closest somewhere in the row, and where that begins.
        int[] column = new int[side];
        int[] start = new int[side];
        int last = 0;
        for (int x = 1; x < side; x++) {
            while (last >= 0 && squared(along, from, column[last], start[last]) > squared(along, from, x, start[last]))
                last--;
            if (last < 0) {
                last = 0;
                column[0] = x;
                continue;
            }
            int other = column[last];
            int begins = 1 + Math.floorDiv(x * x - other * other + along[from + x] * along[from + x]
                    - along[from + other] * along[from + other], 2 * (x - other));
            if (begins >= side) continue;
            last++;
            column[last] = x;
            start[last] = begins;
        }
        for (int x = side - 1; x >= 0; x--) {
            // Land begins half a cell before the middle of its first one.
            double cells = Math.max(0, Math.sqrt(squared(along, from, column[last], x)) - 0.5);
            result[from + x] = (byte) Math.round(255 * Math.min(1, cells / (REACH * CELLS)));
            if (x == start[last]) last--;
        }
    }

    private static int squared(int[] along, int from, int column, int x) {
        return (x - column) * (x - column) + along[from + column] * along[from + column];
    }

    /** How much of the surroundings of each tile is not land, and how much is a waterfall. 255 for all of it. */
    private static ByteBuffer surroundings(byte[] cells, int tiles) {
        float[] open = new float[tiles * tiles];
        float[] falls = new float[tiles * tiles];
        for (int y = 0; y < tiles * CELLS; y++) {
            for (int x = 0; x < tiles * CELLS; x++) {
                byte cell = cells[y * tiles * CELLS + x];
                int tile = y / CELLS * tiles + x / CELLS;
                if (cell != LAND) open[tile] += 1f / (CELLS * CELLS);
                if (cell == FALL) falls[tile] += 1f / (CELLS * CELLS);
            }
        }
        // Three times the average of a square is close to a round, soft brush.
        for (int pass = 0; pass < 3; pass++) {
            open = blurred(blurred(open, tiles, 1, tiles, BLUR), tiles, tiles, 1, BLUR);
            falls = blurred(blurred(falls, tiles, 1, tiles, CHURN_BLUR), tiles, tiles, 1, CHURN_BLUR);
        }
        ByteBuffer result = ByteBuffer.allocateDirect(2 * open.length);
        for (int tile = 0; tile < open.length; tile++) {
            result.put((byte) Math.round(255 * Math.clamp(open[tile], 0f, 1f)));
            result.put((byte) Math.round(255 * Math.clamp(falls[tile], 0f, 1f)));
        }
        return result.flip();
    }

    /** Averages along one axis, over this many tiles to each side. The outermost tile goes on past the edge. */
    private static float[] blurred(float[] from, int tiles, int step, int line, int reach) {
        float[] to = new float[from.length];
        for (int index = 0; index < tiles; index++) {
            int first = index * line;
            double sum = 0;
            for (int offset = -reach; offset <= reach; offset++) sum += from[first + Math.max(offset, 0) * step];
            for (int at = 0; at < tiles; at++) {
                to[first + at * step] = (float) (sum / (2 * reach + 1));
                sum += from[first + Math.min(at + reach + 1, tiles - 1) * step]
                        - from[first + Math.max(at - reach, 0) * step];
            }
        }
        return to;
    }

    int baseX() {
        return baseX;
    }

    int baseY() {
        return baseY;
    }

    /** How many tiles a side has. */
    int tiles() {
        return tiles;
    }

    /** The distances, {@link #CELLS} for each tile along both axes. 255 stands for {@link #REACH} tiles. */
    ByteBuffer distances() {
        return distances.duplicate();
    }

    /** How much of the surroundings is water and how much is a waterfall, two values for each tile, 255 for all of it. */
    ByteBuffer surroundings() {
        return surroundings.duplicate();
    }

    /** The {@link BankColours} of the scene, or null without any. */
    ByteBuffer banks() {
        return banks == null ? null : banks.duplicate();
    }

    /** How many tiles of the map there are to the west of the scene, and as many to the south. */
    int beforeScene() {
        return beforeScene;
    }

    /** The distance to land in tiles at a place in the world, for the cell that holds it. */
    double distance(double x, double y) {
        int column = (int) Math.floor((x - baseX) * CELLS);
        int row = (int) Math.floor((y - baseY) * CELLS);
        return (distances.get(row * tiles * CELLS + column) & 0xff) * (double) REACH / 255;
    }

    /** How open the water around a tile of the world is, from 0 to 1. */
    double openness(int x, int y) {
        return (surroundings.get(2 * ((y - baseY) * tiles + x - baseX)) & 0xff) / 255.0;
    }

    /** How much of what is close to a tile of the world is a waterfall, from 0 to 1. */
    double churn(int x, int y) {
        return (surroundings.get(2 * ((y - baseY) * tiles + x - baseX) + 1) & 0xff) / 255.0;
    }
}
