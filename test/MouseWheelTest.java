import luna.ClientConfigurationFixture;

import java.awt.Point;
import java.lang.reflect.Field;
import java.util.Arrays;
import java.util.Random;

/**
 * Checks what the mouse wheel scrolls or zooms under the mouse, the camera zoom's projection and visibility tables,
 * and that the zoomable minimap draws exactly like the classic one at its default zoom.
 */
public final class MouseWheelTest {
    private static final int NOTCH = MouseWheel.UNITS_PER_NOTCH;
    private static final int CLASSIC = ThreeDimensionalCanvas.CLASSIC_PROJECTION_SCALE;

    public static void main(String[] args) throws Exception {
        try (ClientConfigurationFixture configurationFixture = ClientConfigurationFixture.install()) {
            minimapScaleAtDefaultZoom();
            minimapDrawMatchesClassicDraw();
            zoomedOutMinimapStaysInsideTheImage();
            cameraZoomProjectionAndVisibility();
            wheelRouting();
            chatScrolling();
            interfaceScrolling();
            optionsPanelScrolling();
            closedSidePanel();
            zoomPersistence(configurationFixture);
            clickThroughChatMargin();
            System.out.println("MouseWheelTest passed");
        }
    }

    private static void minimapScaleAtDefaultZoom() {
        for (int noise = -20; noise <= 10; noise++) {
            check(MinimapZoom.scale(noise, MinimapZoom.DEFAULT) == 256 + noise,
                    "the default zoom keeps the client's own minimap scale " + noise);
        }
        check(MinimapZoom.scale(0, MinimapZoom.MIN) == 512 && MinimapZoom.scale(0, MinimapZoom.MAX) == 128,
                "zooming out steps through more of the map image per screen pixel");
        check(MinimapZoom.distanceSquared(30, -40, MinimapZoom.DEFAULT) == 2500,
                "the default zoom keeps marker distances");
        check(MinimapZoom.distanceSquared(30, -40, 512) == 10000, "doubling the zoom doubles marker distances");
    }

    private static void minimapDrawMatchesClassicDraw() {
        RgbSprite map = randomMap();
        int[] fullLengths = new int[151];
        int[] fullOffsets = new int[151];
        Arrays.fill(fullLengths, 146);
        int[][][] shapes = {{ResizableMinimap.rowLengths(null), ResizableMinimap.rowOffsets(null)},
                {fullLengths, fullOffsets}};
        int[][] centres = {{256, 256}, {130, 170}, {390, 340}};
        for (int[][] shape : shapes) {
            int drawn = Arrays.stream(shape[0]).sum();
            for (int angle = 0; angle < 2048; angle += 97) {
                for (int noise : new int[] {-20, -3, 0, 10}) {
                    for (int[] centre : centres) {
                        int[] classic = new int[172 * 156];
                        Drawable.putPixels(172, 156, classic);
                        map.method465(5, 567, 151, centre[0], 146, shape[0], 25, angle, 256 + noise, shape[1],
                                centre[1]);
                        int[] zoomable = new int[172 * 156];
                        Drawable.putPixels(172, 156, zoomable);
                        MinimapZoom.drawRotated(map, 25, 5, 146, 151, centre[0], centre[1], angle,
                                MinimapZoom.scale(noise, MinimapZoom.DEFAULT), shape[0], shape[1]);
                        check(Arrays.stream(classic).filter(pixel -> pixel != 0).count() == drawn,
                                "the classic draw fills every row inside the image");
                        check(Arrays.equals(classic, zoomable), "the default zoom draws the classic minimap at angle "
                                + angle + ", noise " + noise + ", centre " + Arrays.toString(centre));
                    }
                }
            }
        }
    }

    private static void zoomedOutMinimapStaysInsideTheImage() {
        RgbSprite map = randomMap();
        int[] fullLengths = new int[151];
        Arrays.fill(fullLengths, 146);
        int[] target = new int[172 * 156];
        Drawable.putPixels(172, 156, target);
        MinimapZoom.drawRotated(map, 25, 5, 146, 151, 60, 60, 300, MinimapZoom.scale(10, MinimapZoom.MIN),
                fullLengths, new int[151]);
        long black = 0;
        long coloured = 0;
        for (int row = 5; row < 156; row++) {
            for (int column = 25; column < 171; column++) {
                if (target[column + row * 172] == 0) black++;
                else coloured++;
            }
        }
        check(black > 0 && coloured > 0 && black + coloured == 146 * 151,
                "a zoomed out map near the image corner draws every pixel, black past the edge");
        check(target[98 + 80 * 172] == map.pixels_1489[60 + 60 * 512], "the player's map pixel stays in the middle");
    }

