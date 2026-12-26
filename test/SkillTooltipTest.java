import luna.ClientConfigurationFixture;

import java.io.RandomAccessFile;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Checks the text of the skills tab tooltip, where it is placed, how skill cells are found in a tab and matched to
 * their skills, and, with the bootstrap cache present, that every cell of the real skills tab maps to its skill.
 */
public final class SkillTooltipTest {
    private static final int ATTACK = 0, HITPOINTS = 3, PRAYER = 5, MAGIC = 6, COOKING = 7, RUNECRAFT = 20;

    public static void main(String[] args) throws Exception {
        try (ClientConfigurationFixture ignored = ClientConfigurationFixture.install()) {
            lines();
            placement();
            syntheticCells();
            cacheSkillsTab();
            System.out.println("SkillTooltipTest passed");
        }
    }

    private static void lines() {
        check(Arrays.equals(SkillTooltip.lines(ATTACK, 0, 1),
                        new String[] {"Attack XP: 0", "Next level at: 83", "Remaining XP: 83"}),
                "level 1 counts up to level 2 at 83 experience");
        check(Arrays.equals(SkillTooltip.lines(ATTACK, 1_234, 10),
                        new String[] {"Attack XP: 1,234", "Next level at: 1,358", "Remaining XP: 124"}),
                "a mid level shows comma digits and what is left: " + Arrays.toString(SkillTooltip.lines(ATTACK, 1_234, 10)));
        check(Arrays.equals(SkillTooltip.lines(MAGIC, 13_034_431, 99), new String[] {"Magic XP: 13,034,431"}),
                "level 99 shows only the experience");
        check(Arrays.equals(SkillTooltip.lines(HITPOINTS, 200_000_000, 99), new String[] {"Hitpoints XP: 200,000,000"}),
                "the most experience a skill can hold");
        check(SkillTooltip.lines(PRAYER, 0, 0).length == 1, "a skill the server has not sent yet shows no next level");
        check(SkillTooltip.lines(MAGIC, 13_034_430, 98)[2].equals("Remaining XP: 1"),
                "level 98 counts up to 99 at 13,034,431");
        check(SkillTooltip.name(HITPOINTS).equals("Hitpoints") && SkillTooltip.name(RUNECRAFT).equals("Runecraft"),
                "skill names start with a capital letter");
    }

    private static void placement() {
        int[] centred = SkillTooltip.place(600, 300, 120, 45, 765, 503);
        check(centred[0] == 540 && centred[1] == 300 + SkillTooltip.CURSOR_GAP, "the tooltip sits centred below the mouse");
        int[] right = SkillTooltip.place(750, 300, 120, 45, 765, 503);
        check(right[0] == 765 - 120, "the tooltip stays inside the right edge");
        int[] left = SkillTooltip.place(10, 300, 120, 45, 765, 503);
        check(left[0] == 0, "the tooltip stays inside the left edge");
        int[] bottom = SkillTooltip.place(600, 490, 120, 45, 765, 503);
        check(bottom[1] + 45 < 490 && bottom[1] >= 0, "near the bottom the tooltip goes above the mouse");
        int[] tiny = SkillTooltip.place(5, 5, 120, 45, 100, 40);
        check(tiny[0] == 0 && tiny[1] == 0, "a screen smaller than the tooltip keeps it at the top left");
    }

    /**
     * A cell takes the skill its popup reads with op 3, or the level text inside it, and placeholder skills, hidden
     * layers and the popups themselves are no cells.
     */
    private static void syntheticCells() {
        JagInterface[] previous = JagInterface.interfaces;
        JagInterface.interfaces = new JagInterface[200];
        try {
            JagInterface root = widget(100, 0, 190, 261);
            JagInterface experienceCell = widget(101, 4, 64, 31);
            experienceCell.anInt254 = 110;
            JagInterface levelCell = widget(102, 4, 64, 31);
            levelCell.anInt254 = 120;
            JagInterface level = widget(103, 4, 15, 12);
            level.anIntArrayArray234 = new int[][] {{1, COOKING, 0}};
            JagInterface placeholder = widget(104, 4, 64, 31);
            placeholder.anInt254 = 130;
            JagInterface popup = widget(110, 0, 183, 43);
            popup.aBoolean219 = true;
            JagInterface experience = widget(111, 4, 15, 14);
            experience.anIntArrayArray234 = new int[][] {{3, PRAYER, 0}};
            children(popup, new int[] {111}, new int[] {60}, new int[] {7});
            JagInterface emptyPopup = widget(120, 0, 183, 43);
            emptyPopup.aBoolean219 = true;
            children(emptyPopup, new int[0], new int[0], new int[0]);
            JagInterface placeholderPopup = widget(130, 0, 183, 43);
            placeholderPopup.aBoolean219 = true;
            JagInterface placeholderExperience = widget(131, 4, 15, 14);
            placeholderExperience.anIntArrayArray234 = new int[][] {{3, 22, 0}};
            children(placeholderPopup, new int[] {131}, new int[] {60}, new int[] {7});
            children(root, new int[] {101, 102, 103, 104, 110, 120, 130},
                    new int[] {0, 64, 96, 128, 2, 2, 2}, new int[] {2, 2, 5, 2, 216, 216, 216});

            check(SkillTooltip.findCells(root).size() == 2, "two of the three popup cells are real skills");
            check(SkillTooltip.skillAt(root, 10, 10) == PRAYER, "a cell takes the skill its popup's experience reads");
            check(SkillTooltip.skillAt(root, 70, 30) == COOKING, "a cell whose popup reads none takes its level text");
            check(SkillTooltip.skillAt(root, 63, 32) == PRAYER && SkillTooltip.skillAt(root, 64, 33) == -1,
                    "cells end at their size");
            check(SkillTooltip.skillAt(root, 140, 10) == -1, "a placeholder skill has no tooltip");
            check(SkillTooltip.skillAt(root, 10, 230) == -1, "the popups themselves are no cells");
            check(SkillTooltip.isPopup(root, 110) && SkillTooltip.isPopup(root, 120) && !SkillTooltip.isPopup(root, 130)
                    && !SkillTooltip.isPopup(root, 111), "only the popups of skill cells are hidden for the tooltip");

            JagInterface other = widget(150, 0, 190, 261);
            children(other, new int[0], new int[0], new int[0]);
            check(SkillTooltip.skillAt(other, 10, 10) == -1, "another tab has no skill cells");
            check(SkillTooltip.skillAt(root, 10, 10) == PRAYER, "switching back finds the cells again");
            check(SkillTooltip.skillAt(null, 10, 10) == -1, "no tab, no skill");
        } finally {
            JagInterface.interfaces = previous;
        }
    }

