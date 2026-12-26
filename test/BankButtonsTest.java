import luna.ClientConfigurationFixture;

import java.io.RandomAccessFile;
import java.lang.reflect.Method;
import java.nio.file.Path;

/**
 * Checks the bank's bottom row: where its buttons are and that they fit between the item grid and the bank's border,
 * what each shows, the bank's own Swap, Insert, Item and Note widgets it hides, its drawing with the 377 and the newer
 * art, and the search prompt it opens. With the bootstrap cache it also checks the cache's own bottom row against the
 * ids and varps the row relies on, and that the labels fit.
 */
public final class BankButtonsTest {

    private static final int BANK = BankButtons.BANK_INTERFACE, BANK_INVENTORY = BankButtons.BANK_INVENTORY_INTERFACE;
    private static final int ENTER = 10, ESC = 27, BACKSPACE = 8;
    private static final int FACE = 0x4a3f30, HOVERED_FACE = 0x5c4f3c, SELECTED_FACE = 0x6e5e47;

    public static void main(String[] args) throws Exception {
        try (ClientConfigurationFixture configurationFixture = ClientConfigurationFixture.install()) {
            geometry();
            hitTests();
            states();
            cacheWidgets();
            JagInterface[] previous = JagInterface.interfaces;
            try {
                drawing();
                modernDrawing();
                searchPrompt();
                cacheChecks();
            } finally {
                JagInterface.interfaces = previous;
            }
            System.out.println("BankButtonsTest passed");
        }
    }

    /**
     * Every button lies inside the bank's inner area (columns 36 to 475), below the item grid, which ends
     * {@link BankButtons#GRID_BOTTOM_ROOM} pixels higher than the cache has it (row 284), and above the bank's border
     * (row 319); no two overlap, and they run left to right in the order of the newer bank.
     */
    private static void geometry() {
        int gridBottom = 55 + 229 - BankButtons.GRID_BOTTOM_ROOM;
        for (int button = 0; button < BankButtons.COUNT; button++) {
            int left = BankButtons.left(button), top = BankButtons.top(button);
            int right = left + BankButtons.width(button), bottom = top + BankButtons.height(button);
            check(left >= 36 && right <= 476, "button " + button + " is inside the bank across");
            check(top >= gridBottom && bottom <= 319, "button " + button + " is between the grid and the border");
            if (button > 0) {
                int previousRight = BankButtons.left(button - 1) + BankButtons.width(button - 1);
                check(left >= previousRight, "button " + button + " starts after button " + (button - 1));
            }
        }
        check(BankButtons.left(BankButtons.DEPOSIT_EQUIPMENT) + BankButtons.ICON_SIZE == 472,
                "Deposit worn items is the far right button");
        check(BankButtons.left(BankButtons.REARRANGE) == 40, "the rearrange mode is the far left button");
        check(BankButtons.left(BankButtons.SEARCH) < BankButtons.left(BankButtons.PLACEHOLDERS)
                        && BankButtons.left(BankButtons.PLACEHOLDERS) < BankButtons.left(BankButtons.DEPOSIT_INVENTORY),
                "search, then placeholders, then the deposit buttons");
    }

    private static void hitTests() {
        for (int button = 0; button < BankButtons.COUNT; button++) {
            int left = BankButtons.left(button), top = BankButtons.top(button);
            int right = left + BankButtons.width(button) - 1, bottom = top + BankButtons.height(button) - 1;
            check(BankButtons.at(left, top, true) == button && BankButtons.at(right, bottom, true) == button,
                    "button " + button + " is hit at its corners");
            check(BankButtons.at(left - 1, top, true) != button && BankButtons.at(left, bottom + 1, true) != button,
                    "and not past them");
        }
        int lock = BankButtons.left(BankButtons.PLACEHOLDERS) + 5, lockY = BankButtons.top(BankButtons.PLACEHOLDERS) + 5;
        check(BankButtons.at(lock, lockY, false) == -1, "a server without placeholders gets no placeholder button");
        check(BankButtons.at(BankButtons.left(BankButtons.REARRANGE) + 5, BankButtons.TEXT_TOP - 3, true) == -1,
                "the labels above the text buttons are not buttons");
        check(BankButtons.at(BankButtons.left(BankButtons.SEARCH) + 5, BankButtons.ICON_TOP, true)
                        == BankButtons.SEARCH,
                "the icon buttons reach up beside the labels");
    }

