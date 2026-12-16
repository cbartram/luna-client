import luna.ClientConfigurationFixture;

import java.io.ByteArrayOutputStream;
import java.lang.reflect.Field;
import java.util.Arrays;

/**
 * Checks the bank tab row: the layout the server sends, a tab shown by picking its slots out of the bank and every slot
 * translated back, the main tab showing only the items in no tab, search results shown the same way, the item grid
 * moving for the tab and bottom rows, the row's hit tests, and its drawing.
 */
public final class BankTabsTest {
    private static final int BANK = BankButtons.BANK_INTERFACE;
    private static final int TITLE = 5383;
    private static final int[] IDS = {101, 201, 301, 401, 501};

    public static void main(String[] args) throws Exception {
        try (ClientConfigurationFixture configurationFixture = ClientConfigurationFixture.install()) {
            JagInterface[] previous = JagInterface.interfaces;
            try {
                layout();
                tabViews();
                searchViews();
                searchTitle();
                gridMovesForTheTabRow();
                rowHitTests();
                placeholders();
                layoutPacket();
                bankUpdateWhileATabIsShown();
                drawing();
            } finally {
                JagInterface.interfaces = previous;
            }
            System.out.println("BankTabsTest passed");
        }
    }

    /** Tab sizes, the placeholder setting and the tab the server shows arrive as the container's amounts. */
    private static void layout() {
        BankTabs tabs = withTabs(2, 1);
        check(tabs.supported() && tabs.tabCount() == 2 && tabs.tabStart(2) == 2 && tabs.tabSize(2) == 1,
                "the layout gives two tabs");
        check(!tabs.placeholdersEnabled(), "placeholders start off");
        tabs.readLayout(BankTabs.MAX_TABS, 1);
        check(tabs.placeholdersEnabled(), "slot 9 turns placeholders on");
        tabs.readLayout(BankTabs.MAX_TABS + 1, 2);
        check(tabs.selected() == 2, "slot 10 shows the tab the server puts new items in");
        tabs.readLayout(BankTabs.MAX_TABS + 1, 7);
        check(tabs.selected() == 0, "a tab that does not exist shows every slot");
        tabs.select(2);
        tabs.readLayout(1, 0);
        check(tabs.tabCount() == 1 && tabs.selected() == 0, "a tab that closes is no longer shown");
        tabs.reset();
        check(!tabs.supported() && tabs.tabCount() == 0, "a new session forgets the layout");
        check(new BankTabs().rowLength() == 2 && withTabs(1, 1, 1, 1, 1, 1, 1, 1, 1).rowLength() == 10,
                "the row has the main tab, each tab, and a new tab slot while there is room");
    }

