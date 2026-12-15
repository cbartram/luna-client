/**
 * The desktop window modes, saved as the {@code windowMode} setting. The browser build has none of its own: the page's
 * fullscreen button covers it.
 */
final class WindowMode {
    /** A decorated window that can be moved, resized and maximised. */
    static final int WINDOWED = 0;
    /** A window without borders or a title bar that covers its whole screen. */
    static final int BORDERLESS = 1;
    /** Exclusive fullscreen on the window's screen; the window minimises when another window takes the focus. */
    static final int FULLSCREEN = 2;

    /** The names the settings panel shows. "Borderless" is wider than a choice box, so it shows as "No border". */
    static final String[] NAMES = {"Windowed", "No border", "Fullscreen"};

    private WindowMode() {
    }

    /** True for the modes that cover a whole screen, which always use the resizable layout. */
    static boolean coversScreen(int mode) {
        return mode != WINDOWED;
    }
}
