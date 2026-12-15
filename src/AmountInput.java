/**
 * The text typed into the "Enter amount" prompt (Withdraw-X, Buy-X and the like) and the amount it sends. As in the
 * newer game the amount may end in {@code k}, {@code m} or {@code b} for thousands, millions and billions, and may
 * hold one decimal point, so {@code 10k} is 10,000 and {@code 1.5m} is 1,500,000. Amounts are rounded down and capped
 * at the largest amount the packet carries, {@link Integer#MAX_VALUE}.
 */
public final class AmountInput {

    /** The most characters the prompt holds. Enough for {@code 2147483647} and {@code 1.234567m}. */
    public static final int MAX_LENGTH = 10;

    private AmountInput() {
    }

    /**
     * Whether a typed key may be added to the prompt text: digits, one decimal point, and one suffix ({@code k},
     * {@code m} or {@code b}, in either case) after at least one digit. Nothing may follow the suffix.
     *
     * @param text the text typed so far
     * @param key the typed character
     */
    public static boolean accepts(String text, int key) {
        if (text.length() >= MAX_LENGTH) return false;
        if (!text.isEmpty() && isSuffix(text.charAt(text.length() - 1))) return false;
        if (isDigit(key)) return true;
        if (key == '.') return text.indexOf('.') < 0;
        return isSuffix(key) && hasDigit(text);
    }

    /**
     * The amount a prompt text stands for.
     *
     * @param text digits with at most one decimal point and an optional trailing {@code k}, {@code m} or {@code b}
     * @return the amount, rounded down and capped at {@link Integer#MAX_VALUE}, or 0 when the text is empty or
     *         malformed
     */
    public static int parse(String text) {
        if (text == null || text.isEmpty()) return 0;
        int end = text.length();
        long multiplier = 1;
        if (isSuffix(text.charAt(end - 1))) multiplier = multiplier(text.charAt(--end));

        long whole = 0, fraction = 0;
        // the place value of the next decimal; decimals finer than the suffix's last zero round away
        long place = multiplier;
        boolean digits = false, point = false;
        for (int i = 0; i < end; i++) {
            char c = text.charAt(i);
            if (c == '.') {
                if (point) return 0;
                point = true;
            } else if (isDigit(c)) {
                digits = true;
                if (!point) {
                    whole = Math.min(whole * 10 + (c - '0'), Integer.MAX_VALUE);
                } else {
                    place /= 10;
                    fraction += (c - '0') * place;
                }
            } else {
                return 0;
            }
        }
        if (!digits) return 0;
        return (int) Math.min(whole * multiplier + fraction, Integer.MAX_VALUE);
    }

    private static boolean isSuffix(int c) {
        return multiplier(c) > 1;
    }

    private static long multiplier(int c) {
        switch (c) {
            case 'k':
            case 'K':
                return 1_000L;
            case 'm':
            case 'M':
                return 1_000_000L;
            case 'b':
            case 'B':
                return 1_000_000_000L;
            default:
                return 1;
        }
    }

    private static boolean hasDigit(String text) {
        for (int i = 0; i < text.length(); i++) {
            if (isDigit(text.charAt(i))) return true;
        }
        return false;
    }

    private static boolean isDigit(int c) {
        return c >= '0' && c <= '9';
    }
}
