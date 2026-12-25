import java.awt.Rectangle;
import java.util.function.IntFunction;

/**
 * The experience counter and the progress bar above the experience drops, as in the newer game: a stone box with an icon
 * and an amount of experience, and under it a bar that fills up towards the next level of the last trained skill.
 * <p>
 * Sizes, places, colours and the way the bar fills are those of interface 122 of revision 243 and of its client scripts
 * 995, 999 and 1000. The box is drawn with that game's {@code tradebacking} stone and {@code staticons2,7} total
 * experience icon while the newer sprites are on, and otherwise with a plain colour and the letters XP.
 * <p>
 * The amounts come from the {@link XpDrops} the counter belongs to, which also says where it stands: it lines up with
 * the drops, and the drops rise below it.
 */
final class XpCounter {
    /** What the box shows: nothing, all experience, the experience since a reset, or that of the last trained skill. */
    static final int OFF = 0, TOTAL = 1, SESSION = 2, RECENT = 3;
    /** The parts of the counter that a point can be over. */
    static final int NONE = 0, BOX = 1, BAR = 2;
    /** The newer cache's sprites in this order: the stone the box is filled with, and the total experience icon. */
    static final int STONE = 0, TOTAL_ICON = 1, ART_COUNT = 2;

    static final int BOX_HEIGHT = 29, BAR_HEIGHT = 10;
    /** Where the bar starts under a box: it covers the bottom line of the box. */
    static final int BAR_Y = 28;
    /** The strip of stone behind the top of a bar without a box, and where that bar starts. */
    static final int STRIP_Y = 5, STRIP_HEIGHT = 4, LONE_BAR_Y = 7;
    /** How far the box reaches past the edge that the drops line up with. */
    static final int OVERHANG = 2;
    static final int OUTER_LINE = 0x383023, INNER_LINE = 0x5a5245, TEXT = 0xffffff;
    /** The average colour of the newer stone, for a client without it, and how opaque either is, out of 256. */
    static final int PLAIN_STONE = 0x483e33, STONE_OPACITY = 156;
    /** The widest amount, which sets the width of the box in every font. */
    static final String WIDEST = "+8,888,888,888";
    static final String INVALID = "N/A";
    private static final int ICON_X = 2, ICON_SIZE = 25, TEXT_MARGIN = 4;
    /** The channel value of a full bar's green and an empty bar's red. */
    private static final int BRIGHTNESS = 150;

    private final XpDrops experience;
    private int mode = OFF;
    private boolean bar;
    /** The stone sprite repeated to the size it was last drawn in, and the sprite it was made from. */
    private RgbSprite stone, stoneTile;

    XpCounter(XpDrops experience) {
        this.experience = experience;
    }

    /** Chooses what the box shows, one of {@link #OFF}, {@link #TOTAL}, {@link #SESSION} and {@link #RECENT}. */
    void setMode(int mode) {
        this.mode = mode >= OFF && mode <= RECENT ? mode : OFF;
    }

    int mode() {
        return mode;
    }

    /** Shows or hides the progress bar of the last trained skill. */
    void setBar(boolean bar) {
        this.bar = bar;
    }

    boolean bar() {
        return bar;
    }

    /** True while the box is shown. The last trained skill has none until a skill is trained. */
    boolean boxShown() {
        return experience.enabled() && (mode == TOTAL || mode == SESSION || mode == RECENT && experience.recentSkill() != -1);
    }

    /** True while the bar is shown, which needs a trained skill. */
    boolean barShown() {
        return experience.enabled() && bar && experience.recentSkill() != -1;
    }

    /** How far below the top of the counter the area of the drops starts. */
    int height() {
        if (!barShown()) return boxShown() ? BOX_HEIGHT : 0;
        return (boxShown() ? BAR_Y : LONE_BAR_Y) + BAR_HEIGHT;
    }

    /** The height of the counter when it stands in some columns, or 0 when it is clear of them. */
    int heightWithin(JagFont font, int anchor, int from, int to) {
        int height = height();
        if (height == 0) return 0;
        int left = left(font, anchor);
        return left < to && left + width(font) > from ? height : 0;
    }

