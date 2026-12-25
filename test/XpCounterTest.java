import luna.ClientConfigurationFixture;

import java.lang.reflect.Field;
import java.util.Arrays;

/** Checks what the experience counter shows, where it stands, and how its progress bar fills. */
public final class XpCounterTest {
    private static final int ATTACK = 0, HITPOINTS = 3;
    private static final int SIZE = 300, BACKGROUND = 0x123456, STONE = 0x808080, TOTAL_ICON = 0x00ffff,
            SKILL_ICON = 0xff00ff;
    private static final int TOP = 10, ANCHOR = 200;

    public static void main(String[] args) throws Exception {
        try (ClientConfigurationFixture configurationFixture = ClientConfigurationFixture.install()) {
            settings(configurationFixture);
            levels();
            progress();
            colours();
            shownParts();
            texts();
            tooltips();
            positions();
            drawnParts();
            plainIcon();
            barPixels();
            repeatedStone();
            scaledDrawing();
            System.out.println("XpCounterTest passed");
        }
    }

    private static void settings(ClientConfigurationFixture fixture) throws Exception {
        ClientSettings defaults = ClientSettings.load();
        XpDrops drops = client.newXpDrops(defaults);
        drops.experienceChanged(ATTACK, 0, 0);
        drops.experienceChanged(ATTACK, 50, 0);
        check(defaults.xpCounter == XpCounter.OFF && !defaults.xpProgressBar && drops.counter.height() == 0,
                "the counter and the bar are off by default and take no room");
        check(OptionsPages.XP_COUNTERS.length == XpCounter.RECENT + 1, "every mode has a name");
        defaults.xpCounter = XpCounter.RECENT;
        defaults.xpProgressBar = true;
        defaults.save();
        java.util.Properties saved = ClientConfigurationFixture.read(fixture.path());
        check("3".equals(saved.getProperty("xpCounter")) && "true".equals(saved.getProperty("xpProgressBar")),
                "both settings are written to client.properties");
        ClientSettings loaded = ClientSettings.load();
        XpCounter counter = client.newXpDrops(loaded).counter;
        check(counter.mode() == XpCounter.RECENT && counter.bar(), "both settings are read back and applied");
        counter.setMode(9);
        check(counter.mode() == XpCounter.OFF, "an unknown mode shows nothing");
        loaded.xpCounter = XpCounter.OFF;
        loaded.xpProgressBar = false;
        loaded.save();
    }

    private static void levels() {
        int[][] cases = {{0, 1}, {82, 1}, {83, 2}, {173, 2}, {174, 3}, {101_332, 49}, {101_333, 50}, {13_034_430, 98},
                {13_034_431, 99}, {200_000_000, 99}};
        for (int[] each : cases) {
            check(XpCounter.level(each[0]) == each[1], each[0] + " experience is level " + XpCounter.level(each[0]));
        }
        check(XpCounter.levelStart(1) == 0 && XpCounter.levelStart(2) == 83 && XpCounter.levelStart(50) == 101_333
                && XpCounter.levelStart(98) == 11_805_606 && XpCounter.levelStart(99) == 13_034_431, "levels start right");
        check(XpCounter.levelStart(100) == XpCounter.levelStart(99), "nothing comes after the highest level");
    }

    private static void progress() {
        check(filled(0) == 0, "a new skill has an empty bar");
        check(near(filled(41), 49) && near(filled(82), 98), "the bar fills over level 1: " + filled(41));
        check(filled(83) == 0, "a new level starts empty");
        check(near(filled((101_333 + 111_945) / 2), 50), "the bar is half full in the middle of level 50");
        check(near(filled((11_805_606 + 13_034_431) / 2), 50), "the bar is half full in the middle of level 98");
        check(filled(13_034_430) < 100, "the bar is not full one point before level 99");
        check(filled(13_034_431) == 100 && filled(200_000_000) == 100, "the highest level has a full bar");
        int previous = 0;
        for (int experience = 11_805_606; experience < 13_034_431; experience += 997) {
            int now = filled(experience);
            check(now >= previous && now <= 100, "the bar only grows within a level");
            previous = now;
        }
    }