    /** A tab shows only its slots, from the top, and every grid slot is sent as the bank slot behind it. */
    private static void tabViews() {
        JagInterface[] bank = installBank();
        JagInterface grid = bank[2];
        int[] real = grid.itemIds;
        BankTabs tabs = withTabs(2, 1);
        tabs.prepare(true, bank[0]);
        check(grid.itemIds != real && grid.itemIds[0] == IDS[3] && grid.itemIds[1] == IDS[4] && grid.itemIds[2] == 0,
                "the main tab shows only the items after the tabs, which are in no tab");
        check(tabs.realSlot(BankTabs.BANK_ITEMS, 0) == 3 && tabs.realSlot(BankTabs.BANK_ITEMS, 1) == 4
                        && tabs.realSlot(BankTabs.BANK_ITEMS, 2) == 5,
                "its grid slots stand for the bank slots after the tabs, empty ones too");

        tabs.select(2);
        tabs.prepare(true, bank[0]);
        check(grid.itemIds[0] == IDS[2] && grid.itemIds[1] == 0 && grid.itemAmounts[0] == 3,
                "tab 2 shows its one slot first");
        check(tabs.realSlot(BankTabs.BANK_ITEMS, 0) == 2 && tabs.realSlot(BankTabs.BANK_ITEMS, 1) == -1,
                "its grid slot stands for bank slot 2, and the slots after it for none");
        check(tabs.realSlot(5064, 1) == 1, "other widgets keep their slots");

        tabs.select(1);
        tabs.prepare(true, bank[0]);
        check(grid.itemIds[0] == IDS[0] && grid.itemIds[1] == IDS[1] && grid.itemIds[2] == 0
                        && tabs.realSlot(BankTabs.BANK_ITEMS, 1) == 1,
                "tab 1 shows its two slots");

        tabs.select(2);
        tabs.prepare(true, bank[0]);
        tabs.restoreView();
        check(grid.itemIds == real, "restoring puts the bank's own slots back");
        check(tabs.realSlot(BankTabs.BANK_ITEMS, 0) == 2,
                "a click built for the tab still goes to its bank slot after a bank update restored the arrays");
        tabs.prepare(true, bank[0]);
        check(grid.itemIds != real, "the next frame shows the tab again");

        check(tabs.dropSlot(BankTabs.BANK_ITEMS, 0) == 2 && tabs.dropSlot(BankTabs.BANK_ITEMS, 1) == -1,
                "a drop goes to the tab's bank slot, and not past the tab's end");
        tabs.select(0);
        tabs.prepare(true, bank[0]);
        check(tabs.dropSlot(BankTabs.BANK_ITEMS, 1) == 4 && tabs.dropSlot(BankTabs.BANK_ITEMS, 2) == -1,
                "the main tab takes drops on items but not on empty slots, which the server keeps none of");
        check(tabs.dropSlot(5064, 7) == 7, "other widgets take any drop");

        tabs.prepare(false, null);
        check(grid.itemIds == real, "closing the bank puts the bank's own slots back");
        BankTabs untabbed = withTabs();
        untabbed.prepare(true, bank[0]);
        check(grid.itemIds == real && untabbed.realSlot(BankTabs.BANK_ITEMS, 4) == 4,
                "with no tabs the main tab is the whole bank and translates nothing");
        untabbed.prepare(false, null);
        tabs.select(2);
        tabs.prepare(true, bank[0]);
        check(tabs.selected() == 0 && grid.itemIds[0] == IDS[3], "the bank opens on the main tab");
    }

    /**
     * A search shows the matching slots of every tab, from the top, translated back like a tab; nothing is dragged
     * between results, and the text is matched without regard to case. A server without tabs still gets searches.
     */
    private static void searchViews() {
        JagInterface[] bank = installBank();
        JagInterface grid = bank[2];
        int[] real = grid.itemIds;
        BankSearch search = search();
        BankTabs tabs = withTabs(2, 1);
        tabs.prepare(true, bank[0], search);
        tabs.select(2);
        search.start();
        search.follow(true, "");
        tabs.prepare(true, bank[0], search);
        check(search.active() && !search.filtering() && grid.itemIds[0] == IDS[2],
                "an empty search leaves the tab shown");

        search.follow(true, "LOB");
        tabs.prepare(true, bank[0], search);
        check(search.filtering() && grid.itemIds[0] == IDS[0] && grid.itemIds[1] == IDS[1] && grid.itemIds[2] == IDS[3]
                        && grid.itemIds[3] == 0,
                "the search shows every lobster item, from both tabs and the main tab");
        check(grid.itemAmounts[2] == 4 && tabs.realSlot(BankTabs.BANK_ITEMS, 2) == 3
                        && tabs.realSlot(BankTabs.BANK_ITEMS, 3) == -1,
                "each result is sent as its bank slot");
        check(tabs.dropSlot(BankTabs.BANK_ITEMS, 0) == -1 && tabs.dropSlot(BankTabs.BANK_ITEMS, 1) == -1,
                "nothing is dropped between results, which sit apart in the bank");

        search.follow(true, "lobster pot");
        tabs.prepare(true, bank[0], search);
        check(grid.itemIds[0] == IDS[3] && grid.itemIds[1] == 0, "more text narrows the results");
        search.follow(false, "lobster pot");
        tabs.prepare(true, bank[0], search);
        check(!search.typing() && search.filtering() && grid.itemIds[0] == IDS[3],
                "a prompt another one replaced keeps its results");
        search.clear();
        tabs.prepare(true, bank[0], search);
        check(grid.itemIds[0] == IDS[2] && tabs.realSlot(BankTabs.BANK_ITEMS, 0) == 2,
                "ending the search shows the tab again");

        tabs.prepare(false, null, search);
        search.start();
        search.follow(true, "tuna");
        BankTabs plain = new BankTabs();
        plain.prepare(true, bank[0], search);
        check(grid.itemIds[0] == IDS[4] && plain.realSlot(BankTabs.BANK_ITEMS, 0) == 4,
                "a server that sends no tabs still gets searches");
        search.finishTyping("   ");
        plain.prepare(true, bank[0], search);
        check(!search.active() && grid.itemIds == real, "Enter on an empty search ends it");
        plain.prepare(false, null, search);
    }

