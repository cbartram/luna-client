import luna.ClientConfigurationFixture;

import java.io.ByteArrayOutputStream;
import java.lang.reflect.Field;
import java.util.Arrays;

/**
 * Checks the bank tab row: the layout the server sends, a tab shown by picking its slots out of the bank and every slot
 * translated back, the main tab showing the items in no tab and then each tab in its own section, search results shown
 * the same way, the item grid moving for the tab and bottom rows, the row's hit tests, bank fillers, and its drawing.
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
                mainTabSections();
                aFullBankGrowsTheGrid();
                searchViews();
                searchTitle();
                gridMovesForTheTabRow();
                rowHitTests();
                placeholders();
                fillers();
                layoutPacket();
                bankUpdateWhileATabIsShown();
                drawing();
                sectionLines();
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
                "the main tab shows the items after the tabs, which are in no tab, first");
        check(tabs.realSlot(BankTabs.BANK_ITEMS, 0) == 3 && tabs.realSlot(BankTabs.BANK_ITEMS, 1) == 4
                        && tabs.realSlot(BankTabs.BANK_ITEMS, 2) == -1,
                "its grid slots stand for the bank slots after the tabs, and the rest of their row for none");

        tabs.select(2);
        tabs.prepare(true, bank[0]);
        check(grid.itemIds[0] == IDS[2] && grid.itemIds[1] == 0 && grid.itemAmounts[0] == 3,
                "tab 2 shows its one slot first");
        check(tabs.realSlot(BankTabs.BANK_ITEMS, 0) == 2 && tabs.realSlot(BankTabs.BANK_ITEMS, 1) == -1,
                "its grid slot stands for bank slot 2, and the slots after it for none");
        check(tabs.realSlot(5064, 1) == 1, "other widgets keep their slots");
        check(tabs.holds(2, IDS[2]) && !tabs.holds(2, IDS[0]) && !tabs.holds(-1, IDS[2]) && !tabs.holds(400, 0),
                "a menu row checks the bank slot behind it still holds its item, from the bank's own arrays");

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
     * The main tab shows the items in no tab, then each tab from the start of a new row, every section after the first
     * a gap lower; a tab or a search shows no sections.
     */
    private static void mainTabSections() {
        JagInterface[] bank = installBank();
        JagInterface grid = bank[2];
        BankTabs tabs = withTabs(2, 1);
        tabs.prepare(true, bank[0]);
        check(grid.itemIds[0] == IDS[3] && grid.itemIds[1] == IDS[4] && grid.itemIds[2] == 0 && grid.itemIds[7] == 0,
                "the items in no tab come first, and the rest of their row is empty");
        check(grid.itemIds[8] == IDS[0] && grid.itemIds[9] == IDS[1] && grid.itemIds[10] == 0,
                "tab 1 starts the second row");
        check(grid.itemIds[16] == IDS[2] && grid.itemAmounts[16] == 3 && grid.itemIds[17] == 0,
                "tab 2 starts the third row");
        check(tabs.realSlot(BankTabs.BANK_ITEMS, 8) == 0 && tabs.realSlot(BankTabs.BANK_ITEMS, 9) == 1
                        && tabs.realSlot(BankTabs.BANK_ITEMS, 16) == 2 && tabs.realSlot(BankTabs.BANK_ITEMS, 5) == -1,
                "each section's slots are sent as their bank slots, the empty ones between sections as none");
        check(tabs.dropSlot(BankTabs.BANK_ITEMS, 9) == 1 && tabs.dropSlot(BankTabs.BANK_ITEMS, 10) == -1,
                "a drop goes onto a tabbed item but not onto the empty slots after it");
        check(java.util.Arrays.equals(tabs.sectionRows(), new int[] {1, 2}), "sections start at rows 1 and 2");
        check(tabs.rowOffset(grid, 0) == 0 && tabs.rowOffset(grid, 1) == BankTabs.SECTION_GAP
                        && tabs.rowOffset(grid, 2) == 2 * BankTabs.SECTION_GAP
                        && tabs.rowOffset(grid, 30) == 2 * BankTabs.SECTION_GAP,
                "each section and the rows after it sit one more gap lower");
        check(tabs.rowOffset(bank[1], 2) == 0, "other widgets have no gaps");
        check(grid.height == 44 && bank[1].anInt285 == 1680, "three rows fit the grid and the scroll layer as they are");

        tabs.select(1);
        tabs.prepare(true, bank[0]);
        check(tabs.sectionRows().length == 0 && tabs.rowOffset(grid, 2) == 0, "a tab shows no sections");
        tabs.select(0);
        tabs.prepare(true, bank[0]);
        tabs.restoreView();
        check(tabs.rowOffset(grid, 2) == 0, "nor do the bank's own arrays after a bank update");
        tabs.prepare(true, bank[0]);
        check(tabs.rowOffset(grid, 2) == 2 * BankTabs.SECTION_GAP, "until the next frame shows the main tab again");

        BankTabs allTabbed = withTabs(3, 2);
        tabs.prepare(false, null);
        allTabbed.prepare(true, bank[0]);
        check(grid.itemIds[0] == IDS[0] && grid.itemIds[2] == IDS[2] && grid.itemIds[8] == IDS[3]
                        && java.util.Arrays.equals(allTabbed.sectionRows(), new int[] {1}),
                "with every item in a tab, tab 1 starts at the top with no gap above it");
        allTabbed.prepare(false, null);
        check(grid.height == 44 && grid.itemIds[3] == IDS[3], "closing the bank puts the grid back");
    }

    /**
     * A bank too full for its sections to fit the cache's 44 rows gets more rows and a taller scroll layer while the
     * main tab shows, and both are put back with the bank's own arrays.
     */
    private static void aFullBankGrowsTheGrid() {
        JagInterface[] bank = installBank();
        JagInterface grid = bank[2];
        JagInterface scroll = bank[1];
        int[] real = grid.itemIds;
        for (int slot = 0; slot < real.length; slot++) {
            real[slot] = 1000 + slot;
            grid.itemAmounts[slot] = 1;
        }
        BankTabs tabs = withTabs(1, 1, 1, 1, 1, 1, 1, 1, 1);
        tabs.prepare(true, bank[0]);
        // 343 items in no tab fill 43 rows, then each of the nine tabs takes a row of its own
        check(grid.height == 52 && grid.itemIds.length >= 52 * 8, "the grid grows to 52 rows: " + grid.height);
        check(grid.itemIds[342] == 1000 + 351 && grid.itemIds[344] == 1000 && grid.itemIds[51 * 8] == 1000 + 8,
                "the last untabbed item, then tab 1 and tab 9 each start a row");
        check(tabs.realSlot(BankTabs.BANK_ITEMS, 51 * 8) == 8, "tab 9's item is sent as bank slot 8");
        int needed = 3 + 52 * 38 + 9 * BankTabs.SECTION_GAP;
        check(scroll.anInt285 == needed, "the scroll layer holds every row and gap: " + scroll.anInt285);
        tabs.restoreView();
        check(grid.itemIds == real && grid.height == 44 && scroll.anInt285 == 1680,
                "restoring puts the grid's rows and the scroll layer's height back");
        tabs.prepare(true, bank[0]);
        tabs.select(1);
        tabs.prepare(true, bank[0]);
        check(grid.height == 44 && scroll.anInt285 == 1680, "a tab of one item needs neither");
        tabs.prepare(false, null);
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

    /**
     * A bank filler is no placeholder, never matches a search (which would look up an item no item has), and a tab of
     * fillers only gets one as its icon.
     */
    private static void fillers() {
        JagInterface[] bank = installBank();
        JagInterface grid = bank[2];
        grid.itemIds[1] = BankTabs.FILLER;
        grid.itemAmounts[1] = 0;
        check(BankTabs.isFiller(grid, 1) && !BankTabs.isPlaceholder(grid, 1) && !BankTabs.isFiller(grid, 0),
                "a filler is told apart from a placeholder");
        BankSearch search = new BankSearch(id -> {
            if (id == BankTabs.FILLER - 1) throw new AssertionError("a filler's name was looked up");
            return id == IDS[0] - 1 ? "Lobster" : "Bank";
        });
        search.start();
        search.follow(true, "bank");
        BankTabs tabs = withTabs(2, 1);
        tabs.prepare(true, bank[0], search);
        check(grid.itemIds[0] == IDS[2] && grid.itemIds[1] == IDS[3] && grid.itemIds[2] == IDS[4]
                        && grid.itemIds[3] == 0,
                "the search passes over the filler");
        tabs.prepare(false, null, search);

        grid.itemIds[0] = BankTabs.FILLER;
        grid.itemAmounts[0] = 0;
        // no item definitions are loaded, so tab 2 gets no icon
        grid.itemIds[2] = 0;
        BankTabs tabbed = withTabs(2, 1);
        tabbed.prepare(true, bank[0]);
        int[] pixels = new int[512 * 334];
        Drawable.putPixels(512, 334, pixels);
        tabbed.draw(0, 0, -1, false, null);
        check(pixels[58 * 512 + 81] == 0x5c4f3c, "a tab of fillers shows a filler as its icon: "
                + Integer.toHexString(pixels[58 * 512 + 81]));
        tabbed.prepare(false, null);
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

    /** The line above each section after the first sits in the middle of the gap, and a tab view draws none. */
    private static void sectionLines() {
        JagInterface[] bank = installBank();
        JagInterface grid = bank[2];
        BankTabs tabs = withTabs(2, 1);
        tabs.prepare(true, bank[0]);
        int[] pixels = new int[512 * 334];
        Drawable.putPixels(512, 334, pixels);
        tabs.drawSectionLines(grid, 10, 0);
        // row 0 ends at y 31 and row 1 starts at 38 + 8 = 46: the line is 6 pixels below one and above the other
        check(pixels[38 * 512 + 10] == 0x73654d && pixels[39 * 512 + 10] == 0x2a241b,
                "the first line and its shadow are at y 38 and 39");
        check(pixels[37 * 512 + 10] == 0 && pixels[40 * 512 + 10] == 0, "the line is 2 pixels tall");
        int width = 8 * 32 + 7 * 15;
        check(pixels[38 * 512 + 10 + width - 1] == 0x73654d && pixels[38 * 512 + 10 + width] == 0,
                "the line is as wide as the grid");
        int second = 2 * 38 + 2 * BankTabs.SECTION_GAP - 8;
        check(pixels[second * 512 + 10] == 0x73654d, "the second line is above tab 2's row");

        java.util.Arrays.fill(pixels, 0);
        tabs.select(1);
        tabs.prepare(true, bank[0]);
        tabs.drawSectionLines(grid, 10, 0);
        for (int pixel : pixels) check(pixel == 0, "a tab view draws no lines");
        tabs.prepare(false, null);
    }

    private static BankTabs withTabs(int... sizes) {
        BankTabs tabs = new BankTabs();
        for (int slot = 0; slot <= BankTabs.MAX_TABS + 1; slot++) {
            tabs.readLayout(slot, slot < sizes.length ? sizes[slot] : 0);
        }
        return tabs;
    }

    /**
     * Builds the bank as the cache lays it out: the title, and the scroll layer at (37, 55), 1680 pixels of content,
     * holding the 8 by 44 item grid 3 pixels down with 15 and 6 pixels between items, with five items.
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
        scroll.anInt285 = 1680;
        scroll.anIntArray258 = new int[] {BankTabs.BANK_ITEMS};
        scroll.anIntArray232 = new int[] {38};
        scroll.anIntArray276 = new int[] {3};
        JagInterface grid = new JagInterface();
        grid.id = BankTabs.BANK_ITEMS;
        grid.type = 2;
        grid.width = 8;
        grid.height = 44;
        grid.anInt263 = 15;
        grid.anInt244 = 6;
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
