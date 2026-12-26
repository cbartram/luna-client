import java.util.function.IntFunction;

/**
 * Keeps the {@link ShoreMap} that belongs to the scene of the game. It is made for the first picture that shows detailed
 * water, so a client that never does reads no files for it, and again when the far ring reaches further than it does.
 */
final class WaterShores {

    private final IntFunction<ShoreMap> builder;
    /** The tiles around the scene that the last map was made for, also if that failed, or -1 without one. */
    private int padding = -1;
    private boolean ready;

    /** @param builder makes the map from how many tiles around the scene it has to reach. */
    WaterShores(IntFunction<ShoreMap> builder) {
        this.builder = builder;
    }

    /**
     * Has to be called before every picture with detailed water. If the map cannot be made, it is not tried again for the
     * same scene.
     *
     * @param ringDistance how many tiles around the camera the picture shows, or 0 for the scene alone.
     * @return whether there is a map, so whether the picture can have that water.
     */
    boolean ready(int ringDistance) {
        int wanted = ringDistance == 0 ? 0 : FarRingLifecycle.padding(ringDistance);
        if (wanted <= padding) return ready;
        padding = wanted;
        try {
            GpuRenderer.setShores(builder.apply(wanted));
            ready = true;
        } catch (RuntimeException | Error thrown) {
            drop();
            padding = Integer.MAX_VALUE;
            System.err.println("The shores around the scene could not be found, so its water keeps its texture: " + thrown);
        }
        return ready;
    }

    /** Has to be called when the scene changes. */
    void drop() {
        padding = -1;
        ready = false;
        GpuRenderer.setShores(null);
    }
}