    /** The bank title reads "Showing items: ..." while a search filters the bank, then the bank's own title again. */
    private static void searchTitle() {
        installBank();
        JagInterface title = JagInterface.interfaces[TITLE];
        title.aString230 = "The Bank of RuneScape";
        BankSearch search = search();
        search.start();
        search.follow(true, "lob");
        search.showTitle(title);
        check("Showing items: lob".equals(title.aString230) && search.titleChanged(), "the title shows the search");
        search.follow(true, "lobster");
        search.showTitle(title);
        check("Showing items: lobster".equals(title.aString230), "and follows the text");
        search.follow(true, "%1 lob");
        search.showTitle(title);
        check("Showing items: 1 lob".equals(title.aString230), "a typed % never reaches the title's script values");
        search.clear();
        search.showTitle(title);
        check("The Bank of RuneScape".equals(title.aString230) && !search.titleChanged(), "then puts the title back");
    }

    /** A search whose items are named by id, as the bank grid's five items need. */
    private static BankSearch search() {
        java.util.Map<Integer, String> names = java.util.Map.of(IDS[0] - 1, "Lobster", IDS[1] - 1, "Raw lobster",
                IDS[2] - 1, "Coins", IDS[3] - 1, "Lobster pot", IDS[4] - 1, "Tuna");
        return new BankSearch(names::get);
    }

    /**
     * The scroll layer ends above the bottom row while the bank is shown, and moves down by the tab row's height and
     * gets as much shorter while the tab row is shown.
     */
    private static void gridMovesForTheTabRow() {
        JagInterface[] bank = installBank();
        JagInterface scroll = bank[1];
        BankTabs tabs = new BankTabs();
        tabs.prepare(true, bank[0]);
        check(bank[0].anIntArray276[1] == 55 && scroll.height == 229 - BankTabs.BOTTOM_ROW_ROOM,
                "a server without tabs only gets room for the bottom row");
        tabs.readLayout(0, 1);
        tabs.prepare(true, bank[0]);
        check(bank[0].anIntArray276[1] == 55 + BankTabs.ROW_HEIGHT
                        && scroll.height == 229 - BankTabs.ROW_HEIGHT - BankTabs.BOTTOM_ROW_ROOM,
                "a layout that arrives while the bank is open makes room for the tab row");
        tabs.prepare(false, null);

        tabs = withTabs(1);
        tabs.prepare(true, bank[0]);
        tabs.prepare(true, bank[0]);
        check(bank[0].anIntArray276[1] == 55 + BankTabs.ROW_HEIGHT
                        && scroll.height == 229 - BankTabs.ROW_HEIGHT - BankTabs.BOTTOM_ROW_ROOM,
                "the grid sits below the tab row, once");
        check(bank[0].anIntArray276[0] == 30, "the title stays where it is");
        tabs.prepare(false, null);
        check(bank[0].anIntArray276[1] == 55 && scroll.height == 229, "closing the bank puts the grid back");
    }

    private static void rowHitTests() {
        JagInterface[] bank = installBank();
        BankTabs tabs = withTabs(2, 1);
        check(tabs.placeAt(45, 60) == -1, "nothing is hit before the row is shown");
        tabs.prepare(true, bank[0]);
        check(tabs.placeAt(45, 60) == 0 && tabs.target(0) == 0, "the first place is the main tab");
        check(tabs.placeAt(40 + 38 + 5, 60) == 1 && tabs.target(1) == 1, "the second is tab 1");
        check(tabs.placeAt(40 + 3 * 38 + 5, 88) == 3 && tabs.target(3) == BankTabs.NEW_TAB,
                "the last place is the new tab slot");
        check(tabs.placeAt(40 + 4 * 38 + 5, 60) == -1, "nothing is past the row");
        check(tabs.placeAt(40 + 37, 60) == -1, "the gap between two tabs is no tab");
        check(tabs.placeAt(45, 50) == -1 && tabs.placeAt(45, 92) == -1, "the row is 34 pixels tall");
        check("View all items".equals(tabs.viewOption(0)) && "View tab 2".equals(tabs.viewOption(2))
                        && tabs.viewOption(3) == null,
                "the main tab and tabs have view options, the new tab slot none");

        BankTabs full = withTabs(1, 1, 1, 1, 1, 1, 1, 1, 1);
        full.prepare(true, bank[0]);
        check(full.target(9) == 9 && full.placeAt(40 + 10 * 38 + 5, 60) == -1, "nine tabs leave no new tab slot");
    }

