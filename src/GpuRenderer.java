import java.util.function.Supplier;

/**
 * Draws the 3D world with a {@link GpuBackend}. This is the only class of the GPU renderer that the shared client code
 * calls, and the browser build replaces it. Everything here belongs to the game thread.
 *
 * <p>Between {@link #begin} and {@link #end} the fillers in {@link ThreeDimensionalCanvas} hand over their triangles
 * instead of drawing them, and {@code end} draws them all at once. Outside such a pass they keep drawing in software, as
 * models in interfaces and item sprites do.</p>
 *
 * <p>OpenGL is not touched before the first pass. Whatever goes wrong from then on turns the renderer off for the rest
 * of the session, and {@link #render} tells its caller to draw the frame in software.</p>
 */
final class GpuRenderer {

    /** Makes the backend for the first pass, or null if a fixture chose the backend itself. */
    private static Supplier<GpuBackend> opener = GpuRenderer::openGl;
    private static GpuBackend backend;
    /** Whether a backend was opened in this session, also if it is closed by now. */
    private static boolean started;
    /** Why the renderer stays off for the rest of the session, or null. */
    private static String disabled;
    private static String notice;

    /** Kept between passes for its buffers. */
    private static GpuTriangleStream recorder;
    /** The recorder during a pass, otherwise null. */
    private static GpuTriangleStream recording;
    /** See {@link #leaveOut}. */
    private static boolean leavingOut;
    /** The first thing that went wrong while recording this pass. */
    private static Throwable failure;
    private static int width;
    private static int height;
    private static int samples;
    private static boolean removeBanding;
    private static GpuCamera camera;
    /** {@link GpuCamera#drawnTiles} of the last picture with a ring. */
    private static final int[] drawnTiles = new int[4 * GpuCamera.DRAWN_SIDE * GpuCamera.DRAWN_SIDE];

    /** Outlives the backend, because the client builds it before there is one and keeps it when one is closed. */
    private static FarRing farRing;
    /** Outlives the backend like the ring. */
    private static ShoreMap shores;

    /** {@link GpuCamera#detailedWater} of this pass. */
    private static boolean detailedWater;
    /** Whether the triangles that come next are ground, and then whether it is level, and the height of it if so. */
    private static boolean ground;
    private static boolean level;
    private static int groundHeight;
    /** Three points on the plane of the next triangle of the ground, see {@link #groundPlane}. */
    private static final int[] plane = new int[9];
    /** Whether the triangles that come next are of a fountain, or of the drops that lie on a waterfall. */
    private static boolean fountain;
    private static boolean dropsOnFall;
    /** Whether the triangles that come next are of a fishing spot that the water shows. */
    private static boolean fishingSpot;

    private GpuRenderer() {
    }

    /**
     * Whether {@link #begin} can start a pass.
     */
    static boolean available() {
        return disabled == null && (backend != null || opener != null);
    }

    /**
     * The GPU and its OpenGL version, or why the renderer is not available.
     */
    static String status() {
        if (disabled != null) return disabled;
        if (backend != null) return backend.renderer() + ", OpenGL " + backend.version();
        return started ? "The GPU renderer is not running." : "The GPU renderer has not been started yet.";
    }

    /**
     * The samples per pixel of the last picture, 0 without anti aliasing or without a backend.
     */
    static int samplesInUse() {
        return backend == null ? 0 : backend.samplesInUse();
    }

    /**
     * The name of the GPU while it draws the world, or {@code off} while the software does, also because of a failure.
     */
    static String rendererInUse() {
        return backend == null ? "off" : backend.renderer();
    }

    /**
     * The triangles of the last picture, 0 without a backend.
     */
    static int trianglesDrawn() {
        return recorder == null ? 0 : recorder.triangles();
    }

    /**
     * Has to be called once for each frame, before it is drawn and whatever it shows. Closes the backend to free its
     * memory while the renderer is not wanted. Otherwise an open backend answers the system's messages, which nothing
     * else does while the frames show no world.
     */
    static void prepareFrame(boolean wanted) {
        if (!wanted) {
            release();
            return;
        }
        if (backend == null) return;
        try {
            backend.answerMessages();
        } catch (RuntimeException | Error thrown) {
            disable(reason(thrown));
        }
    }

    /**
     * Runs the world pass with the GPU as its renderer and writes the picture into {@code target}. A failure, wherever
     * it happens, disables the renderer and is not thrown.
     *
     * @param camera from where the pass sees the world.
     * @param worldPass draws the world through the fillers in {@link ThreeDimensionalCanvas}. It also finds the models
     *         under the mouse, which are forgotten if this returns false, because the next try finds them again.
     * @return false if the caller has to draw the frame in software. {@code target} may hold part of a picture then.
     */
    static boolean render(int[] target, int width, int height, int samples, boolean removeBanding, GpuCamera camera,
            Runnable worldPass) {
        try {
            if (!begin(width, height, samples, removeBanding, camera)) return false;
            worldPass.run();
            end(target);
            return true;
        } catch (RuntimeException | Error thrown) {
            // First, because the fillers draw nothing themselves during a pass.
            abort();
            Model.hoveredCount = 0;
            disable(reason(thrown));
            return false;
        }
    }

