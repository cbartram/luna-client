import luna.ClientConfiguration;
import luna.ClientConfigurationFixture;
import luna.TabKeybinds;

import java.io.RandomAccessFile;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Properties;
import java.util.Set;

/**
 * Checks the settings panel that replaces the options tab: where each row and part is hit, scrolling, what using each
 * kind of row does, text that wraps and changes, drawing and clipping, the real pages, that the server rows click the
 * options tab's own buttons, that the client rows apply and persist, how the presets and sliders of the sky work
 * together, what the GPU page and the chat say in each state of the GPU renderer, and that the menu offers and runs the
 * element under the mouse.
 */
public final class OptionsPanelTest {
    private static final int SENTINEL = 0x00ff00ff;

    /** Every options tab button the panel clicks: button, varp, the value it sets. */
    private static final int[][] SERVER_BUTTONS = {
            {906, 166, 1}, {908, 166, 2}, {910, 166, 3}, {912, 166, 4},
            {930, 168, 4}, {931, 168, 3}, {932, 168, 2}, {933, 168, 1}, {934, 168, 0},
            {941, 169, 4}, {942, 169, 3}, {943, 169, 2}, {944, 169, 1}, {945, 169, 0},
            {914, 170, 1}, {913, 170, 0}, {915, 171, 0}, {916, 171, 1}, {957, 287, 1}, {958, 287, 0},
            {12464, 427, 1}, {12465, 427, 0},
    };

    public static void main(String[] args) throws Exception {
        try (ClientConfigurationFixture configurationFixture = ClientConfigurationFixture.install()) {
            Varp[] previousVarps = Varp.varpTable;
            JagInterface[] previousInterfaces = JagInterface.interfaces;
            boolean previousFps = client.fps;
            int previousDistance = SceneGraph.getResizableDrawDistanceIncrease();
            int previousThreads = ParallelRasterizer.getThreadCount();
            int previousSupersample = SceneSupersampler.factor();
            ClientSettings previousSettings = client.settings;
            try {
                client.settings = new ClientSettings();
                hitTesting();
                using();
                dragging();
                scrolling();
                wrapping();
                texts();
                drawing();
                pages();
                serverRows(configurationFixture);
                clientRows(configurationFixture);
                farRows(configurationFixture);
                skyRows(configurationFixture);
                npcColourRows(configurationFixture);
                vialSmash();
                gpuStatus();
                gpuNotice();
                shown();
                menuInput();
                xpButtonSetup();
                cacheChecks();
            } finally {
                Varp.varpTable = previousVarps;
                JagInterface.interfaces = previousInterfaces;
                client.fps = previousFps;
                SceneGraph.setResizableDrawDistanceIncrease(previousDistance);
                ParallelRasterizer.setThreadCount(previousThreads);
                SceneSupersampler.setFactor(previousSupersample);
                client.settings = previousSettings;
                GpuRenderer.setBackend(null);
            }
            System.out.println("OptionsPanelTest passed");
        }
    }

    /** A home page with one row of each kind, and a second page its first button opens. */
    private static final class Sample {
        final int[] toggled = {0}, chosen = {0}, slid = {1}, pressed = {0};
        final OptionsPanel.Page home = new OptionsPanel.Page("Home");
        final OptionsPanel.Page second = new OptionsPanel.Page("Second");
        final OptionsPanel panel = new OptionsPanel(home);

        Sample() {
            home.toggle("Toggle", () -> toggled[0] == 1, on -> toggled[0] = on ? 1 : 0)
                    .choice("Choice", new String[] {"A", "B", "C"}, () -> chosen[0], value -> chosen[0] = value)
                    .slider("Slider", new String[] {"0", "1", "2", "3", "4"}, () -> slid[0], step -> slid[0] = step)
                    .buttons(panel.link("Second", second),
                            new OptionsPanel.Button("Press", "Press it", () -> pressed[0]++));
            second.toggle("Other", () -> false, on -> { });
        }

        int middle(int row) {
            return panel.rowTop(row) + panel.page().rows.get(row).height() / 2;
        }
    }

    private static void hitTesting() {
        Sample sample = new Sample();
        OptionsPanel panel = sample.panel;
        check(!panel.scrollable(), "four rows fit without a scrollbar");
        check(panel.elementAt(60, sample.middle(0)) == 0, "a check box row is hit across its width");
        check(panel.elementAt(3, sample.middle(0)) == OptionsPanel.NONE
                        && panel.elementAt(OptionsPanel.WIDTH - 3, sample.middle(0)) == OptionsPanel.NONE,
                "the margins are not part of a row");
        int choice = OptionsPanel.PARTS;
        check(panel.elementAt(20, sample.middle(1)) == OptionsPanel.NONE,
                "the label of a choice does nothing, so a stray click cannot change it");
        check(panel.elementAt(OptionsPanel.WIDTH - 6 - 38, sample.middle(1)) == choice + OptionsPanel.NEXT,
                "the value of a choice picks the next value");
        check(panel.elementAt(OptionsPanel.WIDTH - 6 - 76 + 5, sample.middle(1)) == choice + OptionsPanel.PREVIOUS,
                "the left arrow of a choice picks the previous value");
        check(panel.elementAt(OptionsPanel.WIDTH - 10, sample.middle(1)) == choice + OptionsPanel.NEXT,
                "the right arrow of a choice picks the next value");
        int slider = 2 * OptionsPanel.PARTS, sliderTop = panel.rowTop(2);
        check(panel.elementAt(60, sliderTop + 4) == OptionsPanel.NONE, "the label of a slider is not a step");
        check(panel.elementAt(7, sliderTop + 21) == slider, "the left end of a slider is its first step");
        check(panel.elementAt(OptionsPanel.WIDTH - 7, sliderTop + 21) == slider + 4,
                "the right end of a slider is its last step");
        check(panel.elementAt(OptionsPanel.WIDTH / 2, sliderTop + 21) == slider + 2,
                "the middle of a slider is its middle step");
        int buttons = 3 * OptionsPanel.PARTS;
        check(panel.elementAt(20, sample.middle(3)) == buttons && panel.elementAt(170, sample.middle(3)) == buttons + 1,
                "each button of a row is hit on its own half");
        check(panel.elementAt(OptionsPanel.WIDTH / 2, sample.middle(3)) == OptionsPanel.NONE,
                "the gap between two buttons hits nothing");
        check(panel.elementAt(60, panel.rowTop(3) + 40) == OptionsPanel.NONE, "below the last row is nothing");
        check(panel.elementAt(10, 10) == OptionsPanel.NONE, "the home page has no back button");

        check("Toggle @gre@Toggle".equals(panel.option(0)), "a check box offers Toggle");
        check("Set @gre@Choice@whi@: B".equals(panel.option(choice + OptionsPanel.NEXT))
                        && "Set @gre@Choice@whi@: C".equals(panel.option(choice + OptionsPanel.PREVIOUS)),
                "the arrows of a choice name the value they pick, wrapping around");
        check("Set @gre@Slider@whi@: 3".equals(panel.option(slider + 3)), "a slider step names its value");
        check("Open @gre@Second".equals(panel.option(buttons)) && "Press it".equals(panel.option(buttons + 1)),
                "buttons offer their own options");
        check(panel.option(OptionsPanel.BACK) == null && panel.option(OptionsPanel.NONE) == null
                        && panel.option(9 * OptionsPanel.PARTS) == null && panel.option(slider + 9) == null,
                "nothing is offered for the home page's back button, no element, a missing row or step");

        int[] menu = panel.menuElements(choice + OptionsPanel.NEXT);
        check(Arrays.equals(menu, new int[] {choice + OptionsPanel.SELECT + 2, choice + OptionsPanel.NEXT}),
                "a choice's menu lists the values the arrows do not pick, with the arrow as the left click");
        check(Arrays.equals(panel.menuElements(0), new int[] {0}), "other rows offer only themselves");
        check(panel.menuElements(OptionsPanel.NONE).length == 0, "nothing under the mouse offers nothing");

        check((OptionsPanel.MAX_ROWS - 1) * OptionsPanel.PARTS + OptionsPanel.PARTS - 1 < OptionsPanel.BACK,
                "every element of a full page stays below the back button");
        check(client.OPTIONS_ACTION + OptionsPanel.BACK <= 11999, "the panel's actions stay in its allocated range");
        OptionsPanel.Page full = new OptionsPanel.Page("Full");
        for (int row = 0; row < OptionsPanel.MAX_ROWS; row++) full.toggle("Row " + row, () -> false, on -> { });
        try {
            full.toggle("One too many", () -> false, on -> { });
            throw new AssertionError("a page refuses a row past MAX_ROWS");
        } catch (IllegalStateException expected) {
            // the page is full
        }
    }

    private static void using() {
        Sample sample = new Sample();
        OptionsPanel panel = sample.panel;
        int choice = OptionsPanel.PARTS, slider = 2 * OptionsPanel.PARTS, buttons = 3 * OptionsPanel.PARTS;
        check(panel.use(0, false) && sample.toggled[0] == 1, "a check box turns on");
        check(panel.use(0, false) && sample.toggled[0] == 0, "and off again");
        check(panel.use(choice + OptionsPanel.PREVIOUS, false) && sample.chosen[0] == 2,
                "the previous value of the first wraps to the last");
        check(panel.use(choice + OptionsPanel.NEXT, false) && sample.chosen[0] == 0,
                "the next value of the last wraps to the first");
        check(panel.use(choice + OptionsPanel.SELECT + 1, false) && sample.chosen[0] == 1, "a listed value is picked");
        check(!panel.use(choice + OptionsPanel.SELECT + 3, false) && sample.chosen[0] == 1, "a missing value is not");
        check(panel.use(slider + 4, false) && sample.slid[0] == 4, "a slider step is picked");
        check(panel.use(buttons + 1, false) && sample.pressed[0] == 1, "a button runs its action");
        check(panel.use(buttons, false) && panel.page() == sample.second, "a link opens its page");
        check(panel.elementAt(10, 10) == OptionsPanel.BACK && "Back".equals(panel.option(OptionsPanel.BACK)),
                "every other page has a back button");
        check(panel.use(OptionsPanel.BACK, false) && panel.page() == sample.home, "the back button goes home");
        check(!panel.use(OptionsPanel.BACK, false) && !panel.use(OptionsPanel.NONE, false),
                "the back button does nothing at home, and no element does nothing");
    }

