import luna.ClientConfigurationFixture;
import luna.TabKeybinds;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.image.BufferedImage;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.Properties;

/**
 * Checks the resizable side panel's two newer game settings: the open tab's key closes the panel, leaving the tab
 * rows and giving the rest to the game view (luna-client #20), and a transparent side panel draws its contents over the
 * game view without the stone background (luna-client #21). Packets go through the real {@code parseIncomingPacket},
 * keys through the real {@code updateChatbox}, and drawing through the real {@code method134} and
 * {@code drawResizableFrame} into a {@link ResizableUi}.
 */
public final class SidePanelTest {
    private static final int F4 = 1011, F6 = 1013;
    private static final int FORCE_TAB_OPCODE = 252, FLASH_TAB_OPCODE = 238;
    /** The game view colour under the panels when a frame is presented. */
    private static final int GAME_VIEW = 0xff2080c0;
    private static final int BACKGROUND = 0x3e3529, RECTANGLE = 0xc03020, ROCK = 0x5a5046;
    private static final int OVERLAY = 3214, RECTANGLE_WIDGET = 3215;

    public static void main(String[] args) throws Exception {
        try (ClientConfigurationFixture configurationFixture = ClientConfigurationFixture.install()) {
            JagInterface[] previousInterfaces = JagInterface.interfaces;
            TabKeybinds previousKeybinds = client.settings.tabKeybinds;
            boolean previousTransparent = client.settings.transparentSidePanel;
            boolean previousHotkeys = client.settings.sidePanelHotkeyCloses;
            try {
                client.settings.tabKeybinds = TabKeybinds.defaults();
                client.settings.transparentSidePanel = false;
                client.settings.sidePanelHotkeyCloses = false;
                closedRows();
                tabClicks();
                toggling();
                reopening();
                serverTabs();
                hotkeys();
                closedDrawing();
                transparentDrawing();
                tintedKeyedPixels();
                settings(configurationFixture);
                settingsRows(configurationFixture);
            } finally {
                ResizableSidebar.hideContent(false);
                JagInterface.interfaces = previousInterfaces;
                client.settings.tabKeybinds = previousKeybinds;
                client.settings.transparentSidePanel = previousTransparent;
                client.settings.sidePanelHotkeyCloses = previousHotkeys;
            }
            System.out.println("SidePanelTest passed");
        }
    }

