import java.awt.Point;
import java.awt.Rectangle;
import java.io.IOException;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;

/**
 * Swaps the 377 interface art for the art of a newer game cache in a folder the player chooses.
 * <p>
 * The stone frame of the newer game is built from different pieces than the 377 frame, so it is first painted whole,
 * at the newer game's positions, into one 765x503 image. Two areas sit a few pixels further right in the 377 layout
 * (the minimap and the inventory), so their pieces are painted there and the stone beside them is widened to meet
 * them. The image is then cut along the 377 frame pieces, which keeps the 377 layout, its click areas and the
 * resizable layout's panels working unchanged. The newer chatbox gives the chat 21 more rows and its buttons fewer, so
 * the chat messages and buttons move down by {@link #CHAT_SHIFT} and the frame piece above them grows to match. The
 * resizable layout cuts the inventory block out of the newer game's resizable side panel (tab rows and pillars with
 * see-through gaps) instead, and its outline replaces the one traced from the 377 art. The newer tab stones, tab
 * icons and orbs are drawn at the newer game's positions, and interface icons are looked up by the sheet name and
 * index they have in the 377 media archive, which the newer cache names its single image groups after.
 * <p>
 * The 377 art is kept, so switching back restores it exactly.
 */
final class ModernSprites {

    static final int TABS = 14;
    private static final int WIDTH = ClientLayout.FIXED_WIDTH, HEIGHT = ClientLayout.FIXED_HEIGHT;
    private static final ClientLayout FIXED = ClientLayout.create(false, WIDTH, HEIGHT, false);
    /** Where the newer chatbox background's parchment ends; the chat messages end there too. */
    private static final int CHAT_TEXT_BOTTOM = 474;
    /** How far the chat messages and buttons move down with the newer art, see {@link ClientLayout#chatShift}. */
    static final int CHAT_SHIFT = CHAT_TEXT_BOTTOM - (FIXED.chatbox.y + FIXED.chatbox.height);
    /** The fixed layout with the chat moved for the newer art. */
    private static final ClientLayout MODERN = ClientLayout.create(false, WIDTH, HEIGHT, false, CHAT_SHIFT);

    /** Left and right edges of the seven stones in each tab row, the same in both rows. */
    private static final int[] STONE_LEFT = {522, 560, 593, 626, 659, 692, 725};
    private static final int[] STONE_RIGHT = {560, 593, 626, 659, 692, 725, 763};
    /** Left edge of the box each tab icon is drawn in. */
    private static final int[] ICON_LEFT = {526, 560, 593, 626, 659, 692, 726};
    /** The stones are 36 rows tall and the rows they sit in 37; the extra row also picks the stone above it. */
    private static final int TOP_ROW_Y = 168, BOTTOM_ROW_Y = 466, ROW_HEIGHT = 37;
    /** Frames of the stone highlight sheet, for the selected tab. */
    private static final int TOP_LEFT_STONE = 0, TOP_RIGHT_STONE = 1, BOTTOM_LEFT_STONE = 2, BOTTOM_RIGHT_STONE = 3,
            MIDDLE_STONE = 4;
    /** The 377 client draws no icon on this tab. */
    private static final int TAB_WITHOUT_ICON = 7;
    /** The purple book among the side icons, behind those of the tabs. */
    private static final int ANCIENT_MAGIC_ICON = 19;

    /** The chat mode buttons (public, private, trade) and the report button, left edge and width. */
    private static final int[] CHAT_BUTTON_LEFT = {6, 135, 275};
    private static final int CHAT_BUTTON_WIDTH = 98, REPORT_BUTTON_LEFT = 417, CHAT_BUTTON_Y = 481;
    private static final int CHAT_BUTTON_HEIGHT = 22;
    /** The rows of the fixed layout where the newer chat buttons take clicks. */
    static final int CHAT_BUTTON_TOP = CHAT_BUTTON_Y, CHAT_BUTTON_BOTTOM = CHAT_BUTTON_Y + CHAT_BUTTON_HEIGHT - 1;
    /** Columns at each end of a chat button that are kept when it is widened. */
    private static final int CHAT_BUTTON_CAP = 4;
    /** Text baselines in the chat buttons panel: the name and the mode of a mode button, and the report button. */
    static final int CHAT_NAME_Y = CHAT_BUTTON_Y + 10 - MODERN.chatButtons.y,
            CHAT_MODE_Y = CHAT_BUTTON_Y + 21 - MODERN.chatButtons.y, CHAT_REPORT_Y = CHAT_BUTTON_Y + 16 - MODERN.chatButtons.y;
    /** Where the stone strip under the chatbox starts in the fixed layout; above it is the chatbox background. */
    private static final int STONE_STRIP_Y = ClientLayout.MODERN_CHAT_STRIP_Y;
    /** The rows at the top of the chat buttons panel that show the bottom of the chatbox background. */
    static final int CHAT_BUTTONS_BACKGROUND_ROWS = STONE_STRIP_Y - MODERN.chatButtons.y;
    /** The rows at the top of the bottom tab panel's chatbox corner that show the chatbox border. */
    static final int CHAT_CORNER_BACKGROUND_ROWS = STONE_STRIP_Y - FIXED.tabIconsBottom.y;

