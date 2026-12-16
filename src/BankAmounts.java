/**
 * The bank's remembered X amount and "All but 1" rows of the newer game, which the client adds to the menus of the
 * player's own bank and of the inventory beside it.
 * <p>
 * The 377 cache gives each item "1", "5", "10", "All" and "X" options. The client adds "Withdraw &lt;n&gt;" (or
 * "Store &lt;n&gt;") for the amount last entered for X, which the server sends in {@link #LAST_X_VARP}, and "All but 1".
 * Either row clicks a virtual button that only the server knows, then the item's ordinary X option, which takes the
 * amount the button picked instead of asking. Top to bottom the rows read 1, 5, 10, &lt;n&gt;, All, All but 1, X.
 */
final class BankAmounts {

    /** The amount the player last entered for X, kept by the server. Unused by the 377 cache. */
    static final int LAST_X_VARP = 724;
    /** Menu actions of the two rows. */
    static final int LAST_X_ACTION = 10042, ALL_BUT_ONE_ACTION = 10043;
    /** The server's virtual buttons behind the two rows, which no cache interface uses. */
    static final int LAST_X_BUTTON = 20010, ALL_BUT_ONE_BUTTON = 20011;
    /** The menu action of an item's fifth option, X, which the rows click after their button. */
    static final int X_ACTION = 894;
    /** The menu actions of an item's own options: 1, 5, 10, All and X. */
    static final int ONE_ACTION = 9, FIVE_ACTION = 225, TEN_ACTION = 444, ALL_ACTION = 564;
    /** The bank's item grid and the inventory shown beside the bank. */
    static final int BANK_ITEMS = 5382, BANK_INVENTORY_ITEMS = 5064;

    private BankAmounts() {
    }

    /** True for the menu actions of the two rows. */
    static boolean isAction(int action) {
        return action == LAST_X_ACTION || action == ALL_BUT_ONE_ACTION;
    }

    /** The virtual button a row's action clicks before the X option. */
    static int serverButton(int action) {
        return action == LAST_X_ACTION ? LAST_X_BUTTON : ALL_BUT_ONE_BUTTON;
    }

    /**
     * True when a container's items get the rows: the bank's items and the inventory beside them, while the player's
     * own bank is open. Interfaces that reuse the bank layout show no inventory, see {@link BankButtons#shown}.
     */
    static boolean offered(int container, int mainInterface, int sideInterface) {
        return (container == BANK_ITEMS || container == BANK_INVENTORY_ITEMS)
                && BankButtons.shown(mainInterface, sideInterface);
    }

    /**
     * The "&lt;n&gt;" row for the amount last entered for X, or null when there is none or another row already moves that
     * many.
     *
     * @param options the container's five options from the cache, such as "Withdraw 1" to "Withdraw X"
     */
    static String lastXOption(String[] options, int lastX) {
        if (lastX <= 0 || lastX == 1 || lastX == 5 || lastX == 10) return null;
        return verb(options) + " " + lastX;
    }

    /** The "All but 1" row. */
    static String allButOneOption(String[] options) {
        return verb(options) + " All but 1";
    }

    /**
     * The menu action of the row a left click on a bank item takes, from the quantity chosen with the bank's quantity
     * buttons ({@link BankButtons#QUANTITY_VARP}: 1, 5, 10, X, All). X takes the "&lt;n&gt;" row of the amount last
     * entered, the plain 1, 5 or 10 row when that is the amount (no "&lt;n&gt;" row is offered then), or the X row, which
     * asks, when no amount was entered yet.
     */
    static int leftClickAction(int quantity, int lastX) {
        switch (quantity) {
            case 1:
                return FIVE_ACTION;
            case 2:
                return TEN_ACTION;
            case 3:
                if (lastX <= 0) return X_ACTION;
                if (lastX == 1) return ONE_ACTION;
                if (lastX == 5) return FIVE_ACTION;
                return lastX == 10 ? TEN_ACTION : LAST_X_ACTION;
            case 4:
                return ALL_ACTION;
            default:
                return ONE_ACTION;
        }
    }

    /** The word the container's own options start with: "Withdraw" in the bank, "Store" beside it. */
    private static String verb(String[] options) {
        for (String option : options) {
            if (option == null) continue;
            int space = option.lastIndexOf(' ');
            return space > 0 ? option.substring(0, space) : option;
        }
        return "";
    }
}
