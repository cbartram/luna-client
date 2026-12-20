/**
 * Draws the 3D world with a {@link GpuBackend}. This is the only class of the GPU renderer that the shared client code
 * calls, and the browser build replaces it. Everything here belongs to the game thread.
 *
 * <p>Between {@link #begin} and {@link #end} the fillers in {@link ThreeDimensionalCanvas} hand over their triangles
 * instead of drawing them, and {@code end} draws them all at once. Outside such a pass they keep drawing in software, as
 * models in interfaces and item sprites do.</p>
 */
final class GpuRenderer {

    private static GpuBackend backend;
    /** Why the renderer stays off for the rest of the session, or null. */
    private static String disabled;
    private static String notice;

    /** Kept between passes for its buffers. */
    private static GpuTriangleStream recorder;
    /** The recorder during a pass, otherwise null. */
    private static GpuTriangleStream recording;
    /** The first thing that went wrong while recording this pass. */
    private static Throwable failure;
    private static int width;
    private static int height;
    private static int samples;

    private GpuRenderer() {
    }

    /**
     * Whether {@link #begin} can start a pass.
     */
    static boolean available() {
        return disabled == null && backend != null;
    }

    /**
     * The GPU and its OpenGL version, or why the renderer is not available.
     */
    static String status() {
        if (disabled != null) return disabled;
        return backend == null ? "The GPU renderer is not running."
                : backend.renderer() + ", OpenGL " + backend.version();
    }

    /**
     * The samples per pixel of the last picture, 0 without anti aliasing or without a backend.
     */
    static int samplesInUse() {
        return backend == null ? 0 : backend.samplesInUse();
    }

    /**
     * Starts a pass for a picture of the given size. A pass that was never ended is forgotten.
     *
     * @param samples the wanted samples per pixel, 0 for no anti aliasing.
     * @return false if the caller has to draw in software.
     */
    static boolean begin(int width, int height, int samples) {
        abort();
        if (!available()) return false;
        if (recorder == null) recorder = new GpuTriangleStream();
        recorder.clear();
        GpuRenderer.width = width;
        GpuRenderer.height = height;
        GpuRenderer.samples = samples;
        recording = recorder;
        return true;
    }

    /**
     * Takes a triangle with the arguments of {@link ThreeDimensionalCanvas#gouraudTriangle}. {@code Model.render}
     * swallows exceptions, so a failure in here is kept for {@link #end}. The other two kinds work the same way.
     *
     * @return false outside a pass, when the caller has to draw the triangle itself.
     */
    static boolean gouraud(int yA, int yB, int yC, int xA, int xB, int xC, int cA, int cB, int cC) {
        if (recording == null) return false;
        if (failure == null) {
            try {
                recording.gouraud(yA, yB, yC, xA, xB, xC, cA, cB, cC, ThreeDimensionalCanvas.anInt1531);
            } catch (RuntimeException | Error thrown) {
                failure = thrown;
            }
        }
        return true;
    }

    /**
     * Takes a triangle with the arguments of {@link ThreeDimensionalCanvas#flatTriangle}.
     */
    static boolean flat(int yA, int yB, int yC, int xA, int xB, int xC, int rgb) {
        if (recording == null) return false;
        if (failure == null) {
            try {
                recording.flat(yA, yB, yC, xA, xB, xC, rgb, ThreeDimensionalCanvas.anInt1531);
            } catch (RuntimeException | Error thrown) {
                failure = thrown;
            }
        }
        return true;
    }

    /**
     * Takes a triangle with the arguments of {@link ThreeDimensionalCanvas#textureTriangle}. It also marks the texture
     * as used, as {@link ThreeDimensionalCanvas#getTexels} does, because only used textures are animated.
     */
    static boolean texture(int yA, int yB, int yC, int xA, int xB, int xC, int cA, int cB, int cC,
            int pX, int mX, int nX, int pY, int mY, int nY, int pZ, int mZ, int nZ, int texture) {
        if (recording == null) return false;
        if (failure == null) {
            try {
                ThreeDimensionalCanvas.anIntArray1546[texture] = ThreeDimensionalCanvas.anInt1547++;
                recording.texture(yA, yB, yC, xA, xB, xC, cA, cB, cC, pX, mX, nX, pY, mY, nY, pZ, mZ, nZ, texture);
            } catch (RuntimeException | Error thrown) {
                failure = thrown;
            }
        }
        return true;
    }

    /**
     * Ends the pass, draws what it recorded and writes the picture into {@code target}.
     *
     * <p>Throws what went wrong while recording or drawing, or when there is no pass to end. The pass is over in any
     * case, so the caller can draw the frame again in software.</p>
     */
    static void end(int[] target) {
        GpuTriangleStream recorded = recording;
        Throwable thrown = failure;
        abort();
        if (recorded == null) throw new IllegalStateException("There is no GPU pass to end.");
        if (thrown instanceof Error error) throw error;
        if (thrown != null) throw (RuntimeException) thrown;
        backend.draw(recorded, width, height, samples, ThreeDimensionalCanvas.halfParentWidth,
                ThreeDimensionalCanvas.halfParentHeight, ThreeDimensionalCanvas.projectionScale, target);
    }

    /**
     * Leaves the pass without drawing it. Does nothing outside a pass.
     */
    static void abort() {
        recording = null;
        failure = null;
    }

    /**
     * Closes the backend and draws in software for the rest of the session. Prints the reason and leaves it as a notice
     * for the player. Only the first call counts.
     */
    static void disable(String reason) {
        release();
        if (disabled != null) return;
        disabled = reason == null ? "The GPU renderer failed without giving a reason." : reason;
        notice = "The GPU renderer is off: " + disabled;
        System.err.println(notice);
    }

    /**
     * Closes the backend to free its memory. The renderer is not disabled by this.
     */
    static void release() {
        abort();
        if (backend == null) return;
        GpuBackend open = backend;
        backend = null;
        recorder = null;
        try {
            open.close();
        } catch (RuntimeException | Error thrown) {
            System.err.println("The GPU renderer did not close cleanly: " + thrown);
        }
    }

    /**
     * Returns the message for the player once, then null.
     */
    static String takeNotice() {
        String taken = notice;
        notice = null;
        return taken;
    }

    /**
     * Has to be called after the pixels of one texture changed.
     */
    static void textureChanged(int id) {
        if (backend != null) backend.textureChanged(id);
    }

    /**
     * Has to be called after {@link ThreeDimensionalCanvas#anIntArray1548} was rebuilt. The colours of all textures are
     * rebuilt with it, so this covers them too.
     */
    static void paletteChanged() {
        if (backend != null) backend.paletteChanged();
    }

    /**
     * Frees everything when the client closes. Can be called more than once, and without a backend.
     */
    static void shutdown() {
        release();
    }

    /**
     * Starts over with the given backend, or with none. Only for fixtures.
     */
    static void setBackend(GpuBackend backend) {
        abort();
        GpuRenderer.backend = backend;
        recorder = null;
        disabled = null;
        notice = null;
    }
}
