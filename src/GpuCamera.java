/**
 * From where one frame looks at the world, and how far. The client fills the same object again for every frame, so
 * nobody may keep it after the call that received it.
 *
 * <p>Positions are in the units of the scene, 128 to a tile, from the south west corner of the scene. Heights grow
 * downwards, as they do everywhere in the client. An angle of 2048 is a full turn.</p>
 */
final class GpuCamera {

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
    /** Over how many of its last tiles the ring fades into the sky colour, 0 for no fog. */
    int fogDepth;
    /** The colour behind the world, 0xRRGGBB. */
    int skyColour;

    /**
     * Sets where the camera is and looks, and leaves the ring, the fog and the sky alone.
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
}
