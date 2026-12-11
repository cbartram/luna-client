import java.awt.Rectangle;

/**
 * The hitpoints, prayer, run energy and special attack orbs drawn along the left side of the minimap.
 * <p>
 * Positions are relative to the top left corner of the minimap panel, so both layouts place the orbs the same way
 * against the minimap ring. Each orb fills from the bottom by its current share of the maximum and shows the value in
 * a small badge on its left. Everything is drawn in software into an int pixel buffer, and pixels outside the orbs
 * and badges are left untouched.
 */
public final class StatusOrbs {

    public static final int HITPOINTS = 0, PRAYER = 1, RUN = 2, SPECIAL = 3;
    public static final int COUNT = 4;

    /** Centre of each orb, relative to the minimap origin. */
    private static final int[] CENTRE_X = {8, 10, 15, 30};
    private static final int[] CENTRE_Y = {52, 85, 117, 141};

    private static final int RADIUS = 13;
    private static final int INNER_RADIUS = 10;
    /** Squared distances that separate the outline, the ring and the inside of an orb. */
    private static final int OUTER_EDGE = RADIUS * RADIUS + RADIUS;
    private static final int RING_EDGE = (RADIUS - 1) * (RADIUS - 1) + RADIUS - 1;
    private static final int INNER_EDGE = INNER_RADIUS * INNER_RADIUS + INNER_RADIUS;

    private static final int BADGE_WIDTH = 27, BADGE_HEIGHT = 15;
    /** How far the badge reaches under the orb ring. */
    private static final int BADGE_OVERLAP = 3;
    /** Text baseline, from the top of the badge. */
    private static final int BADGE_BASELINE = 12;

    /** The area covered by all orbs and badges, relative to the minimap origin. */
    public static final Rectangle BOUNDS = computeBounds();

    private static final int OUTLINE = 0x0e0c09;
    private static final int RING = 0x6b5d43;
    private static final int ACTIVE_RING = 0xd8b44a;
    private static final int EMPTY = 0x1c1a17;
    private static final int BADGE = 0x2b261e;
    private static final int BADGE_HIGHLIGHT = 0x3d3529;
    private static final int ICON = 0xf2efe6;
    private static final int DISABLED_ICON = 0x8c8a85;
    private static final int ICON_SHADOW = 0x0e0c09;
    private static final int[] FILL = {0xc4211b, 0x2c9fd0, 0xdca81c, 0x2fae5b};
    /** Run energy while walking, and special energy while the weapon has no special attack. */
    private static final int RESTING_RUN_FILL = 0x8c7a45;
    private static final int UNAVAILABLE_FILL = 0x6c6a66;

    private static final String[][] ICONS = {
            {
                    ".##.##.",
                    "#######",
                    "#######",
                    ".#####.",
                    "..###..",
                    "...#...",
            },
            {
                    "...#...",
                    "...#...",
                    "..###..",
                    "#######",
                    "..###..",
                    "...#...",
                    "...#...",
            },
            {
                    "##..##..",
                    ".##..##.",
                    "..##..##",
                    ".##..##.",
                    "##..##..",
            },
            {
                    "...###",
                    "..###.",
                    ".###..",
                    "######",
                    "..###.",
                    ".###..",
                    ".##...",
                    "##....",
            },
    };

    private final int[] values = new int[COUNT];
    private final int[] maximums = new int[COUNT];
    private final boolean[] active = new boolean[COUNT];
    private final boolean[] available = {true, true, true, true};

    /**
     * Sets what an orb shows.
     *
     * @param active    true while the orb's toggle is on: running, or the special attack is selected
     * @param available false to grey the orb out, for a weapon without a special attack
     */
    public void update(int orb, int value, int maximum, boolean active, boolean available) {
        values[orb] = value;
        maximums[orb] = maximum;
        this.active[orb] = active;
        this.available[orb] = available;
    }

    /** The share of the maximum shown by an orb, from 0 to 1. */
    double fraction(int orb) {
        if (maximums[orb] <= 0) return 0;
        return Math.max(0, Math.min(1, values[orb] / (double) maximums[orb]));
    }