    private static void dragging() {
        Sample sample = new Sample();
        OptionsPanel panel = sample.panel;
        int slider = 2 * OptionsPanel.PARTS;
        panel.use(slider + 2, false);
        check(!panel.dragging() && !panel.drag(OptionsPanel.WIDTH - 7), "a step picked from the menu is not dragged");
        panel.use(slider + 2, true);
        check(panel.dragging() && sample.slid[0] == 2, "a left click on a slider starts dragging it");
        check(panel.drag(OptionsPanel.WIDTH - 7) && sample.slid[0] == 4, "the slider follows the mouse");
        check(!panel.drag(OptionsPanel.WIDTH + 40) && sample.slid[0] == 4, "and stops at its last step");
        check(panel.drag(-40) && sample.slid[0] == 0, "and at its first step");
        panel.endDrag();
        check(!panel.dragging() && !panel.drag(OptionsPanel.WIDTH - 7) && sample.slid[0] == 0,
                "releasing the button ends the drag");
        panel.use(slider + 1, true);
        panel.use(0, true);
        check(!panel.dragging(), "using another row ends the drag");
    }

    private static void scrolling() {
        OptionsPanel.Page home = new OptionsPanel.Page("Long");
        for (int row = 0; row < 20; row++) home.toggle("Row " + row, () -> false, on -> { });
        OptionsPanel panel = new OptionsPanel(home);
        check(panel.scrollable() && panel.contentHeight() == 2 + 20 * 22 && panel.maxScroll() == 442 - 230,
                "twenty rows need " + panel.contentHeight() + " pixels and scroll");
        int firstRow = OptionsPanel.VIEW_TOP + 4;
        check(panel.elementAt(60, firstRow) == 0, "the first row starts at the top of the view");
        check(panel.elementAt(OptionsPanel.SCROLLBAR_X + 4, firstRow) == OptionsPanel.NONE,
                "the rows leave the scrollbar alone");
        check(panel.scrollBy(22) && panel.elementAt(60, firstRow) == OptionsPanel.PARTS, "scrolling moves the rows up");
        check(panel.elementAt(60, OptionsPanel.VIEW_TOP - 1) == OptionsPanel.NONE,
                "a row scrolled above the view is not hit");
        check(panel.scrollBy(10_000) && panel.scroll() == panel.maxScroll(), "scrolling stops at the last row");
        check(!panel.scrollBy(1), "and reports nothing moved past it");
        check(panel.elementAt(60, OptionsPanel.VIEW_TOP + OptionsPanel.VIEW_HEIGHT - 8) == 19 * OptionsPanel.PARTS,
                "the last row ends at the bottom of the view");
        panel.setScroll(-5);
        check(panel.scroll() == 0, "the scroll position cannot go above the first row");
        panel.setScroll(40);
        panel.open(home);
        check(panel.scroll() == 0, "opening a page shows its top");
    }

    /** Every character of the made up font is this wide. */
    private static final int CHARACTER = 5;

    /** Text is broken between words, and nothing it is given makes a line too wide or the font fail. */
    private static void wrapping() throws Exception {
        JagFont font = font();
        check(OptionsPanel.wrap("one two three", font, 13 * CHARACTER).equals(List.of("one two three")),
                "text as wide as the line stays on it");
        check(OptionsPanel.wrap("one two three", font, 13 * CHARACTER - 1).equals(List.of("one two", "three")),
                "a word that does not fit starts the next line");
        check(OptionsPanel.wrap("  one \n two\t", font, 100).equals(List.of("one two")), "spaces do not count");
        check(OptionsPanel.wrap("", font, 100).equals(List.of("")) && OptionsPanel.wrap(" ", font, 100).equals(List.of("")),
                "no text is an empty line");
        check(OptionsPanel.wrap("a abcdefghijkl b", font, 8 * CHARACTER).equals(List.of("a", "abcdef..", "b")),
                "a word that is too wide for a line is cut: " + OptionsPanel.wrap("a abcdefghijkl b", font, 8 * CHARACTER));
        check(OptionsPanel.wrap("a abcdefgh b", font, 8 * CHARACTER).equals(List.of("a", "abcdefgh", "b")),
                "a word that just fits is not");
        check(OptionsPanel.wrap("C:/\u7528\u6237/x \u00fc", font, 100).equals(List.of("C:/??/x \u00fc")),
                "a character the font does not have becomes a question mark");
        check(OptionsPanel.wrap("a b", null, 1).equals(List.of("a b")), "without a font nothing is measured");
        String log = "0(17) : error C1008: undefined variable ".repeat(120) + "x".repeat(5000);
        for (int width = 10; width <= 200; width += 19)
            for (String line : OptionsPanel.wrap(log, font, width))
                check(font.method472((byte) 35, line) <= width, "'" + line + "' fits into " + width);
    }

    /** A text row follows its text: what is drawn, the height of the page, where the rows below it are, and scrolling. */
    private static void texts() throws Exception {
        String[] text = {"short"};
        int[] toggled = {0};
        OptionsPanel.Page page = new OptionsPanel.Page("Text");
        page.text(() -> text[0]).toggle("Below", () -> toggled[0] == 1, on -> toggled[0] = on ? 1 : 0);
        OptionsPanel panel = new OptionsPanel(new OptionsPanel.Page("Home"));
        JagFont font = font();
        panel.open(page);
        drawPanel(panel, font);
        int oneLine = page.rows.get(0).height(), below = panel.rowTop(1);
        check(panel.elementAt(60, below + 5) == OptionsPanel.PARTS, "the row below one line of text");
        for (int y = panel.rowTop(0); y < below; y++)
            check(panel.elementAt(60, y) == OptionsPanel.NONE, "text has no element at " + y);
        check(panel.option(0) == null && panel.menuElements(0).length == 0 && !panel.use(0, true),
                "text offers nothing and cannot be used");
        check(!panel.refresh(), "the same text is no reason to draw again");

        int[] before = drawPanel(panel, font);
        text[0] = "a text that needs more than one line of the panel, in fact three lines of it";
        check(panel.refresh() && !panel.refresh(), "a new text is noticed once");
        int line = page.rows.get(0).height() - oneLine;
        check(line > 0 && line % 2 == 0 && panel.rowTop(1) == below + line
                        && panel.elementAt(60, below + line + 5) == OptionsPanel.PARTS,
                "two more lines move the row below down by " + line);
        check(!Arrays.equals(before, drawPanel(panel, font)), "the new text is drawn");
        line /= 2;

        // so many lines that the page scrolls, which takes room from the text for the scrollbar
        text[0] = "word ".repeat(140);
        panel.refresh();
        int perLine = (OptionsPanel.SCROLLBAR_X - 3 - 6 - 4 + CHARACTER) / (5 * CHARACTER);
        check(panel.scrollable() && page.rows.get(0).height() == oneLine + ((140 + perLine - 1) / perLine - 1) * line,
                "long text leaves room for the scrollbar: " + page.rows.get(0).height());
        check(panel.scrollBy(10_000) && panel.scroll() == panel.maxScroll(), "and scrolls to its end");
        int[] scrolled = drawPanel(panel, font);
        for (int y = OptionsPanel.HEADER_HEIGHT; y < OptionsPanel.HEIGHT; y++) {
            for (int x = 0; x < OptionsPanel.WIDTH; x++) {
                if (y < OptionsPanel.VIEW_TOP || y >= OptionsPanel.VIEW_TOP + OptionsPanel.VIEW_HEIGHT
                        || x >= OptionsPanel.SCROLLBAR_X)
                    check(scrolled[x + y * OptionsPanel.WIDTH] == SENTINEL, "text stays in its place, not at " + x + "," + y);
            }
        }
        check(panel.elementAt(60, OptionsPanel.VIEW_TOP + OptionsPanel.VIEW_HEIGHT - 8) == OptionsPanel.PARTS,
                "the row below ends at the bottom of the view");
        text[0] = "short";
        check(panel.refresh() && panel.scroll() == 0 && !panel.scrollable() && panel.rowTop(1) == below,
                "text that gets shorter scrolls the page back");

        // a text just short enough without a scrollbar does not flicker between the two widths
        for (int words = 1; words < 140; words++) {
            text[0] = "word ".repeat(words);
            panel.refresh();
            int height = panel.contentHeight();
            boolean scrollable = panel.scrollable();
            panel.refresh();
            check(panel.contentHeight() == height && panel.scrollable() == scrollable && (height > 230) == scrollable,
                    "the layout of " + words + " words settles");
        }
    }

    /** A font whose characters are all the same small box, for what does not depend on the real ones. */
    private static JagFont font() throws Exception {
        JagFont font = (JagFont) unsafe().allocateInstance(JagFont.class);
        font.anIntArray1505 = filled(CHARACTER);
        font.glyphWidth = filled(CHARACTER - 1);
        font.glyphHeight = filled(8);
        font.glyphAttribute1_1503 = new int[256];
        font.glyphAttribute2_1504 = new int[256];
        font.glyphData = new byte[256][(CHARACTER - 1) * 8];
        for (byte[] glyph : font.glyphData) Arrays.fill(glyph, (byte) 1);
        font.anInt1506 = 8;
        return font;
    }

    private static int[] filled(int value) {
        int[] values = new int[256];
        Arrays.fill(values, value);
        return values;
    }

    private static int[] drawPanel(OptionsPanel panel, JagFont font) {
        int[] pixels = new int[OptionsPanel.WIDTH * OptionsPanel.HEIGHT];
        Arrays.fill(pixels, SENTINEL);
        Drawable.putPixels(OptionsPanel.WIDTH, OptionsPanel.HEIGHT, pixels);
        panel.draw(font, font, OptionsPanel.NONE);
        return pixels;
    }