    private static void placeholders() {
        JagInterface[] bank = installBank();
        JagInterface grid = bank[2];
        grid.itemAmounts[3] = 0;
        check(BankTabs.isPlaceholder(grid, 3) && !BankTabs.isPlaceholder(grid, 2) && !BankTabs.isPlaceholder(grid, 9),
                "an item with no amount is a placeholder, an empty slot is not");
        JagInterface inventory = new JagInterface();
        inventory.id = 5064;
        inventory.itemIds = new int[] {IDS[0]};
        inventory.itemAmounts = new int[] {0};
        check(!BankTabs.isPlaceholder(inventory, 0), "only the bank has placeholders");
    }

    /** The layout container is read from its packet, never looked up as an interface. */
    private static void layoutPacket() throws Exception {
        client game = newClient();
        int[] amounts = {3, 2, 0, 0, 0, 0, 0, 0, 0, 1, 2};
        ByteArrayOutputStream payload = new ByteArrayOutputStream();
        putShort(payload, BankTabs.LAYOUT_WIDGET);
        for (int slot = 0; slot < amounts.length; slot++) {
            payload.write(slot);
            putShort(payload, 0);
            payload.write(amounts[slot]);
        }
        receive(game, 134, payload.toByteArray());
        check(game.bankTabs.supported() && game.bankTabs.tabCount() == 2 && game.bankTabs.tabSize(1) == 3
                        && game.bankTabs.placeholdersEnabled() && game.bankTabs.selected() == 2,
                "the layout packet sets the tabs, the placeholder setting and the shown tab");
    }

    /** A bank update while a tab is shown changes the bank's own slots, and the tab shows them next frame. */
    private static void bankUpdateWhileATabIsShown() throws Exception {
        JagInterface[] bank = installBank();
        JagInterface grid = bank[2];
        client game = newClient();
        int[] real = grid.itemIds;
        game.bankTabs.readLayout(0, 2);
        game.bankTabs.readLayout(1, 1);
        game.bankTabs.prepare(true, bank[0]);
        game.bankTabs.select(2);
        game.bankTabs.prepare(true, bank[0]);
        check(grid.itemIds != real, "tab 2 is shown");

        ByteArrayOutputStream payload = new ByteArrayOutputStream();
        putShort(payload, BankTabs.BANK_ITEMS);
        payload.write(2);
        putShort(payload, 999 + 1);
        payload.write(0);
        receive(game, 134, payload.toByteArray());
        check(grid.itemIds == real && real[2] == 1000 && real[0] == IDS[0], "the update lands in the bank's own slots");
        game.bankTabs.prepare(true, bank[0]);
        check(grid.itemIds[0] == 1000 && grid.itemAmounts[0] == 0 && BankTabs.isPlaceholder(grid, 0),
                "the tab shows the updated slot, here a placeholder");
    }

    /** The row draws where it is hit tested, and no tab is drawn as the shown one while a search filters the bank. */
    private static void drawing() {
        JagInterface[] bank = installBank();
        // no item definitions are loaded, so tab 1 gets no icon
        bank[2].itemIds[0] = 0;
        BankTabs tabs = withTabs(1);
        tabs.prepare(true, bank[0]);
        int[] pixels = new int[512 * 334];
        Drawable.putPixels(512, 334, pixels);
        tabs.draw(0, 0, 1, false, null);
        int mainFace = pixels[70 * 512 + 40 + 10];
        int hovered = pixels[70 * 512 + 40 + 38 + 20];
        check(mainFace == 0x6e5e47, "the shown tab is drawn lighter: " + Integer.toHexString(mainFace));
        check(hovered == 0x5c4f3c, "the hovered tab is drawn highlighted: " + Integer.toHexString(hovered));
        check(pixels[70 * 512 + 40 + 3 * 38 + 10] == 0, "nothing is drawn past the new tab slot");
        check(pixels[50 * 512 + 50] == 0 && pixels[95 * 512 + 50] == 0, "nothing is drawn above or below the row");
        tabs.draw(0, 0, -1, true, null);
        check(pixels[70 * 512 + 40 + 10] == 0x4a3f30, "a search draws the main tab as not shown");
    }

