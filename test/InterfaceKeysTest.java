import luna.ClientConfigurationFixture;

import java.io.RandomAccessFile;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

/**
 * Checks the keyboard shortcuts for interfaces: Esc closes the open interface, dialogue or prompt, Space and the
 * number keys continue and answer chatbox dialogues, and Shift makes Drop the left click option of inventory items.
 * Keys go through the real {@code updateChatbox}. The test clients encrypt opcodes with a cipher that adds nothing,
 * so each queued packet is checked by opcode, length and payload.
 */
public final class InterfaceKeysTest {
    private static final int ESC = 27, SPACE = 32;
    private static final int BANK = 5292, BANK_INVENTORY = 5063, REPORT_ABUSE = 523;
    private static final int NPC_DIALOGUE = 4882, NPC_CONTINUE = 4886;
    private static final int THREE_OPTIONS = 2469;
    private static final int MAKE_TWO = 8866;
    private static final int INVENTORY_TAB = 3213;
    private static final int BRONZE_SWORD = 1277;
    private static final int CLOSE_OPCODE = 110, CONTINUE_OPCODE = 226, BUTTON_OPCODE = 79;

    public static void main(String[] args) throws Exception {
        try (ClientConfigurationFixture configurationFixture = ClientConfigurationFixture.install()) {
            JagInterface[] previousInterfaces = JagInterface.interfaces;
            boolean previousEsc = client.settings.escClosesInterface;
            boolean previousShift = client.settings.shiftClickDrop;
            try {
                settings(configurationFixture);
                client.settings.escClosesInterface = true;
                client.settings.shiftClickDrop = false;
                escapeClosesInterfaces();
                escapeLeavesTheChatLineFirst();
                escapeClosesPromptsFirst();
                escapeSettingOff();
                settingsRows(configurationFixture);
                spaceContinuesDialogues();
                numberKeysPickOptions();
                heldNumberKeyAnswersOnce();
                dialogueKeysLeaveTypingAlone();
                clickPathUnchanged();
                dropOptionPromotion();
                cacheDialogues();
                shiftClickDropMenu();
                shiftClickWalkMenu();
            } finally {
                JagInterface.interfaces = previousInterfaces;
                client.settings.escClosesInterface = previousEsc;
                client.settings.shiftClickDrop = previousShift;
            }
            System.out.println("InterfaceKeysTest passed");
        }
    }

    private static void settings(ClientConfigurationFixture fixture) throws Exception {
        ClientSettings defaults = ClientSettings.load();
        check(defaults.escClosesInterface && !defaults.shiftClickDrop,
                "Esc closes interfaces and Shift click drop is off when the file has no setting");
        defaults.escClosesInterface = false;
        defaults.shiftClickDrop = true;
        defaults.save();
        Properties saved = ClientConfigurationFixture.read(fixture.path());
        check("false".equals(saved.getProperty("escClosesInterface"))
                        && "true".equals(saved.getProperty("shiftClickDrop")),
                "both settings are written to client.properties");
        ClientSettings loaded = ClientSettings.load();
        check(!loaded.escClosesInterface && loaded.shiftClickDrop, "both settings are read back");
        check("true".equals(saved.getProperty("xpDrops")), "the other settings are still saved");
        check(!loaded.shiftClickWalk, "Shift click walk here is off when the file has no setting");
        loaded.shiftClickWalk = true;
        loaded.save();
        check("true".equals(ClientConfigurationFixture.read(fixture.path()).getProperty("shiftClickWalk"))
                && ClientSettings.load().shiftClickWalk, "it is saved and read back");
        loaded.shiftClickWalk = false;
        loaded.escClosesInterface = true;
        loaded.shiftClickDrop = false;
        loaded.save();
    }

