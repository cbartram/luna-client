import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.image.BufferedImage;
import java.util.Arrays;

/**
 * Checks where the status orbs sit in both layouts, which points pick them, how they are drawn and how their
 * see-through panel is composited.
 */
public final class StatusOrbsTest {

    public static void main(String[] args) {
        fixedGeometry();
        resizableGeometry();
        hitTesting();
        layoutInput();
        drawing();
        valueColours();
        keyedPanel();
        System.out.println("StatusOrbsTest passed");
    }

    private static void fixedGeometry() {
        ClientLayout layout = ClientLayout.create(false, 765, 503, true);
        Rectangle frameAndMinimap = new Rectangle(layout.frameMinimapLeft.x, layout.minimap.y,
                layout.minimap.x + layout.minimap.width - layout.frameMinimapLeft.x, layout.minimap.height);
        check(frameAndMinimap.contains(layout.orbs),
                "fixed orbs stay on the stone frame and the minimap: " + layout.orbs);
        check(!layout.orbs.intersects(layout.viewport), "fixed orbs never cover the game view");
        check(!layout.orbs.intersects(layout.tabIconsTop), "fixed orbs stay above the tab icons");
    }

    private static void resizableGeometry() {
        for (int[] size : new int[][] {{765, 503}, {1257, 681}, {1920, 1080}}) {
            ClientLayout layout = ClientLayout.create(true, size[0], size[1], true);
            Rectangle window = new Rectangle(0, 0, size[0], size[1]);
            check(window.contains(layout.orbs), "resizable orbs fit " + size[0] + "x" + size[1]);
            check(!layout.orbs.intersects(layout.inventoryBlock) && !layout.orbs.intersects(layout.chatboxBlock),
                    "resizable orbs clear the inventory and the chatbox at " + size[0] + "x" + size[1]);
        }
    }

    private static void hitTesting() {
        Rectangle bounds = StatusOrbs.BOUNDS;
        int[] hits = new int[StatusOrbs.COUNT];
        for (int y = bounds.y - 5; y < bounds.y + bounds.height + 5; y++) {
            for (int x = bounds.x - 5; x < bounds.x + bounds.width + 5; x++) {
                int orb = StatusOrbs.orbAt(x, y);
                if (orb == -1) continue;
                hits[orb]++;
                check(bounds.contains(x, y), "every orb point is inside the orb bounds");
                check(!ResizableMinimap.contains(x, y), "orbs never cover the round minimap or the compass");
            }
        }
        for (int orb = 0; orb < StatusOrbs.COUNT; orb++) {
            check(hits[orb] > 500, "orb " + orb + " has a usable hit area");
        }
        check(StatusOrbs.orbAt(98, 80) == -1, "the middle of the minimap is not an orb");
    }

    private static void layoutInput() {
        ClientLayout shown = ClientLayout.create(true, 1366, 768, true);
        ClientLayout hidden = ClientLayout.create(true, 1366, 768, false);
        Rectangle orbs = shown.orbs;
        int orbX = -1, orbY = -1;
        for (int y = orbs.y; y < orbs.y + orbs.height && orbX == -1; y++) {
            for (int x = orbs.x; x < orbs.x + orbs.width; x++) {
                if (shown.statusOrbOver(x, y) == StatusOrbs.RUN && !shown.minimap.contains(x, y)) {
                    orbX = x;
                    orbY = y;
                    break;
                }
            }
        }
        check(orbX != -1, "part of the run orb is left of the minimap panel");
        check(shown.isOverPanel(orbX, orbY) && !shown.isInViewport(orbX, orbY), "a shown orb blocks world input");
        check(hidden.statusOrbOver(orbX, orbY) == -1 && hidden.isInViewport(orbX, orbY),
                "hidden orbs leave the world clickable");
        check(shown.isInViewport(orbs.x, orbs.y), "the corners around the orbs stay part of the world");
    }

