/**
 * The bank tabs and placeholders of the newer game, drawn by the client on the 377 bank, whose interface has no
 * widgets for them.
 * <p>
 * The server keeps the tabs as runs of bank slots, tab 1 first, and sends their sizes, the placeholder setting and the
 * tab it puts new items in as the amounts of a virtual item container ({@link #LAYOUT_WIDGET}). Only a server that has seen
 * {@link #LAYOUT_CLIENT_BUTTON} sends it, and the tab row appears once it arrives. While it is shown the bank's item
 * grid moves down by {@link #ROW_HEIGHT} pixels to make room for a row of tabs: the main tab, which shows the whole
 * bank, one tab for each tab in use with its first item as the icon, and a new tab slot that items are
 * dropped on.
 * <p>
 * Showing a tab is done here: the grid's item arrays are swapped for a copy holding only that tab's slots, and every
 * message about a bank slot is translated back with {@link #realSlot(int, int)}, so the server only ever sees real bank
 * slots. The main tab shows the items that are in no tab first, then each tab's items from a new row, every section
 * after the first {@link #SECTION_GAP} pixels lower with a line drawn above it ({@link #rowOffset(JagInterface, int)}).
 * A {@link BankSearch} that filters the bank is shown the same way, with the matching slots of every tab.
 * Placeholders arrive as their item with an amount of 0 and are drawn faded; their "Release" option is an arrange
 * message to {@link #TAB_TARGET} plus {@link #RELEASE_TARGET}, so a late withdrawal click can never release one. Bank
 * fillers arrive as {@link #FILLER} with an amount of 0, take a slot like a placeholder and are released the same way.
 * Positions are relative to the top left corner of the bank interface, as in {@link BankButtons}.
 */
final class BankTabs {

    static final int BANK_ITEMS = 5382;
    /** The scroll layer holding the item grid. */
    static final int BANK_SCROLL = 5385;
    /** The virtual item container the server sends the layout in; no cache interface has this id. */
    static final int LAYOUT_WIDGET = 20048;
    static final int MAX_TABS = 9;

    /** Virtual buttons only the server knows: the main tab, then tabs 1 to 9. */
    static final int VIEW_TAB_BUTTON = 20031;
    static final int RELEASE_PLACEHOLDERS_BUTTON = 20041;
    static final int TOGGLE_PLACEHOLDERS_BUTTON = 20042;
    /** Sent once after login, so the server knows this client draws tabs and sends it the layout. */
    static final int LAYOUT_CLIENT_BUTTON = 20049;

    /**
     * An arrange message whose target slot is this plus a tab moves the dragged slot to that tab (0 for the main tab,
     * {@link #NEW_TAB} for a new tab); a source of this plus a tab with a target of exactly this collapses the tab.
     */
    static final int TAB_TARGET = 1000;
    static final int NEW_TAB = 10;
    /** An arrange message whose target is {@link #TAB_TARGET} plus this releases the placeholder in its source slot. */
    static final int RELEASE_TARGET = 11;

    /** How far the item grid moves down to make room for the tab row, which fills that space above it. */
    static final int ROW_HEIGHT = 36;
    /** How much shorter the item grid gets at the bottom, for the bank's bottom row of {@link BankButtons}. */
    static final int BOTTOM_ROW_ROOM = BankButtons.GRID_BOTTOM_ROOM;
    private static final int ROW_TOP = 55;
    private static final int ROW_LEFT = 40;
    private static final int TAB_WIDTH = 38, TAB_HEIGHT = 34;
    /** How opaque a placeholder's item is drawn, out of 256. */
    static final int PLACEHOLDER_ALPHA = 90;
    /**
     * What the item grid holds for a bank filler: one more than an item id no item has, so no item definition is ever
     * looked up for it. The server sends fillers only to clients that draw tabs.
     */
    static final int FILLER = 65535;
    /** Virtual buttons only the server knows: add 1, 5, 10 or X bank fillers to the tab shown, and clear them all. */
    static final int FILL_BUTTON = 20043, CLEAR_FILLERS_BUTTON = 20047;
    static final int[] FILL_AMOUNTS = {1, 5, 10};
    /** How much lower each section of the main tab after the first starts, to make room for the line above it. */
    static final int SECTION_GAP = 8;
    private static final int FILLER_EDGE = 0x5c4f3c;
    private static final int FILLER_FACE = 0x000000, FILLER_FACE_ALPHA = 48;

