import luna.ClientConfigurationFixture;

import java.awt.AlphaComposite;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.geom.AffineTransform;
import java.awt.image.BufferedImage;
import java.util.Arrays;

/**
 * Checks native panel sizes, exact artwork preservation, corner masks and input alignment headlessly.
 *
 * @author lare96
 */
public final class ResizableUiTest {

    public static void main(String[] args) throws Exception {
        try (ClientConfigurationFixture ignored = ClientConfigurationFixture.install()) {
            panelGeometry();
            inputMapping();
            inputOwnership();
            chatClickThroughOwnership();
            collapsedChat();
            shadowBlur();
            chatboxShadow();
            renderedInputAlignment();
            nativeArtworkAndCorners();
            stagingRgbAndReuse();
            componentTranslationAndAlpha();
            frameClearingAndGraphicsIsolation();
            System.out.println("ResizableUiTest passed");
        }
    }

    private static void panelGeometry() {
        int[][] sizes = {{765, 503}, {900, 600}, {1290, 806}, {1366, 768}, {1920, 503}, {765, 1080}};
        for (int[] size : sizes) {
            ClientLayout layout = ClientLayout.create(true, size[0], size[1]);
            ResizableUi ui = new ResizableUi(layout, size[0], size[1]);
            Rectangle window = new Rectangle(0, 0, size[0], size[1]);
            check(window.contains(ui.inventoryBounds) && window.contains(ui.chatboxBounds)
                    && window.contains(ui.minimapBounds), "all panels fit " + size[0] + "x" + size[1]);
            check(ui.inventoryBounds.x + ui.inventoryBounds.width == size[0]
                    && ui.inventoryBounds.y + ui.inventoryBounds.height == size[1], "inventory remains bottom-right");
            check(ui.chatboxBounds.x == 0 && ui.chatboxBounds.y + ui.chatboxBounds.height == size[1],
                    "chat remains bottom-left");
            check(ui.minimapBounds.x + ui.minimapBounds.width == size[0] && ui.minimapBounds.y == 0,
                    "minimap remains top-right");
            check(!ui.inventoryBounds.intersects(ui.chatboxBounds) && !ui.inventoryBounds.intersects(ui.minimapBounds),
                    "native panels do not overlap");
            check(ui.inventoryBounds.equals(layout.inventoryBlock)
                            && ui.chatboxBounds.equals(layout.chatboxBlock)
                            && ui.minimapBounds.equals(layout.minimap),
                    "every panel keeps its original dimensions and position at every window size");
            check(ui.privateChatY() == ui.chatboxBounds.y - 28, "private chat clears displayed panel");
        }
        ResizableUi full = new ResizableUi(ClientLayout.create(true, 1366, 768), 1366, 768);
        check(full.inventoryBounds.width == 249 && full.chatboxBounds.width == 516
                        && full.minimapBounds.width == 172 && full.minimapBounds.height == 156,
                "normal resized windows retain every original panel size");
        ResizableUi minimum = new ResizableUi(ClientLayout.create(true, 765, 503), 765, 503);
        check(minimum.inventoryBounds.equals(new Rectangle(516, 160, 249, 343))
                && minimum.chatboxBounds.equals(new Rectangle(0, 338, 516, 165)), "minimum size retains native panel geometry");
    }

    private static void inputMapping() {
        for (int[] size : new int[][] {{765, 503}, {800, 600}, {900, 600}, {901, 601}, {1290, 806}, {1366, 768}}) {
            ClientLayout layout = ClientLayout.create(true, size[0], size[1]);
            ResizableUi ui = new ResizableUi(layout, size[0], size[1]);
            int[] codes = {ClientLayout.AREA_INVENTORY, ClientLayout.AREA_CHATBOX, ResizableUi.MINIMAP};
            Rectangle[] sources = {layout.inventoryBlock, layout.chatboxBlock, layout.minimap};
            Rectangle[] destinations = {ui.inventoryBounds, ui.chatboxBounds, ui.minimapBounds};
            for (int i = 0; i < codes.length; i++) {
                Rectangle source = sources[i];
                for (int x = -40; x <= source.width + 40; x += 7) {
                    for (int y = -40; y <= source.height + 40; y += 11) {
                        Point original = new Point(source.x + x, source.y + y);
                        Point displayed = ui.toScreen(original.x, original.y, codes[i]);
                        check(ui.toLogical(displayed.x, displayed.y, codes[i]).equals(original),
                                "native points round-trip even when dragging beyond panel bounds");
                    }
                }
                Rectangle destination = destinations[i];
                int previous = Integer.MIN_VALUE;
                for (int x = destination.x - 60; x < destination.x + destination.width + 60; x++) {
                    int mapped = ui.toLogical(x, destination.y + destination.height / 2, codes[i]).x;
                    check(mapped >= previous, "drag mapping stays monotonic across both panel edges");
                    previous = mapped;
                }
                check(ui.panelAt(destination.x + destination.width / 2, destination.y + destination.height / 2) == codes[i],
                        "displayed panel reserves its hit region");
                check(ui.toLogical(destination.x, destination.y, codes[i]).equals(source.getLocation()),
                        "display origin maps to native origin");
            }
            check(ui.panelAt(100, 100) == ResizableUi.NONE, "world input remains unscaled");
            check(ui.toLogical(100, 100, ResizableUi.NONE).equals(new Point(100, 100)), "world input is identity");
            check(ui.toLogical(100, 100, ClientLayout.AREA_VIEWPORT).equals(new Point(100, 100)),
                    "viewport context-menu coordinates are identity");
        }
    }

