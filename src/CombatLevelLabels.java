/**
 * Shows the local player's combat level under the weapon name in every attack style tab, as {@code Combat Lvl: 87},
 * as the newer game does.
 * <p>
 * The 377 cache has this label in the staff tab only: widget {@value #STAFF_LEVEL}, text {@code Combat Lvl %1}, whose
 * script (op 8) reads the local player's combat level each time the widget is drawn. The other attack style tabs
 * show a fixed "Choose Attack Style" line in the same place under the weapon name: sixteen tabs the server uses, and
 * two more (6103 and 13975) it does not use today. Each of those lines becomes the same combat level label, so the
 * level comes from the appearance update the server already sends and needs no server change. The staff tab's own
 * "Choose Attack Style" line under its label is emptied, as the newer game has no such line.
 * <p>
 * Widgets are patched as they are parsed, because the client parses an interface again after clearing it.
 */
final class CombatLevelLabels {

    /** The label text; the client replaces {@code %1} with the result of the widget's first script. */
    static final String TEXT = "Combat Lvl: %1";
    /** Script op 8 is the local player's combat level, op 0 ends the script. */
    static final int COMBAT_LEVEL_OP = 8;

    static final String ATTACK_STYLE_TEXT = "Choose Attack Style";
    private static final String STAFF_TEXT = "Combat Lvl %1";

    /** The "Choose Attack Style" line of each attack style tab other than the staff tab. */
    static final int[] ATTACK_STYLE_LINES = {429, 780, 1702, 1753, 1768, 2280, 2427, 3800, 4450, 4683, 4709, 5574,
            5858, 6133, 7766, 8464, 12294, 13978};
    /** The staff tab's combat level label, and the "Choose Attack Style" line below it. */
    static final int STAFF_LEVEL = 18586, STAFF_ATTACK_STYLE_LINE = 18570;

    private CombatLevelLabels() {
    }

    /**
     * Turns a freshly parsed widget into a combat level label when it is one of the attack style tab lines. A widget
     * whose text is not the one expected is left alone, so a cache with another layout is never damaged.
     */
    static void apply(JagInterface widget) {
        if (widget.type != 4) return;
        if (widget.id == STAFF_ATTACK_STYLE_LINE) {
            if (ATTACK_STYLE_TEXT.equals(widget.aString230)) widget.aString230 = "";
            return;
        }
        if (widget.id == STAFF_LEVEL) {
            if (STAFF_TEXT.equals(widget.aString230)) widget.aString230 = TEXT;
            return;
        }
        if (isAttackStyleLine(widget.id) && ATTACK_STYLE_TEXT.equals(widget.aString230)) {
            widget.aString230 = TEXT;
            widget.anIntArrayArray234 = new int[][] {{COMBAT_LEVEL_OP, 0}};
        }
    }

    private static boolean isAttackStyleLine(int id) {
        for (int line : ATTACK_STYLE_LINES) {
            if (line == id) return true;
        }
        return false;
    }
}
