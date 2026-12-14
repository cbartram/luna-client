/**
 * The "Deposit inventory" and "Deposit worn items" buttons of the newer game, drawn by the client on the 377 bank,
 * whose interface has no widgets for them. They sit in the free space of the bank's bottom row, between the rearrange
 * mode and withdraw mode buttons, and each clicks a virtual button that only the server knows.
 * <p>
 * Positions are relative to the top left corner of the bank interface, so both layouts and every interface scale place
 * them the way they place the bank's own widgets. Everything is drawn through {@link Drawable}, which scales with the
 * interface.
 */
final class BankButtons {

    static final int BANK_INTERFACE = 5292;
    /** The inventory shown beside the player's own bank. Interfaces that reuse the bank layout show none. */
    static final int BANK_INVENTORY_INTERFACE = 5063;

    static final int DEPOSIT_INVENTORY = 0, DEPOSIT_EQUIPMENT = 1;
    static final int COUNT = 2;

    /** The menu option of each button. */
    static final String[] OPTIONS = {"Deposit inventory", "Deposit worn items"};
    /** The server's virtual button behind each button, which no cache interface uses. */
    static final int[] SERVER_BUTTONS = {20020, 20021};
    /** The side tab whose icon each button shows: the inventory and the worn equipment. */
    static final int[] TAB_ICONS = {3, 4};

    /**
     * The free space of the bottom row runs between the drawn edges of the Insert button (column 218) and the Item
     * button (column 293). Those buttons end at row 318, just above the bank's bottom border, and so do these.
     */
    static final int SIZE = 30;
    private static final int[] LEFT = {224, 258};
    private static final int TOP = 289;

    private static final int OUTLINE = 0x0e0c09;
    private static final int FACE = 0x4a3f30;
    private static final int HOVERED_FACE = 0x5c4f3c;
    private static final int LIGHT_EDGE = 0x73654d;
    private static final int DARK_EDGE = 0x2a241b;
    private static final int ARROW = 0xffb000;
    private static final int ARROW_SHADOW = 0x0e0c09;

    private BankButtons() {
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
     * Finds the button under a point relative to the bank interface's top left corner.
     *
     * @return the button, or -1
     */
    static int at(int x, int y) {
        if (y < TOP || y >= TOP + SIZE) return -1;
        for (int button = 0; button < COUNT; button++) {
            if (x >= LEFT[button] && x < LEFT[button] + SIZE) return button;
        }
        return -1;
    }

    /** The left edge of a button, relative to the bank interface. */
    static int left(int button) {
        return LEFT[button];
    }

    static int top() {
        return TOP;
    }

    /**
     * Draws both buttons into the current {@link Drawable} target.
     *
     * @param originX where the bank interface's left edge is in the target
     * @param originY where the bank interface's top edge is in the target
     * @param hovered the button under the mouse, or -1
     * @param icons   the icon of each button, null to draw none
     */
    static void draw(int originX, int originY, int hovered, IndexedSprite[] icons) {
        for (int button = 0; button < COUNT; button++) {
            int x = originX + LEFT[button], y = originY + TOP;
            Drawable.drawFullRect(x, y, SIZE, SIZE, button == hovered ? HOVERED_FACE : FACE);
            Drawable.drawRect(x, y, SIZE, SIZE, OUTLINE);
            // light from the top left gives the face a bevel
            Drawable.drawHorizontalLine(LIGHT_EDGE, x + 1, y + 1, SIZE - 2);
            Drawable.drawVerticalLine(LIGHT_EDGE, x + 1, y + 2, SIZE - 3);
            Drawable.drawHorizontalLine(DARK_EDGE, x + 2, y + SIZE - 2, SIZE - 3);
            Drawable.drawVerticalLine(DARK_EDGE, x + SIZE - 2, y + 2, SIZE - 4);
            IndexedSprite icon = icons == null ? null : icons[button];
            if (icon != null) {
                int boxWidth = Math.max(icon.width_1522, icon.width_1518 + icon.offsetX_1520);
                int boxHeight = Math.max(icon.height_1523, icon.height_1519 + icon.offsetY_1521);
                icon.drawSprite(x + (SIZE - boxWidth) / 2 - 2, y + (SIZE - boxHeight) / 2 - 2);
            }
            drawArrow(x + SIZE - 11, y + SIZE - 10);
        }
    }

    /** A small downward arrow in the bottom right corner, which marks the icon as going into the bank. */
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
}
