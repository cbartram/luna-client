import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.function.IntFunction;
import java.util.function.ToIntFunction;

/**
 * The item search of the Grand Exchange: the chatbox asks what to buy, shows the items of the exchange whose names
 * match the text typed so far, three to a row with their pictures, and a click or Enter picks one. Names that begin
 * with the text come first, then those that contain it, each in alphabetical order.
 * <p>
 * The list of items is in the interface archive of the cache, so that it belongs to the same version as the server's
 * screens. Without it there is no search. The server marks the number prompt that asks for an item by setting
 * {@link #VARP} to 1 just before it, and the answer is the id of the item, as the number prompt would send it.
 * <p>
 * Positions are those of the chatbox, whose top left corner is 0, 0.
 *
 * @author cbartram
 */
final class ExchangeSearch {

    /** The file of the interface archive: the widget of the server's hint, the number of items and their ids. */
    static final String ARCHIVE_FILE = "exchange_items.dat";
    /** The varp that marks the next number prompt as the item search. No script, object or NPC of the game reads it. */
    static final int VARP = 715;
    /** The value of the client's {@code chatboxInterfaceType} while the search is open. */
    static final int CHATBOX_TYPE = 4;
    static final String QUESTION = "What would you like to buy?";
    static final String INSTRUCTION = "Start typing the name of an item to search for it.";
    static final String INSTRUCTION_LAST = "You can press enter to select the last item you searched for.";
    static final String PREVIOUS = "Previous search:";
    static final String NOTHING_FOUND = "No matching items found.";
    static final int MAX_LENGTH = 40;
    static final int COLUMNS = 3;
    static final int ROW_HEIGHT = 32;
    /** The part of the chatbox above the question, without the scroll bar. */
    static final int VIEW_WIDTH = 463, VIEW_HEIGHT = 77;
    /** The list shows this many whole rows, this far below the top of the view. */
    static final int ROWS = 2, LIST_TOP = 6;
    static final int COLUMN_WIDTH = VIEW_WIDTH / COLUMNS;
    private static final int ICON_WIDTH = 36;
    private static final int PREVIOUS_ICON_X = 150;

    record Item(int id, String name, String lower) {
    }

    private final IntFunction<String> itemNames;
    private int[] listed = new int[0];
    /** The listed items in alphabetical order, or null until the first search, which looks up their names. */
    private List<Item> items;
    private int hintWidget = -1;
    private String query = "";
    private List<Item> results = List.of();
    private Item previous;
    /** How far the list is scrolled in pixels. It is drawn from the nearest whole row. */
    private int position;

    ExchangeSearch() {
        this(id -> {
            // the list is of the server's cache, and an item past the end of this one is left out
            return id < ItemDefinition.count ? ItemDefinition.forId(id).name : null;
        });
    }

    /**
     * @param itemNames the name of an item by its id, or null for an item without one
     */
    ExchangeSearch(IntFunction<String> itemNames) {
        this.itemNames = itemNames;
    }

    /**
     * Takes the list of the cache.
     *
     * @param data the content of {@link #ARCHIVE_FILE}, or null for a cache without one
     */
    void load(byte[] data) {
        listed = new int[0];
        items = null;
        hintWidget = -1;
        if (data == null || data.length < 4) return;
        int count = unsigned(data, 2);
        if (count == 0 || data.length < 4 + count * 2) return;
        hintWidget = unsigned(data, 0);
        listed = new int[count];
        for (int index = 0; index < count; index++) listed[index] = unsigned(data, 4 + index * 2);
    }

    private static int unsigned(byte[] data, int at) {
        return (data[at] & 0xff) << 8 | data[at + 1] & 0xff;
    }

    /** Whether the cache has a list to search. */
    boolean available() {
        return listed.length > 0;
    }

    /** The widget on which the server says to type an item's id, or -1 without a list. */
    int hintWidget() {
        return hintWidget;
    }

    /** Starts a search with no text. */
    void open() {
        if (items == null) {
            List<Item> found = new ArrayList<>(listed.length);
            for (int id : listed) {
                String name = itemNames.apply(id);
                if (name != null) found.add(new Item(id, name, name.toLowerCase(Locale.ROOT)));
            }
            found.sort(Comparator.comparing(Item::lower).thenComparingInt(Item::id));
            items = found;
        }
        query = "";
        results = List.of();
        position = 0;
    }

    String query() {
        return query;
    }

    /**
     * Adds a typed character to the text, or takes the last one away for the backspace key.
     *
     * @return true when the text changed
     */
    boolean type(int key) {
        if (key == 8 && !query.isEmpty()) {
            search(query.substring(0, query.length() - 1));
        } else if (key >= 32 && key <= 122 && query.length() < MAX_LENGTH) {
            search(query + (char) key);
        } else {
            return false;
        }
        return true;
    }

    private void search(String text) {
        query = text;
        position = 0;
        String wanted = text.trim().toLowerCase(Locale.ROOT);
        if (wanted.isEmpty() || items == null) {
            results = List.of();
            return;
        }
        List<Item> beginning = new ArrayList<>();
        List<Item> containing = new ArrayList<>();
        for (Item item : items) {
            if (item.lower.startsWith(wanted)) beginning.add(item);
            else if (item.lower.contains(wanted)) containing.add(item);
        }
        beginning.addAll(containing);
        results = beginning;
    }

    /** The matches of the text typed so far, in the order they are shown. Empty while nothing is typed. */
    List<Item> results() {
        return results;
    }

    /** The last item picked, or null when there is none. */
    Item previous() {
        return previous;
    }