    /**
     * Finds the orb, or the badge of an orb, under a point relative to the minimap origin.
     *
     * @return the orb, or -1 when the point is over neither
     */
    public static int orbAt(int x, int y) {
        for (int orb = 0; orb < COUNT; orb++) {
            int dx = x - CENTRE_X[orb];
            int dy = y - CENTRE_Y[orb];
            if (dx * dx + dy * dy <= OUTER_EDGE) return orb;
            int badgeX = badgeX(orb), badgeY = badgeY(orb);
            if (x >= badgeX && x < badgeX + BADGE_WIDTH && y >= badgeY && y < badgeY + BADGE_HEIGHT) return orb;
        }
        return -1;
    }

    /** True if a point relative to the minimap origin is over an orb or its badge. */
    public static boolean contains(int x, int y) {
        return orbAt(x, y) != -1;
    }

    /**
     * Draws every orb into a pixel buffer, clipped to the buffer.
     * <p>
     * The badge text is drawn through {@link Drawable}, so the buffer is left bound as the drawing target; the caller
     * binds its own target again afterwards.
     *
     * @param originX where the minimap origin is in the buffer
     * @param originY where the minimap origin is in the buffer
     * @param hovered the orb under the mouse, or -1
     * @param font    the font of the badge values
     */
    public void draw(int[] pixels, int width, int height, int originX, int originY, int hovered, JagFont font) {
        drawOrbs(pixels, width, height, originX, originY, hovered);
        drawValues(pixels, width, height, originX, originY, font);
    }

    /**
     * Draws the orbs and their badges without the values.
     */
    void drawOrbs(int[] pixels, int width, int height, int originX, int originY, int hovered) {
        for (int orb = 0; orb < COUNT; orb++) {
            drawBadge(pixels, width, height, originX + badgeX(orb), originY + badgeY(orb));
        }
        for (int orb = 0; orb < COUNT; orb++) {
            drawOrb(pixels, width, height, originX + CENTRE_X[orb], originY + CENTRE_Y[orb], orb, orb == hovered);
        }
    }

    private void drawValues(int[] pixels, int width, int height, int originX, int originY, JagFont font) {
        Drawable.putPixels(width, height, pixels);
        for (int orb = 0; orb < COUNT; orb++) {
            String text = String.valueOf(values[orb]);
            int left = originX + badgeX(orb) + 1;
            int visibleWidth = BADGE_WIDTH - BADGE_OVERLAP - 1;
            int x = left + (visibleWidth - font.method472((byte) 35, text)) / 2;
            font.drawString(text, valueColour(fraction(orb)), x, originY + badgeY(orb) + BADGE_BASELINE, true, false);
        }
    }

    private void drawOrb(int[] pixels, int width, int height, int centreX, int centreY, int orb, boolean hovered) {
        int rows = INNER_RADIUS * 2 + 1;
        int filled = (int) Math.round(fraction(orb) * rows);
        if (filled == 0 && values[orb] > 0) filled = 1;
        int fillTop = rows - filled;
        int fill = fillColour(orb);
        int ring = active[orb] ? ACTIVE_RING : RING;
        if (hovered) ring = shade(ring, 1.3);
        for (int dy = -RADIUS; dy <= RADIUS; dy++) {
            for (int dx = -RADIUS; dx <= RADIUS; dx++) {
                int distance = dx * dx + dy * dy;
                if (distance > OUTER_EDGE) continue;
                int colour;
                if (distance > RING_EDGE) {
                    colour = OUTLINE;
                } else if (distance > INNER_EDGE) {
                    // light from the top left gives the ring a bevel
                    colour = shade(ring, dx + dy < 0 ? 1.2 : 0.75);
                } else {
                    double light = 1.2 - 0.45 * (dx + dy + 2 * INNER_RADIUS) / (4.0 * INNER_RADIUS);
                    int row = dy + INNER_RADIUS;
                    if (row >= fillTop) {
                        colour = shade(fill, row == fillTop ? light + 0.3 : light);
                    } else {
                        colour = shade(EMPTY, light);
                    }
                    int glintX = dx + 4, glintY = dy + 5;
                    if (row >= fillTop && glintX * glintX + glintY * glintY <= 2) colour = mix(colour, 0xffffff, 70);
                }
                plot(pixels, width, height, centreX + dx, centreY + dy, colour);
            }
        }
        String[] icon = ICONS[orb];
        int iconX = centreX - icon[0].length() / 2;
        int iconY = centreY - icon.length / 2;
        drawIcon(pixels, width, height, iconX + 1, iconY + 1, icon, ICON_SHADOW);
        drawIcon(pixels, width, height, iconX, iconY, icon, available[orb] ? ICON : DISABLED_ICON);
    }