    private static void escapeClosesInterfaces() throws Exception {
        client game = newClient();
        game.anInt1169 = BANK;
        game.anInt1089 = BANK_INVENTORY;
        int position = game.outBuffer.position;
        press(game, ESC);
        check(game.anInt1169 == -1 && game.anInt1089 == -1, "Esc closes the bank and its inventory panel");
        check(game.outBuffer.position == position + 1 && sentOpcode(game, position) == CLOSE_OPCODE,
                "closing tells the server once");

        position = game.outBuffer.position;
        press(game, ESC);
        check(game.outBuffer.position == position, "Esc with nothing open sends nothing");

        game.anInt988 = NPC_DIALOGUE;
        game.aBoolean1239 = true;
        press(game, ESC);
        check(game.anInt988 == -1 && !game.aBoolean1239, "Esc closes a chatbox dialogue and its continue latch");

        game.anInt1053 = 6000;
        game.openInterfaceID = 6001;
        position = game.outBuffer.position;
        press(game, ESC);
        check(game.anInt1053 == -1 && game.openInterfaceID == -1 && game.outBuffer.position == position + 1,
                "Esc closes a fullscreen interface and the one drawn over it");

        game.anInt1169 = REPORT_ABUSE;
        game.anInt1231 = REPORT_ABUSE;
        game.aString839 = "";
        position = game.outBuffer.position;
        press(game, ESC);
        check(game.anInt1169 == -1 && game.outBuffer.position == position + 1, "Esc closes the report abuse screen");
        game.anInt1231 = -1;
    }

    private static void escapeLeavesTheChatLineFirst() throws Exception {
        client game = newClient();
        game.anInt1169 = BANK;
        game.chatActive = true;
        game.chatInput = "hello";
        int position = game.outBuffer.position;
        press(game, ESC);
        check(!game.chatActive && game.chatInput.isEmpty() && game.anInt1169 == BANK
                        && game.outBuffer.position == position,
                "with the chat line open, the first Esc only clears the line");
        press(game, ESC);
        check(game.anInt1169 == -1 && game.outBuffer.position == position + 1, "the next Esc closes the bank");

        // a dialogue hides the chat line, so Esc goes to the dialogue even though the line is still open
        game.chatActive = true;
        game.chatInput = "hi";
        game.anInt988 = NPC_DIALOGUE;
        press(game, ESC);
        check(game.anInt988 == -1 && game.chatActive && game.chatInput.equals("hi"),
                "Esc closes a dialogue that hides an open chat line, and keeps the line");
    }

    private static void escapeClosesPromptsFirst() throws Exception {
        client game = newClient();
        game.anInt1169 = BANK;
        game.chatboxInterfaceType = 1;
        game.chatboxInput = "12";
        int position = game.outBuffer.position;
        press(game, ESC);
        check(game.chatboxInterfaceType == 0 && game.anInt1169 == BANK && game.outBuffer.position == position,
                "Esc first closes an amount prompt and leaves the bank open");
        press(game, ESC);
        check(game.anInt1169 == -1, "the next Esc closes the bank");

        game.aBoolean866 = true;
        game.userInputString = "zezima";
        position = game.outBuffer.position;
        press(game, ESC);
        check(!game.aBoolean866 && game.outBuffer.position == position, "Esc cancels a name prompt");
    }

    private static void escapeSettingOff() throws Exception {
        client.settings.escClosesInterface = false;
        try {
            client game = newClient();
            game.anInt1169 = BANK;
            game.chatboxInterfaceType = 1;
            int position = game.outBuffer.position;
            press(game, ESC);
            check(game.anInt1169 == BANK && game.chatboxInterfaceType == 1 && game.outBuffer.position == position,
                    "with the setting off Esc closes nothing");
            game.chatboxInterfaceType = 0;
            game.chatActive = true;
            game.chatInput = "hello";
            press(game, ESC);
            check(!game.chatActive && game.chatInput.isEmpty(), "with the setting off Esc still clears the chat line");
        } finally {
            client.settings.escClosesInterface = true;
        }
    }

    /** The Controls page of the settings panel turns Shift click drop and Esc closing on and off, and saves both. */
    private static void settingsRows(ClientConfigurationFixture fixture) throws Exception {
        client game = newClient();
        OptionsPanel panel = game.optionsPanel();
        OptionsRows.open(panel, "Controls");
        int shiftDrop = OptionsRows.element(panel, "Shift click drop", 0);
        int escClose = OptionsRows.element(panel, "Esc closes interfaces", 0);
        check(panel.use(shiftDrop, false) && client.settings.shiftClickDrop, "the row turns Shift click drop on");
        check(panel.use(escClose, false) && !client.settings.escClosesInterface, "the row turns Esc closing off");
        Properties saved = ClientConfigurationFixture.read(fixture.path());
        check("true".equals(saved.getProperty("shiftClickDrop"))
                        && "false".equals(saved.getProperty("escClosesInterface")),
                "the rows save both settings");
        panel.use(shiftDrop, false);
        panel.use(escClose, false);
        check(!client.settings.shiftClickDrop && client.settings.escClosesInterface,
                "the settings are back at their defaults");
    }

