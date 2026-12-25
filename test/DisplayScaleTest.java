import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;

/**
 * Checks the pixels of windows and mouse positions on screens with display scaling, and that a picture as large as the
 * window's pixels reaches the screen without being enlarged.
 */
public final class DisplayScaleTest {

    private static final double[] SCALES = {1.0, 1.1, 1.25, 1.5, 1.75, 2.0, 2.25, 3.0};

    public static void main(String[] args) {
        sizes();
        positions();
        pixelExactDrawing();
        check(DisplayScale.of(null) == DisplayScale.NONE, "a window without a screen has no scaling");
        System.out.println("DisplayScaleTest passed");
    }

    private static void sizes() {
        check(DisplayScale.pixels(2560, 1.5) == 3840 && DisplayScale.pixels(1392, 1.5) == 2088,
                "a full screen window at 150% has the pixels of the screen");
        check(DisplayScale.pixels(853, 1.5) == 1280, "a pixel that the window covers in part counts");
        check(DisplayScale.pixels(100, 1.1) == 110, "a product that is inexact in binary does not add a pixel");
        for (double scale : SCALES) {
            check(DisplayScale.pixels(0, scale) == 0, "nothing has no pixels");
            for (int length = 1; length < 4000; length++)
                check(DisplayScale.pixels(length, scale) > DisplayScale.pixels(length - 1, scale),
                        "a window that grows gets more pixels, so every resize is noticed");
        }
        for (int length = 0; length < 4000; length++)
            check(DisplayScale.pixels(length, DisplayScale.NONE) == length, "without scaling the sizes are the same");
    }

    private static void positions() {
        for (double scale : SCALES) {
            for (int length : new int[] {765, 1277, 1366, 1921, 2560}) {
                int pixels = DisplayScale.pixels(length, scale);
                GameCanvasSize canvas = GameCanvasSize.fit(pixels, pixels, length, length, 100);
                check(DisplayScale.pixelAt(0, length, scale) == 0, "the origin stays the origin");
                check(DisplayScale.pixelAt(-1, length, scale) < 0, "left of the content stays outside of it");
                check(DisplayScale.unitAt(-1, length, scale) == -1, "a mouse outside of the window stays outside");
                for (int position = 0; position < length; position++) {
                    int pixel = DisplayScale.pixelAt(position, length, scale);
                    check(pixel >= 0 && pixel < pixels, "a position in the window is a pixel of it");
                    check(canvas.renderX(pixel) == position && canvas.renderY(pixel) == position,
                            "the interface gets position " + position + " of " + length + " back at " + scale);
                    check(DisplayScale.unitAt(pixel, length, scale) == position, "and so does the server");
                }
            }
        }
        check(DisplayScale.pixelAt(300, 0, 1.5) == 300, "a window without a size changes nothing");
    }

    private static void pixelExactDrawing() {
        int size = 40, left = 8, top = 31;
        for (double scale : SCALES) {
            int pixels = DisplayScale.pixels(size, scale);
            BufferedImage picture = new BufferedImage(pixels, pixels, BufferedImage.TYPE_INT_RGB);
            for (int y = 0; y < pixels; y++)
                for (int x = 0; x < pixels; x++) picture.setRGB(x, y, colour(x, y));
            BufferedImage screen = new BufferedImage(400, 400, BufferedImage.TYPE_INT_RGB);
            Graphics2D window = screen.createGraphics();
            window.setColor(Color.WHITE);
            window.fillRect(0, 0, 400, 400);
            window.scale(scale, scale);
            window.translate(left, top);
            DisplayScale.removeFrom(window);
            window.drawImage(picture, 0, 0, null);
            window.dispose();
            int x0 = (int) Math.round(left * scale), y0 = (int) Math.round(top * scale);
            for (int y = 0; y < pixels; y++)
                for (int x = 0; x < pixels; x++)
                    check((screen.getRGB(x0 + x, y0 + y) & 0xffffff) == colour(x, y),
                            "pixel " + x + "," + y + " is shown once and as it is at " + scale);
            check((screen.getRGB(x0 - 1, y0) & 0xffffff) == 0xffffff && (screen.getRGB(x0 + pixels, y0) & 0xffffff) == 0xffffff,
                    "nothing is drawn beside the picture at " + scale);
        }
    }

    private static int colour(int x, int y) {
        return x << 16 | y << 8 | (x + y) % 2 * 255;
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