    private static void colours() {
        check(XpCounter.barColour(0, 100) == 0x960000, "an empty bar is red");
        check(XpCounter.barColour(25, 100) == 0x964b00, "a quarter is orange");
        check(XpCounter.barColour(50, 100) == 0x969600, "a half is yellow");
        check(XpCounter.barColour(75, 100) == 0x4b9600, "three quarters are light green");
        check(XpCounter.barColour(100, 100) == 0x009600 && XpCounter.barColour(0, 0) == 0x009600, "a full bar is green");
        for (long span : new long[] {1, 2, 3, 83, 91, 1_228_825}) {
            for (long gained = 0; gained <= span; gained += Math.max(1, span / 500)) {
                int colour = XpCounter.barColour(gained, span);
                check((colour >> 16 & 0xff) <= 150 && (colour >> 8 & 0xff) <= 150 && (colour & 0xff) == 0
                        && colour >>> 24 == 0, "channels stay in range at " + gained + " of " + span);
            }
        }
    }

    private static void shownParts() {
        XpDrops drops = new XpDrops(25, true, true);
        XpCounter counter = drops.counter;
        drops.experienceChanged(ATTACK, 1_000, 0);
        counter.setMode(XpCounter.RECENT);
        counter.setBar(true);
        check(counter.height() == 0 && !counter.boxShown() && !counter.barShown(),
                "without a trained skill there is none to show");
        counter.setMode(XpCounter.TOTAL);
        check(counter.height() == 29, "the total needs no trained skill");
        drops.experienceChanged(ATTACK, 1_040, 0);
        check(counter.height() == 38, "the bar hangs below the box");
        counter.setMode(XpCounter.OFF);
        check(counter.height() == 17, "a bar alone takes less room");
        counter.setBar(false);
        check(counter.height() == 0, "nothing shown takes no room");
        counter.setMode(XpCounter.SESSION);
        check(counter.height() == 29, "a box alone");
        counter.setBar(true);
        drops.setEnabled(false);
        check(counter.height() == 0 && !counter.boxShown() && !counter.barShown(), "hiding the drops hides both");
    }

    private static void texts() {
        XpDrops drops = trained();
        XpCounter counter = drops.counter;
        counter.setMode(XpCounter.TOTAL);
        check(counter.text().equals("1,002,194"), "the total has commas: " + counter.text());
        counter.setMode(XpCounter.SESSION);
        check(counter.text().equals("+1,040"), "the session has a plus: " + counter.text());
        counter.setMode(XpCounter.RECENT);
        check(counter.text().equals("1,001,040"), "the last trained skill has its own amount: " + counter.text());
        drops.resetSessionCount();
        counter.setMode(XpCounter.SESSION);
        check(counter.text().equals("+0"), "a reset session starts at zero");
        drops.experienceChanged(ATTACK, 5, 0);
        check(counter.text().equals("N/A"), "a drained skill leaves no amount");
    }

    private static void tooltips() {
        XpDrops drops = trained();
        XpCounter counter = drops.counter;
        check(counter.tooltip(XpCounter.NONE) == null, "nothing under the mouse has no tooltip");
        String[] skill = {"Attack XP: 1,001,040", "Next level at: 1,096,278", "Remaining XP: 95,238"};
        String[] bar = {skill[0], skill[1], skill[2], "Progress: 7.8%"};
        check(Arrays.equals(counter.tooltip(XpCounter.BAR), bar), Arrays.toString(counter.tooltip(XpCounter.BAR)));
        check(XpCounter.percentage(0, 83).equals("0.0%") && XpCounter.percentage(1, 2).equals("50.0%")
                && XpCounter.percentage(1_228_824, 1_228_825).equals("99.9%"), "a level that is not done is never 100%");
        counter.setMode(XpCounter.RECENT);
        check(Arrays.equals(counter.tooltip(XpCounter.BOX), skill), "the box of the last skill has the same tooltip");
        counter.setMode(XpCounter.TOTAL);
        check(Arrays.equals(counter.tooltip(XpCounter.BOX), new String[] {"Total XP: 1,002,194"}), "the total");
        counter.setMode(XpCounter.SESSION);
        check(Arrays.equals(counter.tooltip(XpCounter.BOX), new String[] {"XP gained: +1,040",
                "Counting from: 1,001,154", "Total XP: 1,002,194"}), Arrays.toString(counter.tooltip(XpCounter.BOX)));
        drops.experienceChanged(ATTACK, 13_034_431, 0);
        check(Arrays.equals(counter.tooltip(XpCounter.BAR), new String[] {"Attack XP: 13,034,431"}),
                "the highest level has no next level and no progress");
    }

