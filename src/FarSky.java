/**
 * Picks the colour behind the world for the far draw distance: the player's own above ground, and black everywhere else.
 */
final class FarSky {

    static final int BLACK = 0;

    /**
     * The world y that everything above ground is south of.
     *
     * <p>Checked against the map index of the 377 cache. The surface ends with the sea north of the Wilderness, at y 4,031,
     * and none of its squares is underground. The next square starts at y 4,352, so nothing is close to the limit. From
     * there to y 5,503 lie Zanaris, the rune altars, the places of quests and random events, TzHaar, the Fight Caves and
     * the lair of the Giant Mole, and from y 9,088 on the dungeons. Some of the places between y 4,480 and 5,183 are
     * outdoors on islands of their own, such as the air altar. They have a black sky all the same, because no limit tells
     * them from the caves beside them.</p>
     */
    static final int SURFACE_END = 4200;

    private FarSky() {
    }

    /**
     * @param playerY the world y of the player's tile. The camera can be somewhere else.
     * @param chosen the colour for above ground, 0xRRGGBB.
     */
    static int colour(int playerY, int chosen) {
        return playerY < SURFACE_END ? chosen : BLACK;
    }
}