    /**
     * The closed rows are the ones between the two tab rows. With them left out the tab rows still take their clicks,
     * and the contents and the frame beside them belong to the game view, at every UI scale and with newer sidebar art.
     * The fixed layout ignores it.
     */
    private static void closedRows() {
        ClientLayout fixed = ClientLayout.create(false, 765, 503);
        Rectangle block = fixed.inventoryBlock;
        check(fixed.tabIconsTop.y + fixed.tabIconsTop.height - block.y == ResizableSidebar.CONTENT_TOP
                        && fixed.inventory.y - block.y == ResizableSidebar.CONTENT_TOP
                        && fixed.tabIconsBottom.y - block.y == ResizableSidebar.CONTENT_BOTTOM
                        && fixed.inventory.y + fixed.inventory.height - block.y == ResizableSidebar.CONTENT_BOTTOM,
                "the closed rows run from the bottom of the top tab row to the top of the bottom one");
        try {
            for (int[] size : new int[][] {{765, 503}, {1257, 681}, {1366, 768}}) {
                for (int scale : new int[] {100, 125, 150}) {
                    GameCanvasSize canvas = GameCanvasSize.fit(size[0], size[1], scale);
                    ClientLayout layout = ClientLayout.create(true, canvas.renderWidth(), canvas.renderHeight());
                    ResizableUi ui = new ResizableUi(layout, canvas);
                    String where = size[0] + "x" + size[1] + " at " + scale;
                    Rectangle inventoryBlock = layout.inventoryBlock;
                    Point contents = new Point(layout.inventory.x + 95, layout.inventory.y + 130);
                    Point frame = new Point(inventoryBlock.x + 25, inventoryBlock.y + 145);
                    Point topTabs = new Point(inventoryBlock.x + 125, inventoryBlock.y + 25);
                    Point bottomTabs = new Point(inventoryBlock.x + 125, inventoryBlock.y + 325);
                    Point[] closed = {contents, frame};
                    Point[] kept = {topTabs, bottomTabs};

                    ResizableSidebar.hideContent(false);
                    for (Point point : new Point[] {contents, frame, topTabs, bottomTabs}) {
                        check(layout.isOverPanel(point.x, point.y) && !layout.isInViewport(point.x, point.y)
                                        && panelAt(ui, point) == ClientLayout.AREA_INVENTORY,
                                "the open side panel takes its clicks " + where + " at " + point);
                    }
                    check(layout.isInInventory(contents.x, contents.y), "the open contents are under the mouse " + where);

                    ResizableSidebar.hideContent(true);
                    for (Point point : closed) {
                        check(!layout.isOverPanel(point.x, point.y) && layout.isInViewport(point.x, point.y)
                                        && !layout.isInInventory(point.x, point.y) && panelAt(ui, point) == ResizableUi.NONE,
                                "the closed side panel leaves its place to the game view " + where + " at " + point);
                    }
                    for (Point point : kept) {
                        check(layout.isOverPanel(point.x, point.y) && !layout.isInViewport(point.x, point.y)
                                        && panelAt(ui, point) == ClientLayout.AREA_INVENTORY,
                                "the tab rows keep their clicks while the panel is closed " + where + " at " + point);
                    }
                }
            }
            ResizableSidebar.hideContent(true);
            check(fixed.isInInventory(fixed.inventory.x + 95, fixed.inventory.y + 130),
                    "the fixed layout keeps its side panel");

            // the newer art replaces the outline; its rows between the tab rows are left out the same way
            int[][] rows = new int[343][];
            for (int y = 0; y < rows.length; y++) rows[y] = new int[] {10, 240};
            ResizableSidebar.useRows(rows);
            check(!ResizableSidebar.contains(100, ResizableSidebar.CONTENT_TOP)
                            && !ResizableSidebar.contains(100, ResizableSidebar.CONTENT_BOTTOM - 1)
                            && ResizableSidebar.contains(100, ResizableSidebar.CONTENT_TOP - 1)
                            && ResizableSidebar.contains(100, ResizableSidebar.CONTENT_BOTTOM),
                    "the newer outline loses exactly the rows between the tab rows");
            ResizableSidebar.hideContent(false);
            check(ResizableSidebar.contains(100, 150), "the newer outline comes back whole");
        } finally {
            ResizableSidebar.useRows(null);
            ResizableSidebar.hideContent(false);
        }
    }

    /** A click on the open tab's stone leaves the panel open in both layouts, and a click on any stone opens a closed one. */
    private static void tabClicks() throws Exception {
        for (boolean resizable : new boolean[] {true, false}) {
            client game = newClient(resizable);
            click(game, 3);
            click(game, 3);
            check(!game.sidePanelClosed && game.tabId == 3 && !ResizableSidebar.contentHidden(),
                    "clicks on the open inventory tab leave the side panel open");
            click(game, 5);
            check(!game.sidePanelClosed && game.tabId == 5, "a click on another tab switches tabs");
        }

        client game = newClient(true);
        game.setSidePanelClosed(true);
        click(game, 3);
        check(!game.sidePanelClosed && game.tabId == 3 && !ResizableSidebar.contentHidden(),
                "a click on the open tab opens a closed panel");
        game.setSidePanelClosed(true);
        click(game, 5);
        check(!game.sidePanelClosed && game.tabId == 5, "a click on another tab opens a closed panel at that tab");
        game.setSidePanelClosed(true);
        game.anIntArray1081[4] = -1;
        click(game, 4);
        check(game.sidePanelClosed && game.tabId == 5, "a click on a tab the server left empty does nothing");
        game.setSidePanelClosed(false);
    }

