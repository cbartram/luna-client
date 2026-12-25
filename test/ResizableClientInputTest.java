import luna.ClientConfigurationFixture;
import java.awt.Canvas;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.GraphicsEnvironment;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.event.KeyEvent;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.Map;
import java.util.HashMap;

/**
 * Exercises the client's native input consumers without opening a window or connecting to a server.
 *
 * @author lare96
 */
public final class ResizableClientInputTest {

    public static void main(String[] args) throws Exception {
        try (ClientConfigurationFixture configurationFixture = ClientConfigurationFixture.install()) {
            check(!GraphicsEnvironment.isHeadless(), "Run this Applet fixture with -Djava.awt.headless=false");
            int previousWidth = client.clientWidth;
            int previousHeight = client.clientHeight;
            Player previousPlayer = client.thisPlayer;
            try {
                fixedModeInput();
                resizedTabs();
                resizedChatButtons();
                minimapDestination();
                statusOrbInput();
                compassInput();
                xpButtonInput();
                xpCounterTooltip();
                worldMapButtonInput();
                bankButtonInput();
                bankTabInput();
                exchangeSearchInput();
                equipmentButtonInput();
                combatPanelInput();
                optionsPanelInput();
                loginAndFullscreenInput();
                dragOwnership();
                scrollbarOwnership();
                menuOwnership();
                gameMessageColourMenu();
                chatClickThroughMenu();
                chatCollapseInput();
                awtInputCapture();
                middleButtonCapture();
                displayScaling();
                displayScalingFollowsTheGame();
                panelPresentation();
            } finally {
                client.clientWidth = previousWidth;
                client.clientHeight = previousHeight;
                client.thisPlayer = previousPlayer;
            }
            System.out.println("ResizableClientInputTest passed");
        }
    }

    private static void fixedModeInput() throws Exception {
        Fixture fixture = new Fixture(false);
        Point original = new Point(647, 185);
        fixture.sample(original, original);
        fixture.assertMapped(original, original, "fixed mode keeps its native input coordinates");
        fixture.game.anInt28 = 1;
        fixture.game.tabId = 0;
        fixture.game.processMouseClickOnTabs21();
        check(fixture.game.tabId == 3, "fixed inventory tab retains its original click bounds");
        Point outside = new Point(-1, -1);
        fixture.sample(outside, new Point(55, 484));
        fixture.assertMapped(outside, new Point(55, 484), "fixed mouse-exit and chat coordinates stay unchanged");
    }

    private static void resizedTabs() throws Exception {
        Fixture fixture = new Fixture(true);
        int[] classicX = {555, 584, 612, 647, 681, 709, 740, 557, 587, 614, 649, 683, 711, 741};
        for (int tab = 0; tab < classicX.length; tab++) {
            Point logical = new Point(classicX[tab] + fixture.game.layout.inventoryDx,
                    (tab < 7 ? 185 : 484) + fixture.game.layout.inventoryDy);
            Point physical = fixture.ui.toScreen(logical.x, logical.y, ClientLayout.AREA_INVENTORY);
            fixture.sample(physical, physical);
            fixture.assertMapped(logical, logical, "resized tab " + tab + " maps into the original native bounds");
            fixture.game.anInt28 = 1;
            fixture.game.tabId = -1;
            fixture.game.processMouseClickOnTabs21();
            check(fixture.game.tabId == tab, "actual tab consumer selects resized tab " + tab);
            fixture.game.updateMouseInput();
            fixture.assertMapped(logical, logical, "sampling before drawing keeps native click coordinates stable");
        }
        Point world = new Point(400, 300);
        fixture.sample(world, world);
        fixture.assertMapped(world, world, "world input remains in unscaled viewport coordinates");
    }

    private static void resizedChatButtons() throws Exception {
        Fixture fixture = new Fixture(true);
        int[] classicX = {55, 184, 324};
        for (int button = 0; button < classicX.length; button++) {
            fixture.game.publicChatMode = 0;
            fixture.game.privateChatMode = 0;
            fixture.game.tradeMode = 0;
            Point logical = new Point(classicX[button], 484 + fixture.game.layout.chatboxDy);
            Point physical = fixture.ui.toScreen(logical.x, logical.y, ClientLayout.AREA_CHATBOX);
            fixture.sample(physical, physical);
            fixture.game.anInt28 = 1;
            fixture.game.method39(true);
            check(fixture.game.publicChatMode == (button == 0 ? 1 : 0)
                            && fixture.game.privateChatMode == (button == 1 ? 1 : 0)
                            && fixture.game.tradeMode == (button == 2 ? 1 : 0),
                    "actual chat consumer changes only the clicked resized mode button");
            fixture.assertRaw(physical, physical);
        }
    }

    private static void minimapDestination() throws Exception {
        Fixture fixture = new Fixture(true);
        client.thisPlayer = new Player();
        client.thisPlayer.unitX = 50 * 128 + 64;
        client.thisPlayer.unitY = 50 * 128 + 64;
        client.thisPlayer.walkingQueueX[0] = 50;
        client.thisPlayer.walkingQueueY[0] = 50;
        fixture.game.anInt1252 = 0;
        fixture.game.anInt916 = 0;
        fixture.game.anInt1233 = 0;
        fixture.game.minimapState = 0;
        Point logical = new Point(fixture.game.layout.minimap.x + 25 + 73 + 24,
                fixture.game.layout.minimap.y + 5 + 75 + 12);
        Point physical = fixture.ui.toScreen(logical.x, logical.y, ResizableUi.MINIMAP);
        fixture.sample(physical, physical);
        fixture.assertMapped(logical, logical, "minimap retains native click coordinates");
        fixture.game.anInt28 = 1;
        fixture.game.updateMinimapClick();
        check(fixture.game.walkCalls == 1 && fixture.game.destinationX == 56 && fixture.game.destinationY == 47
                        && fixture.game.sourceX == 50 && fixture.game.sourceY == 50 && fixture.game.packetType == 1,
                "actual minimap consumer calculates the original destination from the native click");
        fixture.assertRaw(physical, physical);
    }

    private static void statusOrbInput() throws Exception {
        for (boolean resizable : new boolean[] {false, true}) {
            Fixture fixture = new Fixture(resizable, true);
            ClientLayout layout = fixture.game.layout;
            client.thisPlayer = new Player();
            client.thisPlayer.unitX = 50 * 128 + 64;
            client.thisPlayer.unitY = 50 * 128 + 64;
            client.thisPlayer.walkingQueueX[0] = 50;
            client.thisPlayer.walkingQueueY[0] = 50;
            fixture.game.minimapState = 0;

            // the special orb lies inside the rectangle the fixed minimap accepts clicks in
            Point special = new Point(layout.minimap.x + StatusOrbs.centreX(StatusOrbs.SPECIAL, layout.spaciousOrbs),
                    layout.minimap.y + StatusOrbs.centreY(StatusOrbs.SPECIAL, layout.spaciousOrbs));
            check(layout.statusOrbOver(special.x, special.y) == StatusOrbs.SPECIAL, "the special orb is where expected");
            Point physical = fixture.ui == null ? special : fixture.ui.toScreen(special.x, special.y, ResizableUi.ORBS);
            fixture.sample(physical, physical);
            fixture.game.anInt28 = 1;
            fixture.game.updateMinimapClick();
            check(fixture.game.walkCalls == 0, "clicking an orb never walks through the minimap");
            if (!resizable) {
                Fixture plain = new Fixture(false, false);
                plain.game.minimapState = 0;
                plain.sample(special, special);
                plain.game.anInt28 = 1;
                plain.game.updateMinimapClick();
                check(plain.game.walkCalls == 1, "without orbs the same fixed click walks, so the guard matters");
            }

            Point run = new Point(layout.minimap.x + StatusOrbs.centreX(StatusOrbs.RUN, layout.spaciousOrbs),
                    layout.minimap.y + StatusOrbs.centreY(StatusOrbs.RUN, layout.spaciousOrbs));
            physical = fixture.ui == null ? run : fixture.ui.toScreen(run.x, run.y, ResizableUi.ORBS);
            check(fixture.ui == null || fixture.ui.panelAt(physical.x, physical.y) == ResizableUi.ORBS,
                    "the resizable run orb is its own input panel");
            fixture.sample(physical, physical);
            fixture.game.localVarps[173] = 0;
            fixture.game.anInt1146 = 1;
            fixture.game.generateContextOptions(-521);
            check(fixture.game.anInt1183 == 2
                            && fixture.game.rightClickOptions[1].equals("Toggle Run"),
                    "hovering the run orb offers only its own option");
            int position = fixture.game.outBuffer.position;
            fixture.game.anInt28 = 1;
            fixture.game.updateMouseClicks();
            byte[] sent = fixture.game.outBuffer.buffer;
            check(fixture.game.outBuffer.position == position + 3 && sent[position + 1] == 0
                            && (sent[position + 2] & 0xff) == 153,
                    "clicking the run orb sends the options tab's run on button");
            check(fixture.game.anInt1146 == 0, "an orb action clears a selected item like other actions");

            quickPrayerInput(fixture, resizable);
        }

        specialEnergySources();
    }

    /**
     * The prayer orb offers "Setup" and, as its left click, "Activate" or "Deactivate" quick prayers, which click the
     * server's virtual buttons 20002 and 20001. During setup its only row finishes setup (20003), and the orb stays
     * unlit while the prayer tab shows the prayers being chosen.
     */
    private static void quickPrayerInput(Fixture fixture, boolean resizable) throws Exception {
        ClientLayout layout = fixture.game.layout;
        String mode = resizable ? "resizable" : "fixed";
        Point prayer = new Point(layout.minimap.x + StatusOrbs.centreX(StatusOrbs.PRAYER, layout.spaciousOrbs),
                layout.minimap.y + StatusOrbs.centreY(StatusOrbs.PRAYER, layout.spaciousOrbs));
        check(layout.statusOrbOver(prayer.x, prayer.y) == StatusOrbs.PRAYER, "the prayer orb is where expected");
        Point physical = fixture.ui == null ? prayer : fixture.ui.toScreen(prayer.x, prayer.y, ResizableUi.ORBS);
        fixture.sample(physical, physical);
        for (int varp = 83; varp <= 100; varp++) fixture.game.localVarps[varp] = 0;
        fixture.game.quickPrayerSetup = false;

        fixture.game.anInt1146 = 1;
        fixture.game.generateContextOptions(-521);
        check(fixture.game.anInt1183 == 3
                        && fixture.game.rightClickOptions[1].equals("Setup @gre@Quick-prayers")
                        && fixture.game.rightClickOptions[2].equals("Activate @gre@Quick-prayers"),
                "the prayer orb offers setup, and activating as its left click, in " + mode);
        check(!fixture.game.prayerActive(), "the prayer orb is unlit with no prayer on in " + mode);
        checkButtonClick(fixture, 20001, "a left click on the prayer orb in " + mode);
        check(fixture.game.anInt1146 == 0, "the quick prayer action clears a selected item in " + mode);
        check(!fixture.game.quickPrayerSetup, "toggling quick prayers does not start setup in " + mode);

        fixture.game.localVarps[95] = 1;
        fixture.game.generateContextOptions(-521);
        check(fixture.game.rightClickOptions[2].equals("Deactivate @gre@Quick-prayers") && fixture.game.prayerActive(),
                "with a prayer on, the orb is lit and its left click deactivates in " + mode);

        int position = fixture.game.outBuffer.position;
        fixture.game.useQuickPrayers(true);
        checkSentButton(fixture, position, 20002, "Setup in " + mode);
        check(fixture.game.quickPrayerSetup && !fixture.game.prayerActive(),
                "setup starts and the orb stays unlit while the tab shows the chosen prayers in " + mode);
        fixture.game.generateContextOptions(-521);
        check(fixture.game.anInt1183 == 2
                        && fixture.game.rightClickOptions[1].equals("Finish @gre@Quick-prayer setup"),
                "during setup the prayer orb only offers to finish it in " + mode);
        checkButtonClick(fixture, 20003, "finishing setup in " + mode);
        check(!fixture.game.quickPrayerSetup && fixture.game.prayerActive(), "finishing setup ends it in " + mode);
        fixture.game.localVarps[95] = 0;
    }

    /**
     * In both layouts the settings panel replaces the options tab interface: the slider step under the mouse is the left
     * click, and clicking it sends the options tab's own brightness button.
     */
    private static void optionsPanelInput() throws Exception {
        Varp[] previousVarps = Varp.varpTable;
        try {
            Varp.varpTable = new Varp[2000];
            for (int id = 0; id < Varp.varpTable.length; id++) Varp.varpTable[id] = new Varp();
            for (boolean resizable : new boolean[] {false, true}) {
                Fixture fixture = new Fixture(resizable);
                ClientLayout layout = fixture.game.layout;
                fixture.game.anIntArray1081[client.OPTIONS_TAB] = client.OPTIONS_INTERFACE;
                fixture.game.tabId = client.OPTIONS_TAB;
                fixture.game.localVarps[OptionsPages.BRIGHTNESS_VARP] = 2;
                OptionsPanel panel = fixture.game.optionsPanel();
                panel.back();
                Point step = new Point(layout.inventory.x + OptionsPanel.WIDTH - 7,
                        layout.inventory.y + panel.rowTop(0) + 21);
                Point physical = fixture.ui == null ? step
                        : fixture.ui.toScreen(step.x, step.y, ClientLayout.AREA_INVENTORY);
                fixture.sample(physical, physical);
                fixture.game.generateContextOptions(-521);
                int top = fixture.game.anInt1183 - 1;
                check(fixture.game.anInt1183 == 2
                                && "Set @gre@Brightness@whi@: Very bright".equals(fixture.game.rightClickOptions[top])
                                && fixture.game.anIntArray981[top] == client.OPTIONS_ACTION + 3,
                        (resizable ? "resizable" : "fixed") + " options tab offers the brightness step under the mouse");
                int position = fixture.game.outBuffer.position;
                fixture.game.anInt28 = 1;
                fixture.game.updateMouseClicks();
                byte[] sent = fixture.game.outBuffer.buffer;
                check(fixture.game.outBuffer.position == position + 3
                                && ((sent[position + 1] & 0xff) << 8 | sent[position + 2] & 0xff) == 912
                                && fixture.game.localVarps[OptionsPages.BRIGHTNESS_VARP] == 4,
                        (resizable ? "resizable" : "fixed") + " click sends the options tab's very bright button");
            }
        } finally {
            Varp.varpTable = previousVarps;
        }
    }

