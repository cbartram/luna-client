import luna.ClientConfiguration;
import luna.ClientConfigurationFixture;
import luna.TabKeybinds;

import java.awt.event.KeyEvent;
import java.lang.reflect.Field;
import java.util.Properties;

/**
 * Checks the side tab hotkeys and their rows in the settings panel, Enter on the login screen, and Tab replying to the
 * last private message.
 * Keys go through the real {@code updateChatbox} and private messages through the real {@code parseIncomingPacket}.
 * The test clients encrypt opcodes with a cipher that adds nothing, so a sent packet is checked by its raw bytes.
 */
public final class HotkeysTest {
    private static final int F1 = 1008, F4 = 1011, F5 = 1012, F6 = 1013, F7 = 1014, F12 = 1019;
    private static final String OLD_DEFAULT = "0,1,2,3,4,5,6,8,9,11,12,13";
    private static final int TAB = 9, ENTER = 10, ESC = 27;
    private static final int REPORT_ABUSE = 523, NPC_DIALOGUE = 4882;
    private static final int PRIVATE_MESSAGE_OPCODE = 135, SEND_PRIVATE_MESSAGE_OPCODE = 227;

    public static void main(String[] args) throws Exception {
        try (ClientConfigurationFixture configurationFixture = ClientConfigurationFixture.install()) {
            JagInterface[] previousInterfaces = JagInterface.interfaces;
            TabKeybinds previousKeybinds = client.settings.tabKeybinds;
            boolean previousEsc = client.settings.escClosesInterface;
            try {
                client.settings.tabKeybinds = TabKeybinds.defaults();
                client.settings.escClosesInterface = true;
                keybindTable();
                settings(configurationFixture);
                functionKeysOpenTabs();
                functionKeysWhileTyping();
                functionKeysSkipEmptyTabs();
                keyMatchesClick();
                plainKeysOpenTabs();
                plainKeysLeaveTypingAlone();
                dialogueKeysComeFirst();
                keybindRows(configurationFixture);
                refusedKeys();
                loginEnter();
                keyboardRepeats();
                tabWithoutPrivateMessages();
                privateMessagesRememberTheSender();
                tabRepliesToTheLastSender();
                tabOnACommandLine();
                tabLeavesDialoguesAndPromptsAlone();
            } finally {
                JagInterface.interfaces = previousInterfaces;
                client.settings.tabKeybinds = previousKeybinds;
                client.settings.escClosesInterface = previousEsc;
            }
            System.out.println("HotkeysTest passed");
        }
    }