    /** The width of the box and the bar: the icon and the widest amount in a font. */
    static int width(JagFont font) {
        return ICON_X + ICON_SIZE + 1 + font.method473(WIDEST, (byte) -53) + 2;
    }

    /** The left edge of the counter for the anchor of the drops, see {@link XpDrops#draw}. */
    int left(JagFont font, int anchor) {
        return switch (experience.position()) {
            case XpDrops.LEFT -> anchor - OVERHANG;
            case XpDrops.CENTRE -> anchor - width(font) / 2;
            default -> anchor + OVERHANG - width(font);
        };
    }

    /** The part of the counter under a point: {@link #BOX}, {@link #BAR} or {@link #NONE}. */
    int partAt(JagFont font, int anchor, int top, int x, int y) {
        int left = left(font, anchor), width = width(font);
        int barTop = top + (boxShown() ? BAR_Y : LONE_BAR_Y);
        if (barShown() && new Rectangle(left, barTop, width, BAR_HEIGHT).contains(x, y)) return BAR;
        return boxShown() && new Rectangle(left, top, width, BOX_HEIGHT).contains(x, y) ? BOX : NONE;
    }

    /** The amount in the box. A drained skill can put the total below where the count started, which has no amount. */
    String text() {
        if (mode == RECENT) return XpDrops.format(experience.experience(experience.recentSkill()));
        if (mode == TOTAL) return XpDrops.format(experience.total());
        long gained = experience.sessionGained();
        return gained < 0 ? INVALID : "+" + XpDrops.format(gained);
    }

    /** The tooltip of a part of the counter, or null for {@link #NONE}. */
    String[] tooltip(int part) {
        if (part == NONE) return null;
        if (part == BAR || mode == RECENT) {
            int skill = experience.recentSkill(), amount = experience.experience(skill), level = level(amount);
            String[] lines = SkillTooltip.lines(skill, amount, level);
            if (part != BAR || level >= SkillTooltip.MAX_LEVEL) return lines;
            lines = java.util.Arrays.copyOf(lines, lines.length + 1);
            lines[lines.length - 1] = "Progress: "
                    + percentage((long) amount - levelStart(level), (long) levelStart(level + 1) - levelStart(level));
            return lines;
        }
        String total = "Total XP: " + XpDrops.format(experience.total());
        if (mode == TOTAL) return new String[] {total};
        return new String[] {"XP gained: " + text(),
                "Counting from: " + XpDrops.format(experience.total() - experience.sessionGained()), total};
    }

    /**
     * Draws the shown parts into the current {@link Drawable} target.
     *
     * @param icons   the icon of a skill, or null for a skill without one
     * @param artwork the newer cache's sprites in the order of {@link #STONE} and {@link #TOTAL_ICON}, or null
     * @param anchor  where the drops line up
     */
    void draw(JagFont font, IntFunction<RgbSprite> icons, RgbSprite[] artwork, int anchor, int top) {
        boolean box = boxShown(), progress = barShown();
        if (!box && !progress) return;
        int left = left(font, anchor), width = width(font);
        int stoneTop = box ? top : top + STRIP_Y, stoneHeight = box ? BOX_HEIGHT : STRIP_HEIGHT;
        drawStone(artwork == null ? null : artwork[STONE], left, stoneTop, width, stoneHeight);
        Drawable.drawRect(left, stoneTop, width, stoneHeight, OUTER_LINE);
        Drawable.drawRect(left + 1, stoneTop + 1, width - 2, stoneHeight - 2, INNER_LINE);
        if (box) {
            int rowTop = top + (BOX_HEIGHT - XpDrops.ROW_HEIGHT) / 2;
            drawIcon(font, icons, artwork, left + ICON_X, rowTop);
            String text = text();
            int textX = left + width - TEXT_MARGIN - font.method473(text, (byte) -53);
            font.drawString(text, TEXT, textX, XpDrops.baseline(font, rowTop), true);
        }
        if (progress) drawBar(left, top + (box ? BAR_Y : LONE_BAR_Y), width);
    }