    /*
     * The newer resizable side panel, placed in the 249x343 inventory block: its tab rows where the fixed layout's
     * stones are, so tab positions and clicks are the same in both layouts, and its pillars against the 377
     * inventory, which is 6 pixels right of the newer one. The background is tiled around the inventory.
     */
    private static final int SIDE_ROWS_X = 6, SIDE_TOP_ROW_Y = 8, SIDE_BOTTOM_ROW_Y = 306;
    private static final int SIDE_LEFT_PILLAR_X = 14, SIDE_RIGHT_PILLAR_X = 223, SIDE_PILLAR_Y = 45;
    private static final int SIDE_BACKGROUND_X = 32, SIDE_BACKGROUND_Y = 35, SIDE_BACKGROUND_WIDTH = 200,
            SIDE_BACKGROUND_HEIGHT = 281;

    private OsrsSpriteCache cache;
    private Art classic;
    private Art modernFixed;
    private Art modernResizable;
    /** The outline of the newer resizable side panel, in {@link ResizableSidebar#useRows(int[][])} form. */
    private int[][] sidebarRows;
    private IndexedSprite dialogueBackground;
    private boolean resizable;
    private final IndexedSprite[] tabStones = new IndexedSprite[TABS];
    private final IndexedSprite[] tabIcons = new IndexedSprite[TABS];
    /** The magic tab's icon while the ancient spellbook is open in it, or null when the cache lacks it. */
    private IndexedSprite ancientMagicIcon;
    private StatusOrbs.Artwork orbs;
    /** The XP drops button's sprites in {@link MinimapButton} order, or null when the cache lacks them. */
    private RgbSprite[] xpButton;
    /** The experience counter's sprites, see {@link XpCounter#ART_COUNT}, or null when the cache lacks one. */
    private RgbSprite[] xpCounter;
    /** The world map button's sprites in {@link MinimapButton} order, or null when the cache lacks them. */
    private RgbSprite[] worldMapButton;
    /** The bank's bottom row buttons and icons, see {@link BankButtons#ART_COUNT}, or null when the cache lacks one. */
    private RgbSprite[] bankButtons;
    /** The equipment tab buttons' art, see {@link EquipmentButtons#ART_COUNT}, or null when the cache lacks one. */
    private RgbSprite[] equipmentButtons;
    /** The auto retaliate icon while it is off and on, see {@link CombatPanel}, or null when the cache lacks one. */
    private RgbSprite[] autoRetaliate;
    /** The newer interface sprites read so far by sheet and index, null for those the newer cache lacks. */
    private final Map<String, RgbSprite> interfaceSprites = new HashMap<>();
    /** What each 377 interface sprite seen so far is drawn as. */
    private final Map<RgbSprite, RgbSprite> drawnSprites = new HashMap<>();
    private boolean active;

    /**
     * The sprites that differ between the two looks, and the pixels of the nine stone frame pieces. The piece above
     * the chatbox is a producer of its own, because the newer one is taller.
     */
    private static final class Art {
        IndexedSprite inventory, chatbox, minimap, chatButtons, bottomTabs, topTabs;
        RgbSprite compass;
        JagImageProducer chatboxTop;
        int[][] frame;

        static Art capture(client game) {
            Art art = new Art();
            art.inventory = game.aClass50_Sub1_Sub1_Sub3_1185;
            art.chatbox = game.aClass50_Sub1_Sub1_Sub3_1187;
            art.minimap = game.mapback_1186;
            art.chatButtons = game.aClass50_Sub1_Sub1_Sub3_965;
            art.bottomTabs = game.aClass50_Sub1_Sub1_Sub3_966;
            art.topTabs = game.aClass50_Sub1_Sub1_Sub3_967;
            art.compass = game.rbgSprite_compass_1116;
            art.chatboxTop = game.uiSideChatboxTop;
            JagImageProducer[] pieces = framePieces(game);
            art.frame = new int[pieces.length][];
            for (int i = 0; i < pieces.length; i++) art.frame[i] = pieces[i].pixels.clone();
            return art;
        }

        void applyTo(client game) {
            game.aClass50_Sub1_Sub1_Sub3_1185 = inventory;
            game.aClass50_Sub1_Sub1_Sub3_1187 = chatbox;
            game.mapback_1186 = minimap;
            game.aClass50_Sub1_Sub1_Sub3_965 = chatButtons;
            game.aClass50_Sub1_Sub1_Sub3_966 = bottomTabs;
            game.aClass50_Sub1_Sub1_Sub3_967 = topTabs;
            game.rbgSprite_compass_1116 = compass;
            game.uiSideChatboxTop = chatboxTop;
            JagImageProducer[] pieces = framePieces(game);
            for (int i = 0; i < pieces.length; i++) {
                System.arraycopy(frame[i], 0, pieces[i].pixels, 0, frame[i].length);
            }
        }
    }

    /** A frame of a sprite group. */
    private static final class Found {
        final OsrsSprite sprite;
        final int frame;

        Found(OsrsSprite sprite, int frame) {
            this.sprite = sprite;
            this.frame = frame;
        }
    }

    boolean active() {
        return active;
    }

    /**
     * Reads the newer art the first time, then draws with it. Call on the game thread after the media is unpacked.
     *
     * @return null when the newer art is now drawn, otherwise why it could not be read
     */
    String enable(client game, Path cacheDirectory, boolean resizableLayout) {
        if (active) return null;
        try {
            if (cache == null) cache = OsrsSpriteCache.open(cacheDirectory);
            if (classic == null) classic = Art.capture(game);
            if (modernFixed == null) build(game);
        } catch (IOException | RuntimeException exception) {
            closeCache();
            String reason = exception.getMessage() == null ? exception.toString() : exception.getMessage();
            return "No newer sprites in " + cacheDirectory + ": " + reason;
        }
        resizable = resizableLayout;
        (resizable ? modernResizable : modernFixed).applyTo(game);
        active = true;
        return null;
    }