    private static void cameraZoomProjectionAndVisibility() {
        int[] heights = visibilityHeights();
        try {
            SceneGraph.preCalcFrustrumTable(heights, 512, 334, 500, 800);
            boolean[][][][] classic = SceneGraph.aBooleanArrayArrayArrayArray506;
            check(SceneGraph.viewportProjectionScale() == CLASSIC, "the camera starts at the classic projection");

            SceneGraph.setCameraZoom(1024);
            check(SceneGraph.viewportProjectionScale() == 1024 && SceneGraph.aBooleanArrayArrayArrayArray506 == classic,
                    "zooming in scales the projection and keeps the classic visibility tables");

            SceneGraph.setCameraZoom(400);
            boolean[][][][] wide = SceneGraph.aBooleanArrayArrayArrayArray506;
            check(SceneGraph.viewportProjectionScale() == 400 && wide != classic,
                    "zooming out past the tables rebuilds them");
            check(covers(wide, classic) && count(wide) > count(classic),
                    "the zoomed out tables see every tile the classic tables see, and more");

            SceneGraph.setCameraZoom(SceneGraph.MIN_CAMERA_ZOOM);
            check(SceneGraph.aBooleanArrayArrayArrayArray506 == wide, "the tables already cover the widest zoom");
            SceneGraph.setCameraZoom(CLASSIC);
            check(SceneGraph.aBooleanArrayArrayArrayArray506 == wide && SceneGraph.viewportProjectionScale() == CLASSIC,
                    "zooming back in does not rebuild the tables");

            SceneGraph.setCameraZoom(1);
            check(SceneGraph.getCameraZoom() == SceneGraph.MIN_CAMERA_ZOOM, "the zoom stops at the widest view");
            SceneGraph.setCameraZoom(100_000);
            check(SceneGraph.getCameraZoom() == SceneGraph.MAX_CAMERA_ZOOM, "the zoom stops at the narrowest view");

            SceneGraph.setCameraZoom(768);
            SceneGraph.preCalcFrustrumTable(heights, 1024, 668, 500, 800, true, 334);
            check(SceneGraph.viewportProjectionScale() == 1536,
                    "a new viewport keeps the zoom on top of its own projection");
            SceneGraph.setResizableDrawDistanceIncrease(10);
            check(SceneGraph.viewportProjectionScale() == 1536, "changing the draw distance keeps the zoom");
        } finally {
            SceneGraph.setResizableDrawDistanceIncrease(SceneGraph.RESIZABLE_TERRAIN_DISTANCE_INCREASE);
            SceneGraph.setCameraZoom(CLASSIC);
            SceneGraph.preCalcFrustrumTable(heights, 512, 334, 500, 800);
        }
    }

