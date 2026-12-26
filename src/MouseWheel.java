import java.awt.Point;

/**
 * Turns mouse wheel movement into scrolling and zooming, on the game thread.
 * <p>
 * Over the chatbox, the side panel or an open interface the wheel scrolls what is under the mouse. Over the round
 * minimap it zooms the minimap, and over the rest of the game view it zooms the camera. While the world map is open it
 * zooms the map. Wheel movement is counted in
 * hundredths of a notch and is positive when the wheel turns towards the player, which scrolls down and zooms out.
 */
final class MouseWheel {
    static final int UNITS_PER_NOTCH = 100;
    /** Chat lines are 14 pixels apart, so one notch scrolls three lines. */
    static final int SCROLL_PIXELS_PER_NOTCH = 42;
    /** How much one notch multiplies or divides a zoom. */
    static final double ZOOM_PER_NOTCH = 1.12;
    /** How long the wheel rests after a zoom before the zoom is saved, so fast scrolling writes the settings once. */
    static final long ZOOM_SAVE_DELAY_NANOS = 1_000_000_000L;
    /** A scrollable interface draws its scrollbar this far to the right of its own width. */
    private static final int SCROLLBAR_WIDTH = 16;
    private static final int CHAT_VIEW_HEIGHT = 77;
    private static final int CHAT_LINE_HEIGHT = 14;

    private double cameraZoom = ThreeDimensionalCanvas.CLASSIC_PROJECTION_SCALE;
    private double minimapZoom = MinimapZoom.DEFAULT;
    private int scrollRemainder;
    /** When the wheel last changed a zoom that is not saved yet, from {@link System#nanoTime()}. */
    private long zoomChangedAt;
    private boolean zoomUnsaved;

    MouseWheel() {
    }

    /**
     * Starts at the saved zooms, pulled into their ranges, and gives the camera zoom to the renderer.
     */
    MouseWheel(int cameraZoom, int minimapZoom) {
        this.cameraZoom = Math.max(SceneGraph.MIN_CAMERA_ZOOM, Math.min(SceneGraph.MAX_CAMERA_ZOOM, cameraZoom));
        this.minimapZoom = Math.max(MinimapZoom.MIN, Math.min(MinimapZoom.MAX, minimapZoom));
        SceneGraph.setCameraZoom(cameraZoom());
    }

    /**
     * The player's minimap zoom, see {@link MinimapZoom}.
     */
    int minimapZoom() {
        return (int) Math.round(minimapZoom);
    }

    /**
     * The player's camera zoom, see {@link SceneGraph#setCameraZoom}.
     */
    int cameraZoom() {
        return (int) Math.round(cameraZoom);
    }

    /**
     * True once when a zoom changed and the wheel has rested since for {@link #ZOOM_SAVE_DELAY_NANOS}: the moment to
     * save it.
     *
     * @param now the current {@link System#nanoTime()}
     */
    boolean zoomSettled(long now) {
        if (!zoomUnsaved || now - zoomChangedAt < ZOOM_SAVE_DELAY_NANOS) {
            return false;
        }
        zoomUnsaved = false;
        return true;
    }

    /**
     * Applies wheel movement at the current mouse position.
     *
     * @param units hundredths of a notch, positive towards the player
     */
    void scroll(client game, int units) {
        ClientLayout layout = game.layout;
        if (units == 0 || !game.isLoggedIn || layout == null || game.isContextMenuActive) {
            return;
        }
        int x = game.mouseX;
        int y = game.mouseY;
        if (game.worldMapOpen()) {
            game.worldMap.scroll(units, x, y);
            return;
        }
        if (game.anInt1053 != -1) {
            int pixels = scrollPixels(units);
            if (!scrollRoot(game, game.openInterfaceID, layout.fullscreenInterfaceX, layout.fullscreenInterfaceY, x, y,
                    pixels)) {
                scrollRoot(game, game.anInt1053, layout.fullscreenInterfaceX, layout.fullscreenInterfaceY, x, y, pixels);
            }
            return;
        }
        if (layout.isOverStatusOrb(x, y) || layout.isOverXpButton(x, y) || layout.isOverWorldMapButton(x, y)) {
            return;
        }
        if (layout.minimap.contains(x, y)
                && ResizableMinimap.containsMap(x - layout.minimap.x, y - layout.minimap.y)) {
            double zoomed = zoom(minimapZoom, units, MinimapZoom.MIN, MinimapZoom.MAX);
            if (zoomed != minimapZoom) zoomChanged();
            minimapZoom = zoomed;
            return;
        }
        if (game.isOverChatContents(x, y)) {
            scrollChatbox(game, layout, x, y, units);
            return;
        }
        if (layout.isInInventory(x, y) && (!layout.resizable || layout.isOverPanel(x, y))) {
            if (game.optionsPanelShown()) {
                if (game.optionsPanel().scrollBy(scrollPixels(units))) {
                    game.aBoolean1181 = true;
                }
                return;
            }
            int root = game.anInt1089 != -1 ? game.anInt1089 : game.anIntArray1081[game.tabId];
            if (scrollRoot(game, root, layout.inventory.x, layout.inventory.y, x, y, scrollPixels(units))) {
                game.aBoolean1181 = true;
            }
            return;
        }
        if (!layout.isInViewport(x, y, game.chatClickThrough())) {
            return;
        }
        JagInterface modal = find(game.anInt1169);
        if (modal != null) {
            Point origin = layout.modalOrigin(modal.width, modal.height);
            int left = layout.viewport.x + origin.x;
            int top = layout.viewport.y + origin.y;
            if (x >= left && y >= top && x < left + game.interfaceWidth(modal) + SCROLLBAR_WIDTH
                    && y < top + game.interfaceHeight(modal)) {
                scrollRoot(game, game.anInt1169, left, top, x, y, scrollPixels(units));
                return;
            }
        }
        double zoomed = zoom(cameraZoom, units, SceneGraph.MIN_CAMERA_ZOOM, SceneGraph.MAX_CAMERA_ZOOM);
        if (zoomed != cameraZoom) zoomChanged();
        cameraZoom = zoomed;
        SceneGraph.setCameraZoom(cameraZoom());
    }