    private static final int OUTLINE = 0x0e0c09;
    private static final int FACE = 0x4a3f30;
    private static final int HOVERED_FACE = 0x5c4f3c;
    private static final int SELECTED_FACE = 0x6e5e47;
    private static final int LIGHT_EDGE = 0x73654d;
    private static final int DARK_EDGE = 0x2a241b;
    private static final int TEXT = 0xff981f;

    private final int[] tabSizes = new int[MAX_TABS];
    private boolean placeholders;
    /** Whether the server sent a layout this session, so it keeps the tabs. */
    private boolean supported;
    /** The tab shown: 0 for the main tab, 1 to 9 for a tab. */
    private int selected;
    private boolean wasShown;

    /** The item grid whose arrays hold a tab's view, and its own arrays. */
    private JagInterface viewOwner;
    private int[] realIds, realAmounts, viewIds, viewAmounts, viewToReal;
    /**
     * Whether the last view drawn was a tab or a search, so grid slots translate through {@code viewToReal}. It outlives
     * {@link #restoreView()}, because a click runs a menu row built for the last frame after a bank update may have put
     * the bank's own arrays back.
     */
    private boolean translating;
    /** Whether the last view drawn was a search, whose slots items are never dragged between. */
    private boolean searchView;
    /** Whether the last view drawn was the main tab in sections, and the first row of each section after the first. */
    private boolean sectionView;
    private final int[] sectionRows = new int[MAX_TABS];
    private int sectionCount;
    /** The item grid's own row count, and the scroll layer and its own content height, while a view changes them. */
    private int realRows;
    private JagInterface grownScroll;
    private int realContentHeight;

    /** The bank and scroll layer moved for the tab and bottom rows, and what they were before. */
    private JagInterface shiftedBank, shiftedScroll;
    private int shiftedChild, originalY, originalHeight;
    /** Whether the scroll layer was moved down for the tab row as well. */
    private boolean shiftedForTabs;

    /** Forgets the layout for a new session; the server sends it again when the bank opens. */
    void reset() {
        restoreView();
        unshift();
        translating = false;
        searchView = false;
        sectionView = false;
        java.util.Arrays.fill(tabSizes, 0);
        placeholders = false;
        supported = false;
        selected = 0;
        wasShown = false;
    }

    /**
     * Reads one slot of the layout container: slots 0 to 8 hold the size of tabs 1 to 9, slot 9 whether withdrawals
     * leave placeholders, and slot 10 the tab the server puts new items in. The client shows that tab, which keeps
     * the two in step when a tab closes and the tabs after it move down.
     */
    void readLayout(int slot, int amount) {
        supported = true;
        if (slot >= 0 && slot < MAX_TABS) {
            tabSizes[slot] = Math.max(0, amount);
        } else if (slot == MAX_TABS) {
            placeholders = amount == 1;
        } else if (slot == MAX_TABS + 1) {
            select(amount);
        }
        if (selected > tabCount()) {
            selected = 0;
        }
    }

    boolean supported() {
        return supported;
    }

    boolean placeholdersEnabled() {
        return placeholders;
    }

    int selected() {
        return selected;
    }

    /** The number of tabs besides the main tab. */
    int tabCount() {
        int tabs = 0;
        while (tabs < MAX_TABS && tabSizes[tabs] > 0) tabs++;
        return tabs;
    }

    /** The first slot of a tab, 1 to 9. */
    int tabStart(int tab) {
        int start = 0;
        for (int index = 0; index < tab - 1 && index < MAX_TABS; index++) start += tabSizes[index];
        return start;
    }

    int tabSize(int tab) {
        return tab >= 1 && tab <= MAX_TABS ? tabSizes[tab - 1] : 0;
    }

    /** The first slot after every tab: the slots from there on hold the items that are in no tab. */
    int untabbedStart() {
        return tabStart(MAX_TABS + 1);
    }

