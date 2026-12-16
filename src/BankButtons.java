/**
 * The bottom row of the newer game's bank, drawn by the client over the 377 bank in place of the bank's own Swap,
 * Insert, Item and Note buttons. Left to right: the rearrange mode (Swap or Insert, one button that switches), the
 * withdraw mode (Item or Note, likewise), the quantity a left click on an item moves (1, 5, 10, X, All), then the
 * search, placeholder, "Deposit inventory" and "Deposit worn items" buttons.
 * <p>
 * The two mode buttons click the bank's own Swap, Insert, Item and Note buttons, so the server and the varps they set
 * stay as they were. The quantity buttons click virtual buttons that only the server knows, which keeps the choice in
 * {@link #QUANTITY_VARP}; the client reads it to put the matching option on top of each item's menu
 * ({@link BankAmounts#leftClickAction(int, int)}). The search is the client's own, see {@link BankSearch}.
 * <p>
 * Positions are relative to the top left corner of the bank interface, so both layouts and every interface scale place
 * them the way they place the bank's own widgets. Everything is drawn through {@link Drawable}, which scales with the
 * interface. With the newer art the icon buttons use the newer game's button and icon sprites.
 */
final class BankButtons {

    static final int BANK_INTERFACE = 5292;
    /** The inventory shown beside the player's own bank. Interfaces that reuse the bank layout show none. */
    static final int BANK_INVENTORY_INTERFACE = 5063;

    static final int REARRANGE = 0, WITHDRAW_AS = 1, QUANTITY_ONE = 2, QUANTITY_FIVE = 3, QUANTITY_TEN = 4,
            QUANTITY_X = 5, QUANTITY_ALL = 6, SEARCH = 7, PLACEHOLDERS = 8, DEPOSIT_INVENTORY = 9,
            DEPOSIT_EQUIPMENT = 10;
    static final int COUNT = 11;
    /** The quantity buttons in the order of the values of {@link #QUANTITY_VARP}: 1, 5, 10, X and All. */
    static final int QUANTITIES = 5;
    static final int X_QUANTITY = QUANTITY_X - QUANTITY_ONE;

    /** The varps of the rearrange mode (1 for Insert), the withdraw mode (1 for Note) and the chosen quantity. */
    static final int INSERT_MODE_VARP = 304, WITHDRAW_AS_NOTE_VARP = 115, QUANTITY_VARP = 718;
    /** The bank's own mode buttons, which set those varps. */
    static final int SWAP_BUTTON = 8130, INSERT_BUTTON = 8131, ITEM_BUTTON = 5387, NOTE_BUTTON = 5386;
    /** The server's virtual buttons: the 1 quantity button, the others following it, and "Set custom quantity". */
    static final int QUANTITY_BUTTON = 20012, SET_CUSTOM_QUANTITY_BUTTON = 20017;
    /** The server's virtual buttons behind "Deposit inventory" and "Deposit worn items". */
    static final int[] DEPOSIT_BUTTONS = {20020, 20021};
    /** The menu option of each deposit button. */
    static final String[] DEPOSIT_OPTIONS = {"Deposit inventory", "Deposit worn items"};
    /** The side tab whose icon each deposit button shows with the 377 art: the inventory and the worn equipment. */
    static final int[] DEPOSIT_TAB_ICONS = {3, 4};
    static final String[] QUANTITY_LABELS = {"1", "5", "10", "X", "All"};

    /** The widgets of the bank's own bottom row (Swap, Insert, Item and Note, their texts and labels), not drawn. */
    private static final int[] CACHE_ROW = {8130, 8131, 8132, 8133, 5386, 5387, 5388, 5389, 5390, 5391};

