package luna;

import java.util.Locale;

/**
 * The side tab each function key opens. {@code JagApplet} turns F1 to F12 into the key chars 1008 to 1019, and each key
 * holds a side tab index or {@link #NONE}. A tab has at most one key, as in the newer game's keybind settings. The
 * bindings are saved as one comma separated list of tab indices, F1 first, in the {@code tabKeybinds} preference.
 */
public final class TabKeybinds {
    /** The key char of F1. */
    public static final int FIRST_KEY = 1008;
    public static final int KEY_COUNT = 12;
    public static final int NONE = -1;
    /** Tab indices run from 0 (combat) to 13 (music); 7 is a tab slot with no icon. */
    public static final int TAB_COUNT = 14;
    /**
     * F1 Combat, F2 Skills, F3 Quests, F4 Inventory, F5 Equipment, F6 Prayer, F7 Magic, F8 Friends, F9 Ignores,
     * F10 Options, F11 Emotes, F12 Music. Logout has no key.
     */
    public static final String DEFAULT = "0,1,2,3,4,5,6,8,9,11,12,13";
    private static final String[] TAB_NAMES = {"combat", "skills", "quests", "inventory", "equipment", "prayer",
            "magic", null, "friends", "ignores", "logout", "options", "emotes", "music"};

    private final int[] tabs;

    private TabKeybinds(int[] tabs) {
        this.tabs = tabs;
    }

    public static TabKeybinds defaults() {
        return parse(DEFAULT);
    }

    /**
     * Reads a saved list of twelve tab indices, each from 0 to 13 or -1 for no tab.
     *
     * @throws IllegalArgumentException when the list has another length, or a value that is not a tab index
     */
    public static TabKeybinds parse(String text) {
        String[] values = text.split(",", -1);
        if (values.length != KEY_COUNT)
            throw new IllegalArgumentException("needs " + KEY_COUNT + " values, one per F key");
        int[] tabs = new int[KEY_COUNT];
        for (int key = 0; key < KEY_COUNT; key++) {
            try {
                tabs[key] = Integer.parseInt(values[key].trim());
            } catch (NumberFormatException exception) {
                throw new IllegalArgumentException("values must be tab indices or -1");
            }
            if (tabs[key] < NONE || tabs[key] >= TAB_COUNT)
                throw new IllegalArgumentException("values must be tab indices from 0 to 13, or -1");
        }
        return new TabKeybinds(tabs);
    }

    /** True for the key chars of F1 to F12. */
    public static boolean isFunctionKey(int keyChar) {
        return keyChar >= FIRST_KEY && keyChar < FIRST_KEY + KEY_COUNT;
    }

    /** The tab the key char opens, or {@link #NONE} when it is not an F key or has no tab. */
    public int tabFor(int keyChar) {
        return isFunctionKey(keyChar) ? tabs[keyChar - FIRST_KEY] : NONE;
    }

    /** The tab of F{@code key + 1}, or {@link #NONE}. */
    public int tabOfKey(int key) {
        return tabs[key];
    }

    /**
     * Binds F{@code key + 1} to a tab, or to no tab with {@link #NONE}. A key the tab had before is cleared, so each tab
     * keeps one key.
     */
    public void bind(int key, int tab) {
        if (key < 0 || key >= KEY_COUNT) throw new IllegalArgumentException("no such F key");
        if (tab < NONE || tab >= TAB_COUNT) throw new IllegalArgumentException("no such tab");
        if (tab != NONE) {
            for (int other = 0; other < KEY_COUNT; other++) {
                if (tabs[other] == tab) tabs[other] = NONE;
            }
        }
        tabs[key] = tab;
    }

    /** The key index (0 for F1) of a name such as {@code F4}, or -1. */
    public static int keyNamed(String name) {
        String key = name.trim().toLowerCase(Locale.ROOT);
        if (!key.startsWith("f")) return -1;
        try {
            int number = Integer.parseInt(key.substring(1));
            return number >= 1 && number <= KEY_COUNT ? number - 1 : -1;
        } catch (NumberFormatException exception) {
            return -1;
        }
    }

    /**
     * The tab index of a name such as {@code prayer}, {@link #NONE} for {@code none}, or -2 when the name is no tab.
     * {@code stats}, {@code inv}, {@code worn} and {@code settings} are accepted as well.
     */
    public static int tabNamed(String name) {
        String tab = name.trim().toLowerCase(Locale.ROOT);
        switch (tab) {
            case "none":
                return NONE;
            case "stats":
                return 1;
            case "inv":
                return 3;
            case "worn":
                return 4;
            case "settings":
                return 11;
            default:
                for (int index = 0; index < TAB_NAMES.length; index++) {
                    if (tab.equals(TAB_NAMES[index])) return index;
                }
                return -2;
        }
    }

    /** The name the {@code ::keybind} command uses for a tab, or {@code none}. */
    public static String tabName(int tab) {
        if (tab == NONE) return "none";
        if (tab < 0 || tab >= TAB_COUNT || TAB_NAMES[tab] == null) return "tab " + tab;
        return TAB_NAMES[tab];
    }

    /**
     * The names {@code ::keybind} accepts for the tabs of one row: the top row (combat to magic) or the bottom row
     * (friends to music), so each fits on one chat line.
     */
    public static String tabNames(boolean bottomRow) {
        StringBuilder names = new StringBuilder();
        for (int tab = bottomRow ? 8 : 0; tab < (bottomRow ? TAB_COUNT : 7); tab++) {
            if (names.length() > 0) names.append(", ");
            names.append(TAB_NAMES[tab]);
        }
        return names.toString();
    }

    /** The bindings of {@code count} keys from F{@code first + 1}, such as {@code F1 combat, F2 skills}. */
    public String describe(int first, int count) {
        StringBuilder text = new StringBuilder();
        for (int key = first; key < first + count && key < KEY_COUNT; key++) {
            if (text.length() > 0) text.append(", ");
            text.append('F').append(key + 1).append(' ').append(tabName(tabs[key]));
        }
        return text.toString();
    }

    /** The saved form: twelve tab indices, F1 first. */
    @Override
    public String toString() {
        StringBuilder text = new StringBuilder();
        for (int key = 0; key < KEY_COUNT; key++) {
            if (key > 0) text.append(',');
            text.append(tabs[key]);
        }
        return text.toString();
    }
}
