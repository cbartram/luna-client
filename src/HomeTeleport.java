import java.util.Arrays;
import java.util.Comparator;

/**
 * Home Teleport as the first spell of both spellbooks, which the 377 cache has no widget for. It costs no runes, so its
 * icon is always lit. The server decides when it may be cast, see {@code HomeTeleport.kt} there.
 * <p>
 * The other spells move along by one place, in reading order. The regular spellbook scrolls and has room for one more in
 * its last row. The ancient one is full, so its rows move closer together to make room for a seventh above the tooltip.
 * <p>
 * The spell and its tooltip are made up in the format of the cache and added to {@link JagInterface#data}, so everything
 * else treats them like any other widget. The spellbooks are patched as they are parsed, because the client parses an
 * interface again after clearing it.
 */
final class HomeTeleport {

    /** The virtual button behind the spell, which only the server knows, and the widgets of its tooltip. */
    static final int BUTTON = 20060, TOOLTIP = 20061, TITLE = 20062, DESCRIPTION = 20063;

    static final int REGULAR_SPELLBOOK = 1151, ANCIENT_SPELLBOOK = 12855;
    /** The scrolling layer of the regular spellbook, which holds nothing but its spells. */
    static final int REGULAR_SPELLS = 12424;

    /** The icon, which the 377 media archive has too, so the newer art replaces it like any other spell icon. */
    static final String ICON = "magicon2,37";
    static final int ICON_SIZE = 20;

    static final String TITLE_TEXT = "Level 0 : Home Teleport";
    /** The lines are separated the way the cache does it, with a backslash and an n. */
    static final String DESCRIPTION_TEXT = "Teleports you to Lumbridge\\nCosts no runes, every 5 minutes";

    private static final int REGULAR_COLUMNS = 7, REGULAR_STEP = 24;

    /** The ancient spellbook's rows, from the first one, once there are seven of them. */
    static final int ANCIENT_ROWS_Y = 8, ANCIENT_STEP = 25;
    static final int ANCIENT_COLUMNS = 4, ANCIENT_SPELL_COUNT = 24;
    /** The top of the ancient spellbook's tooltips. Everything above it is a spell. */
    private static final int ANCIENT_TOOLTIPS_Y = 178;

    /** Where a tooltip sits in a spellbook, and its size, as for the other teleports. */
    private static final int TOOLTIP_X = 5, TOOLTIP_Y = 184, TOOLTIP_WIDTH = 182, TOOLTIP_HEIGHT = 76;

    private static final int LAYER = 0, TEXT = 4, SPRITE = 5, CLICK_ACTION = 1;
    private static final int SMALL_FONT = 0, PLAIN_FONT = 1;
    private static final int TITLE_COLOUR = 0xfff000, DESCRIPTION_COLOUR = 0x6b6f33;

    private HomeTeleport() {
    }

    /**
     * Adds the spell's widgets behind those of the cache. Call once the whole cache is unpacked, while its sprites can
     * still be read. A cache without the spellbooks is left alone.
     */
    static void install() {
        byte[][] data = JagInterface.data;
        if (ANCIENT_SPELLBOOK >= data.length || data[REGULAR_SPELLS] == null || data[ANCIENT_SPELLBOOK] == null) return;
        int count = Math.max(data.length, DESCRIPTION + 1);
        JagInterface.interfaces = Arrays.copyOf(JagInterface.interfaces, count);
        JagInterface.data = data = Arrays.copyOf(data, count);

        JagBuffer button = widget(SPRITE, CLICK_ACTION, ICON_SIZE, ICON_SIZE, TOOLTIP);
        button.putString(ICON);
        button.putString(ICON);
        button.putString("Cast @gre@Home teleport");
        data[BUTTON] = written(button);

        JagBuffer tooltip = widget(LAYER, 0, TOOLTIP_WIDTH, TOOLTIP_HEIGHT, -1);
        tooltip.putShort(0);
        tooltip.putByte(1); // hidden until the spell is under the mouse
        int[][] children = {{TITLE, 3, 4}, {DESCRIPTION, 3, 17}};
        tooltip.putShort(children.length);
        for (int[] child : children) {
            for (int value : child) tooltip.putShort(value);
        }
        data[TOOLTIP] = written(tooltip);
        data[TITLE] = text(TITLE_TEXT, 14, PLAIN_FONT, TITLE_COLOUR);
        data[DESCRIPTION] = text(DESCRIPTION_TEXT, 54, SMALL_FONT, DESCRIPTION_COLOUR);

        JagInterface.forId(BUTTON); // keeps the icon, which cannot be read later
    }