    private static void nativeArtworkAndCorners() {
        ClientLayout layout = ClientLayout.create(true, 765, 503);
        ResizableUi ui = new ResizableUi(layout, 765, 503);
        int[] art = new int[249 * 343];
        Arrays.fill(art, 0x735638);
        for (int y = 40; y < 70; y++) {
            for (int x = 30; x < 60; x++) art[y * 249 + x] = ((x * 173) << 8 ^ y * 79) & 0xffffff;
        }
        int[] original = art.clone();
        ui.beginFrame();
        ui.drawPixels(art, 249, 343, layout.inventoryBlock, ClientLayout.AREA_INVENTORY, ClientLayout.OPAQUE);
        BufferedImage rendered = render(ui, 765, 503);
        for (int y = 40; y < 70; y++) {
            for (int x = 30; x < 60; x++) {
                check(rendered.getRGB(ui.inventoryBounds.x + x, ui.inventoryBounds.y + y) == (0xff000000 | art[y * 249 + x]),
                        "original opaque artwork pixels retain their exact colours");
            }
        }
        check(Arrays.equals(art, original), "masking never mutates the source art");
        check(rendered.getRGB(ui.inventoryBounds.x, ui.inventoryBounds.y) == 0,
                "outer corner is transparent instead of a square backing");
        check(rendered.getRGB(ui.inventoryBounds.x + 30, ui.inventoryBounds.y + 30) == 0xff735638,
                "the native sidebar contour preserves the interior stone texture");
        Graphics2D map = ui.graphicsFor(ResizableUi.MINIMAP, ClientLayout.OPAQUE);
        map.setColor(new Color(0xabcdef));
        map.fillRect(layout.minimap.x, layout.minimap.y, 172, 156);
        map.dispose();
        BufferedImage withMap = render(ui, 765, 503);
        for (Point corner : new Point[] {new Point(0, 0), new Point(171, 0),
                new Point(0, 155), new Point(171, 155)}) {
            check(withMap.getRGB(ui.minimapBounds.x + corner.x, corner.y) == 0,
                    "all minimap surround corners are rounded instead of square");
        }
        for (int y = 3; y < 31; y++) {
            for (int x = 3; x < 31; x++) {
                int dx = x - 17, dy = y - 17;
                if (dx * dx + dy * dy <= 13 * 13) {
                    check(withMap.getRGB(ui.minimapBounds.x + x, y) == 0xffabcdef,
                            "the compass border preserves interior artwork pixels");
                }
            }
        }
        check(withMap.getRGB(ui.minimapBounds.x + 90, 75) == 0xffabcdef,
                "the minimap interior remains unchanged at native size");
    }