    private int fillColour(int orb) {
        if (!available[orb]) return UNAVAILABLE_FILL;
        if (orb == RUN && !active[orb]) return RESTING_RUN_FILL;
        return FILL[orb];
    }

    private static void drawBadge(int[] pixels, int width, int height, int left, int top) {
        for (int y = 0; y < BADGE_HEIGHT; y++) {
            for (int x = 0; x < BADGE_WIDTH; x++) {
                boolean edgeX = x == 0 || x == BADGE_WIDTH - 1;
                boolean edgeY = y == 0 || y == BADGE_HEIGHT - 1;
                if (edgeX && edgeY) continue;
                int colour = edgeX || edgeY ? OUTLINE : y == 1 ? BADGE_HIGHLIGHT : BADGE;
                plot(pixels, width, height, left + x, top + y, colour);
            }
        }
    }

    private static void drawIcon(int[] pixels, int width, int height, int left, int top, String[] icon, int colour) {
        for (int y = 0; y < icon.length; y++) {
            for (int x = 0; x < icon[y].length(); x++) {
                if (icon[y].charAt(x) == '#') plot(pixels, width, height, left + x, top + y, colour);
            }
        }
    }

    /** Green when full, through yellow, to red when empty. */
    static int valueColour(double fraction) {
        int red = (int) Math.min(255, Math.round(2 * (1 - fraction) * 255));
        int green = (int) Math.min(255, Math.round(2 * fraction * 255));
        return red << 16 | green << 8;
    }

    private static int badgeX(int orb) {
        return CENTRE_X[orb] - RADIUS - BADGE_WIDTH + BADGE_OVERLAP;
    }

    private static int badgeY(int orb) {
        return CENTRE_Y[orb] - BADGE_HEIGHT / 2;
    }

    private static Rectangle computeBounds() {
        int left = Integer.MAX_VALUE, top = Integer.MAX_VALUE, right = Integer.MIN_VALUE, bottom = Integer.MIN_VALUE;
        for (int orb = 0; orb < COUNT; orb++) {
            left = Math.min(left, Math.min(badgeX(orb), CENTRE_X[orb] - RADIUS));
            top = Math.min(top, Math.min(badgeY(orb), CENTRE_Y[orb] - RADIUS));
            right = Math.max(right, Math.max(badgeX(orb) + BADGE_WIDTH, CENTRE_X[orb] + RADIUS + 1));
            bottom = Math.max(bottom, Math.max(badgeY(orb) + BADGE_HEIGHT, CENTRE_Y[orb] + RADIUS + 1));
        }
        return new Rectangle(left, top, right - left, bottom - top);
    }

    private static void plot(int[] pixels, int width, int height, int x, int y, int colour) {
        if (x >= 0 && y >= 0 && x < width && y < height) pixels[x + y * width] = colour;
    }

    private static int shade(int rgb, double factor) {
        int red = (int) Math.min(255, Math.max(0, (rgb >> 16 & 0xff) * factor));
        int green = (int) Math.min(255, Math.max(0, (rgb >> 8 & 0xff) * factor));
        int blue = (int) Math.min(255, Math.max(0, (rgb & 0xff) * factor));
        return red << 16 | green << 8 | blue;
    }

    /** Draws {@code top} over {@code bottom} at the given opacity, from 0 to 256. */
    private static int mix(int bottom, int top, int alpha) {
        int inverse = 256 - alpha;
        int red = ((bottom >> 16 & 0xff) * inverse + (top >> 16 & 0xff) * alpha) >> 8;
        int green = ((bottom >> 8 & 0xff) * inverse + (top >> 8 & 0xff) * alpha) >> 8;
        int blue = ((bottom & 0xff) * inverse + (top & 0xff) * alpha) >> 8;
        return red << 16 | green << 8 | blue;
    }
}