    private static void drawing() {
        int[] pixels = new int[OptionsPanel.WIDTH * OptionsPanel.HEIGHT];
        Sample sample = new Sample();
        int[] unticked = draw(sample.panel, OptionsPanel.NONE, pixels);
        sample.toggled[0] = 1;
        int[] ticked = draw(sample.panel, OptionsPanel.NONE, pixels);
        check(!Arrays.equals(unticked, ticked), "a ticked check box is drawn differently");
        int[] hovered = draw(sample.panel, 3 * OptionsPanel.PARTS, pixels);
        check(!Arrays.equals(ticked, hovered), "a hovered button is drawn highlighted");
        int[] home = ticked;
        sample.panel.use(3 * OptionsPanel.PARTS, false);
        int[] second = draw(sample.panel, OptionsPanel.NONE, pixels);
        check(home[10 + 10 * OptionsPanel.WIDTH] == SENTINEL && second[10 + 10 * OptionsPanel.WIDTH] != SENTINEL,
                "only pages other than home draw a back button");

        OptionsPanel.Page longPage = new OptionsPanel.Page("Long");
        for (int row = 0; row < 20; row++) longPage.choice("Row " + row, new String[] {"A", "B"}, () -> 0, value -> { });
        OptionsPanel panel = new OptionsPanel(longPage);
        panel.scrollBy(11);
        int[] scrolled = draw(panel, OptionsPanel.NONE, pixels);
        boolean inside = false;
        for (int y = 0; y < OptionsPanel.HEIGHT; y++) {
            for (int x = 0; x < OptionsPanel.WIDTH; x++) {
                boolean drawn = scrolled[x + y * OptionsPanel.WIDTH] != SENTINEL;
                if (y >= OptionsPanel.HEADER_HEIGHT && y < OptionsPanel.VIEW_TOP
                        || y >= OptionsPanel.VIEW_TOP + OptionsPanel.VIEW_HEIGHT)
                    check(!drawn, "rows are clipped to the view, but " + x + "," + y + " was drawn");
                if (y >= OptionsPanel.VIEW_TOP && y < OptionsPanel.VIEW_TOP + 3 && drawn) inside = true;
            }
        }
        check(inside, "a row cut by the top of the view is drawn up to it");
        check(Drawable.startX == 0 && Drawable.startY == 0 && Drawable.endX == OptionsPanel.WIDTH
                        && Drawable.endY == OptionsPanel.HEIGHT, "drawing restores the clip");
    }

    private static int[] draw(OptionsPanel panel, int hovered, int[] pixels) {
        Arrays.fill(pixels, SENTINEL);
        Drawable.putPixels(OptionsPanel.WIDTH, OptionsPanel.HEIGHT, pixels);
        panel.draw(null, null, hovered);
        return pixels.clone();
    }

    /** The real pages: every category is reachable, and every row of every page offers an option for each part. */
    private static void pages() throws Exception {
        client game = newClient();
        OptionsPanel panel = game.optionsPanel();
        check(game.optionsPanel() == panel, "the panel is built once");
        List<String> titles = new ArrayList<>();
        for (OptionsPanel.Row row : panel.home().rows) {
            if (row.kind != OptionsPanel.BUTTONS) continue;
            for (OptionsPanel.Button button : row.buttons) titles.add(button.label);
        }
        check(titles.equals(List.of("Display", "Interfaces", "Audio", "Chat", "Controls", "Keybinds", "Overlays",
                        "Game")),
                "the home page links every category: " + titles);
        Set<String> labels = new HashSet<>();
        List<String> pages = new ArrayList<>(titles);
        pages.add(OptionsPages.XP_DROPS);
        pages.add(OptionsPages.GPU);
        pages.add(OptionsPages.SKY);
        pages.add("Ground items");
        pages.add(OptionsPages.NPC_COLOUR);
        for (String title : pages) {
            openPage(panel, title);
            for (int index = 0; index < panel.page().rows.size(); index++) {
                OptionsPanel.Row row = panel.page().rows.get(index);
                if (row.label != null) labels.add(row.label);
                int parts = row.kind == OptionsPanel.TOGGLE ? 1 : row.kind == OptionsPanel.BUTTONS ? row.buttons.length
                        : row.kind == OptionsPanel.SLIDER ? row.names.length : row.kind == OptionsPanel.TEXT ? 0 : row.kind == OptionsPanel.AMOUNT ? 1 : 2;
                for (int part = 0; part < parts; part++) {
                    check(panel.option(index * OptionsPanel.PARTS + part) != null,
                            title + " row " + index + " part " + part + " offers an option");
                }
            }
        }
        // every client setting that used to have a :: command, and every control of the options tab interface
        for (String label : List.of("Layout", "Window mode", "UI scaling", "Brightness", "Hide roofs", "Draw distance", "Frame limit",
                "Show FPS", "Supersampling", "Render threads", "Status orbs", "Transparent chatbox", "XP drops",
                "Group XP drops", "Newer sprites", "Music volume", "Sound effects", "Chat effects", "Split private chat",
                "Colored messages", "One mouse button", "Shift click drop", "Esc closes interfaces", "Accept aid", "Combat",
                "Inventory", "Logout", "Music", "Player attack", "NPC attack", "Show XP drops", "Position", "Text size", "Speed", "Colour",
                "Skill icons", "XP counter", "Progress bar", "Transparent side panel", "Keys close side panel",
                "Shift click walk here", "GPU renderer", "Anti aliasing",
                "Remove color banding", "Detailed water", "Far draw distance", "Sky colour", "Red", "Green", "Blue", "Fog depth",
                "True tile", "Tile marks", "Object marks", "NPC area", "NPC south west tile", "NPC outline", "Vial smash",
                "Item names", "Lowest value", "Show values", "Value colours",
                "Tinted hitsplats", "Max hit splat")) {
            check(labels.contains(label), "a page has the " + label + " row");
        }
        OptionsRows.open(panel, "Display");
        OptionsRows.button(panel, "Reset window size");
        OptionsRows.open(panel, "Keybinds");
        check(panel.scrollable(), "the keybinds page scrolls");
        openPage(panel, OptionsPages.XP_DROPS);
        check(panel.page(OptionsPages.XP_DROPS) == panel.page(), "the XP drops page can be found by its title");
        check(panel.page("No such page") == null, "a title no link opens finds nothing");
    }

    /** Opens a category from the home page, or one of the two pages that a button on another page opens. */
    private static void openPage(OptionsPanel panel, String title) {
        switch (title) {
            case OptionsPages.XP_DROPS -> openNested(panel, "Interfaces", "XP drop setup", title);
            case OptionsPages.GPU -> openNested(panel, "Display", "GPU renderer", title);
            case OptionsPages.SKY -> {
                openPage(panel, OptionsPages.GPU);
                panel.use(OptionsRows.button(panel, OptionsPages.SKY), false);
                check(panel.page().title.equals(title), "the button on the GPU page opens " + title);
            }
            case "Ground items", OptionsPages.NPC_COLOUR -> openNested(panel, "Overlays", title, title);
            default -> OptionsRows.open(panel, title);
        }
    }

    private static void openNested(OptionsPanel panel, String category, String button, String title) {
        OptionsRows.open(panel, category);
        panel.use(OptionsRows.button(panel, button), false);
        check(panel.page().title.equals(title), "the " + button + " button opens the " + title + " page");
    }

    /**
     * The server's settings click the options tab's own buttons, set the varp the button sets at once, and save the
     * value as the default the login screen starts with.
     */
    private static void serverRows(ClientConfigurationFixture fixture) throws Exception {
        client game = newClient();
        OptionsPanel panel = game.optionsPanel();
        int brightness = OptionsRows.row(panel, "Brightness");
        check(panel.page().rows.get(brightness).index() == ClientConfiguration.get().integer("brightness", 1, 4) - 1,
                "a new account's brightness varp of 0 shows the brightness the client started with");
        game.appliedBrightness = 4;
        check(panel.page().rows.get(brightness).index() == 3,
                "after another account's brightness was applied, a varp of 0 shows that brightness");
        game.appliedBrightness = 0;
        game.localVarps[OptionsPages.BRIGHTNESS_VARP] = 2;
        game.localVarps[OptionsPages.MUSIC_VARP] = 0;
        check(panel.page().rows.get(brightness).index() == 1 && panel.page().rows.get(OptionsRows.row(panel,
                "Music volume")).index() == 4, "the home sliders show the varps the server sent");

        clicked(game, () -> panel.use(brightness * OptionsPanel.PARTS + 3, false), 912);
        check(game.localVarps[OptionsPages.BRIGHTNESS_VARP] == 4, "very bright sets brightness 4 at once");
        clicked(game, () -> panel.use(brightness * OptionsPanel.PARTS, false), 906);
        clicked(game, () -> panel.use(brightness * OptionsPanel.PARTS + 1, false), 908);
        clicked(game, () -> panel.use(brightness * OptionsPanel.PARTS + 2, false), 910);
        clicked(game, () -> panel.use(brightness * OptionsPanel.PARTS + 3, false), 912);
        int position = game.outBuffer.position;
        panel.use(brightness * OptionsPanel.PARTS + 3, false);
        check(game.outBuffer.position == position, "picking the current step sends nothing");

        OptionsRows.open(panel, "Audio");
        int music = OptionsRows.row(panel, "Music volume") * OptionsPanel.PARTS;
        clicked(game, () -> panel.use(music, false), 930);
        check(game.localVarps[OptionsPages.MUSIC_VARP] == 4, "music off sets volume value 4");
        clicked(game, () -> panel.use(music + 4, false), 934);
        check(game.localVarps[OptionsPages.MUSIC_VARP] == 0, "full music sets volume value 0");
        int effects = OptionsRows.row(panel, "Sound effects") * OptionsPanel.PARTS;
        clicked(game, () -> panel.use(effects + 2, false), 943);
        check(game.localVarps[OptionsPages.EFFECTS_VARP] == 2, "medium sound effects set volume value 2");

        OptionsRows.open(panel, "Chat");
        int chatEffects = OptionsRows.element(panel, "Chat effects", 0);
        clicked(game, () -> panel.use(chatEffects, false), 916);
        check(game.localVarps[OptionsPages.CHAT_EFFECTS_VARP] == 1, "turning chat effects off sets 1");
        clicked(game, () -> panel.use(chatEffects, false), 915);
        check(game.localVarps[OptionsPages.CHAT_EFFECTS_VARP] == 0, "turning them on sets 0");
        clicked(game, () -> panel.use(OptionsRows.element(panel, "Split private chat", 0), false), 957);
        check(game.localVarps[OptionsPages.SPLIT_CHAT_VARP] == 1 && game.splitPrivateChat == 1,
                "splitting private chat sets 1 and applies it");
        clicked(game, () -> panel.use(OptionsRows.element(panel, "Split private chat", 0), false), 958);
        check(game.localVarps[OptionsPages.SPLIT_CHAT_VARP] == 0 && game.splitPrivateChat == 0, "and off sets 0");
        clicked(game, () -> panel.use(OptionsRows.element(panel, "Split private chat", 0), false), 957);

        OptionsRows.open(panel, "Controls");
        clicked(game, () -> panel.use(OptionsRows.element(panel, "One mouse button", 0), false), 914);
        check(game.localVarps[OptionsPages.MOUSE_BUTTONS_VARP] == 1 && game.anInt1300 == 1,
                "one mouse button sets 1 and applies it");
        clicked(game, () -> panel.use(OptionsRows.element(panel, "One mouse button", 0), false), 913);
        check(game.localVarps[OptionsPages.MOUSE_BUTTONS_VARP] == 0 && game.anInt1300 == 0, "two buttons set 0");
        clicked(game, () -> panel.use(OptionsRows.element(panel, "One mouse button", 0), false), 914);
        clicked(game, () -> panel.use(OptionsRows.element(panel, "Accept aid", 0), false), 12464);
        check(game.localVarps[OptionsPages.ACCEPT_AID_VARP] == 1, "accepting aid sets 1");
        clicked(game, () -> panel.use(OptionsRows.element(panel, "Accept aid", 0), false), 12465);
        check(game.localVarps[OptionsPages.ACCEPT_AID_VARP] == 0, "refusing aid sets 0");
        clicked(game, () -> panel.use(OptionsRows.element(panel, "Accept aid", 0), false), 12464);

        Properties saved = ClientConfigurationFixture.read(fixture.path());
        check("4".equals(saved.getProperty("brightness")) && "0".equals(saved.getProperty("musicVolume"))
                        && "2".equals(saved.getProperty("soundVolume")) && "0".equals(saved.getProperty("chatEffects"))
                        && "1".equals(saved.getProperty("splitPrivateChat"))
                        && "1".equals(saved.getProperty("mouseButtons")),
                "the server settings are saved as the defaults before login");
        check(ClientConfiguration.load(fixture.path()).integer("brightness", 1, 4) == 4,
                "the saved defaults reload");
        check(!saved.containsKey("acceptAid"), "accept aid has no default before login");
    }

