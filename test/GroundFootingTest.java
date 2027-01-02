import luna.ClientConfigurationFixture;

import java.util.Arrays;

/**
 * Checks how a flat model takes the shape of uneven ground: one of several tiles ends at the ground's heights along its
 * edges, so that two neighbours meet, one of a single tile keeps the slope of its corners, and a turned one stands on
 * the swapped footprint.
 */
public final class GroundFootingTest {

    private static final int[][] GROUND = ground();
    private static final int MODEL = 40000;

    public static void main(String[] args) throws Exception {
        try (ClientConfigurationFixture ignored = ClientConfigurationFixture.install()) {
            neighbours();
            turned();
            diagonal();
            singleTile();
            edgeOfTheMap();
            System.out.println("GroundFootingTest passed");
        }
    }

    private static void neighbours() {
        ObjectDefinition definition = definition(3, 3);
        flat(definition, 3, 3);
        Model west = place(definition, 10, 0, 1, 2);
        Model east = place(definition, 10, 0, 4, 2);
        onGround(west, GroundFooting.of(definition, 10, 0, GROUND, 1, 2), 1 * 128 + 192, 2 * 128 + 192);
        onGround(east, GroundFooting.of(definition, 10, 0, GROUND, 4, 2), 4 * 128 + 192, 2 * 128 + 192);
        int shared = 0;
        for (int a = 0; a < west.verticesCount; a++)
            for (int b = 0; b < east.verticesCount; b++)
                if (west.verticesX[a] == 192 && east.verticesX[b] == -192 && west.verticesZ[a] == east.verticesZ[b]) {
                    int westY = GroundFooting.of(definition, 10, 0, GROUND, 1, 2).height() + west.verticesY[a];
                    int eastY = GroundFooting.of(definition, 10, 0, GROUND, 4, 2).height() + east.verticesY[b];
                    check(westY == eastY, "the neighbours meet: " + westY + " and " + eastY);
                    shared++;
                }
        check(shared == 7, "the neighbours share an edge: " + shared);
        check(west.height >= 0 && west.maxBottomExtent > 0, "the bounds follow the vertices");
    }

    private static void turned() {
        ObjectDefinition definition = definition(3, 1);
        flat(definition, 3, 1);
        GroundFooting footing = GroundFooting.of(definition, 10, 1, GROUND, 2, 1);
        check(footing.x() == 2 * 128 + 64 && footing.z() == 1 * 128 + 192, "the footprint is swapped: " + footing);
        Model model = place(definition, 10, 1, 2, 1);
        check(Arrays.stream(model.verticesX, 0, model.verticesCount).max().orElseThrow() == 64
                && Arrays.stream(model.verticesZ, 0, model.verticesCount).max().orElseThrow() == 192, "it is turned");
        onGround(model, footing, 2 * 128 + 64, 1 * 128 + 192);
    }

    /** Type 11 is turned by an eighth while it is drawn, so the ground is read where that puts each vertex. */
    private static void diagonal() {
        ObjectDefinition definition = definition(2, 2);
        flat(definition, 2, 2);
        GroundFooting footing = GroundFooting.of(definition, 11, 0, GROUND, 3, 3);
        check(footing.yaw() == 256, "turned by an eighth: " + footing);
        Model model = definition.method431(10, 0, corner(3, 3), corner(4, 3), corner(4, 4), corner(3, 4), -1, footing);
        for (int v = 0; v < model.verticesCount; v++) {
            int sine = Model.sineTable[256];
            int cosine = Model.cosineTable[256];
            int x = model.verticesZ[v] * sine + model.verticesX[v] * cosine >> 16;
            int z = model.verticesZ[v] * cosine - model.verticesX[v] * sine >> 16;
            int expected = height(footing.x() + x, footing.z() + z);
            check(footing.height() + model.verticesY[v] == expected, "vertex " + v + " lies on the ground");
        }
    }

