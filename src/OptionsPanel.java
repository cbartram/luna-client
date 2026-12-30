import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.IntConsumer;
import java.util.function.IntSupplier;
import java.util.function.Supplier;

/**
 * A settings panel the client draws in the side panel in place of the options tab interface, in the style of the newer
 * game's settings: a home page with quick controls and category buttons, and one page per category with a back button.
 * <p>
 * A page is a list of rows: check boxes, choices with arrows, sliders with steps, rows of buttons, keys to press, and
 * text that only informs. Each row reads its value from the game and changes it through a callback, so the panel itself holds only the
 * open page, its scroll position and the lines its text was wrapped into. Everything under the mouse is an element: a row
 * index times {@link #PARTS} plus the part of the row, or {@link #BACK}. The client offers the element under the mouse as
 * a menu option and calls {@link #use} when it is chosen. Drawing uses {@link Drawable} and plain shapes, so the panel
 * looks the same in the browser build, which has no newer cache art. All positions are relative to the top left corner of
 * the 190 by 261 side panel.
 */
final class OptionsPanel {
    static final int WIDTH = 190, HEIGHT = 261;
    /** No element: the mouse is over nothing the panel handles. */
    static final int NONE = -1;
    /** The back button in the header of every page but the home page. */
    static final int BACK = 999;
    /** Elements per row; a row index times this plus the part is an element. */
    static final int PARTS = 32;
    /** Rows per page, so that every element stays below {@link #BACK}. */
    static final int MAX_ROWS = BACK / PARTS;
    /** The parts of a choice row: its two arrows, and from {@link #SELECT} on, one per value for the right click menu. */
    static final int PREVIOUS = 0, NEXT = 1, SELECT = 2;

    /** The parts of a key row: changing its key, and for the right click menu, clearing it. */
    static final int CAPTURE = 0, CLEAR = 1;

    static final int TOGGLE = 0, CHOICE = 1, SLIDER = 2, BUTTONS = 3, TEXT = 4, KEY = 5, AMOUNT = 6;
    /** What a key row shows while it waits for its key. */
    static final String PRESS_A_KEY = "Press a key...";
    private static final String WIDEST_AMOUNT = "2,147,483,647";

    private static final int MARGIN = 6;
    static final int HEADER_HEIGHT = 25;
    /** The rows scroll between these heights. */
    static final int VIEW_TOP = 27, VIEW_HEIGHT = HEIGHT - 4 - VIEW_TOP;
    static final int SCROLLBAR_WIDTH = 16, SCROLLBAR_X = WIDTH - 4 - SCROLLBAR_WIDTH;
    private static final int PADDING = 2, GAP = 2;
    private static final int TOGGLE_HEIGHT = 20, CHOICE_HEIGHT = 20, SLIDER_HEIGHT = 30, BUTTONS_HEIGHT = 24;
    private static final int BACK_X = MARGIN, BACK_Y = 4, BACK_WIDTH = 36, BACK_HEIGHT = 17;
    private static final int CHECKBOX_SIZE = 13;
    private static final int CHOICE_WIDTH = 76, ARROW_WIDTH = 12;
    /** The slider's hit area starts this far below the top of its row, under the label. */
    private static final int SLIDER_HIT_TOP = 14, SLIDER_TRACK_Y = 21, SLIDER_INSET = 6;
    private static final int BUTTON_GAP = 4;
    private static final int TEXT_BASELINE = 14;
    /** A line of a text row, the space above and below all of them, and the space beside them. */
    private static final int LINE_HEIGHT = 13, TEXT_PADDING = 3, TEXT_INSET = 2;
    /** What is left of a text that was cut ends with this. */
    private static final String CUT = "..";
    /** The client's fonts have a glyph for each character below this, and fail with any other. */
    private static final int GLYPHS = 256;

    static final int LABEL_COLOUR = 0xff981f;
    static final int HOVER_COLOUR = 0xffffff;
    static final int VALUE_COLOUR = 0xffff00;
    private static final int DARK = 0x23201b, SHADOW = 0x332d25, STONE = 0x4d4233, STONE_HOVER = 0x5d5141;
    private static final int HIGHLIGHT = 0x766654;
    private static final int CHECK_FILL = 0x27251f, CHECK_BORDER = 0xa69a7d, CHECK_INNER = 0x514c40;
    private static final int CHECK_MARK = 0x72bd58;