    private static void spaceContinuesDialogues() throws Exception {
        client game = newClient();
        npcDialogue(false);
        game.anInt988 = NPC_DIALOGUE;
        game.anInt1146 = 1;
        int position = game.outBuffer.position;
        press(game, SPACE);
        check(game.outBuffer.position == position + 3 && sentOpcode(game, position) == CONTINUE_OPCODE
                        && sentShort(game, position) == NPC_CONTINUE,
                "Space presses the dialogue's continue line");
        check(game.anInt1146 == 0, "like a click, continuing drops a selected item");
        check(game.aBoolean1239, "continuing waits for the server");
        position = game.outBuffer.position;
        press(game, SPACE);
        check(game.outBuffer.position == position, "a second Space before the server answers sends nothing");
        game.aBoolean1239 = false;
        press(game, SPACE);
        check(game.outBuffer.position == position + 3, "once the next dialogue arrives Space continues again");

        npcDialogue(true);
        game.aBoolean1239 = false;
        position = game.outBuffer.position;
        press(game, SPACE);
        check(game.outBuffer.position == position && !game.aBoolean1239,
                "a continue line in a hidden container is not pressed");

        npcDialogue(false);
        game.aString1058 = "Your inventory is full.";
        game.aBoolean1240 = false;
        press(game, '1');
        check(game.aString1058 != null, "a number key leaves a click to continue message alone");
        press(game, SPACE);
        check(game.aString1058 == null && game.aBoolean1240 && game.outBuffer.position == position,
                "Space dismisses a click to continue message before it continues the dialogue under it");

        game.anInt988 = -1;
        game.aString1058 = "You need a higher level.";
        press(game, SPACE);
        check(game.aString1058 == null, "Space dismisses a click to continue message without a dialogue");
    }

    private static void numberKeysPickOptions() throws Exception {
        client game = newClient();
        optionDialogue();
        game.anInt988 = THREE_OPTIONS;
        int position = game.outBuffer.position;
        game.anInt1171 = 1;
        press(game, '2');
        check(game.outBuffer.position == position + 3 && sentOpcode(game, position) == BUTTON_OPCODE
                        && sentShort(game, position) == 2472,
                "key 2 clicks the second option line");
        check(game.anInt1171 == 0, "like a click, answering drops a selected spell");
        position = game.outBuffer.position;
        press(game, '1');
        check(game.outBuffer.position == position + 3 && sentShort(game, position) == 2471, "key 1 clicks the first");
        position = game.outBuffer.position;
        press(game, '3');
        check(sentShort(game, position) == 2473, "key 3 clicks the third");
        position = game.outBuffer.position;
        press(game, '4');
        press(game, '0');
        press(game, '6');
        press(game, SPACE);
        check(game.outBuffer.position == position, "keys without a matching line send nothing");

        // a make dialogue has plain buttons too, but its lines are not numbered options
        JagInterface make = fakeInterface(MAKE_TWO, 0);
        make.anIntArray258 = new int[] {8874, 8878};
        fakeInterface(8874, 4).anInt289 = 1;
        fakeInterface(8878, 4).anInt289 = 1;
        game.anInt988 = MAKE_TWO;
        press(game, '1');
        check(game.outBuffer.position == position, "number keys do not press the buttons of a make dialogue");
    }

    /** A held number key repeats, and only its first press may answer, so the next dialogue is not answered too. */
    private static void heldNumberKeyAnswersOnce() throws Exception {
        client game = newClient();
        optionDialogue();
        game.anInt988 = THREE_OPTIONS;
        game.keyStatus['1'] = 1;
        int position = game.outBuffer.position;
        press(game, '1');
        check(game.outBuffer.position == position + 3, "the first press answers");
        // the server answers with another option dialogue while the key is still down
        optionDialogue();
        game.anInt988 = THREE_OPTIONS;
        position = game.outBuffer.position;
        press(game, '1');
        press(game, '1');
        check(game.outBuffer.position == position, "key repeats of the held key answer nothing");
        game.keyStatus['1'] = 0;
        game.updateChatbox();
        game.keyStatus['1'] = 1;
        position = game.outBuffer.position;
        press(game, '1');
        check(game.outBuffer.position == position + 3 && sentShort(game, position) == 2471,
                "once released, the key answers again");

        game.keyStatus['2'] = 1;
        position = game.outBuffer.position;
        press(game, '2');
        press(game, '2');
        check(game.outBuffer.position == position + 3 && sentShort(game, position) == 2472,
                "another number key answers while the first is still held, once");
    }