    /**
     * Every button of the bank's bottom row is the left click where it is drawn on the player's own bank, in both
     * layouts, and clicks the bank's own Select buttons or the server's virtual buttons; the search button opens and
     * closes the search prompt. The bank's own Swap button is neither hovered nor clicked while the row replaces it.
     * Interfaces that reuse the bank layout without the bank's inventory get no row.
     */
    private static void bankButtonInput() throws Exception {
        JagInterface[] previous = JagInterface.interfaces;
        Varp[] previousVarps = Varp.varpTable;
        try {
            // the Select buttons apply their varp, which these plain varps do nothing for
            Varp.varpTable = new Varp[2000];
            for (int id = 0; id < Varp.varpTable.length; id++) Varp.varpTable[id] = new Varp();
            JagInterface.interfaces = new JagInterface[20050];
            JagInterface bank = new JagInterface();
            bank.id = BankButtons.BANK_INTERFACE;
            bank.type = 0;
            bank.width = 512;
            bank.height = 334;
            bank.anIntArray258 = new int[] {BankButtons.SWAP_BUTTON, BankTabs.BANK_SCROLL};
            bank.anIntArray232 = new int[] {75, 37};
            bank.anIntArray276 = new int[] {291, 55};
            JagInterface.interfaces[BankButtons.BANK_INTERFACE] = bank;
            JagInterface scroll = new JagInterface();
            scroll.id = BankTabs.BANK_SCROLL;
            scroll.type = 0;
            scroll.width = 427;
            scroll.height = 229;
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
            grid.anIntArray221 = new int[20];
            grid.anIntArray213 = new int[20];
            JagInterface.interfaces[BankTabs.BANK_SCROLL] = scroll;
            JagInterface.interfaces[BankTabs.BANK_ITEMS] = grid;
            selectButton(BankButtons.SWAP_BUTTON, BankButtons.INSERT_MODE_VARP, 0);
            selectButton(BankButtons.INSERT_BUTTON, BankButtons.INSERT_MODE_VARP, 1);
            selectButton(BankButtons.ITEM_BUTTON, BankButtons.WITHDRAW_AS_NOTE_VARP, 0);
            selectButton(BankButtons.NOTE_BUTTON, BankButtons.WITHDRAW_AS_NOTE_VARP, 1);
            String[] options = {"Use insert mode", "Withdraw as notes", "Default quantity: 1", "Default quantity: 5",
                    "Default quantity: 10", "Default quantity: X", "Default quantity: All", "Search",
                    "Enable placeholders", "Deposit inventory", "Deposit worn items"};
            int[] sent = {BankButtons.INSERT_BUTTON, BankButtons.NOTE_BUTTON, 20012, 20013, 20014, 20015, 20016, -1,
                    BankTabs.TOGGLE_PLACEHOLDERS_BUTTON, 20020, 20021};
            for (boolean resizable : new boolean[] {false, true}) {
                Fixture fixture = new Fixture(resizable, true);
                ClientLayout layout = fixture.game.layout;
                String mode = resizable ? "resizable" : "fixed";
                fixture.game.anInt1169 = BankButtons.BANK_INTERFACE;
                fixture.game.anInt1089 = BankButtons.BANK_INVENTORY_INTERFACE;
                fixture.game.bankTabs.readLayout(0, 0);
                Point origin = layout.modalOrigin(bank.width, bank.height);
                for (int button = 0; button < BankButtons.COUNT; button++) {
                    int width = BankButtons.width(button), height = BankButtons.height(button);
                    for (Point corner : new Point[] {new Point(0, 0), new Point(width - 1, height - 1)}) {
                        java.util.Arrays.fill(fixture.game.localVarps, 0);
                        Point point = new Point(layout.viewport.x + origin.x + BankButtons.left(button) + corner.x,
                                layout.viewport.y + origin.y + BankButtons.top(button) + corner.y);
                        fixture.sample(point, point);
                        fixture.game.anInt1146 = 1;
                        fixture.game.generateContextOptions(-521);
                        int top = fixture.game.anInt1183 - 1;
                        check(top >= 1 && fixture.game.rightClickOptions[top].equals(options[button]),
                                "the bank offers " + options[button] + " at its button in " + mode + ": "
                                        + fixture.game.rightClickOptions[Math.max(0, top)]);
                        if (sent[button] == -1) {
                            fixture.game.anInt28 = 1;
                            fixture.game.updateMouseClicks();
                            check(fixture.game.aBoolean866 && fixture.game.anInt1221 == BankSearch.PROMPT
                                            && fixture.game.bankSearch.typing(),
                                    "Search opens the search prompt in " + mode);
                            fixture.game.generateContextOptions(-521);
                            check(fixture.game.rightClickOptions[fixture.game.anInt1183 - 1].equals("Close search"),
                                    "the search button then closes the search in " + mode);
                            fixture.game.anInt28 = 1;
                            fixture.game.updateMouseClicks();
                            check(!fixture.game.aBoolean866 && !fixture.game.bankSearch.active(),
                                    "Close search ends it and its prompt in " + mode);
                            continue;
                        }
                        checkButtonClick(fixture, sent[button], options[button] + " in " + mode);
                        check(fixture.game.anInt1146 == 0, "a bank row button clears a selected item in " + mode);
                    }
                }
                check(fixture.game.localVarps[BankButtons.WITHDRAW_AS_NOTE_VARP] == 0, "the varps were reset");
                Point withdrawAs = new Point(layout.viewport.x + origin.x + BankButtons.left(BankButtons.WITHDRAW_AS) + 4,
                        layout.viewport.y + origin.y + BankButtons.top(BankButtons.WITHDRAW_AS) + 4);
                fixture.sample(withdrawAs, withdrawAs);
                fixture.game.generateContextOptions(-521);
                fixture.game.anInt28 = 1;
                fixture.game.updateMouseClicks();
                check(fixture.game.localVarps[BankButtons.WITHDRAW_AS_NOTE_VARP] == 1,
                        "the withdraw mode shows Note at once, as the bank's own button does, in " + mode);
                fixture.game.generateContextOptions(-521);
                check(fixture.game.rightClickOptions[fixture.game.anInt1183 - 1].equals("Withdraw as items"),
                        "and then offers items in " + mode);

                Point x = new Point(layout.viewport.x + origin.x + BankButtons.left(BankButtons.QUANTITY_X) + 4,
                        layout.viewport.y + origin.y + BankButtons.top(BankButtons.QUANTITY_X) + 4);
                fixture.sample(x, x);
                fixture.game.generateContextOptions(-521);
                check(fixture.game.anInt1183 == 3 && fixture.game.rightClickOptions[1].equals("Set custom quantity"),
                        "the X button also offers Set custom quantity in " + mode);
                fixture.game.anInt28 = 1;
                fixture.game.updateMouseClicks();
                check(fixture.game.localVarps[BankButtons.QUANTITY_VARP] == 0,
                        "X waits for the server while no amount was entered in " + mode);
                fixture.game.localVarps[BankAmounts.LAST_X_VARP] = 27;
                fixture.game.generateContextOptions(-521);
                fixture.game.anInt28 = 1;
                fixture.game.updateMouseClicks();
                check(fixture.game.localVarps[BankButtons.QUANTITY_VARP] == BankButtons.X_QUANTITY,
                        "X is shown at once with an amount in " + mode);

                Point swap = new Point(layout.viewport.x + origin.x + 75 + 4, layout.viewport.y + origin.y + 291 + 4);
                fixture.sample(swap, swap);
                fixture.game.generateContextOptions(-521);
                check(fixture.game.anInt1183 == 1, "the bank's own Swap button is not hovered under the row in " + mode);
                fixture.game.anInt1089 = -1;
                fixture.game.generateContextOptions(-521);
                check(fixture.game.anInt1183 == 2 && fixture.game.rightClickOptions[1].equals("Select"),
                        "a bank layout without the bank's inventory keeps its own buttons and has no row in " + mode);
                Point first = new Point(layout.viewport.x + origin.x + BankButtons.left(BankButtons.SEARCH) + 4,
                        layout.viewport.y + origin.y + BankButtons.top(BankButtons.SEARCH) + 4);
                fixture.sample(first, first);
                fixture.game.generateContextOptions(-521);
                check(fixture.game.anInt1183 == 1, "and no search button in " + mode);
            }
        } finally {
            JagInterface.interfaces = previous;
            Varp.varpTable = previousVarps;
        }
    }

    /** A fake bank Select button that sets a varp to a value, as the cache's Swap, Insert, Item and Note buttons do. */
    private static void selectButton(int id, int varp, int value) {
        JagInterface button = new JagInterface();
        button.id = id;
        button.type = 5;
        button.anInt289 = 5;
        button.width = 72;
        button.height = 36;
        button.tooltip = "Select";
        button.anIntArrayArray234 = new int[][] {{5, varp, 0}};
        button.anIntArray256 = new int[] {value};
        JagInterface.interfaces[id] = button;
    }

    private static void point(client game, int x, int y) {
        game.mouseX = x;
        game.mouseY = y;
    }

    /**
     * A click on a result of the exchange search sends its id, also for two items of one name. What is lit follows the
     * mouse, also out of the chatbox, and the wheel scrolls the list only over the chatbox.
     */
    private static void exchangeSearchInput() throws Exception {
        for (boolean resizable : new boolean[] {false, true}) {
            String mode = resizable ? "resizable" : "fixed";
            client game = new Fixture(resizable).game;
            ClientLayout layout = game.layout;
            // opcodes go out as they are, so that the answer can be read
            game.outBuffer.random = new IsaacRandom(new int[4]) {
                @Override
                public int nextInt() {
                    return 0;
                }
            };
            // twelve items: two of one name, then ten more
            Map<Integer, String> names = new HashMap<>();
            ByteArrayOutputStream list = new ByteArrayOutputStream();
            DataOutputStream out = new DataOutputStream(list);
            out.writeShort(0);
            out.writeShort(12);
            for (int id = 1; id <= 12; id++) {
                out.writeShort(id);
                names.put(id, id <= 2 ? "Cape" : "Cape " + (char) ('a' + id));
            }
            ExchangeSearch search = new ExchangeSearch(names::get);
            search.load(list.toByteArray());
            search.open();
            for (char key : "cape".toCharArray()) search.type(key);
            Field field = client.class.getDeclaredField("exchangeSearch");
            field.setAccessible(true);
            field.set(game, search);
            game.chatboxInterfaceType = ExchangeSearch.CHATBOX_TYPE;
            int left = layout.chatbox.x, top = layout.chatbox.y;

            // the second of the two capes, in the middle column of the first row
            point(game, left + 200, top + 20);
            game.generateContextOptions(-521);
            check(game.rightClickOptions[game.anInt1183 - 1].equals("Select @lre@Cape"),
                    "the item under the mouse is the left click in " + mode);
            check(game.hoveredSearchItem != null && game.hoveredSearchItem.id() == 2, "and it is lit in " + mode);

            point(game, left + 200, top - 40);
            game.generateContextOptions(-521);
            check(game.hoveredSearchItem == null, "nothing stays lit once the mouse left the chatbox in " + mode);
            check(!game.rightClickOptions[game.anInt1183 - 1].startsWith("Select "),
                    "and there is nothing to select in " + mode);

            game.mouseWheel.scroll(game, 100);
            check(search.scroll() == 0, "the wheel beside the chatbox leaves the list in " + mode);
            point(game, left + 200, top + 40);
            game.mouseWheel.scroll(game, 100);
            check(search.scroll() == ExchangeSearch.ROW_HEIGHT, "one notch over the list is one row in " + mode);
            point(game, left + 470, top + 40);
            game.mouseWheel.scroll(game, 500);
            check(search.scroll() == 2 * ExchangeSearch.ROW_HEIGHT, "the wheel stops at the last rows in " + mode);
            point(game, left + 200, top + 40);
            game.mouseWheel.scroll(game, -500);
            check(search.scroll() == 0, "and at the first ones in " + mode);

            point(game, left + 200, top + 20);
            game.generateContextOptions(-521);
            int position = game.outBuffer.position;
            game.anInt28 = 1;
            game.updateMouseClicks();
            byte[] sent = game.outBuffer.buffer;
            check(game.outBuffer.position == position + 5 && (sent[position] & 0xff) == 75
                            && sent[position + 1] == 0 && sent[position + 2] == 0 && sent[position + 3] == 0
                            && sent[position + 4] == 2,
                    "a click sends the id of the item that was clicked, not that of its namesake, in " + mode);
            check(game.chatboxInterfaceType == 0, "and closes the search in " + mode);
        }
    }

