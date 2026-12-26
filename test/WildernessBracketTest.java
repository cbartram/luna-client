import luna.ClientConfigurationFixture;

import java.awt.Point;
import java.awt.Rectangle;
import java.io.RandomAccessFile;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;

/**
 * Checks the attackable combat levels under the Wilderness level: the range worked out from the level text and the
 * combat level, the layout room made for its line, and, with the bootstrap cache present, the real indicator drawn in
 * the fixed and resizable layouts with the range under the level text, clear of the multicombat marker and the chat.
 */
public final class WildernessBracketTest {
    private static final int BACKGROUND = 0x123456, YELLOW = 0xffff00;
    private static final int MULTICOMBAT_MARKER_HEIGHT = 25;

    public static void main(String[] args) throws Exception {
        try (ClientConfigurationFixture ignored = ClientConfigurationFixture.install()) {
            JagInterface[] previousInterfaces = JagInterface.interfaces;
            try {
                ranges();
                levels();
                layout();
                cacheIndicator();
            } finally {
                JagInterface.interfaces = previousInterfaces;
            }
            System.out.println("WildernessBracketTest passed");
        }
    }

    private static void ranges() {
        range("@yel@Level: 12", 86, "@yel@74-98");
        range("Level: 12", 86, "74-98");
        range("@yel@Level: 5", 3, "@yel@3-8");
        range("@yel@Level: 20", 126, "@yel@106-126");
        range("Level: 50", 10, "3-60");
        range("Level: 1", 126, "125-126");
        range("Level: @gre@7", 40, "33-47");
        range("@yel@Level: 0", 86, null);
        range("@yel@Level:", 86, null);
        range("", 86, null);
        range(null, 86, null);
        range("@yel@", 86, null);
        range("@yel@Level: 12", 0, null);
    }

    private static void range(String levelText, int combatLevel, String expected) {
        String range = WildernessBracket.text(levelText, combatLevel);
        check(expected == null ? range == null : expected.equals(range),
                "level text '" + levelText + "' at combat level " + combatLevel + " shows " + expected + ", not "
                        + range);
    }

    private static void levels() {
        check(WildernessBracket.level("@yel@Level: 12") == 12, "the level is read past a colour tag");
        check(WildernessBracket.level("Level: 12\\nmore 34") == 12, "only the first number counts");
        check(WildernessBracket.level("Level: 1@red@2") == 1, "a colour tag ends the number");
        check(WildernessBracket.level("Level: 99") == 99, "a two digit level is read");
        check(WildernessBracket.level("Level: 100") == -1 && WildernessBracket.level("Level: 123456789") == -1,
                "a number longer than any Wilderness level is no level");
        check(WildernessBracket.level("Level") == -1 && WildernessBracket.level(null) == -1, "no number is no level");
        check(WildernessBracket.colourTag("@yel@Level").equals("@yel@") && WildernessBracket.colourTag("Lev").isEmpty()
                && WildernessBracket.colourTag("").isEmpty(), "the leading colour tag is kept");
    }

    private static void layout() {
        ClientLayout fixed = ClientLayout.create(false, client.REGULAR_WIDTH, client.REGULAR_HEIGHT, false);
        check(ViewportHudLayout.childOffset(fixed, 197, 200).equals(new Point(0, -WildernessBracket.LINE_HEIGHT)),
                "the fixed layout lifts the Wilderness group one line");
        check(ViewportHudLayout.childOffset(fixed, 193, 196).equals(new Point()),
                "the other Wilderness indicator keeps its fixed position");
        check(ViewportHudLayout.childOffset(fixed, 4535, 4536).equals(new Point()),
                "other status groups keep their fixed positions");
        check(ViewportHudLayout.multicombatPosition(fixed, 197).equals(new Point(472, 296)),
                "the fixed multicombat marker does not move");

        ClientLayout resizable = ClientLayout.create(true, 1257, 681, false);
        Rectangle hud = resizable.statusHud;
        Point group = ViewportHudLayout.childOffset(resizable, 197, 200);
        Point other = ViewportHudLayout.childOffset(resizable, 193, 196);
        check(256 + group.y == hud.y + hud.height - 41 - WildernessBracket.LINE_HEIGHT,
                "in the status row the group rises by one line");
        check(256 + other.y == hud.y + hud.height - 41, "the other Wilderness indicator keeps its height");
        check(ViewportHudLayout.multicombatPosition(resizable, 197).equals(
                        ViewportHudLayout.multicombatPosition(resizable, 193)),
                "the multicombat marker stays where it was in the status row");
    }