    private static void renderedInputAlignment() {
        for (int[] size : new int[][] {{765, 503}, {800, 600}, {900, 600}, {901, 601}, {1290, 806}, {1366, 768}}) {
            ClientLayout layout = ClientLayout.create(true, size[0], size[1]);
            ResizableUi ui = new ResizableUi(layout, size[0], size[1]);
            int[] codes = {ClientLayout.AREA_INVENTORY, ClientLayout.AREA_CHATBOX, ResizableUi.MINIMAP};
            Rectangle[] sources = {layout.inventoryBlock, layout.chatboxBlock, layout.minimap};
            Rectangle[] destinations = {ui.inventoryBounds, ui.chatboxBounds, ui.minimapBounds};
            for (int panel = 0; panel < codes.length; panel++) {
                Rectangle source = sources[panel];
                int[] pixels = new int[source.width * source.height];
                for (int i = 0; i < pixels.length; i++) pixels[i] = 0x100000 | i + 1;
                ui.drawPixels(pixels, source.width, source.height, source, codes[panel], ClientLayout.OPAQUE);
                BufferedImage image = render(ui, size[0], size[1]);
                Rectangle shown = destinations[panel];
                int opaqueSamples = 0;
                for (int y = shown.y + 30; y < shown.y + shown.height - 30; y++) {
                    for (int x = shown.x + 30; x < shown.x + shown.width - 30; x++) {
                        Point nativePoint = ui.toLogical(x, y, codes[panel]);
                        int localX = nativePoint.x - source.x;
                        int localY = nativePoint.y - source.y;
                        if (codes[panel] == ClientLayout.AREA_INVENTORY && ResizableSidebar.enabled()
                                && !ResizableSidebar.contains(localX, localY)) {
                            check(image.getRGB(x, y) == 0, "sidebar contour remains transparent outside its artwork");
                            continue;
                        }
                        if (codes[panel] == ResizableUi.MINIMAP) {
                            int dx = localX - 98, dy = localY - 80;
                            // The decorative circular border is painted over the source pixels.
                            if (dx * dx + dy * dy > 68 * 68) {
                                int compassX = localX - 17, compassY = localY - 17;
                                if (dx * dx + dy * dy > 78 * 78 && compassX * compassX + compassY * compassY > 22 * 22) {
                                    check(image.getRGB(x, y) == 0, "minimap remains transparent outside its two circles");
                                }
                                continue;
                            }
                        }
                        opaqueSamples++;
                        int original = pixels[localY * source.width + localX];
                        check(image.getRGB(x, y) == (0xff000000 | original),
                                "input selects the source pixel actually displayed at " + x + "," + y
                                        + " in " + size[0] + "x" + size[1] + ", panel " + codes[panel]
                                        + ", actual " + Integer.toHexString(image.getRGB(x, y))
                                        + ", expected " + Integer.toHexString(0xff000000 | original));
                    }
                }
                check(opaqueSamples > 0, "each panel has visible pixels to verify");
            }
        }
    }

    private static void inputOwnership() {
        ClientLayout layout = ClientLayout.create(true, 1366, 768);
        ResizableUi ui = new ResizableUi(layout, 1366, 768);
        int inventory = ClientLayout.AREA_INVENTORY;
        int chat = ClientLayout.AREA_CHATBOX;
        int world = ClientLayout.AREA_VIEWPORT;
        Point overChat = new Point(ui.chatboxBounds.x + 100, ui.chatboxBounds.y + 50);
        check(ui.panelAt(overChat.x, overChat.y) == chat, "drag crosses into a different displayed panel");
        check(ui.mapInput(overChat.x, overChat.y, inventory, false, world)
                        .equals(ui.toLogical(overChat.x, overChat.y, inventory)),
                "inventory drag retains its original coordinate space over chat");
        check(ui.mapInput(overChat.x, overChat.y, inventory, false, world).equals(overChat),
                "native-sized panels keep screen pixels identical to input pixels during a drag");
        check(ui.mapInput(overChat.x, overChat.y, inventory, true, chat)
                        .equals(ui.toLogical(overChat.x, overChat.y, inventory)),
                "drag ownership takes priority over an active menu");
        for (int area : new int[] {inventory, chat}) {
            Rectangle source = area == inventory ? layout.inventoryBlock : layout.chatboxBlock;
            Point outsideLogical = new Point(source.x - 60, source.y - 40);
            Point outsideScreen = ui.toScreen(outsideLogical.x, outsideLogical.y, area);
            check(ui.panelAt(outsideScreen.x, outsideScreen.y) != area, "menu pointer moves outside its owning panel");
            check(ui.mapInput(outsideScreen.x, outsideScreen.y, ResizableUi.NONE, true, area).equals(outsideLogical),
                    "panel menus retain their inverse transform outside panel bounds");
        }
        Point overInventory = new Point(ui.inventoryBounds.x + 100, ui.inventoryBounds.y + 100);
        check(ui.mapInput(overInventory.x, overInventory.y, ResizableUi.NONE, true, world).equals(overInventory),
                "world menu remains in viewport coordinates when the pointer crosses a panel");
        check(ui.mapInput(overInventory.x, overInventory.y, world, false, world).equals(overInventory),
                "world drag remains in viewport coordinates over a panel");
        Point logicalMap = new Point(layout.minimap.x + 70, layout.minimap.y + 60);
        Point displayedMap = ui.toScreen(logicalMap.x, logicalMap.y, ResizableUi.MINIMAP);
        check(ui.mapInput(displayedMap.x, displayedMap.y, ResizableUi.NONE, false, world).equals(logicalMap),
                "ordinary minimap input uses the minimap inverse transform");
        check(ui.mapInput(-1, -1, inventory, true, chat).equals(new Point(-1, -1)),
                "mouse-exit sentinel remains intact during a drag or menu");
    }