    private static void dialogueKeysLeaveTypingAlone() throws Exception {
        client game = newClient();
        game.chatActive = true;
        press(game, '1');
        press(game, SPACE);
        press(game, '2');
        check(game.chatInput.equals("1 2") && game.outBuffer.position == 0,
                "without a dialogue the keys type into the chat line");

        game.chatActive = false;
        game.chatInput = "";
        press(game, SPACE);
        press(game, '1');
        check(game.chatInput.isEmpty() && game.outBuffer.position == 0,
                "without a dialogue or open chat line the keys do nothing");

        optionDialogue();
        game.anInt988 = THREE_OPTIONS;
        game.chatboxInterfaceType = 1;
        press(game, '1');
        check(game.chatboxInput.equals("1") && game.outBuffer.position == 0,
                "an amount prompt over a dialogue still takes the number keys");
        game.chatboxInterfaceType = 0;

        game.anInt1169 = REPORT_ABUSE;
        game.anInt1231 = REPORT_ABUSE;
        game.aString839 = "";
        npcDialogue(false);
        game.anInt988 = NPC_DIALOGUE;
        press(game, SPACE);
        press(game, '1');
        check(game.aString839.equals(" 1") && game.outBuffer.position == 0,
                "the report abuse screen still takes every key");
    }

    /** Clicking a continue line or an option line sends the same bytes as before the keys shared the code. */
    private static void clickPathUnchanged() throws Exception {
        client game = newClient();
        optionDialogue();
        npcDialogue(false);
        int row = menuRow(game, 352, 2471);
        int position = game.outBuffer.position;
        game.sendOutgoingPackets(row, 8);
        check(game.outBuffer.position == position + 3 && sentOpcode(game, position) == BUTTON_OPCODE
                        && sentShort(game, position) == 2471,
                "clicking an option line sends its button click");

        row = menuRow(game, 575, NPC_CONTINUE);
        position = game.outBuffer.position;
        game.sendOutgoingPackets(row, 8);
        check(game.outBuffer.position == position + 3 && sentOpcode(game, position) == CONTINUE_OPCODE
                && sentShort(game, position) == NPC_CONTINUE && game.aBoolean1239,
                "clicking continue sends it and waits for the server");
        position = game.outBuffer.position;
        game.sendOutgoingPackets(row, 8);
        check(game.outBuffer.position == position, "clicking continue again before the server answers sends nothing");
    }

    private static void dropOptionPromotion() throws Exception {
        client game = newClient();
        inventoryMenu(game, "Drop", client.INVENTORY_CONTAINER, 4, 4);
        game.promoteDropOption();
        check(game.rightClickOptions[4].startsWith("Drop ") && game.anIntArray981[4] == 891
                        && game.anIntArray979[4] == 4 && game.anIntArray980[4] == client.INVENTORY_CONTAINER
                        && game.anIntArray982[4] == BRONZE_SWORD,
                "Drop becomes the left click option");
        check(game.rightClickOptions[3].startsWith("Wield") && game.anIntArray981[3] == 399
                        && game.anIntArray979[3] == 4 && game.anIntArray980[3] == client.INVENTORY_CONTAINER
                        && game.anIntArray982[3] == BRONZE_SWORD,
                "Wield moves down one with all its fields");
        check(game.rightClickOptions[2].startsWith("Use") && game.anIntArray981[2] == 52
                        && game.anIntArray979[2] == 23 && game.anIntArray980[2] == 9003 && game.anIntArray982[2] == 103,
                "Use moves down one with all its fields");
        check(game.rightClickOptions[1].startsWith("Examine") && game.anIntArray979[1] == 21
                        && game.anIntArray980[1] == 9001 && game.anIntArray982[1] == 101
                        && game.rightClickOptions[0].equals("Cancel"),
                "the rows below the Drop option stay where they were");
        game.promoteDropOption();
        check(game.anIntArray981[4] == 891 && game.anIntArray981[3] == 399, "promoting twice changes nothing");

        inventoryMenu(game, "Destroy", client.INVENTORY_CONTAINER, 4, 4);
        game.promoteDropOption();
        check(game.anIntArray981[4] == 399, "an item that is destroyed instead of dropped keeps its left click");

        inventoryMenu(game, "Drop", 5064, 4, 4);
        game.promoteDropOption();
        check(game.anIntArray981[4] == 399, "items in other containers, such as the bank's inventory, keep theirs");

        inventoryMenu(game, "Drop", client.INVENTORY_CONTAINER, 4, 5);
        game.promoteDropOption();
        check(game.anIntArray981[4] == 399, "a Drop option of another slot is never promoted");
    }