    /** One page of rows, with the title its header shows. */
    static final class Page {
        final String title;
        final List<Row> rows = new ArrayList<>();

        Page(String title) {
            this.title = title;
        }

        /** Adds a check box. */
        Page toggle(String label, BooleanSupplier value, Consumer<Boolean> apply) {
            return add(new Row(TOGGLE, label, null, () -> value.getAsBoolean() ? 1 : 0,
                    on -> apply.accept(on == 1), null, null));
        }

        /**
         * Adds a choice between named values. The arrows step through them and wrap around; the right click menu lists
         * every value.
         *
         * @param index the position of the current value in {@code names}
         */
        Page choice(String label, String[] names, IntSupplier index, IntConsumer apply) {
            if (names.length > PARTS - SELECT) throw new IllegalArgumentException("too many values: " + label);
            return add(new Row(CHOICE, label, names, index, apply, null, null));
        }

        /**
         * Adds a slider with one step per name, the first on the left.
         *
         * @param index the current step
         */
        Page slider(String label, String[] steps, IntSupplier index, IntConsumer apply) {
            if (steps.length < 2 || steps.length > PARTS) throw new IllegalArgumentException("bad steps: " + label);
            return add(new Row(SLIDER, label, steps, index, apply, null, null));
        }

        /** Adds a row of buttons that share the width. */
        Page buttons(Button... buttons) {
            if (buttons.length == 0 || buttons.length > PARTS) throw new IllegalArgumentException("bad buttons");
            return add(new Row(BUTTONS, null, null, () -> 0, null, buttons, null));
        }

        /**
         * Adds text that is wrapped over as many lines as it needs and cannot be clicked. It is read again by every
         * {@link #refresh}, so it may change while the page is open.
         */
        Page text(Supplier<String> text) {
            return add(new Row(TEXT, null, null, null, null, null, text));
        }

        /**
         * Adds a key that a click on the row changes to the next key pressed, see {@link #captureKey}.
         *
         * @param name  the name of the current key
         * @param apply takes the new key, or {@link #NONE} to clear it
         */
        Page key(String label, Supplier<String> name, IntConsumer apply) {
            return add(new Row(KEY, label, null, () -> 0, apply, null, name));
        }

        /**
         * Adds an amount that a click on the row lets the player type, see {@link #typeKey}.
         *
         * @param amount the text of the current amount
         * @param apply  takes the new amount
         */
        Page amount(String label, Supplier<String> amount, IntConsumer apply) {
            return add(new Row(AMOUNT, label, null, () -> 0, apply, null, amount));
        }

        private Page add(Row row) {
            if (rows.size() == MAX_ROWS) throw new IllegalStateException("a page holds at most " + MAX_ROWS + " rows");
            rows.add(row);
            return this;
        }
    }

    /** A button: its text, its menu option, and what it does. */
    static final class Button {
        final String label;
        final String option;
        final Runnable action;

        Button(String label, String option, Runnable action) {
            this.label = label;
            this.option = option;
            this.action = action;
        }
    }

    static final class Row {
        final int kind;
        final String label;
        final String[] names;
        final IntSupplier value;
        final IntConsumer apply;
        final Button[] buttons;
        /** What a text row says, or the name of a key row's key. */
        final Supplier<String> text;
        /** What {@link #text} said at the last {@link #refresh}, and the lines it was wrapped into. */
        private String shown;
        private List<String> lines = List.of();

        private Row(int kind, String label, String[] names, IntSupplier value, IntConsumer apply, Button[] buttons,
                Supplier<String> text) {
            this.kind = kind;
            this.label = label;
            this.names = names;
            this.value = value;
            this.apply = apply;
            this.buttons = buttons;
            this.text = text;
        }

        int height() {
            return switch (kind) {
                case TOGGLE -> TOGGLE_HEIGHT;
                case CHOICE, KEY, AMOUNT -> CHOICE_HEIGHT;
                case SLIDER -> SLIDER_HEIGHT;
                case TEXT -> lines.size() * LINE_HEIGHT + TEXT_PADDING * 2;
                default -> BUTTONS_HEIGHT;
            };
        }