    /** With the bootstrap cache present, every cell of the real skills tab maps to the skill whose level it shows. */
    private static void cacheSkillsTab() throws Exception {
        // fixtures run in build/client-test-work, two folders below the repository
        Path cache = Path.of("..", "..", "data", "bootstrap");
        if (!Files.exists(cache.resolve("main_file_cache.dat"))) cache = Path.of("data", "bootstrap");
        if (!Files.exists(cache.resolve("main_file_cache.dat"))) {
            System.out.println("SkillTooltipTest: no data/bootstrap cache, skipped the skills tab check");
            return;
        }
        JagInterface[] previousInterfaces = JagInterface.interfaces;
        byte[][] previousData = JagInterface.data;
        try (RandomAccessFile data = new RandomAccessFile(cache.resolve("main_file_cache.dat").toFile(), "r");
             RandomAccessFile index = new RandomAccessFile(cache.resolve("main_file_cache.idx0").toFile(), "r")) {
            FileStore store = new FileStore(1, FileStore.MOST_BYTES, data, index);
            JagInterface.unpack(-845, new JagFont[4], new Archive(store.get(3)), new Archive(store.get(4)));
            JagInterface tab = JagInterface.forId(3917);
            List<SkillTooltip.Cell> cells = SkillTooltip.findCells(tab);
            boolean[] seen = new boolean[SkillTooltip.SKILLS];
            for (SkillTooltip.Cell cell : cells) {
                check(!seen[cell.skill], "skill " + cell.skill + " has one cell");
                seen[cell.skill] = true;
                check(SkillTooltip.skillAt(tab, cell.x + cell.width / 2, cell.y + cell.height / 2) == cell.skill,
                        "the middle of a cell maps to its skill " + cell.skill);
                check(cell.x >= 0 && cell.y >= 0 && cell.x + cell.width <= 192 && cell.y + cell.height <= 222,
                        "skill " + cell.skill + " lies in the skill grid above the totals box");
                check(SkillTooltip.isPopup(tab, cell.popup), "the cell's 377 popup is hidden for the tooltip");
            }
            for (int skill = 0; skill < SkillTooltip.SKILLS; skill++) check(seen[skill], "the skills tab has skill " + skill);

            List<int[]> levels = new ArrayList<>();
            collectLevels(tab, 0, 0, levels);
            check(levels.size() == SkillTooltip.SKILLS, "the tab shows a level for every skill: " + levels.size());
            for (int[] level : levels) {
                check(SkillTooltip.skillAt(tab, level[0] + 2, level[1] + 2) == level[2],
                        "the level text of skill " + level[2] + " is inside that skill's cell");
            }
            check(SkillTooltip.skillAt(tab, 90, 240) == -1, "the totals box at the bottom shows no tooltip");
        } finally {
            JagInterface.interfaces = previousInterfaces;
            JagInterface.data = previousData;
        }
    }

    /** The current level texts of a tab (x, y, skill), in tab coordinates, as {@code XpDropsTest} finds them. */
    private static void collectLevels(JagInterface parent, int x, int y, List<int[]> levels) {
        if (parent.type == 4 && parent.anIntArrayArray234 != null && parent.anIntArrayArray234[0].length > 1
                && parent.anIntArrayArray234[0][0] == 1) {
            levels.add(new int[] {x, y, parent.anIntArrayArray234[0][1]});
        }
        if (parent.type == 0 && parent.anIntArray258 != null && !parent.aBoolean219) {
            for (int child = 0; child < parent.anIntArray258.length; child++) {
                collectLevels(JagInterface.forId(parent.anIntArray258[child]), x + parent.anIntArray232[child],
                        y + parent.anIntArray276[child], levels);
            }
        }
    }

    private static JagInterface widget(int id, int type, int width, int height) {
        JagInterface widget = new JagInterface();
        widget.id = id;
        widget.type = type;
        widget.width = width;
        widget.height = height;
        widget.anInt254 = -1;
        JagInterface.interfaces[id] = widget;
        return widget;
    }

    private static void children(JagInterface parent, int[] ids, int[] xs, int[] ys) {
        parent.anIntArray258 = ids;
        parent.anIntArray232 = xs;
        parent.anIntArray276 = ys;
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