    /** Shows a tab: 0 for the main tab, or 1 to 9. A tab that does not exist shows the main tab. */
    void select(int tab) {
        selected = tab >= 1 && tab <= tabCount() ? tab : 0;
    }

    /** The number of places in the tab row: the main tab, every tab, and the new tab slot while there is room. */
    int rowLength() {
        int tabs = tabCount();
        return tabs + (tabs < MAX_TABS ? 2 : 1);
    }

    /**
     * What a place in the tab row stands for: 0 for the main tab, 1 to 9 for a tab, or {@link #NEW_TAB}.
     */
    int target(int place) {
        if (place <= 0) return 0;
        return place <= tabCount() ? place : NEW_TAB;
    }

    /**
     * Gets the bank ready for this frame's drawing and input. While the player's own bank is open the item grid ends
     * above the bottom row, and with tabs it sits below the tab row and shows the selected tab or the search results;
     * otherwise both are put back as the cache has them. A bank that has just opened shows the main tab, as the server
     * expects.
     *
     * @param shown  whether the player's own bank is open with its inventory
     * @param bank   the bank interface while shown, else ignored
     * @param search the bank search, whose results are shown instead of a tab while it filters the bank
     */
    void prepare(boolean shown, JagInterface bank, BankSearch search) {
        if (!shown || bank == null) {
            restoreView();
            unshift();
            wasShown = false;
            translating = false;
            searchView = false;
            sectionView = false;
            return;
        }
        if (!wasShown) {
            selected = 0;
            wasShown = true;
        }
        shift(bank);
        installView(JagInterface.forId(BANK_ITEMS), search);
    }

    void prepare(boolean shown, JagInterface bank) {
        prepare(shown, bank, null);
    }

    /** Whether the tab row is shown this frame. */
    boolean shown() {
        return wasShown && supported;
    }

    /**
     * The bank slot behind a slot of the item grid: the same slot while the whole bank shows, the slot the view holds
     * there while a tab or search is shown, or -1 for a grid slot past the end of the view. Other widgets keep their
     * slot.
     */
    int realSlot(int widget, int slot) {
        if (widget != BANK_ITEMS || !translating || !wasShown) return slot;
        return slot >= 0 && slot < viewToReal.length ? viewToReal[slot] : -1;
    }

    /**
     * The bank slot a dragged item may be dropped on, as {@link #realSlot(int, int)}, or -1 for an empty slot of the
     * bank while tabs show (the server keeps no gaps between entries, so nothing would move there) and for any slot of
     * search results, which sit apart in the bank.
     */
    int dropSlot(int widget, int slot) {
        if (widget == BANK_ITEMS && searchView && translating && wasShown) return -1;
        int real = realSlot(widget, slot);
        if (widget != BANK_ITEMS || real < 0 || !shown()) return real;
        JagInterface items = JagInterface.forId(BANK_ITEMS);
        int[] ids = viewShown() ? realIds : items == null ? null : items.itemIds;
        return ids != null && real < ids.length && ids[real] > 0 ? real : -1;
    }

    /**
     * True if a bank slot still holds what a menu row was built for, as the client last heard from the server. A
     * placeholder's Release and a filler's Clear carry no item id, so they check this before naming the slot.
     *
     * @param containerId the item id plus one the row was built for, as the grid holds it
     */
    boolean holds(int real, int containerId) {
        JagInterface items = JagInterface.forId(BANK_ITEMS);
        int[] ids = viewShown() ? realIds : items == null ? null : items.itemIds;
        return ids != null && real >= 0 && real < ids.length && ids[real] == containerId;
    }

    /**
     * Puts the bank's own arrays and row count back into the item grid, and the scroll layer's own height, before the
     * server changes the items or the bank closes.
     */
    void restoreView() {
        if (viewOwner != null && viewOwner.itemIds == viewIds) {
            viewOwner.itemIds = realIds;
            viewOwner.itemAmounts = realAmounts;
            viewOwner.height = realRows;
        }
        viewOwner = null;
        if (grownScroll != null) {
            grownScroll.anInt285 = realContentHeight;
            grownScroll = null;
        }
    }

