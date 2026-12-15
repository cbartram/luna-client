import luna.ClientConfiguration;
import luna.ClientConfigurationFixture;
import luna.TabKeybinds;

import java.lang.reflect.Field;
import java.util.Properties;

/**
 * Checks the F key side tab hotkeys and their {@code ::keybind} command, and Tab replying to the last private message.
 * Keys go through the real {@code updateChatbox} and private messages through the real {@code parseIncomingPacket}.
 * The test clients encrypt opcodes with a cipher that adds nothing, so a sent packet is checked by its raw bytes.
 */
public final class HotkeysTest {
    private static final int F1 = 1008, F4 = 1011, F5 = 1012, F6 = 1013, F7 = 1014, F12 = 1019;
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
                keybindCommand(configurationFixture);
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
            check(keys.tabFor(F1 + key) == expected[key], "F" + (key + 1) + " opens tab " + expected[key]);
        check(keys.tabFor(F1 - 1) == TabKeybinds.NONE && keys.tabFor(F12 + 1) == TabKeybinds.NONE
                && keys.tabFor(TAB) == TabKeybinds.NONE, "keys other than F1 to F12 open nothing");
        for (int key = 0; key < TabKeybinds.KEY_COUNT; key++)
            check(keys.tabOfKey(key) != 10, "Logout has no key by default");
        check(TabKeybinds.parse(keys.toString()).toString().equals(TabKeybinds.DEFAULT),
                "the saved form reads back as itself");
        check(TabKeybinds.parse(" 0, 1,2,3,4,5,6,8,9,11,12,-1 ").tabFor(F12) == TabKeybinds.NONE,
                "spaces and -1 for no tab are accepted");
        for (String bad : new String[]{"", "0,1,2,3,4,5,6,8,9,11,12", "0,1,2,3,4,5,6,8,9,11,12,13,0",
                "0,1,2,3,4,5,6,8,9,11,12,14", "0,1,2,3,4,5,6,8,9,11,12,-2", "0,1,2,3,4,5,6,8,9,11,12,x",
                "0,1,2,3,4,5,6,8,9,11,12,"}) {
            try {
                TabKeybinds.parse(bad);
                throw new AssertionError("'" + bad + "' is not a keybind list");
            } catch (IllegalArgumentException expectedFailure) {
                // rejected as it should be
            }
        }

        keys.bind(0, 5);
        check(keys.tabOfKey(0) == 5 && keys.tabOfKey(5) == TabKeybinds.NONE,
                "binding a tab to a key clears the key it had, so a tab keeps one key");
        keys.bind(0, TabKeybinds.NONE);
        check(keys.tabOfKey(0) == TabKeybinds.NONE && keys.tabOfKey(1) == 1, "a key can be bound to no tab");
        keys.bind(2, TabKeybinds.NONE);
        keys.bind(3, TabKeybinds.NONE);
        check(keys.tabOfKey(2) == TabKeybinds.NONE && keys.tabOfKey(3) == TabKeybinds.NONE,
                "several keys can have no tab");