        /** The current value as an index into {@link #names}, kept inside it. */
        int index() {
            return Math.max(0, Math.min(names.length - 1, value.getAsInt()));
        }
    }

    private final Page home;
    /** Every page a {@link #link} button opens, so the client can open one directly. */
    private final List<Page> linked = new ArrayList<>();
    private Page page;
    private int scroll;
    /** The slider row a left click started dragging, or -1. */
    private int dragRow = -1;
    /** The key row that waits for its key, or -1. */
    private int captureRow = -1;
    /** What was typed into the amount row that waits. */
    private String typed = "";
    /** The font the rows were last drawn with, which the text rows are measured with, or null before that. */
    private JagFont font;

    OptionsPanel(Page home) {
        this.home = home;
        this.page = home;
    }

    Page page() {
        return page;
    }

    Page home() {
        return home;
    }

    /** Shows a page from its top. */
    void open(Page next) {
        page = next;
        scroll = 0;
        dragRow = -1;
        captureRow = -1;
        refresh();
    }

    /**
     * Reads the text rows of the open page and wraps them into the width the rows have. That can change the height of the
     * page, so the scroll position is kept inside it.
     *
     * @return true when a text changed, so the panel has to be drawn again
     */
    boolean refresh() {
        boolean changed = false;
        for (Row row : page.rows) {
            if (row.kind != TEXT) continue;
            String text = row.text.get();
            changed |= !text.equals(row.shown);
            row.shown = text;
        }
        wrapTexts(WIDTH - MARGIN - left());
        // a word that is cut can save a line here, so the page may fit after all, with some of the width unused
        if (scrollable()) wrapTexts(right() - left());
        setScroll(scroll);
        return changed;
    }

    private void wrapTexts(int width) {
        for (Row row : page.rows)
            if (row.kind == TEXT) row.lines = wrap(row.shown, font, width - TEXT_INSET * 2);
    }

    /**
     * Breaks text between words into lines of at most the given width. A word that is too wide for a line of its own is
     * cut, and a character the client's fonts do not have becomes a question mark.
     *
     * @param font the font to measure with, or null to keep the text on one line
     */
    static List<String> wrap(String text, JagFont font, int width) {
        StringBuilder known = new StringBuilder(text);
        for (int index = 0; index < known.length(); index++)
            if (known.charAt(index) >= GLYPHS) known.setCharAt(index, '?');
        if (font == null) return List.of(known.toString());
        List<String> lines = new ArrayList<>();
        String line = "";
        for (String word : known.toString().trim().split("\\s+")) {
            String longer = line.isEmpty() ? word : line + " " + word;
            if (font.method472((byte) 35, longer) <= width) {
                line = longer;
                continue;
            }
            if (!line.isEmpty()) lines.add(line);
            line = cut(word, font, width);
        }
        lines.add(line);
        return lines;
    }

    /** The word, or as much of its start as fits together with {@link #CUT}. */
    private static String cut(String word, JagFont font, int width) {
        if (font.method472((byte) 35, word) <= width) return word;
        int length = 0;
        while (font.method472((byte) 35, word.substring(0, length + 1) + CUT) <= width) length++;
        return word.substring(0, length) + CUT;
    }

    /** Goes back to the home page. */
    void back() {
        open(home);
    }

    /** A button that opens a page. */
    Button link(String label, Page target) {
        if (!linked.contains(target)) linked.add(target);
        return new Button(label, "Open @gre@" + label, () -> open(target));
    }

    /** The page a link button opens that has a title, or null when no link opens such a page. */
    Page page(String title) {
        for (Page linkedPage : linked) {
            if (linkedPage.title.equals(title)) return linkedPage;
        }
        return null;
    }

    int scroll() {
        return scroll;
    }

    /** Sets the scroll position, kept between the top and the last row. */
    void setScroll(int position) {
        scroll = Math.max(0, Math.min(position, maxScroll()));
    }