    /** With the bootstrap cache present, the dialogue lines the keys pick are the ones the server listens for. */
    private static void cacheDialogues() throws Exception {
        Path cache = bootstrapCache();
        if (cache == null) {
            System.out.println("InterfaceKeysTest: no data/bootstrap cache, skipped the cache dialogue check");
            return;
        }
        try (RandomAccessFile data = new RandomAccessFile(cache.resolve("main_file_cache.dat").toFile(), "r");
             RandomAccessFile index = new RandomAccessFile(cache.resolve("main_file_cache.idx0").toFile(), "r")) {
            FileStore store = new FileStore(1, FileStore.MOST_BYTES, data, index);
            JagInterface.unpack(-845, new JagFont[4], new Archive(store.get(3)), new Archive(store.get(4)));
        }
        for (int dialogue : new int[] {4882, 968, 6247, 4443}) {
            JagInterface line = DialogueKeys.continueLine(JagInterface.forId(dialogue));
            check(line != null && line.anInt248 == dialogue && "Continue".equals(line.tooltip),
                    "dialogue " + dialogue + " has a continue line");
        }
        int[][] options = {{14443, 14445, 14446}, {2469, 2471, 2472, 2473}, {8207, 8209, 8210, 8211, 8212},
                {8219, 8221, 8222, 8223, 8224, 8225}};
        for (int[] option : options) {
            JagInterface dialogue = JagInterface.forId(option[0]);
            int previousY = Integer.MIN_VALUE;
            for (int number = 1; number <= 5; number++) {
                JagInterface line = DialogueKeys.optionLine(dialogue, '0' + number);
                if (number >= option.length) {
                    check(line == null, "dialogue " + option[0] + " has no option " + number);
                    continue;
                }
                check(line != null && line.id == option[number],
                        "key " + number + " picks line " + option[number] + " of dialogue " + option[0]);
                int y = childY(dialogue, line.id);
                check(y > previousY, "option " + number + " of dialogue " + option[0] + " is below the one before");
                previousY = y;
            }
            check(DialogueKeys.continueLine(dialogue) == null, "option dialogue " + option[0] + " has no continue line");
        }
        for (int dialogue : new int[] {14170, 1743, 8866, 8880}) {
            check(DialogueKeys.optionLine(JagInterface.forId(dialogue), '1') == null,
                    "number keys leave the buttons of dialogue " + dialogue + " to the mouse");
        }
    }