    private static void positions() throws Exception {
        JagFont font = blockFont();
        XpDrops drops = trained();
        XpCounter counter = drops.counter;
        counter.setMode(XpCounter.TOTAL);
        counter.setBar(true);
        int width = XpCounter.width(font);
        check(counter.left(font, ANCHOR) == ANCHOR + 2 - width, "a counter on the right ends just past the drops");
        drops.setPosition(XpDrops.LEFT);
        check(counter.left(font, ANCHOR) == ANCHOR - 2, "a counter on the left starts just before the drops");
        drops.setPosition(XpDrops.CENTRE);
        int left = counter.left(font, ANCHOR);
        check(Math.abs(left + width / 2.0 - ANCHOR) <= 1, "a centred counter has its middle at the anchor");

        check(counter.heightWithin(font, ANCHOR, left - 50, left) == 0 && counter.heightWithin(font, ANCHOR, left + width, SIZE) == 0,
                "columns beside the counter are clear");
        check(counter.heightWithin(font, ANCHOR, left - 50, left + 1) == 38
                && counter.heightWithin(font, ANCHOR, left + width - 1, SIZE) == 38, "columns that touch the counter are not");
        check(counter.partAt(font, ANCHOR, TOP, left, TOP) == XpCounter.BOX, "the top left corner of the box");
        check(counter.partAt(font, ANCHOR, TOP, left - 1, TOP) == XpCounter.NONE, "left of the box");
        check(counter.partAt(font, ANCHOR, TOP, left + width, TOP) == XpCounter.NONE, "right of the box");
        check(counter.partAt(font, ANCHOR, TOP, left, TOP + 27) == XpCounter.BOX, "above the bar");
        check(counter.partAt(font, ANCHOR, TOP, left, TOP + 28) == XpCounter.BAR, "the bar covers the box's last row");
        check(counter.partAt(font, ANCHOR, TOP, left, TOP + 37) == XpCounter.BAR, "the bar's last row");
        check(counter.partAt(font, ANCHOR, TOP, left, TOP + 38) == XpCounter.NONE, "below the bar");
        counter.setMode(XpCounter.OFF);
        check(counter.partAt(font, ANCHOR, TOP, left, TOP + 6) == XpCounter.NONE
                && counter.partAt(font, ANCHOR, TOP, left, TOP + 7) == XpCounter.BAR, "a bar alone starts higher");
        counter.setBar(false);
        check(counter.partAt(font, ANCHOR, TOP, left, TOP + 7) == XpCounter.NONE
                && counter.heightWithin(font, ANCHOR, 0, SIZE) == 0, "nothing shown has no parts and no height");
    }

    private static void drawnParts() throws Exception {
        JagFont font = blockFont();
        int width = XpCounter.width(font), left = ANCHOR + 2 - width;
        for (RgbSprite[] artwork : new RgbSprite[][] {artwork(), null}) {
            for (int mode = XpCounter.OFF; mode <= XpCounter.RECENT; mode++) {
                for (boolean bar : new boolean[] {false, true}) {
                    XpDrops drops = trained();
                    drops.counter.setMode(mode);
                    drops.counter.setBar(bar);
                    int[] pixels = canvas();
                    drops.counter.draw(font, XpCounterTest::icon, artwork, ANCHOR, TOP);
                    String name = "mode " + mode + (bar ? " with the bar" : "") + (artwork == null ? ", plain" : "");
                    check(Drawable.startX == 0 && Drawable.startY == 0 && Drawable.endX == SIZE && Drawable.endY == SIZE,
                            "the clip is put back in " + name);
                    int[] drawn = changed(pixels);
                    if (mode == XpCounter.OFF && !bar) {
                        check(drawn == null, "nothing is drawn when both are off");
                        continue;
                    }
                    int first = TOP + (mode == XpCounter.OFF ? 5 : 0);
                    check(Arrays.equals(drawn, new int[] {left, first, left + width - 1, TOP + drops.counter.height() - 1}),
                            "the frame fills its room in " + name + ": " + Arrays.toString(drawn));
                    check(pixels[left + first * SIZE] == 0x383023 && pixels[left + 1 + (first + 1) * SIZE] == 0x5a5245,
                            "the frame has two lines in " + name);
                    int icon = mode == XpCounter.RECENT ? SKILL_ICON : TOTAL_ICON;
                    boolean hasIcon = mode == XpCounter.RECENT || mode != XpCounter.OFF && artwork != null;
                    int[] iconBounds = bounds(pixels, icon);
                    check(hasIcon == (iconBounds != null), "the icon in " + name);
                    if (hasIcon) {
                        check(Arrays.equals(iconBounds, new int[] {left + 4, TOP + 5, left + 23, TOP + 22}),
                                "the icon sits in its place in " + name + ": " + Arrays.toString(iconBounds));
                    }
                    int[] text = bounds(pixels, XpCounter.TEXT);
                    check((mode != XpCounter.OFF) == (text != null), "the amount in " + name);
                    // the block digits leave one empty column after the last digit
                    if (text != null) check(text[2] == left + width - 6, "the amount ends at the right in " + name);
                }
            }
        }
    }

