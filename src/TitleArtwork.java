import java.awt.Canvas;
import java.awt.image.BufferedImage;

/**
 * Composes the title screen's background and logo from the game cache.
 *
 * @author lare96
 */
public final class TitleArtwork {

    public static final int WIDTH = 765;
    public static final int HEIGHT = 503;
    public static final int LOGO_Y = 18;

    private static final int HALF_WIDTH = 383;

    private final BufferedImage image = new BufferedImage(WIDTH, HEIGHT, BufferedImage.TYPE_INT_RGB);

    public TitleArtwork(Archive archive) {
        drawBackground(new RgbSprite(archive.get("title.dat"), new Canvas()));
        drawLogo(new RgbSprite(archive, "logo", 0));
    }

    /**
     * Returns the complete title image, which stays the same for the whole session.
     */
    public BufferedImage image() {
        return image;
    }

    /**
     * Draws the cached half of the background and its mirror image.
     */
    private void drawBackground(RgbSprite half) {
        if (half.width_1490 != HALF_WIDTH || half.height_1491 != HEIGHT) {
            throw new IllegalArgumentException("Expected the cached 383x503 title background");
        }
        for (int y = 0; y < HEIGHT; y++) {
            for (int x = 0; x < WIDTH; x++) {
                int sourceX = x < 382 ? x : WIDTH - 1 - x;
                image.setRGB(x, y, half.pixels_1489[y * HALF_WIDTH + sourceX]);
            }
        }
    }

    private void drawLogo(RgbSprite logo) {
        int originX = (WIDTH - 1) / 2 - logo.width_1490 / 2 + logo.attrib_492;
        int originY = LOGO_Y + logo.attrib_1493;
        for (int y = 0; y < logo.height_1491; y++) {
            for (int x = 0; x < logo.width_1490; x++) {
                int pixel = logo.pixels_1489[y * logo.width_1490 + x];
                int targetX = originX + x;
                int targetY = originY + y;
                if (pixel != 0 && targetX >= 0 && targetX < WIDTH && targetY >= 0 && targetY < 171) {
                    image.setRGB(targetX, targetY, pixel);
                }
            }
        }
    }
}
