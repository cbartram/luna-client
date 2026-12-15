import luna.ClientConfiguration;
import luna.ClientConfigurationFixture;

import java.awt.Canvas;
import java.awt.Rectangle;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Properties;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Checks the window modes without opening a window: which screen a window counts as being on, where a window returns
 * when it leaves a screen filling mode, and the client's side of a switch (the saved plain window size and maximised
 * state survive a borderless or fullscreen window, a borrowed fixed layout comes back, Alt+Enter and its key repeats,
 * the saved choice, the restore at startup, and the reset).
 */
public final class WindowModeTest {
    /** A 1920x1080 primary screen with a 2560x1440 screen to its right and a 1280x1024 screen to its left. */
    private static final Rectangle PRIMARY = new Rectangle(0, 0, 1920, 1080);
    private static final Rectangle RIGHT = new Rectangle(1920, 0, 2560, 1440);
    private static final Rectangle LEFT = new Rectangle(-1280, 0, 1280, 1024);
    private static final Rectangle[] SCREENS = {PRIMARY, RIGHT, LEFT};

    public static void main(String[] args) throws Exception {
        screenChoice();
        windowedPlacement();
        try (ClientConfigurationFixture ignored = ClientConfigurationFixture.install()) {
            ClientSettings previousSettings = client.settings;
            int previousWidth = client.clientWidth, previousHeight = client.clientHeight;
            try {
                client.settings = new ClientSettings();
                savedSizeWhileCoveringScreen();
                client.settings = new ClientSettings();
                switchingAndSaving();
                client.settings = new ClientSettings();
                borrowedFixedLayout();
                client.settings = new ClientSettings();
                startupRestore();
                client.settings = new ClientSettings();
                resetWhileCoveringScreen();
                altEnterRepeats();
                invalidModes();
            } finally {
                client.settings = previousSettings;
                client.clientWidth = previousWidth;
                client.clientHeight = previousHeight;
            }
        }
        System.out.println("WindowModeTest passed");
    }

    /** A window is on the screen that holds its centre, else on the one it overlaps most. */
    private static void screenChoice() {
        check(JagFrame.screenIndex(new Rectangle(100, 100, 1280, 800), SCREENS) == 0, "a window on the primary screen");
        check(JagFrame.screenIndex(new Rectangle(2200, 200, 1280, 800), SCREENS) == 1, "a window on the right screen");
        check(JagFrame.screenIndex(new Rectangle(-1200, 100, 1000, 700), SCREENS) == 2,
                "a window on a screen left of the primary, at negative x");
        check(JagFrame.screenIndex(new Rectangle(1500, 100, 1000, 700), SCREENS) == 1,
                "a window across two screens is on the one that holds its centre");
        // the centres of these two are below the primary screen and left of the right one, on no screen
        check(JagFrame.screenIndex(new Rectangle(1500, 1000, 800, 400), SCREENS) == 1,
                "a window whose centre is on no screen is on the one it overlaps most");
        check(JagFrame.screenIndex(new Rectangle(1000, 1000, 600, 400), SCREENS) == 0,
                "a window whose centre is on no screen and that overlaps only the primary is on the primary");
        check(JagFrame.screenIndex(new Rectangle(9000, 9000, 800, 600), SCREENS) == -1,
                "a window on no screen, such as one left on a screen that was unplugged");
    }

    /** A window returns to its earlier place while that is on a screen, otherwise to the middle of its screen. */
    private static void windowedPlacement() {
        Rectangle back = JagFrame.windowedBounds(new Rectangle(2100, 150, 900, 600), 1296, 839, SCREENS, RIGHT);
        check(back.equals(new Rectangle(2100, 150, 1296, 839)),
                "the window returns to its place on the right screen, at the saved size: " + back);
        Rectangle centred = JagFrame.windowedBounds(null, 1296, 839, SCREENS, RIGHT);
        check(centred.equals(new Rectangle(1920 + (2560 - 1296) / 2, (1440 - 839) / 2, 1296, 839)),
                "a window that was never windowed is centred on the screen it covered: " + centred);
        Rectangle gone = JagFrame.windowedBounds(new Rectangle(9000, 9000, 900, 600), 1296, 839, SCREENS, LEFT);
        check(gone.equals(new Rectangle(-1280, (1024 - 839) / 2, 1280, 839)),
                "a window whose place is on no screen is centred on its screen, and no wider than it: " + gone);
        Rectangle large = JagFrame.windowedBounds(new Rectangle(50, 40, 900, 600), 2576, 1479, SCREENS, PRIMARY);
        check(large.equals(PRIMARY), "a window larger than its screen fills it rather than hanging over: " + large);
        Rectangle tall = JagFrame.windowedBounds(new Rectangle(50, 40, 900, 600), 1296, 1479, SCREENS, PRIMARY);
        check(tall.equals(new Rectangle(50, 0, 1296, 1080)),
                "only a side that had to shrink moves to the screen's edge: " + tall);
    }