    /**
     * Puts in the newer art made for a layout, since the resizable side panel differs from the fixed one.
     *
     * @return true when the art changed
     */
    boolean useLayout(client game, boolean resizableLayout) {
        if (!active || resizable == resizableLayout) return false;
        resizable = resizableLayout;
        (resizable ? modernResizable : modernFixed).applyTo(game);
        return true;
    }

    /** The background of {@link ClientLayout#dialogue}, which is the chatbox's own one while the 377 art is drawn. */
    IndexedSprite dialogueBackground(IndexedSprite chatbox) {
        return active ? dialogueBackground : chatbox;
    }

    /** How far the chat moves down while the newer art is drawn, see {@link ClientLayout#chatShift}. */
    int chatShift() {
        return active ? CHAT_SHIFT : 0;
    }

    /** The outline of the newer resizable side panel, or null while the 377 art is drawn. */
    int[][] sidebarRows() {
        return active ? sidebarRows : null;
    }

    /** Draws with the 377 art again. */
    void disable(client game) {
        if (!active) return;
        classic.applyTo(game);
        active = false;
        closeCache();
    }

    /** The newer orb sprites, or null when the 377 art is drawn or the cache lacks them. */
    StatusOrbs.Artwork orbArtwork() {
        return active ? orbs : null;
    }

    /** The newer XP drops button sprites, or null when the 377 art is drawn or the cache lacks them. */
    RgbSprite[] xpButtonArtwork() {
        return active ? xpButton : null;
    }

    /** The newer experience counter sprites, or null when the 377 art is drawn or the cache lacks them. */
    RgbSprite[] xpCounterArtwork() {
        return active ? xpCounter : null;
    }

    /** The newer world map button sprites, or null when the 377 art is drawn or the cache lacks them. */
    RgbSprite[] worldMapButtonArtwork() {
        return active ? worldMapButton : null;
    }

    /** The newer bank button sprites, or null when the 377 art is drawn or the cache lacks them. */
    RgbSprite[] bankButtonArtwork() {
        return active ? bankButtons : null;
    }

    /** The newer equipment tab button sprites, or null when the 377 art is drawn or the cache lacks them. */
    RgbSprite[] equipmentButtonArtwork() {
        return active ? equipmentButtons : null;
    }

    /** The newer auto retaliate icons (off, on), or null when the 377 art is drawn or the cache lacks them. */
    RgbSprite[] autoRetaliateArtwork() {
        return active ? autoRetaliate : null;
    }

    /** The stone highlight of a selected tab. */
    IndexedSprite tabStone(int tab) {
        return tabStones[tab];
    }

    /** The icon of a tab, or null when the tab has none. */
    IndexedSprite tabIcon(int tab) {
        return tabIcons[tab];
    }

    /** The magic tab's icon for the ancient spellbook, or null when the cache lacks it. */
    IndexedSprite ancientMagicIcon() {
        return ancientMagicIcon;
    }

    /** Where a tab's stone highlight is drawn in its tab panel. */
    int tabStoneX(int tab) {
        return STONE_LEFT[tab % 7] - tabPanel(tab).x;
    }

    /** Where a tab's icon is drawn in its tab panel. */
    int tabIconX(int tab) {
        return ICON_LEFT[tab % 7] - tabPanel(tab).x;
    }

    /** The top of a tab's stone and icon in its tab panel. */
    int tabY(int tab) {
        return (tab < 7 ? TOP_ROW_Y : BOTTOM_ROW_Y) - tabPanel(tab).y;
    }

    /** The middle of a tab's stone in the fixed layout, across. */
    static int tabStoneCentreX(int tab) {
        return (STONE_LEFT[tab % 7] + STONE_RIGHT[tab % 7]) / 2;
    }

    private static Rectangle tabPanel(int tab) {
        return tab < 7 ? FIXED.tabIconsTop : FIXED.tabIconsBottom;
    }

    /**
     * Finds the tab whose stone is under a point of the fixed layout.
     *
     * @return the tab, or -1
     */
    static int tabAt(int x, int y) {
        int row;
        if (y >= TOP_ROW_Y && y < TOP_ROW_Y + ROW_HEIGHT) {
            row = 0;
        } else if (y >= BOTTOM_ROW_Y && y < BOTTOM_ROW_Y + ROW_HEIGHT) {
            row = 7;
        } else {
            return -1;
        }
        for (int column = 0; column < 7; column++) {
            if (x >= STONE_LEFT[column] && x < STONE_RIGHT[column]) return row + column;
        }
        return -1;
    }

    /** True for the chat buttons panel pixels that show the chatbox background rather than the buttons. */
    static boolean[] chatButtonsBackground(int width, int height) {
        boolean[] mask = new boolean[width * height];
        java.util.Arrays.fill(mask, 0, Math.min(height, CHAT_BUTTONS_BACKGROUND_ROWS) * width, true);
        return mask;
    }