    /** The toggle behind the closing keys: what it closes, redraws and leaves alone. */
    private static void toggling() throws Exception {
        client game = newClient(true);
        game.aBoolean1181 = false;
        game.aBoolean950 = false;
        game.toggleTab(3);
        check(game.sidePanelClosed && game.sidePanelHidden() && game.tabId == 3 && ResizableSidebar.contentHidden()
                        && game.aBoolean1181 && game.aBoolean950,
                "the open tab closes the side panel and redraws it");
        game.toggleTab(3);
        check(!game.sidePanelClosed && game.tabId == 3 && !ResizableSidebar.contentHidden(), "and opens it again");

        game.anInt1089 = OVERLAY;
        game.toggleTab(3);
        check(!game.sidePanelClosed && game.tabId == 3, "the open tab stays open while an interface fills the panel");
        game.anInt1089 = -1;

        game.isContextMenuActive = true;
        game.anInt1304 = ClientLayout.AREA_INVENTORY;
        game.toggleTab(3);
        check(game.sidePanelClosed && !game.isContextMenuActive, "closing the panel closes a menu opened over it");
        game.setSidePanelClosed(false);
        game.isContextMenuActive = true;
        game.anInt1304 = ClientLayout.AREA_VIEWPORT;
        game.toggleTab(3);
        check(game.sidePanelClosed && game.isContextMenuActive, "a menu over the game view stays open");
        game.isContextMenuActive = false;
        game.setSidePanelClosed(false);

        game.loadingStage = 1;
        setField(game, "shouldRenderUI", false);
        game.toggleTab(3);
        check(game.sidePanelClosed && (boolean) getField(game, "shouldRenderUI"),
                "closing the panel while the map loads draws the whole screen again");
        game.loadingStage = 2;
        game.setSidePanelClosed(false);
        setField(game, "shouldRenderUI", false);
        game.toggleTab(3);
        check(game.sidePanelClosed && !(boolean) getField(game, "shouldRenderUI"),
                "closing it on a loaded map redraws only the panels");
        game.setSidePanelClosed(false);

        client fixed = newClient(false);
        fixed.toggleTab(3);
        check(!fixed.sidePanelClosed && !fixed.sidePanelHidden() && fixed.tabId == 3, "the fixed side panel stays open");
        fixed.setSidePanelClosed(true);
        check(!fixed.sidePanelHidden(), "the fixed layout ignores a closed panel");
        click(fixed, 3);
        check(!fixed.sidePanelClosed, "and any tab click there opens it for the next switch to resizable");
    }

    /** What the client opens a tab for opens a closed panel too: an interface filling it, and the XP drops setup. */
    private static void reopening() throws Exception {
        client game = newClient(true);
        game.setSidePanelClosed(true);
        game.showSidePanelWhenNeeded();
        check(game.sidePanelClosed, "an idle closed panel stays closed");
        game.anInt1089 = OVERLAY;
        game.showSidePanelWhenNeeded();
        check(!game.sidePanelClosed, "an interface such as the bank's inventory opens the closed panel");
        game.anInt1089 = -1;

        game.setSidePanelClosed(true);
        game.anIntArray1081[client.OPTIONS_TAB] = client.OPTIONS_INTERFACE;
        game.openXpDropSetup();
        check(!game.sidePanelClosed && game.tabId == client.OPTIONS_TAB
                        && game.optionsPanel().page().title.equals(OptionsPages.XP_DROPS),
                "the XP drops button's Setup opens the panel at its settings page");
    }

    /** A tab the server opens or flashes opens a closed panel. */
    private static void serverTabs() throws Exception {
        client game = newClient(true);
        game.setSidePanelClosed(true);
        receive(game, FORCE_TAB_OPCODE, (byte) -5);
        check(!game.sidePanelClosed && game.tabId == 5, "a tab the server opens opens the closed panel at that tab");

        game.setSidePanelClosed(true);
        receive(game, FLASH_TAB_OPCODE, (byte) 6);
        check(!game.sidePanelClosed && game.anInt1213 == 6 && game.tabId == 5,
                "a tab the server flashes opens the closed panel at the open tab");
    }

    /** A tab's key closes the open panel only with the setting on, and opens a closed one either way. */
    private static void hotkeys() throws Exception {
        client game = newClient(true);
        press(game, F4);
        check(!game.sidePanelClosed && game.tabId == 3, "with the setting off the open tab's key keeps the panel open");
        game.setSidePanelClosed(true);
        press(game, F4);
        check(!game.sidePanelClosed && game.tabId == 3, "a tab's key opens a closed panel");

        client.settings.sidePanelHotkeyCloses = true;
        try {
            press(game, F4);
            check(game.sidePanelClosed && game.tabId == 3, "with the setting on the open tab's key closes the panel");
            press(game, F4);
            check(!game.sidePanelClosed, "and opens it again");
            press(game, F6);
            check(!game.sidePanelClosed && game.tabId == 5, "another tab's key switches tabs");
            client.settings.tabKeybinds.bind(5, 'q');
            press(game, 'q');
            check(game.sidePanelClosed && game.tabId == 5, "a plain key closes the panel of its open tab too");
            press(game, 'Q');
            check(!game.sidePanelClosed && game.tabId == 5, "and opens it again, with Shift as well");
            client.settings.tabKeybinds = TabKeybinds.defaults();
            client fixed = newClient(false);
            press(fixed, F4);
            check(!fixed.sidePanelClosed && fixed.tabId == 3, "the fixed side panel stays open");
        } finally {
            client.settings.sidePanelHotkeyCloses = false;
        }
    }

