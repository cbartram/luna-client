import luna.ClientConfigurationFixture;

import java.io.ByteArrayOutputStream;
import java.lang.reflect.Field;
import java.util.List;
import java.util.Map;

/**
 * Checks the item search of the Grand Exchange: which items the text typed finds and in which order, the last search,
 * an empty result, what a click or Enter sends, and that only the prompt the server marked opens the search.
 *
 * @author cbartram
 */
public final class ExchangeSearchTest {
    private static final int BACKSPACE = 8, ENTER = 10, ESCAPE = 27, ANSWER_OPCODE = 75;
    private static final int HINT = 19_076, FIRE_CAPE = 6570;
    private static final Map<Integer, String> NAMES = Map.of(
            1, "Rune scimitar", 2, "rune axe", 3, "Adamant rune pouch", 4, "Law rune", 5, "Bronze axe",
            6, "Cape", 7, "Cape", 8, "Air rune", FIRE_CAPE, "Fire cape");
    /** Every named item but the Fire cape, and one without a name. */
    private static final int[] LISTED = {1, 2, 3, 4, 5, 6, 7, 8, 9};

    public static void main(String[] args) throws Exception {
        try (ClientConfigurationFixture ignored = ClientConfigurationFixture.install()) {
            listOfTheCache();
            itemsPastTheCache();
            order();
            typing();
            lastSearch();
            places();
            names();
            prompts();
            System.out.println("ExchangeSearchTest passed");
        }
    }

    private static void listOfTheCache() {
        for (byte[] none : new byte[][] {null, {}, {0, 5, 0, 0}, {0, 5, 0, 2, 0, 1}}) {
            ExchangeSearch search = new ExchangeSearch(NAMES::get);
            search.load(none);
            check(!search.available() && search.hintWidget() == -1, "a cache without a whole list has no search");
        }
        ExchangeSearch search = search();
        check(search.available() && search.hintWidget() == HINT, "the list names the hint widget");
    }

    /** An entry that the client's own item index does not reach is left out. */
    private static void itemsPastTheCache() {
        int count = ItemDefinition.count;
        try {
            ItemDefinition.count = 0;
            ExchangeSearch search = new ExchangeSearch();
            search.load(list());
            search.open();
            search.type('a');
            found(search);
        } finally {
            ItemDefinition.count = count;
        }
    }

    private static void order() {
        ExchangeSearch search = search();
        check(search.results().isEmpty(), "nothing is shown before anything is typed");
        type(search, "rune");
        found(search, 2, 1, 3, 8, 4);
        type(search, "RuNe");
        found(search, 2, 1, 3, 8, 4);
        type(search, " axe ");
        found(search, 5, 2);
        type(search, "cape");
        found(search, 6, 7);
        type(search, "fire");
        found(search);
        type(search, "fire cape");
        found(search);
        check(search.enterChoice() == null, "Enter picks nothing from an empty result");
        type(search, "   ");
        found(search);
    }

    private static void typing() {
        ExchangeSearch search = search();
        type(search, "axe");
        check(search.type(BACKSPACE) && search.query().equals("ax"), "backspace takes a character away");
        found(search, 5, 2);
        check(!search.type(9) && !search.type(200), "other keys type nothing");
        type(search, "x".repeat(60));
        check(search.query().length() == ExchangeSearch.MAX_LENGTH, "the text has a longest length");
        search.open();
        check(search.query().isEmpty() && !search.type(BACKSPACE), "a new search starts empty");
    }

    private static void lastSearch() {
        ExchangeSearch search = search();
        check(search.previous() == null && search.enterChoice() == null, "there is no last search yet");
        type(search, "rune s");
        check(search.enterChoice().id() == 1, "Enter picks the first result");
        search.picked(1);
        search.open();
        check(search.enterChoice().id() == 1 && search.previous().name().equals("Rune scimitar"),
                "Enter on nothing typed picks the last search");
        type(search, "zzz");
        check(search.enterChoice() == null, "text without a match does not fall back to the last search");
        search.picked(FIRE_CAPE);
        check(search.previous().id() == 1, "an item that is not listed is never the last search");
        search.forget();
        search.open();
        check(search.previous() == null && search.enterChoice() == null, "a logout forgets the last search");
    }

