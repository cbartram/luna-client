import luna.ClientConfigurationFixture;

import java.io.RandomAccessFile;
import java.nio.file.Path;

/**
 * Checks which splat each hitsplat number and setting draws, and the looks made from the 377 art.
 *
 * @author cbartram
 */
public final class HitsplatsTest {

    private static final int SIZE = 40;

    public static void main(String[] args) throws Exception {
        try (ClientConfigurationFixture ignored = ClientConfigurationFixture.install()) {
            choices();
            settings();
            Path cache = InterfaceKeysTest.bootstrapCache();
            if (cache == null) {
                System.out.println("HitsplatsTest: no data/bootstrap cache, skipped the drawing checks");
            } else {
                drawing(cache);
            }
            System.out.println("HitsplatsTest passed");
        }
    }

    private static void choices() {
        for (int type = 0; type < 5; type++) {
            check(Hitsplats.sprite(type, 50, true, 1) == type, "the 377 splats stay: " + type);
            check(Hitsplats.sprite(type, 50, false, 0) == type, "the 377 splats stay without settings: " + type);
        }
        check(Hitsplats.sprite(Hitsplats.TINTED_BLOCKED, 0, true, 1) == Hitsplats.TINTED_BLOCKED, "tinted block");
        check(Hitsplats.sprite(Hitsplats.TINTED_BLOCKED, 0, false, 1) == Hitsplats.BLOCKED, "plain block");
        check(Hitsplats.sprite(Hitsplats.TINTED_NORMAL, 7, true, 1) == Hitsplats.TINTED_NORMAL, "tinted hit");
        check(Hitsplats.sprite(Hitsplats.TINTED_NORMAL, 7, false, 1) == Hitsplats.NORMAL, "plain hit");
        check(Hitsplats.sprite(Hitsplats.MAXIMUM, 9, true, Hitsplats.MAXIMUM_FROM_TEN) == Hitsplats.NORMAL,
                "a max hit under ten is plain");
        check(Hitsplats.sprite(Hitsplats.MAXIMUM, 10, true, Hitsplats.MAXIMUM_FROM_TEN) == Hitsplats.MAXIMUM,
                "a max hit of ten is marked");
        check(Hitsplats.sprite(Hitsplats.MAXIMUM, 1, false, Hitsplats.MAXIMUM_ALWAYS) == Hitsplats.MAXIMUM,
                "every max hit can be marked");
        check(Hitsplats.sprite(Hitsplats.MAXIMUM, 60, true, Hitsplats.MAXIMUM_OFF) == Hitsplats.NORMAL,
                "max hits can be unmarked");
        check(Hitsplats.sprite(Hitsplats.VENOM, 20, true, 1) == Hitsplats.VENOM, "a venom hit");
        check(Hitsplats.sprite(Hitsplats.VENOM, 6, false, 0) == Hitsplats.VENOM, "a venom hit without settings");
    }

    private static void settings() {
        ClientSettings settings = new ClientSettings();
        check(settings.tintedHitsplats && settings.maxHitsplats == Hitsplats.MAXIMUM_FROM_TEN, "the defaults");
    }

    private static void drawing(Path cache) throws Exception {
        RgbSprite[] sprites = new RgbSprite[20];
        try (RandomAccessFile file = new RandomAccessFile(cache.resolve("main_file_cache.dat").toFile(), "r");
             RandomAccessFile index = new RandomAccessFile(cache.resolve("main_file_cache.idx0").toFile(), "r")) {
            Archive media = new Archive(new FileStore(1, FileStore.MOST_BYTES, file, index).get(4));
            for (int page = 0; page < 5; page++) sprites[page] = new RgbSprite(media, "hitmarks", page);
        }
        Hitsplats.addSprites(sprites);

        int[] blocked = draw(sprites[Hitsplats.BLOCKED]), normal = draw(sprites[Hitsplats.NORMAL]);
        int[] fadedBlock = draw(sprites[Hitsplats.TINTED_BLOCKED]), faded = draw(sprites[Hitsplats.TINTED_NORMAL]);
        int[] maximum = draw(sprites[Hitsplats.MAXIMUM]);
        int[] poison = draw(sprites[Hitsplats.POISON]), venom = draw(sprites[Hitsplats.VENOM]);
        sameShape(poison, venom);
        for (int index = 0; index < venom.length; index++) {
            if (venom[index] == 0) continue;
            int green = venom[index] >> 8 & 0xff;
            check(green > (venom[index] >> 16 & 0xff) && green > (venom[index] & 0xff), "a venom hit is green");
            check(2 * green < (poison[index] >> 8 & 0xff), "a venom hit is much darker than a poison one");
        }
        sameShape(blocked, fadedBlock);
        sameShape(normal, faded);
        sameShape(normal, maximum);
        check(brightness(fadedBlock) < brightness(blocked), "a faded block is darker");
        check(brightness(faded) < brightness(normal), "a faded hit is darker");
        check(brightness(maximum) > 1.4 * brightness(normal), "the max hit is much brighter");
        for (int index = 0; index < normal.length; index++) {
            if (normal[index] == 0) continue;
            int red = maximum[index] >> 16 & 0xff;
            check(red > (normal[index] >> 16 & 0xff) && red > 4 * (maximum[index] >> 8 & 0xff)
                    && red > 4 * (maximum[index] & 0xff), "the max hit is a brighter red at " + index);
        }
    }

    private static int[] draw(RgbSprite sprite) {
        int[] pixels = new int[SIZE * SIZE];
        Drawable.putPixels(SIZE, SIZE, pixels);
        sprite.method461(5, 5, -488);
        return pixels;
    }

    private static void sameShape(int[] first, int[] second) {
        for (int index = 0; index < first.length; index++) {
            check((first[index] == 0) == (second[index] == 0), "the same pixels are see-through at " + index);
        }
    }

    private static long brightness(int[] pixels) {
        long total = 0;
        for (int pixel : pixels) total += (pixel >> 16 & 0xff) + (pixel >> 8 & 0xff) + (pixel & 0xff);
        return total;
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