    /**
     * Finds the newer version of an interface sprite read from the 377 media archive, centred where the 377 sprite
     * was drawn when the two differ in size.
     *
     * @return the newer sprite, or the given one when the 377 art is drawn or the newer cache has no match
     */
    RgbSprite interfaceSprite(RgbSprite sprite) {
        if (!active || sprite == null || sprite.archiveName == null) return sprite;
        // sprites compare by identity, so this lookup costs nothing per frame; a sprite without a match maps to itself
        RgbSprite known = drawnSprites.get(sprite);
        if (known != null) return known;
        String key = sprite.archiveName + "," + sprite.archiveIndex;
        RgbSprite replacement = interfaceSprites.get(key);
        if (replacement == null && !interfaceSprites.containsKey(key)) {
            replacement = readInterfaceSprite(sprite);
            interfaceSprites.put(key, replacement);
        }
        RgbSprite drawn = replacement == null ? sprite : replacement;
        drawnSprites.put(sprite, drawn);
        return drawn;
    }

    private RgbSprite readInterfaceSprite(RgbSprite original) {
        try {
            Found found = find(cache, original.archiveName, original.archiveIndex);
            if (found == null) return null;
            RgbSprite sprite = found.sprite.toRgbSprite(found.frame);
            sprite.attrib_492 += (original.width_1494 - sprite.width_1494) / 2;
            sprite.attrib_1493 += (original.height_1495 - sprite.height_1495) / 2;
            sprite.width_1494 = original.width_1494;
            sprite.height_1495 = original.height_1495;
            return sprite;
        } catch (IOException | RuntimeException exception) {
            System.err.println("Unable to read the newer sprite " + original.archiveName + "," + original.archiveIndex
                    + ": " + exception.getMessage());
            return null;
        }
    }

    private void build(client game) throws IOException {
        int[] canvas = paintFrame(cache);
        int[] resizableCanvas = paintResizableSidebar(cache, canvas);
        Found compass = find(cache, "compass", 0);
        RgbSprite compassSprite = compass == null ? game.rbgSprite_compass_1116 : compass.sprite.toRgbSprite(compass.frame);
        JagImageProducer chatboxTop = newProducer(game, classic.chatboxTop.width, classic.chatboxTop.height + CHAT_SHIFT);
        Art fixedArt = cut(canvas, game, chatboxTop, compassSprite);
        Art resizableArt = cut(resizableCanvas, game, chatboxTop, compassSprite);
        IndexedSprite dialogueArt = indexed(canvas, MODERN.dialogue);
        int[][] rows = outlineRows(resizableCanvas, FIXED.inventoryBlock);

        IndexedSprite[] stones = new IndexedSprite[TABS], icons = new IndexedSprite[TABS];
        for (int tab = 0; tab < TABS; tab++) {
            int column = tab % 7;
            int stone = column == 0 ? (tab < 7 ? TOP_LEFT_STONE : BOTTOM_LEFT_STONE)
                    : column == 6 ? (tab < 7 ? TOP_RIGHT_STONE : BOTTOM_RIGHT_STONE) : MIDDLE_STONE;
            Found highlight = require(cache, "side_stone_highlights", stone);
            stones[tab] = highlight.sprite.toIndexedSprite(highlight.frame);
            if (tab != TAB_WITHOUT_ICON) {
                Found icon = require(cache, "side_icons", tab);
                icons[tab] = icon.sprite.toIndexedSprite(icon.frame);
            }
        }
        Found ancientMagic = find(cache, "side_icons", ANCIENT_MAGIC_ICON);
        IndexedSprite ancientMagicArt = ancientMagic == null ? null : ancientMagic.sprite.toIndexedSprite(ancientMagic.frame);
        StatusOrbs.Artwork orbArt = readOrbs(cache);
        RgbSprite[] xpButtonArt = readXpButton(cache);
        RgbSprite[] xpCounterArt = readXpCounter(cache);
        RgbSprite[] worldMapButtonArt = readWorldMapButton(cache);
        RgbSprite[] bankButtonArt = readBankButtons(cache);
        RgbSprite[] equipmentButtonArt = readEquipmentButtons(cache);
        RgbSprite[] autoRetaliateArt = readAutoRetaliate(cache);
        // everything is read before anything is kept, so a cache that lacks a sprite leaves no half built art
        System.arraycopy(stones, 0, tabStones, 0, TABS);
        System.arraycopy(icons, 0, tabIcons, 0, TABS);
        ancientMagicIcon = ancientMagicArt;
        orbs = orbArt;
        xpButton = xpButtonArt;
        xpCounter = xpCounterArt;
        worldMapButton = worldMapButtonArt;
        bankButtons = bankButtonArt;
        equipmentButtons = equipmentButtonArt;
        autoRetaliate = autoRetaliateArt;
        sidebarRows = rows;
        dialogueBackground = dialogueArt;
        modernResizable = resizableArt;
        modernFixed = fixedArt;
    }

    /** Cuts one painted frame along the 377 pieces, at their places for the newer chat. */
    private static Art cut(int[] canvas, client game, JagImageProducer chatboxTop, RgbSprite compass) {
        Art art = new Art();
        art.inventory = indexed(canvas, MODERN.inventory);
        art.chatbox = indexed(canvas, MODERN.chatbox);
        art.minimap = indexed(canvas, MODERN.minimap);
        art.chatButtons = indexed(canvas, MODERN.chatButtons);
        art.bottomTabs = indexed(canvas, MODERN.tabIconsBottom);
        art.topTabs = indexed(canvas, MODERN.tabIconsTop);
        art.compass = compass;
        art.chatboxTop = chatboxTop;
        JagImageProducer[] pieces = framePieces(game);
        pieces[CHATBOX_TOP_PIECE] = chatboxTop;
        Point[] origins = frameOrigins();
        art.frame = new int[pieces.length][];
        for (int i = 0; i < pieces.length; i++) {
            art.frame[i] = rgb(canvas, origins[i].x, origins[i].y, pieces[i].width, pieces[i].height);
        }
        return art;
    }

