import luna.ClientConfigurationFixture;

import java.io.RandomAccessFile;
import java.nio.file.Path;

/**
 * Checks the bank's remembered X amount and "All but 1" rows on the player's own bank and the inventory beside it,
 * the packets they send, the left click the bank's quantity buttons choose, and the poisoned hitpoints orb's Cure row,
 * which drinks the antipoison with the fewest doses.
 */
public final class BankAmountsTest {

    private static final int BANK = 5292, BANK_INVENTORY = 5063;
    private static final int BUTTON_OPCODE = 79, X_OPCODE = 158, FIRST_OPTION_OPCODE = 203, ARRANGE_OPCODE = 123;
    private static final int COINS = 995, LOBSTER = 379;
    private static final int ANTIPOISON_4 = 2446, SUPER_ANTIPOISON_1 = 185;

    private static final String[] WITHDRAW = {"Withdraw 1", "Withdraw 5", "Withdraw 10", "Withdraw All", "Withdraw X"};
    private static final String[] STORE = {"Store 1", "Store 5", "Store 10", "Store All", "Store X"};

    public static void main(String[] args) throws Exception {
        try (ClientConfigurationFixture configurationFixture = ClientConfigurationFixture.install()) {
            labels();
            JagInterface[] previous = JagInterface.interfaces;
            try {
                Path cache = InterfaceKeysTest.bootstrapCache();
                if (cache == null) {
                    System.out.println("BankAmountsTest: no data/bootstrap cache, skipped the menu checks");
                } else {
                    try (RandomAccessFile data = new RandomAccessFile(cache.resolve("main_file_cache.dat").toFile(), "r");
                         RandomAccessFile index = new RandomAccessFile(cache.resolve("main_file_cache.idx0").toFile(), "r")) {
                        ItemDefinition.unpack(new Archive(new FileStore(1, FileStore.MOST_BYTES, data, index).get(2)));
                    }
                    bankMenus();
                    cureRow();
                }
            } finally {
                JagInterface.interfaces = previous;
            }
            System.out.println("BankAmountsTest passed");
        }
    }

    private static void labels() {
        check("Withdraw 27".equals(BankAmounts.lastXOption(WITHDRAW, 27)), "the bank row names the last X amount");
        check("Store 27".equals(BankAmounts.lastXOption(STORE, 27)), "the inventory row stores it");
        check("Withdraw All but 1".equals(BankAmounts.allButOneOption(WITHDRAW)), "the bank offers All but 1");
        check("Store All but 1".equals(BankAmounts.allButOneOption(STORE)), "the inventory offers All but 1");
        for (int amount : new int[] {0, 1, 5, 10}) {
            check(BankAmounts.lastXOption(WITHDRAW, amount) == null, "no row for a last X of " + amount);
        }
        check(BankAmounts.offered(BankAmounts.BANK_ITEMS, BANK, BANK_INVENTORY)
                        && BankAmounts.offered(BankAmounts.BANK_INVENTORY_ITEMS, BANK, BANK_INVENTORY),
                "both sides of the player's own bank get the rows");
        check(!BankAmounts.offered(BankAmounts.BANK_ITEMS, BANK, -1),
                "an interface that reuses the bank layout without the inventory gets none");
        check(!BankAmounts.offered(BankAmounts.BANK_INVENTORY_ITEMS, 2156, BANK_INVENTORY),
                "the party room chest, which shows the same inventory, gets none");
        check(!BankAmounts.offered(client.INVENTORY_CONTAINER, BANK, BANK_INVENTORY), "the inventory tab gets none");

        check(BankAmounts.leftClickAction(0, 27) == BankAmounts.ONE_ACTION
                        && BankAmounts.leftClickAction(1, 27) == BankAmounts.FIVE_ACTION
                        && BankAmounts.leftClickAction(2, 27) == BankAmounts.TEN_ACTION
                        && BankAmounts.leftClickAction(4, 27) == BankAmounts.ALL_ACTION,
                "the 1, 5, 10 and All quantities take their own options");
        check(BankAmounts.leftClickAction(3, 27) == BankAmounts.LAST_X_ACTION
                        && BankAmounts.leftClickAction(3, 0) == BankAmounts.X_ACTION
                        && BankAmounts.leftClickAction(3, 5) == BankAmounts.FIVE_ACTION
                        && BankAmounts.leftClickAction(3, 10) == BankAmounts.TEN_ACTION,
                "X takes the last X row, the X option before any amount, and the 5 or 10 row for those amounts");
        check(BankAmounts.leftClickAction(9, 27) == BankAmounts.ONE_ACTION, "an unknown quantity takes 1");
    }