    /**
     * The bank tab row and placeholder button offer their menus in both layouts, view a tab with its virtual button,
     * and take a dragged item onto the new tab slot. The item grid moves down below the row.
     */
    private static void bankTabInput() throws Exception {
        JagInterface[] previous = JagInterface.interfaces;
        try {
            JagInterface.interfaces = new JagInterface[BankTabs.BANK_SCROLL + 1];
            JagInterface bank = new JagInterface();
            bank.id = BankButtons.BANK_INTERFACE;
            bank.type = 0;
            bank.width = 512;
            bank.height = 334;
            bank.anIntArray258 = new int[] {BankTabs.BANK_SCROLL};
            bank.anIntArray232 = new int[] {37};
            bank.anIntArray276 = new int[] {55};
            JagInterface scroll = new JagInterface();
            scroll.id = BankTabs.BANK_SCROLL;
            scroll.type = 0;
            scroll.width = 427;
            scroll.height = 229;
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
            grid.anIntArray221 = new int[20];
            grid.anIntArray213 = new int[20];
            JagInterface.interfaces[BankButtons.BANK_INTERFACE] = bank;
            JagInterface.interfaces[BankTabs.BANK_SCROLL] = scroll;
            JagInterface.interfaces[BankTabs.BANK_ITEMS] = grid;
            Method dropTarget = client.class.getDeclaredMethod("bankTabDropTarget");
            dropTarget.setAccessible(true);
            for (boolean resizable : new boolean[] {false, true}) {
                Fixture fixture = new Fixture(resizable, true);
                ClientLayout layout = fixture.game.layout;
                String mode = resizable ? "resizable" : "fixed";
                fixture.game.anInt1169 = BankButtons.BANK_INTERFACE;
                fixture.game.anInt1089 = BankButtons.BANK_INVENTORY_INTERFACE;
                Point origin = layout.modalOrigin(bank.width, bank.height);
                Point tabOne = new Point(layout.viewport.x + origin.x + 40 + 38 + 10, layout.viewport.y + origin.y + 70);
                fixture.sample(tabOne, tabOne);
                fixture.game.generateContextOptions(-521);
                check(fixture.game.anInt1183 == 1 && bank.anIntArray276[0] == 55,
                        "a server without tabs gets no tab row in " + mode);

                fixture.game.bankTabs.readLayout(0, 2);
                fixture.game.bankTabs.readLayout(1, 1);
                fixture.game.generateContextOptions(-521);
                check(bank.anIntArray276[0] == 55 + BankTabs.ROW_HEIGHT, "the grid moves below the tab row in " + mode);
                check(fixture.game.anInt1183 == 3 && fixture.game.rightClickOptions[2].equals("View tab 1")
                                && fixture.game.rightClickOptions[1].equals("Collapse tab 1"),
                        "tab 1 offers View tab 1 first and Collapse tab 1 in " + mode);
                checkButtonClick(fixture, BankTabs.VIEW_TAB_BUTTON + 1, "View tab 1 in " + mode);
                check(fixture.game.bankTabs.selected() == 1, "viewing tab 1 shows it in " + mode);

                Point newTab = new Point(layout.viewport.x + origin.x + 40 + 3 * 38 + 10, layout.viewport.y + origin.y + 70);
                fixture.sample(newTab, newTab);
                fixture.game.generateContextOptions(-521);
                check(fixture.game.anInt1183 == 1, "the new tab slot has no menu in " + mode);
                check((int) dropTarget.invoke(fixture.game) == BankTabs.NEW_TAB,
                        "an item dropped on the new tab slot goes to a new tab in " + mode);

                Point placeholderSwitch = new Point(
                        layout.viewport.x + origin.x + BankButtons.left(BankButtons.PLACEHOLDERS) + 10,
                        layout.viewport.y + origin.y + BankButtons.top(BankButtons.PLACEHOLDERS) + 10);
                fixture.sample(placeholderSwitch, placeholderSwitch);
                fixture.game.generateContextOptions(-521);
                String[] lockRows = {"Enable placeholders", "Release all placeholders", "Add 1 bank filler",
                        "Add 5 bank fillers", "Add 10 bank fillers", "Add X bank fillers", "Clear bank fillers"};
                int[] lockButtons = {BankTabs.TOGGLE_PLACEHOLDERS_BUTTON, BankTabs.RELEASE_PLACEHOLDERS_BUTTON,
                        BankTabs.FILL_BUTTON, BankTabs.FILL_BUTTON + 1, BankTabs.FILL_BUTTON + 2,
                        BankTabs.FILL_BUTTON + 3, BankTabs.CLEAR_FILLERS_BUTTON};
                check(fixture.game.anInt1183 == lockRows.length + 1,
                        "the placeholder switch offers " + lockRows.length + " rows in " + mode);
                for (int row = 0; row < lockRows.length; row++) {
                    int index = fixture.game.anInt1183 - 1 - row;
                    check(fixture.game.rightClickOptions[index].equals(lockRows[row]),
                            "row " + row + " of the placeholder switch is " + lockRows[row] + " in " + mode + ": "
                                    + fixture.game.rightClickOptions[index]);
                    int position = fixture.game.outBuffer.position;
                    fixture.game.sendOutgoingPackets(index, 8);
                    checkSentButton(fixture, position, lockButtons[row], lockRows[row] + " in " + mode);
                    fixture.game.generateContextOptions(-521);
                }
                checkButtonClick(fixture, BankTabs.TOGGLE_PLACEHOLDERS_BUTTON, "Enable placeholders in " + mode);

                fixture.game.anInt1089 = -1;
                fixture.game.generateContextOptions(-521);
                check(fixture.game.anInt1183 == 1 && bank.anIntArray276[0] == 55,
                        "a bank layout without the bank's inventory has no tab row in " + mode);
            }
        } finally {
            JagInterface.interfaces = previous;
        }
    }

    /**
     * The equipment tab's buttons offer their option over every pixel of their box in both layouts, a click sends
     * their virtual button and clears a selected item, and they are gone on any other tab or under a side interface.
     */
    private static void equipmentButtonInput() throws Exception {
        JagInterface[] previous = JagInterface.interfaces;
        try {
            JagInterface.interfaces = new JagInterface[20050];
            // the equipment tab, the interface the fixture gives every other tab, and an interface over the side panel
            for (int id : new int[] {EquipmentButtons.EQUIPMENT_INTERFACE, 1, 3213}) {
                JagInterface empty = new JagInterface();
                empty.id = id;
                empty.type = 0;
                empty.width = 190;
                empty.height = 261;
                empty.anIntArray258 = new int[0];
                empty.anIntArray232 = new int[0];
                empty.anIntArray276 = new int[0];
                JagInterface.interfaces[id] = empty;
            }
            Field hovered = client.class.getDeclaredField("equipmentButtonHovered");
            hovered.setAccessible(true);
            for (boolean resizable : new boolean[] {false, true}) {
                Fixture fixture = new Fixture(resizable, true);
                ClientLayout layout = fixture.game.layout;
                String mode = resizable ? "resizable" : "fixed";
                fixture.game.tabId = EquipmentButtons.EQUIPMENT_TAB;
                fixture.game.anIntArray1081[EquipmentButtons.EQUIPMENT_TAB] = EquipmentButtons.EQUIPMENT_INTERFACE;
                fixture.game.anInt1089 = -1;
                for (int button = 0; button < EquipmentButtons.COUNT; button++) {
                    int size = EquipmentButtons.SIZE;
                    for (Point corner : new Point[] {new Point(0, 0), new Point(size - 1, size - 1)}) {
                        Point point = new Point(layout.inventory.x + EquipmentButtons.left(button) + corner.x,
                                layout.inventory.y + EquipmentButtons.TOP + corner.y);
                        fixture.sample(point, point);
                        fixture.game.anInt1146 = 1;
                        boolean entering = hovered.getInt(fixture.game) != button;
                        fixture.game.aBoolean1181 = false;
                        fixture.game.generateContextOptions(-521);
                        check(fixture.game.aBoolean1181 == entering,
                                "the side panel is redrawn when the mouse enters a button, and only then, in " + mode);
                        int top = fixture.game.anInt1183 - 1;
                        check(top == 1 && fixture.game.rightClickOptions[top].equals(EquipmentButtons.OPTIONS[button]),
                                "the equipment tab offers " + EquipmentButtons.OPTIONS[button] + " in " + mode + ": "
                                        + fixture.game.rightClickOptions[Math.max(0, top)]);
                        check(hovered.getInt(fixture.game) == button, "and shows the button hovered in " + mode);
                        checkButtonClick(fixture, EquipmentButtons.VIRTUAL_BUTTONS[button],
                                EquipmentButtons.OPTIONS[button] + " in " + mode);
                        check(fixture.game.anInt1146 == 0, "an equipment tab button clears a selected item in " + mode);
                    }
                }
                Point beside = new Point(layout.inventory.x + EquipmentButtons.left(EquipmentButtons.GUIDE_PRICES) - 1,
                        layout.inventory.y + EquipmentButtons.TOP + 4);
                fixture.sample(beside, beside);
                fixture.game.aBoolean1181 = false;
                fixture.game.generateContextOptions(-521);
                check(fixture.game.anInt1183 == 1 && hovered.getInt(fixture.game) == -1 && fixture.game.aBoolean1181,
                        "nothing is offered beside the buttons, and leaving one redraws the panel, in " + mode);

                Point over = new Point(layout.inventory.x + EquipmentButtons.left(EquipmentButtons.ITEMS_KEPT_ON_DEATH) + 4,
                        layout.inventory.y + EquipmentButtons.TOP + 4);
                fixture.sample(over, over);
                fixture.game.tabId = 3;
                fixture.game.generateContextOptions(-521);
                check(fixture.game.anInt1183 == 1, "another tab has no equipment buttons in " + mode);
                fixture.game.tabId = EquipmentButtons.EQUIPMENT_TAB;
                fixture.game.anInt1089 = 3213;
                fixture.game.generateContextOptions(-521);
                check(fixture.game.anInt1183 == 1, "nor does an interface over the side panel in " + mode);
                fixture.game.anInt1089 = -1;
                fixture.game.anIntArray1081[EquipmentButtons.EQUIPMENT_TAB] = 1;
                fixture.game.generateContextOptions(-521);
                check(fixture.game.anInt1183 == 1, "nor a server's own interface in the equipment tab in " + mode);
            }
        } finally {
            JagInterface.interfaces = previous;
        }
    }

    /**
     * The combat options offer each button's option in both layouts: a style and the special attack click the attack
     * style tab's own widgets, and auto retaliate clicks the controls tab's button for the other setting. The options
     * are gone on any other tab or under a side interface, and another interface on the combat tab keeps its own.
     */
    private static void combatPanelInput() throws Exception {
        JagInterface[] previous = JagInterface.interfaces;
        Varp[] previousVarps = Varp.varpTable;
        try {
            Varp.varpTable = new Varp[725];
            Varp.varpTable[CombatPanel.STYLE_VARP] = new Varp();
            Varp.varpTable[300] = new Varp();
            JagInterface.interfaces = new JagInterface[4000];
            JagInterface tab = layer(900, new int[] {901, 902, 903}, new int[] {9, 9, 17}, new int[] {65, 111, 212});
            for (int style = 0; style < 2; style++) {
                JagInterface button = fakeInterface(901 + style, 5);
                button.width = 72;
                button.height = 36;
                button.anInt289 = 5;
                button.tooltip = "Select";
                button.anIntArrayArray234 = new int[][] {{5, CombatPanel.STYLE_VARP, 0}};
                button.anIntArray273 = new int[] {1};
                button.anIntArray256 = new int[] {style};
            }
            JagInterface bar = layer(903, new int[] {904}, new int[] {0}, new int[] {0});
            JagInterface special = fakeInterface(904, 3);
            special.width = 156;
            special.height = 23;
            special.anInt289 = 1;
            special.tooltip = "Use @gre@Special Attack";
            layer(1, new int[0], new int[0], new int[0]);
            layer(3213, new int[0], new int[0], new int[0]);

            for (boolean resizable : new boolean[] {false, true}) {
                Fixture fixture = new Fixture(resizable, true);
                String mode = resizable ? "resizable" : "fixed";
                client game = fixture.game;
                game.tabId = CombatPanel.TAB;
                game.anIntArray1081[CombatPanel.TAB] = tab.id;
                game.anInt1089 = -1;
                CombatPanel panel = game.combatPanel();
                check(panel != null && panel.styles().size() == 2, "the combat tab shows the panel in " + mode);

                hover(fixture, inside(game, panel, 1));
                check(game.anInt1183 == 2, "a style is one option in " + mode);
                checkButtonClick(fixture, 902, "the second style in " + mode);
                check(game.localVarps[CombatPanel.STYLE_VARP] == 1, "a style is chosen at once in " + mode);

                bar.aBoolean219 = false;
                game.receiveVarp(300, 750);
                check(game.combatPanelState(panel).specialEnergy == 75 && game.combatPanelState(panel).style == 1
                        && game.combatPanelState(panel).autoRetaliate,
                        "the panel has the energy the server sent, before any status orb is drawn, in " + mode);
                hover(fixture, inside(game, panel, CombatPanel.SPECIAL_ATTACK));
                checkButtonClick(fixture, 904, "the special attack in " + mode);
                Point barPoint = inside(game, panel, CombatPanel.SPECIAL_ATTACK);
                bar.aBoolean219 = true;
                hover(fixture, barPoint);
                check(game.anInt1183 == 1, "a hidden special bar offers nothing in " + mode);

                Point retaliate = inside(game, panel, CombatPanel.AUTO_RETALIATE);
                for (int setting : new int[] {1, 0}) {
                    hover(fixture, retaliate);
                    check(rows(game).get(game.anInt1183 - 1).equals("Auto retaliate"), "auto retaliate in " + mode);
                    game.anInt1146 = 1;
                    game.aBoolean1181 = false;
                    checkButtonClick(fixture, setting == 1 ? CombatPanel.AUTO_RETALIATE_OFF_BUTTON
                            : CombatPanel.AUTO_RETALIATE_ON_BUTTON, "auto retaliate in " + mode);
                    check(game.localVarps[CombatPanel.AUTO_RETALIATE_VARP] == setting && game.aBoolean1181
                            && game.anInt1146 == 0, "auto retaliate changes at once and redraws the panel in " + mode);
                }

                game.tabId = 3;
                hover(fixture, retaliate);
                check(game.anInt1183 == 1 && game.combatPanel() == null, "another tab has no combat options in " + mode);
                game.tabId = CombatPanel.TAB;
                game.anInt1089 = 3213;
                hover(fixture, retaliate);
                check(game.anInt1183 == 1, "nor does an interface over the side panel in " + mode);
                game.anInt1089 = -1;
                game.anIntArray1081[CombatPanel.TAB] = 1;
                hover(fixture, retaliate);
                check(game.anInt1183 == 1, "nor a spell list on the combat tab in " + mode);
            }
        } finally {
            JagInterface.interfaces = previous;
            Varp.varpTable = previousVarps;
        }
    }