    /** How much higher the item grid ends than the cache has it, so the icon buttons fit below it. */
    static final int GRID_BOTTOM_ROOM = 4;
    /** Icon buttons are as big as the newer game's button sprite and end at row 318, above the bank's border. */
    static final int ICON_SIZE = 36, ICON_TOP = 283;
    static final int TEXT_TOP = 297, TEXT_HEIGHT = 22;
    private static final int LABEL_BASELINE = 293;
    private static final int[] LEFT = {40, 114, 188, 213, 238, 263, 288, 322, 360, 398, 436};
    private static final int[] WIDTH = {60, 60, 24, 24, 24, 24, 24, ICON_SIZE, ICON_SIZE, ICON_SIZE, ICON_SIZE};
    /** The labels over the text buttons, and the buttons each is centred over. */
    private static final String[] LABELS = {"Rearrange:", "Withdraw as:", "Quantity:"};
    private static final int[][] LABELLED = {{REARRANGE, REARRANGE}, {WITHDRAW_AS, WITHDRAW_AS},
            {QUANTITY_ONE, QUANTITY_ALL}};

    /** Where the newer art's icons sit on its button sprite. */
    private static final int ART_ICON_X = 3, ART_ICON_Y = 7;
    /** The newer art, in the order of {@link ModernSprites#readBankButtons}. */
    static final int ART_BUTTON = 0, ART_BUTTON_ON = 1, ART_DEPOSIT_INVENTORY = 2, ART_DEPOSIT_EQUIPMENT = 3,
            ART_SEARCH = 4, ART_PLACEHOLDERS = 5, ART_COUNT = 6;

    private static final int OUTLINE = 0x0e0c09;
    private static final int FACE = 0x4a3f30;
    private static final int HOVERED_FACE = 0x5c4f3c;
    private static final int SELECTED_FACE = 0x6e5e47;
    private static final int LIGHT_EDGE = 0x73654d;
    private static final int DARK_EDGE = 0x2a241b;
    private static final int TEXT = 0xff981f;
    private static final int SELECTED_TEXT = 0xffffff;
    private static final int ARROW = 0xffb000;
    private static final int ARROW_SHADOW = 0x0e0c09;
    private static final int GLASS_RIM = 0xb8b8b8, GLASS_LENS = 0x5f7f8f, HANDLE = 0x6b4a2b;
    private static final int LOCK_BODY = 0xd69a2d, LOCK_SHADE = 0x8a5a14, LOCK_SHACKLE = 0xa8a8a8;

    private BankButtons() {
    }

    /** What the row shows: the modes, the chosen quantity, and whether search and placeholders are on. */
    static final class State {
        boolean insert;
        boolean noted;
        int quantity;
        boolean searching;
        /** Whether the server keeps placeholders, which it says by sending the tab layout; else no placeholder button. */
        boolean placeholdersShown;
        boolean placeholders;
    }

    /**
     * True while the player's own bank is open: the bank in the game view and its inventory in the side panel.
     *
     * @param mainInterface the interface open in the game view
     * @param sideInterface the interface open over the side panel
     */
    static boolean shown(int mainInterface, int sideInterface) {
        return mainInterface == BANK_INTERFACE && sideInterface == BANK_INVENTORY_INTERFACE;
    }

    /**
     * True for a widget of the bank's own bottom row while the row is drawn in its place, so it is neither drawn nor
     * hovered.
     *
     * @param parent the interface the widget is a child of
     */
    static boolean hidesCacheWidget(int parent, int widget, int mainInterface, int sideInterface) {
        if (parent != BANK_INTERFACE || !shown(mainInterface, sideInterface)) return false;
        for (int id : CACHE_ROW) {
            if (id == widget) return true;
        }
        return false;
    }

    static boolean isQuantity(int button) {
        return button >= QUANTITY_ONE && button <= QUANTITY_ALL;
    }

    static boolean isIcon(int button) {
        return button >= SEARCH;
    }

    /**
     * Finds the button under a point relative to the bank interface's top left corner.
     *
     * @param placeholdersShown whether the placeholder button is there
     * @return the button, or -1
     */
    static int at(int x, int y, boolean placeholdersShown) {
        for (int button = 0; button < COUNT; button++) {
            if (button == PLACEHOLDERS && !placeholdersShown) continue;
            if (x >= LEFT[button] && x < LEFT[button] + WIDTH[button] && y >= top(button)
                    && y < top(button) + height(button)) return button;
        }
        return -1;
    }

    /** The left edge of a button, relative to the bank interface. */
    static int left(int button) {
        return LEFT[button];
    }

    static int top(int button) {
        return isIcon(button) ? ICON_TOP : TEXT_TOP;
    }