    /** Puts the spell and its tooltip into a freshly parsed spellbook. Any other widget is left alone. */
    static void apply(JagInterface widget) {
        if (widget.id != REGULAR_SPELLS && widget.id != REGULAR_SPELLBOOK && widget.id != ANCIENT_SPELLBOOK) return;
        byte[][] data = JagInterface.data;
        if (data == null || BUTTON >= data.length || data[BUTTON] == null) return;
        if (widget.id == REGULAR_SPELLS) {
            addToRegularSpells(widget);
        } else if (widget.id == REGULAR_SPELLBOOK || addToAncientSpells(widget)) {
            addChild(widget, TOOLTIP, TOOLTIP_X, TOOLTIP_Y);
        }
    }

    /** Moves each spell to the place of the next one, and the last one a column further. */
    private static void addToRegularSpells(JagInterface layer) {
        int[] x = layer.anIntArray232, y = layer.anIntArray276;
        Integer[] order = readingOrder(layer, Integer.MAX_VALUE);
        if (order.length == 0) return;
        int last = order[order.length - 1];
        int lastX = x[last] + REGULAR_STEP;
        if (lastX >= REGULAR_COLUMNS * REGULAR_STEP) return;
        int firstX = x[order[0]], firstY = y[order[0]];
        for (int i = 0; i < order.length - 1; i++) {
            x[order[i]] = x[order[i + 1]];
            y[order[i]] = y[order[i + 1]];
        }
        x[last] = lastX;
        addChild(layer, BUTTON, firstX, firstY);
    }

    /** Lays the spells out again in the same four columns, from the second place on. */
    private static boolean addToAncientSpells(JagInterface book) {
        int[] x = book.anIntArray232, y = book.anIntArray276;
        Integer[] order = readingOrder(book, ANCIENT_TOOLTIPS_Y);
        if (order.length != ANCIENT_SPELL_COUNT) return false;
        int[] columns = new int[ANCIENT_COLUMNS];
        for (int column = 0; column < ANCIENT_COLUMNS; column++) columns[column] = x[order[column]];
        for (int i = 0; i < order.length; i++) {
            int place = i + 1;
            x[order[i]] = columns[place % ANCIENT_COLUMNS];
            y[order[i]] = ANCIENT_ROWS_Y + place / ANCIENT_COLUMNS * ANCIENT_STEP;
        }
        addChild(book, BUTTON, columns[0], ANCIENT_ROWS_Y);
        return true;
    }

    /** The children of a layer above a height, from left to right and from top to bottom. */
    private static Integer[] readingOrder(JagInterface layer, int bottom) {
        int[] x = layer.anIntArray232, y = layer.anIntArray276;
        Integer[] order = new Integer[layer.anIntArray258.length];
        int count = 0;
        for (int child = 0; child < order.length; child++) {
            if (y[child] < bottom) order[count++] = child;
        }
        order = Arrays.copyOf(order, count);
        Arrays.sort(order, Comparator.<Integer>comparingInt(child -> y[child]).thenComparingInt(child -> x[child]));
        return order;
    }

    private static void addChild(JagInterface layer, int id, int x, int y) {
        layer.anIntArray258 = append(layer.anIntArray258, id);
        layer.anIntArray232 = append(layer.anIntArray232, x);
        layer.anIntArray276 = append(layer.anIntArray276, y);
    }

    private static int[] append(int[] values, int value) {
        int[] result = Arrays.copyOf(values, values.length + 1);
        result[values.length] = value;
        return result;
    }

    /** A centred text of the tooltip. */
    private static byte[] text(String text, int height, int font, int colour) {
        JagBuffer buffer = widget(TEXT, 0, 174, height, -1);
        buffer.putByte(1); // centred
        buffer.putByte(font);
        buffer.putByte(1); // with a shadow
        buffer.putString(text);
        buffer.putString("");
        buffer.putInt(colour);
        for (int other = 0; other < 3; other++) buffer.putInt(0); // no other colours
        return written(buffer);
    }

    /** Starts a widget with what {@link JagInterface#parse} reads for every type. */
    private static JagBuffer widget(int type, int action, int width, int height, int hovered) {
        JagBuffer buffer = new JagBuffer(new byte[256]);
        buffer.putShort(REGULAR_SPELLBOOK);
        buffer.putByte(type);
        buffer.putByte(action);
        buffer.putShort(0); // no content type
        buffer.putShort(width);
        buffer.putShort(height);
        buffer.putByte(0); // opaque
        if (hovered == -1) {
            buffer.putByte(0);
        } else {
            buffer.putByte((hovered >> 8) + 1);
            buffer.putByte(hovered);
        }
        buffer.putByte(0); // no conditions
        buffer.putByte(0); // no scripts
        return buffer;
    }

    private static byte[] written(JagBuffer buffer) {
        return Arrays.copyOf(buffer.buffer, buffer.position);
    }
}