    /** With the bootstrap cache present, the real indicator in both layouts. */
    private static void cacheIndicator() throws Exception {
        Path cache = bootstrapCache();
        if (cache == null) {
            System.out.println("WildernessBracketTest: no data/bootstrap cache, skipped the indicator check");
            return;
        }
        JagFont levelFont;
        try (RandomAccessFile data = new RandomAccessFile(cache.resolve("main_file_cache.dat").toFile(), "r");
             RandomAccessFile index = new RandomAccessFile(cache.resolve("main_file_cache.idx0").toFile(), "r")) {
            FileStore store = new FileStore(1, FileStore.MOST_BYTES, data, index);
            Archive title = new Archive(store.get(1));
            JagFont[] fonts = {new JagFont(title, "p11_full", false), new JagFont(title, "p12_full", false),
                    new JagFont(title, "b12_full", false), new JagFont(title, "q8_full", true)};
            JagInterface.unpack(-845, fonts, new Archive(store.get(3)), new Archive(store.get(4)));
            levelFont = fonts[1];
        }
        JagInterface level = JagInterface.forId(WildernessBracket.LEVEL_TEXT);
        check(level.aClass50_Sub1_Sub1_Sub2_237 == levelFont && levelFont.anInt1506 == WildernessBracket.LINE_HEIGHT,
                "the level text's font is one LINE_HEIGHT tall");
        level.aString230 = "@yel@Level: 12";

        ClientLayout fixed = ClientLayout.create(false, client.REGULAR_WIDTH, client.REGULAR_HEIGHT, false);
        check(WildernessBracket.levelTextPosition(fixed).equals(new Point(474, 256 + 24 - WildernessBracket.LINE_HEIGHT)),
                "the level text sits in the lifted group");

        Rectangle withoutRange = drawn(fixed, 512, 334, -1, false);
        Rectangle withRange = drawn(fixed, 512, 334, 86, true);
        Point marker = ViewportHudLayout.multicombatPosition(fixed, 197);
        check(withoutRange.y >= 256 - WildernessBracket.LINE_HEIGHT && withoutRange.y < 256,
                "the skull is lifted with its group, top row " + withoutRange.y);
        check(withRange.y + withRange.height > withoutRange.y + withoutRange.height,
                "the range is drawn below the level text");
        check(withRange.y + withRange.height <= marker.y,
                "the range ends above the multicombat marker at row " + marker.y + ", drawn to row "
                        + (withRange.y + withRange.height));
        check(withRange.x >= 457 && withRange.x + withRange.width <= 457 + 53,
                "the range stays within the indicator's columns");
        check(yellowRows(fixed, 512, 334, 86) > yellowRows(fixed, 512, 334, -1), "the range adds yellow text rows");
        check(Math.abs(yellowCentre(fixed, 512, 334, 86, true) - yellowCentre(fixed, 512, 334, -1, false)) <= 2,
                "the range is centred under the level text");

        ClientLayout resizable = ClientLayout.create(true, 1257, 681, false);
        Rectangle hud = resizable.statusHud;
        Rectangle row = drawn(resizable, resizable.viewport.width, resizable.viewport.height, 86, true);
        check(row.y >= hud.y && row.y + row.height <= hud.y + hud.height,
                "in the resizable layout the indicator and its range stay in the status row, rows " + row.y + " to "
                        + (row.y + row.height) + ", row " + hud);
        Point resizableMarker = ViewportHudLayout.multicombatPosition(resizable, 197);
        check(row.x + row.width <= resizableMarker.x, "the range stays left of the multicombat marker");
        check(resizableMarker.y + MULTICOMBAT_MARKER_HEIGHT <= hud.y + hud.height,
                "the multicombat marker still fits the status row");

        sameAsSecondLine(fixed, 512, 334, 100);
        sameAsSecondLine(resizable, resizable.viewport.width, resizable.viewport.height, 100);
        sameAsSecondLine(resizable, resizable.viewport.width, resizable.viewport.height, 150);

        JagInterface group = JagInterface.forId(WildernessBracket.GROUP);
        group.aBoolean219 = true;
        try {
            int[] hidden = draw(fixed, 512, 334, 100, 86, true);
            check(Arrays.stream(hidden).allMatch(pixel -> pixel == BACKGROUND),
                    "with the indicator hidden by the server the range is hidden too");
        } finally {
            group.aBoolean219 = false;
        }

        level.aString230 = "";
        check(drawn(fixed, 512, 334, 86, true).equals(drawn(fixed, 512, 334, 86, false)),
                "with no level text nothing is added");
    }