    private static void wheelRouting() throws Exception {
        ClientLayout fixed = ClientLayout.create(false, 765, 503, true);
        client game = loggedInClient(fixed);
        MouseWheel wheel = new MouseWheel();
        try {
            move(game, 260, 170);
            wheel.scroll(game, -NOTCH);
            check(SceneGraph.getCameraZoom() == (int) Math.round(CLASSIC * MouseWheel.ZOOM_PER_NOTCH),
                    "turning the wheel up over the game view zooms the camera in");
            wheel.scroll(game, NOTCH);
            check(SceneGraph.getCameraZoom() == CLASSIC, "turning it down zooms back out");

            move(game, fixed.minimap.x + 98, fixed.minimap.y + 80);
            wheel.scroll(game, -NOTCH);
            check(wheel.minimapZoom() == (int) Math.round(MinimapZoom.DEFAULT * MouseWheel.ZOOM_PER_NOTCH)
                            && SceneGraph.getCameraZoom() == CLASSIC,
                    "the wheel over the minimap zooms only the minimap");
            wheel.scroll(game, 100 * NOTCH);
            check(wheel.minimapZoom() == MinimapZoom.MIN, "the minimap stops at its widest zoom");
            wheel.scroll(game, -100 * NOTCH);
            check(wheel.minimapZoom() == MinimapZoom.MAX, "the minimap stops at its closest zoom");

            Point orb = statusOrbPoint(fixed);
            move(game, orb.x, orb.y);
            wheel.scroll(game, NOTCH);
            check(wheel.minimapZoom() == MinimapZoom.MAX && SceneGraph.getCameraZoom() == CLASSIC,
                    "the wheel over a status orb does nothing");

            move(game, 260, 170);
            game.isContextMenuActive = true;
            wheel.scroll(game, -NOTCH);
            game.isContextMenuActive = false;
            game.isLoggedIn = false;
            wheel.scroll(game, -NOTCH);
            game.isLoggedIn = true;
            check(SceneGraph.getCameraZoom() == CLASSIC,
                    "the wheel does nothing while a menu is open or when logged out");

            ClientLayout resizable = ClientLayout.create(true, 1257, 681, false);
            game.layout = resizable;
            move(game, resizable.chatButtons.x + 50, resizable.chatButtons.y + 20);
            wheel.scroll(game, -NOTCH);
            check(SceneGraph.getCameraZoom() == CLASSIC && game.anInt851 == 0,
                    "the wheel over the resizable chat buttons neither zooms nor scrolls");
            move(game, 600, 300);
            wheel.scroll(game, NOTCH);
            check(SceneGraph.getCameraZoom() < CLASSIC, "the wheel over the resizable game view zooms the camera");
        } finally {
            SceneGraph.setCameraZoom(CLASSIC);
        }
    }

    private static void chatScrolling() throws Exception {
        ClientLayout fixed = ClientLayout.create(false, 765, 503, false);
        client game = loggedInClient(fixed);
        MouseWheel wheel = new MouseWheel();
        game.anInt1107 = 20 * 14 + 7;
        move(game, fixed.chatbox.x + 200, fixed.chatbox.y + 40);

        wheel.scroll(game, -NOTCH);
        check(game.anInt851 == MouseWheel.SCROLL_PIXELS_PER_NOTCH && game.aBoolean1240,
                "a notch up scrolls the chat three lines back");
        wheel.scroll(game, -100 * NOTCH);
        check(game.anInt851 == game.anInt1107 - 77, "the chat stops at the oldest message");
        wheel.scroll(game, 100 * NOTCH);
        check(game.anInt851 == 0, "the chat stops at the newest message");
        for (int step = 0; step < 10; step++) {
            wheel.scroll(game, -NOTCH / 10);
        }
        check(game.anInt851 == MouseWheel.SCROLL_PIXELS_PER_NOTCH, "small trackpad movements add up");
        check(SceneGraph.getCameraZoom() == CLASSIC, "scrolling the chat does not zoom the camera");

        game.aString1058 = "Click to continue";
        wheel.scroll(game, NOTCH);
        game.aString1058 = null;
        check(game.anInt851 == MouseWheel.SCROLL_PIXELS_PER_NOTCH, "a message waiting for a click is not scrolled");

        game.chatboxInterfaceType = 3;
        game.anInt862 = 12;
        wheel.scroll(game, NOTCH);
        check(game.anInt865 == MouseWheel.SCROLL_PIXELS_PER_NOTCH, "item search results scroll down");
        wheel.scroll(game, 100 * NOTCH);
        check(game.anInt865 == 12 * 14 + 7 - 77, "item search results stop at the last result");
        check(game.anInt851 == MouseWheel.SCROLL_PIXELS_PER_NOTCH, "scrolling search results leaves the chat alone");
    }

