import luna.ClientConfigurationFixture;

import javax.imageio.ImageIO;
import java.awt.Canvas;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.util.HashMap;
import java.util.Map;

/**
 * Verifies that the composed title has the exact pixels of the original 377 drawing code.
 *
 * @author lare96
 */
public final class TitleArtworkTest {

    public static void main(String[] args) throws Exception {
        try (ClientConfigurationFixture configurationFixture = ClientConfigurationFixture.install()) {
            FixtureArchive archive = archive();
            legacyIdentity(archive);
            cachedLogo(archive);
            System.out.println("TitleArtworkTest passed");
        }
    }

    private static void legacyIdentity(Archive archive) {
        BufferedImage composed = new TitleArtwork(archive).image();
        int[] expected = new int[TitleArtwork.WIDTH * TitleArtwork.HEIGHT];
        Drawable.putPixels(TitleArtwork.WIDTH, TitleArtwork.HEIGHT, expected);
        RgbSprite half = new RgbSprite(archive.get("title.dat"), new Canvas());
        half.method459(0, 0);
        for (int y = 0; y < half.height_1491; y++) {
            for (int x = 0; x < half.width_1490 / 2; x++) {
                int first = y * half.width_1490 + x;
                int second = y * half.width_1490 + half.width_1490 - 1 - x;
                int saved = half.pixels_1489[first];
                half.pixels_1489[first] = half.pixels_1489[second];
                half.pixels_1489[second] = saved;
            }
        }
        half.method459(0, 382);
        RgbSprite logo = new RgbSprite(archive, "logo", 0);
        logo.method461(18, 382 - logo.width_1490 / 2, -488);
        int[] actual = pixels(composed);
        for (int index = 0; index < expected.length; index++) {
            check((expected[index] & 0xffffff) == (actual[index] & 0xffffff),
                    "ordinary title must retain the legacy pixel at " + index);
        }
    }

    private static void cachedLogo(Archive archive) {
        BufferedImage image = new TitleArtwork(archive).image();
        check(image.getWidth() == 765 && image.getHeight() == 503, "the title matches the 377 canvas");
        check(rgb(image, 382, 70) == 0xffcc00, "the cached logo keeps its palette colors");
    }

    private static int[] pixels(BufferedImage image) {
        return image.getRGB(0, 0, TitleArtwork.WIDTH, TitleArtwork.HEIGHT, null, 0, TitleArtwork.WIDTH);
    }

    private static int rgb(BufferedImage image, int x, int y) {
        return image.getRGB(x, y) & 0xffffff;
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    private static FixtureArchive archive() throws Exception {
        BufferedImage half = new BufferedImage(383, 503, BufferedImage.TYPE_INT_RGB);
        for (int y = 0; y < 503; y++) {
            for (int x = 0; x < 383; x++) half.setRGB(x, y, (x * 7919 + y * 997) & 0xffffff);
        }
        ByteArrayOutputStream titleBytes = new ByteArrayOutputStream();
        ImageIO.write(half, "jpeg", titleBytes);
        ByteArrayOutputStream indexBytes = new ByteArrayOutputStream();
        DataOutputStream index = new DataOutputStream(indexBytes);
        index.writeShort(444);
        index.writeShort(142);
        index.writeByte(2);
        index.write(new byte[]{(byte) 0xff, (byte) 0xcc, 0});
        index.writeByte(0);
        index.writeByte(0);
        index.writeShort(444);
        index.writeShort(142);
        index.writeByte(0);
        byte[] logo = new byte[2 + 444 * 142];
        for (int y = 20; y < 120; y++) {
            for (int x = 30; x < 414; x++) logo[2 + y * 444 + x] = 1;
        }
        Map<String, byte[]> files = new HashMap<>();
        files.put("title.dat", titleBytes.toByteArray());
        files.put("logo.dat", logo);
        files.put("index.dat", indexBytes.toByteArray());
        return new FixtureArchive(files);
    }

    /**
     * Supplies real title and indexed-logo bytes without depending on a local cache installation.
     *
     * @author lare96
     */
    private static final class FixtureArchive extends Archive {
        private final Map<String, byte[]> files;

        FixtureArchive(Map<String, byte[]> files) {
            super(new byte[8]);
            this.files = files;
        }

        @Override
        public byte[] get(String name) {
            return files.get(name);
        }
    }
}