    /** Runs a row and checks it sent exactly one button click packet for the button. */
    private static void clicked(client game, Runnable use, int button) {
        int position = game.outBuffer.position;
        use.run();
        byte[] sent = game.outBuffer.buffer;
        check(game.outBuffer.position == position + 3 && (sent[position] & 0xff) == 79
                        && ((sent[position + 1] & 0xff) << 8 | sent[position + 2] & 0xff) == button,
                "the row sends button " + button);
    }

    /** Client settings apply at once and persist in the configuration file. */
    private static void clientRows(ClientConfigurationFixture fixture) throws Exception {
        client game = newClient();
        OptionsPanel panel = game.optionsPanel();
        OptionsRows.open(panel, "Display");
        check(panel.use(OptionsRows.element(panel, "Show FPS", 0), false) && client.fps, "Show FPS turns it on");
        int frameLimit = OptionsRows.row(panel, "Frame limit") * OptionsPanel.PARTS;
        panel.use(frameLimit + OptionsPanel.SELECT + OptionsPages.indexOf(OptionsPages.FRAME_LIMITS, 120), false);
        check(client.frameLimit() == 120, "a frame limit is picked from the list");
        panel.use(frameLimit + OptionsPanel.NEXT, false);
        check(client.frameLimit() == 144, "the next frame limit is the next in the list");
        panel.use(OptionsRows.element(panel, "Draw distance", 10), false);
        check(SceneGraph.getResizableDrawDistanceIncrease() == 10, "the draw distance slider adds tiles");
        int supersampling = OptionsRows.row(panel, "Supersampling") * OptionsPanel.PARTS;
        panel.use(supersampling + OptionsPanel.SELECT + 1, false);
        check(SceneSupersampler.factor() == 2, "supersampling 2x");
        panel.use(supersampling + OptionsPanel.SELECT, false);
        check(SceneSupersampler.factor() == 1, "supersampling off");
        int threads = OptionsRows.row(panel, "Render threads") * OptionsPanel.PARTS;
        panel.use(threads + OptionsPanel.SELECT + 2, false);
        check(ParallelRasterizer.getThreadCount() == 2 && !client.autoRenderThreads()
                && panel.page().rows.get(threads / OptionsPanel.PARTS).index() == 2, "two render threads");
        panel.use(threads + OptionsPanel.SELECT, false);
        check(client.autoRenderThreads() && panel.page().rows.get(threads / OptionsPanel.PARTS).index() == 0,
                "auto render threads");
        int scale = OptionsRows.row(panel, "UI scaling") * OptionsPanel.PARTS;
        panel.use(scale + OptionsPanel.PREVIOUS, false);
        check(game.resizableScale() == 150, "the scale before 100% wraps to 150%");
        check(panel.page().rows.get(OptionsRows.row(panel, "Layout")).index() == 0, "the layout row shows fixed");
        int windowMode = OptionsRows.row(panel, "Window mode") * OptionsPanel.PARTS;
        // a screen filling mode moves the fixed layout to the resizable one, which would open a window here
        game.clientSize = 1;
        panel.use(windowMode + OptionsPanel.SELECT + WindowMode.BORDERLESS, false);
        check(client.settings.windowMode == WindowMode.BORDERLESS
                && panel.page().rows.get(windowMode / OptionsPanel.PARTS).index() == WindowMode.BORDERLESS,
                "the window mode row picks borderless");
        game.clientSize = 0;

        openPage(panel, OptionsPages.GPU);
        check(!client.settings.gpuRenderer && panel.page().rows.get(OptionsRows.row(panel, "Anti aliasing")).index() == 2,
                "the GPU renderer starts off, with 4 samples");
        panel.use(OptionsRows.element(panel, "GPU renderer", 0), false);
        check(client.settings.gpuRenderer, "the GPU renderer row turns it on");
        int antiAliasing = OptionsRows.row(panel, "Anti aliasing");
        int[] samples = {0, 2, 4, 8, 16};
        check(Arrays.equals(panel.page().rows.get(antiAliasing).names, new String[] {"Off", "2x", "4x", "8x", "16x"}),
                "all five sample counts are offered, whatever the driver has");
        for (int index = 0; index < samples.length; index++) {
            panel.use(antiAliasing * OptionsPanel.PARTS + OptionsPanel.SELECT + index, false);
            check(client.settings.antiAliasing == samples[index] && panel.page().rows.get(antiAliasing).index() == index
                    && ClientSettings.load().antiAliasing == samples[index], samples[index] + " samples are picked and saved");
        }
        check(!client.settings.removeColorBanding, "color banding stays until it is removed");
        panel.use(OptionsRows.element(panel, "Remove color banding", 0), false);
        check(client.settings.removeColorBanding
                && panel.page().rows.get(OptionsRows.row(panel, "Remove color banding")).value.getAsInt() == 1,
                "the color banding row removes it");
        check(!client.settings.detailedWater, "water keeps its texture until the row is used");
        panel.use(OptionsRows.element(panel, "Detailed water", 0), false);
        check(client.settings.detailedWater && ClientSettings.load().detailedWater
                && panel.page().rows.get(OptionsRows.row(panel, "Detailed water")).value.getAsInt() == 1,
                "the detailed water row turns it on and saves it");

        OptionsRows.open(panel, "Interfaces");
        panel.use(OptionsRows.element(panel, "Tinted hitsplats", 0), false);
        panel.use(OptionsRows.element(panel, "Max hit splat", OptionsPanel.SELECT + Hitsplats.MAXIMUM_ALWAYS), false);
        check(!ClientSettings.load().tintedHitsplats
                        && ClientSettings.load().maxHitsplats == Hitsplats.MAXIMUM_ALWAYS,
                "the hitsplat rows save their choices");
        boolean transparent = client.settings.transparentChatbox;
        panel.use(OptionsRows.element(panel, "Transparent chatbox", 0), false);
        check(client.settings.transparentChatbox != transparent, "the transparent chatbox row flips it");
        panel.use(OptionsRows.element(panel, "XP drops", 0), false);
        openPage(panel, OptionsPages.XP_DROPS);
        panel.use(OptionsRows.element(panel, "Group XP drops", 0), false);
        check(!client.settings.xpDrops && !client.settings.groupXpDrops && !game.xpDrops.enabled(),
                "the experience drop rows turn both off at once");
        check(panel.page().rows.get(OptionsRows.row(panel, "Show XP drops")).value.getAsInt() == 0,
                "the XP drops page shows the drops hidden from the Interfaces page");
        panel.use(OptionsRows.element(panel, "Position", OptionsPanel.SELECT + XpDrops.CENTRE), false);
        panel.use(OptionsRows.element(panel, "Text size", OptionsPanel.SELECT + 2), false);
        panel.use(OptionsRows.element(panel, "Speed", OptionsPanel.NEXT), false);
        panel.use(OptionsRows.element(panel, "Colour", OptionsPanel.SELECT + 3), false);
        panel.use(OptionsRows.element(panel, "Skill icons", 0), false);
        panel.use(OptionsRows.element(panel, "XP counter", OptionsPanel.SELECT + XpCounter.SESSION), false);
        panel.use(OptionsRows.element(panel, "Progress bar", 0), false);
        check(game.xpDrops.counter.mode() == XpCounter.SESSION && game.xpDrops.counter.bar()
                && client.settings.xpCounter == XpCounter.SESSION && client.settings.xpProgressBar,
                "the XP drops page turns on the counter and the progress bar");
        check(game.xpDrops.position() == XpDrops.CENTRE && client.settings.xpDropsSize == 2
                        && game.xpDrops.speed() == XpDrops.SPEEDS[2] && game.xpDrops.colour() == XpDrops.COLOURS[3]
                        && !game.xpDrops.icons(),
                "the XP drops page sets the position, size, speed, colour and icons at once");

        OptionsRows.open(panel, "Controls");
        panel.use(OptionsRows.element(panel, "Player attack", OptionsPanel.SELECT + AttackOptions.LEFT_CLICK_WHERE_AVAILABLE),
                false);
        panel.use(OptionsRows.element(panel, "NPC attack", OptionsPanel.PREVIOUS), false);
        check(client.settings.playerAttackOptions == AttackOptions.LEFT_CLICK_WHERE_AVAILABLE
                        && client.settings.npcAttackOptions == AttackOptions.HIDDEN,
                "the attack option rows pick a mode, and the arrows wrap around");

        OptionsRows.open(panel, "Chat");
        boolean colored = client.settings.coloredGameMessages;
        panel.use(OptionsRows.element(panel, "Colored messages", 0), false);
        check(client.settings.coloredGameMessages != colored && game.aBoolean1240, "the colored messages row flips it");

        OptionsRows.open(panel, "Audio");
        panel.use(OptionsRows.element(panel, "Title screen music", 0), false);
        check(!game.titleMusic(), "the title screen music row turns it off");

        check(game.outBuffer.position == 0, "client settings send nothing to the server");
        Properties saved = ClientConfigurationFixture.read(fixture.path());
        check("true".equals(saved.getProperty("showFps")) && "144".equals(saved.getProperty("targetFps"))
                        && "10".equals(saved.getProperty("drawDistance")) && "1".equals(saved.getProperty("supersample"))
                        && "auto".equals(saved.getProperty("renderThreads"))
                        && "150".equals(saved.getProperty("resizableScale"))
                        && "1".equals(saved.getProperty("windowMode"))
                        && String.valueOf(!transparent).equals(saved.getProperty("transparentChatbox"))
                        && "false".equals(saved.getProperty("xpDrops"))
                        && "false".equals(saved.getProperty("groupXpDrops"))
                        && "1".equals(saved.getProperty("xpDropsPosition")) && "2".equals(saved.getProperty("xpDropsSize"))
                        && "2".equals(saved.getProperty("xpDropsSpeed")) && "3".equals(saved.getProperty("xpDropsColour"))
                        && "false".equals(saved.getProperty("xpDropsIcons"))
                        && "2".equals(saved.getProperty("xpCounter")) && "true".equals(saved.getProperty("xpProgressBar"))
                        && "2".equals(saved.getProperty("playerAttackOptions"))
                        && "3".equals(saved.getProperty("npcAttackOptions"))
                        && String.valueOf(!colored).equals(saved.getProperty("coloredGameMessages"))
                        && "false".equals(saved.getProperty("loginMusicEnabled"))
                        && "true".equals(saved.getProperty("gpuRenderer"))
                        && "16".equals(saved.getProperty("antiAliasing"))
                        && "true".equals(saved.getProperty("removeColorBanding")),
                "every client row is saved in client.properties");
        ClientSettings reloaded = ClientSettings.load();
        check(reloaded.transparentChatbox == !transparent && !reloaded.xpDrops && reloaded.xpDropsColour == 3
                && reloaded.npcAttackOptions == AttackOptions.HIDDEN && reloaded.windowMode == WindowMode.BORDERLESS
                && reloaded.gpuRenderer && reloaded.antiAliasing == 16 && reloaded.removeColorBanding,
                "the saved settings reload");
        openPage(panel, OptionsPages.GPU);
        panel.use(OptionsRows.element(panel, "GPU renderer", 0), false);
        check(!client.settings.gpuRenderer && !ClientSettings.load().gpuRenderer, "the GPU renderer turns off again");
    }

