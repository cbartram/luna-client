/**
 * Draws a recorded world pass on the GPU. An implementation is made ready to draw by its constructor, which throws an
 * {@link IllegalStateException} with a readable reason when that is not possible. All methods are called from the thread
 * that created it.
 *
 * <p>This interface names no OpenGL type, so the shared client code and its fixtures can use it without the library.</p>
 */
interface GpuBackend {

    /** The vendor the driver reports, which {@code GpuSupport} judges together with the next two. */
    String vendor();

    /** The name of the GPU the driver reports. */
    String renderer();

    /** The OpenGL version the driver reports. */
    String version();

    /** The highest number of samples per pixel the driver offers. */
    int maxSamples();

    /**
     * The samples per pixel the last {@link #draw} really used, which can differ from what it was asked for. 0 without
     * anti aliasing and before the first draw.
     */
    int samplesInUse();

    /**
     * Draws the triangles of the stream in the order they were recorded and writes the picture into {@code target}. If there
     * is a ring of {@link #setFarRing} and the camera asks for it, it comes before them, fades into
     * {@link GpuCamera#skyColour} at its end, and that colour is behind everything. Otherwise black is. The stream is only
     * read, and no longer used once this returns.
     *
     * <p>A failure is thrown as an unchecked exception or an {@link Error}. {@code target} may then hold part of a
     * picture, and the only method that may still be called is {@link #close()}.</p>
     *
     * @param stream the triangles, in the layout {@link GpuTriangleStream} describes. It may hold none.
     * @param width the width of the picture and the length of one row in {@code target}, in pixels.
     * @param height the height of the picture in pixels.
     * @param samples the wanted samples per pixel. 0 means no anti aliasing.
     * @param removeBanding whether the shades of a face run into each other instead of showing the steps of the software
     *         renderer.
     * @param centreX the x of the projection's centre in the picture, {@link ThreeDimensionalCanvas#halfParentWidth},
     *         which textures need, as they do the next two.
     * @param centreY the y of that centre, {@link ThreeDimensionalCanvas#halfParentHeight}.
     * @param projectionScale {@link ThreeDimensionalCanvas#projectionScale}, which the camera zoom changes.
     * @param camera from where the world is seen, for the ring, with its fog and the sky. It asks for none if
     *         {@link GpuCamera#ringDistance} is 0. The stream is already projected and does not need it. It must not be
     *         kept, because the client fills it again for the next frame.
     * @param target receives {@code width * height} pixels as 0xRRGGBB with a top byte of 0, the top row first.
     */
    void draw(GpuTriangleStream stream, int width, int height, int samples, boolean removeBanding, int centreX,
            int centreY, int projectionScale, GpuCamera camera, int[] target);

    /**
     * Gives the backend the world around the scene to draw behind the stream, or takes it away. Takes effect in the next
     * {@link #draw} and costs next to nothing until then. The first {@code draw} that shows the ring uploads it, which it
     * knows from the {@link FarRing#generation()}, and throws if that fails.
     *
     * @param ring the ring for all pictures from now on, or null for none.
     */
    void setFarRing(FarRing ring);

    /**
     * Gives the backend the shores of the world around the scene, for pictures with {@link GpuCamera#detailedWater}. Takes
     * effect in the next {@link #draw} and costs next to nothing until then. A backend that draws no such water has nothing
     * to do.
     *
     * @param shores the shores for all pictures from now on, or null for none, and then the camera may not ask for that
     *         water.
     */
    default void setShores(ShoreMap shores) {
    }

    /**
     * Tells the backend that the pixels of one texture changed. Takes effect in the next {@link #draw} and costs next to
     * nothing until then, so it may be called at any time and for textures that are never drawn.
     *
     * @param id the texture, an index into {@link ThreeDimensionalCanvas#textures}.
     */
    void textureChanged(int id);

    /**
     * Tells the backend that {@link ThreeDimensionalCanvas#anIntArray1548} was rebuilt. The colours of all textures are
     * rebuilt with it, so this counts as a change of every texture too. Takes effect in the next {@link #draw}.
     */
    void paletteChanged();

    /**
     * Answers the messages the system has for a window of the backend. Called once for each frame the client shows, also
     * for those without a {@link #draw}. A backend without a window has nothing to do.
     */
    default void answerMessages() {
    }

    /** Frees everything the backend holds. It cannot be used afterwards, but a new one can be created. */
    void close();
}
