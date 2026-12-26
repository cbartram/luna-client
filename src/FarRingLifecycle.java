import java.lang.ref.WeakReference;
import java.util.function.LongSupplier;

/**
 * Decides when the client has a {@link FarRing} and when it builds a new one, and keeps {@link GpuRenderer} supplied with
 * it. Only for the game thread.
 *
 * <p>A build never gets in the way of the game. Whatever goes wrong in it, a lack of memory too, leaves the client without
 * a ring and with its classic view, and is not thrown.</p>
 */
final class FarRingLifecycle {

    /** Makes the ring around a scene. */
    interface Builder {

        /**
         * @param chunkX the chunk in the middle of the scene, and the same for {@code chunkY}.
         * @param padding how many tiles the ring adds on each side of the scene.
         */
        FarRing build(int chunkX, int chunkY, int padding);
    }

    /** How close the player gets to the edge of a scene before the server sends the next one, in tiles. */
    private static final int CLOSEST_EDGE = 16;
    /** How long a distance has to stay the same in play before a ring is built for it, because a drag passes many. */
    private static final long SETTLED_NANOS = 500_000_000L;

    private final Builder builder;
    private final LongSupplier clock;
    /** The distance the last frame wanted since the ring was dropped, and since when. */
    private int wanted;
    private long wantedSince;
    /** The distance of the last build, also if it failed, or 0 if there was none since the ring was dropped. */
    private int tried;
    /** The ring that is drawn, or null. */
    private FarRing ring;
    /** The last ring that was built, to see whether it still takes up memory. */
    private WeakReference<FarRing> last = new WeakReference<>(null);

    /** @param clock the time in nanoseconds, which can start anywhere. */
    FarRingLifecycle(Builder builder, LongSupplier clock) {
        this.builder = builder;
        this.clock = clock;
    }

    /**
     * The distance to draw the world to in tiles, or 0 while there must be no ring.
     *
     * @param available whether the GPU renderer has not failed in this session.
     * @param farDrawDistance the setting, 0 for off.
     * @param lowMemory whether the client builds only one plane.
     * @param constructed whether the scene is put together from pieces of the map, so nothing of the map is around it.
     * @param hidesNeighbours whether the client leaves out squares next to the scene that the player must not see.
     */
    static int wantedDistance(boolean loggedIn, boolean resizable, boolean gpuRenderer, boolean available,
            int farDrawDistance, boolean lowMemory, boolean constructed, boolean hidesNeighbours) {
        return loggedIn && resizable && gpuRenderer && available && !lowMemory && !constructed && !hidesNeighbours
                ? farDrawDistance : 0;
    }

    /** The whole chunks around a scene that let the player see this far from anywhere in it. */
    static int padding(int distance) {
        return Math.ceilDiv(distance - CLOSEST_EDGE, FarRing.CHUNK_TILES) * FarRing.CHUNK_TILES;
    }

    /**
     * Has to be called when the client has built a scene, which the ring of the last one does not fit. A build leaves about
     * as much garbage on the heap as the ring is large, so the client should collect it soon after.
     *
     * @param distance {@link #wantedDistance}.
     * @param chunkX the chunk in the middle of the scene, and the same for {@code chunkY}.
     */
    void sceneLoaded(int distance, int chunkX, int chunkY) {
        want(distance);
        if (distance > 0) build(distance, chunkX, chunkY);
        else drop();
    }

    /**
     * Has to be called for every frame, whatever it shows. Drops the ring as soon as none is wanted, and builds one when
     * there is none for the wanted distance, which has to have stayed the same for half a second.
     *
     * @param distance {@link #wantedDistance}.
     * @param sceneLoaded whether the scene around this chunk is built. If not, nothing is built around it either, because
     *         {@link #sceneLoaded} comes later.
     */
    void update(int distance, boolean sceneLoaded, int chunkX, int chunkY) {
        want(distance);
        if (distance == 0) {
            boolean had = ring != null;
            drop();
            if (had) System.gc();
        } else if (distance != tried && sceneLoaded && clock.getAsLong() - wantedSince >= SETTLED_NANOS) {
            build(distance, chunkX, chunkY);
            System.gc();
        }
    }

    /**
     * Lets go of the ring. If one is still wanted, {@link #update} builds it again after half a second. Java frees its
     * memory, which can be hundreds of megabytes, when it collects the garbage the next time.
     */
    void drop() {
        wanted = 0;
        tried = 0;
        if (ring == null) return;
        ring = null;
        GpuRenderer.setFarRing(null);
    }

    /** How far to draw the ring in the next picture, which is not further than it was built for, and 0 without one. */
    int ringDistance(int distance) {
        return ring != null ? Math.min(distance, tried) : 0;
    }

    /** The ring around the scene, or null without one. Nobody may keep it, because the next one needs its memory. */
    FarRing ring() {
        return ring;
    }

    private void want(int distance) {
        if (distance == wanted) return;
        wanted = distance;
        wantedSince = clock.getAsLong();
    }

    private void build(int distance, int chunkX, int chunkY) {
        drop();
        want(distance);
        tried = distance;
        long started = ClientPerformance.begin(ClientPerformance.FAR_SCENE_BUILD);
        try {
            // There may be no room for two rings, and Java only frees the old one when it collects the garbage.
            if (!last.refersTo(null)) System.gc();
            FarRing built = builder.build(chunkX, chunkY, padding(distance));
            last = new WeakReference<>(built);
            GpuRenderer.setFarRing(built);
            ring = built;
        } catch (RuntimeException | Error thrown) {
            GpuRenderer.setFarRing(null);
            System.err.println("The world around the scene could not be built for a distance of " + distance + " tiles: "
                    + thrown);
        } finally {
            ClientPerformance.end(ClientPerformance.FAR_SCENE_BUILD, started);
        }
    }
}