    /**
     * Makes an image producer for a frame piece. Its constructor makes it the drawing target, so the target is put
     * back afterwards.
     */
    private static JagImageProducer newProducer(client game, int width, int height) {
        int[] pixels = Drawable.pixels;
        int drawWidth = Drawable.width, drawHeight = Drawable.height;
        int startX = Drawable.startX, startY = Drawable.startY, endX = Drawable.endX, endY = Drawable.endY;
        int lastPixelX = Drawable.lastPixelX, halfWidthX = Drawable.halfWidthX, halfHeightY = Drawable.halfHeightY;
        InterfaceRaster raster = Drawable.interfaceRaster;
        JagImageProducer producer = new JagImageProducer(width, height, game.getParentComponent());
        Drawable.pixels = pixels;
        Drawable.width = drawWidth;
        Drawable.height = drawHeight;
        Drawable.startX = startX;
        Drawable.startY = startY;
        Drawable.endX = endX;
        Drawable.endY = endY;
        Drawable.lastPixelX = lastPixelX;
        Drawable.halfWidthX = halfWidthX;
        Drawable.halfHeightY = halfHeightY;
        Drawable.interfaceRaster = raster;
        return producer;
    }

    /**
     * Paints the newer resizable side panel over a copy of the fixed frame, in place of the fixed inventory block:
     * the background, the pillars, then the two tab rows. Their see-through gaps stay see-through.
     */
    static int[] paintResizableSidebar(OsrsSpriteCache cache, int[] fixedCanvas) throws IOException {
        int[] canvas = fixedCanvas.clone();
        Rectangle block = FIXED.inventoryBlock;
        for (int y = block.y; y < block.y + block.height; y++) {
            java.util.Arrays.fill(canvas, block.x + y * WIDTH, block.x + block.width + y * WIDTH, 0);
        }
        Found background = require(cache, "tradebacking_dark", 0);
        paintTiled(canvas, background, block.x + SIDE_BACKGROUND_X, block.y + SIDE_BACKGROUND_Y,
                SIDE_BACKGROUND_WIDTH, SIDE_BACKGROUND_HEIGHT);
        paint(canvas, require(cache, "osrs_stretch_side_columns", 0), block.x + SIDE_LEFT_PILLAR_X, block.y + SIDE_PILLAR_Y);
        paint(canvas, require(cache, "osrs_stretch_side_columns", 1), block.x + SIDE_RIGHT_PILLAR_X, block.y + SIDE_PILLAR_Y);
        paint(canvas, require(cache, "osrs_stretch_side_topbottom", 1), block.x + SIDE_ROWS_X, block.y + SIDE_BOTTOM_ROW_Y);
        paint(canvas, require(cache, "osrs_stretch_side_topbottom", 0), block.x + SIDE_ROWS_X, block.y + SIDE_TOP_ROW_Y);
        return canvas;
    }

    /** The drawn runs of each row of an area of a painted frame, relative to the area. */
    static int[][] outlineRows(int[] canvas, Rectangle area) {
        int[][] rows = new int[area.height][];
        int[] runs = new int[area.width + 1];
        for (int y = 0; y < area.height; y++) {
            int count = 0;
            boolean inside = false;
            for (int x = 0; x <= area.width; x++) {
                boolean drawn = x < area.width && OsrsSprite.opaque(canvas[area.x + x + (area.y + y) * WIDTH]);
                if (drawn != inside) {
                    runs[count++] = x;
                    inside = drawn;
                }
            }
            if (count > 0) rows[y] = java.util.Arrays.copyOf(runs, count);
        }
        return rows;
    }

    /**
     * Paints the newer stone frame into one image, at the newer positions except where the 377 layout differs.
     */
    static int[] paintFrame(OsrsSpriteCache cache) throws IOException {
        int[] canvas = new int[WIDTH * HEIGHT];
        paint(canvas, require(cache, "main_top", 0), 0, 0);
        paint(canvas, require(cache, "mini_topright", 0), 717, 0);
        paint(canvas, require(cache, "backleft1", 0), 0, 4);
        paint(canvas, require(cache, "mini_bottom", 0), 516, 160);
        // the 377 minimap is 5 pixels right of the newer one, so the stone on its left is painted twice to reach it
        Found miniLeft = require(cache, "mini_left", 0);
        paint(canvas, miniLeft, 516, 4);
        paint(canvas, miniLeft, FIXED.minimap.x - miniLeft.sprite.maxWidth, 4);
        paint(canvas, require(cache, "mini_right", 0), FIXED.minimap.x + FIXED.minimap.width, 4);
        paint(canvas, require(cache, "fixed_minimap_cover", 0), FIXED.minimap.x, FIXED.minimap.y);

        paint(canvas, require(cache, "chat_background", 0), 0, 338);
        paint(canvas, require(cache, "main_stones_bottom", 0), 0, STONE_STRIP_Y);
        Found chatButton = require(cache, "chat_tab_button", 0);
        for (int left : CHAT_BUTTON_LEFT) paintWidened(canvas, chatButton, left, CHAT_BUTTON_Y, CHAT_BUTTON_WIDTH);
        paint(canvas, require(cache, "report_button", 0), REPORT_BUTTON_LEFT, CHAT_BUTTON_Y);

        // the 377 inventory is 6 pixels right of the newer one: its left stone column is widened the same way, and
        // the right column starts where the inventory ends
        Found left1 = require(cache, "side_background_left1", 0), left2 = require(cache, "side_background_left2", 0);
        paint(canvas, left1, 516, 205);
        paint(canvas, left1, FIXED.inventory.x - left1.sprite.maxWidth, 205);
        paint(canvas, left2, 519, 338);
        paint(canvas, left2, FIXED.inventory.x - left2.sprite.maxWidth, 338);
        paint(canvas, require(cache, "side_background_right", 0), FIXED.inventory.x + FIXED.inventory.width, 205);
        paint(canvas, require(cache, "side_background_bottom", 0), 519, 466);
        paint(canvas, require(cache, "side_background_top", 0), 516, 167);
        paint(canvas, require(cache, "side_background", 0), FIXED.inventory.x, FIXED.inventory.y);
        return canvas;
    }

