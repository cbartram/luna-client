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

    /**
     * Centre of each orb when it is drawn with artwork from a newer cache: the newer game's arrangement, raised a
     * little so the lowest frame ends where the minimap panel does.
     */
    private static final int[] ARTWORK_CENTRE_X = {11, 11, 21, 43};
    private static final int[] ARTWORK_CENTRE_Y = {50, 84, 116, 139};
    /** An orb frame is a badge for the value with a ring on its right, around the filler. */
    private static final int FRAME_WIDTH = 57, FRAME_HEIGHT = 34;
    /** Where the centre of the ring is inside a frame, and its radius. */
    private static final int FRAME_RING_X = 40, FRAME_RING_Y = 17, FRAME_RING_RADIUS = 17;
    /** The rows of a frame that the badge covers. */
    private static final int FRAME_BADGE_TOP = 10, FRAME_BADGE_BOTTOM = 32;
    /** The value box inside a frame, and its text baseline. */
    private static final int FRAME_TEXT_LEFT = 4, FRAME_TEXT_WIDTH = 23, FRAME_TEXT_BASELINE = 27;
    private static final int FILLER_SIZE = 26;

    /** True while the orbs sit where {@link Artwork} draws them; read by the hit tests. */
    private static volatile boolean artworkLayout;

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
    private Artwork artwork;

    /**
     * Orb sprites read from a newer cache. A missing active sprite falls back to the plain one.
     */
    static final class Artwork {
        RgbSprite frame;
        RgbSprite hoveredFrame;
        /** Drawn over the top of a filler for the share of the orb that is used up. */
        RgbSprite empty;
        final RgbSprite[] filler = new RgbSprite[COUNT];
        final RgbSprite[] activeFiller = new RgbSprite[COUNT];
        final RgbSprite[] icon = new RgbSprite[COUNT];
        final RgbSprite[] activeIcon = new RgbSprite[COUNT];

        /** True when every sprite the orbs need is present. */
        boolean complete() {
            if (frame == null || empty == null) return false;
            for (int orb = 0; orb < COUNT; orb++) {
                if (filler[orb] == null || icon[orb] == null) return false;
            }
            return true;
        }
    }

    /**
     * Draws the orbs with sprites from a newer cache, or with the built in drawing when null. The caller also moves
     * the hit areas with {@link #useArtworkLayout(boolean)}.
     */
    void setArtwork(Artwork artwork) {
        this.artwork = artwork;
    }

    /** Places the hit areas where {@link Artwork} orbs are drawn, or where the built in orbs are. */
    static void useArtworkLayout(boolean artwork) {
        artworkLayout = artwork;
    }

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
        if (artworkLayout) return artworkOrbAt(x, y);
        for (int orb = 0; orb < COUNT; orb++) {
            int dx = x - CENTRE_X[orb];
            int dy = y - CENTRE_Y[orb];
            if (dx * dx + dy * dy <= OUTER_EDGE) return orb;
            int badgeX = badgeX(orb), badgeY = badgeY(orb);
            if (x >= badgeX && x < badgeX + BADGE_WIDTH && y >= badgeY && y < badgeY + BADGE_HEIGHT) return orb;
        }
        return -1;
    }

    /** Finds the orb frame under a point relative to the minimap origin; the last drawn frame wins. */
    static int artworkOrbAt(int x, int y) {
        for (int orb = COUNT - 1; orb >= 0; orb--) {
            int frameX = x - frameLeft(orb), frameY = y - frameTop(orb);
            if (frameX < 0 || frameX >= FRAME_WIDTH || frameY < 0 || frameY >= FRAME_HEIGHT) continue;
            if (frameY >= FRAME_BADGE_TOP && frameY < FRAME_BADGE_BOTTOM) return orb;
            int dx = frameX - FRAME_RING_X, dy = frameY - FRAME_RING_Y;
            if (dx * dx + dy * dy <= FRAME_RING_RADIUS * FRAME_RING_RADIUS + FRAME_RING_RADIUS) return orb;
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
        if (artwork != null) {
            drawArtwork(pixels, width, height, originX, originY, hovered, font);
            return;
        }
        drawOrbs(pixels, width, height, originX, originY, hovered);
        drawValues(pixels, width, height, originX, originY, font);
    }

    /**
     * Draws each orb from the newer cache's sprites: the frame, the filler, the used up share in the empty filler
     * from the top, the icon, and last the values over the badges.
     */
    void drawArtwork(int[] pixels, int width, int height, int originX, int originY, int hovered, JagFont font) {
        for (int orb = 0; orb < COUNT; orb++) {
            int frameX = originX + frameLeft(orb), frameY = originY + frameTop(orb);
            RgbSprite frame = orb == hovered && artwork.hoveredFrame != null ? artwork.hoveredFrame : artwork.frame;
            blit(pixels, width, height, frame, frameX, frameY, Integer.MAX_VALUE, false);
            int fillerX = frameX + FRAME_RING_X - FILLER_SIZE / 2, fillerY = frameY + FRAME_RING_Y - FILLER_SIZE / 2;
            RgbSprite filler = active[orb] && available[orb] && artwork.activeFiller[orb] != null
                    ? artwork.activeFiller[orb] : artwork.filler[orb];
            blit(pixels, width, height, filler, fillerX, fillerY, Integer.MAX_VALUE, !available[orb]);
            int filled = (int) Math.round(fraction(orb) * FILLER_SIZE);
            if (filled == 0 && values[orb] > 0) filled = 1;
            blit(pixels, width, height, artwork.empty, fillerX, fillerY, FILLER_SIZE - filled, false);
            RgbSprite icon = active[orb] && artwork.activeIcon[orb] != null ? artwork.activeIcon[orb] : artwork.icon[orb];
            blit(pixels, width, height, icon, fillerX, fillerY, Integer.MAX_VALUE, !available[orb]);
        }
        if (font == null) return;
        Drawable.putPixels(width, height, pixels);
        for (int orb = 0; orb < COUNT; orb++) {
            String text = String.valueOf(values[orb]);
            int left = originX + frameLeft(orb) + FRAME_TEXT_LEFT;
            int x = left + (FRAME_TEXT_WIDTH - font.method472((byte) 35, text)) / 2;
            font.drawString(text, valueColour(fraction(orb)), x, originY + frameTop(orb) + FRAME_TEXT_BASELINE, true,
                    false);
        }
    }

    /**
     * Copies a sprite's drawn pixels into a buffer, clipped to the buffer.
     *
     * @param rows  how many rows of the sprite's box to draw, from its top
     * @param greyed true to draw in grey, for an orb that cannot be used
     */
    private static void blit(int[] pixels, int width, int height, RgbSprite sprite, int x, int y, int rows,
                             boolean greyed) {
        if (sprite == null) return;
        int left = x + sprite.attrib_492, top = y + sprite.attrib_1493;
        for (int row = 0; row < sprite.height_1491; row++) {
            if (sprite.attrib_1493 + row >= rows) break;
            int targetY = top + row;
            if (targetY < 0 || targetY >= height) continue;
            for (int column = 0; column < sprite.width_1490; column++) {
                int colour = sprite.pixels_1489[column + row * sprite.width_1490];
                int targetX = left + column;
                if (colour == 0 || targetX < 0 || targetX >= width) continue;
                pixels[targetX + targetY * width] = greyed ? grey(colour) : colour;
            }
        }
    }

    private static int grey(int rgb) {
        int light = ((rgb >> 16 & 0xff) * 3 + (rgb >> 8 & 0xff) * 6 + (rgb & 0xff)) / 10;
        return light << 16 | light << 8 | light;
    }

    private static int frameLeft(int orb) {
        return ARTWORK_CENTRE_X[orb] - FRAME_RING_X;
    }

    private static int frameTop(int orb) {
        return ARTWORK_CENTRE_Y[orb] - FRAME_RING_Y;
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

    /** The area both ways of drawing the orbs can cover, so switching between them keeps the layout. */
    private static Rectangle computeBounds() {
        int left = Integer.MAX_VALUE, top = Integer.MAX_VALUE, right = Integer.MIN_VALUE, bottom = Integer.MIN_VALUE;
        for (int orb = 0; orb < COUNT; orb++) {
            left = Math.min(left, Math.min(badgeX(orb), CENTRE_X[orb] - RADIUS));
            top = Math.min(top, Math.min(badgeY(orb), CENTRE_Y[orb] - RADIUS));
            right = Math.max(right, Math.max(badgeX(orb) + BADGE_WIDTH, CENTRE_X[orb] + RADIUS + 1));
            bottom = Math.max(bottom, Math.max(badgeY(orb) + BADGE_HEIGHT, CENTRE_Y[orb] + RADIUS + 1));
            left = Math.min(left, frameLeft(orb));
            top = Math.min(top, frameTop(orb));
            right = Math.max(right, frameLeft(orb) + FRAME_WIDTH);
            bottom = Math.max(bottom, frameTop(orb) + FRAME_HEIGHT);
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
