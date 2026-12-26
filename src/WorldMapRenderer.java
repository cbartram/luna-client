/**
 * Paints one 64x64 region of the world map at 4 pixels per tile, north up, by the rules the minimap uses for the
 * loaded scene ({@code client.method115}, {@code SceneGraph.method276} and {@code client.method150}): blended underlay
 * colours, overlay shapes, walls as white lines (red where they can be used), and map scenery sprites. Unlike the
 * minimap, every colour is fixed, so the map looks the same on every visit.
 * <p>
 * Pixel (px, py) of the result shows tile (px / 4, 63 - py / 4) of the region. Pixels without a tile stay 0.
 */
final class WorldMapRenderer {
    static final int TILE_PIXELS = 4;
    static final int SIZE = WorldMapTerrain.SIZE * TILE_PIXELS;

    /** Wall line colours: white, and red for walls with options such as doors. */
    static final int WALL = 0xeeeeee, USABLE_WALL = 0xee0000;

    /** How far the underlay blend reaches, as {@code Region.method167}: four tiles below and west, five above and east. */
    private static final int BLEND_LOW = 4, BLEND_HIGH = 5;
    private static final int APRON = WorldMapTerrain.SIZE + BLEND_LOW + BLEND_HIGH;

    /** Overlay shapes as 4x4 masks, a copy of {@code SceneGraph.anIntArrayArray504}; shape s uses mask s + 1. */
    private static final int[][] SHAPES = {new int[16], {1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1},
            {1, 0, 0, 0, 1, 1, 0, 0, 1, 1, 1, 0, 1, 1, 1, 1}, {1, 1, 0, 0, 1, 1, 0, 0, 1, 0, 0, 0, 1, 0, 0, 0},
            {0, 0, 1, 1, 0, 0, 1, 1, 0, 0, 0, 1, 0, 0, 0, 1}, {0, 1, 1, 1, 0, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1},
            {1, 1, 1, 0, 1, 1, 1, 0, 1, 1, 1, 1, 1, 1, 1, 1}, {1, 1, 0, 0, 1, 1, 0, 0, 1, 1, 0, 0, 1, 1, 0, 0},
            {0, 0, 0, 0, 0, 0, 0, 0, 1, 0, 0, 0, 1, 1, 0, 0}, {1, 1, 1, 1, 1, 1, 1, 1, 0, 1, 1, 1, 0, 0, 1, 1},
            {1, 1, 1, 1, 1, 1, 0, 0, 1, 0, 0, 0, 1, 0, 0, 0}, {0, 0, 0, 0, 0, 0, 1, 1, 0, 1, 1, 1, 0, 1, 1, 1},
            {0, 0, 0, 0, 0, 0, 0, 0, 0, 1, 1, 0, 1, 1, 1, 1}};
    /** The four quarter turns of a mask, a copy of {@code SceneGraph.anIntArrayArray505}. */
    private static final int[][] TURNS = {{0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15},
            {12, 8, 4, 0, 13, 9, 5, 1, 14, 10, 6, 2, 15, 11, 7, 3},
            {15, 14, 13, 12, 11, 10, 9, 8, 7, 6, 5, 4, 3, 2, 1, 0},
            {3, 7, 11, 15, 2, 6, 10, 14, 1, 5, 9, 13, 0, 4, 8, 12}};

    /** What the renderer needs to know about scenery. */
    interface Scenery {
        /** The map scenery sprite of an object, or -1. */
        int mapscene(int id);

        /** True if the object has options, which turns its wall red. */
        boolean usable(int id);

        /** The object's size in tiles along x and y. */
        int width(int id);

        int length(int id);
    }

    private final WorldMapFloors floors;
    private final WorldMapPalette palette;
    private final Scenery scenery;
    private final IndexedSprite[] mapscenes;
    private final int[] textureColours;

    /**
     * @param textureColours the map colour of each texture an overlay can show; a missing one draws grey
     * @param mapscenes      the map scenery sprites, untinted; may hold nulls
     */
    WorldMapRenderer(WorldMapFloors floors, WorldMapPalette palette, Scenery scenery, IndexedSprite[] mapscenes,
                     int[] textureColours) {
        this.floors = floors;
        this.palette = palette;
        this.scenery = scenery;
        this.mapscenes = mapscenes == null ? new IndexedSprite[0] : mapscenes;
        this.textureColours = textureColours == null ? new int[0] : textureColours;
    }