    private static void interfaceScrolling() throws Exception {
        ClientLayout fixed = ClientLayout.create(false, 765, 503, false);
        client game = loggedInClient(fixed);
        MouseWheel wheel = new MouseWheel();
        JagInterface[] previous = JagInterface.interfaces;
        try {
            JagInterface.interfaces = new JagInterface[2];
            JagInterface root = container(0, 190, 261);
            root.anIntArray258 = new int[] {1};
            root.anIntArray232 = new int[] {10};
            root.anIntArray276 = new int[] {20};
            JagInterface list = container(1, 150, 100);
            list.anInt285 = 300;

            game.tabId = 3;
            game.anIntArray1081[3] = 0;
            move(game, fixed.inventory.x + 30, fixed.inventory.y + 50);
            wheel.scroll(game, NOTCH);
            check(list.anInt231 == MouseWheel.SCROLL_PIXELS_PER_NOTCH && game.aBoolean1181,
                    "the wheel scrolls the list under the mouse in the side panel");
            wheel.scroll(game, 100 * NOTCH);
            check(list.anInt231 == 200, "a list stops at its end");
            move(game, fixed.inventory.x + 10 + 150 + 8, fixed.inventory.y + 50);
            wheel.scroll(game, -NOTCH);
            check(list.anInt231 == 200 - MouseWheel.SCROLL_PIXELS_PER_NOTCH, "the wheel over a scrollbar scrolls it");
            move(game, fixed.inventory.x + 5, fixed.inventory.y + 5);
            wheel.scroll(game, -NOTCH);
            check(list.anInt231 == 200 - MouseWheel.SCROLL_PIXELS_PER_NOTCH && root.anInt231 == 0,
                    "the wheel outside the list scrolls nothing");

            game.anIntArray1081[3] = -1;
            game.anInt1169 = 0;
            list.anInt231 = 0;
            move(game, fixed.viewport.x + 30, fixed.viewport.y + 50);
            wheel.scroll(game, NOTCH);
            check(list.anInt231 == MouseWheel.SCROLL_PIXELS_PER_NOTCH && SceneGraph.getCameraZoom() == CLASSIC,
                    "the wheel over an open interface scrolls it instead of zooming");
            move(game, fixed.viewport.x + 300, fixed.viewport.y + 200);
            wheel.scroll(game, NOTCH);
            check(SceneGraph.getCameraZoom() < CLASSIC, "the wheel beside an open interface zooms the camera");
            SceneGraph.setCameraZoom(CLASSIC);

            // a 512x334 full screen root covers the whole screen, so a list placed beyond 512 still scrolls
            game.anInt1169 = -1;
            game.anInt1053 = 0;
            root.width = 512;
            root.height = 334;
            root.anIntArray232[0] = 600;
            root.anIntArray276[0] = 350;
            list.anInt231 = 0;
            move(game, 650, 400);
            wheel.scroll(game, NOTCH);
            check(list.anInt231 == MouseWheel.SCROLL_PIXELS_PER_NOTCH && SceneGraph.getCameraZoom() == CLASSIC,
                    "the wheel scrolls a list anywhere on a full screen interface");
        } finally {
            JagInterface.interfaces = previous;
            SceneGraph.setCameraZoom(CLASSIC);
        }
    }

    /** Over the settings panel the wheel scrolls its rows, as far as they reach. */
    private static void optionsPanelScrolling() throws Exception {
        ClientLayout fixed = ClientLayout.create(false, 765, 503, false);
        client game = loggedInClient(fixed);
        MouseWheel wheel = new MouseWheel();
        game.tabId = client.OPTIONS_TAB;
        game.anIntArray1081[client.OPTIONS_TAB] = client.OPTIONS_INTERFACE;
        OptionsPanel panel = game.optionsPanel();
        OptionsRows.open(panel, "Keybinds");
        check(panel.scrollable(), "the keybinds page needs a scrollbar");
        move(game, fixed.inventory.x + 60, fixed.inventory.y + 120);
        wheel.scroll(game, NOTCH);
        check(panel.scroll() == MouseWheel.SCROLL_PIXELS_PER_NOTCH && game.aBoolean1181,
                "the wheel scrolls the settings panel");
        wheel.scroll(game, 100 * NOTCH);
        check(panel.scroll() == panel.maxScroll(), "the panel stops at its last row");
        game.aBoolean1181 = false;
        wheel.scroll(game, NOTCH);
        check(!game.aBoolean1181, "scrolling past the end redraws nothing");
        wheel.scroll(game, -100 * NOTCH);
        check(panel.scroll() == 0, "and back to the first row");
        OptionsRows.open(panel, "Chat");
        wheel.scroll(game, NOTCH);
        check(panel.scroll() == 0 && SceneGraph.getCameraZoom() == CLASSIC,
                "a page whose rows fit neither scrolls nor zooms the camera");
    }