    /**
     * While the window is borderless, fullscreen or maximised, a resize lays the game out for the new size but keeps
     * the plain window's saved size, so leaving the mode restores it. The maximised state is copied every game update.
     */
    private static void savedSizeWhileCoveringScreen() {
        WindowlessClient game = resizable(1280, 800);
        client.settings.width = 1280;
        client.settings.height = 800;
        client.settings.windowMode = WindowMode.BORDERLESS;
        resize(game, 2560, 1440);
        check(client.clientWidth == 2560 && client.clientHeight == 1440, "the game fills the borderless window");
        check(client.settings.width == 1280 && client.settings.height == 800,
                "a borderless resize keeps the plain window's saved size");
        client.settings.windowMode = WindowMode.WINDOWED;
        resize(game, 1100, 700);
        check(client.clientWidth == 1100 && client.settings.width == 1100 && client.settings.height == 700,
                "a plain window's resize is saved");
        check(!client.settings.maximized, "a plain window is not maximised");
        game.maximized = true;
        resize(game, 2560, 1369);
        check(client.clientWidth == 2560 && client.settings.width == 1100 && client.settings.maximized,
                "a maximised window is laid out at its size, keeps the saved size, and is saved as maximised");
        game.maximized = false;
        resize(game, 1100, 700);
        check(!client.settings.maximized && client.settings.width == 1100, "restoring it clears the maximised state");
    }

    /**
     * The settings panel row and Alt+Enter switch the mode and save it, and Alt+Enter returns to the screen filling mode
     * last picked.
     */
    private static void switchingAndSaving() throws Exception {
        WindowlessClient game = resizable(1280, 800);
        game.setWindowMode(WindowMode.BORDERLESS);
        check(client.settings.windowMode == WindowMode.BORDERLESS && saved("windowMode").equals("1"),
                "borderless is chosen and saved");
        game.toggleFullScreen();
        check(client.settings.windowMode == WindowMode.WINDOWED && saved("windowMode").equals("0"),
                "Alt+Enter leaves borderless for a plain window");
        game.toggleFullScreen();
        check(client.settings.windowMode == WindowMode.BORDERLESS, "Alt+Enter enters borderless at first");
        game.setWindowMode(WindowMode.FULLSCREEN);
        check(client.settings.windowMode == WindowMode.FULLSCREEN && saved("windowMode").equals("2"),
                "fullscreen is chosen and saved");
        game.toggleFullScreen();
        game.toggleFullScreen();
        check(client.settings.windowMode == WindowMode.FULLSCREEN,
                "Alt+Enter returns to fullscreen once fullscreen was picked");
        game.setWindowMode(WindowMode.WINDOWED);
        check(game.clientSize == 1 && "1".equals(saved("clientSize")),
                "a resizable window stays resizable after a screen filling mode");
        check(ClientSettings.load().windowMode == WindowMode.WINDOWED, "the saved mode reloads");

        client.settings.maximized = true;
        client.settings.save();
        check(ClientSettings.load().maximized, "the maximised state is saved and reloads");
    }

