package luna;

import java.util.Arrays;

/**
 * The key that opens each side tab. A key is one of F1 to F12, which {@code JagApplet} turns into the key chars 1008 to
 * 1019, or a plain key such as a letter or a number, held as its key char with letters in lower case. A tab has at most
 * one key and a key opens at most one tab. The bindings are saved in the {@code tabKeybinds} preference as comma
 * separated {@code tab:key} pairs, such as {@code 0:F1,3:Q}, or as {@link #EMPTY} when no tab has a key.
 */
public final class TabKeybinds {
    /** The key char of F1. */
    public static final int FIRST_KEY = 1008;
    public static final int KEY_COUNT = 12;
    /** No tab, or no key. */
    public static final int NONE = -1;
    /** Tab indices run from 0 (combat) to 13 (music); 7 is a tab slot with no icon. */
    public static final int TAB_COUNT = 14;
    /**
     * F1 Combat, F2 Skills, F3 Quests, F4 Inventory, F5 Equipment, F6 Prayer, F7 Magic, F8 Friends, F9 Ignores,
     * F10 Settings, F11 Emotes, F12 Music. Logout has no key.
     */
    public static final String DEFAULT = "0:F1,1:F2,2:F3,3:F4,4:F5,5:F6,6:F7,8:F8,9:F9,11:F10,12:F11,13:F12";
    /** The saved form of no bindings, since a setting cannot be blank. */
    private static final String EMPTY = "none";
    /** The camera keys. */
    private static final String RESERVED = "wasd";
    private static final String[] TAB_NAMES = {"Combat", "Skills", "Quests", "Inventory", "Equipment", "Prayer",
            "Magic", null, "Friends", "Ignores", "Logout", "Settings", "Emotes", "Music"};

    /** The key of each tab, or {@link #NONE}. */
    private final int[] keys = new int[TAB_COUNT];

    private TabKeybinds() {
        Arrays.fill(keys, NONE);
    }

    public static TabKeybinds defaults() {
        return parse(DEFAULT);
    }

    /**
     * Reads saved bindings: {@code tab:key} pairs, or a list of twelve tab indices, one per F key from F1, each from 0 to
     * 13 or -1 for no tab. If such a list names a tab twice, the tab gets the first of the two keys.
     *
     * @throws IllegalArgumentException when the text is neither, or binds a tab or a key twice
     */
    public static TabKeybinds parse(String text) {
        TabKeybinds bindings = new TabKeybinds();
        if (text.trim().equalsIgnoreCase(EMPTY)) return bindings;
        String[] values = text.split(",", -1);
        if (text.indexOf(':') == -1) {
            if (values.length != KEY_COUNT)
                throw new IllegalArgumentException("needs " + KEY_COUNT + " values, one per F key");
            for (int index = 0; index < KEY_COUNT; index++) {
                int tab = parseTab(values[index]);
                if (tab != NONE && bindings.keys[tab] == NONE) bindings.keys[tab] = FIRST_KEY + index;
            }
            return bindings;
        }
        for (String pair : values) {
            int colon = pair.indexOf(':');
            if (colon == -1) throw new IllegalArgumentException("needs tab:key pairs");
            int tab = parseTab(pair.substring(0, colon)), key = parseKey(pair.substring(colon + 1).trim());
            if (tab == NONE) throw new IllegalArgumentException("a key needs a tab");
            if (bindings.keys[tab] != NONE) throw new IllegalArgumentException("a tab can have one key");
            if (bindings.tabFor(key) != NONE) throw new IllegalArgumentException("a key can open one tab");
            bindings.keys[tab] = key;
        }
        return bindings;
    }

    private static int parseTab(String text) {
        int tab;
        try {
            tab = Integer.parseInt(text.trim());
        } catch (NumberFormatException exception) {
            throw new IllegalArgumentException("tabs must be numbers");
        }
        if (tab < NONE || tab >= TAB_COUNT) throw new IllegalArgumentException("tabs run from 0 to 13");
        return tab;
    }

    /** The key with the given {@link #keyName}, in upper or lower case. */
    private static int parseKey(String name) {
        if (name.length() == 1 && isBindable(name.charAt(0))) return normalise(name.charAt(0));
        for (int key = FIRST_KEY; key < FIRST_KEY + KEY_COUNT; key++)
            if (keyName(key).equalsIgnoreCase(name)) return key;
        for (int key : new int[] {' ', ','})
            if (keyName(key).equalsIgnoreCase(name)) return key;
        throw new IllegalArgumentException("no key " + name + " that can open a tab");
    }

    /** Letters match with and without Shift and Caps Lock. */
    private static int normalise(int keyChar) {
        return keyChar >= 'A' && keyChar <= 'Z' ? keyChar - 'A' + 'a' : keyChar;
    }

    /** True for the key chars of F1 to F12. */
    public static boolean isFunctionKey(int keyChar) {
        return keyChar >= FIRST_KEY && keyChar < FIRST_KEY + KEY_COUNT;
    }

    /**
     * True for the keys that can open a tab: F1 to F12, Space, and every letter, number and symbol but the camera keys W,
     * A, S and D. Keys such as Enter, Tab, Esc and Backspace do other things.
     */
    public static boolean isBindable(int keyChar) {
        return isFunctionKey(keyChar) || keyChar >= ' ' && keyChar <= '~' && RESERVED.indexOf(normalise(keyChar)) == -1;
    }

    /** The tab the key char opens, or {@link #NONE}. */
    public int tabFor(int keyChar) {
        if (!isBindable(keyChar)) return NONE;
        int key = normalise(keyChar);
        for (int tab = 0; tab < TAB_COUNT; tab++)
            if (keys[tab] == key) return tab;
        return NONE;
    }

    /** The key that opens the tab, or {@link #NONE}. */
    public int keyOf(int tab) {
        return keys[tab];
    }

    /**
     * Gives a tab a key in place of the one it has, or no key with {@link #NONE}. Another tab that has the key is left
     * with none.
     */
    public void bind(int tab, int keyChar) {
        if (tab < 0 || tab >= TAB_COUNT) throw new IllegalArgumentException("no such tab");
        if (keyChar != NONE && !isBindable(keyChar)) throw new IllegalArgumentException("the key cannot open a tab");
        int previous = tabFor(keyChar);
        if (previous != NONE) keys[previous] = NONE;
        keys[tab] = normalise(keyChar);
    }

    /** The name the settings panel shows for a tab. */
    public static String tabName(int tab) {
        if (tab < 0 || tab >= TAB_COUNT || TAB_NAMES[tab] == null) return "Tab " + tab;
        return TAB_NAMES[tab];
    }

    /** The name of a key in the settings panel and in the saved form, or None. */
    public static String keyName(int key) {
        if (key == NONE) return "None";
        if (isFunctionKey(key)) return "F" + (key - FIRST_KEY + 1);
        if (key == ' ') return "Space";
        if (key == ',') return "Comma";
        return String.valueOf((char) key).toUpperCase(java.util.Locale.ROOT);
    }

    /** The saved form: {@code tab:key} pairs in tab order. */
    @Override
    public String toString() {
        StringBuilder text = new StringBuilder();
        for (int tab = 0; tab < TAB_COUNT; tab++) {
            if (keys[tab] == NONE) continue;
            if (text.length() > 0) text.append(',');
            text.append(tab).append(':').append(keyName(keys[tab]));
        }
        return text.length() == 0 ? EMPTY : text.toString();
    }
}