    /**
     * The rows read 1, 5, 10, last X, All, All but 1, X from the top, among the item's own options above Examine, and
     * each sends its virtual button and then the item's X option.
     */
    private static void bankMenus() throws Exception {
        client game = InterfaceKeysTest.newClient();
        game.layout = ClientLayout.create(false, client.REGULAR_WIDTH, client.REGULAR_HEIGHT, false);
        game.localVarps = new int[2000];
        JagInterface bank = InterfaceKeysTest.fakeInterface(BANK, 0);
        bank.width = 512;
        bank.height = 334;
        bank.anIntArray258 = new int[] {BankTabs.BANK_SCROLL};
        bank.anIntArray232 = new int[] {37};
        bank.anIntArray276 = new int[] {55};
        JagInterface scroll = InterfaceKeysTest.fakeInterface(BankTabs.BANK_SCROLL, 0);
        scroll.width = 427;
        scroll.height = 229;
        scroll.anIntArray258 = new int[] {BankAmounts.BANK_ITEMS};
        scroll.anIntArray232 = new int[] {38};
        scroll.anIntArray276 = new int[] {3};
        JagInterface bankItems = grid(BankAmounts.BANK_ITEMS, 8, 44, WITHDRAW);
        bankItems.itemIds[0] = COINS + 1;
        bankItems.itemAmounts[0] = 1_000;
        JagInterface side = InterfaceKeysTest.fakeInterface(BANK_INVENTORY, 0);
        side.width = 190;
        side.height = 261;
        side.anIntArray258 = new int[] {BankAmounts.BANK_INVENTORY_ITEMS};
        side.anIntArray232 = new int[] {16};
        side.anIntArray276 = new int[] {8};
        JagInterface carried = grid(BankAmounts.BANK_INVENTORY_ITEMS, 4, 7, STORE);
        carried.anInt263 = 10;
        carried.anInt244 = 4;
        carried.itemIds[1] = LOBSTER + 1;
        carried.itemAmounts[1] = 1;
        game.anInt1169 = BANK;
        game.anInt1089 = BANK_INVENTORY;

        java.awt.Point origin = game.layout.modalOrigin(bank.width, bank.height);
        int bankX = game.layout.viewport.x + origin.x + 37 + 38 + 16, bankY = game.layout.viewport.y + origin.y + 55 + 3 + 16;
        int sideX = game.layout.inventory.x + 16 + 32 + 10 + 16, sideY = game.layout.inventory.y + 8 + 16;
        String coins = " @lre@" + ItemDefinition.forId(COINS).name, lobster = " @lre@" + ItemDefinition.forId(LOBSTER).name;

        game.localVarps[BankAmounts.LAST_X_VARP] = 27;
        hover(game, bankX, bankY);
        checkMenu(game, coins, "Withdraw 1", "Withdraw 5", "Withdraw 10", "Withdraw 27", "Withdraw All",
                "Withdraw All but 1", "Withdraw X");
        click(game, "Withdraw All but 1" + coins, BankAmounts.ALL_BUT_ONE_BUTTON, 0, COINS, BankAmounts.BANK_ITEMS);
        hover(game, bankX, bankY);
        click(game, "Withdraw 27" + coins, BankAmounts.LAST_X_BUTTON, 0, COINS, BankAmounts.BANK_ITEMS);

        hover(game, sideX, sideY);
        checkMenu(game, lobster, "Store 1", "Store 5", "Store 10", "Store 27", "Store All", "Store All but 1", "Store X");
        click(game, "Store All but 1" + lobster, BankAmounts.ALL_BUT_ONE_BUTTON, 1, LOBSTER,
                BankAmounts.BANK_INVENTORY_ITEMS);

        game.localVarps[BankAmounts.LAST_X_VARP] = 0;
        hover(game, bankX, bankY);
        checkMenu(game, coins, "Withdraw 1", "Withdraw 5", "Withdraw 10", "Withdraw All", "Withdraw All but 1",
                "Withdraw X");

        // the quantity buttons put their option on top, the left click, and keep the others in order
        game.localVarps[BankButtons.QUANTITY_VARP] = 1;
        hover(game, bankX, bankY);
        checkMenu(game, coins, "Withdraw 5", "Withdraw 1", "Withdraw 10", "Withdraw All", "Withdraw All but 1",
                "Withdraw X");
        game.localVarps[BankButtons.QUANTITY_VARP] = 3;
        hover(game, bankX, bankY);
        checkMenu(game, coins, "Withdraw X", "Withdraw 1", "Withdraw 5", "Withdraw 10", "Withdraw All",
                "Withdraw All but 1");
        game.localVarps[BankAmounts.LAST_X_VARP] = 27;
        hover(game, bankX, bankY);
        checkMenu(game, coins, "Withdraw 27", "Withdraw 1", "Withdraw 5", "Withdraw 10", "Withdraw All",
                "Withdraw All but 1", "Withdraw X");
        click(game, "Withdraw 27" + coins, BankAmounts.LAST_X_BUTTON, 0, COINS, BankAmounts.BANK_ITEMS);
        game.localVarps[BankButtons.QUANTITY_VARP] = 4;
        hover(game, sideX, sideY);
        checkMenu(game, lobster, "Store All", "Store 1", "Store 5", "Store 10", "Store 27", "Store All but 1",
                "Store X");
        game.anInt1089 = -1;
        hover(game, bankX, bankY);
        checkMenu(game, coins, WITHDRAW);
        game.anInt1089 = BANK_INVENTORY;
        game.localVarps[BankButtons.QUANTITY_VARP] = 0;
        game.localVarps[BankAmounts.LAST_X_VARP] = 0;

        game.localVarps[BankAmounts.LAST_X_VARP] = 27;
        game.anInt1089 = -1;
        hover(game, bankX, bankY);
        checkMenu(game, coins, WITHDRAW);

        game.anInt1089 = BANK_INVENTORY;
        game.localVarps[BankAmounts.LAST_X_VARP] = 0;
        placeholderRows(game, bankItems, bankX, bankY, coins);
    }

