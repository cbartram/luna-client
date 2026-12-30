import java.nio.ByteBuffer;

/**
 * The colours of the land in the scene, light and shadow included, and of the water next to it as if the land went on a
 * little way below. The water of the GPU renderer thins out into them at a shore, because the map has nothing under water
 * that could show through.
 *
 * <p>Four bytes for each of the {@link ShoreMap#CELLS} places along both axes of a tile, with the first row in the south
 * and the first column in the west: red, green and blue at {@link #BRIGHTNESS}, and 255 if there is a colour. Everything is
 * 0 for places without land close by.</p>
 */
final class BankColours {

    /** The tiles along a side of the scene. */
    static final int TILES = 104;
    /** The brightness setting that the colours are for, as for those in {@link GlWater}. */
    static final double BRIGHTNESS = 0.8;

    private static final int SIDE = TILES * ShoreMap.CELLS;
    /** Over how many cells the land goes on below the water. */
    private static final int SPREAD = 5;
    /** The colour of ground that is not drawn. */
    private static final int NO_COLOUR = 0xbc614e;

    /** Red, green and blue from 0 to 1 for each cell, and whether they are known. */
    private final float[] colours = new float[3 * SIDE * SIDE];
    private boolean[] known = new boolean[SIDE * SIDE];
    /** What each value from 0 to 255 of the brightness now is at {@link #BRIGHTNESS}, from 0 to 1. */
    private final float[] neutral = new float[256];
    /** The average colour of each texture at the brightness now, or null as long as nothing asked for it. */
    private final double[][] averages = new double[ThreeDimensionalCanvas.textures.length][];

    private BankColours() {
        for (int value = 0; value < 256; value++)
            neutral[value] = (float) Math.pow(value / 255.0, BRIGHTNESS / ThreeDimensionalCanvas.brightness);
    }

    /** Reads them from the ground of a scene. */
    static ByteBuffer of(SceneGraph scene) {
        BankColours banks = new BankColours();
        for (int x = 0; x < TILES; x++) for (int y = 0; y < TILES; y++) banks.read(scene.tiles, x, y);
        for (int step = 0; step < SPREAD; step++) banks.spread();
        return banks.texels();
    }

    /** Takes the lowest ground of a tile, which is the one below if there is a bridge. */
    private void read(Tile[][][] tiles, int x, int y) {
        for (Tile[][] plane : tiles) {
            Tile tile = plane[x][y];
            if (tile == null) continue;
            if (tile.aClass50_Sub3_1419 != null && ground(tile.aClass50_Sub3_1419, x, y) || ground(tile, x, y)) return;
        }
    }

    private boolean ground(Tile tile, int x, int y) {
        ScenegraphMember3 plain = tile.class3;
        if (plain != null) {
            face(x, y, 128, 128, 0, 128, 128, 0, plain.anInt97, plain.anInt98, plain.anInt96, plain.anInt99);
            face(x, y, 0, 0, 128, 0, 0, 128, plain.anInt95, plain.anInt96, plain.anInt98, plain.anInt99);
            return true;
        }
        ScenegraphMember20 shaped = tile.class20;
        if (shaped == null) return false;
        for (int face = 0; face < shaped.anIntArray409.length; face++) {
            int a = shaped.anIntArray409[face];
            int b = shaped.anIntArray410[face];
            int c = shaped.anIntArray411[face];
            face(x, y, shaped.anIntArray403[a] - 128 * x, shaped.anIntArray405[a] - 128 * y,
                    shaped.anIntArray403[b] - 128 * x, shaped.anIntArray405[b] - 128 * y,
                    shaped.anIntArray403[c] - 128 * x, shaped.anIntArray405[c] - 128 * y, shaped.anIntArray406[face],
                    shaped.anIntArray407[face], shaped.anIntArray408[face],
                    shaped.anIntArray412 == null ? -1 : shaped.anIntArray412[face]);
        }
        return true;
    }

