import java.util.Arrays;
import luna.BilinearSampling;

/**
 * Draws scaled viewport interfaces directly over the full-resolution game view.
 *
 * @author lare96
 */
final class InterfaceRaster {

    private final GameCanvasSize canvas;
    private final BilinearSampling.Axis columns;
    private final BilinearSampling.Axis rows;
    private int[] modelLineOffsets;

    InterfaceRaster(GameCanvasSize canvas) {
        this.canvas = canvas;
        columns = BilinearSampling.Axis.forPixelArt(canvas.renderWidth(), canvas.displayWidth());
        rows = BilinearSampling.Axis.forPixelArt(canvas.renderHeight(), canvas.displayHeight());
    }

    int width() {
        return canvas.displayWidth();
    }

    int height() {
        return canvas.displayHeight();
    }

    int x(int x) {
        return canvas.displayX(x);
    }

    int y(int y) {
        return canvas.displayY(y);
    }

    /** The column that a pixel of the game view belongs to, the other way round than {@link #x}. */
    int sourceX(int x) {
        return canvas.renderX(x);
    }

    int sourceY(int y) {
        return canvas.renderY(y);
    }

    void bind(int[] pixels) {
        Drawable.putPixels(canvas.renderWidth(), canvas.renderHeight(), pixels);
        Drawable.interfaceRaster = this;
    }

    void fill(int x, int y, int width, int height, int color, int alpha) {
        int left = x(Math.max(x, Drawable.startX));
        int top = y(Math.max(y, Drawable.startY));
        int right = x(Math.min(x + width, Drawable.endX));
        int bottom = y(Math.min(y + height, Drawable.endY));
        if (left >= right || top >= bottom) return;
        int[] pixels = Drawable.pixels;
        for (int row = top; row < bottom; row++) {
            int start = row * width() + left;
            int end = start + right - left;
            if (alpha == 256) {
                Arrays.fill(pixels, start, end, color);
            } else {
                for (int index = start; index < end; index++) pixels[index] = blend(color, pixels[index], alpha);
            }
        }
    }

    void drawSprite(int x, int y, int width, int height, int[] colors, byte[] indices, boolean opaque, int alpha) {
        int edge = opaque ? 0 : 1;
        int left = Math.max(x(Drawable.startX), x(x) - edge);
        int top = Math.max(y(Drawable.startY), y(y) - edge);
        int right = Math.min(x(Drawable.endX), x(x + width) + edge);
        int bottom = Math.min(y(Drawable.endY), y(y + height) + edge);
        int[] pixels = Drawable.pixels;
        for (int row = top; row < bottom; row++) {
            int sourceY = rows.first(row) - y;
            int weightY = rows.weight(row);
            int target = row * width();
            for (int column = left; column < right; column++) {
                int sourceX = columns.first(column) - x;
                int color = BilinearSampling.argb(
                        spritePixel(colors, indices, width, height, sourceX, sourceY, opaque),
                        spritePixel(colors, indices, width, height, sourceX + 1, sourceY, opaque),
                        spritePixel(colors, indices, width, height, sourceX, sourceY + 1, opaque),
                        spritePixel(colors, indices, width, height, sourceX + 1, sourceY + 1, opaque),
                        columns.weight(column), weightY);
                int opacity = ((color >>> 24) * alpha + 127) / 255;
                if (opacity == 0) continue;
                int pixel = target + column;
                pixels[pixel] = opacity == 256 ? color & 0xffffff : blend(color, pixels[pixel], opacity);
            }
        }
    }

    private static int spritePixel(int[] colors, byte[] indices, int width, int height, int x, int y, boolean opaque) {
        if (opaque) {
            x = Math.clamp(x, 0, width - 1);
            y = Math.clamp(y, 0, height - 1);
        } else if (x < 0 || x >= width || y < 0 || y >= height) {
            return 0;
        }
        int index = y * width + x;
        int sample = indices == null ? colors[index] : indices[index] & 0xff;
        if (sample == 0 && !opaque) return 0;
        return 0xff000000 | (indices == null ? sample : colors[sample]);
    }

    void drawGlyph(int x, int y, int width, int height, byte[] glyph, int color, int alpha) {
        int left = Math.max(x(Drawable.startX), x(x) - 1);
        int top = Math.max(y(Drawable.startY), y(y) - 1);
        int right = Math.min(x(Drawable.endX - 1), x(x + width) + 1);
        int bottom = Math.min(y(Drawable.endY - 1), y(y + height) + 1);
        int[] pixels = Drawable.pixels;
        for (int row = top; row < bottom; row++) {
            int sourceY = rows.first(row) - y;
            int weightY = rows.weight(row);
            int target = row * width();
            for (int column = left; column < right; column++) {
                int sourceX = columns.first(column) - x;
                int opacity = BilinearSampling.coverage(
                        glyphCoverage(glyph, width, height, sourceX, sourceY, alpha),
                        glyphCoverage(glyph, width, height, sourceX + 1, sourceY, alpha),
                        glyphCoverage(glyph, width, height, sourceX, sourceY + 1, alpha),
                        glyphCoverage(glyph, width, height, sourceX + 1, sourceY + 1, alpha),
                        columns.weight(column), weightY);
                if (opacity == 0) continue;
                int pixel = target + column;
                pixels[pixel] = opacity == 256 ? color : blend(color, pixels[pixel], opacity);
            }
        }
    }

    private static int glyphCoverage(byte[] glyph, int width, int height, int x, int y, int alpha) {
        return x >= 0 && x < width && y >= 0 && y < height && glyph[y * width + x] != 0 ? alpha : 0;
    }

    private static int blend(int color, int background, int alpha) {
        int inverse = 256 - alpha;
        int redBlue = (color & 0xff00ff) * alpha + (background & 0xff00ff) * inverse;
        int green = (color & 0xff00) * alpha + (background & 0xff00) * inverse;
        return ((redBlue & 0xff00ff00) | (green & 0xff0000)) >>> 8;
    }

    void drawModel(Model model, int centerX, int centerY, int pitch, int yaw, int distanceY, int distanceZ) {
        int left = Drawable.startX, top = Drawable.startY, right = Drawable.endX, bottom = Drawable.endY;
        int[] originalOffsets = ThreeDimensionalCanvas.lineOffsets;
        int originalCenterX = ThreeDimensionalCanvas.halfParentWidth;
        int originalCenterY = ThreeDimensionalCanvas.halfParentHeight;
        if (modelLineOffsets == null) {
            modelLineOffsets = new int[height()];
            for (int row = 0; row < modelLineOffsets.length; row++) modelLineOffsets[row] = row * width();
        }
        int[] pixels = Drawable.pixels;
        Drawable.putPixels(width(), height(), pixels);
        Drawable.recalcEdges(y(top), x(left), y(bottom), x(right), true);
        ThreeDimensionalCanvas.lineOffsets = modelLineOffsets;
        ThreeDimensionalCanvas.halfParentWidth = x(centerX);
        ThreeDimensionalCanvas.halfParentHeight = y(centerY);
        int projection = x(centerX + Model.WIDGET_PROJECTION_SCALE) - x(centerX);
        try {
            model.viewportTransform(0, yaw, 0, pitch, 0, distanceY, distanceZ, projection);
        } finally {
            ThreeDimensionalCanvas.lineOffsets = originalOffsets;
            ThreeDimensionalCanvas.halfParentWidth = originalCenterX;
            ThreeDimensionalCanvas.halfParentHeight = originalCenterY;
            bind(pixels);
            Drawable.recalcEdges(top, left, bottom, right, true);
        }
    }
}
