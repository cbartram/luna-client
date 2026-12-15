import luna.ClientConfigurationFixture;

import java.lang.reflect.Field;
import java.util.Arrays;

/**
 * Checks the outline around the selected spell: the helper draws one pixel along the edge of a widget box and leaves
 * the inside alone, scales with the interface, and the client's interface drawing outlines only the selected spell,
 * only while it waits for its target.
 */
public final class SpellOutlineTest {
    private static final int BACKGROUND = 0x123456, ICON = 0x804020;
    private static final int SPELLBOOK = 1151, WIND_STRIKE = 1152, CONFUSE = 1153, PRAYER = 5609;
    private static final int SPELL_ACTION = 2, PRAYER_ACTION = 5;

    public static void main(String[] args) throws Exception {
        try (ClientConfigurationFixture ignored = ClientConfigurationFixture.install()) {
            JagInterface[] previousInterfaces = JagInterface.interfaces;
            try {
                outline();
                scaledOutline();
                selection();
                spellbook();
            } finally {
                JagInterface.interfaces = previousInterfaces;
            }
            System.out.println("SpellOutlineTest passed");
        }
    }

    private static void outline() {
        int[] pixels = target(40, 40);
        SpellOutline.draw(10, 12, 20, 20);
        for (int i = 0; i < 20; i++) {
            check(pixel(pixels, 40, 10 + i, 12) == SpellOutline.COLOUR, "top edge at column " + (10 + i));
            check(pixel(pixels, 40, 10 + i, 31) == SpellOutline.COLOUR, "bottom edge at column " + (10 + i));
            check(pixel(pixels, 40, 10, 12 + i) == SpellOutline.COLOUR, "left edge at row " + (12 + i));
            check(pixel(pixels, 40, 29, 12 + i) == SpellOutline.COLOUR, "right edge at row " + (12 + i));
        }
        int outlined = 0;
        for (int y = 0; y < 40; y++) {
            for (int x = 0; x < 40; x++) {
                if (pixel(pixels, 40, x, y) == SpellOutline.COLOUR) outlined++;
                boolean edge = (x == 10 || x == 29) && y >= 12 && y <= 31 || (y == 12 || y == 31) && x >= 10 && x <= 29;
                if (!edge) check(pixel(pixels, 40, x, y) == BACKGROUND, "pixel " + x + "," + y + " is left alone");
            }
        }
        check(outlined == 4 * 20 - 4, "the outline is one pixel wide, " + outlined + " pixels");
    }

    /** At an interface scale of 200% the outline is two display pixels wide and still leaves the inside alone. */
    private static void scaledOutline() {
        int[] pixels = new int[80 * 80];
        Arrays.fill(pixels, BACKGROUND);
        InterfaceRaster raster = new InterfaceRaster(new GameCanvasSize(80, 80, 40, 40));
        raster.bind(pixels);
        try {
            SpellOutline.draw(10, 10, 20, 20);
        } finally {
            Drawable.interfaceRaster = null;
        }
        check(pixel(pixels, 80, 20, 20) == SpellOutline.COLOUR && pixel(pixels, 80, 21, 21) == SpellOutline.COLOUR,
                "the top left corner covers two display pixels each way");
        check(pixel(pixels, 80, 22, 22) == BACKGROUND, "the inside starts two display pixels in");
        check(pixel(pixels, 80, 59, 59) == SpellOutline.COLOUR && pixel(pixels, 80, 58, 58) == SpellOutline.COLOUR
                && pixel(pixels, 80, 57, 57) == BACKGROUND, "the bottom right corner is two display pixels thick");
        check(pixel(pixels, 80, 60, 60) == BACKGROUND && pixel(pixels, 80, 19, 19) == BACKGROUND,
                "nothing is drawn outside the box");
    }

    private static void selection() {
        JagInterface.interfaces = new JagInterface[20000];
        JagInterface spell = sprite(WIND_STRIKE, SPELL_ACTION);
        JagInterface prayer = sprite(PRAYER, PRAYER_ACTION);
        check(SpellOutline.shown(spell, 1, WIND_STRIKE), "the selected spell is outlined");
        check(!SpellOutline.shown(spell, 0, WIND_STRIKE), "a spell is not outlined once the selection is over");
        check(!SpellOutline.shown(spell, 1, CONFUSE), "another selected spell does not outline this one");
        check(!SpellOutline.shown(prayer, 1, PRAYER), "a widget that is not a spell is never outlined");
    }

