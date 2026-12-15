import java.awt.Point;

/**
 * The range of combat levels the player can attack, drawn under "Level: N" in the Wilderness indicator as in the newer
 * game: the player's combat level minus and plus the Wilderness level, kept within the real combat levels 3 to 126.
 * <p>
 * The server shows the indicator as walkable interface {@value #INTERFACE}: container {@value #GROUP} holds the skull
 * and the level text {@value #LEVEL_TEXT}, which the server fills with the Wilderness level. The container clips its
 * children just below that text, so the range is drawn over the interface afterwards, one line under the level text,
 * in its font and colour. To make room for the line, {@link ViewportHudLayout} lifts the container one line in the
 * fixed layout, which keeps the range clear of the multicombat marker, and counts the line in the group's height in
 * the resizable status row.
 * <p>
 * The range is worked out on every frame from the level text and the local player's combat level, so it follows both
 * as soon as they change.
 */
final class WildernessBracket {

    static final int INTERFACE = 197;
    static final int GROUP = 200;
    static final int LEVEL_TEXT = 199;
    /** The line height of the level text's font, which is the height of the added line. */
    static final int LINE_HEIGHT = 12;
    static final int MIN_COMBAT = 3, MAX_COMBAT = 126;

    private WildernessBracket() {
    }

    /**
     * The range to show for a level text such as {@code @yel@Level: 12}, starting with the level text's leading
     * colour tag so it is drawn in the same colour.
     *
     * @param levelText the text of the level widget, with or without colour tags
     * @param combatLevel the local player's combat level
     * @return the range, such as {@code @yel@74-98}, or null when the text holds no level of at least 1 or the
     *         combat level is not known yet
     */
    static String text(String levelText, int combatLevel) {
        int level = level(levelText);
        if (level < 1 || combatLevel < 1) return null;
        int low = Math.max(MIN_COMBAT, combatLevel - level);
        int high = Math.min(MAX_COMBAT, combatLevel + level);
        return colourTag(levelText) + low + "-" + high;
    }

    /**
     * The first number in a text, ignoring colour tags.
     *
     * @return the number, or -1 when there is none
     */
    static int level(String text) {
        if (text == null) return -1;
        int level = -1;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (isTag(text, i)) {
                if (level >= 0) break;
                i += 4;
            } else if (c >= '0' && c <= '9') {
                level = Math.max(level, 0) * 10 + (c - '0');
                // no Wilderness level has more than two digits, so a longer number is a malformed text
                if (level > 99) return -1;
            } else if (level >= 0) {
                break;
            }
        }
        return level;
    }

    /** The colour tag a text starts with, such as {@code @yel@}, or an empty string. */
    static String colourTag(String text) {
        return isTag(text, 0) ? text.substring(0, 5) : "";
    }

    private static boolean isTag(String text, int i) {
        return text != null && i + 4 < text.length() && text.charAt(i) == '@' && text.charAt(i + 4) == '@';
    }

    /**
     * Draws the range under the level text of the Wilderness indicator into the current {@link Drawable} target,
     * where the walkable interface was just drawn at the target's origin. Draws nothing when the level text holds no
     * level, the server has hidden the indicator, or the cache has another layout. The range is drawn the way the
     * interface would draw a second line of the level text.
     *
     * @param layout the client layout, which places the indicator
     * @param combatLevel the local player's combat level
     */
    static void draw(ClientLayout layout, int combatLevel) {
        if (JagInterface.forId(INTERFACE).aBoolean219 || JagInterface.forId(GROUP).aBoolean219) return;
        JagInterface level = JagInterface.forId(LEVEL_TEXT);
        String range = text(level.aString230, combatLevel);
        JagFont font = level.aClass50_Sub1_Sub1_Sub2_237;
        Point position = levelTextPosition(layout);
        if (range == null || font == null || position == null) return;
        // the level text's first line is at one line height, as the interface draws it
        int y = position.y + 2 * font.anInt1506;
        if (level.aBoolean272)
            font.drawString(range, position.x + level.width / 2, y, level.aBoolean247, level.anInt240);
        else
            font.drawString(range, level.anInt240, position.x, y, level.aBoolean247);
    }

    /**
     * Where the level text widget's top left corner is drawn, relative to the walkable interface, with the layout's
     * offset for the group.
     *
     * @return the position, or null when the level text is not inside the group inside the interface
     */
    static Point levelTextPosition(ClientLayout layout) {
        JagInterface root = JagInterface.forId(INTERFACE);
        JagInterface group = JagInterface.forId(GROUP);
        JagInterface text = JagInterface.forId(LEVEL_TEXT);
        int groupIndex = childIndex(root, GROUP);
        int textIndex = childIndex(group, LEVEL_TEXT);
        if (groupIndex < 0 || textIndex < 0) return null;
        Point offset = ViewportHudLayout.childOffset(layout, INTERFACE, GROUP);
        int x = root.anIntArray232[groupIndex] + group.anInt228 + offset.x + group.anIntArray232[textIndex]
                + text.anInt228;
        int y = root.anIntArray276[groupIndex] + group.anInt259 + offset.y + group.anIntArray276[textIndex]
                - group.anInt231 + text.anInt259;
        return new Point(x, y);
    }

    private static int childIndex(JagInterface parent, int childId) {
        if (parent.anIntArray258 == null) return -1;
        for (int i = 0; i < parent.anIntArray258.length; i++) {
            if (parent.anIntArray258[i] == childId) return i;
        }
        return -1;
    }
}