    /**
     * With a server that keeps placeholders and fillers, a bank item keeps only its own options, since the padlock
     * button is the placeholder switch; a bank filler offers only "Clear", which releases its slot through an arrange
     * message, and its menu reads no item definition.
     */
    private static void placeholderRows(client game, JagInterface bankItems, int bankX, int bankY, String coins) {
        game.bankTabs.readLayout(0, 0);
        // the item grid moves down below the tab row once the server sends a layout
        int y = bankY + BankTabs.ROW_HEIGHT;
        hover(game, bankX, y);
        checkMenu(game, coins, "Withdraw 1", "Withdraw 5", "Withdraw 10", "Withdraw All", "Withdraw All but 1",
                "Withdraw X");

        bankItems.itemIds[1] = BankTabs.FILLER;
        bankItems.itemAmounts[1] = 0;
        hover(game, bankX + 32, y);
        check(game.anInt1183 == 2 && game.rightClickOptions[1].equals("Clear @lre@Bank filler"),
                "a bank filler offers only Clear: " + rows(game));
        int position = game.outBuffer.position;
        game.sendOutgoingPackets(1, 8);
        byte[] sent = game.outBuffer.buffer;
        check((sent[position] & 0xff) == ARRANGE_OPCODE
                        && leShortAdded(sent, position + 1) == BankTabs.TAB_TARGET + BankTabs.RELEASE_TARGET,
                "Clear sends the release arrange for the filler's slot");

        hover(game, bankX + 32, y);
        // the bank changes under the open menu: the slot now holds a placeholder of coins
        bankItems.itemIds[1] = COINS + 1;
        position = game.outBuffer.position;
        game.sendOutgoingPackets(1, 8);
        check(game.outBuffer.position == position, "Clear on a slot that no longer holds the filler sends nothing");
        bankItems.itemIds[1] = 0;
        game.bankTabs.reset();
    }