    private static void stagingRgbAndReuse() {
        ClientLayout layout = ClientLayout.create(true, 900, 600);
        ResizableUi ui = new ResizableUi(layout, 900, 600);
        int[] first = {0x00123456, 0xff123456, 0x7f123456, 0x80000000};
        int[] second = {0xffabcdef, 0x00abcdef, 0x17abcdef, 0xffffffff};
        Rectangle firstArea = new Rectangle(layout.inventoryBlock.x + 60, layout.inventoryBlock.y + 60, 2, 2);
        Rectangle secondArea = new Rectangle(firstArea.x + 10, firstArea.y, 2, 2);
        ui.drawPixels(first, 2, 2, firstArea, ClientLayout.AREA_INVENTORY, ClientLayout.OPAQUE);
        ui.drawPixels(second, 2, 2, secondArea, ClientLayout.AREA_INVENTORY, ClientLayout.OPAQUE);
        BufferedImage image = render(ui, 900, 600);
        for (int index = 0; index < first.length; index++) {
            int x = index % 2;
            int y = index / 2;
            check(image.getRGB(firstArea.x + x, firstArea.y + y) == (0xff000000 | first[index]),
                    "RGB staging ignores source alpha and retains an earlier component when its dimensions are reused");
            check(image.getRGB(secondArea.x + x, secondArea.y + y) == (0xff000000 | second[index]),
                    "RGB staging updates reused dimensions with the latest native pixels");
        }
    }

    private static void componentTranslationAndAlpha() {
        ClientLayout layout = ClientLayout.create(true, 1366, 768);
        ResizableUi ui = new ResizableUi(layout, 1366, 768);
        ui.beginFrame();
        Graphics2D graphics = ui.graphicsFor(ClientLayout.AREA_INVENTORY, ClientLayout.OPAQUE);
        graphics.setColor(new Color(0xe6c13b));
        graphics.fillRect(layout.inventoryBlock.x + 80, layout.inventoryBlock.y + 60, 10, 10);
        graphics.dispose();
        Point glyph = ui.toScreen(layout.inventoryBlock.x + 84, layout.inventoryBlock.y + 64, ClientLayout.AREA_INVENTORY);
        BufferedImage image = render(ui, 1366, 768);
        check(image.getRGB(glyph.x, glyph.y) == 0xffe6c13b, "global drawing coordinates retain the native panel position");
        int[] checker = new int[16 * 16];
        for (int y = 0; y < 16; y++) {
            for (int x = 0; x < 16; x++) checker[y * 16 + x] = (x + y) % 2 == 0 ? 0xff00ff : 0x00ffff;
        }
        Rectangle checkerArea = new Rectangle(layout.inventoryBlock.x + 100, layout.inventoryBlock.y + 80, 16, 16);
        ui.drawPixels(checker, 16, 16, checkerArea, ClientLayout.AREA_INVENTORY, ClientLayout.OPAQUE);
        image = render(ui, 1366, 768);
        Point checkerStart = ui.toScreen(checkerArea.x + 1, checkerArea.y + 1, ClientLayout.AREA_INVENTORY);
        Point checkerEnd = ui.toScreen(checkerArea.x + 15, checkerArea.y + 15, ClientLayout.AREA_INVENTORY);
        for (int y = checkerStart.y; y < checkerEnd.y; y++) {
            for (int x = checkerStart.x; x < checkerEnd.x; x++) {
                int colour = image.getRGB(x, y);
                check(colour == 0xffff00ff || colour == 0xff00ffff,
                        "native presentation preserves the original sprite palette without blending adjacent pixels");
            }
        }
        int[] pixels = new int[8 * 8];
        Arrays.fill(pixels, 0x204060);
        Rectangle area = new Rectangle(layout.chatboxBlock.x + 60, layout.chatboxBlock.y + 40, 8, 8);
        ui.drawPixels(pixels, 8, 8, area, ClientLayout.AREA_CHATBOX, 128);
        Point sample = ui.toScreen(area.x + 3, area.y + 3, ClientLayout.AREA_CHATBOX);
        image = render(ui, 1366, 768);
        check((image.getRGB(sample.x, sample.y) >>> 24) == 128, "panel opacity is applied once during native composition");
    }