    /** The middle of an element of the combat options on the screen. */
    private static Point inside(client game, CombatPanel panel, int element) {
        Rectangle bounds = panel.bounds(element);
        return new Point(game.layout.inventory.x + bounds.x + bounds.width / 2,
                game.layout.inventory.y + bounds.y + bounds.height / 2);
    }

    /** An interface layer of the side panel's size with children at the given places. */
    private static JagInterface layer(int id, int[] children, int[] x, int[] y) {
        JagInterface layer = fakeInterface(id, 0);
        layer.width = 190;
        layer.height = 261;
        layer.anIntArray258 = children;
        layer.anIntArray232 = x;
        layer.anIntArray276 = y;
        return layer;
    }

    /** Left clicks the menu built for the current mouse position and checks the button click it sends. */
    private static void checkButtonClick(Fixture fixture, int button, String message) throws Exception {
        int position = fixture.game.outBuffer.position;
        fixture.game.anInt28 = 1;
        fixture.game.updateMouseClicks();
        checkSentButton(fixture, position, button, message);
    }

    private static void checkSentButton(Fixture fixture, int position, int button, String message) {
        byte[] sent = fixture.game.outBuffer.buffer;
        check(fixture.game.outBuffer.position == position + 3 && (sent[position + 1] & 0xff) == button >> 8
                        && (sent[position + 2] & 0xff) == (button & 0xff),
                message + " sends button " + button);
    }

    /**
     * Hovering the compass offers "Face North" in both layouts; a left click turns the camera north without walking,
     * and a right click opens the menu beside the compass.
     */
    private static void compassInput() throws Exception {
        for (boolean resizable : new boolean[] {false, true}) {
            for (boolean orbs : new boolean[] {false, true}) {
                Fixture fixture = new Fixture(resizable, orbs);
                fixture.game.loginScreenFont = new JagFont(new InputFontArchive(), "fixture", false);
                ClientLayout layout = fixture.game.layout;
                client.thisPlayer = new Player();
                client.thisPlayer.unitX = 50 * 128 + 64;
                client.thisPlayer.unitY = 50 * 128 + 64;
                client.thisPlayer.walkingQueueX[0] = 50;
                client.thisPlayer.walkingQueueY[0] = 50;
                fixture.game.minimapState = 0;
                String mode = (resizable ? "resizable" : "fixed") + (orbs ? " with orbs" : "");

                // inside the rectangle the fixed minimap accepts clicks in, so a missing guard would walk
                Point compass = new Point(layout.minimap.x + 28, layout.minimap.y + 16);
                check(layout.isOverCompass(compass.x, compass.y) && !layout.isInViewport(compass.x, compass.y),
                        "the compass is its own target in " + mode);
                check(!layout.isOverCompass(layout.minimap.x + 98, layout.minimap.y + 80),
                        "the middle of the minimap is not the compass in " + mode);
                int mx = layout.minimap.x, my = layout.minimap.y;
                check(layout.isOverCompass(mx + 16, my + 16) && layout.isOverCompass(mx + 1, my + 16)
                                && layout.isOverCompass(mx + 16, my + 32) && layout.isOverCompass(mx + 32, my + 16),
                        "the whole drawn compass picks it in " + mode);
                check(!layout.isOverCompass(mx + 16, my + 34) && !layout.isOverCompass(mx + 34, my + 16)
                                && !layout.isOverCompass(mx, my) && !layout.isOverCompass(mx + 32, my + 32),
                        "points outside the compass circle do not pick it in " + mode);
                Point physical = fixture.ui == null ? compass
                        : fixture.ui.toScreen(compass.x, compass.y, ResizableUi.MINIMAP);
                check(fixture.ui == null || fixture.ui.panelAt(physical.x, physical.y) == ResizableUi.MINIMAP,
                        "the resizable compass takes input with the minimap in " + mode);

                fixture.game.anInt1252 = 700;
                fixture.game.anInt1253 = 12;
                fixture.game.anInt1255 = 30;
                fixture.game.anInt916 = -40;
                fixture.game.aBoolean1265 = false;
                fixture.game.anInt1146 = 1;
                fixture.sample(physical, physical);
                fixture.game.generateContextOptions(-521);
                check(fixture.game.anInt1183 == 2 && fixture.game.rightClickOptions[1].equals("Face North"),
                        "hovering the compass offers only Face North in " + mode);

                int position = fixture.game.outBuffer.position;
                fixture.game.anInt28 = 1;
                fixture.game.updateMouseClicks();
                fixture.game.updateMinimapClick();
                check(fixture.game.anInt1252 == 0 && fixture.game.anInt1253 == 0,
                        "clicking the compass turns the camera north and stops it turning in " + mode);
                check(fixture.game.anInt1255 == 0 && fixture.game.anInt916 == 0,
                        "facing north lines the world and the minimap up with the compass in " + mode);
                check(fixture.game.aBoolean1265, "facing north reports the camera like the arrow keys in " + mode);
                check(fixture.game.walkCalls == 0, "clicking the compass never walks in " + mode);
                check(fixture.game.outBuffer.position == position, "facing north sends nothing at once in " + mode);
                check(fixture.game.anInt1146 == 0, "facing north clears a selected item like other actions in " + mode);

                fixture.game.anInt1252 = 700;
                fixture.game.anInt28 = 2;
                fixture.game.generateContextOptions(-521);
                fixture.game.updateMouseClicks();
                check(fixture.game.isContextMenuActive && fixture.game.anInt1304 == ClientLayout.AREA_VIEWPORT,
                        "right clicking the compass opens its menu in " + mode);
                int itemY = fixture.game.anInt1306 + 31 + (fixture.game.anInt1183 - 1 - 1) * 15 - 5;
                Point item = new Point(layout.viewport.x + fixture.game.anInt1305 + 10, layout.viewport.y + itemY);
                fixture.sample(item, item);
                fixture.game.anInt28 = 1;
                fixture.game.updateMouseClicks();
                check(!fixture.game.isContextMenuActive && fixture.game.anInt1252 == 0,
                        "choosing Face North from the menu turns the camera north in " + mode);

                if (!resizable) {
                    Point below = new Point(mx + 28, my + 34);
                    check(!layout.isOverCompass(below.x, below.y) && layout.statusOrbOver(below.x, below.y) == -1,
                            "the point below the compass is plain minimap in " + mode);
                    fixture.sample(below, below);
                    fixture.game.anInt28 = 1;
                    fixture.game.updateMinimapClick();
                    check(fixture.game.walkCalls == 1,
                            "just below the compass the fixed minimap walks, so the compass guard matters in " + mode);
                }

                if (orbs) {
                    // the compact newer hitpoints ring is drawn over the bottom rim of the compass, so it takes the
                    // mouse there
                    StatusOrbs.useArtworkLayout(true);
                    try {
                        Point both = null;
                        for (int y = my; y < my + 40 && both == null; y++) {
                            for (int x = mx - 10; x < mx + 40; x++) {
                                if (layout.statusOrbOver(x, y) == StatusOrbs.HITPOINTS && layout.isOverCompass(x, y)) {
                                    both = new Point(x, y);
                                    break;
                                }
                            }
                        }
                        if (layout.spaciousOrbs) {
                            check(both == null, "the spacious hitpoints ring leaves the compass clear in " + mode);
                        } else {
                            check(both != null, "the compact hitpoints ring reaches the compass rim in " + mode);
                            physical = fixture.ui == null ? both
                                    : fixture.ui.toScreen(both.x, both.y, ResizableUi.ORBS);
                            fixture.sample(physical, physical);
                            fixture.game.generateContextOptions(-521);
                            check(fixture.game.anInt1183 == 1,
                                    "the orb over the compass rim hides Face North in " + mode);
                        }
                    } finally {
                        StatusOrbs.useArtworkLayout(false);
                    }
                }
            }
        }
    }

    /**
     * The experience counter shows its numbers while the mouse is over it, in both layouts, and nothing while a menu or
     * an interface is open, the drops are hidden or the tooltips are off.
     */
    private static void xpCounterTooltip() throws Exception {
        boolean shown = client.settings.xpDrops, tooltips = client.settings.skillTooltips;
        try {
            client.settings.skillTooltips = true;
            for (boolean resizable : new boolean[] {false, true}) {
                Fixture fixture = new Fixture(resizable, true);
                client game = fixture.game;
                game.loginScreenFont = new JagFont(new InputFontArchive(), "fixture", false);
                game.loadingStage = 2;
                game.anInt1169 = -1;
                game.isContextMenuActive = false;
                game.xpDrops.setEnabled(true);
                game.xpDrops.experienceChanged(0, 0, 0);
                game.xpDrops.experienceChanged(0, 40, 0);
                game.xpDrops.counter.setMode(XpCounter.TOTAL);
                game.xpDrops.counter.setBar(true);
                String mode = resizable ? "resizable" : "fixed";
                int left = game.layout.viewport.x + game.xpDrops.counter.left(game.xpDropsFont(), game.xpDropsAnchor());
                int top = game.layout.viewport.y + 4;
                Point box = new Point(left + 3, top + 3), bar = new Point(left + 3, top + 30);
                fixture.sample(box, box);
                String[] lines = game.xpCounterTooltipLines();
                check(lines != null && lines.length == 1 && lines[0].equals("Total XP: 40"), "the box's tooltip in " + mode);
                Point beside = new Point(left - 1, top + 3);
                fixture.sample(beside, beside);
                check(game.xpCounterTooltipLines() == null, "no tooltip beside the counter in " + mode);
                fixture.sample(bar, bar);
                lines = game.xpCounterTooltipLines();
                check(lines != null && lines.length == 4 && lines[0].equals("Attack XP: 40"), "the bar's tooltip in " + mode);

                game.isContextMenuActive = true;
                check(game.xpCounterTooltipLines() == null, "no tooltip under a menu in " + mode);
                game.isContextMenuActive = false;
                game.anInt1169 = 5292;
                check(game.xpCounterTooltipLines() == null, "no tooltip under an interface in " + mode);
                game.anInt1169 = -1;
                client.settings.skillTooltips = false;
                check(game.xpCounterTooltipLines() == null, "no tooltip while tooltips are off in " + mode);
                client.settings.skillTooltips = true;
                game.xpDrops.setEnabled(false);
                check(game.xpCounterTooltipLines() == null, "no tooltip of a hidden counter in " + mode);
                game.xpDrops.setEnabled(true);
                check(game.xpCounterTooltipLines() != null, "the tooltip comes back in " + mode);
            }
        } finally {
            client.settings.xpDrops = shown;
            client.settings.skillTooltips = tooltips;
        }
    }

    /**
     * The XP drops button beside the compass offers Hide or Show (its left click) and Setup in both layouts, with and
     * without the orbs. A left click switches the drops without walking or sending anything, and choosing Setup from its
     * menu opens the options tab at the XP drops page.
     */
    private static void xpButtonInput() throws Exception {
        boolean previous = client.settings.xpDrops;
        try {
            for (boolean resizable : new boolean[] {false, true}) {
                for (boolean orbs : new boolean[] {false, true}) {
                    Fixture fixture = new Fixture(resizable, orbs);
                    fixture.game.loginScreenFont = new JagFont(new InputFontArchive(), "fixture", false);
                    ClientLayout layout = fixture.game.layout;
                    client.thisPlayer = new Player();
                    client.thisPlayer.unitX = 50 * 128 + 64;
                    client.thisPlayer.unitY = 50 * 128 + 64;
                    client.thisPlayer.walkingQueueX[0] = 50;
                    client.thisPlayer.walkingQueueY[0] = 50;
                    fixture.game.minimapState = 0;
                    String mode = (resizable ? "resizable" : "fixed") + (orbs ? " with orbs" : "");

                    Point button = new Point(layout.xpButton.x + MinimapButton.SIZE / 2,
                            layout.xpButton.y + MinimapButton.SIZE / 2);
                    check(layout.isOverXpButton(button.x, button.y) && !layout.isInViewport(button.x, button.y)
                                    && !layout.isOverCompass(button.x, button.y)
                                    && layout.statusOrbOver(button.x, button.y) == -1,
                            "the XP drops button is its own target in " + mode);
                    Point physical = fixture.ui == null ? button
                            : fixture.ui.toScreen(button.x, button.y, ResizableUi.ORBS);
                    check(fixture.ui == null || fixture.ui.panelAt(physical.x, physical.y) == ResizableUi.ORBS,
                            "the resizable button takes input with the orbs in " + mode);

                    fixture.game.setXpDrops(true);
                    fixture.game.anInt1146 = 1;
                    fixture.sample(physical, physical);
                    fixture.game.generateContextOptions(-521);
                    check(fixture.game.anInt1183 == 3
                                    && fixture.game.rightClickOptions[2].equals("Hide @gre@XP drops")
                                    && fixture.game.rightClickOptions[1].equals("Setup @gre@XP drops"),
                            "hovering the button offers only its own rows in " + mode);
                    int position = fixture.game.outBuffer.position;
                    fixture.game.anInt28 = 1;
                    fixture.game.updateMouseClicks();
                    fixture.game.updateMinimapClick();
                    check(!fixture.game.xpDrops.enabled() && !client.settings.xpDrops,
                            "clicking the button hides the drops in " + mode);
                    check(fixture.game.walkCalls == 0 && fixture.game.outBuffer.position == position,
                            "clicking the button never walks or sends anything in " + mode);
                    check(fixture.game.anInt1146 == 0, "the button clears a selected item like other actions in " + mode);
                    fixture.game.generateContextOptions(-521);
                    check(fixture.game.rightClickOptions[2].equals("Show @gre@XP drops"),
                            "the left click shows the drops again once they are hidden in " + mode);

                    fixture.game.tabId = 3;
                    fixture.game.anInt28 = 2;
                    fixture.game.generateContextOptions(-521);
                    fixture.game.updateMouseClicks();
                    check(fixture.game.isContextMenuActive && fixture.game.anInt1304 == ClientLayout.AREA_VIEWPORT,
                            "right clicking the button opens its menu beside it in " + mode);
                    // Setup is the second row from the top of the menu
                    int itemY = fixture.game.anInt1306 + 31 + 15 - 5;
                    Point item = new Point(layout.viewport.x + fixture.game.anInt1305 + 10, layout.viewport.y + itemY);
                    fixture.sample(item, item);
                    fixture.game.anInt28 = 1;
                    fixture.game.updateMouseClicks();
                    check(!fixture.game.isContextMenuActive && fixture.game.tabId == client.OPTIONS_TAB
                                    && fixture.game.optionsPanel().page().title.equals(OptionsPages.XP_DROPS),
                            "choosing Setup opens the options tab at the XP drops page in " + mode);
                    check(!fixture.game.xpDrops.enabled(), "choosing Setup leaves the drops as they were in " + mode);
                }
            }
        } finally {
            client.settings.xpDrops = previous;
        }
    }

