import java.awt.Point;
import java.awt.Rectangle;

/**
 * Where each part of the client is drawn, in client (window content) coordinates.
 * <p>
 * Drawing code asks the layout instead of using hardcoded positions, so the fixed (765x503) and the
 * resizable layouts share one code path.
 * <p>
 * Fixed layout: the classic positions, with the game view inside a stone frame.
 * <p>
 * Resizable layout: the game view fills the whole window and the panels are drawn on top of it, each
 * panel keeping its classic size: the minimap in the top right corner, the inventory block (tab icon rows
 * and inventory) in the bottom right corner and the chatbox block (chatbox and chat buttons) in the
 * bottom left corner.
 */
public final class ClientLayout {

    /** Size of the client in the fixed layout. */
    public static final int FIXED_WIDTH = 765, FIXED_HEIGHT = 503;

    /** Sizes of the panels, which are the same in both layouts. */
    public static final int MINIMAP_WIDTH = 172, MINIMAP_HEIGHT = 156;
    public static final int INVENTORY_WIDTH = 190, INVENTORY_HEIGHT = 261;
    public static final int CHATBOX_WIDTH = 479, CHATBOX_HEIGHT = 96;
    /**
     * How far a dialogue starts above the chat messages with the newer art, whose parchment has 33 rows above the
     * messages and none below them. It leaves a dialogue the same space above and below.
     */
    public static final int DIALOGUE_LIFT = 16;

    /**
     * How opaque the panels are drawn in the resizable layout, from 0 (invisible) to 256 (opaque). The fixed layout
     * is always opaque. The inventory value also covers the tab icons and the stone frame around the inventory, the
     * chatbox value the chat buttons and the frame around the chatbox.
     */
    public static final int OPAQUE = 256;
    public static final int MINIMAP_ALPHA = 256;
    public static final int INVENTORY_ALPHA = 256;
    public static final int CHATBOX_ALPHA = 256;

    /** True for the resizable layout. */
    public final boolean resizable;

    /** True when the status orbs are drawn beside the minimap. */
    public final boolean statusOrbs;

    /**
     * True when the status orbs use their spacious arrangement, which reaches below the minimap panel. Only the resizable
     * layout has room for it, and only while the inventory block starts below it. See {@link StatusOrbs#SPACIOUS_BOUNDS}.
     */
    public final boolean spaciousOrbs;

    /** The 3D game view. */
    public final Rectangle viewport;
    public final Rectangle minimap;
    /**
     * The area the status orbs and the minimap buttons are drawn in: {@link #xpButton} and {@link #worldMapButton},
     * and while the orbs are shown also {@link StatusOrbs#SPACIOUS_BOUNDS} when {@link #spaciousOrbs} is set, otherwise
     * {@link StatusOrbs#BOUNDS}.
     */
    public final Rectangle orbs;
    /** The XP drops button left of the compass, see {@link MinimapButton#XP_DROPS}. It is shown in both layouts. */
    public final Rectangle xpButton;
    /** The world map button below the minimap, see {@link MinimapButton#WORLD_MAP}. It is shown in both layouts. */
    public final Rectangle worldMapButton;
    /** The inventory / selected tab contents. */
    public final Rectangle inventory;
    public final Rectangle chatbox;
    /** Where a dialogue is drawn over the chatbox: the chatbox itself, or from {@link #DIALOGUE_LIFT} rows above it. */
    public final Rectangle dialogue;
    /** The public / private / trade chat mode buttons below the chatbox. */
    public final Rectangle chatButtons;
    /** The row of tab icons above the inventory. */
    public final Rectangle tabIconsTop;
    /** The row of tab icons below the inventory. */
    public final Rectangle tabIconsBottom;
    /** Number of columns on the left of the bottom tab icon image that are not drawn with the inventory block. */
    public final int tabIconsBottomCrop;
    /** Width of the part of the chatbox frame that sticks out to the right of the chatbox (496 to 516). */
    public static final int CHAT_CORNER_WIDTH = 20;
    /**
     * Where the stone strip the chat buttons sit on starts in the fixed layout, below the bottom rows of the chatbox
     * background that the chat buttons image also holds: with the 377 art, and with the newer art, which moves the chat
     * down by a {@link #chatShift}.
     */
    public static final int CHAT_STRIP_Y = 465, MODERN_CHAT_STRIP_Y = 480;
    /** Size of the chat message lines at the chatbox origin, left of the scrollbar and above the input line. */
    public static final int CHAT_MESSAGES_WIDTH = 463, CHAT_MESSAGES_HEIGHT = 77;