    /**
     * Paints a region seen from a plane.
     *
     * @param area  the terrain of the region and its eight neighbours, index {@code (dx + 1) + (dy + 1) * 3} for the
     *              neighbour dx regions east and dy regions north; nulls count as empty
     * @param locs  the region's unzipped object file, or null
     * @param plane the plane looked at, 0 for the ground
     * @param into  where to paint, {@link #SIZE} by {@link #SIZE} pixels; it is cleared first
     */
    void render(WorldMapTerrain[] area, byte[] locs, int plane, int[] into) {
        byte[][] allLocs = new byte[9][];
        allLocs[4] = locs;
        render(area, allLocs, plane, into);
    }

    /**
     * Paints a region seen from a plane, with the map scenery sprites of its neighbours that reach over its edge.
     *
     * @param locs the unzipped object files of the region and its neighbours, indexed as {@code area}; nulls count as
     *             empty
     */
    void render(WorldMapTerrain[] area, byte[][] locs, int plane, int[] into) {
        java.util.Arrays.fill(into, 0, SIZE * SIZE, 0);
        WorldMapTerrain terrain = area[4] == null ? WorldMapTerrain.empty() : area[4];
        int[][] underlays = new int[WorldMapTerrain.PLANES][];
        for (int y = 0; y < WorldMapTerrain.SIZE; y++) {
            for (int x = 0; x < WorldMapTerrain.SIZE; x++) {
                boolean bridge = terrain.bridge(x, y);
                int base = bridge ? plane + 1 : plane;
                if ((terrain.flags(plane, x, y) & 0x18) == 0 && base < WorldMapTerrain.PLANES) {
                    paintTile(area, terrain, underlays, base, x, y, into);
                }
                if (plane < 3 && (terrain.flags(plane + 1, x, y) & 0x8) != 0 && base + 1 < WorldMapTerrain.PLANES) {
                    paintTile(area, terrain, underlays, base + 1, x, y, into);
                }
            }
        }
        // the minimap draws the scene south to north, west to east, so the neighbours south and west of the region
        // go under its own scenery and the others over it
        for (int index : NEIGHBOURS_BEFORE) paintNeighbourSprites(area, locs, index, plane, into);
        if (locs[4] != null) paintScenery(terrain, locs[4], plane, into);
        for (int index : NEIGHBOURS_AFTER) paintNeighbourSprites(area, locs, index, plane, into);
    }

    /** The neighbours, by index into the area, whose sprites are drawn before and after the region's own scenery. */
    private static final int[] NEIGHBOURS_BEFORE = {0, 1, 2, 3}, NEIGHBOURS_AFTER = {5, 6, 7, 8};
    /** How many tiles past the region's edge a neighbour's map scenery may stand and still reach into it. */
    static final int SPRITE_REACH = 4;

    /**
     * Draws the map scenery sprites of one neighbour that stand near the region, so a sprite on a region's edge tile is
     * not cut off where the next region's image starts.
     */
    private void paintNeighbourSprites(WorldMapTerrain[] area, byte[][] locs, int index, int plane, int[] into) {
        byte[] neighbourLocs = locs[index];
        WorldMapTerrain neighbour = area[index];
        if (neighbourLocs == null || neighbour == null) return;
        int offsetX = (index % 3 - 1) * WorldMapTerrain.SIZE, offsetY = (index / 3 - 1) * WorldMapTerrain.SIZE;
        forEachPlacement(neighbourLocs, (id, x, y, locPlane, type, rotation) -> {
            int tileX = x + offsetX, tileY = y + offsetY;
            if (tileX < -SPRITE_REACH || tileY < -SPRITE_REACH || tileX >= WorldMapTerrain.SIZE + SPRITE_REACH
                    || tileY >= WorldMapTerrain.SIZE + SPRITE_REACH) return;
            if ((type > 3 && type < 9) || scenery.mapscene(id) == -1) return;
            if (level(neighbour, plane, locPlane, x, y) < 0) return;
            paintMapscene(id, tileX, tileY, into);
        });
    }

    /** Receives the placements of an object file. */
    interface Placement {
        void accept(int id, int x, int y, int plane, int type, int rotation);
    }