    /**
     * With the bootstrap cache present, the menu the client builds over an inventory item gets Drop as its left click
     * option only while Shift is held and the setting is on.
     */
    private static void shiftClickDropMenu() throws Exception {
        Path cache = bootstrapCache();
        if (cache == null) {
            System.out.println("InterfaceKeysTest: no data/bootstrap cache, skipped the Shift click drop menu check");
            return;
        }
        try (RandomAccessFile data = new RandomAccessFile(cache.resolve("main_file_cache.dat").toFile(), "r");
             RandomAccessFile index = new RandomAccessFile(cache.resolve("main_file_cache.idx0").toFile(), "r")) {
            FileStore store = new FileStore(1, FileStore.MOST_BYTES, data, index);
            ItemDefinition.unpack(new Archive(store.get(2)));
        }
        int destroyable = -1;
        for (int id = 0; id < ItemDefinition.count && destroyable == -1; id++) {
            ItemDefinition def = ItemDefinition.forId(id);
            if (def.inventoryActions != null && "Destroy".equals(def.inventoryActions[4])) destroyable = id;
        }
        check(destroyable != -1, "the cache has an item that is destroyed instead of dropped");

        JagInterface.interfaces = new JagInterface[20000];
        JagInterface tab = fakeInterface(INVENTORY_TAB, 0);
        tab.width = 190;
        tab.height = 261;
        tab.anIntArray258 = new int[] {client.INVENTORY_CONTAINER};
        tab.anIntArray232 = new int[] {16};
        tab.anIntArray276 = new int[] {8};
        JagInterface items = fakeInterface(client.INVENTORY_CONTAINER, 2);
        items.width = 4;
        items.height = 7;
        items.anInt263 = 10;
        items.anInt244 = 4;
        items.anIntArray221 = new int[20];
        items.anIntArray213 = new int[20];
        items.itemIds = new int[28];
        items.itemAmounts = new int[28];
        items.aBoolean229 = true;
        items.aBoolean288 = true;
        items.aBoolean274 = true;
        items.itemIds[0] = BRONZE_SWORD + 1;
        items.itemIds[1] = destroyable + 1;

        client game = newClient();
        game.layout = ClientLayout.create(false, client.REGULAR_WIDTH, client.REGULAR_HEIGHT, false);
        game.anIntArray1081 = new int[15];
        java.util.Arrays.fill(game.anIntArray1081, -1);
        game.anIntArray1081[3] = INVENTORY_TAB;
        game.tabId = 3;
        game.walkableInterfaceId = -1;
        int slot0X = game.layout.inventory.x + 16 + 16, slot0Y = game.layout.inventory.y + 8 + 16;
        int slot1X = slot0X + 32 + 10;

        String sword = "Wield @lre@" + ItemDefinition.forId(BRONZE_SWORD).name;
        hover(game, slot0X, slot0Y, false);
        check(game.rightClickOptions[game.anInt1183 - 1].equals(sword), "the sword is wielded by a left click");
        client.settings.shiftClickDrop = true;
        try {
            hover(game, slot0X, slot0Y, false);
            check(game.rightClickOptions[game.anInt1183 - 1].equals(sword), "without Shift the left click is unchanged");
            hover(game, slot0X, slot0Y, true);
            int top = game.anInt1183 - 1;
            check(game.rightClickOptions[top].startsWith("Drop ") && game.anIntArray981[top] == 891
                            && game.anIntArray979[top] == 0 && game.anIntArray982[top] == BRONZE_SWORD,
                    "with Shift held the sword is dropped by a left click");
            check(game.rightClickOptions[top - 1].equals(sword), "Wield is the next option");

            hover(game, slot1X, slot0Y, true);
            top = game.anInt1183 - 1;
            check(game.anIntArray982[top] == destroyable && !game.rightClickOptions[top].startsWith("Drop ")
                    && !game.rightClickOptions[top].startsWith("Destroy "), "Shift does not destroy an item");

            client.settings.shiftClickDrop = false;
            hover(game, slot0X, slot0Y, true);
            check(game.rightClickOptions[game.anInt1183 - 1].equals(sword),
                    "with the setting off Shift does not change the left click");

            client.settings.shiftClickDrop = true;
            items.id = 5064;
            JagInterface.interfaces[5064] = items;
            tab.anIntArray258 = new int[] {5064};
            hover(game, slot0X, slot0Y, true);
            check(game.rightClickOptions[game.anInt1183 - 1].equals(sword),
                    "Shift does not change the left click in another container");
        } finally {
            client.settings.shiftClickDrop = false;
        }
    }

    /** With the real menu over an NPC in the game view, Shift makes Walk here the left click and keeps the other rows. */
    private static void shiftClickWalkMenu() throws Exception {
        client game = newClient();
        game.layout = ClientLayout.create(false, client.REGULAR_WIDTH, client.REGULAR_HEIGHT, false);
        game.anIntArray1081 = new int[15];
        java.util.Arrays.fill(game.anIntArray1081, -1);
        game.tabId = 3;
        game.walkableInterfaceId = -1;
        Actor previousPlayer = client.thisPlayer;
        int previousCount = Model.hoveredCount, previousModel = Model.hoveredModels[0];
        try {
            client.thisPlayer = new Player();
            Npc npc = new Npc();
            npc.def = new NpcDefinition();
            npc.def.name = "Banker";
            npc.def.aStringArray646 = new String[] {"Talk-to", null, "Bank", null, null};
            game.npcs = new Npc[8];
            game.npcs[5] = npc;
            // the hovered model of NPC 5: its kind from bit 29, its index from bit 14
            Model.hoveredModels[0] = 1 << 29 | 5 << 14;
            Model.hoveredCount = 1;
            int x = game.layout.viewport.x + 200, y = game.layout.viewport.y + 150;

            hover(game, x, y, true);
            String talk = leftClick(game);
            int rows = game.anInt1183;
            check(talk.startsWith("Talk-to "), "with the setting off Shift does not change the left click: " + talk);
            client.settings.shiftClickWalk = true;
            hover(game, x, y, false);
            check(leftClick(game).equals(talk), "without Shift the left click is unchanged");
            hover(game, x, y, true);
            int top = game.anInt1183 - 1;
            check(leftClick(game).equals("Walk here") && game.anIntArray981[top] == client.WALK_ACTION
                            && game.anIntArray979[top] == x && game.anIntArray980[top] == y,
                    "with Shift held the left click walks: " + leftClick(game));
            check(game.anInt1183 == rows && game.rightClickOptions[top - 1].equals(talk)
                    && game.rightClickOptions[0].equals("Cancel"), "the other options stay in their order");

            game.anInt1146 = 1;
            game.aString1150 = "Coins";
            game.mouseX = x;
            game.mouseY = y;
            game.generateContextOptions(-521);
            check(leftClick(game).startsWith("Use Coins with "), "a selected item is still used on the NPC");
        } finally {
            client.settings.shiftClickWalk = false;
            client.thisPlayer = (Player) previousPlayer;
            Model.hoveredCount = previousCount;
            Model.hoveredModels[0] = previousModel;
        }
    }

