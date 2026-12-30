/**
 * From where one frame looks at the world, and how far. The client fills the same object again for every frame, so
 * nobody may keep it after the call that received it.
 *
 * <p>Positions are in the units of the scene, 128 to a tile, from the south west corner of the scene. Heights grow
 * downwards, as they do everywhere in the client. An angle of 2048 is a full turn.</p>
 */
final class GpuCamera {

    /** The length of one row of {@link #drawnTiles}, one more than the scene has tiles along a side. */
    static final int DRAWN_SIDE = SceneGraph.ADMITTED_SIDE + 1;
    /** How many fishing spots the water can show in a picture. */
    static final int MOST_FISHING_SPOTS = 32;

    int x;
    int height;
    int y;
    /** 0 to 2047. */
    int yaw;
    /** 128, almost level, to 383, almost straight down. */
    int pitch;
    /** The highest plane that is drawn. Tiles with a higher {@link Tile#anInt1411} are hidden, as roofs are. */
    int renderPlane;
    /** The world tile in the south west corner of the scene. */
    int baseX;
    int baseY;

    /** How many tiles around the camera the {@link FarRing} is drawn, or 0 to draw none. */
    int ringDistance;
    /** Over how many of its last tiles the ring fades into the sky colour, 0 for no fog. It leaves out the first 26 tiles. */
    int fogDepth;
    /** The colour behind the world while a ring is drawn, 0xRRGGBB. Without a ring that is black, whatever is in here. */
    int skyColour;
    /** Whether water gets waves, foam and a depth instead of its texture. That needs a {@link ShoreMap}. */
    boolean detailedWater;
    /** How long the waves have been drifting, in seconds from any start. */
    double waterSeconds;
    /**
     * Where fishing spots splash on detailed water, three numbers for each: how many tiles it is to the east and to the
     * north of the camera, and how far ahead of others its splashes are, from 0 to 1, so that no two spots move alike.
     * {@link GpuRenderer} fills it in during the pass.
     */
    final float[] fishingSpots = new float[3 * MOST_FISHING_SPOTS];
    int fishingSpotCount;
    /**
     * Which tiles the scene itself drew in this frame, so that the ring leaves out the scenery on them, or null for none.
     * {@link GpuRenderer} fills it in when the pass ends. The number at {@code (plane * DRAWN_SIDE + x) * DRAWN_SIDE + y}
     * says how many of the tiles of that plane that are further south and further west than {@code x, y} were drawn, so
     * four of them give the drawn tiles in any rectangle. The plane is the one in the arrays of the scene.
     */
    int[] drawnTiles;

    /**
     * Sets where the camera is and looks, and leaves the ring, the fog, the sky and the water alone.
     */
    void set(int x, int height, int y, int yaw, int pitch, int renderPlane, int baseX, int baseY) {
        this.x = x;
        this.height = height;
        this.y = y;
        this.yaw = yaw;
        this.pitch = pitch;
        this.renderPlane = renderPlane;
        this.baseX = baseX;
        this.baseY = baseY;
    }

    /**
     * Adds a fishing spot to the water of this picture.
     *
     * @param east how many units it is to the east of the camera, and the same for {@code north}.
     * @return false if there are too many of them already.
     */
    boolean addFishingSpot(int east, int north) {
        if (fishingSpotCount == MOST_FISHING_SPOTS) return false;
        int at = 3 * fishingSpotCount++;
        fishingSpots[at] = east / 128f;
        fishingSpots[at + 1] = north / 128f;
        double own = (baseX + (x + east) / 128.0) * 0.618 + (baseY + (y + north) / 128.0) * 0.414;
        fishingSpots[at + 2] = (float) (own - Math.floor(own));
        return true;
    }
}