    /**
     * Reads an object file in the format of {@code Region.method179}: object ids as growing smart steps, each with its
     * placements as growing packed positions (plane, x and y) and a byte of type and rotation. A file cut short gives
     * the placements read before the cut.
     */
    static void forEachPlacement(byte[] locs, Placement placement) {
        JagBuffer buffer = new JagBuffer(locs);
        int id = -1;
        try {
            while (true) {
                int idStep = buffer.getSmart();
                if (idStep == 0) break;
                id += idStep;
                int position = 0;
                while (true) {
                    int positionStep = buffer.getSmart();
                    if (positionStep == 0) break;
                    position += positionStep - 1;
                    int attributes = buffer.getByte();
                    placement.accept(id, position >> 6 & 0x3f, position & 0x3f, position >> 12, attributes >> 2,
                            attributes & 0x3);
                }
            }
        } catch (ArrayIndexOutOfBoundsException truncated) {
            // keep what was read
        }
    }

    private void paintTile(WorldMapTerrain[] area, WorldMapTerrain terrain, int[][] underlays, int floorPlane, int x,
                           int y, int[] into) {
        int underlay = terrain.underlay(floorPlane, x, y), overlay = terrain.overlay(floorPlane, x, y);
        if (underlay == 0 && overlay == 0) return;
        int under = 0;
        if (underlay > 0) {
            if (underlays[floorPlane] == null) underlays[floorPlane] = blendUnderlays(area, floorPlane);
            int hsl = underlays[floorPlane][x + y * WorldMapTerrain.SIZE];
            if (hsl >= 0) under = palette.rgb(shade(hsl));
        }
        int start = x * TILE_PIXELS + (WorldMapTerrain.SIZE - 1 - y) * TILE_PIXELS * SIZE;
        if (overlay == 0 || overlay - 1 >= floors.count()) {
            if (under != 0) fill(into, start, under);
            return;
        }
        int over = overlayColour(overlay - 1);
        int shape = terrain.shape(floorPlane, x, y);
        if (shape == 0 || shape + 1 >= SHAPES.length) {
            fill(into, start, over);
            return;
        }
        int[] mask = SHAPES[shape + 1], turn = TURNS[terrain.rotation(floorPlane, x, y) & 3];
        int cell = 0;
        for (int row = 0; row < TILE_PIXELS; row++) {
            int pixel = start + row * SIZE;
            for (int column = 0; column < TILE_PIXELS; column++, cell++) {
                if (mask[turn[cell]] != 0) into[pixel + column] = over;
                else if (under != 0) into[pixel + column] = under;
            }
        }
    }

    /**
     * Whether the overlay of a tile covers one of its sixteen parts.
     *
     * @param shape the shape of the overlay as {@link WorldMapTerrain#shape} gives it, 0 for all of the tile.
     * @param east  how far east the part is, from 0 to 3, and the same for {@code north}.
     */
    static boolean covers(int shape, int rotation, int east, int north) {
        if (shape == 0 || shape + 1 >= SHAPES.length) return true;
        return SHAPES[shape + 1][TURNS[rotation & 3][(TILE_PIXELS - 1 - north) * TILE_PIXELS + east]] != 0;
    }

    private static void fill(int[] into, int start, int colour) {
        for (int row = 0; row < TILE_PIXELS; row++) {
            int pixel = start + row * SIZE;
            into[pixel] = colour;
            into[pixel + 1] = colour;
            into[pixel + 2] = colour;
            into[pixel + 3] = colour;
        }
    }

    private int overlayColour(int floor) {
        int texture = floors.texture(floor);
        if (texture >= 0) return texture < textureColours.length && textureColours[texture] != 0
                ? textureColours[texture] : 0x707070;
        return palette.rgb(shade(floors.overlayHsl(floor)));
    }

    /** The minimap's lightness for a packed colour, three quarters of it as {@code Region.method171(hsl, 96)}. */
    static int shade(int hsl) {
        int lightness = 96 * (hsl & 0x7f) / 128;
        if (lightness < 2) lightness = 2;
        else if (lightness > 126) lightness = 126;
        return (hsl & 0xff80) + lightness;
    }