    /**
     * Scrolls by a number of pixels, positive downwards.
     *
     * @return true when the rows moved
     */
    boolean scrollBy(int pixels) {
        int before = scroll;
        setScroll(scroll + pixels);
        return scroll != before;
    }

    /** The height of all rows of the open page, with the padding above and below them. */
    int contentHeight() {
        int height = PADDING * 2;
        for (Row row : page.rows) height += row.height() + GAP;
        return page.rows.isEmpty() ? height : height - GAP;
    }

    int maxScroll() {
        return Math.max(0, contentHeight() - VIEW_HEIGHT);
    }

    /** True when the rows do not fit, so the panel draws a scrollbar and the rows leave room for it. */
    boolean scrollable() {
        return contentHeight() > VIEW_HEIGHT;
    }

    private int left() {
        return MARGIN;
    }

    private int right() {
        return scrollable() ? SCROLLBAR_X - 3 : WIDTH - MARGIN;
    }

    /** Where a row starts, after scrolling. */
    int rowTop(int row) {
        int top = VIEW_TOP + PADDING - scroll;
        for (int index = 0; index < row; index++) top += page.rows.get(index).height() + GAP;
        return top;
    }

    /** The element at a point of the panel, or {@link #NONE}. */
    int elementAt(int x, int y) {
        if (page != home && x >= BACK_X && x < BACK_X + BACK_WIDTH && y >= BACK_Y && y < BACK_Y + BACK_HEIGHT)
            return BACK;
        if (y < VIEW_TOP || y >= VIEW_TOP + VIEW_HEIGHT || x < left() || x >= right()) return NONE;
        int top = VIEW_TOP + PADDING - scroll;
        for (int index = 0; index < page.rows.size(); index++) {
            Row row = page.rows.get(index);
            if (y >= top && y < top + row.height()) {
                int part = partAt(row, x, y - top);
                return part == NONE ? NONE : index * PARTS + part;
            }
            top += row.height() + GAP;
        }
        return NONE;
    }

    private int partAt(Row row, int x, int y) {
        switch (row.kind) {
            case TOGGLE:
                return 0;
            case CHOICE:
                // only the value box acts, so a stray click on the label cannot switch the layout or supersampling
                int boxLeft = right() - CHOICE_WIDTH;
                return x < boxLeft ? NONE : x < boxLeft + ARROW_WIDTH ? PREVIOUS : NEXT;
            case KEY:
            case AMOUNT:
                return x < right() - CHOICE_WIDTH ? NONE : CAPTURE;
            case SLIDER:
                return y < SLIDER_HIT_TOP ? NONE : stepAt(row, x);
            case TEXT:
                return NONE;
            default:
                int width = buttonWidth(row);
                for (int button = 0; button < row.buttons.length; button++) {
                    int buttonLeft = left() + button * (width + BUTTON_GAP);
                    if (x >= buttonLeft && x < buttonLeft + width) return button;
                }
                return NONE;
        }
    }

    /** The slider step nearest to a point, kept on the slider. */
    private int stepAt(Row row, int x) {
        int trackLeft = left() + SLIDER_INSET, trackWidth = right() - SLIDER_INSET - trackLeft;
        int steps = row.names.length - 1;
        int step = Math.round((x - trackLeft) * steps / (float) trackWidth);
        return Math.max(0, Math.min(steps, step));
    }

    private int stepX(Row row, int step) {
        int trackLeft = left() + SLIDER_INSET, trackWidth = right() - SLIDER_INSET - trackLeft;
        return trackLeft + trackWidth * step / (row.names.length - 1);
    }

    private int buttonWidth(Row row) {
        int count = row.buttons.length;
        return (right() - left() - BUTTON_GAP * (count - 1)) / count;
    }

    private Row row(int element) {
        int index = element / PARTS;
        return element < 0 || element == BACK || index >= page.rows.size() ? null : page.rows.get(index);
    }

