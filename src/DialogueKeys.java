/**
 * Finds the chatbox dialogue line a key presses: Space presses "Click here to continue", and the number keys 1 to 5
 * pick the numbered line of an option dialogue.
 * <p>
 * Lines are searched in the order a click finds them, depth first through nested containers, and hidden containers
 * are skipped as the click path skips them. Number keys only pick plain buttons, without the friends list actions a
 * button condition adds, so a key sends exactly what a left click on the same line sends.
 */
public final class DialogueKeys {

    public static final int SPACE = 32;
    /**
     * The option dialogues with 2, 3, 4 and 5 options, whose lines are plain buttons. Other dialogues with buttons,
     * such as the Make and Cook amount choices or the Destroy confirmation, are left to the mouse, because their
     * buttons are not numbered and a stray key there would make or destroy items.
     */
    private static final int[] OPTION_DIALOGUES = {14443, 2469, 8207, 8219};
    private static final int BUTTON_ACTION = 1, CONTINUE_ACTION = 6;

    private DialogueKeys() {
    }

    /**
     * The "Click here to continue" line of a dialogue.
     *
     * @return the line, or null when the dialogue has none
     */
    public static JagInterface continueLine(JagInterface dialogue) {
        return find(dialogue, CONTINUE_ACTION, new int[] {1});
    }

    /**
     * The line of an option dialogue that a number key picks: key 1 picks the first option.
     *
     * @return the line, or null when the key is not 1 to 5, the dialogue has fewer options or is no option dialogue
     */
    public static JagInterface optionLine(JagInterface dialogue, int key) {
        if (key < '1' || key > '5' || !isOptionDialogue(dialogue.id)) return null;
        return find(dialogue, BUTTON_ACTION, new int[] {key - '0'});
    }

    static boolean isOptionDialogue(int interfaceId) {
        for (int id : OPTION_DIALOGUES) {
            if (id == interfaceId) return true;
        }
        return false;
    }

    /**
     * The nth line with an action inside a container, counting down {@code remaining} as lines are passed.
     */
    private static JagInterface find(JagInterface parent, int action, int[] remaining) {
        if (parent.type != 0 || parent.anIntArray258 == null || parent.aBoolean219) return null;
        for (int childId : parent.anIntArray258) {
            JagInterface child = JagInterface.forId(childId);
            if (child == null) continue;
            if (child.type == 0) {
                JagInterface found = find(child, action, remaining);
                if (found != null) return found;
            } else if (child.anInt289 == action && (action != BUTTON_ACTION || child.anInt242 == 0)
                    && --remaining[0] == 0) {
                return child;
            }
        }
        return null;
    }
}