    /**
     * Blends the underlays of a plane over the window {@code Region.method167} uses, reaching into the neighbouring
     * regions, and packs the result as the minimap does.
     *
     * @return the packed colour of each tile with an underlay, index x + y * 64, or -1
     */
    private int[] blendUnderlays(WorldMapTerrain[] area, int plane) {
        int stride = APRON + 1;
        long[] hue = new long[stride * stride];
        int[] saturation = new int[stride * stride], lightness = new int[stride * stride];
        int[] weight = new int[stride * stride], count = new int[stride * stride];
        for (int gy = 0; gy < APRON; gy++) {
            for (int gx = 0; gx < APRON; gx++) {
                int x = gx - BLEND_LOW, y = gy - BLEND_LOW;
                int floor = underlayAt(area, plane, x, y) - 1;
                int index = (gx + 1) + (gy + 1) * stride;
                int left = index - 1, below = index - stride, corner = below - 1;
                hue[index] = hue[left] + hue[below] - hue[corner];
                saturation[index] = saturation[left] + saturation[below] - saturation[corner];
                lightness[index] = lightness[left] + lightness[below] - lightness[corner];
                weight[index] = weight[left] + weight[below] - weight[corner];
                count[index] = count[left] + count[below] - count[corner];
                if (floor >= 0 && floor < floors.count()) {
                    hue[index] += floors.blendHue(floor);
                    saturation[index] += floors.blendSaturation(floor);
                    lightness[index] += floors.blendLightness(floor);
                    weight[index] += floors.blendWeight(floor);
                    count[index]++;
                }
            }
        }
        int window = BLEND_LOW + BLEND_HIGH + 1;
        int[] blended = new int[WorldMapTerrain.SIZE * WorldMapTerrain.SIZE];
        for (int y = 0; y < WorldMapTerrain.SIZE; y++) {
            for (int x = 0; x < WorldMapTerrain.SIZE; x++) {
                // the window of tile (x, y) starts at apron cell (x, y) and is window cells wide and high
                int low = x + y * stride, high = (x + window) + (y + window) * stride;
                int lowHigh = (x + window) + y * stride, highLow = x + (y + window) * stride;
                int tiles = count[high] - count[lowHigh] - count[highLow] + count[low];
                int weights = weight[high] - weight[lowHigh] - weight[highLow] + weight[low];
                if (tiles <= 0 || weights == 0) {
                    blended[x + y * WorldMapTerrain.SIZE] = -1;
                    continue;
                }
                long hues = hue[high] - hue[lowHigh] - hue[highLow] + hue[low];
                int h = (int) (hues * 256 / weights) & 0xff;
                int s = (saturation[high] - saturation[lowHigh] - saturation[highLow] + saturation[low]) / tiles;
                int l = (lightness[high] - lightness[lowHigh] - lightness[highLow] + lightness[low]) / tiles;
                blended[x + y * WorldMapTerrain.SIZE] = WorldMapFloors.pack(h, s, Math.max(0, Math.min(255, l)));
            }
        }
        return blended;
    }

    private static int underlayAt(WorldMapTerrain[] area, int plane, int x, int y) {
        int dx = x < 0 ? -1 : x >= WorldMapTerrain.SIZE ? 1 : 0;
        int dy = y < 0 ? -1 : y >= WorldMapTerrain.SIZE ? 1 : 0;
        WorldMapTerrain terrain = area[(dx + 1) + (dy + 1) * 3];
        if (terrain == null) return 0;
        return terrain.underlay(plane, x - dx * WorldMapTerrain.SIZE, y - dy * WorldMapTerrain.SIZE);
    }

    /**
     * Paints walls and map scenery. The scene keeps one wall and one ground decoration per tile, the last placed, and
     * the minimap draws the first other object standing on a tile; tiles are drawn south to north and west to east,
     * each with the plane looked at before the plane above it.
     */
    private void paintScenery(WorldMapTerrain terrain, byte[] locs, int plane, int[] into) {
        int tiles = WorldMapTerrain.SIZE * WorldMapTerrain.SIZE;
        // two levels per tile: the plane looked at, and the plane above where it shows through
        int[] walls = filled(2 * tiles), wallConfigs = new int[2 * tiles];
        int[] objects = filled(2 * tiles), objectConfigs = new int[2 * tiles];
        int[] decorations = filled(2 * tiles);
        boolean[] any = {false};
        forEachPlacement(locs, (id, x, y, locPlane, type, rotation) -> {
            int level = level(terrain, plane, locPlane, x, y);
            if (level < 0) return;
            int slot = level * tiles + x + y * WorldMapTerrain.SIZE;
            int config = type | rotation << 6;
            if (type <= 3) {
                walls[slot] = id;
                wallConfigs[slot] = config;
                any[0] = true;
            } else if (type == 22) {
                decorations[slot] = id;
                any[0] = true;
            } else if (type >= 9 && objects[slot] == -1) {
                objects[slot] = id;
                objectConfigs[slot] = config;
                any[0] = true;
            }
        });
        if (!any[0]) return;
        for (int y = 0; y < WorldMapTerrain.SIZE; y++) {
            for (int x = 0; x < WorldMapTerrain.SIZE; x++) {
                for (int level = 0; level < 2; level++) {
                    int slot = level * tiles + x + y * WorldMapTerrain.SIZE;
                    if (walls[slot] != -1) paintWall(walls[slot], wallConfigs[slot], x, y, into);
                    if (objects[slot] != -1) paintObject(objects[slot], objectConfigs[slot], x, y, into);
                    if (decorations[slot] != -1) paintMapscene(decorations[slot], x, y, into);
                }
            }
        }
    }