    static int width(int button) {
        return WIDTH[button];
    }

    static int height(int button) {
        return isIcon(button) ? ICON_SIZE : TEXT_HEIGHT;
    }

    /** The text a text button shows: the mode in use, or the quantity. */
    static String text(int button, State state) {
        if (button == REARRANGE) return state.insert ? "Insert" : "Swap";
        if (button == WITHDRAW_AS) return state.noted ? "Note" : "Item";
        return isQuantity(button) ? QUANTITY_LABELS[button - QUANTITY_ONE] : null;
    }

    /** Whether a button is drawn switched on: the chosen quantity, an open search, or placeholders kept. */
    static boolean lit(int button, State state) {
        if (isQuantity(button)) return state.quantity == button - QUANTITY_ONE;
        if (button == SEARCH) return state.searching;
        return button == PLACEHOLDERS && state.placeholders;
    }

    /**
     * Draws the row into the current {@link Drawable} target.
     *
     * @param originX      where the bank interface's left edge is in the target
     * @param originY      where the bank interface's top edge is in the target
     * @param hovered      the button under the mouse, or -1
     * @param font         the font of the labels and the text buttons
     * @param depositIcons the side tab icons of the two deposit buttons, for the 377 art
     * @param art          the newer art in {@link #ART_COUNT} order, or null for the 377 look
     */
    static void draw(int originX, int originY, State state, int hovered, JagFont font, IndexedSprite[] depositIcons,
                     RgbSprite[] art) {
        for (int label = 0; label < LABELS.length && font != null; label++) {
            int from = LABELLED[label][0], to = LABELLED[label][1];
            int centre = (LEFT[from] + LEFT[to] + WIDTH[to]) / 2;
            shadowed(font, LABELS[label], originX + centre, originY + LABEL_BASELINE, TEXT);
        }
        for (int button = 0; button < COUNT; button++) {
            if (button == PLACEHOLDERS && !state.placeholdersShown) continue;
            int x = originX + LEFT[button], y = originY + top(button);
            boolean lit = lit(button, state);
            if (!isIcon(button)) {
                box(x, y, WIDTH[button], TEXT_HEIGHT, lit ? SELECTED_FACE : button == hovered ? HOVERED_FACE : FACE);
                if (font != null) {
                    shadowed(font, text(button, state), x + WIDTH[button] / 2, y + 15, lit ? SELECTED_TEXT : TEXT);
                }
            } else if (art != null) {
                art[lit ? ART_BUTTON_ON : ART_BUTTON].method461(y, x, -488);
                if (button == hovered) {
                    Drawable.drawTransparentFullRect(x + 2, y + 2, ICON_SIZE - 4, ICON_SIZE - 4, 0xffffff, 40);
                }
                art[artIcon(button)].method461(y + ART_ICON_Y, x + ART_ICON_X, -488);
            } else {
                box(x, y, ICON_SIZE, ICON_SIZE, lit ? SELECTED_FACE : button == hovered ? HOVERED_FACE : FACE);
                drawIcon(button, x, y, state, depositIcons);
            }
        }
    }

    private static int artIcon(int button) {
        if (button == SEARCH) return ART_SEARCH;
        if (button == PLACEHOLDERS) return ART_PLACEHOLDERS;
        return button == DEPOSIT_INVENTORY ? ART_DEPOSIT_INVENTORY : ART_DEPOSIT_EQUIPMENT;
    }

    /** The 377 look of an icon button's icon. */
    private static void drawIcon(int button, int x, int y, State state, IndexedSprite[] depositIcons) {
        if (button == SEARCH) {
            drawMagnifier(x + 8, y + 7);
        } else if (button == PLACEHOLDERS) {
            drawPadlock(x + 11, y + 6, state.placeholders);
        } else {
            IndexedSprite icon = depositIcons == null ? null : depositIcons[button - DEPOSIT_INVENTORY];
            if (icon != null) {
                int boxWidth = Math.max(icon.width_1522, icon.width_1518 + icon.offsetX_1520);
                int boxHeight = Math.max(icon.height_1523, icon.height_1519 + icon.offsetY_1521);
                icon.drawSprite(x + (ICON_SIZE - boxWidth) / 2 - 2, y + (ICON_SIZE - boxHeight) / 2 - 2);
            }
            drawArrow(x + ICON_SIZE - 12, y + ICON_SIZE - 11);
        }
    }