    private static void states() {
        BankButtons.State state = new BankButtons.State();
        check("Swap".equals(BankButtons.text(BankButtons.REARRANGE, state))
                        && "Item".equals(BankButtons.text(BankButtons.WITHDRAW_AS, state)),
                "the mode buttons show the mode in use: Swap and Item");
        state.insert = true;
        state.noted = true;
        check("Insert".equals(BankButtons.text(BankButtons.REARRANGE, state))
                        && "Note".equals(BankButtons.text(BankButtons.WITHDRAW_AS, state)),
                "then Insert and Note");
        check("10".equals(BankButtons.text(BankButtons.QUANTITY_TEN, state))
                        && "All".equals(BankButtons.text(BankButtons.QUANTITY_ALL, state))
                        && BankButtons.text(BankButtons.SEARCH, state) == null,
                "the quantity buttons show their amount, the icon buttons no text");
        check(BankButtons.lit(BankButtons.QUANTITY_ONE, state) && !BankButtons.lit(BankButtons.QUANTITY_X, state),
                "1 is chosen at first");
        state.quantity = BankButtons.X_QUANTITY;
        check(BankButtons.lit(BankButtons.QUANTITY_X, state) && !BankButtons.lit(BankButtons.QUANTITY_ONE, state),
                "the chosen quantity is lit");
        check(!BankButtons.lit(BankButtons.SEARCH, state) && !BankButtons.lit(BankButtons.PLACEHOLDERS, state),
                "search and placeholders start off");
        state.searching = true;
        state.placeholders = true;
        check(BankButtons.lit(BankButtons.SEARCH, state) && BankButtons.lit(BankButtons.PLACEHOLDERS, state)
                        && !BankButtons.lit(BankButtons.REARRANGE, state),
                "a search and kept placeholders light their buttons; the mode buttons show their mode instead");
    }

    private static void cacheWidgets() {
        for (int id : new int[] {8130, 8131, 8132, 8133, 5386, 5387, 5388, 5389, 5390, 5391}) {
            check(BankButtons.hidesCacheWidget(BANK, id, BANK, BANK_INVENTORY),
                    "the bank's own widget " + id + " gives way to the row");
            check(!BankButtons.hidesCacheWidget(BANK, id, BANK, -1),
                    "a bank layout without the inventory keeps " + id);
            check(!BankButtons.hidesCacheWidget(5385, id, BANK, BANK_INVENTORY), "only the bank's own child is hidden");
        }
        for (int id : new int[] {5382, 5383, 5384, 5385}) {
            check(!BankButtons.hidesCacheWidget(BANK, id, BANK, BANK_INVENTORY), "widget " + id + " stays");
        }
    }

    /** The 377 look: bevelled boxes in the tab row's colours, the chosen ones lighter, the hovered one highlighted. */
    private static void drawing() {
        int[] pixels = new int[512 * 334];
        Drawable.putPixels(512, 334, pixels);
        BankButtons.State state = new BankButtons.State();
        state.quantity = 2;
        BankButtons.draw(0, 0, state, BankButtons.QUANTITY_ALL, null, null, null);
        check(pixel(pixels, BankButtons.REARRANGE, 20, 10) == FACE, "a mode button is drawn plain");
        check(pixel(pixels, BankButtons.QUANTITY_TEN, 3, 10) == SELECTED_FACE, "the chosen quantity is drawn lighter");
        check(pixel(pixels, BankButtons.QUANTITY_ALL, 3, 10) == HOVERED_FACE, "the hovered button is highlighted");
        check(pixel(pixels, BankButtons.PLACEHOLDERS, 3, 3) == 0, "no placeholder button without the server's layout");
        check(pixel(pixels, BankButtons.SEARCH, 3, 3) == FACE, "the search button is drawn");
        int lensColour = pixel(pixels, BankButtons.SEARCH, 15, 14);
        check(lensColour != FACE && lensColour != 0, "with a magnifying glass on it");

        state.placeholdersShown = true;
        java.util.Arrays.fill(pixels, 0);
        BankButtons.draw(0, 0, state, -1, null, null, null);
        int lockFace = pixel(pixels, BankButtons.PLACEHOLDERS, 3, 3);
        int openShackle = pixel(pixels, BankButtons.PLACEHOLDERS, 22, 5);
        state.placeholders = true;
        BankButtons.draw(0, 0, state, -1, null, null, null);
        check(lockFace == FACE && pixel(pixels, BankButtons.PLACEHOLDERS, 3, 3) == SELECTED_FACE,
                "the placeholder button is lit while placeholders are kept");
        check(openShackle != pixel(pixels, BankButtons.PLACEHOLDERS, 22, 5),
                "and its padlock shuts: the shackle sits lower");
        check(pixels[(BankButtons.ICON_TOP - 1) * 512 + BankButtons.left(BankButtons.SEARCH) + 3] == 0,
                "nothing is drawn above the icon buttons");
    }

