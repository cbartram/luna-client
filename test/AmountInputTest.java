import luna.ClientConfigurationFixture;

import java.lang.reflect.Field;

/**
 * Checks the "Enter amount" prompt: the k, m and b suffixes and decimals it understands, which keys it takes, and the
 * amount a client sends when Enter is pressed.
 */
public final class AmountInputTest {
    private static final int BACKSPACE = 8, ENTER = 10, AMOUNT_OPCODE = 75;

    public static void main(String[] args) throws Exception {
        try (ClientConfigurationFixture ignored = ClientConfigurationFixture.install()) {
            parsing();
            typing();
            prompt();
            System.out.println("AmountInputTest passed");
        }
    }

    private static void parsing() {
        parse("10k", 10_000);
        parse("10K", 10_000);
        parse("5m", 5_000_000);
        parse("1.5m", 1_500_000);
        parse("1.234567m", 1_234_567);
        parse("1.2345678m", 1_234_567);
        parse("2b", 2_000_000_000);
        parse("2.1b", 2_100_000_000);
        parse("3b", Integer.MAX_VALUE);
        parse("99999999999", Integer.MAX_VALUE);
        parse("99999999999999999999999k", Integer.MAX_VALUE);
        parse("2147483647", Integer.MAX_VALUE);
        parse("2147483648", Integer.MAX_VALUE);
        parse("123", 123);
        parse("0", 0);
        parse("007", 7);
        parse("1.9", 1);
        parse(".5k", 500);
        parse("1.k", 1_000);
        parse("1.0001k", 1_000);
        parse("k", 0);
        parse(".", 0);
        parse(".k", 0);
        parse("", 0);
        parse(null, 0);
        parse("1.2.3", 0);
        parse("10kk", 0);
        parse("k10", 0);
        parse("1k0", 0);
        parse("-5", 0);
        parse("1 000", 0);
        parse("10x", 0);
    }

    private static void parse(String text, int expected) {
        int amount = AmountInput.parse(text);
        check(amount == expected, "'" + text + "' is " + expected + ", not " + amount);
    }

    private static void typing() {
        check(AmountInput.accepts("", '5') && AmountInput.accepts("12", '0'), "digits are typed");
        check(AmountInput.accepts("", '.') && AmountInput.accepts("1", '.'), "a decimal point is typed");
        check(!AmountInput.accepts("1.", '.') && !AmountInput.accepts("1.5", '.'), "only one decimal point is typed");
        for (char suffix : "kmbKMB".toCharArray()) {
            check(AmountInput.accepts("10", suffix), "'" + suffix + "' is typed after a number");
            check(!AmountInput.accepts("", suffix) && !AmountInput.accepts(".", suffix),
                    "'" + suffix + "' needs a digit before it");
        }
        check(AmountInput.accepts("1.", 'k'), "a suffix may follow the decimal point");
        check(!AmountInput.accepts("10k", '0') && !AmountInput.accepts("10k", 'k') && !AmountInput.accepts("10m", '.'),
                "nothing is typed after the suffix");
        check(!AmountInput.accepts("10", 'x') && !AmountInput.accepts("10", ' ') && !AmountInput.accepts("10", '-'),
                "other characters are not typed");
        check(AmountInput.accepts("123456789", '0') && !AmountInput.accepts("1234567890", '1')
                && !AmountInput.accepts("1234567890", 'k'), "the prompt holds 10 characters");
    }

    private static void prompt() throws Exception {
        client game = newClient();
        sent(game, "10k", "10k", 10_000);
        sent(game, "5M", "5M", 5_000_000);
        sent(game, "1.5m", "1.5m", 1_500_000);
        sent(game, "2b", "2b", 2_000_000_000);
        sent(game, "3b", "3b", Integer.MAX_VALUE);
        sent(game, "9999999999", "9999999999", Integer.MAX_VALUE);
        sent(game, "12345", "12345", 12_345);
        sent(game, "1k2.m", "1k", 1_000);
        sent(game, "a1x.5.k ", "1.5k", 1_500);
        sent(game, "12345678901", "1234567890", 1_234_567_890);

        open(game);
        type(game, "10k");
        press(game, BACKSPACE);
        type(game, "m");
        check(game.chatboxInput.equals("10m"), "backspace removes the suffix so another can be typed");
        int position = game.outBuffer.position;
        press(game, ENTER);
        check(sentInt(game, position) == 10_000_000, "the amount typed after a backspace is sent");

        open(game);
        position = game.outBuffer.position;
        press(game, ENTER);
        check(game.outBuffer.position == position && game.chatboxInterfaceType == 0,
                "Enter on an empty prompt closes it and sends nothing");
    }

    /** Types the keys into a fresh prompt, checks what it shows, then presses Enter and checks the amount sent. */
    private static void sent(client game, String keys, String shown, int amount) {
        open(game);
        type(game, keys);
        check(game.chatboxInput.equals(shown), "typing '" + keys + "' shows '" + shown + "', not '"
                + game.chatboxInput + "'");
        int position = game.outBuffer.position;
        press(game, ENTER);
        check(game.outBuffer.position == position + 5 && (game.outBuffer.buffer[position] & 0xff) == AMOUNT_OPCODE,
                "Enter sends one amount packet for '" + keys + "'");
        int value = sentInt(game, position);
        check(value == amount, "'" + keys + "' sends " + amount + ", not " + value);
        check(game.chatboxInterfaceType == 0, "Enter closes the prompt");
    }

    /** Opens the prompt as server packet 58 does. */
    private static void open(client game) {
        game.chatboxInterfaceType = 1;
        game.chatboxInput = "";
    }

    private static void type(client game, String keys) {
        for (char key : keys.toCharArray()) press(game, key);
    }

    private static void press(client game, int key) {
        game.inputBuffer[game.anInt35] = key;
        game.anInt35 = game.anInt35 + 1 & 0x7f;
        game.updateChatbox();
    }

    private static int sentInt(client game, int position) {
        byte[] sent = game.outBuffer.buffer;
        return (sent[position + 1] & 0xff) << 24 | (sent[position + 2] & 0xff) << 16 | (sent[position + 3] & 0xff) << 8
                | sent[position + 4] & 0xff;
    }

    /**
     * A logged in client with nothing open but the prompt, allocated without its constructor, which needs a window.
     * Only the fields the chatbox key path reads are set.
     */
    private static client newClient() throws Exception {
        client game = (client) unsafe().allocateInstance(client.class);
        game.inputBuffer = new int[128];
        game.keyCodeHeld = new boolean[256];
        game.keyStatus = new int[128];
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
        Field lastCommand = client.class.getDeclaredField("lastCommand");
        lastCommand.setAccessible(true);
        lastCommand.set(game, "");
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