    /** A closed panel draws only its tab rows: the contents, the frame beside them and the selected stone are left out. */
    private static void closedDrawing() throws Exception {
        client game = drawingClient();
        ClientLayout layout = game.layout;
        ResizableUi ui = resizableUi(game);
        Point contents = new Point(layout.inventory.x + 95, layout.inventory.y + 130);
        Point rock = new Point(layout.inventoryBlock.x + 25, layout.inventoryBlock.y + 100);

        ui.beginFrame();
        drawResizableFrame(game);
        game.method134((byte) 7);
        BufferedImage open = present(ui);
        check(open.getRGB(contents.x, contents.y) == (0xff000000 | BACKGROUND)
                        && open.getRGB(rock.x, rock.y) == (0xff000000 | ROCK),
                "the open panel draws its background and the frame beside it");

        game.setSidePanelClosed(true);
        ui.beginFrame();
        drawResizableFrame(game);
        game.method134((byte) 7);
        BufferedImage closed = present(ui);
        check(closed.getRGB(contents.x, contents.y) == GAME_VIEW && closed.getRGB(rock.x, rock.y) == GAME_VIEW,
                "the closed panel shows the game view where its contents and frame were");
        game.setSidePanelClosed(false);
    }

    /**
     * A transparent panel keeps what its contents draw opaque and shows the game view under a light tint where the
     * background was; turned off it draws exactly as before, and the fixed layout always draws the background.
     */
    private static void transparentDrawing() throws Exception {
        client game = drawingClient();
        ClientLayout layout = game.layout;
        ResizableUi ui = resizableUi(game);
        Point background = new Point(layout.inventory.x + 5, layout.inventory.y + 200);
        Point drawn = new Point(layout.inventory.x + 40, layout.inventory.y + 40);
        Point rock = new Point(layout.inventoryBlock.x + 25, layout.inventoryBlock.y + 100);

        ui.beginFrame();
        game.method134((byte) 7);
        BufferedImage opaque = present(ui);
        check(opaque.getRGB(background.x, background.y) == (0xff000000 | BACKGROUND)
                        && opaque.getRGB(drawn.x, drawn.y) == (0xff000000 | RECTANGLE),
                "with the setting off the background and the contents are drawn");

        client.settings.transparentSidePanel = true;
        try {
            check(game.isSidePanelTransparent(), "the resizable layout draws the panel see-through");
            ui.beginFrame();
            drawResizableFrame(game);
            game.method134((byte) 7);
            BufferedImage transparent = present(ui);
            int seen = transparent.getRGB(background.x, background.y);
            check(seen != (0xff000000 | BACKGROUND) && seen != GAME_VIEW && brightness(seen) < brightness(GAME_VIEW)
                            && brightness(seen) > brightness(GAME_VIEW) / 2 && hueKept(seen, GAME_VIEW),
                    "the game view shows through a light tint where the background was: " + Integer.toHexString(seen));
            check(transparent.getRGB(drawn.x, drawn.y) == (0xff000000 | RECTANGLE)
                    && transparent.getRGB(rock.x, rock.y) == (0xff000000 | ROCK),
                    "what the contents draw and the frame beside them stay opaque");
            check(Arrays.stream(game.inventoryImage.pixels).anyMatch(pixel -> pixel == ResizableUi.TRANSPARENT_PIXEL),
                    "the background is marked rather than drawn");

            // while the map loads the game view under the panel is not drawn again, so frames must not stack the tint
            game.loadingStage = 1;
            ui.beginFrame();
            game.method134((byte) 7);
            BufferedImage loading = present(ui);
            ui.present(loading.createGraphics());
            check(loading.getRGB(background.x, background.y) == GAME_VIEW
                            && loading.getRGB(drawn.x, drawn.y) == (0xff000000 | RECTANGLE),
                    "while the map loads the background is left see-through, so presenting twice darkens nothing");
            game.loadingStage = 2;

            ClientLayout resizable = game.layout;
            game.layout = ClientLayout.create(false, 765, 503);
            check(!game.isSidePanelTransparent(), "the fixed layout keeps its background");
            game.layout = resizable;
        } finally {
            client.settings.transparentSidePanel = false;
        }
        ui.beginFrame();
        game.method134((byte) 7);
        check(Arrays.equals(pixels(present(ui)), pixels(opaque)), "turned off again it draws exactly as before");
    }