    private static void keybindTable() {
        TabKeybinds keys = TabKeybinds.defaults();
        int[] expected = {0, 1, 2, 3, 4, 5, 6, 8, 9, 11, 12, 13};
        for (int key = 0; key < TabKeybinds.KEY_COUNT; key++)
            check(keys.tabFor(F1 + key) == expected[key] && keys.keyOf(expected[key]) == F1 + key,
                    "F" + (key + 1) + " opens tab " + expected[key]);
        check(keys.tabFor(F1 - 1) == TabKeybinds.NONE && keys.tabFor(F12 + 1) == TabKeybinds.NONE
                && keys.tabFor(TAB) == TabKeybinds.NONE && keys.tabFor('q') == TabKeybinds.NONE,
                "keys other than F1 to F12 open nothing by default");
        check(keys.keyOf(10) == TabKeybinds.NONE, "Logout has no key by default");
        check(keys.toString().equals(TabKeybinds.DEFAULT), "the saved form reads back as itself");

        check(TabKeybinds.parse(OLD_DEFAULT).toString().equals(TabKeybinds.DEFAULT),
                "a list of twelve tabs reads as the same F keys");
        check(TabKeybinds.parse(" 5, 1,2,3,4,-1,6,8,9,11,12,-1 ").toString()
                        .equals("1:F2,2:F3,3:F4,4:F5,5:F1,6:F7,8:F8,9:F9,11:F10,12:F11"),
                "such a list may have spaces and -1 for no tab");
        check(TabKeybinds.parse("3,3,3,3,3,3,3,3,3,3,3,3").toString().equals("3:F1"),
                "a tab such a list names twice keeps its first key");
        check(TabKeybinds.parse(" 3 : q, 5:E,0:f1,1:space,2:comma,4::,6:7").toString()
                .equals("0:F1,1:Space,2:Comma,3:Q,4::,5:E,6:7"), "pairs are read in any order and case");
        for (String bad : new String[]{"", "0,1,2,3,4,5,6,8,9,11,12", OLD_DEFAULT + ",0",
                "0,1,2,3,4,5,6,8,9,11,12,14", "0,1,2,3,4,5,6,8,9,11,12,-2", "0,1,2,3,4,5,6,8,9,11,12,x",
                "0,1,2,3,4,5,6,8,9,11,12,", "3:Q,", "3:", "x:Q", "14:Q", "-1:Q", "3:W", "3:d", "3:F13", "3:Enter",
                "3:Q,5:q", "3:Q,3:E", "0:F1,2"}) {
            try {
                TabKeybinds.parse(bad);
            } catch (IllegalArgumentException expectedFailure) {
                continue;
            }
            throw new AssertionError("'" + bad + "' is not a list of keybinds");
        }

        keys.bind(5, F1);
        check(keys.keyOf(5) == F1 && keys.keyOf(0) == TabKeybinds.NONE && keys.tabFor(F6) == TabKeybinds.NONE,
                "a key moves to the new tab, which loses the key it had, and leaves the old tab with none");
        keys.bind(5, 'Q');
        check(keys.tabFor('q') == 5 && keys.tabFor('Q') == 5 && keys.tabFor(F1) == TabKeybinds.NONE,
                "letters match with and without Shift");
        keys.bind(5, 'q');
        check(keys.keyOf(5) == 'q', "binding a tab to the key it has keeps it");
        for (int tab = 0; tab < TabKeybinds.TAB_COUNT; tab++) keys.bind(tab, TabKeybinds.NONE);
        check(TabKeybinds.parse(keys.toString()).toString().equals("none"), "no bindings at all are saved as none");

        for (int key : new int[] {'w', 'a', 's', 'd', 'W', 'A', 'S', 'D', ENTER, 13, TAB, 8, ESC, 0, 1, 2, 3, 4, 5, 127,
                163, 1000, 1003, 65535, TabKeybinds.NONE})
            check(!TabKeybinds.isBindable(key), "key " + key + " cannot open a tab");
        for (int key : new int[] {'q', 'E', '0', '9', ' ', '/', F1, F12})
            check(TabKeybinds.isBindable(key), "key " + key + " can open a tab");

        check(TabKeybinds.tabName(5).equals("Prayer") && TabKeybinds.tabName(11).equals("Settings")
                && TabKeybinds.tabName(13).equals("Music"), "tab names for the settings panel");
        check(TabKeybinds.keyName(TabKeybinds.NONE).equals("None") && TabKeybinds.keyName(F4).equals("F4")
                && TabKeybinds.keyName('q').equals("Q") && TabKeybinds.keyName('1').equals("1")
                && TabKeybinds.keyName(' ').equals("Space"), "key names for the settings panel");
    }

    private static void settings(ClientConfigurationFixture fixture) throws Exception {
        ClientSettings defaults = ClientSettings.load();
        check(defaults.tabKeybinds.toString().equals(TabKeybinds.DEFAULT),
                "the default bindings are used when the file has no setting");
        defaults.tabKeybinds.bind(5, F1);
        defaults.tabKeybinds.bind(3, '\\');
        defaults.save();
        Properties saved = ClientConfigurationFixture.read(fixture.path());
        check("1:F2,2:F3,3:\\,4:F5,5:F1,6:F7,8:F8,9:F9,11:F10,12:F11,13:F12".equals(saved.getProperty("tabKeybinds")),
                "the bindings are written to client.properties as one list");
        check("true".equals(saved.getProperty("escClosesInterface")), "the other settings are still saved");
        check(ClientSettings.load().tabKeybinds.tabFor(F1) == 5
                && ClientSettings.load().tabKeybinds.tabFor('\\') == 3, "the bindings are read back");
        for (int tab = 0; tab < TabKeybinds.TAB_COUNT; tab++) defaults.tabKeybinds.bind(tab, TabKeybinds.NONE);
        defaults.save();
        check(ClientSettings.load().tabKeybinds.toString().equals("none"), "no bindings at all can be saved");
        defaults.tabKeybinds = TabKeybinds.defaults();
        defaults.save();

        Properties old = ClientConfigurationFixture.read(fixture.path());
        old.setProperty("tabKeybinds", OLD_DEFAULT);
        java.nio.file.Path oldFile = fixture.directory().resolve("old.properties");
        ClientConfigurationFixture.write(oldFile, old);
        check(ClientConfiguration.load(oldFile).tabKeybinds().toString().equals(TabKeybinds.DEFAULT),
                "a file with the old list of twelve tabs still loads");

        Properties broken = ClientConfigurationFixture.read(fixture.path());
        broken.setProperty("tabKeybinds", "1,2,3");
        java.nio.file.Path brokenFile = fixture.directory().resolve("broken.properties");
        ClientConfigurationFixture.write(brokenFile, broken);
        try {
            ClientConfiguration.load(brokenFile);
            throw new AssertionError("a broken keybind list is rejected");
        } catch (IllegalArgumentException expected) {
            check(expected.getMessage().contains("tabKeybinds"), "the error names the setting");
        }
    }

