import luna.ClientConfigurationFixture;

import java.awt.Point;
import java.lang.reflect.Field;
import java.util.Arrays;
import java.util.Properties;

/**
 * Checks that a middle mouse button drag over the game view turns and tilts the camera like the arrow keys, starts only
 * over the game view, keeps the pitch limits, and that its setting is saved and shown on the Controls page.
 */
public final class CameraDragTest {
    private static final int BANK = 5292;

    public static void main(String[] args) throws Exception {
        try (ClientConfigurationFixture configurationFixture = ClientConfigurationFixture.install()) {
            JagInterface[] previousInterfaces = JagInterface.interfaces;
            boolean previousSetting = client.settings.middleMouseCamera;
            try {
                client.settings.middleMouseCamera = true;
                speedsFollowTheMouse();
                turnsLikeTheArrowKeys();
                pitchStaysInsideItsLimits();
                startsOnlyOverTheGameView();
                startsOnlyOverTheResizableGameView();
                pressAndRelease();
                settings(configurationFixture);
                settingsRow(configurationFixture);
            } finally {
                JagInterface.interfaces = previousInterfaces;
                client.settings.middleMouseCamera = previousSetting;
            }
            System.out.println("CameraDragTest passed");
        }
    }

    /** The speed is twice the distance to an anchor that moves halfway to the mouse each update. */
    private static void speedsFollowTheMouse() {
        check(CameraDrag.yawSpeed(10) == -20 && CameraDrag.pitchSpeed(10) == 20, "speeds are twice the distance");
        check(CameraDrag.follow(10) == 5 && CameraDrag.follow(-7) == -3 && CameraDrag.follow(1) == 0
                && CameraDrag.follow(-1) == 0, "the anchor moves halfway and settles on the mouse");
    }

    /**
     * A drag sets the speeds the arrow keys set: right turns as the left arrow does, down raises the camera as the up
     * arrow does, and the whole turn is about two units per pixel.
     */
    private static void turnsLikeTheArrowKeys() throws Exception {
        client game = loggedInClient(fixedLayout());
        move(game, 260, 170);
        game.cameraDrag.input(game, true, true, 100, 0);
        check(game.cameraDrag.dragging(), "a press over the game view starts a drag");
        int yaw = turn(game, 0, 256)[0];
        int expected = 0;
        for (int remaining = 100; remaining != 0; remaining /= 2) expected -= remaining;
        check(yaw == (expected & 0x7ff), "dragging 100 pixels right turns the camera " + expected + " units, got "
                + yaw);
        check(expected <= -2 * 100 + 8, "the turn is about two units per pixel: " + expected);
        check(game.anInt1253 == 0, "the turn eases out once the anchor reaches the mouse");
        check(game.aBoolean1265, "the new angle is reported to the server");

        // the left arrow key gives a negative yaw speed, and so does dragging right
        game.anInt1253 = 0;
        game.cameraDrag.input(game, false, true, 30, 0);
        game.cameraDrag.steer(game);
        check(game.anInt1253 < 0, "dragging right turns the camera the way the left arrow key does");
        game.cameraDrag.input(game, false, true, 0, 0);
        turn(game, 0, 256);

        game.cameraDrag.input(game, false, true, 0, 20);
        game.cameraDrag.steer(game);
        check(game.anInt1254 > 0, "dragging down raises the camera the way the up arrow key does");
        game.cameraDrag.input(game, false, true, -40, 0);
        game.cameraDrag.steer(game);
        check(game.anInt1253 > 0, "dragging left turns the other way");

        // a drag wins over the speeds the arrow keys set this update
        game.anInt1253 = 24;
        game.cameraDrag.input(game, false, true, 0, 0);
        game.cameraDrag.steer(game);
        check(game.anInt1253 != 24, "the drag sets the speed after the arrow keys");

        game.cameraDrag.input(game, false, false, 0, 0);
        game.anInt1253 = 24;
        game.cameraDrag.steer(game);
        check(!game.cameraDrag.dragging() && game.anInt1253 == 24,
                "after the release the drag leaves the speeds to the arrow keys");
    }