    private boolean viewShown() {
        return viewOwner != null && viewOwner.itemIds == viewIds;
    }

    /**
     * Fills the item grid with the slots shown this frame, from the bank's own arrays: the search results, the selected
     * tab, or the main tab in sections. With no tabs and no search the bank's own arrays are shown.
     */
    private void installView(JagInterface items, BankSearch search) {
        boolean searching = search != null && search.filtering();
        boolean tabView = supported && (selected > 0 || tabCount() > 0);
        if (!searching && !tabView || items == null || items.itemIds == null) {
            restoreView();
            translating = false;
            searchView = false;
            sectionView = false;
            return;
        }
        int columns = Math.max(1, items.width);
        if (viewOwner != items || items.itemIds != viewIds) {
            restoreView();
            viewOwner = items;
            realIds = items.itemIds;
            realAmounts = items.itemAmounts;
            realRows = items.height;
            // each section of the main tab can leave up to a row's worth of empty slots before the next one
            int capacity = realIds.length + (MAX_TABS + 1) * columns;
            if (viewIds == null || viewIds.length != capacity) {
                viewIds = new int[capacity];
                viewAmounts = new int[capacity];
                viewToReal = new int[capacity];
            }
        }
        java.util.Arrays.fill(viewIds, 0);
        java.util.Arrays.fill(viewAmounts, 0);
        java.util.Arrays.fill(viewToReal, -1);
        sectionCount = 0;
        int shown = 0;
        if (searching) {
            for (int real = 0; real < realIds.length; real++) {
                if (search.matches(realIds[real])) show(shown++, real);
            }
        } else if (selected > 0) {
            int start = tabStart(selected);
            for (int real = start; real < Math.min(start + tabSize(selected), realIds.length); real++) show(shown++, real);
        } else {
            shown = showSections(columns);
        }
        items.itemIds = viewIds;
        items.itemAmounts = viewAmounts;
        int rows = (shown + columns - 1) / columns;
        items.height = Math.max(realRows, rows);
        translating = true;
        searchView = searching;
        sectionView = !searching && selected == 0;
        fitScroll(items, rows);
    }

    /**
     * Lays the main tab out in sections: the items in no tab first, then each tab in order, every section after the
     * first starting on a new row.
     *
     * @return the number of grid slots used, empty ones before each section included
     */
    private int showSections(int columns) {
        int untabbed = untabbedStart();
        int end = untabbed;
        for (int real = untabbed; real < realIds.length; real++) {
            if (realIds[real] > 0) end = real + 1;
        }
        int shown = 0;
        for (int real = untabbed; real < end; real++) show(shown++, real);
        for (int tab = 1; tab <= tabCount(); tab++) {
            int start = tabStart(tab);
            int stop = Math.min(start + tabSize(tab), realIds.length);
            if (start >= stop) continue;
            if (shown > 0) {
                shown = (shown + columns - 1) / columns * columns;
                sectionRows[sectionCount++] = shown / columns;
            }
            for (int real = start; real < stop; real++) show(shown++, real);
        }
        return shown;
    }

    private void show(int slot, int real) {
        viewIds[slot] = realIds[real];
        viewAmounts[slot] = realAmounts[real];
        viewToReal[slot] = real;
    }

    /**
     * Makes the scroll layer's content tall enough for the rows shown and the gaps between sections, keeping the height
     * the cache gives it as the least.
     */
    private void fitScroll(JagInterface items, int rows) {
        JagInterface scroll = JagInterface.forId(BANK_SCROLL);
        if (scroll == null || scroll.anIntArray258 == null) return;
        int top = 0;
        for (int child = 0; child < scroll.anIntArray258.length; child++) {
            if (scroll.anIntArray258[child] == BANK_ITEMS) top = scroll.anIntArray276[child];
        }
        if (grownScroll != scroll) {
            if (grownScroll != null) grownScroll.anInt285 = realContentHeight;
            grownScroll = scroll;
            realContentHeight = scroll.anInt285;
        }
        int needed = top + rows * (32 + items.anInt244) + rowOffset(items, rows);
        scroll.anInt285 = Math.max(realContentHeight, needed);
    }