    private static void functionKeysOpenTabs() throws Exception {
        client game = newClient();
        game.tabId = 0;
        press(game, F4);
        check(game.tabId == 3 && game.aBoolean1181 && game.aBoolean950, "F4 opens the inventory and redraws the tabs");
        clearRedraw(game);
        press(game, F7);
        check(game.tabId == 6 && game.aBoolean1181 && game.aBoolean950, "F7 opens the magic tab");

        // the report abuse screen takes letters and digits, not F keys
        game.anInt1169 = REPORT_ABUSE;
        game.anInt1231 = REPORT_ABUSE;
        game.aString839 = "ab";
        press(game, F1);
        check(game.tabId == 0 && game.aString839.equals("ab"), "F keys work beside the report abuse screen");
        game.anInt1169 = game.anInt1231 = -1;

        // the click path skips the tabs while a fullscreen interface is open, and so do the keys
        game.anInt1053 = 6000;
        clearRedraw(game);
        press(game, F4);
        check(game.tabId == 0 && !game.aBoolean1181 && !game.aBoolean950,
                "F keys do nothing while a fullscreen interface is open");
        game.anInt1053 = -1;

        client.settings.tabKeybinds.bind(13, TabKeybinds.NONE);
        clearRedraw(game);
        press(game, F12);
        check(game.tabId == 0 && !game.aBoolean1181 && !game.aBoolean950, "a key bound to no tab does nothing");
        client.settings.tabKeybinds = TabKeybinds.defaults();
        check(game.anInt35 == game.anInt34, "every key was read");
    }

    private static void functionKeysWhileTyping() throws Exception {
        client game = newClient();
        game.chatActive = true;
        game.chatInput = "hel";
        press(game, F6);
        check(game.tabId == 5 && game.chatActive && game.chatInput.equals("hel"),
                "F keys open tabs while the chat line is typed in, and leave the line alone");

        game.chatboxInterfaceType = 1;
        game.chatboxInput = "12";
        press(game, F4);
        check(game.tabId == 3 && game.chatboxInterfaceType == 1 && game.chatboxInput.equals("12"),
                "F keys open tabs while an amount is typed, and leave the amount alone");
        game.chatboxInterfaceType = 0;

        game.aBoolean866 = true;
        game.userInputString = "bob";
        press(game, F1);
        check(game.tabId == 0 && game.aBoolean866 && game.userInputString.equals("bob"),
                "F keys open tabs while a name is typed, and leave the name alone");
    }

    private static void functionKeysSkipEmptyTabs() throws Exception {
        client game = newClient();
        game.anIntArray1081[5] = -1;
        press(game, F6);
        check(game.tabId == 3 && !game.aBoolean1181 && !game.aBoolean950, "a key bound to an empty tab does nothing");
        game.openTab(14);
        game.openTab(-1);
        check(game.tabId == 3 && !game.aBoolean950, "tab indices outside the tab row are ignored");
    }

    /**
     * A key leaves the client in the state a click on the same tab stone leaves it, also for a flashing tab. The tab
     * redraw then sends opcode 119 and stops the flash for both alike, since it only reads that state.
     */
    private static void keyMatchesClick() throws Exception {
        // tab, default key, and the centre of its stone in the fixed layout with the 377 art
        int[][] tabs = {{0, F1, 556, 187}, {4, F5, 681, 187}, {6, F7, 739, 187}, {12, F1 + 10, 711, 485}};
        for (int[] tab : tabs) {
            client clicked = newClient();
            clicked.anInt1213 = tab[0];
            clicked.layout = ClientLayout.create(false, 765, 503);
            field("modernSprites").set(clicked, new ModernSprites());
            clicked.anInt28 = 1;
            clicked.anInt29 = tab[2];
            clicked.anInt30 = tab[3];
            clicked.processMouseClickOnTabs21();

            client pressed = newClient();
            pressed.anInt1213 = tab[0];
            press(pressed, tab[1]);
            check(clicked.tabId == tab[0] && pressed.tabId == clicked.tabId
                            && pressed.aBoolean1181 == clicked.aBoolean1181 && pressed.aBoolean950 == clicked.aBoolean950
                            && pressed.anInt1213 == clicked.anInt1213,
                    "a key opens flashing tab " + tab[0] + " the way a click on its stone does");
        }
    }