    private static void frameClearingAndGraphicsIsolation() {
        ClientLayout layout = ClientLayout.create(true, 900, 600);
        ResizableUi ui = new ResizableUi(layout, 900, 600);
        Graphics2D panel = ui.graphicsFor(ClientLayout.AREA_INVENTORY, ClientLayout.OPAQUE);
        panel.setColor(Color.RED);
        panel.fillRect(layout.inventoryBlock.x, layout.inventoryBlock.y, 249, 343);
        panel.dispose();
        ui.beginFrame();
        BufferedImage image = render(ui, 900, 600);
        check(image.getRGB(ui.inventoryBounds.x + 50, ui.inventoryBounds.y + 50) == 0,
                "starting a frame clears stale panel contents");
        Graphics2D target = image.createGraphics();
        target.translate(3, 4);
        target.setComposite(AlphaComposite.Src);
        target.setClip(0, 0, 40, 50);
        AffineTransform transform = target.getTransform();
        Rectangle clip = target.getClipBounds();
        ui.present(target);
        check(target.getTransform().equals(transform) && target.getClipBounds().equals(clip)
                && target.getComposite().equals(AlphaComposite.Src), "presentation restores the caller's graphics state");
        target.dispose();
    }

    /**
     * With click through, the chat messages and the frame above and left of them belong to the game view, while the
     * scrollbar, the input line, the chat buttons and the chatbox corner stay with the chatbox, at every UI scale.
     */
    private static void chatClickThroughOwnership() {
        for (int shift : new int[] {0, 6}) {
            ClientLayout layout = ClientLayout.create(true, 1257, 681, false).withChatShift(shift);
            Rectangle chat = layout.chatbox;
            Point[] through = {new Point(chat.x + 100, chat.y + 30), new Point(chat.x + 1, chat.y + 1),
                    new Point(chat.x + 460, chat.y + 76), new Point(5, layout.chatboxBlock.y + 2),
                    new Point(chat.x + 200, layout.chatboxBlock.y + 10)};
            Point[] kept = {new Point(chat.x + 470, chat.y + 30), new Point(chat.x + 100, chat.y + 85),
                    new Point(chat.x + 100, layout.chatButtons.y + 20), new Point(506, layout.chatboxBlock.y + 40),
                    new Point(chat.x + 463, chat.y + 10), new Point(chat.x + 100, chat.y + 77)};
            for (Point point : through) {
                check(layout.isOverPanel(point.x, point.y) && !layout.isInViewport(point.x, point.y),
                        "without click through the chat messages belong to the chatbox: " + point);
                check(!layout.isOverPanel(point.x, point.y, true) && layout.isInViewport(point.x, point.y, true)
                        && layout.isInChatMessages(point.x, point.y),
                        "with click through the chat messages belong to the game view: " + point + " shift " + shift);
            }
            for (Point point : kept) {
                check(layout.isOverPanel(point.x, point.y, true) && !layout.isInViewport(point.x, point.y, true),
                        "the scrollbar, input line, buttons and corner keep their clicks: " + point + " shift " + shift);
            }
            for (int scale : new int[] {100, 125, 150}) {
                GameCanvasSize canvas = GameCanvasSize.fit(1257, 681, scale);
                ClientLayout scaled = ClientLayout.create(true, canvas.renderWidth(), canvas.renderHeight(), false)
                        .withChatShift(shift);
                ResizableUi ui = new ResizableUi(scaled, canvas);
                Point text = ui.toScreen(scaled.chatbox.x + 100, scaled.chatbox.y + 30, ClientLayout.AREA_CHATBOX);
                Point input = ui.toScreen(scaled.chatbox.x + 100, scaled.chatbox.y + 85, ClientLayout.AREA_CHATBOX);
                check(ui.panelAt(text.x, text.y) == ClientLayout.AREA_CHATBOX
                        && ui.panelAt(text.x, text.y, false) == ClientLayout.AREA_CHATBOX,
                        "the displayed chat messages are the chatbox's without click through at " + scale);
                check(ui.panelAt(text.x, text.y, true) == ResizableUi.NONE,
                        "the displayed chat messages are the game view's with click through at " + scale);
                check(ui.panelAt(input.x, input.y, true) == ClientLayout.AREA_CHATBOX,
                        "the displayed input line stays the chatbox's at " + scale);
            }
        }
        ClientLayout fixed = ClientLayout.create(false, 765, 503);
        check(!fixed.isInChatMessages(fixed.chatbox.x + 100, fixed.chatbox.y + 30)
                && !fixed.isInViewport(fixed.chatbox.x + 100, fixed.chatbox.y + 30, true),
                "the fixed layout has no click through");
    }