    /**
     * How much lower than the grid puts it a row of the item grid is drawn and hit tested: the gaps of the main tab's
     * sections that start at or above it. Other widgets and views have none.
     */
    int rowOffset(JagInterface widget, int row) {
        if (widget == null || widget.id != BANK_ITEMS || !sectionView || !viewShown()) return 0;
        int offset = 0;
        for (int section = 0; section < sectionCount; section++) {
            if (sectionRows[section] <= row) offset += SECTION_GAP;
        }
        return offset;
    }

    /** The first row of each section of the main tab after the first, while the main tab shows sections. */
    int[] sectionRows() {
        return sectionView && viewShown() ? java.util.Arrays.copyOf(sectionRows, sectionCount) : new int[0];
    }

    /**
     * Draws the line above each section of the main tab after the first, in the middle of the gap between it and the
     * section before.
     *
     * @param grid the item grid being drawn
     * @param x    where the grid's left edge is drawn
     * @param y    where the grid's top edge is drawn, scrolled
     */
    void drawSectionLines(JagInterface grid, int x, int y) {
        if (grid.id != BANK_ITEMS || !sectionView || !viewShown()) return;
        int pitch = 32 + grid.anInt244;
        int width = grid.width * 32 + (grid.width - 1) * grid.anInt263;
        for (int section = 0; section < sectionCount; section++) {
            int row = sectionRows[section];
            int line = y + row * pitch + rowOffset(grid, row) - (grid.anInt244 + SECTION_GAP) / 2 - 1;
            Drawable.drawHorizontalLine(LIGHT_EDGE, x, line, width);
            Drawable.drawHorizontalLine(DARK_EDGE, x, line + 1, width);
        }
    }

    /**
     * Makes the scroll layer end above the bottom row, and while tabs show moves it down by the tab row's height and
     * makes it as much shorter.
     */
    private void shift(JagInterface bank) {
        JagInterface scroll = JagInterface.forId(BANK_SCROLL);
        if (scroll == null || bank.anIntArray258 == null) return;
        if (shiftedBank == bank && shiftedScroll == scroll && shiftedForTabs == supported) return;
        unshift();
        for (int child = 0; child < bank.anIntArray258.length; child++) {
            if (bank.anIntArray258[child] != BANK_SCROLL) continue;
            shiftedBank = bank;
            shiftedScroll = scroll;
            shiftedChild = child;
            shiftedForTabs = supported;
            originalY = bank.anIntArray276[child];
            originalHeight = scroll.height;
            int down = supported ? ROW_HEIGHT : 0;
            bank.anIntArray276[child] = originalY + down;
            scroll.height = originalHeight - down - BOTTOM_ROW_ROOM;
            return;
        }
    }

    private void unshift() {
        if (shiftedBank != null) {
            shiftedBank.anIntArray276[shiftedChild] = originalY;
            shiftedScroll.height = originalHeight;
        }
        shiftedBank = null;
        shiftedScroll = null;
    }

    /**
     * True if a slot of a widget is a placeholder: the bank's item grid shows its item with an amount of 0, which no
     * real stack has.
     */
    static boolean isPlaceholder(JagInterface widget, int slot) {
        return widget.id == BANK_ITEMS && widget.itemIds[slot] > 0 && widget.itemAmounts[slot] == 0
                && widget.itemIds[slot] != FILLER;
    }

    /** True if a slot of a widget is a bank filler, which holds no item. */
    static boolean isFiller(JagInterface widget, int slot) {
        return widget.id == BANK_ITEMS && widget.itemIds[slot] == FILLER;
    }

    /** Draws a bank filler: an empty, darkened slot with a thin frame, 32 pixels square like an item. */
    static void drawFiller(int x, int y) {
        Drawable.drawTransparentFullRect(x + 1, y + 1, 30, 30, FILLER_FACE, FILLER_FACE_ALPHA);
        Drawable.drawRect(x + 1, y + 1, 30, 30, FILLER_EDGE);
    }