    private static void drawing() {
        Rectangle bounds = StatusOrbs.BOUNDS;
        int width = bounds.width, height = bounds.height;
        int originX = -bounds.x, originY = -bounds.y;
        StatusOrbs orbs = new StatusOrbs();
        int[] empty = blank(width * height);
        orbs.update(StatusOrbs.HITPOINTS, 0, 99, false, true);
        orbs.drawOrbs(empty, width, height, originX, originY, -1);
        int[] full = blank(width * height);
        orbs.update(StatusOrbs.HITPOINTS, 99, 99, false, true);
        orbs.drawOrbs(full, width, height, originX, originY, -1);
        int drawn = 0;
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                boolean over = StatusOrbs.orbAt(x - originX, y - originY) != -1;
                int pixel = full[x + y * width];
                check(over || pixel == ResizableUi.TRANSPARENT_PIXEL, "nothing is drawn outside the orbs and badges");
                if (pixel != ResizableUi.TRANSPARENT_PIXEL) {
                    drawn++;
                    check((pixel & 0xff000000) == 0, "orb pixels are plain colours");
                }
            }
        }
        check(drawn > 2000, "the orbs are drawn");
        // a point low inside the hitpoints orb, clear of its icon
        int x = originX + 8 - 6, y = originY + 52 + 7;
        int fullPixel = full[x + y * width], emptyPixel = empty[x + y * width];
        check((fullPixel >> 16 & 0xff) > 0x80 && (emptyPixel >> 16 & 0xff) < 0x40,
                "a full hitpoints orb is red where an empty one is dark: " + Integer.toHexString(fullPixel) + " "
                        + Integer.toHexString(emptyPixel));

        orbs.update(StatusOrbs.HITPOINTS, 150, 99, false, true);
        check(orbs.fraction(StatusOrbs.HITPOINTS) == 1, "boosted levels fill the orb without overflowing");
        orbs.update(StatusOrbs.PRAYER, 5, 0, false, true);
        check(orbs.fraction(StatusOrbs.PRAYER) == 0, "a missing maximum shows an empty orb");
    }

    private static void valueColours() {
        check(StatusOrbs.valueColour(1) == 0x00ff00, "full values are green");
        check(StatusOrbs.valueColour(0.5) == 0xffff00, "half values are yellow");
        check(StatusOrbs.valueColour(0) == 0xff0000, "empty values are red");
    }

    private static void keyedPanel() {
        ClientLayout layout = ClientLayout.create(true, 1366, 768, true);
        ResizableUi ui = new ResizableUi(layout, 1366, 768);
        Rectangle area = layout.orbs;
        int centreX = layout.minimap.x + 15, centreY = layout.minimap.y + 117;
        check(ui.panelAt(centreX, centreY) == ResizableUi.ORBS, "an orb is its own panel for input");
        check(ui.panelAt(area.x, area.y) == ResizableUi.NONE, "the empty corner of the orb area is world input");
        ResizableUi hidden = new ResizableUi(ClientLayout.create(true, 1366, 768, false), 1366, 768);
        check(hidden.panelAt(centreX, centreY) == ResizableUi.NONE, "hidden orbs are not a panel");

        ui.beginFrame();
        Graphics2D direct = ui.graphicsFor(ResizableUi.ORBS, ClientLayout.OPAQUE);
        direct.setColor(java.awt.Color.RED);
        direct.fillRect(area.x, area.y, area.width, area.height);
        direct.dispose();
        check(render(ui).getRGB(centreX, centreY) == 0, "the orb panel is only presented after a keyed copy this frame");
        ui.beginFrame();

        int[] pixels = blank(area.width * area.height);
        int insideX = centreX - area.x, insideY = centreY - area.y;
        pixels[insideX + insideY * area.width] = 0x123456;
        pixels[0] = 0;
        int[] before = pixels.clone();
        ui.drawKeyedPixels(pixels, area.width, area.height, area, ResizableUi.ORBS, ClientLayout.OPAQUE);
        BufferedImage frame = render(ui);
        check(frame.getRGB(centreX, centreY) == 0xff123456, "drawn pixels are opaque with their exact colour");
        check(frame.getRGB(area.x + 1, area.y) == 0, "marked pixels stay see-through");
        check(frame.getRGB(area.x, area.y) == 0xff000000, "black is drawn, not mistaken for see-through");
        check(Arrays.equals(before, pixels), "the keyed copy never changes the source pixels");

        ui.beginFrame();
        check(render(ui).getRGB(centreX, centreY) == 0, "a new frame clears the orb panel");
    }

    private static int[] blank(int length) {
        int[] pixels = new int[length];
        Arrays.fill(pixels, ResizableUi.TRANSPARENT_PIXEL);
        return pixels;
    }

    private static BufferedImage render(ResizableUi ui) {
        BufferedImage image = new BufferedImage(1366, 768, BufferedImage.TYPE_INT_ARGB);
        Graphics2D graphics = image.createGraphics();
        ui.present(graphics);
        graphics.dispose();
        return image;
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
