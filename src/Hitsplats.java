/**
 * The hitsplats beyond the 377 ones, drawn from the 377 {@code hitmarks} art, and which of them the player sees. A
 * server sends the extra numbers only after the client clicked {@link #CLIENT_BUTTON}.
 *
 * @author cbartram
 */
final class Hitsplats {

    /** The virtual button that tells the server this client draws {@link #TINTED_BLOCKED} and up. */
    static final int CLIENT_BUTTON = 20090;

    /** The hitsplat numbers of the 377 art that have another look. */
    static final int BLOCKED = 0, NORMAL = 1, POISON = 2;
    /** Blocked and normal hits between others, and the player's own max hit. */
    static final int TINTED_BLOCKED = 5, TINTED_NORMAL = 6, MAXIMUM = 7;
    /** A venom hit, the poison splat in dark green. */
    static final int VENOM = 8;

    /** The choices of the max hit splat setting. */
    static final int MAXIMUM_OFF = 0, MAXIMUM_FROM_TEN = 1, MAXIMUM_ALWAYS = 2;
    /** The smallest max hit that {@link #MAXIMUM_FROM_TEN} marks. */
    private static final int MARKED_DAMAGE = 10;

    private Hitsplats() {
    }

    /** Adds the extra splats to the loaded 377 ones. */
    static void addSprites(RgbSprite[] sprites) {
        sprites[TINTED_BLOCKED] = faded(sprites[BLOCKED]);
        sprites[TINTED_NORMAL] = faded(sprites[NORMAL]);
        sprites[MAXIMUM] = brightened(sprites[NORMAL]);
        sprites[VENOM] = venomous(sprites[POISON]);
    }

    /**
     * @param type   The hitsplat number the server sent.
     * @param damage The number shown on the splat.
     * @param tinted Whether hits between others are tinted.
     * @param maximum The max hit splat setting.
     * @return The index of the sprite to draw.
     */
    static int sprite(int type, int damage, boolean tinted, int maximum) {
        if (type == TINTED_BLOCKED && !tinted) return BLOCKED;
        if (type == TINTED_NORMAL && !tinted) return NORMAL;
        if (type == MAXIMUM && (maximum == MAXIMUM_OFF || maximum == MAXIMUM_FROM_TEN && damage < MARKED_DAMAGE)) {
            return NORMAL;
        }
        return type;
    }

    /** A darker copy with less colour. */
    private static RgbSprite faded(RgbSprite source) {
        RgbSprite copy = blank(source);
        for (int index = 0; index < source.pixels_1489.length; index++) {
            int pixel = source.pixels_1489[index];
            if (pixel == 0) continue;
            int grey = luminance(pixel);
            int red = ((pixel >> 16 & 0xff) + grey) * 3 / 8;
            int green = ((pixel >> 8 & 0xff) + grey) * 3 / 8;
            int blue = ((pixel & 0xff) + grey) * 3 / 8;
            // 0 is see-through
            copy.pixels_1489[index] = Math.max(1, red << 16 | green << 8 | blue);
        }
        return copy;
    }

    /** A copy in a brighter red. What is more than full red makes the colour lighter. */
    private static RgbSprite brightened(RgbSprite source) {
        RgbSprite copy = blank(source);
        for (int index = 0; index < source.pixels_1489.length; index++) {
            int pixel = source.pixels_1489[index];
            if (pixel == 0) continue;
            int red = (pixel >> 16 & 0xff) * 3 / 2 + 40;
            int lighter = Math.max(0, red - 255) / 2;
            int green = Math.min(255, (pixel >> 8 & 0xff) + lighter);
            int blue = Math.min(255, (pixel & 0xff) + lighter);
            copy.pixels_1489[index] = Math.min(255, red) << 16 | green << 8 | blue;
        }
        return copy;
    }

    /** A much darker copy whose greens lean towards blue, as the newer game's venom splat. */
    private static RgbSprite venomous(RgbSprite source) {
        RgbSprite copy = blank(source);
        for (int index = 0; index < source.pixels_1489.length; index++) {
            int pixel = source.pixels_1489[index];
            if (pixel == 0) continue;
            int light = Math.max(pixel >> 16 & 0xff, Math.max(pixel >> 8 & 0xff, pixel & 0xff));
            // never 0, which is transparent
            copy.pixels_1489[index] = light / 10 << 16 | Math.max(1, light * 45 / 100) << 8 | light / 4;
        }
        return copy;
    }

    private static int luminance(int rgb) {
        return ((rgb >> 16 & 0xff) * 3 + (rgb >> 8 & 0xff) * 6 + (rgb & 0xff)) / 10;
    }

    private static RgbSprite blank(RgbSprite source) {
        RgbSprite copy = new RgbSprite(source.width_1490, source.height_1491);
        copy.attrib_492 = source.attrib_492;
        copy.attrib_1493 = source.attrib_1493;
        copy.width_1494 = source.width_1494;
        copy.height_1495 = source.height_1495;
        return copy;
    }
}