    /**
     * The world map button below the minimap offers Open (its left click) and Pop out in both layouts. A left click
     * opens the map without walking or sending anything, clicks on the open map never reach the game, and Esc closes
     * it.
     */
    private static void worldMapButtonInput() throws Exception {
        for (boolean resizable : new boolean[] {false, true}) {
            for (boolean orbs : new boolean[] {false, true}) {
                Fixture fixture = new Fixture(resizable, orbs);
                fixture.game.loginScreenFont = new JagFont(new InputFontArchive(), "fixture", false);
                ClientLayout layout = fixture.game.layout;
                client.thisPlayer = new Player();
                client.thisPlayer.unitX = 50 * 128 + 64;
                client.thisPlayer.unitY = 50 * 128 + 64;
                client.thisPlayer.walkingQueueX[0] = 50;
                client.thisPlayer.walkingQueueY[0] = 50;
                fixture.game.minimapState = 0;
                fixture.game.topLeftTileX = 3150;
                fixture.game.topLeftTileY = 3150;
                fixture.game.worldMap = new WorldMap(new WorldMapCache(new WorldMapCache.Source() {
                    public boolean exists(int regionX, int regionY) {
                        return false;
                    }

                    public byte[] terrain(int regionX, int regionY) {
                        return null;
                    }

                    public byte[] locs(int regionX, int regionY) {
                        return null;
                    }
                }, null), WorldMapView.areas(new int[] {50 << 8 | 50}));
                fixture.game.worldMap.update(3200.5, 3200.5);
                String mode = (resizable ? "resizable" : "fixed") + (orbs ? " with orbs" : "");

                Point button = new Point(layout.worldMapButton.x + MinimapButton.WORLD_MAP_SIZE / 2,
                        layout.worldMapButton.y + MinimapButton.WORLD_MAP_SIZE / 2);
                check(layout.isOverWorldMapButton(button.x, button.y) && !layout.isInViewport(button.x, button.y)
                                && !layout.isOverXpButton(button.x, button.y)
                                && layout.statusOrbOver(button.x, button.y) == -1,
                        "the world map button is its own target in " + mode);
                Point physical = fixture.ui == null ? button
                        : fixture.ui.toScreen(button.x, button.y, ResizableUi.ORBS);
                check(fixture.ui == null || fixture.ui.panelAt(physical.x, physical.y) == ResizableUi.ORBS,
                        "the resizable button takes input with the orbs in " + mode);

                fixture.sample(physical, physical);
                fixture.game.generateContextOptions(-521);
                check(fixture.game.anInt1183 == 3
                                && fixture.game.rightClickOptions[2].equals("Open @gre@World Map")
                                && fixture.game.rightClickOptions[1].equals("Pop out @gre@World Map"),
                        "hovering the button offers only its own rows in " + mode);
                fixture.game.anInt28 = 2;
                fixture.game.updateMouseClicks();
                check(fixture.game.isContextMenuActive && fixture.game.anInt1304 == ClientLayout.AREA_VIEWPORT,
                        "right clicking the button opens its menu beside it in " + mode);
                fixture.game.isContextMenuActive = false;

                int position = fixture.game.outBuffer.position;
                fixture.game.anInt1146 = 1;
                fixture.game.anInt28 = 1;
                fixture.game.updateClicks();
                check(fixture.game.worldMapOpen(), "clicking the button opens the map in " + mode);
                check(fixture.game.walkCalls == 0 && fixture.game.outBuffer.position == position,
                        "clicking the button never walks or sends anything in " + mode);
                check(fixture.game.anInt1146 == 0, "opening the map drops a selected item in " + mode);
                check(fixture.game.worldMap.view().centreX() == 3200.5, "the map opens on the player in " + mode);

                // clicks on the open map over the minimap and the game view, where they would walk
                Point minimap = new Point(layout.minimap.x + 98, layout.minimap.y + 100);
                Point world = new Point(layout.viewport.x + 200, layout.viewport.y + 150);
                for (Point spot : new Point[] {minimap, world}) {
                    Point screen = fixture.ui == null ? spot : fixture.ui.toScreen(spot.x, spot.y, ClientLayout.AREA_VIEWPORT);
                    fixture.sample(screen, screen);
                    fixture.game.generateContextOptions(-521);
                    fixture.game.anInt28 = 1;
                    fixture.game.anInt21 = 0;
                    fixture.game.updateClicks();
                }
                check(fixture.game.walkCalls == 0 && fixture.game.outBuffer.position == position,
                        "clicks on the open map never walk or send anything in " + mode);
                fixture.game.keyStatus[1] = 1;
                check(!fixture.game.cameraKeyHeld(1), "a held arrow key does not turn the camera behind the map in " + mode);
                fixture.game.keyStatus[1] = 0;

                fixture.game.inputBuffer[fixture.game.anInt35] = 27;
                fixture.game.anInt35 = fixture.game.anInt35 + 1 & 0x7f;
                fixture.game.updateChatbox();
                check(!fixture.game.worldMapOpen(), "Esc closes the map in " + mode);
                Point screen = fixture.ui == null ? minimap : fixture.ui.toScreen(minimap.x, minimap.y, ResizableUi.MINIMAP);
                fixture.sample(screen, screen);
                fixture.game.generateContextOptions(-521);
                fixture.game.anInt28 = 1;
                fixture.game.updateClicks();
                check(fixture.game.walkCalls == 1, "once the map is closed the same minimap click walks in " + mode);

                // Ctrl+M opens and closes the map once per press, and logging out closes it
                fixture.game.keyCodeHeld[KeyEvent.VK_CONTROL] = true;
                fixture.game.keyCodeHeld[KeyEvent.VK_M] = true;
                fixture.game.updateWorldMap();
                check(fixture.game.worldMapOpen(), "Ctrl+M opens the map in " + mode);
                fixture.game.updateWorldMap();
                check(fixture.game.worldMapOpen(), "holding Ctrl+M does not close it again in " + mode);
                fixture.game.keyCodeHeld[KeyEvent.VK_M] = false;
                fixture.game.updateWorldMap();
                fixture.game.keyCodeHeld[KeyEvent.VK_M] = true;
                fixture.game.updateWorldMap();
                check(!fixture.game.worldMapOpen(), "pressing Ctrl+M again closes it in " + mode);
                fixture.game.keyCodeHeld[KeyEvent.VK_CONTROL] = false;
                fixture.game.keyCodeHeld[KeyEvent.VK_M] = false;
                fixture.game.openWorldMap();
                fixture.game.isLoggedIn = false;
                fixture.game.updateWorldMap();
                check(!fixture.game.worldMapOpen(), "logging out closes the map in " + mode);
                fixture.game.openWorldMap();
                check(!fixture.game.worldMapOpen(), "the map does not open on the login screen in " + mode);
                fixture.game.isLoggedIn = true;
            }
        }
    }

    /**
     * Reads the special energy from a combat tab built like the cache's: a bar holding the "Use Special Attack" button,
     * the full bar model and ten meter segments, then from the server's energy varp once it arrives.
     */
    private static void specialEnergySources() throws Exception {
        JagInterface[] previousInterfaces = JagInterface.interfaces;
        Varp[] previousVarps = Varp.varpTable;
        try {
            JagInterface.interfaces = new JagInterface[920];
            Varp.varpTable = new Varp[725];
            Varp.varpTable[300] = new Varp();
            fakeInterface(900, 0).anIntArray258 = new int[] {901};
            JagInterface bar = fakeInterface(901, 0);
            bar.anIntArray258 = new int[] {902, 903, 904, 905, 906, 907, 908, 909, 910, 911, 912, 913};
            JagInterface button = fakeInterface(902, 3);
            button.anInt289 = 1;
            button.tooltip = "Use @gre@Special Attack";
            for (int id = 903; id <= 913; id++) fakeInterface(id, 6);
            for (int id = 904; id < 910; id++) JagInterface.interfaces[id].anInt228 = 500;

            Fixture fixture = new Fixture(false, true);
            Field energy = client.class.getDeclaredField("specialEnergy");
            Field specialButton = client.class.getDeclaredField("specialAttackButton");
            energy.setAccessible(true);
            specialButton.setAccessible(true);
            fixture.game.anIntArray1081[0] = 900;
            fixture.game.updateSpecialAttackBar();
            check(specialButton.getInt(fixture.game) == 902 && energy.getInt(fixture.game) == 60,
                    "without the energy varp the energy is counted from the moved bar segments");

            fixture.game.receiveVarp(300, 750);
            fixture.game.updateSpecialAttackBar();
            check(energy.getInt(fixture.game) == 75, "once the server sends the energy varp it wins over the bar");

            bar.aBoolean219 = true;
            fixture.game.receiveVarp(300, 400);
            fixture.game.updateSpecialAttackBar();
            check(energy.getInt(fixture.game) == 40 && specialButton.getInt(fixture.game) == -1,
                    "the energy varp stays current while the weapon shows no special bar");

            fixture.game.receiveVarp(300, 5000);
            fixture.game.updateSpecialAttackBar();
            check(energy.getInt(fixture.game) == 100, "an out of range energy varp is clamped");
        } finally {
            JagInterface.interfaces = previousInterfaces;
            Varp.varpTable = previousVarps;
        }
    }

    private static JagInterface fakeInterface(int id, int type) {
        JagInterface inter = new JagInterface();
        inter.id = id;
        inter.type = type;
        JagInterface.interfaces[id] = inter;
        return inter;
    }

    private static void loginAndFullscreenInput() throws Exception {
        Fixture fixture = new Fixture(true);
        Point physical = new Point(fixture.ui.inventoryBounds.x + 60, fixture.ui.inventoryBounds.y + 70);
        fixture.game.isLoggedIn = false;
        fixture.sample(physical, physical);
        fixture.assertMapped(physical, physical, "login input bypasses gameplay panel transforms");
        check(fixture.game.inputOffsetX() == (client.clientWidth - client.REGULAR_WIDTH) / 2
                        && fixture.game.inputOffsetY() == (client.clientHeight - client.REGULAR_HEIGHT) / 2,
                "resizable login retains its original centered input offset");
        fixture.game.isLoggedIn = true;
        fixture.game.anInt1053 = 123;
        fixture.sample(physical, physical);
        fixture.assertMapped(physical, physical, "fullscreen interfaces bypass panel input transforms");
        fixture.game.anInt1053 = -1;
        fixture.sample(physical, physical);
        Point logical = fixture.ui.toLogical(physical.x, physical.y, ClientLayout.AREA_INVENTORY);
        fixture.assertMapped(logical, logical, "closing a fullscreen interface restores native panel input");
    }

    private static void dragOwnership() throws Exception {
        Fixture fixture = new Fixture(true);
        Point overChat = new Point(fixture.ui.chatboxBounds.x + 100, fixture.ui.chatboxBounds.y + 40);
        Point overInventory = new Point(fixture.ui.inventoryBounds.x + 80, fixture.ui.inventoryBounds.y + 90);
        int[] dragTypes = {1, 2, 3};
        int[] panelCodes = {ClientLayout.AREA_VIEWPORT, ClientLayout.AREA_INVENTORY, ClientLayout.AREA_CHATBOX};
        for (int index = 0; index < dragTypes.length; index++) {
            fixture.game.anInt1113 = dragTypes[index];
            fixture.game.isContextMenuActive = true;
            fixture.game.anInt1304 = ClientLayout.AREA_CHATBOX;
            Point logicalMouse = fixture.ui.toLogical(overChat.x, overChat.y, panelCodes[index]);
            Point logicalClick = fixture.ui.toLogical(overInventory.x, overInventory.y, panelCodes[index]);
            fixture.sample(overChat, overInventory);
            fixture.assertMapped(logicalMouse, logicalClick, "drag type " + dragTypes[index] + " owns its input space");
            fixture.game.updateMouseInput();
            fixture.assertMapped(logicalMouse, logicalClick, "repeated drag sampling remains stable across panels");
        }
        fixture.game.anInt1113 = 0;
        fixture.game.isContextMenuActive = false;
        fixture.sample(overChat, overInventory);
        fixture.assertMapped(fixture.ui.toLogical(overChat.x, overChat.y, ClientLayout.AREA_CHATBOX),
                fixture.ui.toLogical(overInventory.x, overInventory.y, ClientLayout.AREA_INVENTORY),
                "ending a drag restores independent hover and click panel mapping");
    }

