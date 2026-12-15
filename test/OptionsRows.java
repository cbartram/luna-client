/**
 * Finds settings panel pages and rows by their text, so fixtures can use the panel the way a player does.
 */
final class OptionsRows {
    private OptionsRows() {
    }

    /** Opens a category page with its home page button. */
    static void open(OptionsPanel panel, String title) {
        panel.back();
        OptionsPanel.Page home = panel.page();
        for (int index = 0; index < home.rows.size(); index++) {
            OptionsPanel.Row row = home.rows.get(index);
            if (row.kind != OptionsPanel.BUTTONS) continue;
            for (int button = 0; button < row.buttons.length; button++) {
                if (row.buttons[button].label.equals(title)) {
                    panel.use(index * OptionsPanel.PARTS + button, false);
                    if (!panel.page().title.equals(title)) throw new AssertionError("the " + title + " button opens it");
                    return;
                }
            }
        }
        throw new AssertionError("no home page button opens " + title);
    }

    /** The row index of a labelled row on the open page. */
    static int row(OptionsPanel panel, String label) {
        java.util.List<OptionsPanel.Row> rows = panel.page().rows;
        for (int index = 0; index < rows.size(); index++) {
            if (label.equals(rows.get(index).label)) return index;
        }
        throw new AssertionError("the " + panel.page().title + " page has no " + label + " row");
    }

    /** The element of a part of a labelled row on the open page. */
    static int element(OptionsPanel panel, String label, int part) {
        return row(panel, label) * OptionsPanel.PARTS + part;
    }

    /** The element of a labelled button on the open page. */
    static int button(OptionsPanel panel, String label) {
        java.util.List<OptionsPanel.Row> rows = panel.page().rows;
        for (int index = 0; index < rows.size(); index++) {
            OptionsPanel.Row row = rows.get(index);
            if (row.kind != OptionsPanel.BUTTONS) continue;
            for (int button = 0; button < row.buttons.length; button++) {
                if (row.buttons[button].label.equals(label)) return index * OptionsPanel.PARTS + button;
            }
        }
        throw new AssertionError("the " + panel.page().title + " page has no " + label + " button");
    }
}