    /**
     * A screen filling mode borrows the resizable layout from the fixed one while it lasts: the fixed layout stays the
     * saved one and comes back with the plain window, unless resizable is picked meanwhile.
     */
    private static void borrowedFixedLayout() throws Exception {
        WindowlessClient game = fixed();
        game.setWindowMode(WindowMode.BORDERLESS);
        check(game.clientSize == 1 && client.clientWidth == 1280,
                "a screen filling mode moves the fixed layout to the resizable one");
        check("0".equals(saved("clientSize")) && "1".equals(saved("windowMode")),
                "the fixed layout stays the saved one meanwhile");
        game.toggleFullScreen();
        check(game.clientSize == 0 && client.settings.windowMode == WindowMode.WINDOWED
                        && client.clientWidth == client.REGULAR_WIDTH && "0".equals(saved("clientSize")),
                "Alt+Enter twice from the fixed layout ends in the fixed layout");

        game.setWindowMode(WindowMode.FULLSCREEN);
        game.toggleSize(0);
        check(game.clientSize == 0 && client.settings.windowMode == WindowMode.WINDOWED
                        && "0".equals(saved("windowMode")),
                "picking the fixed layout in fullscreen returns to a plain window first");

        game.setWindowMode(WindowMode.BORDERLESS);
        game.toggleSize(1);
        check("1".equals(saved("clientSize")), "picking resizable while borderless saves it");
        game.toggleFullScreen();
        check(game.clientSize == 1 && client.settings.windowMode == WindowMode.WINDOWED,
                "and the window stays resizable after borderless");
    }

    /**
     * The saved screen filling mode comes back once the client has loaded, over a saved fixed layout, and keeps the
     * saved maximised state for the plain window it returns to.
     */
    private static void startupRestore() throws Exception {
        client.settings.clientSize = 0;
        client.settings.windowMode = WindowMode.FULLSCREEN;
        client.settings.maximized = true;
        WindowlessClient game = fixed();
        Method restore = client.class.getDeclaredMethod("restoreWindow");
        restore.setAccessible(true);
        restore.invoke(game);
        check(game.clientSize == 1 && "2".equals(saved("windowMode")) && "0".equals(saved("clientSize")),
                "a saved fullscreen mode starts over the saved fixed layout");
        check(game.maximizedCalls.get() == 1 && game.lastMaximized && client.settings.maximized,
                "the saved maximised state is handed to the window for its return");
        resize(game, 2560, 1440);
        check(client.settings.maximized, "a fullscreen resize does not clear the saved maximised state");
        game.toggleFullScreen();
        check(game.clientSize == 0, "leaving the restored fullscreen mode brings the saved fixed layout back");
        game.toggleFullScreen();
        check(client.settings.windowMode == WindowMode.FULLSCREEN,
                "after a fullscreen start, Alt+Enter returns to fullscreen");
    }

    /** Reset window size in a screen filling mode resets the plain window's size and maximised state for its return. */
    private static void resetWhileCoveringScreen() throws Exception {
        WindowlessClient game = resizable(2560, 1440);
        client.settings.windowMode = WindowMode.BORDERLESS;
        client.settings.width = 1000;
        client.settings.height = 600;
        client.settings.maximized = true;
        int rebuilds = game.rebuilds.get();
        game.resetWindowSize();
        check(client.settings.width == ClientSettings.clampWidth(ClientSettings.DEFAULT_WIDTH)
                        && client.settings.height == ClientSettings.clampHeight(ClientSettings.DEFAULT_HEIGHT),
                "the saved plain window size is reset");
        check(!client.settings.maximized && game.maximizedCalls.get() == 1 && !game.lastMaximized
                        && "false".equals(saved("maximized")),
                "the plain window will come back not maximised");
        check(game.rebuilds.get() == rebuilds && client.clientWidth == 2560,
                "the borderless window keeps covering its screen");
    }

    /** Alt+Enter toggles once per press: its key repeats do not, while a release lost to a re-shown window is forgiven. */
    private static void altEnterRepeats() throws Exception {
        WindowlessClient game = resizable(1280, 800);
        Field field = JagApplet.class.getDeclaredField("windowModeToggles");
        field.setAccessible(true);
        AtomicInteger toggles = (AtomicInteger) field.get(game);
        Canvas source = new Canvas();
        long time = 1_000_000L;
        game.keyPressed(altEnter(source, time));
        check(toggles.get() == 1, "Alt+Enter asks for a switch");
        for (int repeat = 1; repeat <= 30; repeat++) game.keyPressed(altEnter(source, time + 500 + repeat * 33L));
        check(toggles.get() == 1, "holding Alt+Enter does not switch again");
        game.keyReleased(new KeyEvent(source, KeyEvent.KEY_RELEASED, time + 1600, 0, KeyEvent.VK_ENTER, '\n'));
        game.keyPressed(altEnter(source, time + 1700));
        check(toggles.get() == 2, "a new press after the release switches again");
        game.keyPressed(altEnter(source, time + 4000));
        check(toggles.get() == 3, "a press long after one whose release never came switches too");
        check(game.anInt35 == 0, "the game never sees Alt+Enter as a key");
    }