    private static void menuOwnership() throws Exception {
        Fixture fixture = new Fixture(true);
        Point overInventory = new Point(fixture.ui.inventoryBounds.x + 50, fixture.ui.inventoryBounds.y + 60);
        fixture.game.isContextMenuActive = true;
        fixture.game.anInt1304 = ClientLayout.AREA_VIEWPORT;
        fixture.sample(overInventory, overInventory);
        fixture.assertMapped(overInventory, overInventory, "world context menu stays unscaled over displayed panels");
        Point outside = new Point(600, 250);
        for (int area : new int[] {ClientLayout.AREA_INVENTORY, ClientLayout.AREA_CHATBOX}) {
            fixture.game.anInt1304 = area;
            fixture.sample(outside, outside);
            Point logical = fixture.ui.toLogical(outside.x, outside.y, area);
            fixture.assertMapped(logical, logical, "panel context menu keeps its inverse transform outside the panel");
        }
        fixture.game.anInt1113 = 2;
        fixture.sample(new Point(-1, -1), outside);
        check(fixture.game.mouseX == -1 && fixture.game.mouseY == -1,
                "mouse-exit sentinel survives active menu and drag mapping");
    }

    private static void gameMessageColourMenu() throws Exception {
        ClientSettings previousSettings = client.settings;
        try {
            for (boolean resizable : new boolean[] {false, true}) {
                Fixture fixture = new Fixture(resizable);
                fixture.game.loginScreenFont = new JagFont(new InputFontArchive(), "fixture", false);
                client.settings = new ClientSettings();
                client.settings.coloredGameMessages = true;
                client.settings.save();
                Point logical = new Point(fixture.game.layout.chatbox.x + 100, fixture.game.layout.chatbox.y + 30);
                Point physical = fixture.ui == null ? logical
                        : fixture.ui.toScreen(logical.x, logical.y, ClientLayout.AREA_CHATBOX);
                fixture.sample(physical, physical);
                fixture.game.rightClickOptions[0] = "Cancel";
                fixture.game.anIntArray981[0] = 1016;
                fixture.game.anInt1183 = 1;
                fixture.game.anInt28 = 1;
                fixture.game.updateMouseClicks();
                check(fixture.game.anInt1183 == 1 && client.settings.coloredGameMessages,
                        "an ordinary chatbox left-click neither adds nor toggles the preference");

                fixture.game.anInt28 = 2;
                fixture.game.updateMouseClicks();
                int rows = resizable ? 3 : 2;
                check(fixture.game.isContextMenuActive && fixture.game.anInt1304 == ClientLayout.AREA_CHATBOX
                                && fixture.game.anInt1183 == rows
                                && fixture.game.rightClickOptions[rows - 1].equals("Colored game messages: On"),
                        "right-clicking the normal chatbox opens the colour control in either layout");
                check(!resizable || fixture.game.rightClickOptions[1].equals("Transparent chatbox: Off"),
                        "the resizable chatbox menu also offers the transparent chatbox");
                int action = fixture.game.anIntArray981[rows - 1];
                int menuX = fixture.game.layout.chatbox.x + fixture.game.anInt1305 + 4;
                int menuY = fixture.game.layout.chatbox.y + fixture.game.anInt1306 + 27;
                Point menuLogical = new Point(menuX, menuY);
                Point menuPhysical = fixture.ui == null ? menuLogical
                        : fixture.ui.toScreen(menuX, menuY, ClientLayout.AREA_CHATBOX);
                fixture.sample(menuPhysical, menuPhysical);
                int outputPosition = fixture.game.outBuffer.position;
                fixture.game.aBoolean1240 = false;
                fixture.game.anInt28 = 1;
                fixture.game.updateMouseClicks();
                check(!client.settings.coloredGameMessages && !ClientSettings.load().coloredGameMessages
                                && fixture.game.aBoolean1240 && !fixture.game.isContextMenuActive
                                && fixture.game.outBuffer.position == outputPosition,
                        "selecting the real menu row persists and redraws locally without sending a packet");

                fixture.game.anIntArray981[rows - 1] = action;
                fixture.game.anInt28 = 1;
                fixture.game.updateMouseClicks();
                check(!client.settings.coloredGameMessages,
                        "a stale menu action cannot toggle on a later ordinary left-click");

                if (resizable) {
                    fixture.sample(physical, physical);
                    fixture.game.rightClickOptions[0] = "Cancel";
                    fixture.game.anIntArray981[0] = 1016;
                    fixture.game.anInt1183 = 1;
                    fixture.game.anInt28 = 2;
                    fixture.game.updateMouseClicks();
                    int rowX = fixture.game.layout.chatbox.x + fixture.game.anInt1305 + 4;
                    int rowY = fixture.game.layout.chatbox.y + fixture.game.anInt1306 + 42;
                    Point transparentRow = fixture.ui.toScreen(rowX, rowY, ClientLayout.AREA_CHATBOX);
                    fixture.sample(transparentRow, transparentRow);
                    int position = fixture.game.outBuffer.position;
                    fixture.game.anInt28 = 1;
                    fixture.game.updateMouseClicks();
                    check(client.settings.transparentChatbox && ClientSettings.load().transparentChatbox
                                    && !fixture.game.isContextMenuActive && fixture.game.outBuffer.position == position,
                            "the transparent chatbox row persists locally without sending a packet");
                    client.settings.transparentChatbox = false;
                    client.settings.save();
                }

                for (int overlay = 0; overlay < 6; overlay++) {
                    fixture.game.isContextMenuActive = false;
                    fixture.game.anInt1183 = 1;
                    fixture.game.anInt1053 = overlay == 0 ? 123 : -1;
                    fixture.game.anInt988 = overlay == 1 ? 123 : -1;
                    fixture.game.anInt1191 = overlay == 2 ? 123 : -1;
                    fixture.game.chatboxInterfaceType = overlay == 3 ? 1 : 0;
                    fixture.game.aBoolean866 = overlay == 4;
                    fixture.game.aString1058 = overlay == 5 ? "Continue" : null;
                    fixture.sample(physical, physical);
                    fixture.game.anInt28 = 2;
                    fixture.game.updateMouseClicks();
                    check(fixture.game.anInt1183 == 1 && !client.settings.coloredGameMessages,
                            "chatbox overlays never gain the local colour option");
                }
            }
        } finally {
            client.settings = previousSettings;
        }
    }

    /**
     * With a transparent chatbox and click through on, the chat messages offer the game view's options with the chat
     * line's options below them, open the game view's menu and let the camera be dragged, while the input line keeps
     * the chatbox menu, which can turn click through off. Click through off, an opaque chatbox, a dialogue or an
     * interface in the game view leave the chat messages to the chatbox.
     */
    private static void chatClickThroughMenu() throws Exception {
        ClientSettings previousSettings = client.settings;
        int previousHovered = Model.hoveredCount;
        try {
            Fixture fixture = new Fixture(true);
            InputClient game = fixture.game;
            game.loginScreenFont = new JagFont(new InputFontArchive(), "fixture", false);
            client.settings = new ClientSettings();
            client.settings.transparentChatbox = true;
            client.settings.clickThroughChatbox = true;
            client.settings.coloredGameMessages = true;
            client.settings.save();
            client.thisPlayer = new Player();
            client.thisPlayer.username = "Tester";
            game.aStringArray1298[0] = "hello";
            game.aStringArray1297[0] = "Zezima";
            game.anIntArray1296[0] = 1;
            Model.hoveredCount = 0;
            ClientLayout layout = game.layout;
            // the newest chat line is drawn 70 pixels into the chatbox, the input line 85
            Point line = fixture.ui.toScreen(layout.chatbox.x + 100, layout.chatbox.y + 70, ClientLayout.AREA_CHATBOX);
            Point input = fixture.ui.toScreen(layout.chatbox.x + 100, layout.chatbox.y + 85, ClientLayout.AREA_CHATBOX);
            java.util.List<String> chatRows = java.util.List.of("Cancel", "Add ignore @whi@Zezima", "Add friend @whi@Zezima");

            check(game.chatClickThrough(), "a transparent chatbox with the setting on lets clicks through");
            hover(fixture, line);
            check(rows(game).equals(java.util.List.of("Cancel", "Add ignore @whi@Zezima", "Add friend @whi@Zezima",
                    "Walk here")), "the chat messages offer the game view's options above the chat line's: " + rows(game));
            check(fixture.ui.panelAt(line.x, line.y, game.chatClickThrough()) == ResizableUi.NONE,
                    "models under the chat messages can be picked");
            check(CameraDrag.canStart(game), "a middle drag over the chat messages turns the camera");
            game.anInt28 = 2;
            game.updateMouseClicks();
            check(game.isContextMenuActive && game.anInt1304 == ClientLayout.AREA_VIEWPORT && game.anInt1183 == 4,
                    "right-clicking the chat messages opens the game view's menu without the chatbox settings");

            game.isContextMenuActive = false;
            hover(fixture, input);
            check(game.anInt1183 == 1, "the input line offers no game view options");
            game.anInt28 = 2;
            game.updateMouseClicks();
            check(game.isContextMenuActive && game.anInt1304 == ClientLayout.AREA_CHATBOX
                    && rows(game).equals(java.util.List.of("Cancel", "Click through chatbox: On",
                    "Transparent chatbox: On", "Colored game messages: On")),
                    "right-clicking the input line opens the chatbox menu with the click through row: " + rows(game));
            int menuX = layout.chatbox.x + game.anInt1305 + 4;
            int menuY = layout.chatbox.y + game.anInt1306 + 57;
            Point row = fixture.ui.toScreen(menuX, menuY, ClientLayout.AREA_CHATBOX);
            fixture.sample(row, row);
            int position = game.outBuffer.position;
            game.anInt28 = 1;
            game.updateMouseClicks();
            check(!client.settings.clickThroughChatbox && !ClientSettings.load().clickThroughChatbox
                    && !game.isContextMenuActive && game.outBuffer.position == position,
                    "the click through row turns the setting off and saves it without sending a packet");

            check(!game.chatClickThrough(), "click through off keeps the chat messages");
            hover(fixture, line);
            check(rows(game).equals(chatRows), "with click through off the chat messages offer only the chat line");
            check(fixture.ui.panelAt(line.x, line.y, game.chatClickThrough()) == ClientLayout.AREA_CHATBOX
                    && !CameraDrag.canStart(game), "with click through off the chat messages are the chatbox's");

            client.settings.clickThroughChatbox = true;
            client.settings.transparentChatbox = false;
            hover(fixture, line);
            check(!game.chatClickThrough() && rows(game).equals(chatRows), "an opaque chatbox keeps its clicks");
            client.settings.transparentChatbox = true;
            game.chatboxInterfaceType = 1;
            check(!game.chatClickThrough(), "a prompt in the chatbox keeps its clicks");
            game.chatboxInterfaceType = 0;
            game.anInt1169 = 123;
            check(!game.chatClickThrough(), "an interface open in the game view leaves the chat to the chatbox");
            game.anInt1169 = -1;
            check(game.chatClickThrough(), "click through comes back with the chat messages");
        } finally {
            client.settings = previousSettings;
            Model.hoveredCount = previousHovered;
        }
    }