    private static String leftClick(client game) {
        return game.rightClickOptions[game.anInt1183 - 1];
    }

    private static void hover(client game, int x, int y, boolean shift) {
        game.mouseX = x;
        game.mouseY = y;
        game.keyCodeHeld[16] = shift;
        game.generateContextOptions(-521);
        check(game.anInt1183 > 2, "hovering an item offers its options");
    }

    private static int childY(JagInterface parent, int childId) {
        for (int child = 0; child < parent.anIntArray258.length; child++) {
            if (parent.anIntArray258[child] == childId) return parent.anIntArray276[child];
        }
        throw new AssertionError("line " + childId + " is a direct child of " + parent.id);
    }

    static Path bootstrapCache() {
        // fixtures run in build/client-test-work, two folders below the repository
        Path cache = Path.of("..", "..", "data", "bootstrap");
        if (!Files.exists(cache.resolve("main_file_cache.dat"))) cache = Path.of("data", "bootstrap");
        return Files.exists(cache.resolve("main_file_cache.dat")) ? cache : null;
    }

    /**
     * Menu rows over an inventory item as the client builds them, after the sort, with Wield as the left click. The
     * Examine and Use rows carry made up slots, containers and ids, so a row whose fields move apart shows up.
     */
    private static void inventoryMenu(client game, String fifthOption, int container, int slot, int dropSlot) {
        String[] options = {"Cancel", "Examine @lre@Bronze sword", fifthOption + " @lre@Bronze sword",
                "Use @lre@Bronze sword", "Wield @lre@Bronze sword"};
        int[] actions = {1016, 1094, 891, 52, 399};
        for (int row = 0; row < options.length; row++) {
            boolean promotable = row == 2 || row == 4;
            game.rightClickOptions[row] = options[row];
            game.anIntArray981[row] = actions[row];
            game.anIntArray979[row] = row == 2 ? dropSlot : promotable ? slot : 20 + row;
            game.anIntArray980[row] = promotable ? container : 9000 + row;
            game.anIntArray982[row] = promotable ? BRONZE_SWORD : 100 + row;
        }
        game.anInt1183 = options.length;
    }

    private static int menuRow(client game, int action, int interfaceId) {
        int row = game.anInt1183;
        game.rightClickOptions[row] = "row";
        game.anIntArray981[row] = action;
        game.anIntArray980[row] = interfaceId;
        game.anInt1183 = row + 1;
        return row;
    }

    /** An NPC dialogue like the cache's 4882: a head model, the name, one line and the continue line. */
    private static void npcDialogue(boolean hideContinue) {
        JagInterface dialogue = fakeInterface(NPC_DIALOGUE, 0);
        if (hideContinue) {
            dialogue.anIntArray258 = new int[] {4883, 4884, 4885, 4890};
            JagInterface hidden = fakeInterface(4890, 0);
            hidden.aBoolean219 = true;
            hidden.anIntArray258 = new int[] {NPC_CONTINUE};
        } else {
            dialogue.anIntArray258 = new int[] {4883, 4884, 4885, NPC_CONTINUE};
        }
        fakeInterface(4883, 6);
        fakeInterface(4884, 4);
        fakeInterface(4885, 4);
        JagInterface line = fakeInterface(NPC_CONTINUE, 4);
        line.anInt289 = 6;
        line.tooltip = "Continue";
        line.anInt248 = NPC_DIALOGUE;
    }

