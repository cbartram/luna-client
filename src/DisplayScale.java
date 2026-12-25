import java.awt.Graphics2D;
import java.awt.GraphicsConfiguration;
import java.awt.geom.AffineTransform;

/**
 * The display scaling of the system, such as the 150% Windows picks for a 4K screen. AWT counts windows and mouse
 * positions in scaled units, so at 150% one of them is one and a half pixels of the screen, and an image that is drawn
 * into the window is enlarged by as much. The nearest pixel is repeated for that, which makes smooth edges jagged.
 *
 * <p>To show every pixel as it is, the game draws a picture as large as the window is in {@link #pixels}, and
 * {@link #removeFrom} takes the enlargement away.</p>
 */
final class DisplayScale {

    /** The scale of a screen that shows every unit as one pixel. */
    static final double NONE = 1.0;

    /** Keeps a product such as 100 * 1.1 = 110.00000000000001 from counting as one pixel more. */
    private static final double ROUNDING = 1.0 / 1024.0;

    private DisplayScale() {
    }

    /** How many pixels wide a unit is on the screen of this configuration, and never less than one. */
    static double of(GraphicsConfiguration configuration) {
        return configuration == null ? NONE : Math.max(NONE, configuration.getDefaultTransform().getScaleX());
    }

    /** The pixels that cover a length, also where it ends inside of one. */
    static int pixels(int length, double scale) {
        return scale == NONE ? length : (int) Math.ceil(length * scale - ROUNDING);
    }

    /**
     * The pixel at a position of the window's content, which is negative left of or above it. It is the first one that
     * {@link GameCanvasSize} draws for this unit of a layout as large as the content, so the interface gets the same
     * position back from it.
     *
     * @param length the width or height of the content in units of the window
     */
    static int pixelAt(int position, int length, double scale) {
        if (scale == NONE || length <= 0) return position;
        return (int) Math.ceilDiv((long) position * pixels(length, scale), length);
    }

    /** The unit of the window that a pixel belongs to, the other way round than {@link #pixelAt}. */
    static int unitAt(int pixel, int length, double scale) {
        if (scale == NONE || length <= 0) return pixel;
        return (int) Math.floorDiv((long) pixel * length, pixels(length, scale));
    }

    /** Lets this window's graphics draw images pixel for pixel. Its origin stays, moved to the nearest whole pixel. */
    static void removeFrom(Graphics2D graphics) {
        AffineTransform scaled = graphics.getTransform();
        graphics.setTransform(AffineTransform.getTranslateInstance(Math.round(scaled.getTranslateX()),
                Math.round(scaled.getTranslateY())));
    }
}