    static StatusOrbs.Artwork readOrbs(OsrsSpriteCache cache) throws IOException {
        StatusOrbs.Artwork art = new StatusOrbs.Artwork();
        art.frame = rgbSprite(cache, "orb_frame", 0);
        art.hoveredFrame = rgbSprite(cache, "orb_frame", 1);
        art.empty = rgbSprite(cache, "orb_filler", 0);
        // frame 2 is the green poisoned hitpoints filler and 8 the dark green one of venom (3 looks like disease)
        art.poisonedFiller = rgbSprite(cache, "orb_filler", 2);
        art.venomedFiller = rgbSprite(cache, "orb_filler", 8);
        int[] fillers = {1, 4, 5, 9}, activeFillers = {-1, 7, 6, 10}, icons = {0, 1, 2, 6}, activeIcons = {-1, -1, 3, -1};
        for (int orb = 0; orb < StatusOrbs.COUNT; orb++) {
            art.filler[orb] = rgbSprite(cache, "orb_filler", fillers[orb]);
            art.activeFiller[orb] = activeFillers[orb] < 0 ? null : rgbSprite(cache, "orb_filler", activeFillers[orb]);
            art.icon[orb] = rgbSprite(cache, "orb_icon", icons[orb]);
            art.activeIcon[orb] = activeIcons[orb] < 0 ? null : rgbSprite(cache, "orb_icon", activeIcons[orb]);
        }
        return art.complete() ? art : null;
    }

    /**
     * Reads the four sprites of the XP drops button ({@code orb_xp} 0 to 3: plain, switched on, hovered, switched on
     * and hovered).
     *
     * @return the sprites in {@link MinimapButton} order, or null when the cache lacks the plain one
     */
    static RgbSprite[] readXpButton(OsrsSpriteCache cache) throws IOException {
        RgbSprite[] sprites = new RgbSprite[4];
        for (int state = 0; state < sprites.length; state++) sprites[state] = rgbSprite(cache, "orb_xp", state);
        return sprites[MinimapButton.PLAIN] == null ? null : sprites;
    }

    /**
     * Reads the stone the experience counter is filled with ({@code tradebacking}) and its total experience icon
     * ({@code staticons2,7}).
     *
     * @return the sprites in {@link XpCounter} order, or null when the cache lacks one of them
     */
    static RgbSprite[] readXpCounter(OsrsSpriteCache cache) throws IOException {
        RgbSprite[] sprites = new RgbSprite[XpCounter.ART_COUNT];
        sprites[XpCounter.STONE] = rgbSprite(cache, "tradebacking", 0);
        sprites[XpCounter.TOTAL_ICON] = rgbSprite(cache, "staticons2", 7);
        return sprites[XpCounter.STONE] == null || sprites[XpCounter.TOTAL_ICON] == null ? null : sprites;
    }

    /**
     * Builds the world map button from the newer game's world map orb: the 30 pixel {@code ring_30} with the 22 pixel
     * {@code worldmap_icon} globe in its middle, frame 0 plain and frame 1 hovered. The orb has no switched on look, so
     * the plain and hovered pictures also stand for the switched on states.
     *
     * @return the sprites in {@link MinimapButton} order, or null when the cache lacks the ring or the plain globe
     */
    static RgbSprite[] readWorldMapButton(OsrsSpriteCache cache) throws IOException {
        RgbSprite ring = rgbSprite(cache, "ring_30", 0);
        RgbSprite globe = rgbSprite(cache, "worldmap_icon", 0), hoveredGlobe = rgbSprite(cache, "worldmap_icon", 1);
        if (ring == null || globe == null) return null;
        RgbSprite plain = layered(ring, globe);
        RgbSprite hovered = hoveredGlobe == null ? plain : layered(ring, hoveredGlobe);
        return new RgbSprite[] {plain, plain, hovered, hovered};
    }

