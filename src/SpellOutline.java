/**
 * The outline around the spell that has been clicked and is waiting for a target, drawn in the spellbook as in the
 * newer game, so the player can see which spell is selected.
 * <p>
 * The outline follows the edge of the spell's widget box, so it stays inside the spellbook's containers, which start
 * right at the first spell of each row and column. Everything is drawn through {@link Drawable}, which scales with
 * the interface.
 */
final class SpellOutline {

    /** The same white the client outlines a selected inventory item with. */
    static final int COLOUR = 0xffffff;

    /** The action type of a widget that selects a spell, whose target the player picks next. */
    private static final int SPELL_ACTION = 2;

    private SpellOutline() {
    }

    /**
     * True for the widget of the spell the player has selected.
     *
     * @param widget a sprite widget about to be drawn
     * @param spellSelected the client's spell selection state, 1 while a spell waits for its target
     * @param spellId the widget of the selected spell
     */
    static boolean shown(JagInterface widget, int spellSelected, int spellId) {
        return spellSelected == 1 && widget.id == spellId && widget.anInt289 == SPELL_ACTION;
    }

    /** Draws the outline along the edge of a widget box into the current {@link Drawable} target. */
    static void draw(int x, int y, int width, int height) {
        Drawable.drawRect(x, y, width, height, COLOUR);
    }
}
