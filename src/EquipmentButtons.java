/**
 * Two buttons the client draws over the equipment tab, as the newer game has under its worn items: "View guide prices"
 * and "View items kept on death". The 377 tab has no room below the worn items, where the bonuses are, so they sit in
 * the empty top corners beside the helmet slot, in line with the side columns of slots. Each clicks a virtual button
 * that only the server knows, which opens the screen.
 * <p>
 * Positions are relative to the top left corner of the side panel, so both layouts and every interface scale place
 * them the way they place the tab itself. Everything is drawn through {@link Drawable}. With the newer art the buttons
 * use the newer game's stone button border and its equipment tab icons.
 */
final class EquipmentButtons {

    static final int EQUIPMENT_TAB = 4;
    /** The equipment tab's interface, the only one the buttons are drawn over. */
    static final int EQUIPMENT_INTERFACE = 1644;

    static final int ITEMS_KEPT_ON_DEATH = 0, GUIDE_PRICES = 1;
    static final int COUNT = 2;
    /** The server's virtual button behind each button. */
    static final int[] VIRTUAL_BUTTONS = {20050, 20051};
    /** The menu option of each button. */
    static final String[] OPTIONS = {"View items kept on death", "View guide prices"};

    /** Buttons are as big as the tab's slots, in the row of the helmet slot, above the cape and ammunition slots. */
    static final int SIZE = 36, TOP = 4;
    /** Left edges: items kept on death above the right column of slots, guide prices above the left one. */
    private static final int[] LEFT = {134, 22};

    /** The coins stack whose item sprite is the guide prices icon with the 377 art: a pile of coins. */
    static final int COINS = 995, COINS_ICON_AMOUNT = 10_000;
    private static final int ITEM_SPRITE_SIZE = 32;

    /**
     * The newer art, in the order of {@link ModernSprites#readEquipmentButtons}: the eight pieces of the stone button
     * border (four corners, then the left, top, right and bottom edges), the same eight while hovered, then the two
     * icons.
     */
    static final int BORDER_PIECES = 8, ART_BORDER = 0, ART_HOVERED_BORDER = ART_BORDER + BORDER_PIECES,
            ART_ICONS = ART_HOVERED_BORDER + BORDER_PIECES, ART_COUNT = ART_ICONS + COUNT;
    private static final int TOP_LEFT = 0, TOP_RIGHT = 1, BOTTOM_LEFT = 2, BOTTOM_RIGHT = 3, LEFT_EDGE = 4,
            TOP_EDGE = 5, RIGHT_EDGE = 6, BOTTOM_EDGE = 7;
    /** The border pieces are 9 pixels square, edges tiled between the corners; {@link #SIZE} is a multiple of it. */
    private static final int PIECE = 9;
    /** The see-through dark fill the newer game puts inside a hovered button, and its opacity out of 256. */
    private static final int HOVER_FILL = 0x30201c, HOVER_FILL_OPACITY = 56;

    private EquipmentButtons() {
    }

    /**
     * True while the equipment tab is shown in the side panel.
     *
     * @param tab           the open side tab
     * @param sideInterface the interface open over the side panel, or -1
     * @param tabInterfaces the interface of each side tab
     */
    static boolean shown(int tab, int sideInterface, int[] tabInterfaces) {
        return tab == EQUIPMENT_TAB && sideInterface == -1 && tabInterfaces != null
                && tabInterfaces[EQUIPMENT_TAB] == EQUIPMENT_INTERFACE;
    }

    /**
     * Finds the button under a point relative to the side panel's top left corner.
     *
     * @return the button, or -1
     */
    static int at(int x, int y) {
        for (int button = 0; button < COUNT; button++) {
            if (x >= LEFT[button] && x < LEFT[button] + SIZE && y >= TOP && y < TOP + SIZE) return button;
        }
        return -1;
    }

    /** The left edge of a button, relative to the side panel. */
    static int left(int button) {
        return LEFT[button];
    }

    /**
     * Draws both buttons into the current {@link Drawable} target, which is the side panel image.
     *
     * @param hovered the button under the mouse, or -1
     * @param icons   the 377 look's icons in button order (the skull over players' heads and a pile of coins), any
     *                of them null when not loaded
     * @param art     the newer art in {@link #ART_COUNT} order, or null for the 377 look
     */
    static void draw(int hovered, RgbSprite[] icons, RgbSprite[] art) {
        for (int button = 0; button < COUNT; button++) {
            int x = LEFT[button], y = TOP;
            boolean over = button == hovered;
            if (art != null) {
                if (over) Drawable.drawTransparentFullRect(x + 1, y + 1, SIZE - 2, SIZE - 2, HOVER_FILL, HOVER_FILL_OPACITY);
                drawBorder(art, over ? ART_HOVERED_BORDER : ART_BORDER, x, y);
                drawCentred(art[ART_ICONS + button], x, y);
            } else {
                BankButtons.box(x, y, SIZE, SIZE, over ? BankButtons.HOVERED_FACE : BankButtons.FACE);
                RgbSprite icon = icons == null ? null : icons[button];
                if (button == GUIDE_PRICES) {
                    // an item sprite keeps its stack amount in height_1495, so its 32 pixel box is placed directly
                    if (icon != null) icon.method461(y + (SIZE - ITEM_SPRITE_SIZE) / 2, x + (SIZE - ITEM_SPRITE_SIZE) / 2, -488);
                } else {
                    drawCentred(icon, x, y);
                }
            }
        }
    }

    /** Draws the stone button border: the four corners, and each edge tiled between them. */
    private static void drawBorder(RgbSprite[] art, int first, int x, int y) {
        int far = SIZE - PIECE;
        art[first + TOP_LEFT].method461(y, x, -488);
        art[first + TOP_RIGHT].method461(y, x + far, -488);
        art[first + BOTTOM_LEFT].method461(y + far, x, -488);
        art[first + BOTTOM_RIGHT].method461(y + far, x + far, -488);
        for (int step = PIECE; step < far; step += PIECE) {
            art[first + LEFT_EDGE].method461(y + step, x, -488);
            art[first + TOP_EDGE].method461(y, x + step, -488);
            art[first + RIGHT_EDGE].method461(y + step, x + far, -488);
            art[first + BOTTOM_EDGE].method461(y + far, x + step, -488);
        }
    }

    /** Draws a sprite centred on a button by the box it was drawn in, its offset within the box included. */
    private static void drawCentred(RgbSprite sprite, int x, int y) {
        if (sprite == null) return;
        int boxWidth = Math.max(sprite.width_1494, sprite.width_1490 + sprite.attrib_492);
        int boxHeight = Math.max(sprite.height_1495, sprite.height_1491 + sprite.attrib_1493);
        sprite.method461(y + (SIZE - boxHeight) / 2, x + (SIZE - boxWidth) / 2, -488);
    }
}