    /**
     * Starts a pass for a picture of the given size, and opens the backend if there is none. A pass that was never ended
     * is forgotten. Throws when the backend does not open.
     *
     * @param samples the wanted samples per pixel, 0 for no anti aliasing.
     * @param removeBanding whether the shades of a face run into each other without visible steps.
     * @param camera from where the pass sees the world. It is read when the pass ends, apart from
     *         {@link GpuCamera#detailedWater}, which has to be set before the first triangle.
     * @return false if the caller has to draw in software.
     */
    static boolean begin(int width, int height, int samples, boolean removeBanding, GpuCamera camera) {
        abort();
        if (!available() || backend == null && !open()) return false;
        if (recorder == null) recorder = new GpuTriangleStream();
        recorder.clear();
        GpuRenderer.width = width;
        GpuRenderer.height = height;
        GpuRenderer.samples = samples;
        GpuRenderer.removeBanding = removeBanding;
        GpuRenderer.camera = camera;
        detailedWater = camera != null && camera.detailedWater;
        if (camera != null) camera.fishingSpotCount = 0;
        recording = recorder;
        return true;
    }

    /**
     * Opens the backend, and closes it again if the renderer does not support its driver.
     *
     * @return false if the renderer is disabled now.
     */
    private static boolean open() {
        backend = opener.get();
        GpuSupport.Verdict verdict = GpuSupport.classify(backend.vendor(), backend.renderer(), backend.version(),
                System.getProperty("os.name"));
        if (verdict.level() == GpuSupport.Level.UNSUPPORTED) {
            disable(verdict.reason());
            return false;
        }
        if (!started) {
            started = true;
            System.out.println("The GPU renderer runs on " + status());
            if (verdict.level() == GpuSupport.Level.UNTESTED) notice = "The GPU renderer is on. " + verdict.reason();
        }
        if (farRing != null) backend.setFarRing(farRing);
        if (shores != null) backend.setShores(shores);
        return true;
    }

    /** A method of its own, so that nothing of OpenGL is loaded before it is called. */
    private static GpuBackend openGl() {
        return new GlBackend();
    }

    /**
     * Takes a triangle with the arguments of {@link ThreeDimensionalCanvas#gouraudTriangle}. {@code Model.render}
     * swallows exceptions, so a failure in here is kept for {@link #end}. The other two kinds work the same way.
     *
     * @return false outside a pass, when the caller has to draw the triangle itself.
     */
    static boolean gouraud(int yA, int yB, int yC, int xA, int xB, int xC, int cA, int cB, int cC) {
        if (recording == null) return false;
        if (failure == null && !leavingOut) {
            try {
                if (ground && detailedWater && WaterLook.isFall(cA) && WaterLook.isFall(cB) && WaterLook.isFall(cC))
                    fall(yA, yB, yC, xA, xB, xC, WaterLook.fallShade(cA), WaterLook.fallShade(cB),
                            WaterLook.fallShade(cC));
                else
                    recording.gouraud(yA, yB, yC, xA, xB, xC, cA, cB, cC, ThreeDimensionalCanvas.anInt1531);
            } catch (RuntimeException | Error thrown) {
                failure = thrown;
            }
        }
        return true;
    }

    private static void fall(int yA, int yB, int yC, int xA, int xB, int xC, int shadeA, int shadeB, int shadeC) {
        if (level)
            recording.levelWater(yA, yB, yC, xA, xB, xC, shadeA, shadeB, shadeC, WaterLook.FALL, groundHeight);
        else
            recording.slopingWater(yA, yB, yC, xA, xB, xC, shadeA, shadeB, shadeC, plane[0], plane[1], plane[2], plane[3],
                    plane[4], plane[5], plane[6], plane[7], plane[8], WaterLook.FALL);
    }

    /**
     * Takes a triangle with the arguments of {@link ThreeDimensionalCanvas#flatTriangle}.
     */
    static boolean flat(int yA, int yB, int yC, int xA, int xB, int xC, int rgb) {
        if (recording == null) return false;
        if (failure == null && !leavingOut) {
            try {
                recording.flat(yA, yB, yC, xA, xB, xC, rgb, ThreeDimensionalCanvas.anInt1531);
            } catch (RuntimeException | Error thrown) {
                failure = thrown;
            }
        }
        return true;
    }