    /** The menu text of an element, or null when there is none. */
    String option(int element) {
        if (element == BACK) return page == home ? null : "Back";
        Row row = row(element);
        if (row == null) return null;
        int part = element % PARTS;
        switch (row.kind) {
            case TOGGLE:
                return "Toggle @gre@" + row.label;
            case CHOICE:
                int value = choiceTarget(row, part);
                return value == NONE ? null : "Set @gre@" + row.label + "@whi@: " + row.names[value];
            case SLIDER:
                return part < row.names.length ? "Set @gre@" + row.label + "@whi@: " + row.names[part] : null;
            case TEXT:
                return null;
            case KEY:
                return part == CAPTURE ? "Set key @gre@" + row.label : part == CLEAR ? "Clear @gre@" + row.label : null;
            case AMOUNT:
                return part == CAPTURE ? "Change @gre@" + row.label : null;
            default:
                return part < row.buttons.length ? row.buttons[part].option : null;
        }
    }

    /** The value a choice element picks, or {@link #NONE}. */
    private static int choiceTarget(Row row, int part) {
        int count = row.names.length;
        if (part == PREVIOUS) return (row.index() + count - 1) % count;
        if (part == NEXT) return (row.index() + 1) % count;
        return part - SELECT < count ? part - SELECT : NONE;
    }

    /**
     * The elements to add to the menu for the element under the mouse, bottom row first, so that the element itself is
     * the last one and the left click. Over a choice the menu also lists every other value, and over a key it offers to
     * clear it.
     */
    int[] menuElements(int element) {
        Row row = row(element);
        if (row != null && row.kind == KEY)
            return new int[] {element - element % PARTS + CLEAR, element - element % PARTS + CAPTURE};
        if (row == null || row.kind != CHOICE) return option(element) == null ? new int[0] : new int[] {element};
        int base = element - element % PARTS;
        int current = row.index(), left = choiceTarget(row, element % PARTS);
        int[] elements = new int[row.names.length];
        int count = 0;
        // the menu lists rows from the last added down, so the values are added last first to read in order
        for (int value = row.names.length - 1; value >= 0; value--) {
            if (value != current && value != left) elements[count++] = base + SELECT + value;
        }
        elements[count++] = element;
        return java.util.Arrays.copyOf(elements, count);
    }

    /**
     * Uses an element: flips a check box, picks a value, presses a button, clears a key or waits for a new one, or
     * waits for an amount. An amount that was being typed is saved first.
     *
     * @param drag true for a left click, after which a slider follows the mouse while the button is held
     * @return true when anything was used
     */
    boolean use(int element, boolean drag) {
        dragRow = -1;
        finishTyping();
        captureRow = -1;
        if (element == BACK) {
            if (page == home) return false;
            back();
            return true;
        }
        Row row = row(element);
        if (row == null) return false;
        int part = element % PARTS;
        switch (row.kind) {
            case TOGGLE:
                row.apply.accept(row.value.getAsInt() == 1 ? 0 : 1);
                return true;
            case CHOICE:
                int value = choiceTarget(row, part);
                if (value == NONE) return false;
                if (value != row.index()) row.apply.accept(value);
                return true;
            case SLIDER:
                if (part >= row.names.length) return false;
                if (part != row.index()) row.apply.accept(part);
                if (drag) dragRow = element / PARTS;
                return true;
            case TEXT:
                return false;
            case KEY:
                if (part == CAPTURE) captureRow = element / PARTS;
                else if (part == CLEAR) row.apply.accept(NONE);
                else return false;
                return true;
            case AMOUNT:
                if (part != CAPTURE) return false;
                captureRow = element / PARTS;
                typed = "";
                return true;
            default:
                if (part >= row.buttons.length) return false;
                row.buttons[part].action.run();
                return true;
        }
    }

    /**
     * Moves the slider a left click started on to the step nearest the mouse, while the button is held.
     *
     * @return true when its value changed
     */
    boolean drag(int x) {
        if (dragRow < 0 || dragRow >= page.rows.size()) return false;
        Row row = page.rows.get(dragRow);
        int step = stepAt(row, x);
        if (step == row.index()) return false;
        row.apply.accept(step);
        return true;
    }

    /** Stops following the mouse, once the button is released. */
    void endDrag() {
        dragRow = -1;
    }

    boolean dragging() {
        return dragRow >= 0;
    }

    /** True while a key row waits for its key, or an amount row for its amount. */
    boolean capturing() {
        return captureRow >= 0;
    }