    /** The slider of the GPU page picks Off or one of ten distances and leaves the Display page's distance alone. */
    private static void farRows(ClientConfigurationFixture fixture) throws Exception {
        client game = newClient();
        OptionsPanel panel = game.optionsPanel();
        int increase = SceneGraph.getResizableDrawDistanceIncrease();
        openPage(panel, OptionsPages.GPU);
        int far = OptionsRows.row(panel, "Far draw distance");
        OptionsPanel.Row row = panel.page().rows.get(far);
        check(Arrays.equals(row.names, new String[] {"Off", "60 tiles", "70 tiles", "80 tiles", "90 tiles", "100 tiles",
                "110 tiles", "120 tiles", "130 tiles", "140 tiles", "150 tiles"}), "the distances: " + Arrays.toString(row.names));
        check(row.index() == 0 && client.settings.farDrawDistance == 0, "the far draw distance starts off");
        for (int step : new int[] {10, 1, 5, 0, 3}) {
            panel.use(far * OptionsPanel.PARTS + step, false);
            int tiles = step == 0 ? 0 : 50 + step * 10;
            check(client.settings.farDrawDistance == tiles && row.index() == step
                    && ClientSettings.load().farDrawDistance == tiles, "step " + step + " is " + tiles + " tiles and saved");
        }
        check(SceneGraph.getResizableDrawDistanceIncrease() == increase
                && ClientConfigurationFixture.read(fixture.path()).getProperty("drawDistance").equals(String.valueOf(increase)),
                "the Display page's draw distance stays");
        check(gpuTexts(panel).contains("the Display page's draw distance waits until it is Off"),
                "the page says what becomes of the other draw distance");
        for (int tiles : new int[] {-10, 10, 50, 65, 155, 160})
            refused(() -> game.setFarDrawDistance(tiles), "a far draw distance of " + tiles);
        for (int tiles : new int[] {-1, 31}) refused(() -> game.setFogDepth(tiles), "a fog of " + tiles);
        for (int rgb : new int[] {-1, 0x1000000}) refused(() -> game.setSkyColour(rgb), "a sky of " + rgb);
        check(client.settings.farDrawDistance == 80 && game.outBuffer.position == 0,
                "a refused value changes nothing, and nothing is sent to the server");
    }

    private static void refused(Runnable change, String what) {
        try {
            change.run();
        } catch (IllegalArgumentException expected) {
            return;
        }
        throw new AssertionError(what + " was accepted");
    }

    /** The presets set the sliders, a slider changes only its own channel, and any other colour is Custom. */
    private static void skyRows(ClientConfigurationFixture fixture) throws Exception {
        OptionsPanel panel = newClient().optionsPanel();
        openPage(panel, OptionsPages.SKY);
        int colour = OptionsRows.row(panel, "Sky colour");
        OptionsPanel.Row preset = panel.page().rows.get(colour);
        check(preset.index() == 1 && preset.names[1].equals("Day"), "the day sky is the default");
        int[] colours = {0x000000, 0x87b4dc, 0xc8dceb, 0x8c9196, 0xc8825a, 0x141c30};
        String[] names = {"Black", "Day", "Pale", "Overcast", "Dusk", "Night", "Custom"};
        check(Arrays.equals(preset.names, names), "the names of the presets");
        for (int index = 0; index < colours.length; index++) {
            panel.use(colour * OptionsPanel.PARTS + OptionsPanel.SELECT + index, false);
            check(client.settings.skyColour == colours[index] && preset.index() == index
                    && ClientSettings.load().skyColour == colours[index], names[index] + " is picked and saved");
            check(shownChannels(panel) == 3, "the sliders are at the steps nearest to " + names[index]);
        }

        // both arrows go all the way round, although Custom keeps the colour of the preset before it
        for (int arrow : new int[] {OptionsPanel.NEXT, OptionsPanel.PREVIOUS}) {
            Set<Integer> seen = new HashSet<>();
            for (int click = 0; click < names.length; click++) {
                int before = client.settings.skyColour;
                panel.use(colour * OptionsPanel.PARTS + arrow, false);
                seen.add(preset.index());
                check(client.settings.skyColour == (preset.index() == colours.length ? before : colours[preset.index()]),
                        "an arrow picks " + names[preset.index()]);
            }
            check(seen.size() == names.length, "an arrow reaches every value: " + seen);
        }

        // Custom goes with the colour it was picked for, so sliders that end at another preset show that one
        panel.use(colour * OptionsPanel.PARTS + OptionsPanel.SELECT + 1, false);
        panel.use(colour * OptionsPanel.PARTS + OptionsPanel.SELECT + colours.length, false);
        check(client.settings.skyColour == colours[1] && preset.index() == colours.length, "Day can be called Custom");
        for (String channel : new String[] {"Red", "Green", "Blue"})
            panel.use(OptionsRows.element(panel, channel, 0), false);
        check(client.settings.skyColour == 0 && preset.index() == 0, "black is Black: " + names[preset.index()]);

        int[] values = new int[32];
        for (int step = 0; step < values.length; step++) values[step] = Math.round(step * 255 / 31f);
        check(values[0] == 0 && values[31] == 255, "a slider reaches both ends");
        for (int value = 0; value < 256; value++) {
            int shown = OptionsPages.channelValue(OptionsPages.channelStep(value));
            for (int other : values)
                check(Math.abs(shown - value) <= Math.abs(other - value), value + " is shown as " + shown + ", not " + other);
        }

        // a colour typed into the file
        String[] channels = {"Red", "Green", "Blue"};
        Properties file = ClientConfigurationFixture.read(fixture.path());
        file.setProperty("skyColour", "#87b4dd");
        ClientConfigurationFixture.write(fixture.path(), file);
        client.settings = ClientSettings.load();
        panel = newClient().optionsPanel();
        openPage(panel, OptionsPages.SKY);
        check(panel.page().rows.get(colour).index() == colours.length && client.settings.skyColour == 0x87b4dd,
                "a typed colour beside a preset is Custom");
        panel.use(colour * OptionsPanel.PARTS + OptionsPanel.SELECT + colours.length, false);
        for (String channel : channels) {
            int row = OptionsRows.row(panel, channel);
            panel.use(row * OptionsPanel.PARTS + panel.page().rows.get(row).index(), false);
        }
        check(client.settings.skyColour == 0x87b4dd, "it stays exact until a slider moves");
        int expected = 0x87b4dd;
        for (int channel = 0; channel < channels.length; channel++) {
            int shift = 16 - 8 * channel;
            for (int step : new int[] {0, 31, 7}) {
                panel.use(OptionsRows.element(panel, channels[channel], step), false);
                expected = expected & ~(0xff << shift) | values[step] << shift;
                check(client.settings.skyColour == expected && ClientSettings.load().skyColour == expected,
                        channels[channel] + " " + values[step] + " changes nothing else: "
                                + Integer.toHexString(client.settings.skyColour));
            }
        }
        for (int channel = 0; channel < channels.length; channel++)
            panel.use(OptionsRows.element(panel, channels[channel], 0), false);
        check(client.settings.skyColour == 0 && panel.page().rows.get(colour).index() == 0,
                "sliders that end at a preset show its name");

        int fog = OptionsRows.row(panel, "Fog depth");
        String[] depths = panel.page().rows.get(fog).names;
        check(depths.length == 31 && depths[0].equals("Off") && depths[1].equals("1 tile") && depths[30].equals("30 tiles")
                && panel.page().rows.get(fog).index() == 10, "31 depths, ten tiles to start with");
        for (int depth : new int[] {30, 0, 1}) {
            panel.use(fog * OptionsPanel.PARTS + depth, false);
            check(client.settings.fogDepth == depth && ClientSettings.load().fogDepth == depth, "a fog of " + depth);
        }
        check(gpuTexts(panel).equals("The sky shows above ground while the far draw distance is on.\n"),
                "the page says when the sky shows");
    }