    private static BankTabs withTabs(int... sizes) {
        BankTabs tabs = new BankTabs();
        for (int slot = 0; slot <= BankTabs.MAX_TABS + 1; slot++) {
            tabs.readLayout(slot, slot < sizes.length ? sizes[slot] : 0);
        }
        return tabs;
    }

    /**
     * Builds the bank as the cache lays it out: the title, and the scroll layer at (37, 55) holding the 8 by 44 item
     * grid, with five items.
     *
     * @return the bank, the scroll layer and the item grid
     */
    private static JagInterface[] installBank() {
        JagInterface.interfaces = new JagInterface[20050];
        JagInterface bank = new JagInterface();
        bank.id = BANK;
        bank.type = 0;
        bank.width = 512;
        bank.height = 334;
        bank.anIntArray258 = new int[] {TITLE, BankTabs.BANK_SCROLL};
        bank.anIntArray232 = new int[] {181, 37};
        bank.anIntArray276 = new int[] {30, 55};
        JagInterface scroll = new JagInterface();
        scroll.id = BankTabs.BANK_SCROLL;
        scroll.type = 0;
        scroll.width = 427;
        scroll.height = 229;
        scroll.anInt285 = 1500;
        scroll.anIntArray258 = new int[] {BankTabs.BANK_ITEMS};
        scroll.anIntArray232 = new int[] {38};
        scroll.anIntArray276 = new int[] {3};
        JagInterface grid = new JagInterface();
        grid.id = BankTabs.BANK_ITEMS;
        grid.type = 2;
        grid.width = 8;
        grid.height = 44;
        grid.itemIds = new int[352];
        grid.itemAmounts = new int[352];
        for (int slot = 0; slot < IDS.length; slot++) {
            grid.itemIds[slot] = IDS[slot];
            grid.itemAmounts[slot] = slot + 1;
        }
        JagInterface title = new JagInterface();
        title.id = TITLE;
        title.type = 4;
        JagInterface.interfaces[BANK] = bank;
        JagInterface.interfaces[TITLE] = title;
        JagInterface.interfaces[BankTabs.BANK_SCROLL] = scroll;
        JagInterface.interfaces[BankTabs.BANK_ITEMS] = grid;
        return new JagInterface[] {bank, scroll, grid};
    }

    private static client newClient() throws Exception {
        client game = (client) unsafe().allocateInstance(client.class);
        Field tabs = client.class.getDeclaredField("bankTabs");
        tabs.setAccessible(true);
        tabs.set(game, new BankTabs());
        Field search = client.class.getDeclaredField("bankSearch");
        search.setAccessible(true);
        search.set(game, new BankSearch());
        game.buffer = new JagBuffer(new byte[5000]);
        return game;
    }

    /** Feeds one server packet with a two byte length through the client's own packet reader. */
    private static void receive(client game, int opcode, byte[] payload) throws Exception {
        check(SizeConstants.INCOMING_PACKET_LENGTHS[opcode] == -2, "packet " + opcode + " has a two byte length");
        byte[] packet = new byte[3 + payload.length];
        packet[0] = (byte) opcode;
        packet[1] = (byte) (payload.length >> 8);
        packet[2] = (byte) payload.length;
        System.arraycopy(payload, 0, packet, 3, payload.length);
        MemorySocket connection = (MemorySocket) unsafe().allocateInstance(MemorySocket.class);
        connection.data = packet;
        game.connection = connection;
        game.opcode = -1;
        check(game.parseIncomingPacket() && game.opcode == -1, "packet " + opcode + " is read");
        game.connection = null;
    }

    private static void putShort(ByteArrayOutputStream out, int value) {
        out.write(value >> 8);
        out.write(value);
    }

    private static sun.misc.Unsafe unsafe() throws Exception {
        Field field = sun.misc.Unsafe.class.getDeclaredField("theUnsafe");
        field.setAccessible(true);
        return (sun.misc.Unsafe) field.get(null);
    }

    /** A connection that serves bytes from memory. Allocated without its constructor, which would open a socket. */
    private static final class MemorySocket extends JagSocket {
        private byte[] data;
        private int position;

        private MemorySocket() throws java.io.IOException {
            super((byte) 0, null, null);
        }

        @Override
        public int available() {
            return data.length - position;
        }

        @Override
        public void getBytes(byte[] destination, int offset, int length) {
            System.arraycopy(data, position, destination, offset, length);
            position += length;
        }
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