    /** Gives the waiting row its key, or clears it with {@link #NONE}. */
    void captureKey(int key) {
        if (!capturing() || typing()) return;
        Row row = page.rows.get(captureRow);
        captureRow = -1;
        row.apply.accept(key);
    }

    /** True while an amount row waits for its amount. */
    boolean typing() {
        return capturing() && page.rows.get(captureRow).kind == AMOUNT;
    }

    /**
     * Gives the waiting amount row a typed key: a digit, a point, one of the letters {@link AmountInput} knows,
     * Backspace, or Enter to save the amount.
     */
    void typeKey(int key) {
        if (!typing()) return;
        if (key == 10 || key == 13) finishTyping();
        else if (key == 8) typed = typed.substring(0, Math.max(0, typed.length() - 1));
        else if (AmountInput.accepts(typed, key)) typed += (char) key;
    }

    /** Saves the amount typed so far and stops waiting. A row in which nothing was typed stays as it was. */
    void finishTyping() {
        if (!typing()) return;
        Row row = page.rows.get(captureRow);
        captureRow = -1;
        if (!typed.isEmpty() && !typed.equals(".")) row.apply.accept(AmountInput.parse(typed));
    }

    /** Stops waiting for a key or an amount and leaves the row as it was. */
    void endCapture() {
        captureRow = -1;
    }

    /**
     * Finds text of the open page that does not fit its place: the title beside the back button, a label beside its
     * check box, choice, key or slider value, a choice value between its arrows, a key's name, a button's text, or a
     * line of a text row.
     *
     * @return the first text that does not fit, or null when all of it does
     */
    String overflow(JagFont font, JagFont titleFont) {
        this.font = font;
        refresh();
        int titleRoom = WIDTH - (BACK_X + BACK_WIDTH + 2) * 2;
        if (titleFont.method472((byte) 35, page.title) > titleRoom) return page.title;
        int width = right() - left();
        for (Row row : page.rows) {
            int label = row.label == null ? 0 : font.method472((byte) 35, row.label) + 4;
            switch (row.kind) {
                case TOGGLE -> {
                    if (label > width - CHECKBOX_SIZE - 4) return row.label;
                }
                case CHOICE -> {
                    if (label > width - CHOICE_WIDTH - 2) return row.label;
                    for (String name : row.names) {
                        if (font.method472((byte) 35, name) > CHOICE_WIDTH - ARROW_WIDTH * 2) return name;
                    }
                }
                case KEY -> {
                    if (label > width - CHOICE_WIDTH - 2) return row.label;
                    for (String name : new String[] {row.text.get(), PRESS_A_KEY}) {
                        if (font.method472((byte) 35, name) > CHOICE_WIDTH - 4) return name;
                    }
                }
                case AMOUNT -> {
                    if (label > width - CHOICE_WIDTH - 2) return row.label;
                    for (String amount : new String[] {row.text.get(), WIDEST_AMOUNT}) {
                        if (font.method472((byte) 35, amount) > CHOICE_WIDTH - 4) return amount;
                    }
                }
                case SLIDER -> {
                    for (String name : row.names) {
                        if (label + font.method472((byte) 35, name) + 4 > width) return row.label + " " + name;
                    }
                }
                case TEXT -> {
                    for (String line : row.lines) {
                        if (font.method472((byte) 35, line) > width - TEXT_INSET * 2) return line;
                    }
                }
                default -> {
                    for (Button button : row.buttons) {
                        if (font.method472((byte) 35, button.label) > buttonWidth(row) - 4) return button.label;
                    }
                }
            }
        }
        return null;
    }