    /** The keyed copy gives marked pixels the asked colour, and draws every other pixel opaque. */
    private static void tintedKeyedPixels() {
        ClientLayout layout = ClientLayout.create(true, 1257, 681);
        ResizableUi ui = new ResizableUi(layout, 1257, 681);
        Rectangle area = layout.inventory;
        int[] pixels = new int[area.width * area.height];
        Arrays.fill(pixels, ResizableUi.TRANSPARENT_PIXEL);
        pixels[10 + 10 * area.width] = 0x123456;
        pixels[11 + 10 * area.width] = 0;
        int[] before = pixels.clone();
        ui.beginFrame();
        ui.drawKeyedPixels(pixels, area.width, area.height, area, ClientLayout.AREA_INVENTORY, ClientLayout.OPAQUE,
                client.SIDE_PANEL_TINT);
        BufferedImage image = new BufferedImage(1257, 681, BufferedImage.TYPE_INT_ARGB);
        Graphics2D graphics = image.createGraphics();
        ui.present(graphics);
        graphics.dispose();
        check(image.getRGB(area.x + 10, area.y + 10) == 0xff123456 && image.getRGB(area.x + 11, area.y + 10) == 0xff000000,
                "drawn pixels, black included, stay opaque");
        check(image.getRGB(area.x + 50, area.y + 50) >>> 24 == client.SIDE_PANEL_TINT >>> 24,
                "marked pixels take the tint's alpha: " + Integer.toHexString(image.getRGB(area.x + 50, area.y + 50)));
        check(Arrays.equals(before, pixels), "the keyed copy never changes the source pixels");
    }

    private static void settings(ClientConfigurationFixture fixture) throws Exception {
        ClientSettings defaults = ClientSettings.load();
        check(!defaults.transparentSidePanel && !defaults.sidePanelHotkeyCloses,
                "both settings are off when the file has none");
        defaults.transparentSidePanel = true;
        defaults.sidePanelHotkeyCloses = true;
        defaults.save();
        Properties saved = ClientConfigurationFixture.read(fixture.path());
        check("true".equals(saved.getProperty("transparentSidePanel"))
                && "true".equals(saved.getProperty("sidePanelHotkeyCloses")), "both are written to client.properties");
        ClientSettings loaded = ClientSettings.load();
        check(loaded.transparentSidePanel && loaded.sidePanelHotkeyCloses, "both are read back");
        defaults.transparentSidePanel = false;
        defaults.sidePanelHotkeyCloses = false;
        defaults.save();
    }

    /** The Interfaces page turns the transparent panel on and off, and the Keybinds page the closing keys. */
    private static void settingsRows(ClientConfigurationFixture fixture) throws Exception {
        client game = newClient(true);
        OptionsPanel panel = game.optionsPanel();
        OptionsRows.open(panel, "Interfaces");
        int transparent = OptionsRows.element(panel, "Transparent side panel", 0);
        check("Toggle @gre@Transparent side panel".equals(panel.option(transparent)),
                "the row is offered as Toggle Transparent side panel");
        check(panel.use(transparent, false) && client.settings.transparentSidePanel
                        && "true".equals(ClientConfigurationFixture.read(fixture.path()).getProperty("transparentSidePanel")),
                "the Interfaces page's row turns it on and saves it");
        check(panel.use(transparent, false) && !client.settings.transparentSidePanel, "a second click turns it off");

        OptionsRows.open(panel, "Keybinds");
        int keys = OptionsRows.element(panel, "Keys close side panel", 0);
        check(panel.use(keys, false) && client.settings.sidePanelHotkeyCloses
                        && "true".equals(ClientConfigurationFixture.read(fixture.path()).getProperty("sidePanelHotkeyCloses")),
                "the Keybinds page's row turns the closing keys on and saves it");
        check(panel.use(keys, false) && !client.settings.sidePanelHotkeyCloses, "a second click turns them off");
    }

