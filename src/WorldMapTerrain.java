/**
 * The terrain of one 64x64 tile region, decoded from a map terrain file for the world map.
 * <p>
 * The file holds, for each of the four planes, every tile column by column (x outer, y inner), each tile a list of
 * opcodes ended by 0 or by a height: 1 height (one more byte), 2 to 49 overlay (one more byte) with its shape and
 * rotation in the opcode, 50 to 81 tile flags, 82 and above underlay. These are the opcodes {@code Region.method183}
 * reads for the game scene; heights are skipped because the map is drawn from above.
 */
final class WorldMapTerrain {
    static final int SIZE = 64;
    static final int PLANES = 4;

    /** Underlay and overlay floor ids, one more than the index into {@link TileDefinition#tiles}; 0 for none. */
    private final byte[] underlays = new byte[PLANES * SIZE * SIZE];
    private final byte[] overlays = new byte[PLANES * SIZE * SIZE];
    /** The overlay shape, 0 for a whole tile, and its quarter turns. */
    private final byte[] shapes = new byte[PLANES * SIZE * SIZE];
    private final byte[] rotations = new byte[PLANES * SIZE * SIZE];
    /** The tile flags: 0x2 a bridge (on plane 1), 0x8 drawn on the plane below, 0x10 hidden in low memory mode. */
    private final byte[] flags = new byte[PLANES * SIZE * SIZE];

    private WorldMapTerrain() {
    }

    /** A region with no terrain, which the map leaves empty. */
    static WorldMapTerrain empty() {
        return new WorldMapTerrain();
    }

    /**
     * Decodes an unzipped terrain file. A file cut short keeps the tiles read so far, as a damaged file in the cache
     * should not stop the rest of the map from drawing.
     */
    static WorldMapTerrain decode(byte[] data) {
        WorldMapTerrain terrain = new WorldMapTerrain();
        if (data == null) return terrain;
        int position = 0;
        try {
            for (int plane = 0; plane < PLANES; plane++) {
                for (int x = 0; x < SIZE; x++) {
                    for (int y = 0; y < SIZE; y++) {
                        int index = index(plane, x, y);
                        while (true) {
                            int opcode = data[position++] & 0xff;
                            if (opcode == 0) break;
                            if (opcode == 1) {
                                position++;
                                break;
                            }
                            if (opcode <= 49) {
                                terrain.overlays[index] = data[position++];
                                terrain.shapes[index] = (byte) ((opcode - 2) / 4);
                                terrain.rotations[index] = (byte) ((opcode - 2) & 0x3);
                            } else if (opcode <= 81) {
                                terrain.flags[index] = (byte) (opcode - 49);
                            } else {
                                terrain.underlays[index] = (byte) (opcode - 81);
                            }
                        }
                    }
                }
            }
        } catch (ArrayIndexOutOfBoundsException truncated) {
            // keep what was decoded
        }
        return terrain;
    }

    private static int index(int plane, int x, int y) {
        return (plane * SIZE + x) * SIZE + y;
    }

    int underlay(int plane, int x, int y) {
        return underlays[index(plane, x, y)] & 0xff;
    }

    int overlay(int plane, int x, int y) {
        return overlays[index(plane, x, y)] & 0xff;
    }

    int shape(int plane, int x, int y) {
        return shapes[index(plane, x, y)];
    }

    int rotation(int plane, int x, int y) {
        return rotations[index(plane, x, y)];
    }

    int flags(int plane, int x, int y) {
        return flags[index(plane, x, y)] & 0xff;
    }

    /** True if the tile is a bridge: what stands on plane 1 is drawn on the ground, as the game scene moves it down. */
    boolean bridge(int x, int y) {
        return (flags(1, x, y) & 0x2) != 0;
    }

    /** The bytes this terrain holds, for the cache's memory bound. */
    static int bytes() {
        return 5 * PLANES * SIZE * SIZE;
    }
}