    /**
     * Colours the cells whose middle a triangle of land covers.
     *
     * @param xA the place of the first corner in the tile, from 0 to 128, and the same for the next five.
     * @param colourA the colour of that corner, or only its shade if there is a texture, which is -1 for none.
     */
    private void face(int x, int y, int xA, int yA, int xB, int yB, int xC, int yC, int colourA, int colourB, int colourC,
                      int texture) {
        if (texture == -1 ? colourA == NO_COLOUR || WaterLook.isFall(colourA)
                : WaterLook.isGround(texture) || ThreeDimensionalCanvas.textures[texture] == null) return;
        int area = (xB - xA) * (yC - yA) - (xC - xA) * (yB - yA);
        if (area == 0) return;
        int first = rgb(colourA, texture);
        int second = rgb(colourB, texture);
        int third = rgb(colourC, texture);
        int cell = 128 / ShoreMap.CELLS;
        for (int row = 0; row < ShoreMap.CELLS; row++) {
            for (int column = 0; column < ShoreMap.CELLS; column++) {
                int atX = column * cell + cell / 2;
                int atY = row * cell + cell / 2;
                float b = (float) ((atX - xA) * (yC - yA) - (xC - xA) * (atY - yA)) / area;
                float c = (float) ((xB - xA) * (atY - yA) - (atX - xA) * (yB - yA)) / area;
                if (b < 0 || c < 0 || b + c > 1) continue;
                int index = (y * ShoreMap.CELLS + row) * SIDE + x * ShoreMap.CELLS + column;
                known[index] = true;
                for (int channel = 0; channel < 3; channel++) {
                    int shift = 16 - 8 * channel;
                    colours[3 * index + channel] = neutral[first >> shift & 0xff] * (1 - b - c)
                            + neutral[second >> shift & 0xff] * b + neutral[third >> shift & 0xff] * c;
                }
            }
        }
    }

    /** The colour at the brightness now. */
    private int rgb(int value, int texture) {
        if (texture == -1) return ThreeDimensionalCanvas.anIntArray1548[value & 0xffff];
        if (averages[texture] == null) averages[texture] = average(texture);
        int rgb = 0;
        for (double part : averages[texture]) rgb = rgb << 8 | (int) Math.round(part * remaining(value));
        return rgb;
    }

    /** Red, green and blue from 0 to 255, over all pixels of a texture. */
    private static double[] average(int texture) {
        byte[] pixels = ThreeDimensionalCanvas.textures[texture].pixels_1516;
        int[] palette = ThreeDimensionalCanvas.anIntArrayArray1549[texture];
        double[] average = new double[3];
        for (byte pixel : pixels)
            for (int channel = 0; channel < 3; channel++)
                average[channel] += (double) (palette[pixel & 0xff] >> 16 - 8 * channel & 0xff) / pixels.length;
        return average;
    }

    /** How much of a texture's colour a shade leaves, as in {@link GlBackend#PAINT}. */
    private static double remaining(int shade) {
        double level = Math.clamp(shade / 16.0 - 0.5, 0, 7);
        return Math.max(1 - level / 8, 0.75 - level / 16);
    }

    /** Gives the places next to known ones the average of those. */
    private void spread() {
        boolean[] before = known;
        known = before.clone();
        for (int y = 0; y < SIDE; y++)
            for (int x = 0; x < SIDE; x++) if (!before[y * SIDE + x]) average(before, x, y);
    }

    private void average(boolean[] before, int x, int y) {
        int count = 0;
        float red = 0;
        float green = 0;
        float blue = 0;
        for (int atY = Math.max(0, y - 1); atY <= Math.min(SIDE - 1, y + 1); atY++) {
            for (int atX = Math.max(0, x - 1); atX <= Math.min(SIDE - 1, x + 1); atX++) {
                int other = atY * SIDE + atX;
                if (!before[other]) continue;
                count++;
                red += colours[3 * other];
                green += colours[3 * other + 1];
                blue += colours[3 * other + 2];
            }
        }
        if (count == 0) return;
        int index = y * SIDE + x;
        known[index] = true;
        colours[3 * index] = red / count;
        colours[3 * index + 1] = green / count;
        colours[3 * index + 2] = blue / count;
    }

    private ByteBuffer texels() {
        ByteBuffer texels = ByteBuffer.allocateDirect(4 * SIDE * SIDE);
        for (int index = 0; index < SIDE * SIDE; index++) {
            for (int channel = 0; channel < 3; channel++)
                texels.put((byte) Math.round(255 * Math.min(1, colours[3 * index + channel])));
            texels.put((byte) (known[index] ? 255 : 0));
        }
        return texels.flip();
    }
}