    /**
     * Takes a triangle with the arguments of {@link ThreeDimensionalCanvas#textureTriangle}, whose texture is
     * {@linkplain #textureUsed used} then.
     */
    static boolean texture(int yA, int yB, int yC, int xA, int xB, int xC, int cA, int cB, int cC,
            int pX, int mX, int nX, int pY, int mY, int nY, int pZ, int mZ, int nZ, int texture) {
        if (recording == null) return false;
        if (failure == null && !leavingOut) {
            try {
                textureUsed(texture);
                boolean drifting = !ground && texture == WaterLook.DRIFTING_TEXTURE;
                boolean spray = fountain && texture == WaterLook.DROPS_TEXTURE;
                if ((dropsOnFall || fishingSpot) && texture == WaterLook.DROPS_TEXTURE) return true;
                if (detailedWater && ground && level && WaterLook.isGround(texture))
                    recording.levelWater(yA, yB, yC, xA, xB, xC, cA, cB, cC, texture, groundHeight);
                else if (detailedWater && (ground && WaterLook.isGround(texture) || drifting))
                    recording.slopingWater(yA, yB, yC, xA, xB, xC, cA, cB, cC, pX, mX, nX, pY, mY, nY, pZ, mZ, nZ,
                            drifting ? WaterLook.SEA : texture);
                else if (detailedWater && (spray || !ground && texture == WaterLook.SEA))
                    recording.texturedWater(yA, yB, yC, xA, xB, xC, cA, cB, cC, pX, mX, nX, pY, mY, nY, pZ, mZ, nZ,
                            spray ? WaterLook.SPRAY : WaterLook.BASIN);
                else
                    recording.texture(yA, yB, yC, xA, xB, xC, cA, cB, cC, pX, mX, nX, pY, mY, nY, pZ, mZ, nZ, texture);
            } catch (RuntimeException | Error thrown) {
                failure = thrown;
            }
        }
        return true;
    }

    /**
     * Whether the triangles that come next are taken without being drawn. Has no effect outside a pass, and ends with it.
     */
    static void leaveOut(boolean leaveOut) {
        leavingOut = leaveOut;
    }

    /**
     * Says that the triangles that come next are the ground of a tile, until {@link #groundEnds}. Only there water is as
     * wide as the world: the same texture is also on sinks and fountains.
     *
     * @param heights the height of each corner of the tiles on the plane, by x and y.
     */
    static void groundStarts(int[][] heights, int x, int y) {
        if (recording == null) return;
        ground = true;
        groundHeight = heights[x][y];
        level = groundHeight == heights[x + 1][y] && groundHeight == heights[x][y + 1]
                && groundHeight == heights[x + 1][y + 1];
    }

    static void groundEnds() {
        ground = false;
    }

    /** Whether the ground needs {@link #groundPlane} for its triangles without a texture, too. */
    static boolean needsGroundPlanes() {
        return ground && detailedWater && !level;
    }

    /**
     * Says where the next triangle of the ground lies, with three points in camera space as {@link #texture} takes them. A
     * waterfall has no texture that would say so.
     */
    static void groundPlane(int pX, int mX, int nX, int pY, int mY, int nY, int pZ, int mZ, int nZ) {
        if (!needsGroundPlanes()) return;
        plane[0] = pX;
        plane[1] = mX;
        plane[2] = nX;
        plane[3] = pY;
        plane[4] = mY;
        plane[5] = nY;
        plane[6] = pZ;
        plane[7] = mZ;
        plane[8] = nZ;
    }

    /**
     * Says that the triangles that come next are of an object, until the next call.
     *
     * @param objectId the object, or -1 for something else.
     */
    static void sceneryStarts(int objectId) {
        boolean wanted = recording != null && detailedWater;
        fountain = wanted && WaterLook.isFountain(objectId);
        dropsOnFall = wanted && WaterLook.isDropsOnFall(objectId);
        fishingSpot = false;
    }

    /**
     * Says that the triangles that come next are of a fishing spot, until the next {@link #sceneryStarts}. The water shows
     * splashes in their place. They are drawn as they are if there is no water, or none that is detailed.
     *
     * @param east how many units the spot is to the east of the camera, and the same for {@code north}.
     */
    static void fishingSpotStarts(int east, int north) {
        if (recording == null || !detailedWater || shores == null) return;
        double x = camera.baseX + (camera.x + east) / 128.0;
        double y = camera.baseY + (camera.y + north) / 128.0;
        fishingSpot = shores.distance(x, y) > 0 && camera.addFishingSpot(east, north);
    }