        check(TabKeybinds.keyNamed("F1") == 0 && TabKeybinds.keyNamed("f12") == 11 && TabKeybinds.keyNamed("F13") == -1
                && TabKeybinds.keyNamed("F0") == -1 && TabKeybinds.keyNamed("4") == -1
                && TabKeybinds.keyNamed("Fx") == -1, "F key names");
        check(TabKeybinds.tabNamed("Prayer") == 5 && TabKeybinds.tabNamed("stats") == 1 && TabKeybinds.tabNamed("inv") == 3
                && TabKeybinds.tabNamed("worn") == 4 && TabKeybinds.tabNamed("settings") == 11
                && TabKeybinds.tabNamed("logout") == 10 && TabKeybinds.tabNamed("none") == TabKeybinds.NONE
                && TabKeybinds.tabNamed("bank") == -2, "tab names");
        for (int tab = 0; tab < TabKeybinds.TAB_COUNT; tab++) {
            if (tab != 7)
                check(TabKeybinds.tabNamed(TabKeybinds.tabName(tab)) == tab, "tab " + tab + " has a name that reads back");
        }
        check(TabKeybinds.defaults().describe(0, 4).equals("F1 combat, F2 skills, F3 quests, F4 inventory"),
                "the listing names the keys and tabs");
        check(TabKeybinds.tabNames(false).equals("combat, skills, quests, inventory, equipment, prayer, magic")
                && TabKeybinds.tabNames(true).equals("friends, ignores, logout, options, emotes, music"),
                "the usage lists the tabs of each row");
    }

    private static void settings(ClientConfigurationFixture fixture) throws Exception {
        ClientSettings defaults = ClientSettings.load();
        check(defaults.tabKeybinds.toString().equals(TabKeybinds.DEFAULT),
                "the default bindings are used when the file has no setting");
        defaults.tabKeybinds.bind(0, 5);
        defaults.save();
        Properties saved = ClientConfigurationFixture.read(fixture.path());
        check("5,1,2,3,4,-1,6,8,9,11,12,13".equals(saved.getProperty("tabKeybinds")),
                "the bindings are written to client.properties as one list");
        check("true".equals(saved.getProperty("escClosesInterface")), "the other settings are still saved");
        check(ClientSettings.load().tabKeybinds.tabFor(F1) == 5, "the bindings are read back");
        defaults.tabKeybinds = TabKeybinds.defaults();
        defaults.save();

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

        client.settings.tabKeybinds.bind(11, TabKeybinds.NONE);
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

    private static void keybindCommand(ClientConfigurationFixture fixture) throws Exception {
        client game = newClient();
        check(game.handleClientCommand("::keybind F4 prayer"), "::keybind is a client command");
        check(client.settings.tabKeybinds.tabFor(F4) == 5 && client.settings.tabKeybinds.tabFor(F6) == TabKeybinds.NONE,
                "::keybind F4 prayer moves prayer from F6 to F4");
        check(game.aStringArray1298[0].equals("F4 opens the prayer tab (F6 now opens no tab)."),
                "the reply names the key that lost its tab");
        press(game, F4);
        check(game.tabId == 5, "F4 now opens the prayer tab");
        check("0,1,2,5,4,-1,6,8,9,11,12,13".equals(ClientConfigurationFixture.read(fixture.path())
                .getProperty("tabKeybinds")), "the command saves the bindings");

        check(game.handleClientCommand("::keybind f10 none") && client.settings.tabKeybinds.tabFor(F1 + 9) == -1
                && game.aStringArray1298[0].equals("F10 opens no tab."), "::keybind f10 none clears a key");
        check(game.handleClientCommand("::keybind F12 logout") && client.settings.tabKeybinds.tabFor(F12) == 10,
                "Logout can be given a key");

        String before = client.settings.tabKeybinds.toString();
        for (String bad : new String[]{"::keybind F13 prayer", "::keybind F4 bank", "::keybind F4", "::keybind prayer F4",
                "::keybind F4 prayer magic", "::keybind clear"}) {
            check(game.handleClientCommand(bad) && client.settings.tabKeybinds.toString().equals(before),
                    bad + " changes nothing");
            check(game.aStringArray1298[2].startsWith("Usage: ::keybind")
                            && game.aStringArray1298[1].startsWith("Tabs: combat")
                            && game.aStringArray1298[0].endsWith("music."),
                    bad + " shows the usage and the tab names");
        }

        check(game.handleClientCommand("::keybind"), "::keybind alone is taken");
        check(game.aStringArray1298[2].equals("F1 combat, F2 skills, F3 quests, F4 prayer")
                        && game.aStringArray1298[1].equals("F5 equipment, F6 none, F7 magic, F8 friends")
                        && game.aStringArray1298[0].equals("F9 ignores, F10 none, F11 emotes, F12 logout"),
                "::keybind lists every key");

        check(game.handleClientCommand("::keybind reset")
                        && client.settings.tabKeybinds.toString().equals(TabKeybinds.DEFAULT)
                        && TabKeybinds.DEFAULT.equals(ClientConfigurationFixture.read(fixture.path())
                        .getProperty("tabKeybinds")),
                "::keybind reset restores and saves the defaults");
        check(!game.handleClientCommand("::keybinds"), "a longer command is not taken");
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