    private static void plainKeysOpenTabs() throws Exception {
        client.settings.tabKeybinds.bind(3, 'q');
        client.settings.tabKeybinds.bind(5, 'e');
        client game = newClient();
        press(game, 'e');
        check(game.tabId == 5 && game.aBoolean1181 && game.aBoolean950, "E opens the prayer tab");
        press(game, 'Q');
        check(game.tabId == 3 && game.chatInput.isEmpty(), "Shift+Q opens the same tab as Q");
        press(game, 'x');
        check(game.tabId == 3, "a key with no tab opens nothing");
        press(game, F1);
        check(game.tabId == 0, "the F keys still open their tabs");
        game.anInt1053 = 6000;
        press(game, 'q');
        check(game.tabId == 0, "plain keys do nothing while a fullscreen interface is open");
        client.settings.tabKeybinds = TabKeybinds.defaults();
    }

    private static void plainKeysLeaveTypingAlone() throws Exception {
        client.settings.tabKeybinds.bind(5, 'q');
        client.settings.tabKeybinds.bind(6, '1');
        client game = newClient();
        press(game, ENTER | JagApplet.KEY_REPEAT);
        check(!game.chatActive, "an Enter held since the login screen does not open the chat line");
        press(game, ENTER);
        press(game, ENTER | JagApplet.KEY_REPEAT);
        check(game.chatActive, "holding the Enter that opened the chat line does not close it");
        press(game, 'q');
        check(game.tabId == 3 && game.chatInput.equals("q"), "after Enter the key types into the chat line");
        press(game, ESC);
        press(game, 'q');
        check(game.tabId == 5 && game.chatInput.isEmpty(), "once the line is closed it opens its tab");

        game.tabId = 3;
        game.chatboxInterfaceType = 1;
        press(game, '1');
        check(game.tabId == 3 && game.chatboxInput.equals("1"), "an amount prompt takes the key");
        game.chatboxInterfaceType = 0;
        for (int prompt : new int[] {1, BankSearch.PROMPT}) {
            game.aBoolean866 = true;
            game.anInt1221 = prompt;
            game.userInputString = "";
            press(game, 'q');
            check(game.tabId == 3 && game.userInputString.equals("q"), "prompt " + prompt + " takes the key");
        }
        game.aBoolean866 = false;
        game.anInt1169 = game.anInt1231 = REPORT_ABUSE;
        press(game, 'q');
        check(game.tabId == 3 && game.aString839.equals("q"), "the report abuse screen takes the key");
        client.settings.tabKeybinds = TabKeybinds.defaults();
    }

    /** Space continues a dialogue before it opens its tab, and holding it down past the last page opens nothing. */
    private static void dialogueKeysComeFirst() throws Exception {
        client.settings.tabKeybinds.bind(5, ' ');
        client.settings.tabKeybinds.bind(6, 'q');
        client game = newClient();
        game.aString1058 = "Click to continue";
        press(game, ' ');
        check(game.aString1058 == null && game.tabId == 3, "Space answers the message instead of opening its tab");
        press(game, ' ' | JagApplet.KEY_REPEAT);
        check(game.tabId == 3, "the held key's repeats open no tab");
        press(game, ' ');
        check(game.tabId == 5, "once released, Space opens its tab");

        JagInterface dialogue = new JagInterface();
        dialogue.id = NPC_DIALOGUE;
        JagInterface.interfaces[NPC_DIALOGUE] = dialogue;
        game.anInt988 = NPC_DIALOGUE;
        press(game, 'q');
        check(game.tabId == 6 && game.anInt988 == NPC_DIALOGUE, "a key the dialogue does not use opens its tab");
        client.settings.tabKeybinds = TabKeybinds.defaults();
    }