    /** Vial smash clicks its own buttons and shows the varp, and is off until the server says otherwise. */
    private static void vialSmash() throws Exception {
        client game = newClient();
        OptionsPanel panel = game.optionsPanel();
        OptionsRows.open(panel, "Game");
        OptionsPanel.Row row = panel.page().rows.get(OptionsRows.row(panel, "Vial smash"));
        int element = OptionsRows.element(panel, "Vial smash", 0);
        check(row.value.getAsInt() == 0, "Vial smash is off by default");
        clicked(game, () -> panel.use(element, false), 20071);
        check(game.localVarps[717] == 1 && row.value.getAsInt() == 1, "turning Vial smash on sets 1");
        clicked(game, () -> panel.use(element, false), 20070);
        check(game.localVarps[717] == 0 && row.value.getAsInt() == 0, "turning it off sets 0");
        game.localVarps[717] = 1;
        check(row.value.getAsInt() == 1, "the row shows what the server saved");
    }

    /** The NPC colour page saves presets and slider values, and leaves the sky colour alone. */
    private static void npcColourRows(ClientConfigurationFixture fixture) throws Exception {
        OptionsPanel panel = newClient().optionsPanel();
        openPage(panel, OptionsPages.NPC_COLOUR);
        int colour = OptionsRows.row(panel, "Colour"), sky = client.settings.skyColour;
        OptionsPanel.Row preset = panel.page().rows.get(colour);
        check(client.settings.npcColour == 0xffff00 && preset.names[preset.index()].equals("Yellow"), "yellow is the default");
        check(preset.names.length == OptionsPages.NPC_COLOURS.length + 1, "every preset has a name, and Custom");
        for (int index = 0; index < OptionsPages.NPC_COLOURS.length; index++) {
            panel.use(colour * OptionsPanel.PARTS + OptionsPanel.SELECT + index, false);
            check(client.settings.npcColour == OptionsPages.NPC_COLOURS[index] && preset.index() == index
                    && ClientSettings.load().npcColour == OptionsPages.NPC_COLOURS[index],
                    preset.names[index] + " is picked and saved");
        }
        panel.use(OptionsRows.element(panel, "Red", 0), false);
        check(client.settings.npcColour == 0x00ffff && preset.names[preset.index()].equals("Cyan"),
                "white without red is Cyan");
        panel.use(OptionsRows.element(panel, "Green", 10), false);
        check(client.settings.npcColour == (OptionsPages.channelValue(10) << 8 | 0xff)
                && preset.names[preset.index()].equals("Custom"), "a slider makes a colour of its own");
        check("#0052FF".equals(ClientConfigurationFixture.read(fixture.path()).getProperty("npcColour")),
                "the file has the colour as #RRGGBB");
        check(client.settings.skyColour == sky, "the sky keeps its colour");
        client.settings.npcColour = 0xffff00;
        client.settings.save();
    }

    /** How many of the three colour sliders show the value nearest to the saved one. */
    private static int shownChannels(OptionsPanel panel) {
        int right = 0;
        String[] channels = {"Red", "Green", "Blue"};
        for (int channel = 0; channel < channels.length; channel++) {
            OptionsPanel.Row row = panel.page().rows.get(OptionsRows.row(panel, channels[channel]));
            int value = client.settings.skyColour >> 16 - 8 * channel & 0xff;
            if (Math.abs(Integer.parseInt(row.names[row.index()]) - value) <= 4) right++;
        }
        return right;
    }

    /** The GPU page says which GPU draws with how many samples, or why none does, without being told of a change. */
    private static void gpuStatus() throws Exception {
        client game = newClient();
        OptionsPanel panel = game.optionsPanel();
        Driver driver = new Driver("NVIDIA Corporation", "NVIDIA GeForce RTX 4090/PCIe/SSE2", "3.3.0 NVIDIA 621.47");
        GpuRenderer.setOpener(() -> driver);
        openPage(panel, OptionsPages.GPU);
        check(gpuTexts(panel).contains("has not been started yet"), "before the first use: " + gpuTexts(panel));
        check(gpuTexts(panel).contains("Supersampling and Render threads do not change the world"),
                "the page says which settings do not count");

        frame(4);
        check(panel.refresh(), "starting the renderer changes the page");
        check(gpuTexts(panel).startsWith("NVIDIA GeForce RTX 4090/PCIe/SSE2, OpenGL 3.3.0 NVIDIA 621.47, 4x\n"),
                "the page names the GPU, the version and the samples: " + gpuTexts(panel));
        driver.most = 8;
        frame(16);
        check(panel.refresh() && gpuTexts(panel).contains("621.47, 8x\n"), "the samples are the ones in use, not the chosen");
        frame(0);
        check(panel.refresh() && gpuTexts(panel).contains("621.47, no anti aliasing\n"), "no samples are said too");
        GpuRenderer.prepareFrame(false);
        check(panel.refresh() && gpuTexts(panel).startsWith("The GPU renderer is not running."), "turned off");

        // the fixed layout only draws the side panel again when it is asked to
        game.generateContextOptions(-521);
        game.aBoolean1181 = false;
        game.generateContextOptions(-521);
        check(!game.aBoolean1181, "the same status draws nothing");
        frame(4);
        game.generateContextOptions(-521);
        check(game.aBoolean1181, "another status draws the page again without a click");

        client.settings.gpuRenderer = true;
        frame(4);
        GpuRenderer.disable("The driver is gone.");
        check(panel.refresh() && gpuTexts(panel).startsWith("Off until the client is started again: The driver is gone.\n"),
                "a failure says why: " + gpuTexts(panel));
        check(panel.page().rows.get(OptionsRows.row(panel, "GPU renderer")).value.getAsInt() == 1
                && client.settings.gpuRenderer, "the choice is kept after a failure");

        // every driver the renderer refuses
        for (String[] strings : REFUSED) {
            Driver refused = new Driver(strings[0], strings[1], strings[2]);
            GpuRenderer.setOpener(() -> refused);
            frame(4);
            GpuSupport.Verdict verdict = GpuSupport.classify(strings[0], strings[1], strings[2], System.getProperty("os.name"));
            check(verdict.level() == GpuSupport.Level.UNSUPPORTED && panel.refresh()
                    && gpuTexts(panel).startsWith("Off until the client is started again: " + verdict.reason() + "\n"),
                    "the page gives the reason: " + gpuTexts(panel));
        }
        client.settings.gpuRenderer = false;
    }

    /** The vendor, renderer and version of drivers without support, one for each reason {@link GpuSupport} has. */
    private static final String[][] REFUSED = {
            {"", "", "3.3.0"},
            {"Intel", "Intel(R) HD Graphics 3000", "OpenGL ES 3.2"},
            {"Intel", "Intel(R) HD Graphics 3000", "unknown"},
            {"Intel", "Intel(R) HD Graphics 3000", "3.1.0 - Build 9.17.10.4459"},
            {"Mesa", "llvmpipe (LLVM 15.0.7, 256 bits)", "4.5 (Core Profile) Mesa 23.2.1"},
    };

    /** The texts of the open page, each on a line of its own. */
    private static String gpuTexts(OptionsPanel panel) {
        StringBuilder texts = new StringBuilder();
        for (OptionsPanel.Row row : panel.page().rows)
            if (row.kind == OptionsPanel.TEXT) texts.append(row.text.get()).append('\n');
        return texts.toString();
    }

    /** A world pass without a world. */
    private static void frame(int samples) {
        GpuRenderer.render(new int[12], 4, 3, samples, false, new GpuCamera(), () -> { });
    }

    /** The player reads once in the chat that the GPU is untested, and why the renderer was switched off. */
    private static void gpuNotice() throws Exception {
        client game = newClient();
        game.fontChatboxButtons = font();
        GpuRenderer.setOpener(() -> new Driver("AMD", "AMD Radeon RX 7900 XTX", "3.3.0 Core Profile Context 24.1"));
        game.showGpuNotice();
        check(game.aStringArray1298[0] == null, "there is nothing to say before the first use");
        frame(4);
        game.showGpuNotice();
        check(chat(game).equals("The GPU renderer is on. Not tested with this GPU and driver, so the picture may have errors."),
                "an untested GPU is mentioned: " + chat(game));
        int lines = chatLines(game);
        GpuRenderer.prepareFrame(false);
        frame(4);
        game.showGpuNotice();
        check(chatLines(game) == lines, "but only once");
        GpuRenderer.disable("The driver is gone.");
        game.aBoolean1240 = false;
        game.anInt1191 = 4882;
        game.showGpuNotice();
        check(chatLines(game) == lines && game.aString1058 == null, "an interface in the chatbox is not replaced");
        game.anInt1191 = -1;
        game.showGpuNotice();
        game.showGpuNotice();
        check(chatLines(game) == lines + 1 && game.aStringArray1298[0].equals("The GPU renderer is off: The driver is gone."),
                "a failure is mentioned once");
        check(game.anIntArray1296[0] == 0 && game.aBoolean1240, "as a game message that has the chatbox drawn again");

        GpuRenderer.setOpener(() -> new Driver("NVIDIA Corporation", "NVIDIA", "3.3.0"));
        frame(4);
        game.showGpuNotice();
        check(chatLines(game) == lines + 1, "a supported GPU is nothing to talk about");
        GpuRenderer.disable("The driver does not compile the vertex shader: " + "undefined variable ".repeat(300));
        game.showGpuNotice();
        check(chatLines(game) == lines + 2 && game.aStringArray1298[0].contains("settings"),
                "the log of a driver does not flood the chat: " + game.aStringArray1298[0]);

        // the longest notice the chat shows whole, and one word more
        int words = 1;
        while (noticeLines(words + 1) <= 4) words++;
        for (int more = 0; more <= 1; more++) {
            GpuRenderer.setOpener(() -> new Driver("NVIDIA Corporation", "NVIDIA", "3.3.0"));
            frame(4);
            GpuRenderer.disable("word ".repeat(words + more));
            game.aStringArray1298 = new String[100];
            game.showGpuNotice();
            check(chatLines(game) == (more == 0 ? 4 : 1), words + more + " words are " + chatLines(game) + " lines in the chat");
        }
    }

    private static int noticeLines(int words) throws Exception {
        return OptionsPanel.wrap("The GPU renderer is off: " + "word ".repeat(words), font(), client.CHAT_TEXT_WIDTH).size();
    }

    private static int chatLines(client game) {
        int lines = 0;
        while (game.aStringArray1298[lines] != null) lines++;
        return lines;
    }