    /**
     * Fills a rectangle with the stone, or with a plain colour when there is none. It is drawn as one sprite, since a
     * scaled interface would show a seam between two sprites side by side.
     */
    private void drawStone(RgbSprite tile, int left, int top, int width, int height) {
        if (tile == null) {
            Drawable.drawTransparentFullRect(left, top, width, height, PLAIN_STONE, STONE_OPACITY);
            return;
        }
        if (stone == null || stoneTile != tile || stone.width_1490 != width || stone.height_1491 != height) {
            stone = repeated(tile, width, height);
            stoneTile = tile;
        }
        int startX = Drawable.startX, startY = Drawable.startY, endX = Drawable.endX, endY = Drawable.endY;
        Drawable.startX = Math.max(startX, left);
        Drawable.startY = Math.max(startY, top);
        Drawable.endX = Math.min(endX, left + width);
        Drawable.endY = Math.min(endY, top + height);
        try {
            stone.method463(0, left, top, STONE_OPACITY);
        } finally {
            Drawable.startX = startX;
            Drawable.startY = startY;
            Drawable.endX = endX;
            Drawable.endY = endY;
        }
    }

    /** A sprite of a size, filled with another one side by side. */
    static RgbSprite repeated(RgbSprite tile, int width, int height) {
        RgbSprite result = new RgbSprite(width, height);
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                result.pixels_1489[x + y * width] =
                        tile.pixels_1489[x % tile.width_1490 + y % tile.height_1491 * tile.width_1490];
            }
        }
        return result;
    }

    private void drawIcon(JagFont font, IntFunction<RgbSprite> icons, RgbSprite[] artwork, int left, int rowTop) {
        RgbSprite icon = mode == RECENT ? icons.apply(experience.recentSkill())
                : artwork == null ? null : artwork[TOTAL_ICON];
        if (icon != null) {
            icon.method461(rowTop, left, -488);
        } else if (mode != RECENT) {
            int textX = left + (ICON_SIZE - font.method473("XP", (byte) -53)) / 2;
            font.drawString("XP", TEXT, textX, XpDrops.baseline(font, rowTop), true);
        }
    }

    private void drawBar(int left, int top, int width) {
        Drawable.drawRect(left, top, width, BAR_HEIGHT, OUTER_LINE);
        Drawable.drawRect(left + 1, top, width - 2, BAR_HEIGHT - 1, INNER_LINE);
        Drawable.drawFullRect(left + 2, top, width - 4, BAR_HEIGHT - 2, 0);
        int total = experience.experience(experience.recentSkill());
        int level = level(total);
        long gained = (long) total - levelStart(level), span = (long) levelStart(level + 1) - levelStart(level);
        int filled = filled(width - 6, gained, span);
        if (filled > 0) Drawable.drawFullRect(left + 3, top + 1, filled, BAR_HEIGHT - 4, barColour(gained, span));
    }

    /** The level that an amount of experience gives, up to {@link SkillTooltip#MAX_LEVEL}. */
    static int level(int experience) {
        int level = 1;
        while (level < SkillTooltip.MAX_LEVEL && experience >= client.anIntArray952[level - 1]) level++;
        return level;
    }

    /** The experience a level starts at. A level past the highest one starts where the highest one does. */
    static int levelStart(int level) {
        level = Math.min(level, SkillTooltip.MAX_LEVEL);
        return level <= 1 ? 0 : client.anIntArray952[level - 2];
    }

    /** How many of a number of pixels are filled. The highest level has nothing left to gain and is always full. */
    static int filled(int pixels, long gained, long span) {
        if (gained >= span) return pixels;
        return gained <= 0 ? 0 : (int) (pixels * (gained * 16384 / span) >> 14);
    }

    /** How much of a level is gained, with one decimal and rounded down, such as 56.5%. */
    static String percentage(long gained, long span) {
        long thousandths = gained * 1000 / span;
        return thousandths / 10 + "." + thousandths % 10 + "%";
    }

    /** The colour of the bar: from red over yellow at the half to green. */
    static int barColour(long gained, long span) {
        if (gained >= span) return BRIGHTNESS << 8;
        if (gained <= 0) return BRIGHTNESS << 16;
        long half = Math.max(1, span / 2);
        if (gained <= half) return BRIGHTNESS << 16 | (int) (gained * BRIGHTNESS / half) << 8;
        return (int) (BRIGHTNESS - (gained - half) * BRIGHTNESS / half) << 16 | BRIGHTNESS << 8;
    }
}