    /** The Keybinds page of the settings panel: one key per tab, and a button that restores them. */
    private static void keybindRows(ClientConfigurationFixture fixture) throws Exception {
        client game = settingsClient();
        OptionsPanel panel = game.optionsPanel();
        int inventory = OptionsRows.element(panel, "Inventory", OptionsPanel.CAPTURE);
        int clear = OptionsRows.element(panel, "Inventory", OptionsPanel.CLEAR);
        int[] menu = panel.menuElements(inventory);
        check(menu.length == 2 && menu[0] == clear && menu[1] == inventory
                        && "Clear @gre@Inventory".equals(panel.option(clear)),
                "a row's left click sets its key, and its menu can clear it");
        check(panel.page().rows.get(OptionsRows.row(panel, "Inventory")).text.get().equals("F4"),
                "the row shows the tab's key");

        panel.use(inventory, true);
        check(panel.capturing(), "a click on the row waits for a key");
        game.keyCodeHeld['A'] = true;
        check(!game.cameraKeyHeld(1), "the camera keys rest");
        game.keyCodeHeld['A'] = false;
        press(game, 65535);
        press(game, 5);
        check(panel.capturing(), "Shift and Ctrl alone are not the key");
        clearRedraw(game);
        press(game, 'Q');
        check(!panel.capturing() && client.settings.tabKeybinds.keyOf(3) == 'q' && game.aBoolean1181
                && game.tabId == client.OPTIONS_TAB && !game.chatActive, "the next key becomes the tab's key and opens nothing");
        press(game, 'q' | JagApplet.KEY_REPEAT);
        check(game.tabId == client.OPTIONS_TAB, "nor do its repeats while it is held");
        check("0:F1,1:F2,2:F3,3:Q,4:F5,5:F6,6:F7,8:F8,9:F9,11:F10,12:F11,13:F12".equals(
                ClientConfigurationFixture.read(fixture.path()).getProperty("tabKeybinds")), "the binding is saved");
        press(game, 'q');
        check(game.tabId == 3, "once released, the key opens the tab");

        game.tabId = client.OPTIONS_TAB;
        panel.use(OptionsRows.element(panel, "Prayer", OptionsPanel.CAPTURE), true);
        press(game, F1);
        check(client.settings.tabKeybinds.tabFor(F1) == 5 && client.settings.tabKeybinds.keyOf(0) == TabKeybinds.NONE
                && game.tabId == client.OPTIONS_TAB, "an F key can be given too, and moves from the tab that had it");
        panel.use(OptionsRows.element(panel, "Prayer", OptionsPanel.CAPTURE), true);
        press(game, ESC);
        check(!panel.capturing() && client.settings.tabKeybinds.keyOf(5) == F1, "Esc leaves the key as it was");
        panel.use(OptionsRows.element(panel, "Prayer", OptionsPanel.CAPTURE), true);
        press(game, 8);
        check(!panel.capturing() && client.settings.tabKeybinds.keyOf(5) == TabKeybinds.NONE, "Backspace clears it");
        panel.use(clear, false);
        check(client.settings.tabKeybinds.keyOf(3) == TabKeybinds.NONE, "so does Clear in the menu");
        panel.use(inventory, true);
        panel.use(OptionsPanel.BACK, true);
        check(!panel.capturing(), "leaving the page stops waiting");
        OptionsRows.open(panel, "Keybinds");

        panel.use(OptionsRows.button(panel, "Restore defaults"), false);
        check(client.settings.tabKeybinds.toString().equals(TabKeybinds.DEFAULT)
                        && TabKeybinds.DEFAULT.equals(ClientConfigurationFixture.read(fixture.path())
                        .getProperty("tabKeybinds")),
                "Restore defaults restores and saves the default keys");
    }

    /** Keys that already do something are refused with one message each, and the row goes on waiting. */
    private static void refusedKeys() throws Exception {
        client game = settingsClient();
        OptionsPanel panel = game.optionsPanel();
        panel.use(OptionsRows.element(panel, "Inventory", OptionsPanel.CAPTURE), true);
        for (int key : new int[] {'w', 'A', 's', 'd', ENTER, TAB, 1000}) {
            game.aStringArray1298[0] = null;
            press(game, key);
            check(panel.capturing() && game.aStringArray1298[0] != null && !game.chatActive,
                    "key " + key + " is refused with a message");
        }
        game.aStringArray1298[0] = null;
        press(game, 'w' | JagApplet.KEY_REPEAT);
        check(game.aStringArray1298[0] == null, "a held key is refused once");
        game.keyStatus[1] = 1;
        game.updateChatbox();
        check(panel.capturing() && game.aStringArray1298[0] != null, "so is an arrow key");
        check(!game.cameraKeyHeld(1), "which does not turn the camera meanwhile");
        game.aStringArray1298[0] = null;
        game.updateChatbox();
        check(game.aStringArray1298[0] == null, "and only when it is pressed");
        game.keyStatus[3] = 1;
        game.updateChatbox();
        check(game.aStringArray1298[0] != null, "a second arrow is refused too");
        game.aStringArray1298[0] = null;
        game.updateChatbox();
        game.updateChatbox();
        check(game.aStringArray1298[0] == null, "and holding both says nothing more");
        check(client.settings.tabKeybinds.toString().equals(TabKeybinds.DEFAULT), "the bindings stay as they were");
    }