    /** The newer art: the newer button, red while switched on, with the newer icons on it. */
    private static void modernDrawing() {
        int[] pixels = new int[512 * 334];
        Drawable.putPixels(512, 334, pixels);
        RgbSprite[] art = new RgbSprite[BankButtons.ART_COUNT];
        int[] colours = {0x555555, 0x991111, 0x00aa00, 0x00bb00, 0x0000cc, 0xdd9900};
        for (int sprite = 0; sprite < art.length; sprite++) {
            int size = sprite <= BankButtons.ART_BUTTON_ON ? BankButtons.ICON_SIZE : 4;
            art[sprite] = new RgbSprite(size, size);
            java.util.Arrays.fill(art[sprite].pixels_1489, colours[sprite]);
        }
        BankButtons.State state = new BankButtons.State();
        state.placeholdersShown = true;
        state.searching = true;
        BankButtons.draw(0, 0, state, BankButtons.DEPOSIT_INVENTORY, null, null, art);
        check(pixel(pixels, BankButtons.PLACEHOLDERS, 20, 30) == colours[BankButtons.ART_BUTTON],
                "an icon button is the newer button");
        check(pixel(pixels, BankButtons.SEARCH, 20, 30) == colours[BankButtons.ART_BUTTON_ON],
                "a lit one the red button");
        check(pixel(pixels, BankButtons.SEARCH, 4, 8) == colours[BankButtons.ART_SEARCH]
                        && pixel(pixels, BankButtons.PLACEHOLDERS, 4, 8) == colours[BankButtons.ART_PLACEHOLDERS]
                        && pixel(pixels, BankButtons.DEPOSIT_EQUIPMENT, 4, 8) == colours[BankButtons.ART_DEPOSIT_EQUIPMENT],
                "each carries its newer icon where the newer bank puts it");
        int hovered = pixel(pixels, BankButtons.DEPOSIT_INVENTORY, 20, 30);
        check(hovered != colours[BankButtons.ART_BUTTON] && hovered != 0, "the hovered one is lightened");
        check(pixel(pixels, BankButtons.REARRANGE, 20, 10) == FACE, "the text buttons keep the drawn look");
    }