    /**
     * Right clicking the resizable chat buttons hides the chat and shows it again, the game view takes the hidden chat's
     * place, a mode button first only shows the chat, and a dialogue, a prompt or the chat line bring it back. The fixed
     * layout offers nothing.
     */
    private static void chatCollapseInput() throws Exception {
        Fixture fixture = new Fixture(true);
        InputClient game = fixture.game;
        game.loginScreenFont = new JagFont(new InputFontArchive(), "fixture", false);
        // the game screen already exists, so rebuilding the layout keeps it
        game.chatboxImage_1159 = new JagImageProducer(ClientLayout.CHATBOX_WIDTH, ClientLayout.CHATBOX_HEIGHT, new Canvas());
        client.thisPlayer = new Player();
        game.aStringArray1298[0] = "hello";
        game.aStringArray1297[0] = "Zezima";
        game.anIntArray1296[0] = 1;
        ClientLayout open = game.layout;
        Point strip = new Point(450, open.chatStrip.y + open.chatStrip.height / 2);
        Point line = new Point(open.chatbox.x + 100, open.chatbox.y + 70);
        int position = game.outBuffer.position;

        hover(fixture, line);
        check(rows(game).contains("Add friend @whi@Zezima") && !rows(game).contains("Walk here"),
                "the shown chat offers its lines: " + rows(game));
        rightClick(fixture, strip);
        check(game.isContextMenuActive && game.anInt1304 == ClientLayout.AREA_VIEWPORT
                        && rows(game).equals(java.util.List.of("Cancel", "Hide chatbox"))
                        && game.anInt1306 + game.anInt1308 <= open.viewport.height,
                "right clicking the chat buttons offers to hide the chat, in a menu inside the window: " + rows(game));
        clickTopRow(fixture);
        ClientLayout hidden = game.layout;
        check(game.chatCollapsed && hidden.chatCollapsed && hidden.chatboxBlock.equals(open.chatStrip)
                        && !game.isContextMenuActive && game.outBuffer.position == position,
                "choosing the row hides the chat without sending anything");
        check(resizableUi(game).chatboxBounds.equals(hidden.chatStrip), "the chatbox panel shrinks to the strip");
        Method privateChatY = client.class.getDeclaredMethod("privateChatY");
        privateChatY.setAccessible(true);
        check((int) privateChatY.invoke(game) == hidden.chatStrip.y - 28,
                "split private chat moves down to sit above the strip");
        game.aStringArray1298[1] = "Remove 1 from your offer.";
        game.anIntArray1296[1] = 9;
        check(aboveChat(game).equals(java.util.List.of("Remove 1 from your offer. at 4," + (hidden.chatStrip.y - 29))),
                "a trade notice shows above the strip while the chat is hidden: " + aboveChat(game));
        game.tradeMode = 2;
        check(aboveChat(game).isEmpty(), "a hidden chat keeps trade notices out while trade is off: " + aboveChat(game));
        game.tradeMode = 0;
        hover(fixture, line);
        check(rows(game).equals(java.util.List.of("Cancel", "Walk here")),
                "the game view takes the hidden chat's place: " + rows(game));

        rightClick(fixture, strip);
        check(rows(game).equals(java.util.List.of("Cancel", "Show chatbox")), "the strip offers to show the chat again");
        clickTopRow(fixture);
        check(!game.chatCollapsed && !game.layout.chatCollapsed && game.layout.chatboxBlock.equals(open.chatboxBlock),
                "choosing the row shows the chat again");
        check(aboveChat(game).isEmpty(), "the shown chat holds the trade notice itself: " + aboveChat(game));
        game.aStringArray1298[1] = null;
        game.anIntArray1296[1] = 0;

        game.setChatCollapsed(true);
        game.publicChatMode = 0;
        Point publicButton = new Point(55, 484 + game.layout.chatboxDy);
        fixture.sample(publicButton, publicButton);
        game.anInt28 = 1;
        game.method39(true);
        check(!game.chatCollapsed && game.publicChatMode == 0 && game.outBuffer.position == position,
                "a mode button first shows the hidden chat without changing its mode");
        fixture.sample(publicButton, publicButton);
        game.anInt28 = 1;
        game.method39(true);
        check(game.publicChatMode == 1, "the next click changes the mode");
        game.publicChatMode = 0;
        game.outBuffer.position = position;

        for (int state = 0; state < 6; state++) {
            game.setChatCollapsed(true);
            game.anInt988 = state == 0 ? 123 : -1;
            game.anInt1191 = state == 1 ? 123 : -1;
            game.aString1058 = state == 2 ? "Continue" : null;
            game.chatboxInterfaceType = state == 3 ? 1 : 0;
            game.aBoolean866 = state == 4;
            game.chatActive = state == 5;
            check(game.chatCollapsed, "nothing shows the chat before the next game cycle, state " + state);
            game.showChatWhenNeeded();
            check(!game.chatCollapsed && !game.layout.chatCollapsed,
                    "a dialogue, a prompt or the chat line shows the hidden chat, state " + state);
            rightClick(fixture, strip);
            check(!game.isContextMenuActive && game.anInt1183 == 1,
                    "the chat cannot be hidden while it has something to show, state " + state);
        }
        game.anInt988 = game.anInt1191 = -1;
        game.aString1058 = null;
        game.chatboxInterfaceType = 0;
        game.aBoolean866 = false;
        game.chatActive = false;
        game.setChatCollapsed(true);
        game.showChatWhenNeeded();
        check(game.chatCollapsed, "an idle chatbox stays hidden");
        game.setChatCollapsed(false);

        Fixture fixed = new Fixture(false);
        fixed.game.loginScreenFont = game.loginScreenFont;
        Point fixedStrip = new Point(450, 484);
        rightClick(fixed, fixedStrip);
        check(!fixed.game.isContextMenuActive && fixed.game.anInt1183 == 1, "the fixed chat buttons offer nothing");
        ClientLayout fixedLayout = fixed.game.layout;
        fixed.game.setChatCollapsed(true);
        check(fixed.game.layout == fixedLayout, "the fixed layout keeps its chat");
        fixed.game.anInt988 = 123;
        fixed.game.showChatWhenNeeded();
        check(fixed.game.chatCollapsed && fixed.game.layout == fixedLayout,
                "a dialogue in the fixed layout keeps the choice for the next switch to resizable");
    }

    private static void rightClick(Fixture fixture, Point point) {
        hover(fixture, point);
        fixture.game.anInt28 = 2;
        fixture.game.updateMouseClicks();
    }

    /** Clicks the top row of the open menu, which sits in the game view's area. */
    private static void clickTopRow(Fixture fixture) {
        client game = fixture.game;
        Point row = new Point(game.layout.viewport.x + game.anInt1305 + 10, game.layout.viewport.y + game.anInt1306 + 26);
        fixture.sample(row, row);
        game.anInt28 = 1;
        game.updateMouseClicks();
    }

    private static ResizableUi resizableUi(client game) throws Exception {
        Field field = client.class.getDeclaredField("resizableUi");
        field.setAccessible(true);
        return (ResizableUi) field.get(game);
    }

    private static void hover(Fixture fixture, Point point) {
        fixture.sample(point, point);
        fixture.game.isContextMenuActive = false;
        fixture.game.generateContextOptions(-521);
    }

    private static java.util.List<String> rows(client game) {
        return java.util.Arrays.asList(game.rightClickOptions).subList(0, game.anInt1183);
    }

    private static void scrollbarOwnership() throws Exception {
        Fixture fixture = new Fixture(true);
        Point chatLogical = new Point(fixture.game.layout.chatbox.x + 468, fixture.game.layout.chatbox.y + 38);
        Point chatPhysical = fixture.ui.toScreen(chatLogical.x, chatLogical.y, ClientLayout.AREA_CHATBOX);
        fixture.game.anInt21 = 1;
        fixture.game.anInt1094 = 1;
        fixture.sample(chatPhysical, chatPhysical);
        fixture.game.method42(1000, 0, new JagInterface(), (byte) 102, 38, 2, 468, 77, 463);
        check(fixture.game.aBoolean1127, "actual scrollbar consumer captures a held thumb drag");
        Point overInventory = new Point(fixture.ui.inventoryBounds.x + 80, fixture.ui.inventoryBounds.y + 100);
        fixture.sample(overInventory, chatPhysical);
        fixture.assertMapped(fixture.ui.toLogical(overInventory.x, overInventory.y, ClientLayout.AREA_CHATBOX),
                chatLogical, "held scrollbar retains chat coordinates when pointer crosses into inventory");
        fixture.game.anInt21 = 0;
        fixture.sample(overInventory, chatPhysical);
        fixture.assertMapped(fixture.ui.toLogical(overInventory.x, overInventory.y, ClientLayout.AREA_INVENTORY),
                chatLogical, "releasing the scrollbar restores normal pointer mapping");
    }

    private static void panelPresentation() throws Exception {
        Method drawPanel = client.class.getDeclaredMethod("drawPanel", JagImageProducer.class, Rectangle.class, int.class);
        drawPanel.setAccessible(true);
        final int background = 0x193a52;
        for (boolean resizable : new boolean[] {false, true}) {
            Fixture fixture = new Fixture(resizable);
            Rectangle[] areas = {fixture.game.layout.inventory, fixture.game.layout.chatbox, fixture.game.layout.minimap};
            int[] owners = {ClientLayout.AREA_INVENTORY, ClientLayout.AREA_CHATBOX, ResizableUi.MINIMAP};
            for (int component = 0; component < areas.length; component++) {
                Rectangle area = areas[component];
                JagImageProducer panel = new JagImageProducer(area.width, area.height, new Canvas());
                for (int y = 0; y < area.height; y++) {
                    for (int x = 0; x < area.width; x++) {
                        panel.pixels[y * area.width + x] = ((x / 8 + y / 8) & 1) == 0
                                ? 0 : 0x683319 + component * 0x102030;
                    }
                }
                int[] original = panel.pixels.clone();
                BufferedImage screen = new BufferedImage(client.clientWidth, client.clientHeight, BufferedImage.TYPE_INT_RGB);
                Graphics2D graphics = screen.createGraphics();
                graphics.setColor(new Color(background));
                graphics.fillRect(0, 0, screen.getWidth(), screen.getHeight());
                fixture.game.graphics = graphics;
                if (resizable) fixture.ui.beginFrame();
                drawPanel.invoke(fixture.game, panel, area, resizable ? ClientLayout.OPAQUE : 128);
                if (resizable) {
                    check((screen.getRGB(area.x + 10, area.y + 10) & 0xffffff) == background,
                            "resizable drawPanel stages components before the final masked presentation");
                    fixture.ui.present(graphics);
                    int margin = component == 2 ? 24 : 3;
                    for (int y = margin; y < area.height - margin; y += 8) {
                        for (int x = margin; x < area.width - margin; x += 8) {
                            if (component == 2 && !minimapInterior(x, y)) continue;
                            Point shown = fixture.ui.toScreen(area.x + x, area.y + y, owners[component]);
                            check((screen.getRGB(shown.x, shown.y) & 0xffffff) == original[y * area.width + x],
                                    "actual resizable drawPanel retains the original pixel size and position");
                        }
                    }
                    if (component == 2) {
                        for (Point outside : new Point[] {new Point(0, 80), new Point(171, 0), new Point(171, 155)}) {
                            Point shown = fixture.ui.toScreen(area.x + outside.x, area.y + outside.y, owners[component]);
                            check((screen.getRGB(shown.x, shown.y) & 0xffffff) == background,
                                    "the circular minimap leaves the world visible outside its outline");
                        }
                    }
                    check((screen.getRGB(400, 250) & 0xffffff) == background,
                            "resizable panel presentation leaves the world untouched");
                } else {
                    for (int y = 0; y < screen.getHeight(); y++) {
                        for (int x = 0; x < screen.getWidth(); x++) {
                            int expected = area.contains(x, y)
                                    ? original[(y - area.y) * area.width + x - area.x] : background;
                            check((screen.getRGB(x, y) & 0xffffff) == expected,
                                    "fixed drawPanel stays exactly unscaled and opaque, including black source pixels");
                        }
                    }
                }
                graphics.dispose();
                check(Arrays.equals(original, panel.pixels), "actual presentation never alters original panel pixels");
            }
        }
    }

    private static void awtInputCapture() throws Exception {
        Fixture fixture = new Fixture(true);
        Point physical = new Point(fixture.ui.inventoryBounds.x + 100, fixture.ui.inventoryBounds.y + 80);
        fixture.game.mouseMoved(mouse(fixture.game, MouseEvent.MOUSE_MOVED, physical, MouseEvent.NOBUTTON));
        check(fixture.game.screenMouseX == physical.x && fixture.game.screenMouseY == physical.y,
                "AWT movement stores physical coordinates before game-thread mapping");
        fixture.game.screenClickX = physical.x;
        fixture.game.screenClickY = physical.y;
        fixture.game.updateMouseInput();
        Point logical = fixture.ui.toLogical(physical.x, physical.y, ClientLayout.AREA_INVENTORY);
        fixture.assertMapped(logical, logical, "game-thread sampling maps captured AWT movement");
        fixture.game.mousePressed(mouse(fixture.game, MouseEvent.MOUSE_PRESSED, physical, MouseEvent.BUTTON1));
        fixture.game.sampleMouseButtons();
        check(fixture.game.screenClickX == physical.x && fixture.game.screenClickY == physical.y
                        && fixture.game.anInt28 == 1 && fixture.game.anInt21 == 1,
                "AWT press retains the physical press for the game-thread click snapshot");
        fixture.game.mouseReleased(mouse(fixture.game, MouseEvent.MOUSE_RELEASED, physical, MouseEvent.BUTTON1));
        fixture.game.sampleMouseButtons();
        check(fixture.game.anInt21 == 0, "AWT release clears held-button state");
        fixture.game.sampleMouseButtons();
        fixture.game.mouseExited(mouse(fixture.game, MouseEvent.MOUSE_EXITED, physical, MouseEvent.NOBUTTON));
        fixture.game.updateMouseInput();
        check(fixture.game.screenMouseX == -1 && fixture.game.screenMouseY == -1
                        && fixture.game.mouseX == -1 && fixture.game.mouseY == -1,
                "AWT exit reaches both physical and logical mouse fields");

        fixture.game.isLoggedIn = false;
        Point login = new Point(220, 180);
        Point centered = new Point(login.x + fixture.game.inputOffsetX(), login.y + fixture.game.inputOffsetY());
        fixture.game.mouseMoved(mouse(fixture.game, MouseEvent.MOUSE_MOVED, centered, MouseEvent.NOBUTTON));
        fixture.game.mousePressed(mouse(fixture.game, MouseEvent.MOUSE_PRESSED, centered, MouseEvent.BUTTON1));
        fixture.game.sampleMouseButtons();
        fixture.game.updateMouseInput();
        fixture.assertMapped(login, login, "AWT login offset is applied exactly once before sampling");
    }

    /**
     * Only the resizable game view that the GPU draws uses the pixels of the screen. The client notices by itself when
     * that starts or ends, and saves the window's size in the units of the window.
     */
    private static void displayScalingFollowsTheGame() throws Exception {
        Fixture fixture = new Fixture(true);
        InputClient game = fixture.game;
        boolean previousGpu = client.settings.gpuRenderer;
        int previousWidth = client.settings.width, previousHeight = client.settings.height;
        // stands for the panels that are there after a login, so that the layout does not build them from sprites
        game.chatboxImage_1159 = new JagImageProducer(479, 96, game);
        client.settings.gpuRenderer = true;
        game.setSize(1277, 718);
        game.resizedWidth = 1277;
        game.resizedHeight = 718;
        game.screenScale = 1.5;
        try {
            game.checkSize();
            drawsPixels(game, 1916, 1077, 1277, 718, "logged in, the game draws the pixels of the screen");
            check(client.settings.width == 1277 && client.settings.height == 718, "the window's own size is saved");
            check(game.screenMouseX == -1 && game.screenMouseY == -1, "a position in the pixels of before is forgotten");
            GameCanvasSize unchanged = game.canvasSize();
            game.checkSize();
            check(game.canvasSize() == unchanged, "nothing is laid out again while nothing changes");

            game.resizedWidth = 1000;
            game.resizedHeight = 700;
            game.setSize(1000, 700);
            game.checkSize();
            drawsPixels(game, 1500, 1050, 1000, 700, "a resize is taken over in pixels");
            check(client.settings.width == 1000 && client.settings.height == 700, "and saved in units of the window");

            game.screenScale = 1.25;
            game.checkSize();
            drawsPixels(game, 1250, 875, 1000, 700, "a screen with another scaling is noticed");

            client.settings.gpuRenderer = false;
            game.checkSize();
            drawsPixels(game, 1000, 700, 1000, 700, "the software renderer keeps the smaller picture");
            client.settings.gpuRenderer = true;
            game.checkSize();
            drawsPixels(game, 1250, 875, 1000, 700, "the GPU gets the pixels of the screen again");

            game.isLoggedIn = false;
            game.checkSize();
            drawsPixels(game, 1000, 700, 1000, 700, "the login screen is enlarged by AWT");
            game.isLoggedIn = true;
            game.screenScale = DisplayScale.NONE;
            unchanged = game.canvasSize();
            game.checkSize();
            check(game.canvasSize() == unchanged, "without display scaling a login changes nothing");
        } finally {
            game.isLoggedIn = false;
            game.checkSize();
            client.settings.gpuRenderer = previousGpu;
            client.settings.width = previousWidth;
            client.settings.height = previousHeight;
        }
    }