    private static int[] filled(int length) {
        int[] array = new int[length];
        java.util.Arrays.fill(array, -1);
        return array;
    }

    /**
     * Which of the two drawn levels an object placed on a plane of the file belongs to, or -1 when the map does not
     * show it: 0 for the plane looked at, 1 for the plane above where its tile shows through. A bridge tile drops what
     * stands on it by one plane, as the game scene does.
     */
    static int level(WorldMapTerrain terrain, int plane, int locPlane, int x, int y) {
        int scenePlane = terrain.bridge(x, y) ? locPlane - 1 : locPlane;
        if (scenePlane == plane && (terrain.flags(plane, x, y) & 0x18) == 0) return 0;
        if (scenePlane == plane + 1 && plane < 3 && (terrain.flags(plane + 1, x, y) & 0x8) != 0) return 1;
        return -1;
    }

    private void paintWall(int id, int config, int x, int y, int[] into) {
        if (scenery.mapscene(id) != -1) {
            paintMapscene(id, x, y, into);
            return;
        }
        int type = config & 0x1f, rotation = config >> 6 & 3;
        int colour = scenery.usable(id) ? USABLE_WALL : WALL;
        int left = x * TILE_PIXELS, top = (WorldMapTerrain.SIZE - 1 - y) * TILE_PIXELS;
        if (type == 0 || type == 2) side(into, left, top, rotation, colour);
        // a corner wall also covers the next side clockwise
        if (type == 2) side(into, left, top, rotation + 1 & 3, colour);
        if (type == 3) {
            // a corner post: one pixel at the corner the wall faces
            int column = rotation == 1 || rotation == 2 ? 3 : 0, row = rotation >= 2 ? 3 : 0;
            into[left + column + (top + row) * SIZE] = colour;
        }
    }

    /** Draws one side of a tile: west, north, east or south for rotations 0 to 3. */
    private static void side(int[] into, int left, int top, int rotation, int colour) {
        for (int step = 0; step < TILE_PIXELS; step++) {
            int column = rotation == 0 ? 0 : rotation == 2 ? 3 : step;
            int row = rotation == 1 ? 0 : rotation == 3 ? 3 : step;
            into[left + column + (top + row) * SIZE] = colour;
        }
    }

    private void paintObject(int id, int config, int x, int y, int[] into) {
        if (scenery.mapscene(id) != -1) {
            paintMapscene(id, x, y, into);
            return;
        }
        if ((config & 0x1f) != 9) return;
        int rotation = config >> 6 & 3;
        int colour = scenery.usable(id) ? USABLE_WALL : WALL;
        int left = x * TILE_PIXELS, top = (WorldMapTerrain.SIZE - 1 - y) * TILE_PIXELS;
        for (int step = 0; step < TILE_PIXELS; step++) {
            // rotations 0 and 2 run from the south west corner to the north east one
            int row = rotation == 0 || rotation == 2 ? 3 - step : step;
            into[left + step + (top + row) * SIZE] = colour;
        }
    }

    private void paintMapscene(int id, int x, int y, int[] into) {
        int index = scenery.mapscene(id);
        if (index < 0 || index >= mapscenes.length || mapscenes[index] == null) return;
        IndexedSprite sprite = mapscenes[index];
        int width = scenery.width(id), length = scenery.length(id);
        int left = x * TILE_PIXELS + (width * TILE_PIXELS - sprite.width_1518) / 2 + sprite.offsetX_1520;
        int top = (WorldMapTerrain.SIZE - y - length) * TILE_PIXELS + (length * TILE_PIXELS - sprite.height_1519) / 2
                + sprite.offsetY_1521;
        for (int row = 0; row < sprite.height_1519; row++) {
            int targetY = top + row;
            if (targetY < 0 || targetY >= SIZE) continue;
            for (int column = 0; column < sprite.width_1518; column++) {
                int targetX = left + column;
                if (targetX < 0 || targetX >= SIZE) continue;
                int colour = sprite.pixels_1516[column + row * sprite.width_1518] & 0xff;
                if (colour != 0) into[targetX + targetY * SIZE] = sprite.pixelColours_1517[colour];
            }
        }
    }
}