    private void zoomChanged() {
        zoomUnsaved = true;
        zoomChangedAt = System.nanoTime();
    }

    /**
     * Scrolls whatever the chatbox shows, in the order the chatbox draws it.
     */
    private void scrollChatbox(client game, ClientLayout layout, int x, int y, int units) {
        if (game.aBoolean866 || game.chatboxInterfaceType == 1 || game.chatboxInterfaceType == 2) {
            return;
        }
        if (game.chatboxInterfaceType == ExchangeSearch.CHATBOX_TYPE) {
            // one notch is one row, and smaller movements add up
            game.exchangeSearch.scrollTo(game.exchangeSearch.position()
                    + scrollPixels(units) * ExchangeSearch.ROW_HEIGHT / SCROLL_PIXELS_PER_NOTCH);
            game.aBoolean1240 = true;
            return;
        }
        if (game.chatboxInterfaceType == 3) {
            if (game.anInt862 > 5) {
                int maximum = game.anInt862 * CHAT_LINE_HEIGHT + 7 - CHAT_VIEW_HEIGHT;
                game.anInt865 = clamp(game.anInt865 + scrollPixels(units), maximum);
                game.aBoolean1240 = true;
            }
            return;
        }
        if (game.aString1058 != null) {
            return;
        }
        int root = game.anInt988 != -1 ? game.anInt988 : game.anInt1191;
        if (root != -1) {
            if (scrollRoot(game, root, layout.dialogue.x, layout.dialogue.y, x, y, scrollPixels(units))) {
                game.aBoolean1240 = true;
            }
            return;
        }
        if (game.chatboxInterfaceType == 0) {
            // anInt851 counts up from the newest message, so scrolling down lowers it
            game.anInt851 = clamp(game.anInt851 - scrollPixels(units), game.anInt1107 - CHAT_VIEW_HEIGHT);
            game.aBoolean1240 = true;
        }
    }

    /**
     * Scrolls the innermost scrollable layer under the mouse, hit testing the root with the size the client gives it
     * (a 512x334 full screen root covers the whole 765x503 screen).
     *
     * @return true if a layer was under the mouse and can scroll
     */
    private static boolean scrollRoot(client game, int id, int x, int y, int mouseX, int mouseY, int pixels) {
        JagInterface root = find(id);
        return root != null && scrollInterface(root, x, y, game.interfaceWidth(root), game.interfaceHeight(root),
                mouseX, mouseY, pixels, 0);
    }

    private static boolean scrollInterface(JagInterface widget, int x, int y, int width, int height, int mouseX,
                                           int mouseY, int pixels, int depth) {
        if (depth > 32 || widget.type != 0 || widget.aBoolean219 || mouseX < x || mouseY < y
                || mouseX >= x + width + SCROLLBAR_WIDTH || mouseY >= y + height) {
            return false;
        }
        if (widget.anIntArray258 != null) {
            for (int index = widget.anIntArray258.length - 1; index >= 0; index--) {
                JagInterface child = find(widget.anIntArray258[index]);
                if (child == null) {
                    continue;
                }
                int childX = x + widget.anIntArray232[index] + child.anInt228;
                int childY = y + widget.anIntArray276[index] + child.anInt259 - widget.anInt231;
                if (scrollInterface(child, childX, childY, child.width, child.height, mouseX, mouseY, pixels,
                        depth + 1)) {
                    return true;
                }
            }
        }
        if (widget.anInt285 <= widget.height) {
            return false;
        }
        widget.anInt231 = clamp(widget.anInt231 + pixels, widget.anInt285 - widget.height);
        return true;
    }

    private static JagInterface find(int id) {
        if (id < 0 || JagInterface.interfaces == null || id >= JagInterface.interfaces.length) {
            return null;
        }
        return JagInterface.forId(id);
    }

    /**
     * Converts wheel units to scrolled pixels, keeping the fraction so that small trackpad movements add up.
     */
    private int scrollPixels(int units) {
        scrollRemainder += units * SCROLL_PIXELS_PER_NOTCH;
        int pixels = scrollRemainder / UNITS_PER_NOTCH;
        scrollRemainder -= pixels * UNITS_PER_NOTCH;
        return pixels;
    }

    static double zoom(double zoom, int units, int minimum, int maximum) {
        double zoomed = zoom * Math.pow(ZOOM_PER_NOTCH, -units / (double) UNITS_PER_NOTCH);
        return Math.max(minimum, Math.min(maximum, zoomed));
    }

    private static int clamp(int value, int maximum) {
        return Math.max(0, Math.min(value, maximum));
    }
}