    /**
     * The search button opens a prompt whose text filters the bank as it is typed. Enter keeps the search, as does
     * another prompt taking the chatbox; the button again, Esc, or the bank closing end it, and the bank title follows.
     */
    private static void searchPrompt() throws Exception {
        client game = InterfaceKeysTest.newClient();
        installBank();
        game.anInt1169 = BANK;
        game.anInt1089 = BANK_INVENTORY;
        Method toggle = client.class.getDeclaredMethod("toggleBankSearch");
        toggle.setAccessible(true);
        JagInterface title = JagInterface.forId(BankSearch.TITLE_WIDGET);

        toggle.invoke(game);
        check(game.aBoolean866 && game.anInt1221 == BankSearch.PROMPT
                        && BankSearch.PROMPT_TITLE.equals(game.aString937) && game.isTypingText(),
                "the search button opens the search prompt, which takes the keys");
        type(game, "Lob");
        game.prepareBank();
        check("Lob".equals(game.userInputString) && game.bankSearch.filtering() && "Lob".equals(game.bankSearch.query()),
                "the bank follows the text as it is typed");
        check("Showing items: Lob".equals(title.aString230), "the title shows the search");
        press(game, ENTER);
        game.prepareBank();
        check(!game.aBoolean866 && game.bankSearch.active() && !game.bankSearch.typing()
                        && "Lob".equals(game.bankSearch.query()),
                "Enter closes the prompt and keeps the search");
        toggle.invoke(game);
        game.prepareBank();
        check(!game.bankSearch.active() && "The Bank of RuneScape".equals(title.aString230),
                "the button again ends the search and puts the title back");

        toggle.invoke(game);
        type(game, "abcdefghijklmnopqrstuvwxyz");
        check(game.userInputString.length() == BankSearch.MAX_LENGTH, "the search text is kept short");
        press(game, BACKSPACE);
        check(game.userInputString.length() == BankSearch.MAX_LENGTH - 1, "backspace removes a letter");
        boolean escCloses = client.settings.escClosesInterface;
        client.settings.escClosesInterface = true;
        try {
            press(game, ESC);
        } finally {
            client.settings.escClosesInterface = escCloses;
        }
        game.prepareBank();
        check(!game.aBoolean866 && !game.bankSearch.active() && game.anInt1169 == BANK,
                "Esc ends the search with its prompt and leaves the bank open");

        toggle.invoke(game);
        type(game, "tuna");
        // the server's amount prompt for a "Withdraw X" replaces any open text prompt, as packet 58 does
        game.aBoolean866 = false;
        game.chatboxInterfaceType = 1;
        game.prepareBank();
        check(game.bankSearch.filtering() && !game.bankSearch.typing(), "an amount prompt keeps the search");
        game.chatboxInterfaceType = 0;

        game.anInt1169 = -1;
        game.prepareBank();
        check(!game.bankSearch.active() && "The Bank of RuneScape".equals(title.aString230),
                "closing the bank ends the search");
        game.anInt1169 = BANK;
        toggle.invoke(game);
        game.anInt1169 = -1;
        game.prepareBank();
        check(!game.aBoolean866 && !game.bankSearch.active(), "and closes a search prompt still open");
    }