    /** Validation refuses a mode outside 0 to 2, from the panel and from client.properties, and a bad maximised value. */
    private static void invalidModes() throws Exception {
        WindowlessClient game = resizable(1280, 800);
        int before = client.settings.windowMode;
        for (int invalid : new int[] {-1, 3}) {
            try {
                game.setWindowMode(invalid);
                throw new AssertionError("window mode " + invalid + " is refused");
            } catch (IllegalArgumentException expected) {
                check(client.settings.windowMode == before, "a refused mode keeps the current one");
            }
        }
        refused("windowMode", "3");
        refused("maximized", "sometimes");
    }

    private static void refused(String key, String value) throws Exception {
        Properties configured = ClientConfigurationFixture.read(ClientConfiguration.get().path());
        configured.setProperty(key, value);
        java.nio.file.Path bad = ClientConfiguration.get().path().resolveSibling("bad-" + key + ".properties");
        ClientConfigurationFixture.write(bad, configured);
        try {
            ClientConfiguration.load(bad);
            throw new AssertionError("client.properties with " + key + "=" + value + " is refused");
        } catch (IllegalArgumentException expected) {
            check(expected.getMessage().contains(key), "the error names the key: " + expected.getMessage());
        }
    }

    private static KeyEvent altEnter(Canvas source, long when) {
        return new KeyEvent(source, KeyEvent.KEY_PRESSED, when, InputEvent.ALT_DOWN_MASK, KeyEvent.VK_ENTER, '\n');
    }

    /** A real client in the resizable layout with no window, so a switch only changes and saves the settings. */
    private static WindowlessClient resizable(int width, int height) {
        WindowlessClient game = new WindowlessClient();
        game.outBuffer.random = new IsaacRandom(new int[4]);
        game.clientSize = 1;
        client.settings.clientSize = 1;
        client.clientWidth = width;
        client.clientHeight = height;
        game.layout = ClientLayout.create(true, width, height);
        return game;
    }

    /** A real client in the fixed layout with no window, whose saved resizable size is 1280x800. */
    private static WindowlessClient fixed() {
        WindowlessClient game = new WindowlessClient();
        game.outBuffer.random = new IsaacRandom(new int[4]);
        game.clientSize = 0;
        client.settings.width = 1280;
        client.settings.height = 800;
        client.clientWidth = client.REGULAR_WIDTH;
        client.clientHeight = client.REGULAR_HEIGHT;
        game.layout = ClientLayout.create(false, client.REGULAR_WIDTH, client.REGULAR_HEIGHT);
        return game;
    }

    private static void resize(client game, int width, int height) {
        game.resizedWidth = width;
        game.resizedHeight = height;
        game.checkSize();
    }

    private static String saved(String key) throws Exception {
        return String.valueOf(ClientConfigurationFixture.read(ClientConfiguration.get().path()).getProperty(key));
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    /**
     * A client whose window is left out: a layout change rebuilds the game area but opens no frame, and the window's
     * maximised state is a field.
     */
    private static final class WindowlessClient extends client {
        final AtomicInteger rebuilds = new AtomicInteger();
        final AtomicInteger maximizedCalls = new AtomicInteger();
        boolean maximized;
        boolean lastMaximized;

        @Override
        public void rebuildFrame(int width, int height, boolean resizable) {
            rebuilds.incrementAndGet();
        }

        @Override
        public boolean keepsWindowedSize() {
            return !maximized;
        }

        @Override
        public boolean windowMaximized() {
            return maximized;
        }

        @Override
        public void setWindowMaximized(boolean maximized) {
            maximizedCalls.incrementAndGet();
            lastMaximized = maximized;
        }
    }
}