    /* Stone frame pieces around the panels. The top edge, left edge and minimap pieces are only drawn in the fixed
     * layout. The chatbox and inventory pieces are drawn in both layouts and move with their panels. */
    public final Point frameTopEdge = new Point(0, 0);
    public final Point frameLeftEdge = new Point(0, 4);
    public final Point frameChatboxTop;
    public final Point frameChatboxLeft;
    public final Point frameChatboxRight;
    public final Point frameMinimapLeft = new Point(516, 4);
    public final Point frameMinimapRight = new Point(722, 4);
    public final Point frameRockLeft;
    public final Point frameRockRight;

    /**
     * How far the inventory block is moved from its classic position. Mouse positions inside the block can be
     * compared with the classic coordinates after subtracting these.
     */
    public final int inventoryDx, inventoryDy;

    /** How far the chatbox block is moved down from its classic position. */
    public final int chatboxDy;

    /**
     * How far the chat messages, the frame piece on their left and the chat buttons sit below their classic
     * places inside the chatbox block. Newer interface art has a shorter button strip and gives the rows to the chat.
     */
    public final int chatShift;

    /**
     * True while the chat is hidden, which only the resizable layout does: the chatbox block shrinks to
     * {@link #chatStrip}, so the game view takes the rest, and the chatbox no longer counts as under the mouse.
     */
    public final boolean chatCollapsed;
    private final int clientWidth, clientHeight;

    /** Where the first private chat message line is drawn and picked, relative to the viewport. */
    public final int privateChatY;

    /** Where a full screen interface (765x503) is drawn: the centre of the window in the resizable layout. */
    public final int fullscreenInterfaceX, fullscreenInterfaceY;

    /**
     * Native modal parent, relative to the viewport, clear of the chatbox and right-hand panels.
     */
    public final Rectangle usableGameArea;

    /**
     * Stable status row above the five-line private-message area, with room for native HUD groups up to sixty
     * pixels high.
     */
    public final Rectangle statusHud;

    /**
     * Multicombat marker at the start of the status row when no walkable HUD is active. Fixed mode keeps its
     * native position.
     */
    public final Point multicombatPosition;

    /** The area codes used by the context menu: which panel it was opened in. */
    public static final int AREA_VIEWPORT = 0, AREA_INVENTORY = 1, AREA_CHATBOX = 2;