    /**
     * The place in the tab row under a point relative to the bank interface, or -1.
     */
    int placeAt(int x, int y) {
        if (!shown() || y < ROW_TOP + 1 || y >= ROW_TOP + 1 + TAB_HEIGHT || x < ROW_LEFT) return -1;
        int place = (x - ROW_LEFT) / TAB_WIDTH;
        return place < rowLength() && (x - ROW_LEFT) % TAB_WIDTH < TAB_WIDTH - 2 ? place : -1;
    }

    /** The left click menu text of a place in the tab row, or null for the new tab slot, which is only dropped on. */
    String viewOption(int place) {
        int target = target(place);
        if (target == 0) return "View all items";
        return target == NEW_TAB ? null : "View tab " + target;
    }

    /**
     * Draws the tab row into the current {@link Drawable} target.
     *
     * @param originX   where the bank interface's left edge is in the target
     * @param originY   where the bank interface's top edge is in the target
     * @param hovered   the place in the tab row under the mouse, or -1
     * @param searching whether search results are shown, so no tab is drawn as the shown one
     * @param font      the font of the main and new tab labels
     */
    void draw(int originX, int originY, int hovered, boolean searching, JagFont font) {
        if (!shown()) return;
        int length = rowLength();
        for (int place = 0; place < length; place++) {
            int target = target(place);
            int x = originX + ROW_LEFT + place * TAB_WIDTH, y = originY + ROW_TOP + 1;
            boolean viewed = target == selected && target != NEW_TAB && !searching;
            int face = viewed ? SELECTED_FACE : place == hovered ? HOVERED_FACE : FACE;
            box(x, y, TAB_WIDTH - 2, TAB_HEIGHT, face);
            if (target == 0) {
                label(font, "All", x, y);
            } else if (target == NEW_TAB) {
                label(font, "+", x, y);
            } else {
                icon(x, y, target);
            }
        }
    }

    /**
     * Draws the first item of a tab as its icon, faded for a placeholder. Fillers are passed over; a tab of fillers only
     * shows one.
     */
    private void icon(int x, int y, int tab) {
        JagInterface items = JagInterface.forId(BANK_ITEMS);
        if (items == null) return;
        int[] ids = viewShown() ? realIds : items.itemIds;
        int[] amounts = viewShown() ? realAmounts : items.itemAmounts;
        int start = tabStart(tab), end = Math.min(start + tabSize(tab), ids.length);
        int slot = start;
        while (slot < end && ids[slot] == FILLER) slot++;
        if (slot >= end) {
            if (start < end) drawFiller(x + (TAB_WIDTH - 2 - 32) / 2, y + (TAB_HEIGHT - 32) / 2);
            return;
        }
        if (ids[slot] <= 0) return;
        RgbSprite sprite = ItemDefinition.method221((byte) -33, 0, Math.max(1, amounts[slot]), ids[slot] - 1);
        if (sprite == null) return;
        int left = x + (TAB_WIDTH - 2 - 32) / 2, top = y + (TAB_HEIGHT - 32) / 2;
        if (amounts[slot] == 0) {
            sprite.method463(0, left, top, PLACEHOLDER_ALPHA);
        } else {
            sprite.method461(top, left, -488);
        }
    }

    private static void label(JagFont font, String text, int x, int y) {
        if (font == null) return;
        int width = font.method472((byte) 35, text);
        font.drawString_474(text, 2245, x + (TAB_WIDTH - 2 - width) / 2 + 1, 0, y + TAB_HEIGHT / 2 + 6);
        font.drawString_474(text, 2245, x + (TAB_WIDTH - 2 - width) / 2, TEXT, y + TAB_HEIGHT / 2 + 5);
    }

    /** A bevelled box like the deposit buttons. */
    private static void box(int x, int y, int width, int height, int face) {
        Drawable.drawFullRect(x, y, width, height, face);
        Drawable.drawRect(x, y, width, height, OUTLINE);
        Drawable.drawHorizontalLine(LIGHT_EDGE, x + 1, y + 1, width - 2);
        Drawable.drawVerticalLine(LIGHT_EDGE, x + 1, y + 2, height - 3);
        Drawable.drawHorizontalLine(DARK_EDGE, x + 2, y + height - 2, width - 3);
        Drawable.drawVerticalLine(DARK_EDGE, x + width - 2, y + 2, height - 4);
    }
}