    /**
     * The range matches, pixel for pixel, what the interface itself draws for a second line of the level text, once
     * the container is tall enough not to clip it.
     */
    private static void sameAsSecondLine(ClientLayout layout, int width, int height, int scale) throws Exception {
        JagInterface level = JagInterface.forId(WildernessBracket.LEVEL_TEXT);
        JagInterface group = JagInterface.forId(WildernessBracket.GROUP);
        int nativeHeight = group.height;
        try {
            level.aString230 = "@yel@Level: 12";
            int[] range = draw(layout, width, height, scale, 86, true);
            level.aString230 = "@yel@Level: 12\\n74-98";
            group.height = nativeHeight + WildernessBracket.LINE_HEIGHT;
            int[] secondLine = draw(layout, width, height, scale, 86, false);
            check(Arrays.equals(range, secondLine), "the range is drawn exactly where and how the interface would"
                    + " draw a second line, " + (layout.resizable ? "resizable" : "fixed") + " at " + scale + "%");
        } finally {
            group.height = nativeHeight;
            level.aString230 = "@yel@Level: 12";
        }
    }

    /** The bounds of everything the indicator draws, with or without the range. */
    private static Rectangle drawn(ClientLayout layout, int width, int height, int combatLevel, boolean range)
            throws Exception {
        int[] pixels = draw(layout, width, height, combatLevel, range);
        int left = width, top = height, right = -1, bottom = -1;
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                if (pixels[y * width + x] == BACKGROUND) continue;
                left = Math.min(left, x);
                top = Math.min(top, y);
                right = Math.max(right, x);
                bottom = Math.max(bottom, y);
            }
        }
        check(right >= 0, "the indicator draws something");
        return new Rectangle(left, top, right - left + 1, bottom - top + 1);
    }

    private static int yellowRows(ClientLayout layout, int width, int height, int combatLevel) throws Exception {
        int[] pixels = draw(layout, width, height, combatLevel, combatLevel > 0);
        int rows = 0;
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                if (pixels[y * width + x] == YELLOW) {
                    rows++;
                    break;
                }
            }
        }
        return rows;
    }

    /** The middle column of the lowest line of yellow text. */
    private static double yellowCentre(ClientLayout layout, int width, int height, int combatLevel, boolean range)
            throws Exception {
        int[] pixels = draw(layout, width, height, combatLevel, range);
        int lowest = -1;
        for (int y = 0; y < height && lowest < 0; y++) {
            for (int x = 0; x < width; x++) {
                if (pixels[(height - 1 - y) * width + x] == YELLOW) {
                    lowest = height - 1 - y;
                    break;
                }
            }
        }
        int left = width, right = -1;
        for (int y = Math.max(0, lowest - WildernessBracket.LINE_HEIGHT + 2); y <= lowest; y++) {
            for (int x = 0; x < width; x++) {
                if (pixels[y * width + x] != YELLOW) continue;
                left = Math.min(left, x);
                right = Math.max(right, x);
            }
        }
        return (left + right) / 2.0;
    }

    private static int[] draw(ClientLayout layout, int width, int height, int combatLevel, boolean range)
            throws Exception {
        return draw(layout, width, height, 100, combatLevel, range);
    }

    /**
     * Draws the indicator the way the game view does: the walkable interface, then the range over it. Above 100% the
     * interface is drawn through an {@link InterfaceRaster} onto a larger display buffer, as at a raised UI scale.
     */
    private static int[] draw(ClientLayout layout, int width, int height, int scale, int combatLevel, boolean range)
            throws Exception {
        int displayWidth = width * scale / 100, displayHeight = height * scale / 100;
        int[] pixels = new int[displayWidth * displayHeight];
        Arrays.fill(pixels, BACKGROUND);
        if (scale == 100) {
            Drawable.putPixels(width, height, pixels);
        } else {
            new InterfaceRaster(new GameCanvasSize(displayWidth, displayHeight, width, height)).bind(pixels);
        }
        try {
            client game = newClient(layout);
            game.drawInterface(0, 0, JagInterface.forId(WildernessBracket.INTERFACE), 0, 8);
            if (range) WildernessBracket.draw(layout, combatLevel);
        } finally {
            Drawable.interfaceRaster = null;
        }
        return pixels;
    }

    private static Path bootstrapCache() {
        // fixtures run in build/client-test-work, two folders below the repository
        Path cache = Path.of("..", "..", "data", "bootstrap");
        if (!Files.exists(cache.resolve("main_file_cache.dat"))) cache = Path.of("data", "bootstrap");
        return Files.exists(cache.resolve("main_file_cache.dat")) ? cache : null;
    }

    /**
     * A client showing the Wilderness indicator, allocated without its constructor, which needs a window. Only the
     * fields the interface drawing reads are set.
     */
    private static client newClient(ClientLayout layout) throws Exception {
        client game = (client) unsafe().allocateInstance(client.class);
        game.layout = layout;
        game.walkableInterfaceId = WildernessBracket.INTERFACE;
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
