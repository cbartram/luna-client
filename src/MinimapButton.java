import java.awt.Rectangle;

/**
 * A round button beside the minimap, such as the XP drops button left of the compass, 27 pixels across like the orbs,
 * and the world map button below the minimap, 30 across like its newer art.
 * <p>
 * Positions are relative to the top left corner of the minimap panel, as for {@link StatusOrbs}, so both layouts place
 * a button the same way against the minimap. A button is drawn into an int pixel buffer, from the sprites of a newer
 * cache when they are loaded and otherwise as a stone disc with an icon, leaving the pixels outside it untouched.
 */
final class MinimapButton {
    /** The width and height of the XP drops button, and of the orbs. */
    static final int SIZE = 27;
    /** The width and height of the world map button, the size of the newer game's {@code ring_30}. */
    static final int WORLD_MAP_SIZE = 30;
    /** The newer cache's sprites of a button, in this order: plain, switched on, hovered, switched on and hovered. */
    static final int PLAIN = 0, ACTIVE = 1, HOVERED = 2, ACTIVE_HOVERED = 3;

    private static final int OUTLINE = 0x0e0c09;
    private static final int RING = 0x6b5d43;
    private static final int ACTIVE_RING = 0xd8b44a;
    private static final int INSIDE = 0x2b261e;
    private static final int ICON = 0xf2efe6;
    private static final int INACTIVE_ICON = 0x8c8a85;
    private static final int ICON_SHADOW = 0x0e0c09;

    /**
     * The XP drops button: left of the compass and above the hitpoints orb, as in the newer game, one pixel clear of the
     * resizable minimap's compass input circle.
     */
    static final MinimapButton XP_DROPS = new MinimapButton(-28, 6, SIZE, new String[] {
            "#...#.####.",
            "#...#.#...#",
            ".#.#..#...#",
            "..#...####.",
            ".#.#..#....",
            "#...#.#....",
            "#...#.#....",
    });

    /**
     * The world map button: in the bottom right corner of the minimap panel, as in the newer game, where it overlaps the
     * rim of the round map a little, as the newer game's does. With the newer art it is {@code ring_30} holding the
     * {@code worldmap_icon} globe.
     */
    static final MinimapButton WORLD_MAP = new MinimapButton(ClientLayout.MINIMAP_WIDTH - WORLD_MAP_SIZE,
            ClientLayout.MINIMAP_HEIGHT - WORLD_MAP_SIZE, WORLD_MAP_SIZE, new String[] {
            "...#####...",
            ".##..#..##.",
            ".#...#...#.",
            "#....#....#",
            "#....#....#",
            "###########",
            "#....#....#",
            "#....#....#",
            ".#...#...#.",
            ".##..#..##.",
            "...#####...",
    });

    /** The top left corner of the button's box, relative to the minimap origin, and its width and height. */
    final int left, top, size;
    private final String[] icon;
    private final int radius, innerRadius;
    /** Squared distances from the centre that separate the outline, the ring and the inside, as for the orbs. */
    private final int outerEdge, ringEdge, innerEdge;

    private MinimapButton(int left, int top, int size, String[] icon) {
        this.left = left;
        this.top = top;
        this.size = size;
        this.icon = icon;
        radius = (size - 1) / 2;
        innerRadius = radius - 3;
        outerEdge = radius * radius + radius;
        ringEdge = (radius - 1) * (radius - 1) + radius - 1;
        innerEdge = innerRadius * innerRadius + innerRadius;
    }

    /** The button's box, relative to the minimap origin. */
    Rectangle bounds() {
        return new Rectangle(left, top, size, size);
    }

    /** True if a point relative to the minimap origin is over the round button. */
    boolean contains(int x, int y) {
        int dx = x - left - radius, dy = y - top - radius;
        return dx * dx + dy * dy <= outerEdge;
    }

    /**
     * Draws the button into a pixel buffer, clipped to the buffer.
     *
     * @param originX where the minimap origin is in the buffer
     * @param originY where the minimap origin is in the buffer
     * @param active  true while what the button switches is on, which lights it
     * @param artwork the newer cache's sprites in the order of {@link #PLAIN} to {@link #ACTIVE_HOVERED}, or null to
     *                draw the button with plain shapes
     */
    void draw(int[] pixels, int width, int height, int originX, int originY, boolean active, boolean hovered,
              RgbSprite[] artwork) {
        int boxX = originX + left, boxY = originY + top;
        RgbSprite sprite = sprite(artwork, active, hovered);
        if (sprite != null) {
            blit(pixels, width, height, sprite, boxX, boxY);
            return;
        }
        int centreX = boxX + radius, centreY = boxY + radius;
        int ring = active ? ACTIVE_RING : RING;
        if (hovered) ring = shade(ring, 1.3);
        for (int dy = -radius; dy <= radius; dy++) {
            for (int dx = -radius; dx <= radius; dx++) {
                int distance = dx * dx + dy * dy;
                if (distance > outerEdge) continue;
                int colour;
                if (distance > ringEdge) {
                    colour = OUTLINE;
                } else if (distance > innerEdge) {
                    // light from the top left gives the ring a bevel
                    colour = shade(ring, dx + dy < 0 ? 1.2 : 0.75);
                } else {
                    double light = 1.2 - 0.45 * (dx + dy + 2 * innerRadius) / (4.0 * innerRadius);
                    colour = shade(INSIDE, hovered ? light + 0.25 : light);
                }
                plot(pixels, width, height, centreX + dx, centreY + dy, colour);
            }
        }
        int iconX = centreX - icon[0].length() / 2, iconY = centreY - icon.length / 2;
        drawIcon(pixels, width, height, iconX + 1, iconY + 1, ICON_SHADOW);
        drawIcon(pixels, width, height, iconX, iconY, active ? ICON : INACTIVE_ICON);
    }

    /** The sprite for a state, falling back to the plain or switched on one when the cache lacks the hovered one. */
    private static RgbSprite sprite(RgbSprite[] artwork, boolean active, boolean hovered) {
        if (artwork == null) return null;
        int state = (active ? ACTIVE : PLAIN) + (hovered ? HOVERED : 0);
        if (state < artwork.length && artwork[state] != null) return artwork[state];
        if (active && artwork.length > ACTIVE && artwork[ACTIVE] != null) return artwork[ACTIVE];
        return artwork.length > PLAIN ? artwork[PLAIN] : null;
    }

    private void drawIcon(int[] pixels, int width, int height, int iconLeft, int iconTop, int colour) {
        for (int y = 0; y < icon.length; y++) {
            for (int x = 0; x < icon[y].length(); x++) {
                if (icon[y].charAt(x) == '#') plot(pixels, width, height, iconLeft + x, iconTop + y, colour);
            }
        }
    }

    /** Copies a sprite's drawn pixels into a buffer at the top left of its box, clipped to the buffer. */
    private static void blit(int[] pixels, int width, int height, RgbSprite sprite, int x, int y) {
        int spriteLeft = x + sprite.attrib_492, spriteTop = y + sprite.attrib_1493;
        for (int row = 0; row < sprite.height_1491; row++) {
            for (int column = 0; column < sprite.width_1490; column++) {
                int colour = sprite.pixels_1489[column + row * sprite.width_1490];
                if (colour != 0) plot(pixels, width, height, spriteLeft + column, spriteTop + row, colour);
            }
        }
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
}