    private ClientLayout(boolean resizable, int clientWidth, int clientHeight, boolean statusOrbs, int chatShift,
                         boolean chatCollapsed) {
        this.resizable = resizable;
        this.statusOrbs = statusOrbs;
        this.chatShift = chatShift;
        this.chatCollapsed = resizable && chatCollapsed;
        this.clientWidth = clientWidth;
        this.clientHeight = clientHeight;
        // how far the right (inventory) and bottom (chatbox, inventory) panels move from their classic positions
        int dx = resizable ? Math.max(0, clientWidth - FIXED_WIDTH) : 0;
        int dy = resizable ? Math.max(0, clientHeight - FIXED_HEIGHT) : 0;
        inventoryDx = dx;
        inventoryDy = dy;
        chatboxDy = dy;

        if (resizable) {
            viewport = new Rectangle(0, 0, clientWidth, clientHeight);
            minimap = new Rectangle(clientWidth - MINIMAP_WIDTH, 0, MINIMAP_WIDTH, MINIMAP_HEIGHT);
        } else {
            viewport = new Rectangle(4, 4, 512, 334);
            minimap = new Rectangle(550, 4, MINIMAP_WIDTH, MINIMAP_HEIGHT);
        }
        // inventory block, bottom right
        tabIconsTop = new Rectangle(516 + dx, 160 + dy, 249, 45);
        inventory = new Rectangle(553 + dx, 205 + dy, INVENTORY_WIDTH, INVENTORY_HEIGHT);
        // the bottom icon row is 20px wider than the inventory on the left, where it belongs to the chatbox corner;
        // the resizable layout draws that part with the chatbox block and only the rest with the inventory block
        tabIconsBottomCrop = resizable ? CHAT_CORNER_WIDTH : 0;
        tabIconsBottom = new Rectangle(496 + dx + tabIconsBottomCrop, 466 + dy, 269 - tabIconsBottomCrop, 37);
        // chatbox block, bottom left
        chatbox = new Rectangle(17, 357 + dy + chatShift, CHATBOX_WIDTH, CHATBOX_HEIGHT);
        dialogue = chatShift == 0 ? chatbox
                : new Rectangle(chatbox.x, chatbox.y - DIALOGUE_LIFT, CHATBOX_WIDTH, CHATBOX_HEIGHT + DIALOGUE_LIFT);
        chatButtons = new Rectangle(0, 453 + dy + chatShift, 496, 50);

        // stone frame pieces that belong to the two blocks
        frameChatboxTop = new Point(0, 338 + dy);
        frameChatboxLeft = new Point(0, 357 + dy + chatShift);
        frameChatboxRight = new Point(496, 357 + dy);
        frameRockLeft = new Point(516 + dx, 205 + dy);
        frameRockRight = new Point(743 + dx, 205 + dy);

        // everything the two blocks cover, including their frame pieces
        inventoryBlock = new Rectangle(516 + dx, 160 + dy, 249, 343);
        int stripTop = (chatShift == 0 ? CHAT_STRIP_Y : MODERN_CHAT_STRIP_Y) + dy;
        chatStrip = new Rectangle(0, stripTop, 516, FIXED_HEIGHT + dy - stripTop);
        if (this.chatCollapsed) {
            chatboxBlock = new Rectangle(chatStrip);
            chatMessages = new Rectangle(chatboxBlock.x, chatboxBlock.y, 0, 0);
        } else {
            chatboxBlock = new Rectangle(0, 338 + dy, 516, 165);
            chatMessages = new Rectangle(chatboxBlock.x, chatboxBlock.y,
                    chatbox.x + CHAT_MESSAGES_WIDTH - chatboxBlock.x, chatbox.y + CHAT_MESSAGES_HEIGHT - chatboxBlock.y);
        }

        Rectangle spacious = StatusOrbs.SPACIOUS_BOUNDS;
        spaciousOrbs = resizable && minimap.y + spacious.y + spacious.height <= inventoryBlock.y;
        Rectangle button = MinimapButton.XP_DROPS.bounds();
        xpButton = new Rectangle(minimap.x + button.x, minimap.y + button.y, button.width, button.height);
        Rectangle mapButton = MinimapButton.WORLD_MAP.bounds();
        worldMapButton = new Rectangle(minimap.x + mapButton.x, minimap.y + mapButton.y, mapButton.width,
                mapButton.height);
        // the browser's Rectangle has no union
        int left = Math.min(mapButton.x, button.x), top = Math.min(mapButton.y, button.y);
        int right = Math.max(mapButton.x + mapButton.width, button.x + button.width);
        int bottom = Math.max(mapButton.y + mapButton.height, button.y + button.height);
        if (statusOrbs) {
            Rectangle orbBounds = StatusOrbs.bounds(spaciousOrbs);
            left = Math.min(left, orbBounds.x);
            top = Math.min(top, orbBounds.y);
            right = Math.max(right, orbBounds.x + orbBounds.width);
            bottom = Math.max(bottom, orbBounds.y + orbBounds.height);
        }
        orbs = new Rectangle(minimap.x + left, minimap.y + top, right - left, bottom - top);

        privateChatY = resizable ? chatbox.y - chatShift - 28 : 329;
        fullscreenInterfaceX = resizable ? Math.max(0, (clientWidth - FIXED_WIDTH) / 2) : 0;
        fullscreenInterfaceY = resizable ? Math.max(0, (clientHeight - FIXED_HEIGHT) / 2) : 0;
        usableGameArea = new Rectangle(0, 0,
                resizable ? inventoryBlock.x : viewport.width,
                resizable ? chatboxBlock.y : viewport.height);
        if (resizable) {
            int privateMessageTop = chatboxBlock.y - 28 - 5 * 13;
            statusHud = new Rectangle(chatboxBlock.x + 8, Math.max(0, privateMessageTop - 8 - 60),
                    chatboxBlock.width - 16, 60);
            multicombatPosition = new Point(statusHud.x, statusHud.y + statusHud.height - 25);
        } else {
            statusHud = new Rectangle(418, 256, 94, 78);
            multicombatPosition = new Point(472, 296);
        }
    }