    /** A three option dialogue like the cache's 2469, with its title and the hidden scroll buttons. */
    private static void optionDialogue() {
        JagInterface dialogue = fakeInterface(THREE_OPTIONS, 0);
        dialogue.anIntArray258 = new int[] {2470, 2471, 2472, 2473, 2476, 2479};
        fakeInterface(2470, 4);
        for (int id = 2471; id <= 2473; id++) {
            JagInterface line = fakeInterface(id, 4);
            line.anInt289 = 1;
            line.tooltip = "Ok";
        }
        fakeInterface(2476, 0).anIntArray258 = new int[] {2474, 2475};
        fakeInterface(2474, 5);
        fakeInterface(2475, 5);
        JagInterface hidden = fakeInterface(2479, 0);
        hidden.aBoolean219 = true;
        hidden.anIntArray258 = new int[] {2477};
        fakeInterface(2477, 4).anInt289 = 1;
    }

    static JagInterface fakeInterface(int id, int type) {
        JagInterface inter = new JagInterface();
        inter.id = id;
        inter.type = type;
        JagInterface.interfaces[id] = inter;
        return inter;
    }

    private static void press(client game, int key) {
        game.inputBuffer[game.anInt35] = key;
        game.anInt35 = game.anInt35 + 1 & 0x7f;
        game.updateChatbox();
    }

    static int sentOpcode(client game, int position) {
        return game.outBuffer.buffer[position] & 0xff;
    }

    static int sentShort(client game, int position) {
        byte[] sent = game.outBuffer.buffer;
        return (sent[position + 1] & 0xff) << 8 | sent[position + 2] & 0xff;
    }

    /**
     * A logged in client with nothing open, allocated without its constructor, which needs a window. Only the fields
     * the key, menu and close paths read are set.
     */
    static client newClient() throws Exception {
        if (JagInterface.interfaces == null || JagInterface.interfaces.length < 20000)
            JagInterface.interfaces = new JagInterface[20000];
        client game = (client) unsafe().allocateInstance(client.class);
        game.farRing = new FarRingLifecycle(game::buildFarRing, System::nanoTime);
        game.farPicker = new FarRingPicker();
        game.farWalk = new FarWalk(game.new FarWalker());
        // field initializers do not run in an allocated client; the menu reads the bank tabs and search every frame
        Field bankTabs = client.class.getDeclaredField("bankTabs");
        bankTabs.setAccessible(true);
        bankTabs.set(game, new BankTabs());
        Field bankSearch = client.class.getDeclaredField("bankSearch");
        bankSearch.setAccessible(true);
        bankSearch.set(game, new BankSearch());
        game.inputBuffer = new int[128];
        game.keyCodeHeld = new boolean[256];
        game.outBuffer = new JagBuffer(new byte[5000]);
        game.outBuffer.random = new IsaacRandom(new int[4]) {
            @Override
            public int nextInt() {
                return 0;
            }
        };
        game.keyStatus = new int[128];
        game.aByte901 = -123;
        game.anIntArray1296 = new int[100];
        game.aStringArray1297 = new String[100];
        game.aStringArray1298 = new String[100];
        game.anInt921 = 8;
        game.anInt1178 = 300;
        game.anInt1169 = game.anInt1089 = game.anInt988 = game.anInt1053 = -1;
        game.openInterfaceID = game.anInt1231 = game.anInt1191 = -1;
        game.chatInput = "";
        game.chatboxInput = "";
        game.userInputString = "";
        game.aString839 = "";
        Field lastCommand = client.class.getDeclaredField("lastCommand");
        lastCommand.setAccessible(true);
        lastCommand.set(game, "");
        game.rightClickOptions = new String[500];
        game.anIntArray979 = new int[500];
        game.anIntArray980 = new int[500];
        game.anIntArray981 = new int[500];
        game.anIntArray982 = new int[500];
        game.isLoggedIn = true;
        return game;
    }

    private static sun.misc.Unsafe unsafe() throws Exception {
        Field field = sun.misc.Unsafe.class.getDeclaredField("theUnsafe");
        field.setAccessible(true);
        return (sun.misc.Unsafe) field.get(null);
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