    private static void drawsPixels(InputClient game, int width, int height, int layoutWidth, int layoutHeight,
                                    String message) throws Exception {
        Field buffer = JagApplet.class.getDeclaredField("backBuffer");
        buffer.setAccessible(true);
        // the game loop does this before every frame
        game.ensureBackBuffer();
        BufferedImage frame = (BufferedImage) buffer.get(game);
        check(client.clientWidth == width && client.clientHeight == height, message);
        check(game.canvasSize().displayWidth() == width && game.canvasSize().displayHeight() == height, message);
        check(frame.getWidth() == width && frame.getHeight() == height, message + ", and so is the frame");
        check(game.layout.viewport.width == layoutWidth && game.layout.viewport.height == layoutHeight,
                message + ", with the interface laid out for the window");
        check(SceneGraph.viewportProjectionScale() == SceneGraph.getCameraZoom() * height / layoutHeight,
                message + ", with the world as large as before");
    }

    /**
     * With display scaling the game draws more pixels than the window has units. The interface keeps its size on the
     * screen, the world is as large as before, and AWT's positions reach the pixels they belong to.
     */
    private static void displayScaling() throws Exception {
        Fixture fixture = new Fixture(true);
        InputClient game = fixture.game;
        Field raster = client.class.getDeclaredField("overheadRaster");
        raster.setAccessible(true);
        Method update = client.class.getDeclaredMethod("updateGameArea");
        update.setAccessible(true);
        // the panels are built with the window, which this fixture does not have
        game.isLoggedIn = false;
        update.invoke(game);
        int projection = SceneGraph.viewportProjectionScale();
        check(raster.get(game) == null, "without scaling the overheads are drawn straight into the view");

        client.clientWidth = 2049;
        client.clientHeight = 1152;
        game.setBrowserLayoutSize(1366, 768);
        update.invoke(game);
        check(game.layout.viewport.width == 1366 && game.layout.viewport.height == 768,
                "the interface is laid out for the window's own size");
        check(game.canvasSize().displayWidth() == 2049 && game.canvasSize().displayHeight() == 1152,
                "the world is drawn in the pixels of the screen");
        check(SceneGraph.viewportProjectionScale() == projection * 3 / 2, "the world is as large on the screen as before");
        InterfaceRaster overheads = (InterfaceRaster) raster.get(game);
        check(overheads != null && overheads.width() == 2049 && overheads.sourceX(1500) == 1000
                && overheads.sourceY(300) == 200, "the overheads are enlarged by the display scaling");

        Field scale = JagApplet.class.getDeclaredField("pixelScale");
        scale.setAccessible(true);
        scale.set(game, 1.5);
        game.setSize(1366, 768);
        game.isLoggedIn = true;
        Point pointer = new Point(601, 400);
        game.mouseMoved(mouse(game, MouseEvent.MOUSE_MOVED, pointer, MouseEvent.NOBUTTON));
        check(game.screenMouseX == 902 && game.screenMouseY == 600, "a movement reaches the pixel under the pointer");
        game.mousePressed(mouse(game, MouseEvent.MOUSE_PRESSED, pointer, MouseEvent.BUTTON1));
        game.sampleMouseButtons();
        check(game.screenClickX == 902 && game.screenClickY == 600, "a click reaches the pixel under the pointer");
        check(game.windowX(game.screenClickX) == 601 && game.windowY(game.screenClickY) == 400,
                "the server is told where the pointer is in the window");
        game.updateMouseInput();
        check(game.anInt29 == 601 && game.anInt30 == 400, "the interface gets the click in its own units");
        game.mouseReleased(mouse(game, MouseEvent.MOUSE_RELEASED, pointer, MouseEvent.BUTTON1));
        game.sampleMouseButtons();

        Method apply = JagApplet.class.getDeclaredMethod("applyCameraDrag");
        apply.setAccessible(true);
        boolean previousSetting = client.settings.middleMouseCamera;
        client.settings.middleMouseCamera = true;
        try {
            game.mousePressed(mouse(game, MouseEvent.MOUSE_PRESSED, pointer, MouseEvent.BUTTON2));
            apply.invoke(game);
            Point dragged = new Point(pointer.x + 40, pointer.y + 10);
            game.mouseDragged(mouse(game, MouseEvent.MOUSE_DRAGGED, dragged, MouseEvent.NOBUTTON));
            apply.invoke(game);
            game.anInt1252 = 0;
            game.anInt1253 = 0;
            game.cameraDrag.steer(game);
            check(game.anInt1253 == CameraDrag.yawSpeed(40) && game.anInt1254 == CameraDrag.pitchSpeed(10),
                    "the camera turns as far as without scaling");
        } finally {
            client.settings.middleMouseCamera = previousSetting;
            scale.set(game, DisplayScale.NONE);
            game.isLoggedIn = false;
            client.clientWidth = 1366;
            client.clientHeight = 768;
            game.setBrowserLayoutSize(0, 0);
            update.invoke(game);
        }
    }

    /**
     * The middle button only turns the camera: it never clicks, leaves a held left button alone, and its drag reaches
     * the camera on the game thread.
     */
    private static void middleButtonCapture() throws Exception {
        Fixture fixture = new Fixture(true);
        boolean previousSetting = client.settings.middleMouseCamera;
        client.settings.middleMouseCamera = true;
        try {
            Method apply = JagApplet.class.getDeclaredMethod("applyCameraDrag");
            apply.setAccessible(true);
            Rectangle view = fixture.game.layout.viewport;
            Point logical = new Point(view.x + view.width / 3, view.y + view.height / 3);
            Point physical = fixture.ui.toScreen(logical.x, logical.y, ClientLayout.AREA_VIEWPORT);
            fixture.game.mouseMoved(mouse(fixture.game, MouseEvent.MOUSE_MOVED, physical, MouseEvent.NOBUTTON));
            fixture.game.updateMouseInput();
            fixture.game.mousePressed(mouse(fixture.game, MouseEvent.MOUSE_PRESSED, physical, MouseEvent.BUTTON2));
            fixture.game.sampleMouseButtons();
            check(fixture.game.anInt28 == 0 && fixture.game.anInt21 == 0,
                    "a middle press is not a click and holds no click button");
            apply.invoke(fixture.game);
            check(fixture.game.cameraDrag.dragging(), "a middle press over the game view starts a drag");

            Point dragged = new Point(physical.x + 40, physical.y + 10);
            fixture.game.mouseDragged(mouse(fixture.game, MouseEvent.MOUSE_DRAGGED, dragged, MouseEvent.NOBUTTON));
            apply.invoke(fixture.game);
            fixture.game.anInt1252 = 0;
            fixture.game.anInt1253 = 0;
            fixture.game.cameraDrag.steer(fixture.game);
            check(fixture.game.anInt1253 == CameraDrag.yawSpeed(40) && fixture.game.anInt1254 == CameraDrag.pitchSpeed(10),
                    "the drag sets the camera speeds on the game thread");

            fixture.game.mousePressed(mouse(fixture.game, MouseEvent.MOUSE_PRESSED, dragged, MouseEvent.BUTTON1));
            fixture.game.sampleMouseButtons();
            check(fixture.game.anInt28 == 1 && fixture.game.anInt21 == 1, "a left press while dragging still clicks");
            fixture.game.mouseReleased(mouse(fixture.game, MouseEvent.MOUSE_RELEASED, dragged, MouseEvent.BUTTON2));
            fixture.game.sampleMouseButtons();
            check(fixture.game.anInt21 == 1, "letting go of the middle button keeps the left button held");
            apply.invoke(fixture.game);
            check(!fixture.game.cameraDrag.dragging(), "letting go of the middle button ends the drag");
            fixture.game.mouseReleased(mouse(fixture.game, MouseEvent.MOUSE_RELEASED, dragged, MouseEvent.BUTTON1));
            fixture.game.sampleMouseButtons();
            check(fixture.game.anInt21 == 0, "letting go of the left button clears it");
        } finally {
            client.settings.middleMouseCamera = previousSetting;
        }
    }

    private static boolean minimapInterior(int x, int y) {
        return ResizableMinimap.containsMap(x - 4, y) && ResizableMinimap.containsMap(x + 4, y)
                && ResizableMinimap.containsMap(x, y - 4) && ResizableMinimap.containsMap(x, y + 4);
    }

    private static MouseEvent mouse(client game, int id, Point point, int button) {
        return new MouseEvent(game, id, 1L, 0, point.x, point.y, 1, false, button);
    }

    /**
     * Supplies a one-pixel font independently of other regression entry points.
     *
     * @author lare96
     */
    /**
     * The trade notices that {@code drawPrivateChat} draws above the chat, with their places.
     */
    private static java.util.List<String> aboveChat(InputClient game) throws Exception {
        java.util.List<String> drawn = new java.util.ArrayList<>();
        JagFont font = game.fontChatboxButtons;
        game.fontChatboxButtons = new JagFont(new InputFontArchive(), "fixture", false) {
            @Override
            public void drawString(String text, int colour, int x, int y, boolean shadow, boolean formatting) {
                drawn.add(text + " at " + x + "," + y);
            }
        };
        try {
            game.drawPrivateChat();
        } finally {
            game.fontChatboxButtons = font;
        }
        return drawn;
    }

    private static final class InputFontArchive extends Archive {
        private final byte[] font;
        private final byte[] index;

        private InputFontArchive() throws Exception {
            super(new byte[8]);
            ByteArrayOutputStream dataBytes = new ByteArrayOutputStream();
            ByteArrayOutputStream indexBytes = new ByteArrayOutputStream();
            try (DataOutputStream data = new DataOutputStream(dataBytes);
                 DataOutputStream indices = new DataOutputStream(indexBytes)) {
                data.writeShort(0);
                indices.writeInt(0);
                indices.writeByte(0);
                for (int character = 0; character < 256; character++) {
                    indices.writeByte(0);
                    indices.writeByte(0);
                    indices.writeShort(1);
                    indices.writeShort(1);
                    indices.writeByte(0);
                    data.writeByte(1);
                }
            }
            font = dataBytes.toByteArray();
            index = indexBytes.toByteArray();
        }

        @Override
        public byte[] get(String name) {
            return name.equals("index.dat") ? index : font;
        }
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    /**
     * Configures the real client without invoking its window, asset, audio or networking startup.
     *
     * @author lare96
     */
    private static final class Fixture {
        private final InputClient game;
        private final ResizableUi ui;

        private Fixture(boolean resizable) throws Exception {
            this(resizable, false);
        }

        private Fixture(boolean resizable, boolean statusOrbs) throws Exception {
            client.clientWidth = resizable ? 1366 : client.REGULAR_WIDTH;
            client.clientHeight = resizable ? 768 : client.REGULAR_HEIGHT;
            game = new InputClient();
            game.clientSize = resizable ? 1 : 0;
            game.layout = ClientLayout.create(resizable, client.clientWidth, client.clientHeight, statusOrbs);
            ui = resizable ? new ResizableUi(game.layout, client.clientWidth, client.clientHeight) : null;
            Field presentation = client.class.getDeclaredField("resizableUi");
            presentation.setAccessible(true);
            presentation.set(game, ui);
            game.isLoggedIn = true;
            game.anInt1053 = -1;
            Arrays.fill(game.anIntArray1081, 1);
            game.outBuffer.random = new IsaacRandom(new int[4]);
        }

        private void sample(Point mouse, Point click) {
            game.screenMouseX = mouse.x;
            game.screenMouseY = mouse.y;
            game.screenClickX = click.x;
            game.screenClickY = click.y;
            game.updateMouseInput();
            assertRaw(mouse, click);
        }

        private void assertMapped(Point mouse, Point click, String message) {
            check(game.mouseX == mouse.x && game.mouseY == mouse.y
                    && game.anInt29 == click.x && game.anInt30 == click.y, message);
        }

        private void assertRaw(Point mouse, Point click) {
            check(game.screenMouseX == mouse.x && game.screenMouseY == mouse.y
                            && game.screenClickX == click.x && game.screenClickY == click.y,
                    "mapping preserves physical mouse and click fields");
        }
    }

    /**
     * Observes the native minimap's chosen destination without pathfinding or sending packets.
     *
     * @author lare96
     */
    private static final class InputClient extends client {
        /** The display scaling of the screen that this client believes to be on. */
        private double screenScale = DisplayScale.NONE;
        private int walkCalls;
        private int destinationX;
        private int destinationY;
        private int sourceX;
        private int sourceY;
        private int packetType;

        @Override
        double displayScale() {
            return screenScale;
        }

        @Override
        public boolean walk(boolean flag, boolean flag1, int dstY, int srcY, int k, int l,
                            int type, int j1, int dstX, int l1, int i2, int srcX) {
            walkCalls++;
            destinationX = dstX;
            destinationY = dstY;
            sourceX = srcX;
            sourceY = srcY;
            packetType = type;
            return false;
        }
    }
}