    private static void places() {
        ExchangeSearch search = search();
        check(search.itemAt(10, 10) == null, "nothing is under the mouse before anything is typed");
        type(search, "rune");
        check(search.itemAt(0, 6).id() == 2 && search.itemAt(154, 6).id() == 1 && search.itemAt(308, 37).id() == 3,
                "three items lie in the first row");
        check(search.itemAt(0, 38).id() == 8 && search.itemAt(154, 69).id() == 4, "the rest follow below");
        check(search.itemAt(308, 38) == null && search.itemAt(463, 6) == null && search.itemAt(0, 5) == null
                && search.itemAt(0, 70) == null, "nothing is beside, above or below the rows");
        check(!search.scrollable(), "two rows fit");
        type(search, "a");
        check(search.results().size() == 8 && search.scrollable()
                && search.contentHeight() == ExchangeSearch.VIEW_HEIGHT + 32, "three rows scroll");
        search.scrollTo(15);
        check(search.scroll() == 0 && search.position() == 15, "the list stays on a whole row");
        search.scrollTo(16);
        check(search.scroll() == 32, "and moves to the nearer one");
        search.scrollTo(1000);
        check(search.scroll() == 32 && search.position() == 32, "scrolling stops with the last two rows in place");
        check(search.itemAt(0, 38).id() == search.results().get(6).id(), "a click follows the scroll");
        search.scrollTo(-5);
        check(search.scroll() == 0, "scrolling stops at the first row");
        search.scrollTo(19);
        type(search, "cape");
        check(search.scroll() == 0, "another text starts at the top");
        check(search.itemAt(0, 6).id() == 6 && search.itemAt(154, 6).id() == 7, "items of one name keep their ids");
        search.picked(7);
        search.open();
        check(search.itemAt(200, 5).id() == 7 && search.itemAt(200, 40) == null, "the last search can be clicked");
    }

    private static void names() {
        check(ExchangeSearch.wrap("Rune axe", 10, String::length).equals(List.of("Rune axe")), "a short name stays");
        check(ExchangeSearch.wrap("Adamant rune pouch", 10, String::length).equals(List.of("Adamant", "rune pouch")),
                "a long name breaks at a space");
        check(ExchangeSearch.wrap("Abcdefghijklmnopqrstuvwxyz", 10, String::length)
                .equals(List.of("Abcdefghij", "klmnopqrst")), "what does not fit two lines is cut off");
    }

    /** The prompts as server packet 58 opens them, through the client's own key handling. */
    private static void prompts() throws Exception {
        JagInterface[] before = JagInterface.interfaces;
        try {
            JagInterface.interfaces = new JagInterface[HINT + 1];
            JagInterface hint = new JagInterface();
            JagInterface.interfaces[HINT] = hint;
            client game = newClient();

            game.openNumberPrompt();
            check(game.chatboxInterfaceType == 1, "a prompt without the mark asks for a number");

            open(game, hint);
            check(game.chatboxInterfaceType == ExchangeSearch.CHATBOX_TYPE, "a marked prompt opens the search");
            check(hint.aString230.isEmpty(), "the search takes away what was to be typed");
            check(game.localVarps[ExchangeSearch.VARP] == 0, "the mark is used up");
            game.openNumberPrompt();
            check(game.chatboxInterfaceType == 1, "the prompt that follows asks for a number again");

            open(game, hint);
            int position = game.outBuffer.position;
            press(game, ENTER);
            check(game.outBuffer.position == position && game.chatboxInterfaceType == ExchangeSearch.CHATBOX_TYPE,
                    "Enter with nothing typed and no last search does nothing");
            for (char key : "rune sx".toCharArray()) press(game, key);
            press(game, ENTER);
            check(game.outBuffer.position == position, "Enter on an empty result sends nothing");
            press(game, BACKSPACE);
            press(game, ENTER);
            check(sent(game, position) == 1 && game.chatboxInterfaceType == 0, "Enter sends the first result");

            open(game, hint);
            position = game.outBuffer.position;
            press(game, ENTER);
            check(sent(game, position) == 1, "Enter sends the last search");

            open(game, hint);
            position = game.outBuffer.position;
            press(game, ESCAPE);
            check(game.chatboxInterfaceType == 0 && game.outBuffer.position == position, "Escape closes the search");
            game.openNumberPrompt();
            check(game.chatboxInterfaceType == 1, "no mark is left after Escape");

            game.exchangeSearch.load(null);
            hint.aString230 = "Type the id";
            game.localVarps[ExchangeSearch.VARP] = 1;
            game.openNumberPrompt();
            check(game.chatboxInterfaceType == 1 && hint.aString230.equals("Type the id"),
                    "without a list the number prompt and its hint stay");
            check(game.localVarps[ExchangeSearch.VARP] == 0, "the mark is used up without a list too");
        } finally {
            JagInterface.interfaces = before;
        }
    }

