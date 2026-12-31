/**
 * Lights the ice spells for a player who carries a Blighted ancient ice sack where it works, in the ancient spellbook
 * and in the list of spells to autocast. The cache only knows runes and staves, and one sack stands in for all of them.
 * <p>
 * The server decides where the sack works and says so with {@link #WORKS_HERE_VARP}, see {@code BlightedItems.kt} there.
 * The Magic level is still needed.
 */
final class BlightedIceSack {

    static final int ITEM = 8050;
    /** 1 while the blighted supplies work where the player is. */
    static final int WORKS_HERE_VARP = 713;

    /** Ice Rush, Ice Burst, Ice Blitz and Ice Barrage in the ancient spellbook, then in the autocast list. */
    static final int[] SPELLS = {12861, 12881, 12871, 12891}, AUTOCAST_SPELLS = {6162, 13125, 13114, 13136};

    /** The grid of the inventory tab, which the cache's own scripts count the runes in. */
    static final int INVENTORY = 3214;

    /** The instructions of a widget script, see {@code client.method129}. */
    private static final int ITEM_AMOUNT = 4, VARP = 5, HAS_ITEM = 10, DIVIDE = 16, MULTIPLY = 17, NUMBER = 20;

    /**
     * Counts as 999,999 of any rune with a sack that works here, and as nothing otherwise. Having an item counts as
     * 999,999,999, which is divided so that a sack, a staff and a large stack of runes together still fit an int.
     */
    private static final int[] SACK = {HAS_ITEM, INVENTORY, ITEM, DIVIDE, NUMBER, 1000, MULTIPLY, VARP, WORKS_HERE_VARP};

    private BlightedIceSack() {
    }

    /** Adds the sack to the rune counts of a freshly parsed ice spell. Any other widget is left alone. */
    static void apply(JagInterface widget) {
        if (!isIceSpell(widget.id) || widget.anIntArrayArray234 == null) return;
        int[][] scripts = widget.anIntArrayArray234;
        for (int index = 0; index < scripts.length; index++) {
            int[] script = scripts[index];
            if (script.length == 0 || script[0] != ITEM_AMOUNT) continue;
            int[] withSack = new int[SACK.length + script.length];
            System.arraycopy(SACK, 0, withSack, 0, SACK.length);
            System.arraycopy(script, 0, withSack, SACK.length, script.length);
            scripts[index] = withSack;
        }
    }

    private static boolean isIceSpell(int id) {
        for (int spell : SPELLS) if (spell == id) return true;
        for (int spell : AUTOCAST_SPELLS) if (spell == id) return true;
        return false;
    }
}