    /** Without the newer art the letters XP stand where the total icon would, and the last skill keeps its own icon. */
    private static void plainIcon() throws Exception {
        JagFont font = blockFont();
        for (char letter : new char[] {'X', 'P'}) {
            font.glyphWidth[letter] = 5;
            font.glyphHeight[letter] = 7;
            font.glyphData[letter] = new byte[35];
            Arrays.fill(font.glyphData[letter], (byte) 1);
            font.anIntArray1505[letter] = 6;
        }
        int left = ANCHOR + 2 - XpCounter.width(font);
        for (int mode : new int[] {XpCounter.TOTAL, XpCounter.SESSION, XpCounter.RECENT}) {
            for (RgbSprite[] artwork : new RgbSprite[][] {artwork(), null}) {
                XpDrops drops = trained();
                drops.counter.setMode(mode);
                int[] pixels = canvas();
                drops.counter.draw(font, XpCounterTest::icon, artwork, ANCHOR, TOP);
                int white = 0;
                for (int y = TOP + 2; y < TOP + 27; y++) {
                    for (int x = left + 2; x < left + 27; x++) if (pixels[x + y * SIZE] == XpCounter.TEXT) white++;
                }
                check(white == (artwork == null && mode != XpCounter.RECENT ? 70 : 0),
                        "the letters XP stand in for the total icon alone, mode " + mode + ": " + white);
            }
        }
    }

    private static void barPixels() throws Exception {
        JagFont font = blockFont();
        int width = XpCounter.width(font), left = ANCHOR + 2 - width, room = width - 6;
        // level 1, the middle of level 50, one point before level 99, and level 99
        for (int total : new int[] {41, 106_639, 13_034_430, 13_034_431}) {
            XpDrops drops = new XpDrops(25, true, true);
            drops.experienceChanged(ATTACK, 0, 0);
            drops.experienceChanged(ATTACK, total, 0);
            drops.counter.setBar(true);
            int[] pixels = canvas();
            drops.counter.draw(font, XpCounterTest::icon, artwork(), ANCHOR, TOP);
            int level = XpCounter.level(total);
            long gained = total - XpCounter.levelStart(level);
            long span = XpCounter.levelStart(level + 1) - XpCounter.levelStart(level);
            int filled = XpCounter.filled(room, gained, span);
            int[] fill = bounds(pixels, XpCounter.barColour(gained, span));
            check(Arrays.equals(fill, new int[] {left + 3, TOP + 8, left + 2 + filled, TOP + 13}),
                    "the bar at " + total + " experience: " + Arrays.toString(fill));
            check((filled == room) == (level == 99), "only level 99 fills the bar, at " + total);
        }
    }

    private static void repeatedStone() {
        RgbSprite tile = new RgbSprite(3, 2);
        for (int index = 0; index < 6; index++) tile.pixels_1489[index] = index + 1;
        RgbSprite repeated = XpCounter.repeated(tile, 5, 3);
        check(repeated.width_1490 == 5 && repeated.height_1491 == 3 && Arrays.equals(repeated.pixels_1489,
                new int[] {1, 2, 3, 1, 2, 4, 5, 6, 4, 5, 1, 2, 3, 1, 2}), Arrays.toString(repeated.pixels_1489));
    }

    private static void scaledDrawing() throws Exception {
        GameCanvasSize size = new GameCanvasSize(450, 450, SIZE, SIZE);
        JagFont font = blockFont();
        int width = XpCounter.width(font), left = ANCHOR + 2 - width;
        XpDrops drops = trained();
        drops.counter.setMode(XpCounter.TOTAL);
        drops.counter.setBar(true);
        int[] pixels = new int[450 * 450];
        Arrays.fill(pixels, BACKGROUND);
        new InterfaceRaster(size).bind(pixels);
        try {
            drops.counter.draw(font, XpCounterTest::icon, artwork(), ANCHOR, TOP);
        } finally {
            Drawable.putPixels(1, 1, new int[1]);
        }
        int stone = -1;
        for (int y = 0; y < 450; y++) {
            for (int x = 0; x < 450; x++) {
                int colour = pixels[x + y * 450];
                boolean inside = x >= size.displayX(left) && x < size.displayX(left + width)
                        && y >= size.displayY(TOP) && y < size.displayY(TOP + 38);
                check(inside == (colour != BACKGROUND), "the scaled counter fills exactly its room, at " + x + "," + y);
                // the row above the icon and the amount shows only stone between the frame lines
                if (y == size.displayY(TOP + 3) && x >= size.displayX(left + 3) && x < size.displayX(left + width - 3)) {
                    if (stone == -1) stone = colour;
                    check(colour == stone, "the scaled stone has no seam, at column " + x);
                }
            }
        }
    }