    /** The inventory block: both tab icon rows, the inventory and the frame pieces around it. */
    public final Rectangle inventoryBlock;

    /**
     * The chatbox block: the chatbox, the chat buttons and the frame pieces around them. While the chat is collapsed only
     * {@link #chatStrip} is left.
     */
    public final Rectangle chatboxBlock;

    /**
     * The bottom of the chatbox block: the stone strip the chat buttons sit on and the corner right of it, without the
     * chatbox background above them.
     */
    public final Rectangle chatStrip;

    /**
     * The top left of the chatbox block, down to the input line and up to the scrollbar: the chat messages and the frame
     * above and left of them. A transparent chatbox shows only text here, so clicks can go through to the game view.
     */
    public final Rectangle chatMessages;

    /**
     * Centers an unchanged native interface in its parent, recomputed from the current window dimensions.
     * Fixed mode retains the cache's original offsets. Oversized roots stay pinned to the parent's top-left.
     */
    public Point modalOrigin(int width, int height) {
        return resizable ? new Point(Math.max(0, (usableGameArea.width - width) / 2),
                Math.max(0, (usableGameArea.height - height) / 2)) : new Point(0, 0);
    }

    /** True if the point is over one of the panels drawn on top of the viewport (resizable layout only). */
    public boolean isOverPanel(int x, int y) {
        return isOverPanel(x, y, false);
    }

    /**
     * True if the point is over one of the panels drawn on top of the viewport (resizable layout only).
     *
     * @param chatClickThrough true to leave {@link #chatMessages} to the game view, for a transparent chatbox that
     *                         lets clicks through
     */
    public boolean isOverPanel(int x, int y, boolean chatClickThrough) {
        return resizable && ((minimap.contains(x, y) && (!ResizableMinimap.enabled()
                || ResizableMinimap.contains(x - minimap.x, y - minimap.y)))
                || isOverStatusOrb(x, y) || isOverXpButton(x, y) || isOverWorldMapButton(x, y)
                || (inventoryBlock.contains(x, y) && (!ResizableSidebar.enabled()
                    || ResizableSidebar.contains(x - inventoryBlock.x, y - inventoryBlock.y)))
                || (chatboxBlock.contains(x, y) && !(chatClickThrough && chatMessages.contains(x, y))));
    }

    /** True if the point is over the chat messages part of the chatbox block, see {@link #chatMessages}. */
    public boolean isInChatMessages(int x, int y) {
        return resizable && chatMessages.contains(x, y);
    }

    /** True if the status orbs are shown and the point is over one of them or its badge. */
    public boolean isOverStatusOrb(int x, int y) {
        return statusOrbOver(x, y) != -1;
    }

    /** The status orb under a point, one of the {@link StatusOrbs} constants, or -1 when none is shown there. */
    public int statusOrbOver(int x, int y) {
        return statusOrbs ? StatusOrbs.orbAt(x - minimap.x, y - minimap.y, spaciousOrbs) : -1;
    }

    /** True if the point is over the XP drops button, which is shown in both layouts. */
    public boolean isOverXpButton(int x, int y) {
        return MinimapButton.XP_DROPS.contains(x - minimap.x, y - minimap.y);
    }

    /** True if the point is over the world map button, which is shown in both layouts. */
    public boolean isOverWorldMapButton(int x, int y) {
        return MinimapButton.WORLD_MAP.contains(x - minimap.x, y - minimap.y);
    }