    /** A magnifying glass: a round lens 14 pixels across with its handle to the bottom right. */
    private static void drawMagnifier(int left, int top) {
        int radius = 7, centreX = left + radius, centreY = top + radius;
        for (int dy = -radius; dy <= radius; dy++) {
            for (int dx = -radius; dx <= radius; dx++) {
                int distance = dx * dx + dy * dy;
                if (distance <= (radius - 2) * (radius - 2)) {
                    Drawable.drawFullRect(centreX + dx, centreY + dy, 1, 1, GLASS_LENS);
                } else if (distance <= radius * radius) {
                    Drawable.drawFullRect(centreX + dx, centreY + dy, 1, 1, GLASS_RIM);
                }
            }
        }
        // a highlight on the lens
        Drawable.drawFullRect(centreX - 3, centreY - 3, 2, 2, 0xd0e0e8);
        for (int step = 0; step < 7; step++) {
            Drawable.drawFullRect(centreX + 5 + step, centreY + 5 + step, 3, 3, HANDLE);
        }
    }

    /** A padlock, its shackle shut while placeholders are kept and open while they are not. */
    private static void drawPadlock(int left, int top, boolean locked) {
        int shackleTop = locked ? top : top - 3;
        int shackleLeft = left + 2;
        Drawable.drawHorizontalLine(LOCK_SHACKLE, shackleLeft + 2, shackleTop, 6);
        Drawable.drawHorizontalLine(LOCK_SHACKLE, shackleLeft + 1, shackleTop + 1, 8);
        Drawable.drawFullRect(shackleLeft, shackleTop + 2, 2, 9 - (shackleTop - top), LOCK_SHACKLE);
        // an open shackle's right leg stops short of the body
        int rightLength = locked ? 9 : 6;
        Drawable.drawFullRect(shackleLeft + 8, shackleTop + 2, 2, rightLength, LOCK_SHACKLE);
        int bodyTop = top + 10;
        Drawable.drawFullRect(left, bodyTop, 14, 12, LOCK_BODY);
        Drawable.drawRect(left, bodyTop, 14, 12, LOCK_SHADE);
        Drawable.drawFullRect(left + 6, bodyTop + 3, 2, 3, OUTLINE);
        Drawable.drawFullRect(left + 6, bodyTop + 6, 2, 3, OUTLINE);
    }

    /** A small downward arrow, which marks the icon as going into the bank. */
    private static void drawArrow(int left, int top) {
        for (int pass = 0; pass < 2; pass++) {
            int colour = pass == 0 ? ARROW_SHADOW : ARROW;
            int x = left + 1 - pass, y = top + 1 - pass;
            Drawable.drawFullRect(x + 2, y, 3, 4, colour);
            for (int row = 0; row < 3; row++) {
                Drawable.drawHorizontalLine(colour, x + row, y + 4 + row, 7 - 2 * row);
            }
        }
    }

    /** Text centred on a point, with the one pixel shadow the bank's own labels have. */
    private static void shadowed(JagFont font, String text, int centreX, int baseline, int colour) {
        int width = font.method472((byte) 35, text);
        font.drawString_474(text, 2245, centreX - width / 2 + 1, 0, baseline + 1);
        font.drawString_474(text, 2245, centreX - width / 2, colour, baseline);
    }

    /** A bevelled box lit from the top left, like the tab row's. */
    private static void box(int x, int y, int width, int height, int face) {
        Drawable.drawFullRect(x, y, width, height, face);
        Drawable.drawRect(x, y, width, height, OUTLINE);
        Drawable.drawHorizontalLine(LIGHT_EDGE, x + 1, y + 1, width - 2);
        Drawable.drawVerticalLine(LIGHT_EDGE, x + 1, y + 2, height - 3);
        Drawable.drawHorizontalLine(DARK_EDGE, x + 2, y + height - 2, width - 3);
        Drawable.drawVerticalLine(DARK_EDGE, x + width - 2, y + 2, height - 4);
    }
}