    /** Drops with a session of 1,000 + 40 Attack experience, after a login with 1,000,000 and 1,154 Hitpoints. */
    private static XpDrops trained() {
        XpDrops drops = new XpDrops(25, true, true);
        drops.experienceChanged(ATTACK, 1_000_000, 0);
        drops.experienceChanged(HITPOINTS, 1_154, 0);
        drops.tickEnded();
        drops.experienceChanged(ATTACK, 1_001_000, 0);
        drops.tickEnded();
        drops.experienceChanged(ATTACK, 1_001_040, 0);
        return drops;
    }

    /** The filled part of a bar 100 pixels wide. */
    private static int filled(int experience) {
        int level = XpCounter.level(experience), start = XpCounter.levelStart(level);
        return XpCounter.filled(100, experience - start, XpCounter.levelStart(level + 1) - start);
    }

    private static boolean near(int value, int expected) {
        return Math.abs(value - expected) <= 1;
    }

    /** A stone tile narrower than the box, and a total icon with the shape of a skill icon. */
    private static RgbSprite[] artwork() {
        RgbSprite stone = new RgbSprite(40, 20);
        Arrays.fill(stone.pixels_1489, STONE);
        return new RgbSprite[] {stone, skillIcon(TOTAL_ICON)};
    }

    private static RgbSprite icon(int skill) {
        return skill == ATTACK ? skillIcon(SKILL_ICON) : null;
    }

    /** A 20x18 icon offset by (2, 3) inside a 25x25 box, like the 377 skill icons. */
    private static RgbSprite skillIcon(int colour) {
        RgbSprite sprite = new RgbSprite(20, 18);
        Arrays.fill(sprite.pixels_1489, colour);
        sprite.width_1494 = sprite.height_1495 = 25;
        sprite.attrib_492 = 2;
        sprite.attrib_1493 = 3;
        return sprite;
    }

    private static int[] canvas() {
        int[] pixels = new int[SIZE * SIZE];
        Arrays.fill(pixels, BACKGROUND);
        Drawable.putPixels(SIZE, SIZE, pixels);
        return pixels;
    }

    /** The smallest rectangle (left, top, right, bottom, inclusive) holding a colour, or null when none is drawn. */
    private static int[] bounds(int[] pixels, int colour) {
        return bounds(pixels, colour, true);
    }

    /** The smallest rectangle holding every pixel that is not background, or null. */
    private static int[] changed(int[] pixels) {
        return bounds(pixels, BACKGROUND, false);
    }

    private static int[] bounds(int[] pixels, int colour, boolean equal) {
        int[] bounds = null;
        for (int y = 0; y < SIZE; y++) {
            for (int x = 0; x < SIZE; x++) {
                if (pixels[y * SIZE + x] == colour != equal) continue;
                if (bounds == null) bounds = new int[] {x, y, x, y};
                bounds[0] = Math.min(bounds[0], x);
                bounds[1] = Math.min(bounds[1], y);
                bounds[2] = Math.max(bounds[2], x);
                bounds[3] = Math.max(bounds[3], y);
            }
        }
        return bounds;
    }

    /** A font whose digits are solid 4x7 blocks three rows below the top of a ten row cell. */
    private static JagFont blockFont() throws Exception {
        Field field = sun.misc.Unsafe.class.getDeclaredField("theUnsafe");
        field.setAccessible(true);
        JagFont font = (JagFont) ((sun.misc.Unsafe) field.get(null)).allocateInstance(JagFont.class);
        font.glyphData = new byte[256][];
        font.glyphWidth = new int[256];
        font.glyphHeight = new int[256];
        font.glyphAttribute1_1503 = new int[256];
        font.glyphAttribute2_1504 = new int[256];
        font.anIntArray1505 = new int[256];
        for (int c = 0; c < 256; c++) {
            boolean digit = c >= '0' && c <= '9';
            int width = digit ? 4 : c == ',' ? 1 : 0, height = digit ? 7 : c == ',' ? 2 : 0;
            font.glyphWidth[c] = width;
            font.glyphHeight[c] = height;
            font.glyphAttribute2_1504[c] = c == ',' ? 9 : 3;
            font.glyphData[c] = new byte[width * height];
            Arrays.fill(font.glyphData[c], (byte) 1);
            font.anIntArray1505[c] = width + 1;
        }
        font.anInt1506 = 10;
        return font;
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