    /** Enter in the password field logs in, once per press. */
    private static void loginEnter() throws Exception {
        LoginClient game = (LoginClient) unsafe().allocateInstance(LoginClient.class);
        prepare(game);
        game.isLoggedIn = false;
        game.loginScreenState = 2;
        field("loginPreferences").set(game, new luna.LoginPreferences());
        game.thisPlayerName = "";
        game.thisPlayerPassword = "";
        type(game, "bob");
        type(game, ENTER);
        check(game.anInt977 == 1 && game.attempts == 0, "Enter in the username field moves to the password");
        type(game, ENTER);
        check(game.anInt977 == 1 && game.attempts == 0, "Enter without a password waits for one");
        type(game, "pass");
        type(game, TAB);
        check(game.anInt977 == 0 && game.attempts == 0, "Tab still switches fields");
        type(game, TAB);
        type(game, ENTER);
        check(game.attempts == 1 && game.anInt977 == 1 && game.thisPlayerName.equals("bob")
                && game.thisPlayerPassword.equals("pass"), "Enter in the password field logs in");
        type(game, ENTER | JagApplet.KEY_REPEAT);
        check(game.attempts == 1, "holding Enter tries once");
        type(game, ENTER);
        check(game.attempts == 2, "pressing it again tries again");
        game.thisPlayerName = "";
        type(game, ENTER);
        check(game.attempts == 2 && game.anInt977 == 0, "without a username Enter goes to that field");
    }

    /** The keyboard sends a pressed event for every repeat; only those after the first, until the release, are marked. */
    private static void keyboardRepeats() throws Exception {
        client game = newClient();
        java.awt.Component source = new java.awt.Container();
        int[] codes = {'Q', 16, 'Q', 'Q', 'E'};
        char[] chars = {'q', KeyEvent.CHAR_UNDEFINED, 'Q', 'q', 'e'};
        boolean[] repeated = {false, false, true, false, false};
        for (int index = 0; index < codes.length; index++) {
            if (index == 3) game.keyReleased(new KeyEvent(source, KeyEvent.KEY_RELEASED, 0, 0, 'Q', 'Q'));
            game.keyPressed(new KeyEvent(source, KeyEvent.KEY_PRESSED, 0, 0, codes[index], chars[index]));
            check(game.readCharFromChatbox() == chars[index] && game.keyRepeated == repeated[index],
                    "key event " + index + (repeated[index] ? " is" : " is not") + " a repeat");
        }
        check(game.readCharFromChatbox() == -1, "nothing else was queued");
    }

    private static void tabWithoutPrivateMessages() throws Exception {
        client game = newClient();
        press(game, TAB);
        check(!game.aBoolean866 && !game.chatActive && game.chatInput.isEmpty(),
                "with no private message and no command, Tab does nothing");

        setLastCommand(game, "::bank");
        press(game, TAB);
        check(!game.aBoolean866 && game.chatActive && game.chatInput.equals("::bank"),
                "with no private message, Tab brings back the last command");
    }

    private static void privateMessagesRememberTheSender() throws Exception {
        client game = newClient();
        long zezima = StringUtils.encodeBase37("zezima");
        receivePrivateMessage(game, zezima, 1, 0, "hello there");
        check(lastSender(game) == zezima, "a private message remembers its sender");
        check(game.aStringArray1298[0].trim().equalsIgnoreCase("hello there") && game.anIntArray1296[0] == 3,
                "the message is still shown");

        long ignored = StringUtils.encodeBase37("spammer");
        game.ignores[0] = ignored;
        game.ignoresCount = 1;
        receivePrivateMessage(game, ignored, 2, 0, "buy gold");
        check(lastSender(game) == zezima, "a message from an ignored player is not replied to");

        long other = StringUtils.encodeBase37("bob");
        receivePrivateMessage(game, other, 1, 0, "same id again");
        check(lastSender(game) == zezima, "a message the client already showed does not change the sender");

        receivePrivateMessage(game, other, 3, 1, "from a moderator");
        check(lastSender(game) == other && game.anIntArray1296[0] == 7, "a moderator's message is replied to as well");
    }