    private static void singleTile() {
        ObjectDefinition definition = definition(1, 1);
        flat(definition, 1, 1);
        check(GroundFooting.of(definition, 10, 0, GROUND, 5, 5) == null, "one tile has no footing");
        Model model = place(definition, 10, 0, 5, 5);
        int mean = (corner(5, 5) + corner(6, 5) + corner(6, 6) + corner(5, 6)) / 4;
        for (int v = 0; v < model.verticesCount; v++) {
            int x = model.verticesX[v] + 64;
            int z = model.verticesZ[v] + 64;
            int south = corner(5, 5) + (corner(6, 5) - corner(5, 5)) * x / 128;
            int north = corner(5, 6) + (corner(6, 6) - corner(5, 6)) * x / 128;
            check(model.verticesY[v] == south + (north - south) * z / 128 - mean, "the slope of the corners, vertex " + v);
        }

        ObjectDefinition level = definition(3, 3);
        level.aBoolean769 = false;
        flat(level, 3, 3);
        check(GroundFooting.of(level, 10, 0, GROUND, 1, 1) == null, "what does not follow the ground has no footing");
        check(Arrays.stream(place(level, 10, 0, 1, 1).verticesY).allMatch(y -> y == 0), "and stays flat");
    }

    private static void edgeOfTheMap() {
        ObjectDefinition definition = definition(3, 3);
        flat(definition, 3, 3);
        int last = GROUND.length - 2;
        Model model = place(definition, 10, 0, last, last);
        onGround(model, GroundFooting.of(definition, 10, 0, GROUND, last, last), last * 128 + 192, last * 128 + 192);
    }

    private static void onGround(Model model, GroundFooting footing, int x, int z) {
        check(footing.x() == x && footing.z() == z, "the middle of the footprint: " + footing);
        int edge = (GROUND.length - 1) * 128;
        for (int v = 0; v < model.verticesCount; v++) {
            int expected = height(Math.min(x + model.verticesX[v], edge), Math.min(z + model.verticesZ[v], edge));
            check(footing.height() + model.verticesY[v] == expected, "vertex " + v + " lies on the ground");
        }
    }

    private static Model place(ObjectDefinition definition, int type, int orientation, int x, int y) {
        return definition.method431(type, orientation, corner(x, y), corner(x + 1, y), corner(x + 1, y + 1),
                corner(x, y + 1), -1, GroundFooting.of(definition, type, orientation, GROUND, x, y));
    }

    private static ObjectDefinition definition(int width, int length) {
        ObjectDefinition definition = new ObjectDefinition();
        definition.reset();
        definition.id = MODEL + width * 16 + length;
        definition.anInt801 = width;
        definition.anInt775 = length;
        definition.aBoolean769 = true;
        definition.anIntArray763 = new int[]{definition.id};
        return definition;
    }

    /** Puts a flat sheet of the given tiles, with vertices every half tile, where the definition finds its model. */
    private static void flat(ObjectDefinition definition, int width, int length) {
        Model model = new Model(-1);
        int columns = width * 2 + 1;
        int rows = length * 2 + 1;
        model.verticesCount = columns * rows;
        model.verticesX = new int[model.verticesCount];
        model.verticesY = new int[model.verticesCount];
        model.verticesZ = new int[model.verticesCount];
        for (int v = 0; v < model.verticesCount; v++) {
            model.verticesX[v] = v % columns * 64 - width * 64;
            model.verticesZ[v] = v / columns * 64 - length * 64;
        }
        model.faceCount = 1;
        model.faceIndicesX = new int[]{0};
        model.faceIndicesY = new int[]{columns};
        model.faceIndicesZ = new int[]{1};
        model.colors = new int[]{100};
        ObjectDefinition.lruHashTable.put(model, definition.anIntArray763[0]);
        ObjectDefinition.aClass33_762 = new LruHashTable(30);
    }

    private static int[][] ground() {
        int[][] heights = new int[12][12];
        for (int x = 0; x < heights.length; x++)
            for (int y = 0; y < heights[x].length; y++)
                heights[x][y] = -200 - (x * x * 7 + x * y * 5 + y * 11 + (x + y) % 3 * 23);
        return heights;
    }

    private static int corner(int x, int y) {
        return GROUND[x][y];
    }

    private static int height(int x, int z) {
        int tileX = Math.min(x >> 7, GROUND.length - 2);
        int tileZ = Math.min(z >> 7, GROUND.length - 2);
        int east = x - tileX * 128;
        int north = z - tileZ * 128;
        int south = GROUND[tileX][tileZ] * (128 - east) + GROUND[tileX + 1][tileZ] * east >> 7;
        int northSide = GROUND[tileX][tileZ + 1] * (128 - east) + GROUND[tileX + 1][tileZ + 1] * east >> 7;
        return south * (128 - north) + northSide * north >> 7;
    }

    private static void check(boolean passed, String message) {
        if (!passed) throw new AssertionError(message);
    }
}