    /** The whole chat as one text, the oldest line first, as the chatbox shows it. */
    private static String chat(client game) {
        List<String> lines = new ArrayList<>();
        for (int line = chatLines(game) - 1; line >= 0; line--) lines.add(game.aStringArray1298[line]);
        return String.join(" ", lines);
    }

    /** A backend that draws nothing and reports whatever driver a check needs. */
    private static final class Driver implements GpuBackend {
        private final String vendor, renderer, version;
        private int most = 16, samples;

        Driver(String vendor, String renderer, String version) {
            this.vendor = vendor;
            this.renderer = renderer;
            this.version = version;
        }

        @Override
        public String vendor() {
            return vendor;
        }

        @Override
        public String renderer() {
            return renderer;
        }

        @Override
        public String version() {
            return version;
        }

        @Override
        public int maxSamples() {
            return most;
        }

        @Override
        public int samplesInUse() {
            return samples;
        }

        @Override
        public void draw(GpuTriangleStream stream, int width, int height, int samples, boolean removeBanding,
                int centreX, int centreY, int projectionScale, GpuCamera camera, int[] target) {
            this.samples = Math.min(samples, most);
        }

        @Override
        public void setFarRing(FarRing ring) {
        }

        @Override
        public void textureChanged(int id) {
        }

        @Override
        public void paletteChanged() {
        }

        @Override
        public void close() {
        }
    }

    /**
     * The XP drops button's left click hides or shows the drops, and its Setup option switches to the options tab at the
     * XP drops page, sending nothing to the server.
     */
    private static void xpButtonSetup() throws Exception {
        client game = newClient();
        game.tabId = 3;
        game.mouseX = game.layout.xpButton.x + MinimapButton.SIZE / 2;
        game.mouseY = game.layout.xpButton.y + MinimapButton.SIZE / 2;
        boolean shown = game.xpDrops.enabled();
        game.generateContextOptions(-521);
        int top = game.anInt1183 - 1;
        check(game.anInt1183 == 3 && game.anIntArray981[top] == client.XP_BUTTON_ACTION
                        && game.rightClickOptions[top].equals((shown ? "Hide" : "Show") + " @gre@XP drops")
                        && game.anIntArray981[top - 1] == client.XP_BUTTON_SETUP_ACTION
                        && game.rightClickOptions[top - 1].equals("Setup @gre@XP drops"),
                "the button offers its two rows, showing or hiding as the left click");
        game.sendOutgoingPackets(top, 8);
        check(game.xpDrops.enabled() != shown && client.settings.xpDrops != shown, "the left click switches the drops");
        game.generateContextOptions(-521);
        check(game.rightClickOptions[top].equals((shown ? "Show" : "Hide") + " @gre@XP drops"),
                "the left click row follows the drops");
        game.xpDrops.experienceChanged(0, 1_000, 0);
        game.xpDrops.experienceChanged(0, 1_250, 0);
        int counted = game.xpDrops.counter.mode();
        for (int mode : new int[] {XpCounter.OFF, XpCounter.TOTAL, XpCounter.RECENT, XpCounter.SESSION}) {
            game.xpDrops.counter.setMode(mode);
            game.generateContextOptions(-521);
            check(game.anInt1183 == (mode == XpCounter.SESSION ? 4 : 3), "only a session count can be reset, mode " + mode);
        }
        check(game.anIntArray981[1] == client.XP_COUNTER_RESET_ACTION
                        && game.rightClickOptions[1].equals("Reset @gre@XP counter")
                        && game.anIntArray981[3] == client.XP_BUTTON_ACTION,
                "the reset row is the last one, and the left click stays");
        check(game.xpDrops.sessionGained() == 250, "the session has a gain to reset");
        game.sendOutgoingPackets(1, 8);
        check(game.xpDrops.sessionGained() == 0, "the reset row sets the session count to zero");
        game.xpDrops.counter.setMode(counted);
        game.generateContextOptions(-521);
        game.sendOutgoingPackets(top - 1, 8);
        check(game.tabId == client.OPTIONS_TAB && game.optionsPanelShown()
                        && game.optionsPanel().page().title.equals(OptionsPages.XP_DROPS),
                "Setup opens the options tab at the XP drops page");
        check(game.outBuffer.position == 0, "the button sends nothing to the server");
        game.setXpDrops(shown);
    }

    /** The panel replaces only interface 904 in the options tab, and only while nothing covers the side panel. */
    private static void shown() throws Exception {
        client game = newClient();
        check(game.optionsPanelShown(), "the options tab with interface 904 shows the panel");
        game.anInt1089 = 3214;
        check(!game.optionsPanelShown(), "an interface over the side panel hides it");
        game.anInt1089 = -1;
        game.anIntArray1081[client.OPTIONS_TAB] = 905;
        check(!game.optionsPanelShown(), "another interface in the options tab is drawn as it is");
        game.anIntArray1081[client.OPTIONS_TAB] = client.OPTIONS_INTERFACE;
        game.tabId = 3;
        check(!game.optionsPanelShown(), "other tabs are drawn as they are");
    }

    /** The real menu offers the element under the mouse as the left click, and choosing it runs it. */
    private static void menuInput() throws Exception {
        client game = newClient();
        OptionsPanel panel = game.optionsPanel();
        panel.back();
        int brightness = OptionsRows.row(panel, "Brightness");
        Point point = new Point(game.layout.inventory.x + OptionsPanel.WIDTH - 7,
                game.layout.inventory.y + panel.rowTop(brightness) + 21);
        game.mouseX = point.x;
        game.mouseY = point.y;
        game.localVarps[OptionsPages.BRIGHTNESS_VARP] = 1;
        game.generateContextOptions(-521);
        int top = game.anInt1183 - 1;
        check(game.anInt1183 == 2 && "Set @gre@Brightness@whi@: Very bright".equals(game.rightClickOptions[top])
                        && game.anIntArray981[top] == client.OPTIONS_ACTION + brightness * OptionsPanel.PARTS + 3,
                "the brightness slider's last step is the left click");
        game.anInt1146 = 1;
        clicked(game, () -> game.sendOutgoingPackets(top, 8), 912);
        check(game.localVarps[OptionsPages.BRIGHTNESS_VARP] == 4 && game.anInt1146 == 0 && game.aBoolean1181,
                "choosing it clicks the button, clears a selected item and redraws the panel");
        check(panel.dragging(), "a left click on a slider starts a drag");
        game.anInt21 = 1;
        game.mouseX = game.layout.inventory.x + 7;
        game.generateContextOptions(-521);
        check(game.localVarps[OptionsPages.BRIGHTNESS_VARP] == 1, "holding the button drags the slider to dark");
        game.mouseX = game.layout.inventory.x + OptionsPanel.WIDTH - 7;
        game.screenMouseX = game.screenMouseY = -1;
        game.generateContextOptions(-521);
        check(game.localVarps[OptionsPages.BRIGHTNESS_VARP] == 1 && panel.dragging(),
                "a pointer that left the game (-1) leaves the slider where it was");
        game.screenMouseX = game.screenMouseY = 0;
        game.anInt21 = 0;
        game.generateContextOptions(-521);
        check(!panel.dragging(), "releasing it ends the drag");
        panel.use(brightness * OptionsPanel.PARTS + 3, true);
        game.anInt21 = 1;
        game.tabId = 3;
        game.generateContextOptions(-521);
        check(!panel.dragging(), "closing the options tab during a drag ends it");
        game.anInt21 = 0;
        game.tabId = client.OPTIONS_TAB;

        OptionsRows.open(panel, "Keybinds");
        int combat = OptionsRows.row(panel, "Combat");
        game.mouseX = game.layout.inventory.x + 40;
        game.mouseY = game.layout.inventory.y + panel.rowTop(combat) + 10;
        game.generateContextOptions(-521);
        check(game.anInt1183 == 1, "the label of a key offers nothing");
        game.mouseX = game.layout.inventory.x + 150;
        game.generateContextOptions(-521);
        check(game.anInt1183 == 3 && "Set key @gre@Combat".equals(game.rightClickOptions[2])
                        && "Clear @gre@Combat".equals(game.rightClickOptions[1])
                        && game.anIntArray981[2] == client.OPTIONS_ACTION + combat * OptionsPanel.PARTS
                        + OptionsPanel.CAPTURE, "a key offers to clear it, with setting it as the left click");
        game.sendOutgoingPackets(2, 8);
        check(panel.capturing(), "the left click waits for a key");
        game.tabId = 3;
        game.generateContextOptions(-521);
        check(!panel.capturing(), "leaving the options tab stops waiting");
        game.tabId = client.OPTIONS_TAB;

        game.aBoolean1181 = false;
        // on the stone frame between the chatbox and the side panel, where nothing offers an option
        game.mouseX = 530;
        game.mouseY = 470;
        game.generateContextOptions(-521);
        check(game.aBoolean1181, "moving off the panel redraws it without the highlight");
        for (int row = 0; row < game.anInt1183; row++) {
            check(game.anIntArray981[row] < client.OPTIONS_ACTION || game.anIntArray981[row] > 11999,
                    "the panel offers nothing while the mouse is elsewhere");
        }

        game.tabId = 3;
        int position = game.outBuffer.position;
        game.anIntArray981[1] = client.OPTIONS_ACTION + combat * OptionsPanel.PARTS + OptionsPanel.CLEAR;
        game.sendOutgoingPackets(1, 8);
        check(game.outBuffer.position == position && client.settings.tabKeybinds.toString().equals(TabKeybinds.DEFAULT),
                "a panel action does nothing once the options tab is closed");
    }