    private static void tabRepliesToTheLastSender() throws Exception {
        client game = newClient();
        long zezima = StringUtils.encodeBase37("zezima");
        setLastSender(game, zezima);
        setLastCommand(game, "::bank");
        press(game, TAB);
        check(game.aBoolean866 && game.anInt1221 == 3 && game.aLong1141 == zezima
                        && "Enter message to send to Zezima".equals(game.aString937) && game.userInputString.isEmpty()
                        && game.aBoolean1240,
                "Tab opens the private message prompt for the last sender");
        check(!game.chatActive && game.chatInput.isEmpty(), "the chat line is left closed");

        for (char character : "hi".toCharArray())
            press(game, character);
        int position = game.outBuffer.position;
        press(game, ENTER);
        byte[] sent = game.outBuffer.buffer;
        long recipient = 0;
        for (int index = 0; index < 8; index++)
            recipient = recipient << 8 | (sent[position + 2 + index] & 0xff);
        check(!game.aBoolean866 && (sent[position] & 0xff) == SEND_PRIVATE_MESSAGE_OPCODE && recipient == zezima
                        && (sent[position + 1] & 0xff) == game.outBuffer.position - position - 2,
                "Enter sends the reply to the sender");
        check(game.aStringArray1297[0].equals("Zezima") && game.anIntArray1296[0] == 6,
                "the reply is shown as a sent private message");

        // Tab while typing a public message opens the prompt and keeps the typed line for later
        game.chatActive = true;
        game.chatInput = "hello";
        press(game, TAB);
        check(game.aBoolean866 && game.chatInput.equals("hello"), "Tab on a typed line opens the reply prompt");
        press(game, ESC);
        check(!game.aBoolean866 && game.chatActive && game.chatInput.equals("hello"),
                "Esc cancels the reply and the typed line is back");
    }

    private static void tabOnACommandLine() throws Exception {
        client game = newClient();
        setLastSender(game, StringUtils.encodeBase37("zezima"));
        setLastCommand(game, "::bank");
        game.chatActive = true;
        game.chatInput = "::";
        press(game, TAB);
        check(!game.aBoolean866 && game.chatInput.equals("::bank"), "Tab on a \"::\" line brings back the last command");

        setLastCommand(game, "");
        game.chatInput = "::";
        press(game, TAB);
        check(!game.aBoolean866 && game.chatInput.equals("::"),
                "Tab on a \"::\" line with no command does nothing rather than reply");
    }

    private static void tabLeavesDialoguesAndPromptsAlone() throws Exception {
        client game = newClient();
        setLastSender(game, StringUtils.encodeBase37("zezima"));
        JagInterface dialogue = new JagInterface();
        dialogue.id = NPC_DIALOGUE;
        JagInterface.interfaces[NPC_DIALOGUE] = dialogue;
        game.anInt988 = NPC_DIALOGUE;
        press(game, TAB);
        check(!game.aBoolean866, "Tab does nothing while a chatbox dialogue is open");
        game.anInt988 = -1;

        game.chatboxInterfaceType = 1;
        game.chatboxInput = "5";
        press(game, TAB);
        check(!game.aBoolean866 && game.chatboxInterfaceType == 1 && game.chatboxInput.equals("5"),
                "Tab does nothing while an amount is typed");
        game.chatboxInterfaceType = 0;

        game.aBoolean866 = true;
        game.anInt1221 = 1;
        game.userInputString = "bo";
        press(game, TAB);
        check(game.anInt1221 == 1 && game.userInputString.equals("bo"),
                "Tab does nothing while a friend's name is typed");
    }

