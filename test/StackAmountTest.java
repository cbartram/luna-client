import luna.ClientConfigurationFixture;

/**
 * Checks the text and colour of item stack amounts at the suffix boundaries: yellow digits below 100,000, white with
 * a K suffix from 100,000, and green with an M suffix from 10,000,000.
 */
public final class StackAmountTest {
    private static final int YELLOW = 0xffff00, WHITE = 0xffffff, GREEN = 0x00ff80;

    public static void main(String[] args) throws Exception {
        try (ClientConfigurationFixture ignored = ClientConfigurationFixture.install()) {
            amount(1, "1", YELLOW);
            amount(99_999, "99999", YELLOW);
            amount(100_000, "100K", WHITE);
            amount(9_999_999, "9999K", WHITE);
            amount(10_000_000, "10M", GREEN);
            amount(Integer.MAX_VALUE, "2147M", GREEN);
            System.out.println("StackAmountTest passed");
        }
    }

    private static void amount(int amount, String text, int colour) {
        // the second argument is an obfuscation guard that must be negative, as the drawing code passes it
        String drawn = client.addMoneySuffix(amount, -243);
        check(drawn.equals(text), amount + " is drawn as " + text + ", not " + drawn);
        int drawnColour = client.stackColour(amount);
        check(drawnColour == colour, amount + " is drawn in " + Integer.toHexString(colour) + ", not "
                + Integer.toHexString(drawnColour));
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