    /** A copy of a sprite with another drawn over its middle, both whole frames of the same kind as {@code rgbSprite}. */
    static RgbSprite layered(RgbSprite under, RgbSprite over) {
        RgbSprite result = new RgbSprite(under.width_1490, under.height_1491);
        System.arraycopy(under.pixels_1489, 0, result.pixels_1489, 0, under.width_1490 * under.height_1491);
        int left = (under.width_1490 - over.width_1490) / 2, top = (under.height_1491 - over.height_1491) / 2;
        for (int y = 0; y < over.height_1491; y++) {
            for (int x = 0; x < over.width_1490; x++) {
                int colour = over.pixels_1489[x + y * over.width_1490];
                int targetX = left + x, targetY = top + y;
                if (colour != 0 && targetX >= 0 && targetY >= 0 && targetX < result.width_1490
                        && targetY < result.height_1491) {
                    result.pixels_1489[targetX + targetY * result.width_1490] = colour;
                }
            }
        }
        result.attrib_492 = under.attrib_492;
        result.attrib_1493 = under.attrib_1493;
        return result;
    }

    /**
     * Reads the bank's bottom row art: the button ({@code miscgraphics,0}), the switched on button
     * ({@code miscgraphics,9}), and the deposit inventory, deposit worn items, search and placeholder icons
     * ({@code bankbuttons} 0, 1, 2 and 7).
     *
     * @return the sprites in {@link BankButtons#ART_COUNT} order, or null when the cache lacks any of them
     */
    static RgbSprite[] readBankButtons(OsrsSpriteCache cache) throws IOException {
        RgbSprite[] sprites = {rgbSprite(cache, "miscgraphics", 0), rgbSprite(cache, "miscgraphics", 9),
                rgbSprite(cache, "bankbuttons", 0), rgbSprite(cache, "bankbuttons", 1),
                rgbSprite(cache, "bankbuttons", 2), rgbSprite(cache, "bankbuttons", 7)};
        for (RgbSprite sprite : sprites) {
            if (sprite == null) return null;
        }
        return sprites;
    }

    /**
     * Reads the equipment tab buttons' art: the stone button border ({@code v2_stone_button} 0 to 7), the border of a
     * hovered button ({@code v2_stone_button_in} 0 to 7), and the items kept on death and guide prices icons
     * ({@code options_icons} 18 and 28).
     *
     * @return the sprites in {@link EquipmentButtons#ART_COUNT} order, or null when the cache lacks any of them
     */
    static RgbSprite[] readEquipmentButtons(OsrsSpriteCache cache) throws IOException {
        RgbSprite[] sprites = new RgbSprite[EquipmentButtons.ART_COUNT];
        for (int piece = 0; piece < EquipmentButtons.BORDER_PIECES; piece++) {
            sprites[EquipmentButtons.ART_BORDER + piece] = rgbSprite(cache, "v2_stone_button", piece);
            sprites[EquipmentButtons.ART_HOVERED_BORDER + piece] = rgbSprite(cache, "v2_stone_button_in", piece);
        }
        sprites[EquipmentButtons.ART_ICONS + EquipmentButtons.ITEMS_KEPT_ON_DEATH] = rgbSprite(cache, "options_icons", 18);
        sprites[EquipmentButtons.ART_ICONS + EquipmentButtons.GUIDE_PRICES] = rgbSprite(cache, "options_icons", 28);
        for (RgbSprite sprite : sprites) {
            if (sprite == null) return null;
        }
        return sprites;
    }

    /**
     * Reads the auto retaliate icons ({@code combat_autoretaliate} 0 while it is off and 1 while it is on).
     *
     * @return the two sprites, or null when the cache lacks either
     */
    static RgbSprite[] readAutoRetaliate(OsrsSpriteCache cache) throws IOException {
        RgbSprite off = rgbSprite(cache, "combat_autoretaliate", 0), on = rgbSprite(cache, "combat_autoretaliate", 1);
        return off == null || on == null ? null : new RgbSprite[] {off, on};
    }

    private static RgbSprite rgbSprite(OsrsSpriteCache cache, String name, int index) throws IOException {
        Found found = find(cache, name, index);
        return found == null ? null : found.sprite.toRgbSprite(found.frame);
    }

    private static Found require(OsrsSpriteCache cache, String name, int index) throws IOException {
        Found found = find(cache, name, index);
        if (found == null) throw new IOException("the cache has no " + name + " sprite");
        return found;
    }

    /**
     * Finds image {@code index} of a sheet: a group named {@code name,index}, or else that frame of a group named
     * {@code name}.
     */
    private static Found find(OsrsSpriteCache cache, String name, int index) throws IOException {
        if (cache == null) return null;
        OsrsSprite sprite = cache.sprite(name + "," + index);
        if (sprite != null) return new Found(sprite, 0);
        sprite = cache.sprite(name);
        if (sprite != null && index < sprite.frames.length && sprite.frames[index].width > 0) return new Found(sprite, index);
        return null;
    }

    private void closeCache() {
        if (cache == null) return;
        try {
            cache.close();
        } catch (IOException ignored) {
            // Read only files; nothing is lost.
        }
        cache = null;
    }

    /** Where the piece above the chatbox is in {@link #framePieces(client)}. */
    private static final int CHATBOX_TOP_PIECE = 2;

    /** The nine stone frame pieces of the fixed layout, in the order of {@link #frameOrigins()}. */
    private static JagImageProducer[] framePieces(client game) {
        return new JagImageProducer[] {game.aClass18_910, game.aClass18_906, game.uiSideChatboxTop,
                game.uiSideChatboxLeft, game.uiSideChatboxRight, game.uiSideMinimapLeft, game.uiSideMinimapRight,
                game.uiSideRockLeft1, game.uiSideRockRight1};
    }