    /** Pitch keeps the arrow keys' 128 to 383 range, and the yaw wraps past a full turn. */
    private static void pitchStaysInsideItsLimits() throws Exception {
        client game = loggedInClient(fixedLayout());
        move(game, 260, 170);
        game.cameraDrag.input(game, true, true, 0, 2000);
        int[] camera = turn(game, 0, 300);
        check(camera[1] == 383, "dragging far down stops at the highest camera: " + camera[1]);
        game.cameraDrag.input(game, false, true, 0, -2000);
        camera = turn(game, 0, camera[1]);
        check(camera[1] == 128, "dragging far up stops at the lowest camera: " + camera[1]);
        game.cameraDrag.input(game, false, true, -5000, 0);
        camera = turn(game, 2000, 200);
        check(camera[0] >= 0 && camera[0] < 2048, "the yaw wraps: " + camera[0]);
    }

    /** A drag starts only over the fixed game view, not over the chatbox, minimap, tabs or an open interface. */
    private static void startsOnlyOverTheGameView() throws Exception {
        ClientLayout fixed = fixedLayout();
        client game = loggedInClient(fixed);
        move(game, 260, 170);
        check(CameraDrag.canStart(game), "the game view starts a drag");
        move(game, fixed.chatbox.x + 100, fixed.chatbox.y + 40);
        check(!CameraDrag.canStart(game), "the chatbox does not");
        move(game, fixed.minimap.x + 90, fixed.minimap.y + 80);
        check(!CameraDrag.canStart(game), "the minimap does not");
        move(game, fixed.inventory.x + 40, fixed.inventory.y + 40);
        check(!CameraDrag.canStart(game), "the side panel does not");

        move(game, 260, 170);
        game.isContextMenuActive = true;
        check(!CameraDrag.canStart(game), "nothing starts while a menu is open");
        game.isContextMenuActive = false;
        game.anInt1053 = 5292;
        check(!CameraDrag.canStart(game), "nothing starts under a full screen interface");
        game.anInt1053 = -1;
        game.isLoggedIn = false;
        check(!CameraDrag.canStart(game), "nothing starts on the login screen");
        game.isLoggedIn = true;
        client.settings.middleMouseCamera = false;
        check(!CameraDrag.canStart(game), "nothing starts with the setting off");
        client.settings.middleMouseCamera = true;

        installInterfaces();
        JagInterface small = new JagInterface();
        small.id = BANK;
        small.type = 0;
        small.width = 200;
        small.height = 100;
        JagInterface.interfaces[BANK] = small;
        game.anInt1169 = BANK;
        move(game, fixed.viewport.x + 10, fixed.viewport.y + 10);
        check(!CameraDrag.canStart(game), "an interface open in the game view blocks a drag under it");
        move(game, fixed.viewport.x + 400, fixed.viewport.y + 300);
        check(CameraDrag.canStart(game), "the game view beside a small interface still starts a drag");
        game.anInt1169 = -1;
    }

    private static void startsOnlyOverTheResizableGameView() throws Exception {
        ClientLayout resizable = ClientLayout.create(true, 1257, 681, true);
        client game = loggedInClient(resizable);
        move(game, 400, 300);
        check(CameraDrag.canStart(game), "the resizable game view starts a drag");
        move(game, resizable.minimap.x + 90, resizable.minimap.y + 80);
        check(!CameraDrag.canStart(game), "the resizable minimap does not");
        Point orb = statusOrbPoint(resizable);
        move(game, orb.x, orb.y);
        check(!CameraDrag.canStart(game), "a status orb does not");
        move(game, resizable.chatboxBlock.x + 100, resizable.chatboxBlock.y + 60);
        check(!CameraDrag.canStart(game), "the resizable chatbox does not");
    }

    /** A press outside the game view never turns the camera, even when the drag moves into it. */
    private static void pressAndRelease() throws Exception {
        ClientLayout fixed = fixedLayout();
        client game = loggedInClient(fixed);
        move(game, fixed.chatbox.x + 100, fixed.chatbox.y + 40);
        game.cameraDrag.input(game, true, true, 0, 0);
        move(game, 260, 170);
        game.cameraDrag.input(game, false, true, 80, 0);
        game.cameraDrag.steer(game);
        check(!game.cameraDrag.dragging() && game.anInt1253 == 0, "a drag that starts on the chatbox does nothing");
        game.cameraDrag.input(game, false, false, 0, 0);

        game.cameraDrag.input(game, true, true, 0, 0);
        check(game.cameraDrag.dragging(), "a new press over the game view starts a drag");
        game.cameraDrag.input(game, true, false, 50, 0);
        game.cameraDrag.steer(game);
        check(!game.cameraDrag.dragging() && game.anInt1253 == 0,
                "a press and release within one update turns nothing");
    }