    /**
     * The hitpoints orb offers Cure only while the player is poisoned and carries an antipoison, and Cure drinks the
     * one with the fewest doses through the inventory's first option.
     */
    private static void cureRow() throws Exception {
        client game = InterfaceKeysTest.newClient();
        game.layout = ClientLayout.create(false, client.REGULAR_WIDTH, client.REGULAR_HEIGHT, true);
        game.localVarps = new int[2000];
        JagInterface inventory = grid(client.INVENTORY_CONTAINER, 4, 7, null);
        inventory.itemIds[2] = ANTIPOISON_4 + 1;
        inventory.itemIds[5] = SUPER_ANTIPOISON_1 + 1;
        int orbX = game.layout.minimap.x + StatusOrbs.centreX(StatusOrbs.HITPOINTS, game.layout.spaciousOrbs);
        int orbY = game.layout.minimap.y + StatusOrbs.centreY(StatusOrbs.HITPOINTS, game.layout.spaciousOrbs);
        check(game.layout.statusOrbOver(orbX, orbY) == StatusOrbs.HITPOINTS, "the point is over the hitpoints orb");

        hover(game, orbX, orbY);
        check(game.anInt1183 == 1, "the hitpoints orb offers nothing while the player is not poisoned");

        game.localVarps[client.POISON_VARP] = 1;
        hover(game, orbX, orbY);
        check(game.anInt1183 == 2 && game.rightClickOptions[1].equals("Cure"), "a poisoned player can cure from the orb");
        int position = game.outBuffer.position;
        game.sendOutgoingPackets(1, 8);
        byte[] sent = game.outBuffer.buffer;
        // item clicks now and then send the client's two byte packet 126 first
        if ((sent[position] & 0xff) == 126) position += 2;
        check(game.outBuffer.position == position + 7 && (sent[position] & 0xff) == FIRST_OPTION_OPCODE
                        && shortAdded(sent, position + 1) == client.INVENTORY_CONTAINER
                        && leShort(sent, position + 3) == 5 && leShort(sent, position + 5) == SUPER_ANTIPOISON_1,
                "Cure drinks the one dose super antipoison in slot 5, not the full antipoison");

        inventory.itemIds[2] = inventory.itemIds[5] = 0;
        hover(game, orbX, orbY);
        check(game.anInt1183 == 1, "without an antipoison the orb offers nothing");
    }

    private static JagInterface grid(int id, int width, int height, String[] options) {
        JagInterface grid = InterfaceKeysTest.fakeInterface(id, 2);
        grid.width = width;
        grid.height = height;
        grid.itemIds = new int[width * height];
        grid.itemAmounts = new int[width * height];
        grid.anIntArray221 = new int[20];
        grid.anIntArray213 = new int[20];
        grid.options = options;
        return grid;
    }

    private static void hover(client game, int x, int y) {
        game.mouseX = x;
        game.mouseY = y;
        game.generateContextOptions(-521);
    }

    /** Checks the menu from the top, the item's options first, then Examine, then Cancel. */
    private static void checkMenu(client game, String item, String... options) {
        check(game.anInt1183 == options.length + 2, "the menu has " + (options.length + 2) + " rows: " + rows(game));
        for (int row = 0; row < options.length; row++) {
            String expected = options[row] + item;
            check(game.rightClickOptions[game.anInt1183 - 1 - row].equals(expected),
                    "row " + row + " from the top is " + expected + ": " + rows(game));
        }
        check(game.rightClickOptions[1].startsWith("Examine") && game.rightClickOptions[0].equals("Cancel"),
                "Examine and Cancel stay at the bottom: " + rows(game));
    }

    /** Picks a row and checks it sends its virtual button and then the X option for the item. */
    private static void click(client game, String option, int button, int slot, int item, int container) {
        int row = -1;
        for (int i = 0; i < game.anInt1183; i++) if (game.rightClickOptions[i].equals(option)) row = i;
        check(row != -1, "the menu offers " + option + ": " + rows(game));
        int position = game.outBuffer.position;
        game.sendOutgoingPackets(row, 8);
        byte[] sent = game.outBuffer.buffer;
        check(game.outBuffer.position == position + 10, option + " sends two packets");
        check((sent[position] & 0xff) == BUTTON_OPCODE && InterfaceKeysTest.sentShort(game, position) == button,
                option + " clicks button " + button);
        int x = position + 3;
        check((sent[x] & 0xff) == X_OPCODE && leShortAdded(sent, x + 1) == slot && leShortAdded(sent, x + 3) == item
                        && leShort(sent, x + 5) == container,
                option + " then clicks X on " + item + " in slot " + slot + " of " + container);
    }

    private static int leShortAdded(byte[] buffer, int position) {
        return (buffer[position + 1] & 0xff) << 8 | (buffer[position] - 128) & 0xff;
    }

    private static int leShort(byte[] buffer, int position) {
        return (buffer[position + 1] & 0xff) << 8 | buffer[position] & 0xff;
    }

    private static int shortAdded(byte[] buffer, int position) {
        return (buffer[position] & 0xff) << 8 | (buffer[position + 1] - 128) & 0xff;
    }

    private static String rows(client game) {
        StringBuilder rows = new StringBuilder();
        for (int row = game.anInt1183 - 1; row >= 0; row--) rows.append('[').append(game.rightClickOptions[row]).append(']');
        return rows.toString();
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