    /** Over a closed resizable side panel the wheel zooms the camera, and over the open one it scrolls the panel. */
    private static void closedSidePanel() throws Exception {
        ClientLayout layout = ClientLayout.create(true, 1257, 681, false);
        client game = loggedInClient(layout);
        MouseWheel wheel = new MouseWheel();
        game.tabId = client.OPTIONS_TAB;
        game.anIntArray1081[client.OPTIONS_TAB] = client.OPTIONS_INTERFACE;
        OptionsPanel panel = game.optionsPanel();
        OptionsRows.open(panel, "Keybinds");
        move(game, layout.inventory.x + 60, layout.inventory.y + 120);
        try {
            ResizableSidebar.hideContent(true);
            wheel.scroll(game, -NOTCH);
            check(SceneGraph.getCameraZoom() > CLASSIC && panel.scroll() == 0,
                    "the wheel over a closed side panel zooms the camera");
            ResizableSidebar.hideContent(false);
            int zoomed = SceneGraph.getCameraZoom();
            wheel.scroll(game, NOTCH);
            check(panel.scroll() == MouseWheel.SCROLL_PIXELS_PER_NOTCH && SceneGraph.getCameraZoom() == zoomed,
                    "the wheel over the open side panel scrolls it");
        } finally {
            ResizableSidebar.hideContent(false);
            SceneGraph.setCameraZoom(CLASSIC);
        }
    }

    /**
     * With a click through chatbox, the strips left of and above the chat messages belong to the game view, so the
     * wheel zooms the camera there as it does over the rest of the game view, and still scrolls the chat messages.
     */
    private static void clickThroughChatMargin() throws Exception {
        ClientSettings previous = client.settings;
        try {
            client.settings = new ClientSettings();
            client.settings.transparentChatbox = true;
            ClientLayout layout = ClientLayout.create(true, 1257, 681, false);
            client game = loggedInClient(layout);
            game.anInt1107 = 300;
            MouseWheel wheel = new MouseWheel();
            move(game, 5, layout.chatboxBlock.y + 50);
            wheel.scroll(game, -NOTCH);
            check(SceneGraph.getCameraZoom() == CLASSIC, "without click through the chat margin is the chatbox's");
            client.settings.clickThroughChatbox = true;
            wheel.scroll(game, -NOTCH);
            check(SceneGraph.getCameraZoom() > CLASSIC, "with click through the wheel zooms over the chat margin");
            int zoomed = SceneGraph.getCameraZoom();
            move(game, layout.chatbox.x + 100, layout.chatbox.y + 30);
            wheel.scroll(game, -NOTCH);
            check(SceneGraph.getCameraZoom() == zoomed && game.anInt851 > 0,
                    "over the chat messages the wheel still scrolls the chat");
        } finally {
            client.settings = previous;
            SceneGraph.setCameraZoom(CLASSIC);
        }
    }

