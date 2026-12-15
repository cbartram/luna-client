/**
 * The player and NPC attack option settings, as in the newer game's controls settings: when Attack is the left click on
 * someone who can be attacked, or whether Attack is offered at all.
 * <p>
 * The menu lists its rows in the order they were added and sorts actions above 1000 under every ordinary row, so adding
 * {@link #DEMOTED} to Attack's action moves it under Walk here and the target's other options. The left click is then
 * the target's next option, such as Talk-to or Follow, or Walk here when it has none. Sending the row takes the offset
 * off again.
 */
final class AttackOptions {
    /** Attack is the left click unless the target's combat level is higher than yours, the original rule. */
    static final int DEPENDS_ON_COMBAT_LEVELS = 0;
    /** Attack is never the left click; it stays in the right click menu. */
    static final int ALWAYS_RIGHT_CLICK = 1;
    /** Attack is the left click whatever the combat levels. */
    static final int LEFT_CLICK_WHERE_AVAILABLE = 2;
    /** Attack is left out of the menu. */
    static final int HIDDEN = 3;
    /** The modes as the settings panel names them, in order. */
    static final String[] NAMES = {"By level", "Right click", "Left click", "Hidden"};
    /** Added to a menu action to sort its row below Walk here. */
    static final int DEMOTED = 2000;

    private AttackOptions() {
    }

    /**
     * The offset to add to an Attack row's action.
     *
     * @param mode          one of the mode constants
     * @param originalRules the offset the original rules give, {@link #DEMOTED} or 0, which the default mode keeps
     */
    static int offset(int mode, int originalRules) {
        return switch (mode) {
            case ALWAYS_RIGHT_CLICK -> DEMOTED;
            case LEFT_CLICK_WHERE_AVAILABLE -> 0;
            default -> originalRules;
        };
    }

    /** True when a mode leaves Attack out of the menu. */
    static boolean hidden(int mode) {
        return mode == HIDDEN;
    }
}