    /** With the bootstrap cache present: the options tab's buttons set the varps the panel expects, and text fits. */
    private static void cacheChecks() throws Exception {
        Path cache = bootstrapCache();
        if (cache == null) {
            System.out.println("OptionsPanelTest: no data/bootstrap cache, skipped the cache checks");
            return;
        }
        JagFont small, regular, bold;
        try (RandomAccessFile data = new RandomAccessFile(cache.resolve("main_file_cache.dat").toFile(), "r");
             RandomAccessFile index = new RandomAccessFile(cache.resolve("main_file_cache.idx0").toFile(), "r")) {
            FileStore store = new FileStore(1, FileStore.MOST_BYTES, data, index);
            Archive title = new Archive(store.get(1));
            small = new JagFont(title, "p11_full", false);
            regular = new JagFont(title, "p12_full", false);
            bold = new JagFont(title, "b12_full", false);
            JagFont[] fonts = {small, regular, bold, new JagFont(title, "q8_full", true)};
            JagInterface.unpack(-845, fonts, new Archive(store.get(3)), new Archive(store.get(4)));
        }
        Set<Integer> covered = new HashSet<>();
        for (int[] button : SERVER_BUTTONS) {
            JagInterface widget = JagInterface.forId(button[0]);
            check(widget.anIntArrayArray234 != null && widget.anIntArrayArray234[0][0] == 5
                            && widget.anIntArrayArray234[0][1] == button[1] && widget.anIntArray256[0] == button[2],
                    "options tab button " + button[0] + " sets varp " + button[1] + " to " + button[2]);
            covered.add(button[0]);
        }
        List<Integer> missing = new ArrayList<>();
        collectButtons(JagInterface.forId(client.OPTIONS_INTERFACE), covered, missing, 0);
        check(missing.isEmpty(), "the panel has a row for every button of the options tab, missing " + missing);

        client game = newClient();
        OptionsPanel panel = game.optionsPanel();
        panel.back();
        check(panel.overflow(small, bold) == null, "the home page's text fits: " + panel.overflow(small, bold));
        for (OptionsPanel.Row row : panel.home().rows) {
            if (row.kind != OptionsPanel.BUTTONS) continue;
            for (OptionsPanel.Button button : row.buttons) {
                OptionsRows.open(panel, button.label);
                check(panel.overflow(small, bold) == null,
                        "the " + button.label + " page's text fits: " + panel.overflow(small, bold));
            }
        }
        openPage(panel, OptionsPages.XP_DROPS);
        check(panel.overflow(small, bold) == null, "the XP drops page's text fits: " + panel.overflow(small, bold));
        gpuPageFits(game, small, regular, bold);
        for (int colours = 0; colours < GroundItemLabels.COLOUR_MODES.length; colours++) {
            client.settings.groundItemColours = colours;
            openNested(panel, "Overlays", "Ground items", "Ground items");
            check(panel.overflow(small, bold) == null, "the ground items page fits: " + panel.overflow(small, bold));
            panel.back();
            panel.back();
        }
        client.settings.groundItemColours = 0;
        openPage(panel, OptionsPages.NPC_COLOUR);
        check(panel.overflow(small, bold) == null, "the NPC colour page fits: " + panel.overflow(small, bold));
        openPage(panel, "Game");
        check(panel.overflow(small, bold) == null, "the Game page fits: " + panel.overflow(small, bold));
        openPage(panel, OptionsPages.SKY);
        game.aStringArray1298 = new String[100];
        check(fits(panel, game, small, bold), "the text of the sky page fits: " + panel.overflow(small, bold));
    }

    /**
     * With the real fonts all text of the GPU page is inside the panel, and the notices are inside the chatbox, for long
     * names of GPUs, for every reason there is, and for what a library or a driver may say.
     */
    private static void gpuPageFits(client game, JagFont small, JagFont regular, JagFont bold) {
        OptionsPanel panel = game.optionsPanel();
        openPage(panel, OptionsPages.GPU);
        game.fontChatboxButtons = regular;
        List<String> names = List.of("NVIDIA GeForce RTX 4090/PCIe/SSE2",
                "Mesa Intel(R) UHD Graphics 620 (Whiskey Lake-U GT2, WHL-GT2, 0x3ea0) on Wayland",
                "AMD Radeon RX 7900 XTX (radeonsi, navi31, LLVM 15.0.7, DRM 3.54, 6.5.0-14-generic-with-a-very-long-suffix)",
                "ANGLE(NVIDIA,NVIDIA-GeForce-RTX-4090-Direct3D11-vs_5_0-ps_5_0,D3D11-31.0.15.3623)");
        List<String> reasons = new ArrayList<>(List.of("The driver is gone.", "java.lang.IndexOutOfBoundsException",
                "The OpenGL library does not load: java.lang.UnsatisfiedLinkError: C:\\Users\\\u7528\u6237\\AppData\\Local\\Temp"
                        + "\\lwjgl_\u7528\u6237\\3.4.3\\x64\\lwjgl.dll: \u627e\u4e0d\u5230\u6307\u5b9a\u7684\u6a21\u5757",
                "The driver does not compile the fragment shader: " + "0(17) : error C1008: undefined variable ".repeat(40)));
        for (String[] strings : REFUSED)
            reasons.add(GpuSupport.classify(strings[0], strings[1], strings[2], System.getProperty("os.name")).reason());
        reasons.add(GpuSupport.classify("Apple", "Apple M3", "4.1 Metal - 88", "Mac OS X").reason());
        reasons.add(GpuSupport.classify("Apple", "Apple M3", "4.1 Metal - 88", null).reason());
        check(fits(panel, game, small, bold), "before the first use");
        for (String name : names) {
            GpuRenderer.setOpener(() -> new Driver("AMD", name, "3.3 (Core Profile) Mesa 23.2.1-1ubuntu3.1~22.04.2"));
            frame(16);
            check(fits(panel, game, small, bold), "the page with " + name + " fits: " + panel.overflow(small, bold));
        }
        for (String reason : reasons) {
            GpuRenderer.setOpener(() -> new Driver("NVIDIA Corporation", "NVIDIA", "3.3.0"));
            frame(4);
            GpuRenderer.disable(reason);
            check(fits(panel, game, small, bold), "the page with the reason '" + reason + "' fits: "
                    + panel.overflow(small, bold));
        }
    }

    /** Also draws the page, which fails for a character the font does not have. */
    private static boolean fits(OptionsPanel panel, client game, JagFont small, JagFont bold) {
        boolean fits = panel.overflow(small, bold) == null;
        Drawable.putPixels(OptionsPanel.WIDTH, OptionsPanel.HEIGHT, new int[OptionsPanel.WIDTH * OptionsPanel.HEIGHT]);
        panel.draw(small, bold, OptionsPanel.NONE);
        game.showGpuNotice();
        for (int line = 0; line < chatLines(game); line++)
            fits &= game.fontChatboxButtons.method472((byte) 35, game.aStringArray1298[line]) <= client.CHAT_TEXT_WIDTH;
        return fits;
    }

    /** Collects the select buttons of an interface tree that set a varp and that the panel does not click. */
    private static void collectButtons(JagInterface widget, Set<Integer> covered, List<Integer> missing, int depth) {
        if (depth > 16) return;
        if (widget.anInt289 == 5 && widget.anIntArrayArray234 != null && widget.anIntArrayArray234[0][0] == 5
                && !covered.contains(widget.id))
            missing.add(widget.id);
        if (widget.anIntArray258 == null) return;
        for (int child : widget.anIntArray258) collectButtons(JagInterface.forId(child), covered, missing, depth + 1);
    }

    private static Path bootstrapCache() {
        // fixtures run in build/client-test-work, two folders below the repository
        Path cache = Path.of("..", "..", "data", "bootstrap");
        if (!Files.exists(cache.resolve("main_file_cache.dat"))) cache = Path.of("data", "bootstrap");
        return Files.exists(cache.resolve("main_file_cache.dat")) ? cache : null;
    }

    private static final class Point {
        final int x, y;

        Point(int x, int y) {
            this.x = x;
            this.y = y;
        }
    }

    /**
     * A logged in client in the fixed layout with the options tab open, allocated without its window. Field
     * initializers do not run, so everything the panel and the menu read is set here.
     */
    private static client newClient() throws Exception {
        if (JagInterface.interfaces == null || JagInterface.interfaces.length < 20000)
            JagInterface.interfaces = new JagInterface[20000];
        Varp.varpTable = new Varp[2000];
        for (int id = 0; id < Varp.varpTable.length; id++) Varp.varpTable[id] = new Varp();
        // the volume varps would start music in a client without its music player, so only these apply effects
        Varp.varpTable[OptionsPages.MOUSE_BUTTONS_VARP].type = 5;
        Varp.varpTable[OptionsPages.SPLIT_CHAT_VARP].type = 8;
        client game = (client) unsafe().allocateInstance(client.class);
        game.farWalk = new FarWalk(game.new FarWalker());
        // field initializers do not run in an allocated client; the menu reads the bank tabs and search every frame
        Field bankTabs = client.class.getDeclaredField("bankTabs");
        bankTabs.setAccessible(true);
        bankTabs.set(game, new BankTabs());
        Field bankSearch = client.class.getDeclaredField("bankSearch");
        bankSearch.setAccessible(true);
        bankSearch.set(game, new BankSearch());
        game.layout = ClientLayout.create(false, client.REGULAR_WIDTH, client.REGULAR_HEIGHT, false);
        game.inputBuffer = new int[128];
        game.keyCodeHeld = new boolean[256];
        game.outBuffer = new JagBuffer(new byte[5000]);
        game.outBuffer.random = new IsaacRandom(new int[4]) {
            @Override
            public int nextInt() {
                return 0;
            }
        };
        game.buffer = new JagBuffer(new byte[5000]);
        game.localVarps = new int[2000];
        game.aByte901 = -123;
        game.anIntArray1296 = new int[100];
        game.aStringArray1297 = new String[100];
        game.aStringArray1298 = new String[100];
        game.anInt921 = 8;
        game.anInt1178 = 300;
        game.anInt1169 = game.anInt1089 = game.anInt988 = game.anInt1053 = -1;
        game.openInterfaceID = game.anInt1231 = game.anInt1191 = game.anInt1213 = -1;
        game.walkableInterfaceId = -1;
        game.anIntArray1081 = new int[15];
        Arrays.fill(game.anIntArray1081, -1);
        game.anIntArray1081[client.OPTIONS_TAB] = client.OPTIONS_INTERFACE;
        game.tabId = client.OPTIONS_TAB;
        game.rightClickOptions = new String[500];
        game.anIntArray979 = new int[500];
        game.anIntArray980 = new int[500];
        game.anIntArray981 = new int[500];
        game.anIntArray982 = new int[500];
        game.isLoggedIn = true;
        set(game, "xpDrops", new XpDrops(Skills.anInt700, client.settings.xpDrops, client.settings.groupXpDrops));
        set(game, "loginPreferences", new luna.LoginPreferences());
        set(game, "resizableScale", 100);
        set(game, "optionsHovered", OptionsPanel.NONE);
        return game;
    }

    private static void set(client game, String name, Object value) throws Exception {
        Field field = client.class.getDeclaredField(name);
        field.setAccessible(true);
        field.set(game, value);
    }

    private static sun.misc.Unsafe unsafe() throws Exception {
        Field field = sun.misc.Unsafe.class.getDeclaredField("theUnsafe");
        field.setAccessible(true);
        return (sun.misc.Unsafe) field.get(null);
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
