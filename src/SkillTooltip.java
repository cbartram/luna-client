import java.util.ArrayList;
import java.util.List;

/**
 * The tooltip of the skills tab: hovering a skill shows its experience, the experience of its next level and how much
 * is left, in a yellow box beside the mouse.
 * <p>
 * The skill cells come from the tab interface itself. In the 377 skills tab (interface 3917) every skill is a 64x31
 * cell widget with a hover popup: a hidden box at the bottom of the tab whose text reads the skill's experience
 * (interface script op 3). The popup tells which skill a cell belongs to, and the cell is where the mouse is tested.
 * While the tooltip is on, the client keeps those popups hidden, since the tooltip shows the same numbers.
 */
final class SkillTooltip {
    static final int BACKGROUND = 0xffffa0, BORDER = 0, TEXT = 0;
    /** Skills 0 to 20 are real skills; the other entries of the 25 are placeholders. */
    static final int SKILLS = 21;
    /** The highest level, which has no next level. */
    static final int MAX_LEVEL = 99;
    /** How far below the mouse the tooltip starts, clear of the cursor. */
    static final int CURSOR_GAP = 20;
    /** Interface script ops: a skill's current level, and its experience. */
    private static final int LEVEL_OP = 1, EXPERIENCE_OP = 3;
    /** How deep the cell search follows nested layers. */
    private static final int MAX_DEPTH = 8;

    /** The interface the cells were found in, so they are only searched again when another tab is open. */
    private static JagInterface cachedRoot;
    private static List<Cell> cachedCells = List.of();

    private SkillTooltip() {
    }

    /**
     * The skill of the cell under a point of a side tab, or -1 when the point is in no skill cell.
     *
     * @param x relative to the tab's left edge
     * @param y relative to the tab's top edge
     */
    static int skillAt(JagInterface root, int x, int y) {
        for (Cell cell : cells(root)) {
            if (cell.contains(x, y)) return cell.skill;
        }
        return -1;
    }

    /** True if the widget is the hover popup of one of the tab's skill cells. */
    static boolean isPopup(JagInterface root, int id) {
        for (Cell cell : cells(root)) {
            if (cell.popup == id) return true;
        }
        return false;
    }

    private static List<Cell> cells(JagInterface root) {
        if (root != cachedRoot) {
            cachedCells = root == null ? List.of() : findCells(root);
            cachedRoot = root;
        }
        return cachedCells;
    }

    /**
     * Finds the skill cells of a tab: widgets with a hover popup that reads a skill's experience. A cell whose popup
     * reads none takes the skill of the level text inside it.
     */
    static List<Cell> findCells(JagInterface root) {
        List<int[]> levels = new ArrayList<>();
        List<int[]> candidates = new ArrayList<>();
        collect(root, 0, 0, levels, candidates, 0);
        List<Cell> cells = new ArrayList<>();
        for (int[] candidate : candidates) {
            int skill = scriptSkill(find(candidate[4]), EXPERIENCE_OP, 0);
            for (int index = 0; skill == -1 && index < levels.size(); index++) {
                int[] level = levels.get(index);
                if (level[0] >= candidate[0] && level[1] >= candidate[1] && level[0] < candidate[0] + candidate[2]
                        && level[1] < candidate[1] + candidate[3]) skill = level[2];
            }
            if (skill >= 0 && skill < SKILLS) {
                cells.add(new Cell(candidate[0], candidate[1], candidate[2], candidate[3], skill, candidate[4]));
            }
        }
        return cells;
    }

    /** Collects the level texts (x, y, skill) and the widgets with a hover popup (x, y, width, height, popup). */
    private static void collect(JagInterface parent, int x, int y, List<int[]> levels, List<int[]> candidates,
                                int depth) {
        if (depth > MAX_DEPTH || parent.type != 0 || parent.anIntArray258 == null || parent.aBoolean219) return;
        for (int index = 0; index < parent.anIntArray258.length; index++) {
            JagInterface child = find(parent.anIntArray258[index]);
            if (child == null) continue;
            int childX = x + parent.anIntArray232[index], childY = y + parent.anIntArray276[index];
            if (child.anInt254 >= 0) {
                candidates.add(new int[] {childX, childY, child.width, child.height, child.anInt254});
            }
            int levelSkill = firstScriptSkill(child, LEVEL_OP);
            if (child.type == 4 && levelSkill != -1) levels.add(new int[] {childX, childY, levelSkill});
            if (child.type == 0) collect(child, childX, childY, levels, candidates, depth + 1);
        }
    }

    /** The skill the first widget in a layer reads with the script op, hidden layers included, or -1. */
    private static int scriptSkill(JagInterface widget, int op, int depth) {
        if (widget == null || depth > MAX_DEPTH) return -1;
        int skill = firstScriptSkill(widget, op);
        if (skill != -1 || widget.type != 0 || widget.anIntArray258 == null) return skill;
        for (int child : widget.anIntArray258) {
            skill = scriptSkill(find(child), op, depth + 1);
            if (skill != -1) return skill;
        }
        return -1;
    }

    /** The skill a widget's first script reads when it starts with the op, or -1. */
    private static int firstScriptSkill(JagInterface widget, int op) {
        int[][] scripts = widget.anIntArrayArray234;
        if (scripts == null || scripts.length == 0 || scripts[0].length < 2 || scripts[0][0] != op) return -1;
        return scripts[0][1];
    }

    private static JagInterface find(int id) {
        if (id < 0 || JagInterface.interfaces == null || id >= JagInterface.interfaces.length) return null;
        if (JagInterface.interfaces[id] == null
                && (JagInterface.data == null || id >= JagInterface.data.length || JagInterface.data[id] == null)) {
            return null;
        }
        return JagInterface.forId(id);
    }

    /**
     * The lines of a skill's tooltip: its experience, then the experience of the next level and what is left of it,
     * which a skill at the highest level leaves out.
     *
     * @param level the skill's level from its experience, not a boosted or drained level
     */
    static String[] lines(int skill, int experience, int level) {
        String total = name(skill) + " XP: " + XpDrops.format(experience);
        if (level < 1 || level >= MAX_LEVEL) return new String[] {total};
        int next = client.anIntArray952[level - 1];
        return new String[] {total, "Next level at: " + XpDrops.format(next),
                "Remaining XP: " + XpDrops.format(Math.max(0, next - experience))};
    }

    /** A skill's name with a capital first letter, such as "Hitpoints". */
    static String name(int skill) {
        String name = Skills.aStringArray701[skill];
        return Character.toUpperCase(name.charAt(0)) + name.substring(1);
    }

    /**
     * Where the tooltip goes: centred below the mouse, or above it when there is no room below, inside the screen.
     *
     * @return the left and top edge
     */
    static int[] place(int mouseX, int mouseY, int width, int height, int screenWidth, int screenHeight) {
        int x = Math.max(0, Math.min(mouseX - width / 2, screenWidth - width));
        int y = mouseY + CURSOR_GAP;
        if (y + height > screenHeight) y = mouseY - 5 - height;
        return new int[] {x, Math.max(0, Math.min(y, screenHeight - height))};
    }

    /** A skill cell, in tab coordinates, and the hover popup the 377 tab shows for it. */
    static final class Cell {
        final int x, y, width, height, skill, popup;

        Cell(int x, int y, int width, int height, int skill, int popup) {
            this.x = x;
            this.y = y;
            this.width = width;
            this.height = height;
            this.skill = skill;
            this.popup = popup;
        }

        boolean contains(int pointX, int pointY) {
            return pointX >= x && pointY >= y && pointX < x + width && pointY < y + height;
        }
    }
}