    /** Feeds a private message packet to the real packet reader. */
    private static void receivePrivateMessage(client game, long sender, int messageId, int rights, String text)
            throws Exception {
        JagBuffer payload = new JagBuffer(new byte[200]);
        payload.putLong(sender);
        payload.putInt(messageId);
        payload.putByte(rights);
        ChatCompressor.compress(text, payload);
        int size = SizeConstants.INCOMING_PACKET_LENGTHS[PRIVATE_MESSAGE_OPCODE];
        check(size == -1, "private messages have a one byte length");
        byte[] packet = new byte[2 + payload.position];
        packet[0] = (byte) PRIVATE_MESSAGE_OPCODE;
        packet[1] = (byte) payload.position;
        System.arraycopy(payload.buffer, 0, packet, 2, payload.position);
        MemorySocket connection = (MemorySocket) unsafe().allocateInstance(MemorySocket.class);
        connection.data = packet;
        game.connection = connection;
        game.opcode = -1;
        check(game.parseIncomingPacket() && game.opcode == -1, "the private message packet is read");
        game.connection = null;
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

    private static void clearRedraw(client game) {
        game.aBoolean1181 = false;
        game.aBoolean950 = false;
    }

    private static long lastSender(client game) throws Exception {
        return (long) field("lastPrivateSender").get(game);
    }

    private static void setLastSender(client game, long sender) throws Exception {
        field("lastPrivateSender").set(game, sender);
    }

    private static void setLastCommand(client game, String command) throws Exception {
        field("lastCommand").set(game, command);
    }

    private static Field field(String name) throws Exception {
        Field field = client.class.getDeclaredField(name);
        field.setAccessible(true);
        return field;
    }

    private static void press(client game, int key) {
        game.inputBuffer[game.anInt35] = key;
        game.anInt35 = game.anInt35 + 1 & 0x7f;
        game.updateChatbox();
    }

    /**
     * A logged in client without a window: every tab holds an interface, the inventory is open, and nothing else is.
     * See the pitfall about keys pushed into a test client for the fields an allocated client needs.
     */
    private static client newClient() throws Exception {
        if (JagInterface.interfaces == null || JagInterface.interfaces.length < 20000)
            JagInterface.interfaces = new JagInterface[20000];
        client game = (client) unsafe().allocateInstance(client.class);
        prepare(game);
        return game;
    }

    private static void prepare(client game) throws Exception {
        game.inputBuffer = new int[128];
        game.keyCodeHeld = new boolean[256];
        game.outBuffer = new JagBuffer(new byte[5000]);
        game.outBuffer.random = new IsaacRandom(new int[4]) {
            @Override
            public int nextInt() {
                return 0;
            }
        };
        game.buffer = new JagBuffer(new byte[5000]);
        game.keyStatus = new int[128];
        game.aByte901 = -123;
        game.anIntArray1296 = new int[100];
        game.aStringArray1297 = new String[100];
        game.aStringArray1298 = new String[100];
        game.anIntArray1258 = new int[100];
        game.ignores = new long[100];
        game.anInt921 = 8;
        game.anInt1178 = 300;
        game.anInt1169 = game.anInt1089 = game.anInt988 = game.anInt1053 = -1;
        game.openInterfaceID = game.anInt1231 = game.anInt1191 = game.anInt1213 = -1;
        game.anIntArray1081 = new int[15];
        for (int tab = 0; tab < 14; tab++)
            game.anIntArray1081[tab] = tab == 7 ? -1 : 100 + tab;
        game.anIntArray1081[14] = -1;
        game.tabId = 3;
        game.chatInput = "";
        game.chatboxInput = "";
        game.userInputString = "";
        game.aString839 = "";
        setLastCommand(game, "");
        game.rightClickOptions = new String[500];
        game.anIntArray979 = new int[500];
        game.anIntArray980 = new int[500];
        game.anIntArray981 = new int[500];
        game.anIntArray982 = new int[500];
        game.isLoggedIn = true;
    }

    /** A client with the Keybinds page of the settings panel open. */
    private static client settingsClient() throws Exception {
        client game = newClient();
        game.tabId = client.OPTIONS_TAB;
        game.anIntArray1081[client.OPTIONS_TAB] = client.OPTIONS_INTERFACE;
        OptionsRows.open(game.optionsPanel(), "Keybinds");
        return game;
    }

    /** Counts login attempts instead of connecting to a server. */
    private static final class LoginClient extends client {
        int attempts;

        @Override
        public void login(String username, String password, boolean reconnecting) {
            attempts++;
        }
    }

    /** Runs one tick of the login screen for each key. */
    private static void type(client game, int... keys) {
        for (int key : keys) {
            game.inputBuffer[game.anInt35] = key;
            game.anInt35 = game.anInt35 + 1 & 0x7f;
            game.method149(-1);
        }
    }

    private static void type(client game, String text) {
        type(game, text.chars().toArray());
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