    /**
     * A collapsed chat leaves only the stone strip under the chat buttons at the bottom left, for both arts and at every
     * UI scale: the game view, the modal area and the status row take the rest, the chatbox stops counting as under the
     * mouse, and the fixed layout ignores it.
     */
    private static void collapsedChat() throws Exception {
        java.lang.reflect.Field parchment = client.class.getDeclaredField("CHAT_BUTTONS_PARCHMENT_ROWS");
        parchment.setAccessible(true);
        ClientLayout fixed = ClientLayout.create(false, 765, 503);
        check(ClientLayout.CHAT_STRIP_Y - fixed.chatButtons.y == parchment.getInt(null),
                "the 377 strip starts below the parchment rows of the chat buttons");
        check(ClientLayout.MODERN_CHAT_STRIP_Y - fixed.chatButtons.y - ModernSprites.CHAT_SHIFT
                == ModernSprites.CHAT_BUTTONS_BACKGROUND_ROWS, "the newer strip starts below the newer chat background");
        for (int shift : new int[] {0, ModernSprites.CHAT_SHIFT}) {
            int stripHeight = ClientLayout.FIXED_HEIGHT - (shift == 0 ? ClientLayout.CHAT_STRIP_Y : ClientLayout.MODERN_CHAT_STRIP_Y);
            for (int[] size : new int[][] {{765, 503}, {1257, 681}, {1366, 768}}) {
                ClientLayout open = ClientLayout.create(true, size[0], size[1], false, shift);
                ClientLayout hidden = ClientLayout.create(true, size[0], size[1], false, shift, true);
                String where = size[0] + "x" + size[1] + " shift " + shift;
                check(!open.chatCollapsed && hidden.chatCollapsed, "only the asked layout hides the chat " + where);
                check(hidden.chatboxBlock.equals(new Rectangle(0, size[1] - stripHeight, 516, stripHeight))
                                && hidden.chatboxBlock.equals(hidden.chatStrip) && open.chatStrip.equals(hidden.chatStrip),
                        "the hidden chat keeps only the strip at the bottom left " + where + ": " + hidden.chatboxBlock);
                check(hidden.chatbox.equals(open.chatbox) && hidden.chatButtons.equals(open.chatButtons),
                        "the chat keeps its place for when it comes back " + where);
                check(hidden.usableGameArea.height == hidden.chatStrip.y
                                && hidden.usableGameArea.height > open.usableGameArea.height
                                && hidden.statusHud.y - open.statusHud.y == hidden.chatboxBlock.y - open.chatboxBlock.y,
                        "the modal area and the status row move down with the chat " + where);
                Point text = new Point(open.chatbox.x + 100, open.chatbox.y + 30);
                Point input = new Point(open.chatbox.x + 100, open.chatbox.y + 85);
                Point scrollbar = new Point(open.chatbox.x + 470, open.chatbox.y + 30);
                Point top = new Point(5, open.chatboxBlock.y + 2);
                for (Point point : new Point[] {text, input, scrollbar, top}) {
                    check(open.isOverPanel(point.x, point.y) && !open.isInViewport(point.x, point.y),
                            "the shown chat takes its clicks " + where + " at " + point);
                    check(!hidden.isOverPanel(point.x, point.y) && hidden.isInViewport(point.x, point.y)
                                    && hidden.isInViewport(point.x, point.y, true) && !hidden.isInChatbox(point.x, point.y)
                                    && !hidden.isInChatMessages(point.x, point.y),
                            "the hidden chat leaves its place to the game view " + where + " at " + point);
                }
                check(open.isInChatbox(text.x, text.y), "the shown chat is under the mouse " + where);
                Point button = new Point(55, hidden.chatStrip.y + hidden.chatStrip.height / 2);
                Point corner = new Point(506, hidden.chatStrip.y + hidden.chatStrip.height - 2);
                for (Point point : new Point[] {button, corner}) {
                    check(hidden.isOverPanel(point.x, point.y) && !hidden.isInViewport(point.x, point.y)
                                    && hidden.isOverChatStrip(point.x, point.y) && open.isOverChatStrip(point.x, point.y),
                            "the strip keeps its clicks " + where + " at " + point);
                }
                check(!hidden.isOverChatStrip(button.x, hidden.chatStrip.y - 1)
                                && !hidden.isOverChatStrip(516, button.y), "the strip ends at its edges " + where);
                check(hidden.withChatShift(shift + 1).chatCollapsed, "moving the chat keeps it hidden " + where);
                for (int scale : new int[] {100, 125, 150}) {
                    GameCanvasSize canvas = GameCanvasSize.fit(size[0], size[1], scale);
                    ClientLayout scaled = ClientLayout.create(true, canvas.renderWidth(), canvas.renderHeight(), false,
                            shift, true);
                    ResizableUi ui = new ResizableUi(scaled, canvas);
                    check(ui.chatboxBounds.x == 0 && ui.chatboxBounds.y + ui.chatboxBounds.height == canvas.displayHeight(),
                            "the hidden chat's strip stays in the bottom left corner " + where + " at " + scale);
                    Point shownText = ui.toScreen(scaled.chatbox.x + 100, scaled.chatbox.y + 30, ClientLayout.AREA_CHATBOX);
                    Point strip = ui.toScreen(55, scaled.chatStrip.y + scaled.chatStrip.height / 2, ClientLayout.AREA_CHATBOX);
                    check(ui.panelAt(shownText.x, shownText.y) == ResizableUi.NONE,
                            "the game view takes the hidden chat's place " + where + " at " + scale);
                    check(ui.panelAt(strip.x, strip.y) == ClientLayout.AREA_CHATBOX,
                            "the strip is the chatbox panel " + where + " at " + scale);
                }
            }
        }
        ClientLayout fixedHidden = ClientLayout.create(false, 765, 503, false, 0, true);
        check(!fixedHidden.chatCollapsed && fixedHidden.chatboxBlock.equals(fixed.chatboxBlock)
                        && fixedHidden.isInChatbox(fixed.chatbox.x + 100, fixed.chatbox.y + 30)
                        && !fixedHidden.isOverChatStrip(55, 480),
                "the fixed layout ignores the hidden chat");
    }