    /** The item that Enter picks: the first result, or the last one picked while nothing is typed. Null for neither. */
    Item enterChoice() {
        if (query.trim().isEmpty()) return previous;
        return results.isEmpty() ? null : results.get(0);
    }

    /** Remembers the item as the last one picked. */
    void picked(int id) {
        if (items == null) return;
        for (Item item : items) {
            if (item.id == id) {
                previous = item;
                return;
            }
        }
    }

    /** Forgets the last item picked, for a logout or another account. */
    void forget() {
        previous = null;
        query = "";
        results = List.of();
        position = 0;
    }

    /** The pixels the list is scrolled by as it is drawn, which is always a whole number of rows. */
    int scroll() {
        return (position + ROW_HEIGHT / 2) / ROW_HEIGHT * ROW_HEIGHT;
    }

    /** The pixels the list was scrolled by, which the scroll bar and the wheel move. */
    int position() {
        return position;
    }

    /**
     * The height that the scroll bar stands for: the view, and one row more for every row that does not fit in it, so
     * that the bar ends with the last two rows in place.
     */
    int contentHeight() {
        int rows = (results.size() + COLUMNS - 1) / COLUMNS;
        return VIEW_HEIGHT + Math.max(0, rows - ROWS) * ROW_HEIGHT;
    }

    boolean scrollable() {
        return contentHeight() > VIEW_HEIGHT;
    }

    void scrollTo(int pixels) {
        position = Math.max(0, Math.min(pixels, contentHeight() - VIEW_HEIGHT));
    }

    /** The item drawn at a place of the chatbox, or null. */
    Item itemAt(int x, int y) {
        if (x < 0 || x >= VIEW_WIDTH || y < 0 || y >= VIEW_HEIGHT) return null;
        if (query.trim().isEmpty()) return y < ROW_HEIGHT ? previous : null;
        int column = x / COLUMN_WIDTH;
        if (column >= COLUMNS || y < LIST_TOP || y >= LIST_TOP + ROWS * ROW_HEIGHT) return null;
        int index = (y - LIST_TOP + scroll()) / ROW_HEIGHT * COLUMNS + column;
        return index < results.size() ? results.get(index) : null;
    }

    /**
     * Splits a name over at most two lines of a width, at a space where there is one. What does not fit on the second
     * line is cut off.
     */
    static List<String> wrap(String name, int width, ToIntFunction<String> textWidth) {
        if (textWidth.applyAsInt(name) <= width) return List.of(name);
        int fits = fitting(name, width, textWidth);
        int space = name.lastIndexOf(' ', fits);
        int cut = space > 0 ? space : fits;
        String rest = name.substring(cut).trim();
        return List.of(name.substring(0, cut), rest.substring(0, fitting(rest, width, textWidth)));
    }

    /** The number of leading characters that fit in a width, at least one. */
    private static int fitting(String text, int width, ToIntFunction<String> textWidth) {
        int length = text.length();
        while (length > 1 && textWidth.applyAsInt(text.substring(0, length)) > width) length--;
        return length;
    }

    /**
     * Draws the items above the question into the chatbox. The caller draws the question and the scroll bar.
     *
     * @param font    the font of the names
     * @param hovered the item under the mouse, or null
     * @return false when a picture was not loaded yet, so the chatbox has to be drawn again
     */
    boolean draw(JagFont font, Item hovered) {
        ToIntFunction<String> widthOf = text -> font.method472((byte) 35, text);
        boolean complete = true;
        Drawable.recalcEdges(0, 0, VIEW_HEIGHT, VIEW_WIDTH, true);
        if (query.trim().isEmpty()) {
            if (previous != null) {
                if (hovered == previous) Drawable.drawTransparentFullRect(0, 0, VIEW_WIDTH, ROW_HEIGHT, 0xffffff, 60);
                font.drawString_474(PREVIOUS, 2245, PREVIOUS_ICON_X - 6 - widthOf.applyAsInt(PREVIOUS), 0, 21);
                complete = drawPicture(previous.id, PREVIOUS_ICON_X, 0);
                font.drawString_474(previous.name, 2245, PREVIOUS_ICON_X + ICON_WIDTH + 4, 0, 21);
            }
            font.drawHorizontallyCenteredString(239, 50, 0, INSTRUCTION);
            font.drawHorizontallyCenteredString(239, 66, 0, INSTRUCTION_LAST);
        } else if (results.isEmpty()) {
            font.drawHorizontallyCenteredString(239, 44, 0, NOTHING_FOUND);
        } else {
            int first = scroll() / ROW_HEIGHT * COLUMNS;
            for (int index = first; index < Math.min(results.size(), first + ROWS * COLUMNS); index++) {
                int x = index % COLUMNS * COLUMN_WIDTH;
                int y = LIST_TOP + (index - first) / COLUMNS * ROW_HEIGHT;
                Item item = results.get(index);
                if (hovered == item) Drawable.drawTransparentFullRect(x, y, COLUMN_WIDTH, ROW_HEIGHT, 0xffffff, 60);
                complete &= drawPicture(item.id, x + 3, y);
                List<String> lines = wrap(item.name, COLUMN_WIDTH - ICON_WIDTH - 6, widthOf);
                int line = lines.size() == 1 ? y + 21 : y + 15;
                for (String text : lines) {
                    font.drawString_474(text, 2245, x + ICON_WIDTH + 4, 0, line);
                    line += 13;
                }
            }
        }
        Drawable.recalcSize();
        return complete;
    }

    private static boolean drawPicture(int id, int x, int y) {
        RgbSprite picture = ItemDefinition.method221((byte) -33, 0, 1, id);
        if (picture == null) return false;
        picture.method461(y, x, -488);
        return true;
    }
}