    /**
     * Marks a texture as one that this frame shows, as {@link ThreeDimensionalCanvas#getTexels} does. The client animates
     * only those that were marked since the frame began.
     */
    static void textureUsed(int texture) {
        ThreeDimensionalCanvas.anIntArray1546[texture] = ThreeDimensionalCanvas.anInt1547++;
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
        byte[] admitted = SceneGraph.admittedTiles();
        if (camera != null) {
            camera.drawnTiles = admitted != null && camera.ringDistance > 0 ? drawnTiles : null;
            if (camera.drawnTiles != null) sumUp(admitted, drawnTiles);
        }
        backend.draw(recorded, width, height, samples, removeBanding, ThreeDimensionalCanvas.halfParentWidth,
                ThreeDimensionalCanvas.halfParentHeight, ThreeDimensionalCanvas.projectionScale, camera, target);
    }

    /**
     * Counts the tiles for {@link GpuCamera#drawnTiles}. The first row and column of each plane stay 0.
     *
     * @param admitted {@link SceneGraph#admittedTiles()}.
     */
    static void sumUp(byte[] admitted, int[] sums) {
        int side = SceneGraph.ADMITTED_SIDE;
        int from = 0;
        for (int plane = 0; plane < 4; plane++) {
            for (int x = 1; x <= side; x++) {
                int to = (plane * GpuCamera.DRAWN_SIDE + x) * GpuCamera.DRAWN_SIDE;
                int row = 0;
                for (int y = 1; y <= side; y++) {
                    row += admitted[from++];
                    sums[to + y] = sums[to + y - GpuCamera.DRAWN_SIDE] + row;
                }
            }
        }
    }

    /**
     * Leaves the pass without drawing it. Does nothing outside a pass.
     */
    static void abort() {
        recording = null;
        leavingOut = false;
        detailedWater = false;
        ground = false;
        fountain = false;
        dropsOnFall = false;
        fishingSpot = false;
        failure = null;
    }

    /**
     * Closes the backend and draws in software for the rest of the session. Prints the reason and leaves it as a notice
     * for the player. Only the first call counts.
     */
    static void disable(String reason) {
        Throwable thrown = close();
        farRing = null;
        shores = null;
        if (disabled != null) return;
        // The log of a driver can have several lines.
        disabled = reason == null ? "The GPU renderer failed without giving a reason."
                : reason.strip().replaceAll("\\s*\\R\\s*", " ");
        notice = "The GPU renderer is off: " + disabled;
        System.err.println(thrown == null ? notice : notice + " It did not close cleanly either: " + thrown);
    }

    /**
     * Says what went wrong in words for the player. Backends put those into an {@link IllegalStateException}.
     */
    private static String reason(Throwable thrown) {
        if (thrown instanceof IllegalStateException && thrown.getMessage() != null) return thrown.getMessage();
        return thrown instanceof LinkageError ? "The OpenGL library does not load: " + thrown : thrown.toString();
    }

    /**
     * Closes the backend to free its memory. The renderer is not disabled by this, and the next {@link #begin} opens the
     * backend again.
     */
    static void release() {
        Throwable thrown = close();
        if (thrown != null) System.err.println("The GPU renderer did not close cleanly: " + thrown);
    }

    /**
     * Leaves the pass and lets go of the backend in any case.
     *
     * @return what went wrong while closing it, or null.
     */
    private static Throwable close() {
        abort();
        if (backend == null) return null;
        GpuBackend open = backend;
        backend = null;
        recorder = null;
        try {
            open.close();
            return null;
        } catch (RuntimeException | Error thrown) {
            return thrown;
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
     * Gives the backend the world around the scene, or takes it away. The ring is kept for every backend that is opened
     * later, so a logout closes the backend and leaves the ring. Only another call replaces it, and a failure that turns
     * the renderer off for the session forgets it, because it is large and nothing can draw it any more.
     *
     * @param ring the ring, or null for none.
     */
    static void setFarRing(FarRing ring) {
        farRing = disabled == null ? ring : null;
        if (backend != null) backend.setFarRing(ring);
    }

    /**
     * Gives the backend the shores of the world around the scene, or takes them away. Kept and forgotten like the ring.
     *
     * @param shores the shores, or null for none.
     */
    static void setShores(ShoreMap shores) {
        GpuRenderer.shores = disabled == null ? shores : null;
        if (backend != null) backend.setShores(shores);
    }

    /**
     * Frees everything when the client closes. Can be called more than once, and without a backend.
     */
    static void shutdown() {
        release();
        farRing = null;
        shores = null;
    }

    /**
     * Starts over with the given backend, or with none, and opens no other. Only for fixtures.
     */
    static void setBackend(GpuBackend backend) {
        abort();
        GpuRenderer.backend = backend;
        farRing = null;
        shores = null;
        opener = null;
        started = backend != null;
        recorder = null;
        disabled = null;
        notice = null;
    }

    /**
     * Starts over without a backend, and gets one from {@code opener} when a pass needs it. Only for fixtures.
     */
    static void setOpener(Supplier<GpuBackend> opener) {
        setBackend(null);
        GpuRenderer.opener = opener;
    }
}