    /** Clicks the centre of a tab's 377 stone, as the tab consumer reads a click. */
    private static void click(client game, int tab) {
        int[] centreX = {555, 584, 612, 647, 681, 709, 740, 557, 587, 614, 649, 683, 711, 741};
        game.aBoolean1181 = false;
        game.aBoolean950 = false;
        game.anInt28 = 1;
        game.anInt29 = centreX[tab] + game.layout.inventoryDx;
        game.anInt30 = (tab < 7 ? 185 : 484) + game.layout.inventoryDy;
        game.processMouseClickOnTabs21();
    }

    private static int panelAt(ResizableUi ui, Point logical) {
        Point screen = ui.toScreen(logical.x, logical.y, ClientLayout.AREA_INVENTORY);
        return ui.panelAt(screen.x, screen.y);
    }

    private static void press(client game, int key) {
        game.inputBuffer[game.anInt35] = key;
        game.anInt35 = game.anInt35 + 1 & 0x7f;
        game.updateChatbox();
    }

    /** Feeds one fixed size packet to the real packet reader. */
    private static void receive(client game, int opcode, byte... payload) throws Exception {
        check(SizeConstants.INCOMING_PACKET_LENGTHS[opcode] == payload.length, "packet " + opcode + " has a fixed size");
        byte[] packet = new byte[1 + payload.length];
        packet[0] = (byte) opcode;
        System.arraycopy(payload, 0, packet, 1, payload.length);
        MemorySocket connection = (MemorySocket) unsafe().allocateInstance(MemorySocket.class);
        connection.data = packet;
        game.connection = connection;
        game.opcode = -1;
        check(game.parseIncomingPacket() && game.opcode == -1, "packet " + opcode + " is read");
        game.connection = null;
    }

    /** A connection that serves bytes from memory. Allocated without its constructor, which would open a socket. */
    private static final class MemorySocket extends JagSocket {
        private byte[] data;
        private int position;

        private MemorySocket() throws java.io.IOException {
            super((byte) 0, null, null);
        }

        @Override
        public int available() {
            return data.length - position;
        }

        @Override
        public void getBytes(byte[] destination, int offset, int length) {
            System.arraycopy(data, position, destination, offset, length);
            position += length;
        }
    }

    /**
     * A logged in client in the resizable layout that can draw its side panel: a plain background sprite, an inventory
     * tab interface that draws one red rectangle, and frame pieces in one stone colour.
     */
    private static client drawingClient() throws Exception {
        client game = newClient(true);
        ClientLayout layout = game.layout;
        Field presentation = client.class.getDeclaredField("resizableUi");
        presentation.setAccessible(true);
        presentation.set(game, new ResizableUi(layout, 1257, 681));
        game.inventoryImage = new JagImageProducer(ClientLayout.INVENTORY_WIDTH, ClientLayout.INVENTORY_HEIGHT, null);
        game.gameViewportImage = new JagImageProducer(8, 8, null);
        byte[] indices = new byte[ClientLayout.INVENTORY_WIDTH * ClientLayout.INVENTORY_HEIGHT];
        Arrays.fill(indices, (byte) 1);
        game.aClass50_Sub1_Sub1_Sub3_1185 = new IndexedSprite(ClientLayout.INVENTORY_WIDTH, ClientLayout.INVENTORY_HEIGHT,
                0, 0, ClientLayout.INVENTORY_WIDTH, ClientLayout.INVENTORY_HEIGHT, indices, new int[] {0, BACKGROUND});
        game.walkableInterfaceId = -1;
        game.loadingStage = 2;

        JagInterface overlay = new JagInterface();
        overlay.id = OVERLAY;
        overlay.type = 0;
        overlay.width = ClientLayout.INVENTORY_WIDTH;
        overlay.height = ClientLayout.INVENTORY_HEIGHT;
        overlay.anIntArray258 = new int[] {RECTANGLE_WIDGET};
        overlay.anIntArray232 = new int[] {30};
        overlay.anIntArray276 = new int[] {30};
        JagInterface rectangle = new JagInterface();
        rectangle.id = RECTANGLE_WIDGET;
        rectangle.type = 3;
        rectangle.width = 20;
        rectangle.height = 20;
        rectangle.visible = true;
        rectangle.anInt240 = RECTANGLE;
        rectangle.anInt260 = RECTANGLE;
        JagInterface.interfaces[OVERLAY] = overlay;
        JagInterface.interfaces[RECTANGLE_WIDGET] = rectangle;
        game.anIntArray1081[game.tabId] = OVERLAY;

        // the sizes of the 377 pieces, of which the inventory block takes the part right of x 516
        setField(game, "uiSideRockLeft1", stone(37, 133));
        setField(game, "uiSideRockRight1", stone(22, 261));
        setField(game, "uiSideChatboxTop", stone(553, 19));
        setField(game, "uiSideChatboxRight", stone(57, 109));
        setField(game, "uiSideChatboxLeft", stone(17, 96));
        return game;
    }