    private static void open(client game, JagInterface hint) {
        hint.aString230 = "Type the id";
        game.localVarps[ExchangeSearch.VARP] = 1;
        game.openNumberPrompt();
    }

    private static ExchangeSearch search() {
        ExchangeSearch search = new ExchangeSearch(NAMES::get);
        search.load(list());
        search.open();
        return search;
    }

    private static byte[] list() {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        for (int number : new int[] {HINT, LISTED.length}) {
            out.write(number >> 8);
            out.write(number);
        }
        for (int id : LISTED) {
            out.write(id >> 8);
            out.write(id);
        }
        return out.toByteArray();
    }

    /** Types the text into an empty search. */
    private static void type(ExchangeSearch search, String text) {
        search.open();
        for (char key : text.toCharArray()) search.type(key);
    }

    private static void found(ExchangeSearch search, int... ids) {
        int[] actual = search.results().stream().mapToInt(ExchangeSearch.Item::id).toArray();
        check(java.util.Arrays.equals(actual, ids), "'" + search.query() + "' finds " + java.util.Arrays.toString(ids)
                + ", not " + java.util.Arrays.toString(actual));
    }

    private static void press(client game, int key) {
        game.inputBuffer[game.anInt35] = key;
        game.anInt35 = game.anInt35 + 1 & 0x7f;
        game.updateChatbox();
    }

    private static int sent(client game, int position) {
        byte[] sent = game.outBuffer.buffer;
        check(game.outBuffer.position == position + 5 && (sent[position] & 0xff) == ANSWER_OPCODE,
                "one answer is sent");
        return (sent[position + 1] & 0xff) << 24 | (sent[position + 2] & 0xff) << 16 | (sent[position + 3] & 0xff) << 8
                | sent[position + 4] & 0xff;
    }

    /** A logged in client with nothing open, allocated without its constructor, which needs a window. */
    private static client newClient() throws Exception {
        client game = (client) unsafe().allocateInstance(client.class);
        game.inputBuffer = new int[128];
        game.keyCodeHeld = new boolean[256];
        game.keyStatus = new int[128];
        game.localVarps = new int[2000];
        set(game, "defaultLocalVarps", new int[2000]);
        game.outBuffer = new JagBuffer(new byte[5000]);
        game.outBuffer.random = new IsaacRandom(new int[4]) {
            @Override
            public int nextInt() {
                return 0;
            }
        };
        game.anInt1169 = game.anInt1089 = game.anInt988 = game.anInt1053 = -1;
        game.openInterfaceID = game.anInt1231 = game.anInt1191 = -1;
        game.chatInput = "";
        game.chatboxInput = "";
        game.userInputString = "";
        game.aString839 = "";
        set(game, "lastCommand", "");
        set(game, "settings", unsafe().allocateInstance(ClientSettings.class));
        set(game, "exchangeSearch", search());
        game.isLoggedIn = true;
        return game;
    }

    private static void set(client game, String name, Object value) throws Exception {
        Field field = client.class.getDeclaredField(name);
        field.setAccessible(true);
        field.set(game, value);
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