    /** The blur keeps the inside dark, halves at the edge and fades to nothing within the spread. */
    private static void shadowBlur() {
        int width = 40, height = 30, spread = 9;
        int[] mask = new int[width * height];
        Arrays.fill(mask, 255);
        int[] shadow = ResizableUi.shadowAlpha(mask, width, height, spread);
        int paddedWidth = width + 2 * spread;
        check(shadow.length == paddedWidth * (height + 2 * spread), "the shadow is padded by the spread");
        int row = (spread + height / 2) * paddedWidth;
        check(shadow[row + spread + width / 2] == 255, "the middle of the mask stays fully dark");
        int previous = 256;
        for (int x = spread + width - 4; x < paddedWidth; x++) {
            check(shadow[row + x] <= previous, "the shadow fades outwards from the right edge");
            previous = shadow[row + x];
        }
        int edge = shadow[row + spread + width];
        check(edge > 64 && edge < 192, "about half the shadow shows just past the edge: " + edge);
        check(shadow[row + spread + width + spread / 2] > 0, "the shadow reaches past the edge");
        check(shadow[row + paddedWidth - 1] == 0 && shadow[paddedWidth / 2] == 0, "the shadow ends inside the padding");
    }

    /**
     * The chatbox shadow darkens the game view just outside the chatbox's top edge, right edge and rounded corner at
     * every UI scale, only when asked for, keeps the chatbox itself unchanged, and is only made again when the chatbox's
     * shape changes.
     */
    private static void chatboxShadow() throws Exception {
        int background = 0xff4f7a2c;
        for (int scale : new int[] {100, 125, 150}) {
            GameCanvasSize canvas = GameCanvasSize.fit(1257, 681, scale);
            ClientLayout layout = ClientLayout.create(true, canvas.renderWidth(), canvas.renderHeight(), false);
            ResizableUi ui = new ResizableUi(layout, canvas);
            fillChatbox(ui, layout, 0x5d5447);
            Rectangle chat = ui.chatboxBounds;
            Point top = new Point(chat.x + chat.width / 2, chat.y - 2);
            Point right = new Point(chat.x + chat.width + 1, chat.y + chat.height / 2);
            // about three pixels outside the rounded top right corner, along its diagonal, past its smoothed edge
            double radius = 20 * chat.width / (double) layout.chatboxBlock.width;
            int offset = (int) Math.round(radius - Math.sqrt(0.5) * (radius + 3));
            Point corner = new Point(chat.x + chat.width - 1 - offset, chat.y + offset);
            Point inside = new Point(chat.x + chat.width / 2, chat.y + chat.height / 2);
            Point far = new Point(chat.x + chat.width + 30, chat.y - 30);
            BufferedImage plain = shadowFrame(ui, background, false, 1);
            BufferedImage shaded = shadowFrame(ui, background, true, 1);
            for (Point point : new Point[] {top, right, corner}) {
                check(plain.getRGB(point.x, point.y) == background, "no shadow unless asked for at " + point
                        + ", scale " + scale);
                check(brightness(shaded.getRGB(point.x, point.y)) < brightness(background) - 15,
                        "the shadow darkens the game view outside the chatbox at " + point + ", scale " + scale);
            }
            check(shaded.getRGB(inside.x, inside.y) == plain.getRGB(inside.x, inside.y),
                    "the chatbox draws over its own shadow at " + scale);
            check(shaded.getRGB(far.x, far.y) == background, "the shadow stays near the chatbox at " + scale);
            check(Arrays.equals(pixels(shaded), pixels(shadowFrame(ui, background, true, 1))),
                    "the shadow is the same on every repainted frame at " + scale);
            BufferedImage twice = shadowFrame(ui, background, true, 2);
            check(brightness(twice.getRGB(top.x, top.y)) < brightness(shaded.getRGB(top.x, top.y)),
                    "the shadow darkens pixels it already darkened, so it is only drawn over a repainted game view");
        }

        ClientLayout layout = ClientLayout.create(true, 1257, 681, false);
        ResizableUi ui = new ResizableUi(layout, 1257, 681);
        fillChatbox(ui, layout, 0x5d5447);
        shadowFrame(ui, background, true, 1);
        Object shape = shadowShape(ui);
        fillChatbox(ui, layout, 0x123456);
        shadowFrame(ui, background, true, 1);
        check(shadowShape(ui) == shape, "new chatbox colours keep the shadow");
        ui.beginFrame();
        Graphics2D graphics = ui.graphicsFor(ClientLayout.AREA_CHATBOX, ClientLayout.OPAQUE);
        graphics.setColor(Color.RED);
        graphics.fillRect(layout.chatboxBlock.x, layout.chatboxBlock.y + 40, layout.chatboxBlock.width, 40);
        graphics.dispose();
        BufferedImage strip = shadowFrame(ui, background, true, 1);
        check(shadowShape(ui) != shape, "a new chatbox shape makes the shadow again");
        check(brightness(strip.getRGB(ui.chatboxBounds.x + 100, ui.chatboxBounds.y + 38)) < brightness(background) - 20
                && strip.getRGB(ui.chatboxBounds.x + 100, ui.chatboxBounds.y + 10) == background,
                "the new shadow follows the new shape");
    }

