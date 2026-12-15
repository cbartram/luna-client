/**
 * Scales and draws the minimap at the zoom the player picked with the mouse wheel.
 * <p>
 * The client can also vary the minimap scale a little by itself ({@code client.anInt1233}, an anti bot value the server
 * ignores, 0 unless {@code client.CAMERA_DRIFT} is on), so the player's zoom is applied on top of it. A zoom is screen
 * pixels per map image pixel, times 256. The map image has four pixels per tile.
 */
final class MinimapZoom {
    static final int DEFAULT = 256;
    static final int MIN = 128;
    static final int MAX = 512;

    private MinimapZoom() {
    }

    /**
     * Map image pixels per screen pixel, times 256: the scale the minimap drawing and click code use.
     *
     * @param noise the client's own scale offset, {@code client.anInt1233}
     */
    static int scale(int noise, int zoom) {
        return (256 + noise) * DEFAULT / zoom;
    }

    /**
     * Squared distance on screen of a point given in map image pixels from the player.
     */
    static int distanceSquared(int dx, int dy, int zoom) {
        int x = dx * zoom / DEFAULT;
        int y = dy * zoom / DEFAULT;
        return x * x + y * y;
    }

    /**
     * Draws the map image rotated and scaled the same way as {@link RgbSprite#method465}, but black where the view
     * reaches past the edge of the image, which a zoomed out map does near the edge of the loaded area.
     *
     * @param left       left edge of the drawn area in the current drawing target
     * @param top        top edge of the drawn area
     * @param centerX    the map image pixel drawn at the centre of the area
     * @param centerY    the map image pixel drawn at the centre of the area
     * @param angle      rotation, 0 to 2047
     * @param scale      map image pixels per screen pixel, times 256, see {@link #scale}
     * @param rowLengths how many pixels each row draws
     * @param rowOffsets where each row starts, from the left edge
     */
    static void drawRotated(RgbSprite map, int left, int top, int width, int height, int centerX, int centerY,
                            int angle, int scale, int[] rowLengths, int[] rowOffsets) {
        int sin = (int) (Math.sin(angle / 326.11000000000001D) * 65536D) * scale >> 8;
        int cos = (int) (Math.cos(angle / 326.11000000000001D) * 65536D) * scale >> 8;
        int startX = -width / 2;
        int startY = -height / 2;
        int rowX = (centerX << 16) + (startY * sin + startX * cos);
        int rowY = (centerY << 16) + (startY * cos - startX * sin);
        int rowStart = left + top * Drawable.width;
        int[] source = map.pixels_1489;
        int sourceWidth = map.width_1490;
        int sourceHeight = map.height_1491;
        for (int row = 0; row < height; row++) {
            int offset = rowOffsets[row];
            int pixel = rowStart + offset;
            int x = rowX + cos * offset;
            int y = rowY - sin * offset;
            for (int remaining = rowLengths[row]; remaining > 0; remaining--) {
                int sourceX = x >> 16;
                int sourceY = y >> 16;
                Drawable.pixels[pixel++] = sourceX >= 0 && sourceY >= 0 && sourceX < sourceWidth
                        && sourceY < sourceHeight ? source[sourceX + sourceY * sourceWidth] : 0;
                x += cos;
                y -= sin;
            }
            rowX += sin;
            rowY += cos;
            rowStart += Drawable.width;
        }
    }
}