    /**
     * True if the point is over the compass, the 33 pixel circle drawn at the minimap origin. Clicking it turns the
     * camera to face north.
     */
    public boolean isOverCompass(int x, int y) {
        int dx = x - minimap.x - COMPASS_CENTRE, dy = y - minimap.y - COMPASS_CENTRE;
        return dx * dx + dy * dy <= COMPASS_CENTRE * COMPASS_CENTRE + COMPASS_CENTRE;
    }

    /** The centre of the compass on both axes, and its radius, relative to the minimap origin. */
    private static final int COMPASS_CENTRE = 16;

    /** True if the point is over the game view and not hidden by a panel. */
    public boolean isInViewport(int x, int y) {
        return isInViewport(x, y, false);
    }

    /**
     * True if the point is over the game view and not hidden by a panel.
     *
     * @param chatClickThrough true to count {@link #chatMessages} as game view, see {@link #isOverPanel(int, int, boolean)}
     */
    public boolean isInViewport(int x, int y, boolean chatClickThrough) {
        return isInside(viewport, x, y) && !isOverPanel(x, y, chatClickThrough);
    }

    /** True if the point is over the side panel, which a closed resizable side panel does not show. */
    public boolean isInInventory(int x, int y) {
        return !(resizable && ResizableSidebar.contentHidden()) && isInside(inventory, x, y);
    }

    /** True if the point is over the chatbox, which a collapsed chat does not show. */
    public boolean isInChatbox(int x, int y) {
        return !chatCollapsed && isInside(chatbox, x, y);
    }

    /** True if the point is over the place of a dialogue, which a collapsed chat does not show. */
    public boolean isInDialogue(int x, int y) {
        return !chatCollapsed && isInside(dialogue, x, y);
    }

    /** True if the point is over {@link #chatStrip} in the resizable layout, the only layout that can hide the chat. */
    public boolean isOverChatStrip(int x, int y) {
        return resizable && chatStrip.contains(x, y);
    }

    /** Same exclusive bounds the classic hit tests used. */
    private static boolean isInside(Rectangle r, int x, int y) {
        return x > r.x && y > r.y && x < r.x + r.width && y < r.y + r.height;
    }

    /** Left edge of the area a context menu was opened in, one of the AREA_ constants. */
    public int areaX(int area) {
        return area == AREA_INVENTORY ? inventory.x : area == AREA_CHATBOX ? chatbox.x : viewport.x;
    }

    /** Top edge of the area a context menu was opened in, one of the AREA_ constants. */
    public int areaY(int area) {
        return area == AREA_INVENTORY ? inventory.y : area == AREA_CHATBOX ? chatbox.y : viewport.y;
    }

    /**
     * @param resizable    true for the resizable mode
     * @param clientWidth  width of the window content
     * @param clientHeight height of the window content
     */
    public static ClientLayout create(boolean resizable, int clientWidth, int clientHeight) {
        return create(resizable, clientWidth, clientHeight, false);
    }

    /**
     * @param statusOrbs true to draw the status orbs beside the minimap
     */
    public static ClientLayout create(boolean resizable, int clientWidth, int clientHeight, boolean statusOrbs) {
        return create(resizable, clientWidth, clientHeight, statusOrbs, 0);
    }

    /**
     * @param chatShift how far the chat messages and buttons move down inside the chatbox block, see
     *                  {@link #chatShift}
     */
    public static ClientLayout create(boolean resizable, int clientWidth, int clientHeight, boolean statusOrbs,
                                      int chatShift) {
        return create(resizable, clientWidth, clientHeight, statusOrbs, chatShift, false);
    }

    /**
     * @param chatCollapsed true to hide the chat, see {@link #chatCollapsed}. The fixed layout ignores it.
     */
    public static ClientLayout create(boolean resizable, int clientWidth, int clientHeight, boolean statusOrbs,
                                      int chatShift, boolean chatCollapsed) {
        return new ClientLayout(resizable, clientWidth, clientHeight, statusOrbs, chatShift, chatCollapsed);
    }

    /** The same layout with the chat moved by another amount. */
    public ClientLayout withChatShift(int shift) {
        return shift == chatShift ? this : create(resizable, clientWidth, clientHeight, statusOrbs, shift, chatCollapsed);
    }
}
