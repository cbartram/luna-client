import java.awt.Graphics2D;
import java.awt.Point;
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
        evenSpacing();
        layoutInput();
        spaciousInput();
        drawing();
        poisonedOrb();
        valueColours();
        keyedPanel();
        xpButtonGeometry();
        xpButtonInput();
        xpButtonDrawing();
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
        for (int[] size : new int[][] {{765, 503}, {765, 516}, {765, 517}, {1257, 681}, {1920, 1080}}) {
            ClientLayout layout = ClientLayout.create(true, size[0], size[1], true);
            Rectangle window = new Rectangle(0, 0, size[0], size[1]);
            check(window.contains(layout.orbs), "resizable orbs fit " + size[0] + "x" + size[1]);
            check(!layout.orbs.intersects(layout.inventoryBlock) && !layout.orbs.intersects(layout.chatboxBlock),
                    "resizable orbs clear the inventory and the chatbox at " + size[0] + "x" + size[1]);
            Rectangle spread = StatusOrbs.SPACIOUS_BOUNDS;
            boolean room = layout.minimap.y + spread.y + spread.height <= layout.inventoryBlock.y;
            check(layout.spaciousOrbs == room,
                    "the orbs spread out exactly when they clear the inventory at " + size[0] + "x" + size[1]);
        }
        check(!ClientLayout.create(true, 765, 503, true).spaciousOrbs
                        && ClientLayout.create(true, 1257, 681, true).spaciousOrbs,
                "a short resizable window keeps the compact orbs and a tall one spreads them out");
        check(!ClientLayout.create(false, 765, 503, true).spaciousOrbs, "the fixed layout keeps the compact orbs");
        check(StatusOrbs.SPACIOUS_BOUNDS.y + StatusOrbs.SPACIOUS_BOUNDS.height > ClientLayout.MINIMAP_HEIGHT,
                "the spacious orbs need the room below the minimap panel");
        check(StatusOrbs.SPACIOUS_BOUNDS.x == StatusOrbs.BOUNDS.x,
                "both arrangements start at the same left edge, where the experience drops line up");
    }

    private static void hitTesting() {
        for (boolean spacious : new boolean[] {false, true}) {
            Rectangle bounds = StatusOrbs.bounds(spacious);
            String arrangement = spacious ? "spacious" : "compact";
            int[] hits = new int[StatusOrbs.COUNT];
            for (int y = bounds.y - 5; y < bounds.y + bounds.height + 5; y++) {
                for (int x = bounds.x - 5; x < bounds.x + bounds.width + 5; x++) {
                    int orb = StatusOrbs.orbAt(x, y, spacious);
                    if (orb == -1) continue;
                    hits[orb]++;
                    check(bounds.contains(x, y), "every " + arrangement + " orb point is inside the orb bounds");
                    check(!ResizableMinimap.contains(x, y),
                            arrangement + " orbs never cover the round minimap or the compass");
                }
            }
            for (int orb = 0; orb < StatusOrbs.COUNT; orb++) {
                check(hits[orb] > 500, arrangement + " orb " + orb + " has a usable hit area");
            }
            check(StatusOrbs.orbAt(98, 80, spacious) == -1, "the middle of the minimap is not an orb");
        }
    }

    /**
     * The compact orbs sit the same distance below each other, found from their hit areas. The spacious orbs keep the
     * same distance between neighbouring rings, whichever way the orbs are drawn.
     */
    private static void evenSpacing() {
        for (boolean artwork : new boolean[] {false, true}) {
            StatusOrbs.useArtworkLayout(artwork);
            try {
                String style = artwork ? "newer" : "built in";
                int[] tops = new int[StatusOrbs.COUNT];
                Arrays.fill(tops, Integer.MAX_VALUE);
                Rectangle bounds = StatusOrbs.BOUNDS;
                for (int y = bounds.y + bounds.height + 5; y >= bounds.y - 5; y--) {
                    for (int x = bounds.x - 5; x < bounds.x + bounds.width + 5; x++) {
                        int orb = StatusOrbs.orbAt(x, y, false);
                        if (orb != -1) tops[orb] = y;
                    }
                }
                int step = tops[1] - tops[0];
                check(step > 0, style + " orbs go down the minimap");
                for (int orb = 2; orb < StatusOrbs.COUNT; orb++) {
                    check(tops[orb] - tops[orb - 1] == step,
                            style + " compact orbs are evenly spaced: " + Arrays.toString(tops));
                }

                double[] distances = new double[StatusOrbs.COUNT - 1];
                for (int orb = 1; orb < StatusOrbs.COUNT; orb++) {
                    distances[orb - 1] = Math.hypot(
                            StatusOrbs.centreX(orb, true) - StatusOrbs.centreX(orb - 1, true),
                            StatusOrbs.centreY(orb, true) - StatusOrbs.centreY(orb - 1, true));
                    check(StatusOrbs.centreY(orb, true) > StatusOrbs.centreY(orb - 1, true),
                            style + " spacious orbs go down the minimap");
                }
                double compactRunToSpecial = Math.hypot(
                        StatusOrbs.centreX(StatusOrbs.SPECIAL, false) - StatusOrbs.centreX(StatusOrbs.RUN, false),
                        StatusOrbs.centreY(StatusOrbs.SPECIAL, false) - StatusOrbs.centreY(StatusOrbs.RUN, false));
                for (double distance : distances) {
                    check(Math.abs(distance - compactRunToSpecial) <= 1,
                            style + " spacious rings sit as far apart as the compact run and special rings: "
                                    + Arrays.toString(distances) + " against " + compactRunToSpecial);
                }
            } finally {
                StatusOrbs.useArtworkLayout(false);
            }
        }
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

    /** In a tall resizable window the special orb reaches below the minimap panel, and input follows it there. */
    private static void spaciousInput() {
        ClientLayout layout = ClientLayout.create(true, 1366, 768, true);
        ResizableUi ui = new ResizableUi(layout, 1366, 768);
        check(layout.spaciousOrbs, "a tall resizable window spreads the orbs out");
        for (boolean artwork : new boolean[] {false, true}) {
            StatusOrbs.useArtworkLayout(artwork);
            try {
                String style = artwork ? "newer" : "built in";
                Rectangle area = StatusOrbs.SPACIOUS_BOUNDS;
                Point below = null;
                for (int y = area.y + area.height - 1; y >= ClientLayout.MINIMAP_HEIGHT && below == null; y--) {
                    for (int x = area.x; x < area.x + area.width; x++) {
                        if (StatusOrbs.orbAt(x, y, true) == StatusOrbs.SPECIAL && StatusOrbs.orbAt(x, y, false) == -1) {
                            below = new Point(layout.minimap.x + x, layout.minimap.y + y);
                            break;
                        }
                    }
                }
                check(below != null, "the " + style + " special orb reaches below the minimap panel");
                check(layout.orbs.contains(below), "the orb area covers the lowest " + style + " orb");
                check(layout.statusOrbOver(below.x, below.y) == StatusOrbs.SPECIAL,
                        "the lowest " + style + " orb is hit where it is drawn");
                check(ui.panelAt(below.x, below.y) == ResizableUi.ORBS,
                        "the lowest " + style + " orb is its own input panel");
                check(!layout.isInViewport(below.x, below.y), "the world is not picked through the lowest orb");
            } finally {
                StatusOrbs.useArtworkLayout(false);
            }
        }
    }

    private static void drawing() {
        for (boolean spacious : new boolean[] {false, true}) {
            Rectangle bounds = StatusOrbs.bounds(spacious);
            String arrangement = spacious ? "spacious" : "compact";
            int width = bounds.width, height = bounds.height;
            int originX = -bounds.x, originY = -bounds.y;
            StatusOrbs orbs = new StatusOrbs();
            int[] empty = blank(width * height);
            orbs.update(StatusOrbs.HITPOINTS, 0, 99, false, true);
            orbs.drawOrbs(empty, width, height, originX, originY, -1, spacious);
            int[] full = blank(width * height);
            orbs.update(StatusOrbs.HITPOINTS, 99, 99, false, true);
            orbs.drawOrbs(full, width, height, originX, originY, -1, spacious);
            int drawn = 0;
            for (int y = 0; y < height; y++) {
                for (int x = 0; x < width; x++) {
                    boolean over = StatusOrbs.orbAt(x - originX, y - originY, spacious) != -1;
                    int pixel = full[x + y * width];
                    check(over || pixel == ResizableUi.TRANSPARENT_PIXEL,
                            "nothing is drawn outside the " + arrangement + " orbs and badges");
                    if (pixel != ResizableUi.TRANSPARENT_PIXEL) {
                        drawn++;
                        check((pixel & 0xff000000) == 0, "orb pixels are plain colours");
                    }
                }
            }
            check(drawn > 2000, "the " + arrangement + " orbs are drawn");
            for (int orb = 0; orb < StatusOrbs.COUNT; orb++) {
                int centre = originX + StatusOrbs.centreX(orb, spacious)
                        + (originY + StatusOrbs.centreY(orb, spacious)) * width;
                check(full[centre] != ResizableUi.TRANSPARENT_PIXEL,
                        arrangement + " orb " + orb + " is drawn around its centre");
            }
            // a point low inside the hitpoints orb, clear of its icon
            int x = originX + StatusOrbs.centreX(StatusOrbs.HITPOINTS, spacious) - 6;
            int y = originY + StatusOrbs.centreY(StatusOrbs.HITPOINTS, spacious) + 7;
            int fullPixel = full[x + y * width], emptyPixel = empty[x + y * width];
            check((fullPixel >> 16 & 0xff) > 0x80 && (emptyPixel >> 16 & 0xff) < 0x40,
                    "a full hitpoints orb is red where an empty one is dark: " + Integer.toHexString(fullPixel) + " "
                            + Integer.toHexString(emptyPixel));
        }

        Rectangle bounds = StatusOrbs.bounds(false);
        int[] unlit = blank(bounds.width * bounds.height), lit = blank(bounds.width * bounds.height);
        StatusOrbs prayer = new StatusOrbs();
        prayer.update(StatusOrbs.PRAYER, 40, 52, false, true);
        prayer.drawOrbs(unlit, bounds.width, bounds.height, -bounds.x, -bounds.y, -1, false);
        prayer.update(StatusOrbs.PRAYER, 40, 52, true, true);
        prayer.drawOrbs(lit, bounds.width, bounds.height, -bounds.x, -bounds.y, -1, false);
        // the top of the ring, which is lit from above
        int ring = -bounds.x + StatusOrbs.centreX(StatusOrbs.PRAYER, false)
                + (-bounds.y + StatusOrbs.centreY(StatusOrbs.PRAYER, false) - 11) * bounds.width;
        check(lit[ring] != unlit[ring] && (lit[ring] >> 16 & 0xff) > (unlit[ring] >> 16 & 0xff),
                "the prayer orb's ring lights up while a prayer is on");

        StatusOrbs orbs = new StatusOrbs();
        orbs.update(StatusOrbs.HITPOINTS, 150, 99, false, true);
        check(orbs.fraction(StatusOrbs.HITPOINTS) == 1, "boosted levels fill the orb without overflowing");
        orbs.update(StatusOrbs.PRAYER, 5, 0, false, true);
        check(orbs.fraction(StatusOrbs.PRAYER) == 0, "a missing maximum shows an empty orb");
    }

    /**
     * The hitpoints orb turns green while the player is poisoned and red again once cured, without lighting its ring or
     * changing another orb. Its Cure option drinks the antipoison with the fewest doses left.
     */
    private static void poisonedOrb() {
        Rectangle bounds = StatusOrbs.bounds(false);
        int width = bounds.width, height = bounds.height, originX = -bounds.x, originY = -bounds.y;
        StatusOrbs orbs = new StatusOrbs();
        for (int orb = 0; orb < StatusOrbs.COUNT; orb++) orbs.update(orb, 99, 99, false, true);
        int[] healthy = blank(width * height), poisoned = blank(width * height), cured = blank(width * height);
        orbs.drawOrbs(healthy, width, height, originX, originY, -1, false);
        orbs.setPoisoned(true);
        orbs.drawOrbs(poisoned, width, height, originX, originY, -1, false);
        orbs.setPoisoned(false);
        orbs.drawOrbs(cured, width, height, originX, originY, -1, false);

        int centreX = originX + StatusOrbs.centreX(StatusOrbs.HITPOINTS, false);
        int centreY = originY + StatusOrbs.centreY(StatusOrbs.HITPOINTS, false);
        int inside = poisoned[centreX - 6 + (centreY + 7) * width];
        check((inside >> 8 & 0xff) > 0x80 && (inside >> 16 & 0xff) < 0x40,
                "a poisoned hitpoints orb is green: " + Integer.toHexString(inside));
        int ring = centreX + (centreY - 11) * width;
        check(poisoned[ring] == healthy[ring], "poison does not light the hitpoints ring");
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                if (StatusOrbs.orbAt(x - originX, y - originY, false) == StatusOrbs.HITPOINTS) continue;
                check(poisoned[x + y * width] == healthy[x + y * width], "poison changes no other orb at " + x + "," + y);
            }
        }
        check(Arrays.equals(healthy, cured), "a cured orb is drawn as before");

        int[] venomed = blank(width * height);
        orbs.setPoisoned(true);
        orbs.setVenomed(true);
        orbs.drawOrbs(venomed, width, height, originX, originY, -1, false);
        int dark = venomed[centreX - 6 + (centreY + 7) * width];
        check((dark >> 8 & 0xff) < (inside >> 8 & 0xff) && (dark >> 8 & 0xff) > (dark >> 16 & 0xff)
                && (dark >> 8 & 0xff) > (dark & 0xff), "a venomed orb is a darker green: " + Integer.toHexString(dark));
        orbs.setVenomed(false);
        orbs.drawOrbs(venomed, width, height, originX, originY, -1, false);
        check(Arrays.equals(poisoned, venomed), "venom that became poison shows the poisoned orb");
        orbs.setPoisoned(false);

        int[] inventory = new int[28];
        check(StatusOrbs.antipoisonSlot(inventory) == -1, "without an antipoison there is nothing to drink");
        inventory[3] = 2446 + 1;
        inventory[9] = 5954 + 1;
        inventory[20] = 183 + 1;
        check(StatusOrbs.antipoisonSlot(inventory) == 20,
                "a two dose super antipoison goes before the three and four dose potions");
        inventory[1] = 177 + 1;
        check(StatusOrbs.antipoisonSlot(inventory) == 1, "among equal doses the first slot goes first");
        inventory[25] = 5958 + 1;
        check(StatusOrbs.antipoisonSlot(inventory) == 25, "a last dose of antidote++ goes first");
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
        int centreX = layout.minimap.x + StatusOrbs.centreX(StatusOrbs.RUN, layout.spaciousOrbs);
        int centreY = layout.minimap.y + StatusOrbs.centreY(StatusOrbs.RUN, layout.spaciousOrbs);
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

    /**
     * The XP drops button sits left of the compass, clear of every orb in both arrangements and both styles, of the
     * compass and of the round minimap, on the stone frame in the fixed layout.
     */
    private static void xpButtonGeometry() {
        MinimapButton button = MinimapButton.XP_DROPS;
        Rectangle box = button.bounds();
        int hits = 0;
        for (int y = box.y - 3; y < box.y + box.height + 3; y++) {
            for (int x = box.x - 3; x < box.x + box.width + 3; x++) {
                if (!button.contains(x, y)) continue;
                hits++;
                check(box.contains(x, y), "every point of the button is inside its box");
                check(!ResizableMinimap.contains(x, y), "the button never covers the round minimap");
                for (boolean artwork : new boolean[] {false, true}) {
                    StatusOrbs.useArtworkLayout(artwork);
                    try {
                        check(StatusOrbs.orbAt(x, y, false) == -1 && StatusOrbs.orbAt(x, y, true) == -1,
                                "the button never covers an orb, " + (artwork ? "newer" : "built in") + " at " + x + "," + y);
                    } finally {
                        StatusOrbs.useArtworkLayout(false);
                    }
                }
            }
        }
        check(hits > 500, "the button has a usable hit area: " + hits);

        for (boolean orbs : new boolean[] {false, true}) {
            ClientLayout fixed = ClientLayout.create(false, 765, 503, orbs);
            Rectangle frameAndMinimap = new Rectangle(fixed.frameMinimapLeft.x, fixed.minimap.y,
                    fixed.minimap.x + fixed.minimap.width - fixed.frameMinimapLeft.x, fixed.minimap.height);
            check(frameAndMinimap.contains(fixed.xpButton), "the fixed button sits on the frame: " + fixed.xpButton);
            check(!fixed.xpButton.intersects(fixed.viewport), "the fixed button never covers the game view");
            check(fixed.orbs.contains(fixed.xpButton), "the orb area holds the button with orbs " + orbs);
            check(!orbs || fixed.orbs.contains(new Rectangle(fixed.minimap.x + StatusOrbs.BOUNDS.x,
                    fixed.minimap.y + StatusOrbs.BOUNDS.y, StatusOrbs.BOUNDS.width, StatusOrbs.BOUNDS.height)),
                    "the orb area still holds every orb");
            for (int[] size : new int[][] {{765, 503}, {1257, 681}, {1920, 1080}}) {
                ClientLayout layout = ClientLayout.create(true, size[0], size[1], orbs);
                check(new Rectangle(0, 0, size[0], size[1]).contains(layout.xpButton)
                                && !layout.xpButton.intersects(layout.inventoryBlock)
                                && !layout.xpButton.intersects(layout.chatboxBlock),
                        "the resizable button fits beside the minimap at " + size[0] + "x" + size[1]);
                check(layout.orbs.contains(layout.xpButton), "the resizable orb area holds the button");
            }
            for (ClientLayout layout : new ClientLayout[] {fixed, ClientLayout.create(true, 1366, 768, orbs)}) {
                for (int y = layout.xpButton.y; y < layout.xpButton.y + MinimapButton.SIZE; y++) {
                    for (int x = layout.xpButton.x; x < layout.xpButton.x + MinimapButton.SIZE; x++) {
                        if (!layout.isOverXpButton(x, y)) continue;
                        check(!layout.isOverCompass(x, y) && layout.statusOrbOver(x, y) == -1,
                                "the button is never the compass or an orb as well");
                    }
                }
            }
        }
    }

    /** In the resizable layout the button blocks world input and takes input with the orb panel, orbs or not. */
    private static void xpButtonInput() {
        for (boolean orbs : new boolean[] {false, true}) {
            ClientLayout layout = ClientLayout.create(true, 1366, 768, orbs);
            ResizableUi ui = new ResizableUi(layout, 1366, 768);
            int x = layout.xpButton.x + MinimapButton.SIZE / 2, y = layout.xpButton.y + MinimapButton.SIZE / 2;
            String with = orbs ? " with the orbs" : " without the orbs";
            check(layout.isOverXpButton(x, y) && layout.isOverPanel(x, y) && !layout.isInViewport(x, y),
                    "the button blocks world input" + with);
            check(ui.panelAt(x, y) == ResizableUi.ORBS, "the button is part of the orb panel" + with);
            check(!layout.isOverXpButton(layout.xpButton.x, layout.xpButton.y)
                            && layout.isInViewport(layout.xpButton.x, layout.xpButton.y)
                            && ui.panelAt(layout.xpButton.x, layout.xpButton.y) == ResizableUi.NONE,
                    "the corner of the button's box stays part of the world" + with);
        }
    }

    private static void xpButtonDrawing() {
        MinimapButton button = MinimapButton.XP_DROPS;
        int size = MinimapButton.SIZE + 4;
        int originX = 2 - button.left, originY = 2 - button.top;
        int[] plain = blank(size * size), lit = blank(size * size), hovered = blank(size * size);
        button.draw(plain, size, size, originX, originY, false, false, null);
        button.draw(lit, size, size, originX, originY, true, false, null);
        button.draw(hovered, size, size, originX, originY, false, true, null);
        int drawn = 0;
        for (int y = 0; y < size; y++) {
            for (int x = 0; x < size; x++) {
                int pixel = plain[x + y * size];
                if (pixel == ResizableUi.TRANSPARENT_PIXEL) continue;
                drawn++;
                check(button.contains(x - originX, y - originY), "nothing is drawn outside the button");
                check((pixel & 0xff000000) == 0, "button pixels are plain colours");
            }
        }
        check(drawn > 500, "the button is drawn: " + drawn);
        int centre = 2 + MinimapButton.SIZE / 2;
        // a pixel of the X, and the top of the ring, which is lit from above
        int letter = centre - 3 + centre * size, ring = centre + (centre - 11) * size;
        check(brightness(lit[letter]) > brightness(plain[letter]), "the letters light up while the drops are shown");
        check(lit[ring] != plain[ring], "the ring lights up while the drops are shown");
        check(brightness(hovered[ring]) > brightness(plain[ring]), "the ring brightens under the mouse");

        RgbSprite[] artwork = new RgbSprite[4];
        for (int state = 0; state < 4; state++) {
            artwork[state] = new RgbSprite(MinimapButton.SIZE, MinimapButton.SIZE);
            Arrays.fill(artwork[state].pixels_1489, 0x101010 * (state + 1));
        }
        int[] sprite = blank(size * size);
        button.draw(sprite, size, size, originX, originY, true, true, artwork);
        check(sprite[centre + centre * size] == 0x404040, "the switched on, hovered sprite is drawn");
        check(sprite[2 + 2 * size] == 0x404040 && sprite[1 + size] == ResizableUi.TRANSPARENT_PIXEL,
                "a sprite fills its box and nothing outside it");
        artwork[MinimapButton.ACTIVE_HOVERED] = null;
        button.draw(sprite, size, size, originX, originY, true, true, artwork);
        check(sprite[centre + centre * size] == 0x202020, "a missing hovered sprite falls back to the switched on one");
        button.draw(sprite, size, size, originX, originY, false, false, artwork);
        check(sprite[centre + centre * size] == 0x101010, "the plain sprite is drawn while the drops are hidden");
    }

    private static int brightness(int rgb) {
        return (rgb >> 16 & 0xff) + (rgb >> 8 & 0xff) + (rgb & 0xff);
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