    private static void settings(ClientConfigurationFixture fixture) throws Exception {
        ClientSettings defaults = ClientSettings.load();
        check(defaults.middleMouseCamera, "the middle mouse camera is on when the file has no setting");
        defaults.middleMouseCamera = false;
        defaults.save();
        Properties saved = ClientConfigurationFixture.read(fixture.path());
        check("false".equals(saved.getProperty("middleMouseCamera")), "the setting is written to client.properties");
        check(!ClientSettings.load().middleMouseCamera, "and read back");
        defaults.middleMouseCamera = true;
        defaults.save();
    }

    /** The Controls page turns the setting off and on and saves it. */
    private static void settingsRow(ClientConfigurationFixture fixture) throws Exception {
        client game = loggedInClient(fixedLayout());
        installInterfaces();
        OptionsPanel panel = game.optionsPanel();
        OptionsRows.open(panel, "Controls");
        int row = OptionsRows.element(panel, "Middle mouse camera", 0);
        check(panel.use(row, false) && !client.settings.middleMouseCamera, "the row turns the setting off");
        check("false".equals(ClientConfigurationFixture.read(fixture.path()).getProperty("middleMouseCamera")),
                "the row saves the setting");
        check(panel.use(row, false) && client.settings.middleMouseCamera, "and on again");
    }

    /**
     * Runs the game updates of {@code loadPlayer22} that move the camera from the speeds, until the turn stops: the
     * drag sets the speeds, the yaw wraps and the pitch keeps its limits.
     *
     * @return the yaw and pitch
     */
    private static int[] turn(client game, int yaw, int pitch) {
        game.anInt1252 = yaw;
        game.anInt1251 = pitch;
        for (int update = 0; update < 64; update++) {
            game.anInt1253 /= 2;
            game.anInt1254 /= 2;
            game.cameraDrag.steer(game);
            game.anInt1252 = game.anInt1252 + game.anInt1253 / 2 & 0x7ff;
            game.anInt1251 += game.anInt1254 / 2;
            if (game.anInt1251 < 128) game.anInt1251 = 128;
            if (game.anInt1251 > 383) game.anInt1251 = 383;
        }
        return new int[] {game.anInt1252, game.anInt1251};
    }

    private static ClientLayout fixedLayout() {
        return ClientLayout.create(false, client.REGULAR_WIDTH, client.REGULAR_HEIGHT, false);
    }

    private static client loggedInClient(ClientLayout layout) throws Exception {
        Field field = sun.misc.Unsafe.class.getDeclaredField("theUnsafe");
        field.setAccessible(true);
        client game = (client) ((sun.misc.Unsafe) field.get(null)).allocateInstance(client.class);
        Field drag = client.class.getDeclaredField("cameraDrag");
        drag.setAccessible(true);
        drag.set(game, new CameraDrag());
        game.layout = layout;
        game.isLoggedIn = true;
        game.anInt1053 = -1;
        game.openInterfaceID = -1;
        game.anInt1169 = -1;
        game.anInt988 = -1;
        game.anInt1191 = -1;
        game.anInt1089 = -1;
        game.walkableInterfaceId = -1;
        game.anIntArray1081 = new int[15];
        Arrays.fill(game.anIntArray1081, -1);
        game.localVarps = new int[2000];
        return game;
    }

    private static void installInterfaces() {
        if (JagInterface.interfaces == null || JagInterface.interfaces.length < 20000)
            JagInterface.interfaces = new JagInterface[20000];
    }

    private static void move(client game, int x, int y) {
        game.mouseX = x;
        game.mouseY = y;
    }

    private static Point statusOrbPoint(ClientLayout layout) {
        for (int y = layout.minimap.y; y < layout.minimap.y + layout.minimap.height; y++) {
            for (int x = layout.minimap.x; x < layout.minimap.x + layout.minimap.width; x++) {
                if (layout.isOverStatusOrb(x, y)) return new Point(x, y);
            }
        }
        throw new AssertionError("the layout shows status orbs");
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