    /**
     * Draws the open page into the current {@link Drawable} target, which must be the side panel. The client draws the
     * scrollbar afterwards when {@link #scrollable()}.
     *
     * @param font      the font of the rows, or null to leave out all text
     * @param titleFont the font of the page title, or null
     * @param hovered   the element under the mouse, drawn highlighted
     */
    void draw(JagFont font, JagFont titleFont, int hovered) {
        this.font = font;
        refresh();
        if (page != home) drawButton(BACK_X, BACK_Y, BACK_WIDTH, BACK_HEIGHT, "Back", hovered == BACK, font);
        if (titleFont != null)
            titleFont.drawString(page.title, LABEL_COLOUR, (WIDTH - titleFont.method472((byte) 35, page.title)) / 2,
                    18, true);
        Drawable.drawHorizontalLine(SHADOW, MARGIN, HEADER_HEIGHT - 2, WIDTH - MARGIN * 2);
        Drawable.drawHorizontalLine(HIGHLIGHT, MARGIN, HEADER_HEIGHT - 1, WIDTH - MARGIN * 2);

        int startX = Drawable.startX, startY = Drawable.startY, endX = Drawable.endX, endY = Drawable.endY;
        Drawable.startY = Math.max(startY, VIEW_TOP);
        Drawable.endY = Math.min(endY, VIEW_TOP + VIEW_HEIGHT);
        try {
            int top = VIEW_TOP + PADDING - scroll;
            for (int index = 0; index < page.rows.size(); index++) {
                Row row = page.rows.get(index);
                if (top + row.height() > VIEW_TOP && top < VIEW_TOP + VIEW_HEIGHT) {
                    int part = hovered >= 0 && hovered != BACK && hovered / PARTS == index ? hovered % PARTS : NONE;
                    drawRow(row, top, part, index == captureRow, font);
                }
                top += row.height() + GAP;
            }
        } finally {
            Drawable.startX = startX;
            Drawable.startY = startY;
            Drawable.endX = endX;
            Drawable.endY = endY;
        }
    }

    private void drawRow(Row row, int top, int hoveredPart, boolean capturing, JagFont font) {
        int left = left(), right = right();
        boolean hovered = hoveredPart != NONE;
        switch (row.kind) {
            case TOGGLE -> {
                drawLabel(font, row.label, left + 2, top + TEXT_BASELINE, hovered);
                drawCheckbox(right - CHECKBOX_SIZE - 1, top + (TOGGLE_HEIGHT - CHECKBOX_SIZE) / 2,
                        row.value.getAsInt() == 1);
            }
            case CHOICE -> {
                drawLabel(font, row.label, left + 2, top + TEXT_BASELINE, hovered);
                int boxLeft = right - CHOICE_WIDTH;
                Drawable.drawFullRect(boxLeft, top + 2, CHOICE_WIDTH, CHOICE_HEIGHT - 4, DARK);
                Drawable.drawRect(boxLeft, top + 2, CHOICE_WIDTH, CHOICE_HEIGHT - 4, STONE);
                int middle = top + CHOICE_HEIGHT / 2;
                drawArrow(boxLeft + 4, middle, false, hoveredPart == PREVIOUS ? HOVER_COLOUR : LABEL_COLOUR);
                drawArrow(right - 5, middle, true, hoveredPart == NEXT ? HOVER_COLOUR : LABEL_COLOUR);
                if (font != null) {
                    String value = row.names[row.index()];
                    int textLeft = boxLeft + ARROW_WIDTH, textWidth = CHOICE_WIDTH - ARROW_WIDTH * 2;
                    font.drawString(value, VALUE_COLOUR, textLeft + (textWidth - font.method472((byte) 35, value)) / 2,
                            top + TEXT_BASELINE, true);
                }
            }
            case KEY, AMOUNT -> {
                drawLabel(font, row.label, left + 2, top + TEXT_BASELINE, hovered);
                int boxLeft = right - CHOICE_WIDTH;
                Drawable.drawFullRect(boxLeft, top + 2, CHOICE_WIDTH, CHOICE_HEIGHT - 4, DARK);
                Drawable.drawRect(boxLeft, top + 2, CHOICE_WIDTH, CHOICE_HEIGHT - 4,
                        hovered || capturing ? HOVER_COLOUR : STONE);
                if (font != null) {
                    String name = !capturing ? row.text.get() : row.kind == KEY ? PRESS_A_KEY : typed + "*";
                    font.drawString(name, capturing ? HOVER_COLOUR : VALUE_COLOUR,
                            boxLeft + (CHOICE_WIDTH - font.method472((byte) 35, name)) / 2, top + TEXT_BASELINE, true);
                }
            }
            case SLIDER -> {
                drawLabel(font, row.label, left + 2, top + 12, hovered);
                int index = row.index();
                if (font != null) {
                    String value = row.names[index];
                    font.drawString(value, VALUE_COLOUR, right - 2 - font.method472((byte) 35, value), top + 12, true);
                }
                int trackLeft = stepX(row, 0), trackRight = stepX(row, row.names.length - 1);
                int trackY = top + SLIDER_TRACK_Y;
                Drawable.drawFullRect(trackLeft, trackY - 2, trackRight - trackLeft + 1, 5, DARK);
                Drawable.drawRect(trackLeft, trackY - 2, trackRight - trackLeft + 1, 5, STONE);
                if (row.names.length <= 12) {
                    for (int step = 0; step < row.names.length; step++)
                        Drawable.drawVerticalLine(HIGHLIGHT, stepX(row, step), trackY + 4, 3);
                }
                int knob = stepX(row, index);
                Drawable.drawFullRect(knob - 3, trackY - 5, 7, 11, hovered ? STONE_HOVER : STONE);
                Drawable.drawRect(knob - 3, trackY - 5, 7, 11, hovered ? HOVER_COLOUR : HIGHLIGHT);
            }
            case TEXT -> {
                int baseline = top + TEXT_PADDING;
                for (String line : row.lines) {
                    baseline += LINE_HEIGHT;
                    if (font != null) font.drawString(line, VALUE_COLOUR, left + TEXT_INSET, baseline - 2, true);
                }
            }
            default -> {
                int width = buttonWidth(row);
                for (int button = 0; button < row.buttons.length; button++) {
                    drawButton(left + button * (width + BUTTON_GAP), top + 1, width, BUTTONS_HEIGHT - 2,
                            row.buttons[button].label, hoveredPart == button, font);
                }
            }
        }
    }