    /** With the bootstrap cache: the cache's bottom row is what the row replaces and clicks, and every label fits. */
    private static void cacheChecks() throws Exception {
        Path cache = InterfaceKeysTest.bootstrapCache();
        if (cache == null) {
            System.out.println("BankButtonsTest: no data/bootstrap cache, skipped the cache checks");
            return;
        }
        JagFont small;
        try (RandomAccessFile data = new RandomAccessFile(cache.resolve("main_file_cache.dat").toFile(), "r");
             RandomAccessFile index = new RandomAccessFile(cache.resolve("main_file_cache.idx0").toFile(), "r")) {
            FileStore store = new FileStore(1, FileStore.MOST_BYTES, data, index);
            Archive titleArchive = new Archive(store.get(1));
            small = new JagFont(titleArchive, "p11_full", false);
            JagFont[] fonts = {small, new JagFont(titleArchive, "p12_full", false),
                    new JagFont(titleArchive, "b12_full", false), new JagFont(titleArchive, "q8_full", true)};
            JagInterface.interfaces = null;
            JagInterface.unpack(-845, fonts, new Archive(store.get(3)), new Archive(store.get(4)));
        }
        int[][] selects = {{BankButtons.SWAP_BUTTON, BankButtons.INSERT_MODE_VARP, 0},
                {BankButtons.INSERT_BUTTON, BankButtons.INSERT_MODE_VARP, 1},
                {BankButtons.ITEM_BUTTON, BankButtons.WITHDRAW_AS_NOTE_VARP, 0},
                {BankButtons.NOTE_BUTTON, BankButtons.WITHDRAW_AS_NOTE_VARP, 1}};
        for (int[] select : selects) {
            JagInterface button = JagInterface.forId(select[0]);
            check(button.anInt289 == 5 && button.anIntArrayArray234[0][0] == 5
                            && button.anIntArrayArray234[0][1] == select[1] && button.anIntArray256[0] == select[2],
                    "the cache's button " + select[0] + " sets varp " + select[1] + " to " + select[2]);
        }
        JagInterface bank = JagInterface.forId(BANK);
        int hidden = 0, scrollBottom = -1;
        for (int child = 0; child < bank.anIntArray258.length; child++) {
            int id = bank.anIntArray258[child];
            if (BankButtons.hidesCacheWidget(BANK, id, BANK, BANK_INVENTORY)) {
                hidden++;
                check(bank.anIntArray276[child] >= 280, "the hidden widget " + id + " is on the bottom row");
            }
            if (id == BankTabs.BANK_SCROLL) scrollBottom = bank.anIntArray276[child] + JagInterface.forId(id).height;
        }
        check(hidden == 10, "all ten widgets of the cache's bottom row are hidden: " + hidden);
        check(scrollBottom - BankButtons.GRID_BOTTOM_ROOM <= BankButtons.ICON_TOP,
                "the shortened grid ends above the icon buttons: " + scrollBottom);
        check("The Bank of RuneScape".equals(JagInterface.forId(BankSearch.TITLE_WIDGET).aString230),
                "widget 5383 is the bank title");

        String[] labels = {"Rearrange:", "Withdraw as:", "Quantity:"};
        int rearrange = small.method472((byte) 35, labels[0]), withdraw = small.method472((byte) 35, labels[1]);
        int rearrangeRight = (2 * BankButtons.left(BankButtons.REARRANGE) + BankButtons.width(BankButtons.REARRANGE)
                + rearrange) / 2;
        int withdrawLeft = (2 * BankButtons.left(BankButtons.WITHDRAW_AS) + BankButtons.width(BankButtons.WITHDRAW_AS)
                - withdraw) / 2;
        check(rearrangeRight < withdrawLeft, "the two mode labels do not touch: " + rearrangeRight + " " + withdrawLeft);
        BankButtons.State state = new BankButtons.State();
        for (boolean on : new boolean[] {false, true}) {
            state.insert = state.noted = on;
            for (int button = 0; button < BankButtons.SEARCH; button++) {
                String text = BankButtons.text(button, state);
                check(small.method472((byte) 35, text) <= BankButtons.width(button) - 4,
                        "\"" + text + "\" fits its button");
            }
        }
    }

    /** A bank with a title, a scroll layer and an item grid, as {@link client#prepareBank()} reads it. */
    private static void installBank() {
        JagInterface.interfaces = new JagInterface[20050];
        JagInterface bank = InterfaceKeysTest.fakeInterface(BANK, 0);
        bank.width = 512;
        bank.height = 334;
        bank.anIntArray258 = new int[] {BankSearch.TITLE_WIDGET, BankTabs.BANK_SCROLL};
        bank.anIntArray232 = new int[] {181, 37};
        bank.anIntArray276 = new int[] {30, 55};
        JagInterface title = InterfaceKeysTest.fakeInterface(BankSearch.TITLE_WIDGET, 4);
        title.aString230 = "The Bank of RuneScape";
        JagInterface scroll = InterfaceKeysTest.fakeInterface(BankTabs.BANK_SCROLL, 0);
        scroll.width = 427;
        scroll.height = 229;
        scroll.anIntArray258 = new int[] {BankTabs.BANK_ITEMS};
        scroll.anIntArray232 = new int[] {38};
        scroll.anIntArray276 = new int[] {3};
        JagInterface grid = InterfaceKeysTest.fakeInterface(BankTabs.BANK_ITEMS, 2);
        grid.width = 8;
        grid.height = 44;
        grid.itemIds = new int[352];
        grid.itemAmounts = new int[352];
    }

    private static void type(client game, String text) {
        for (char key : text.toCharArray()) press(game, key);
    }

    private static void press(client game, int key) {
        game.inputBuffer[game.anInt35] = key;
        game.anInt35 = game.anInt35 + 1 & 0x7f;
        game.updateChatbox();
    }

    /** The pixel at a point of a button, relative to its top left corner. */
    private static int pixel(int[] pixels, int button, int x, int y) {
        return pixels[(BankButtons.top(button) + y) * 512 + BankButtons.left(button) + x];
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