    private static JagImageProducer stone(int width, int height) {
        JagImageProducer piece = new JagImageProducer(width, height, null);
        Arrays.fill(piece.pixels, ROCK);
        return piece;
    }

    private static void drawResizableFrame(client game) throws Exception {
        Method method = client.class.getDeclaredMethod("drawResizableFrame");
        method.setAccessible(true);
        method.invoke(game);
    }

    private static ResizableUi resizableUi(client game) throws Exception {
        Field field = client.class.getDeclaredField("resizableUi");
        field.setAccessible(true);
        return (ResizableUi) field.get(game);
    }

    /** Presents the panels over a plain game view. */
    private static BufferedImage present(ResizableUi ui) {
        BufferedImage image = new BufferedImage(1257, 681, BufferedImage.TYPE_INT_ARGB);
        Graphics2D graphics = image.createGraphics();
        graphics.setColor(new Color(GAME_VIEW, true));
        graphics.fillRect(0, 0, image.getWidth(), image.getHeight());
        ui.present(graphics);
        graphics.dispose();
        return image;
    }

    private static int[] pixels(BufferedImage image) {
        return image.getRGB(0, 0, image.getWidth(), image.getHeight(), null, 0, image.getWidth());
    }

    private static int brightness(int argb) {
        return (argb >> 16 & 0xff) + (argb >> 8 & 0xff) + (argb & 0xff);
    }

    /** True if a darkened colour keeps the order of the original's channels, so it is the same colour, only darker. */
    private static boolean hueKept(int darkened, int original) {
        int r = darkened >> 16 & 0xff, g = darkened >> 8 & 0xff, b = darkened & 0xff;
        int or = original >> 16 & 0xff, og = original >> 8 & 0xff, ob = original & 0xff;
        return Integer.signum(r - g) == Integer.signum(or - og) && Integer.signum(g - b) == Integer.signum(og - ob);
    }

    /**
     * A logged in client without a window: every tab holds an interface but the empty tab 7, the inventory is open, and
     * nothing else is. See the pitfall about keys pushed into a test client for the fields an allocated client needs.
     */
    private static client newClient(boolean resizable) throws Exception {
        if (JagInterface.interfaces == null || JagInterface.interfaces.length < 20000)
            JagInterface.interfaces = new JagInterface[20000];
        client game = (client) unsafe().allocateInstance(client.class);
        game.layout = ClientLayout.create(resizable, resizable ? 1257 : 765, resizable ? 681 : 503);
        setField(game, "modernSprites", new ModernSprites());
        game.inputBuffer = new int[128];
        game.keyCodeHeld = new boolean[256];
        game.outBuffer = new JagBuffer(new byte[5000]);
        game.outBuffer.random = new IsaacRandom(new int[4]) {
            @Override
            public int nextInt() {
                return 0;
            }
        };
        game.buffer = new JagBuffer(new byte[5000]);
        game.keyStatus = new int[128];
        game.anInt921 = 8;
        game.anInt1178 = 300;
        game.anInt1169 = game.anInt1089 = game.anInt988 = game.anInt1053 = -1;
        game.openInterfaceID = game.anInt1231 = game.anInt1191 = game.anInt1213 = -1;
        game.anIntArray1081 = new int[15];
        for (int tab = 0; tab < 14; tab++)
            game.anIntArray1081[tab] = tab == 7 ? -1 : 100 + tab;
        game.anIntArray1081[14] = -1;
        game.tabId = 3;
        game.chatInput = "";
        game.chatboxInput = "";
        game.userInputString = "";
        game.aString839 = "";
        setField(game, "lastCommand", "");
        game.isLoggedIn = true;
        ResizableSidebar.hideContent(false);
        return game;
    }

    private static Object getField(client game, String name) throws Exception {
        Field field = client.class.getDeclaredField(name);
        field.setAccessible(true);
        return field.get(game);
    }

    private static void setField(client game, String name, Object value) throws Exception {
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