    /**
     * Saved zooms come back pulled into their ranges, a zoom is saved once when the wheel has rested, a notch that
     * changes nothing saves nothing, and both zooms survive a settings round trip, bad values included.
     */
    private static void zoomPersistence(ClientConfigurationFixture fixture) throws Exception {
        long delay = MouseWheel.ZOOM_SAVE_DELAY_NANOS;
        try {
            MouseWheel outside = new MouseWheel(5_000, 1);
            check(outside.cameraZoom() == SceneGraph.MAX_CAMERA_ZOOM && outside.minimapZoom() == MinimapZoom.MIN
                    && SceneGraph.getCameraZoom() == SceneGraph.MAX_CAMERA_ZOOM,
                    "saved zooms out of range are pulled in, and the camera starts at the saved zoom");
            MouseWheel wheel = new MouseWheel(700, 300);
            check(wheel.cameraZoom() == 700 && wheel.minimapZoom() == 300 && SceneGraph.getCameraZoom() == 700,
                    "saved zooms in range come back as they were");
            check(!wheel.zoomSettled(System.nanoTime() + 10 * delay), "nothing is saved before the wheel zooms");

            ClientLayout fixed = ClientLayout.create(false, 765, 503, false);
            client game = loggedInClient(fixed);
            move(game, 260, 170);
            wheel.scroll(game, -NOTCH);
            wheel.scroll(game, -NOTCH);
            long scrolled = System.nanoTime();
            check(wheel.cameraZoom() > 700, "the wheel zooms the restored camera");
            check(!wheel.zoomSettled(scrolled), "a zoom is not saved while the wheel may still be turning");
            check(wheel.zoomSettled(scrolled + delay), "a zoom is saved once the wheel rests for a second");
            check(!wheel.zoomSettled(scrolled + 2 * delay), "and saved only once");

            move(game, fixed.minimap.x + 98, fixed.minimap.y + 80);
            wheel.scroll(game, NOTCH);
            check(wheel.minimapZoom() < 300 && wheel.zoomSettled(System.nanoTime() + delay),
                    "a minimap zoom is saved the same way");

            MouseWheel widest = new MouseWheel(SceneGraph.MIN_CAMERA_ZOOM, MinimapZoom.MIN);
            move(game, 260, 170);
            widest.scroll(game, NOTCH);
            move(game, fixed.minimap.x + 98, fixed.minimap.y + 80);
            widest.scroll(game, NOTCH);
            check(!widest.zoomSettled(System.nanoTime() + 2 * delay), "a notch past the limits changes and saves nothing");
        } finally {
            SceneGraph.setCameraZoom(CLASSIC);
        }

        java.util.Properties properties = ClientConfigurationFixture.read(fixture.path());
        properties.setProperty("cameraZoom", "99999");
        properties.setProperty("minimapZoom", "far");
        ClientConfigurationFixture.write(fixture.path(), properties);
        ClientSettings loaded = ClientSettings.load();
        check(loaded.cameraZoom == SceneGraph.MAX_CAMERA_ZOOM && loaded.minimapZoom == MinimapZoom.DEFAULT,
                "a saved zoom out of range is pulled in, and one that is not a number falls back to the default");
        loaded.cameraZoom = 640;
        loaded.minimapZoom = 384;
        loaded.save();
        java.util.Properties saved = ClientConfigurationFixture.read(fixture.path());
        check("640".equals(saved.getProperty("cameraZoom")) && "384".equals(saved.getProperty("minimapZoom")),
                "both zooms are written to client.properties");
        ClientSettings again = ClientSettings.load();
        check(again.cameraZoom == 640 && again.minimapZoom == 384, "both zooms are read back");
        properties.remove("cameraZoom");
        properties.remove("minimapZoom");
        ClientConfigurationFixture.write(fixture.path(), properties);
        ClientSettings defaults = ClientSettings.load();
        check(defaults.cameraZoom == CLASSIC && defaults.minimapZoom == MinimapZoom.DEFAULT,
                "a file without zooms starts at the classic camera and minimap");
    }

    /**
     * A client without its window, which a headless test cannot create, holding only what the wheel reads.
     */
    private static client loggedInClient(ClientLayout layout) throws Exception {
        Field field = sun.misc.Unsafe.class.getDeclaredField("theUnsafe");
        field.setAccessible(true);
        client game = (client) ((sun.misc.Unsafe) field.get(null)).allocateInstance(client.class);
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
        game.anInt1107 = 78;
        return game;
    }

    private static JagInterface container(int id, int width, int height) {
        JagInterface widget = new JagInterface();
        widget.id = id;
        widget.type = 0;
        widget.width = width;
        widget.height = height;
        widget.anInt285 = height;
        JagInterface.interfaces[id] = widget;
        return widget;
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

    private static RgbSprite randomMap() {
        RgbSprite map = new RgbSprite(512, 512);
        Random random = new Random(377);
        for (int index = 0; index < map.pixels_1489.length; index++) {
            map.pixels_1489[index] = 1 + random.nextInt(0xffffff);
        }
        return map;
    }

    private static boolean covers(boolean[][][][] wide, boolean[][][][] narrow) {
        for (int pitch = 0; pitch < narrow.length; pitch++) {
            for (int yaw = 0; yaw < narrow[pitch].length; yaw++) {
                for (int x = 0; x < narrow[pitch][yaw].length; x++) {
                    for (int y = 0; y < narrow[pitch][yaw][x].length; y++) {
                        if (narrow[pitch][yaw][x][y] && !wide[pitch][yaw][x][y]) return false;
                    }
                }
            }
        }
        return true;
    }

    private static long count(boolean[][][][] tables) {
        long visible = 0;
        for (boolean[][][] pitch : tables) {
            for (boolean[][] yaw : pitch) {
                for (boolean[] row : yaw) {
                    for (boolean tile : row) {
                        if (tile) visible++;
                    }
                }
            }
        }
        return visible;
    }

    private static int[] visibilityHeights() {
        int[] heights = new int[9];
        for (int index = 0; index < heights.length; index++) {
            int angle = 128 + index * 32 + 15;
            heights[index] = (600 + angle * 3) * ThreeDimensionalCanvas.sineTable[angle] >> 16;
        }
        return heights;
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