    private static Point[] frameOrigins() {
        return new Point[] {MODERN.frameTopEdge, MODERN.frameLeftEdge, MODERN.frameChatboxTop, MODERN.frameChatboxLeft,
                MODERN.frameChatboxRight, MODERN.frameMinimapLeft, MODERN.frameMinimapRight, MODERN.frameRockLeft,
                MODERN.frameRockRight};
    }

    private static void paint(int[] canvas, Found found, int x, int y) {
        OsrsSprite.Frame frame = found.sprite.frames[found.frame];
        for (int row = 0; row < frame.height; row++) {
            int targetY = y + frame.offsetY + row;
            if (targetY < 0 || targetY >= HEIGHT) continue;
            for (int column = 0; column < frame.width; column++) {
                int targetX = x + frame.offsetX + column;
                if (targetX < 0 || targetX >= WIDTH) continue;
                int index = targetX + targetY * WIDTH;
                canvas[index] = over(frame.argb[column + row * frame.width], canvas[index]);
            }
        }
    }

    /** Paints a button wider than it is drawn, keeping its rounded ends and stretching the middle. */
    private static void paintWidened(int[] canvas, Found found, int x, int y, int width) {
        OsrsSprite sprite = found.sprite;
        OsrsSprite.Frame frame = sprite.frames[found.frame];
        int[] box = new int[sprite.maxWidth * sprite.maxHeight];
        for (int row = 0; row < frame.height; row++) {
            for (int column = 0; column < frame.width; column++) {
                box[frame.offsetX + column + (frame.offsetY + row) * sprite.maxWidth] = frame.argb[column + row * frame.width];
            }
        }
        int sourceMiddle = sprite.maxWidth - 2 * CHAT_BUTTON_CAP, targetMiddle = width - 2 * CHAT_BUTTON_CAP;
        for (int column = 0; column < width; column++) {
            int source;
            if (column < CHAT_BUTTON_CAP) {
                source = column;
            } else if (column >= width - CHAT_BUTTON_CAP) {
                source = sprite.maxWidth - (width - column);
            } else {
                source = CHAT_BUTTON_CAP + (column - CHAT_BUTTON_CAP) * sourceMiddle / targetMiddle;
            }
            int targetX = x + column;
            if (targetX < 0 || targetX >= WIDTH) continue;
            for (int row = 0; row < sprite.maxHeight; row++) {
                int targetY = y + row;
                if (targetY < 0 || targetY >= HEIGHT) continue;
                int index = targetX + targetY * WIDTH;
                canvas[index] = over(box[source + row * sprite.maxWidth], canvas[index]);
            }
        }
    }

    /** Paints a sprite repeatedly to fill an area, starting at its top left corner. */
    private static void paintTiled(int[] canvas, Found found, int x, int y, int width, int height) {
        OsrsSprite sprite = found.sprite;
        OsrsSprite.Frame frame = sprite.frames[found.frame];
        for (int row = 0; row < height; row++) {
            int sourceY = row % sprite.maxHeight - frame.offsetY;
            int targetY = y + row;
            if (sourceY < 0 || sourceY >= frame.height || targetY < 0 || targetY >= HEIGHT) continue;
            for (int column = 0; column < width; column++) {
                int sourceX = column % sprite.maxWidth - frame.offsetX;
                int targetX = x + column;
                if (sourceX < 0 || sourceX >= frame.width || targetX < 0 || targetX >= WIDTH) continue;
                int index = targetX + targetY * WIDTH;
                canvas[index] = over(frame.argb[sourceX + sourceY * frame.width], canvas[index]);
            }
        }
    }

    /** Draws an ARGB colour over another. */
    static int over(int source, int target) {
        int sourceAlpha = source >>> 24;
        if (sourceAlpha == 255) return source;
        if (sourceAlpha == 0) return target;
        int targetAlpha = (target >>> 24) * (255 - sourceAlpha) / 255;
        int alpha = sourceAlpha + targetAlpha;
        int colour = alpha << 24;
        for (int shift = 0; shift <= 16; shift += 8) {
            int channel = ((source >> shift & 0xff) * sourceAlpha + (target >> shift & 0xff) * targetAlpha) / alpha;
            colour |= channel << shift;
        }
        return colour;
    }

    /** Copies part of the image as plain colours, black where nothing was painted. */
    private static int[] rgb(int[] canvas, int x, int y, int width, int height) {
        int[] pixels = new int[width * height];
        for (int row = 0; row < height; row++) {
            for (int column = 0; column < width; column++) {
                int sourceX = x + column, sourceY = y + row;
                if (sourceX >= WIDTH || sourceY >= HEIGHT) continue;
                int argb = canvas[sourceX + sourceY * WIDTH];
                pixels[column + row * width] = OsrsSprite.opaque(argb) ? argb & 0xffffff : 0;
            }
        }
        return pixels;
    }

    /** Copies part of the image as an indexed sprite, see-through where nothing was painted. */
    private static IndexedSprite indexed(int[] canvas, Rectangle area) {
        int[] argb = new int[area.width * area.height];
        // the moved chat buttons panel reaches past the bottom of the frame; those rows stay see-through
        for (int row = 0; row < area.height && area.y + row < HEIGHT; row++) {
            System.arraycopy(canvas, area.x + (area.y + row) * WIDTH, argb, row * area.width, area.width);
        }
        return OsrsSprite.Palette.indexed(argb, area.width, area.height, area.width, area.height, 0, 0);
    }
}