    private static void fillChatbox(ResizableUi ui, ClientLayout layout, int colour) {
        ui.beginFrame();
        Graphics2D graphics = ui.graphicsFor(ClientLayout.AREA_CHATBOX, ClientLayout.OPAQUE);
        graphics.setColor(new Color(colour));
        graphics.fillRect(layout.chatboxBlock.x, layout.chatboxBlock.y, layout.chatboxBlock.width,
                layout.chatboxBlock.height);
        graphics.dispose();
    }

    /** Presents the panels over a plain game view, the given number of times without drawing the game view again. */
    private static BufferedImage shadowFrame(ResizableUi ui, int background, boolean shadow, int times) {
        BufferedImage image = new BufferedImage(1257, 681, BufferedImage.TYPE_INT_ARGB);
        Graphics2D graphics = image.createGraphics();
        graphics.setColor(new Color(background, true));
        graphics.fillRect(0, 0, 1257, 681);
        for (int time = 0; time < times; time++) ui.present(graphics, shadow);
        graphics.dispose();
        return image;
    }

    private static Object shadowShape(ResizableUi ui) throws Exception {
        java.lang.reflect.Field chatbox = ResizableUi.class.getDeclaredField("chatbox");
        chatbox.setAccessible(true);
        Object panel = chatbox.get(ui);
        java.lang.reflect.Field shape = panel.getClass().getDeclaredField("shadowShape");
        shape.setAccessible(true);
        return shape.get(panel);
    }

    private static int[] pixels(BufferedImage image) {
        return image.getRGB(0, 0, image.getWidth(), image.getHeight(), null, 0, image.getWidth());
    }

    private static int brightness(int argb) {
        return (argb >> 16 & 0xff) + (argb >> 8 & 0xff) + (argb & 0xff);
    }

    private static BufferedImage render(ResizableUi ui, int width, int height) {
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        Graphics2D graphics = image.createGraphics();
        ui.present(graphics);
        graphics.dispose();
        return image;
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