    /** The client's own interface drawing outlines the selected spell only, with the icon drawn under it. */
    private static void spellbook() throws Exception {
        JagInterface.interfaces = new JagInterface[20000];
        JagInterface book = fakeInterface(SPELLBOOK, 0);
        book.width = 190;
        book.height = 261;
        book.anIntArray258 = new int[] {WIND_STRIKE, CONFUSE, PRAYER};
        book.anIntArray232 = new int[] {10, 40, 70};
        book.anIntArray276 = new int[] {10, 10, 10};
        sprite(WIND_STRIKE, SPELL_ACTION);
        sprite(CONFUSE, SPELL_ACTION);
        sprite(PRAYER, PRAYER_ACTION);

        client game = newClient();
        game.anInt1171 = 1;
        game.spellId = WIND_STRIKE;
        int[] pixels = target(190, 261);
        game.drawInterface(0, 0, book, 0, 8);
        check(pixel(pixels, 190, 10, 10) == SpellOutline.COLOUR && pixel(pixels, 190, 29, 29) == SpellOutline.COLOUR,
                "Wind Strike is outlined while it waits for a target");
        check(pixel(pixels, 190, 20, 20) == ICON, "its icon is still drawn inside the outline");
        check(pixel(pixels, 190, 40, 10) == ICON && pixel(pixels, 190, 70, 10) == ICON,
                "the other spell and the prayer are not outlined");

        game.anInt1171 = 0;
        pixels = target(190, 261);
        game.drawInterface(0, 0, book, 0, 8);
        check(pixel(pixels, 190, 10, 10) == ICON, "once cast or cancelled the outline is gone");

        game.anInt1171 = 1;
        game.spellId = PRAYER;
        pixels = target(190, 261);
        game.drawInterface(0, 0, book, 0, 8);
        check(pixel(pixels, 190, 70, 10) == ICON, "a prayer with the selected id is still not outlined");
    }

    private static JagInterface sprite(int id, int action) {
        JagInterface widget = fakeInterface(id, 5);
        widget.anInt289 = action;
        widget.width = 20;
        widget.height = 20;
        RgbSprite icon = new RgbSprite(20, 20);
        Arrays.fill(icon.pixels_1489, ICON);
        widget.aClass50_Sub1_Sub1_Sub1_212 = icon;
        widget.aClass50_Sub1_Sub1_Sub1_245 = icon;
        return widget;
    }

    private static JagInterface fakeInterface(int id, int type) {
        JagInterface widget = new JagInterface();
        widget.id = id;
        widget.type = type;
        JagInterface.interfaces[id] = widget;
        return widget;
    }

    /** Binds a fresh pixel buffer filled with the background as the {@link Drawable} target. */
    private static int[] target(int width, int height) {
        int[] pixels = new int[width * height];
        Arrays.fill(pixels, BACKGROUND);
        Drawable.putPixels(width, height, pixels);
        return pixels;
    }

    private static int pixel(int[] pixels, int width, int x, int y) {
        return pixels[y * width + x];
    }

    /**
     * A fixed layout client with nothing open, allocated without its constructor, which needs a window. Only the
     * fields the interface drawing reads are set.
     */
    private static client newClient() throws Exception {
        client game = (client) unsafe().allocateInstance(client.class);
        game.layout = ClientLayout.create(false, client.REGULAR_WIDTH, client.REGULAR_HEIGHT, false);
        game.walkableInterfaceId = -1;
        game.anInt1053 = -1;
        game.openInterfaceID = -1;
        game.currentlyHovered1302 = game.anInt1280 = game.anInt1106 = -1;
        Field sprites = client.class.getDeclaredField("modernSprites");
        sprites.setAccessible(true);
        sprites.set(game, new ModernSprites());
        return game;
    }

    private static sun.misc.Unsafe unsafe() throws Exception {
        Field field = sun.misc.Unsafe.class.getDeclaredField("theUnsafe");
        field.setAccessible(true);
        return (sun.misc.Unsafe) field.get(null);
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