    private static void drawLabel(JagFont font, String text, int x, int baseline, boolean hovered) {
        if (font != null) font.drawString(text, hovered ? HOVER_COLOUR : LABEL_COLOUR, x, baseline, true);
    }

    /** A stone button with a raised edge and its text in the middle. */
    private static void drawButton(int x, int y, int width, int height, String text, boolean hovered, JagFont font) {
        Drawable.drawFullRect(x, y, width, height, hovered ? STONE_HOVER : STONE);
        Drawable.drawHorizontalLine(HIGHLIGHT, x, y, width);
        Drawable.drawVerticalLine(HIGHLIGHT, x, y, height);
        Drawable.drawHorizontalLine(SHADOW, x, y + height - 1, width);
        Drawable.drawVerticalLine(SHADOW, x + width - 1, y, height);
        if (font != null) {
            font.drawString(text, hovered ? HOVER_COLOUR : LABEL_COLOUR,
                    x + (width - font.method472((byte) 35, text)) / 2, y + height / 2 + 5, true);
        }
    }

    /** A check box like the login screen's, with a green tick when on. */
    private static void drawCheckbox(int x, int y, boolean on) {
        Drawable.drawFullRect(x, y, CHECKBOX_SIZE, CHECKBOX_SIZE, CHECK_FILL);
        Drawable.drawRect(x, y, CHECKBOX_SIZE, CHECKBOX_SIZE, CHECK_BORDER);
        Drawable.drawRect(x + 1, y + 1, CHECKBOX_SIZE - 2, CHECKBOX_SIZE - 2, CHECK_INNER);
        if (!on) return;
        for (int step = 0; step < 3; step++) Drawable.drawFullRect(x + 3 + step, y + 6 + step, 2, 2, CHECK_MARK);
        for (int step = 0; step < 6; step++) Drawable.drawFullRect(x + 5 + step, y + 8 - step, 2, 2, CHECK_MARK);
    }

    /** A small triangle pointing left or right, with its tip at x. */
    private static void drawArrow(int x, int middle, boolean pointsRight, int colour) {
        for (int column = 0; column < 4; column++) {
            int lineX = pointsRight ? x - column : x + column;
            Drawable.drawVerticalLine(colour, lineX, middle - column, column * 2 + 1);
        }
    }
}
