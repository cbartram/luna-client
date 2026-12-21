import java.nio.IntBuffer;

import org.lwjgl.opengl.GL33C;
import org.lwjgl.system.MemoryUtil;

/**
 * An offscreen framebuffer with one colour buffer and, if it is asked for, a depth buffer of 24 bits, and the way back
 * from its colours into the client's pixels.
 *
 * <p>Nothing is flipped. OpenGL counts rows from the bottom and reads the bottom row first, so what is drawn at the
 * bottom of the viewport is the client's top row: {@code ndc = 2 * position / size - 1} for x and for y.</p>
 *
 * <p>With anti aliasing the drawing goes into a second framebuffer that keeps several samples for each pixel, and
 * {@link #read} takes the average of their colours into the first one.</p>
 *
 * <p>The storage only grows, so a window that changes its size costs an allocation only when it gets larger than ever
 * before. The second framebuffer is also made anew for another number of samples, and freed when there are none. All
 * methods are called on the thread that owns the context, and {@link #close()} before the context is closed.</p>
 *
 * <p>The depth buffers come and go with the wish for them, because they take as much memory as the colours. NVIDIA's
 * driver also rounds the average of 16 samples a little differently as soon as there is one, even if nothing uses it.</p>
 */
final class GlTarget {

    private static final int MOST_SAMPLES = 16;
    private static final int FEWEST_SAMPLES = 2;

    private final GlContext context;
    private final int framebuffer;
    private final int colour;
    /** The depth buffer of the first framebuffer, 0 while there is none. */
    private int depth;
    /** Whether the framebuffers have depth buffers. */
    private boolean withDepth;
    private int storageWidth;
    private int storageHeight;
    private int width;
    private int height;
    private IntBuffer pixels;
    /** The framebuffer with samples, its colour buffer and its depth buffer, 0 while there is none. */
    private int sampledFramebuffer;
    private int sampledColour;
    private int sampledDepth;
    private int sampledWidth;
    private int sampledHeight;
    /** The number of samples the second framebuffer was made for, and the one the driver gave it. */
    private int wantedSamples;
    private int samples;
    private boolean fewerSamplesLogged;
    private boolean closed;

    GlTarget(GlContext context) {
        context.check();
        this.context = context;
        framebuffer = GL33C.glGenFramebuffers();
        colour = GL33C.glGenRenderbuffers();
    }

    /**
     * Binds it without anti aliasing, see {@link #bind(int, int, int, boolean)}.
     */
    void bind(int width, int height) {
        bind(width, height, 0);
    }

    /**
     * Binds it without a depth buffer, see {@link #bind(int, int, int, boolean)}.
     */
    void bind(int width, int height, int wantedSamples) {
        bind(width, height, wantedSamples, false);
    }

    /**
     * Makes this framebuffer the one that is drawn to, with a viewport of the given size. What it holds is undefined, so
     * clear it first. A clear covers the whole storage, which can be larger than the viewport. Call this for each
     * picture, also when nothing changed.
     *
     * @param wantedSamples the wanted samples per pixel, which {@link #samples()} tells the outcome of. If the driver has
     *         no memory for them, it is tried with fewer, down to none.
     * @param wantedDepth whether the picture needs a depth buffer.
     * @throws IllegalStateException when the driver has no framebuffer of this size.
     */
    void bind(int width, int height, int wantedSamples, boolean wantedDepth) {
        check();
        if (width < 1 || height < 1) throw new IllegalArgumentException("No picture is " + width + "x" + height + ".");
        GL33C.glBindFramebuffer(GL33C.GL_FRAMEBUFFER, framebuffer);
        boolean otherDepth = wantedDepth != withDepth;
        withDepth = wantedDepth;
        if (otherDepth || width > storageWidth || height > storageHeight)
            allocate(Math.max(width, storageWidth), Math.max(height, storageHeight));
        int count = Math.multiplyExact(width, height);
        if (pixels == null || pixels.capacity() < count) {
            freePixels();
            pixels = MemoryUtil.memAllocInt(count);
        }
        prepareSamples(width, height, usableSamples(wantedSamples, context.maxSamples()), otherDepth);
        GL33C.glBindFramebuffer(GL33C.GL_FRAMEBUFFER, samples == 0 ? framebuffer : sampledFramebuffer);
        GL33C.glViewport(0, 0, width, height);
        this.width = width;
        this.height = height;
    }

    private void allocate(int newWidth, int newHeight) {
        storageWidth = 0;
        storageHeight = 0;
        GL33C.glBindRenderbuffer(GL33C.GL_RENDERBUFFER, colour);
        GL33C.glRenderbufferStorage(GL33C.GL_RENDERBUFFER, GL33C.GL_RGBA8, newWidth, newHeight);
        GL33C.glFramebufferRenderbuffer(GL33C.GL_FRAMEBUFFER, GL33C.GL_COLOR_ATTACHMENT0, GL33C.GL_RENDERBUFFER, colour);
        // Deleting a buffer also takes it out of the framebuffer that is bound.
        GL33C.glDeleteRenderbuffers(depth);
        depth = 0;
        if (withDepth) {
            depth = GL33C.glGenRenderbuffers();
            GL33C.glBindRenderbuffer(GL33C.GL_RENDERBUFFER, depth);
            GL33C.glRenderbufferStorage(GL33C.GL_RENDERBUFFER, GL33C.GL_DEPTH_COMPONENT24, newWidth, newHeight);
            GL33C.glFramebufferRenderbuffer(GL33C.GL_FRAMEBUFFER, GL33C.GL_DEPTH_ATTACHMENT, GL33C.GL_RENDERBUFFER,
                    depth);
        }
        checkError("A framebuffer of " + newWidth + "x" + newHeight);
        int status = GL33C.glCheckFramebufferStatus(GL33C.GL_FRAMEBUFFER);
        if (status != GL33C.GL_FRAMEBUFFER_COMPLETE)
            throw new IllegalStateException("The driver refuses a framebuffer of " + newWidth + "x" + newHeight
                    + " (status 0x" + Integer.toHexString(status) + ").");
        storageWidth = newWidth;
        storageHeight = newHeight;
    }

    /**
     * The samples per pixel to use when {@code wanted} are asked for and the driver has {@code most}: 16, 8, 4, 2 or 0,
     * whichever is the highest that is not more than either.
     */
    static int usableSamples(int wanted, int most) {
        for (int count = MOST_SAMPLES; count >= FEWEST_SAMPLES; count /= 2)
            if (count <= wanted && count <= most) return count;
        return 0;
    }

    /**
     * Makes sure that the second framebuffer is large enough and has this number of samples, or is gone if it is 0. What
     * did not fit into the memory is not tried again before the picture gets larger or the number changes.
     *
     * @param otherDepth whether it has a depth buffer and should not, or the other way round.
     */
    private void prepareSamples(int width, int height, int count, boolean otherDepth) {
        if (count == 0) {
            freeSamples();
            return;
        }
        boolean sameCount = count == wantedSamples;
        if (sameCount && !otherDepth && width <= sampledWidth && height <= sampledHeight) return;
        int newWidth = sameCount ? Math.max(width, sampledWidth) : width;
        int newHeight = sameCount ? Math.max(height, sampledHeight) : height;
        freeSamples();
        wantedSamples = count;
        sampledWidth = newWidth;
        sampledHeight = newHeight;
        int tried = count;
        while (tried >= FEWEST_SAMPLES && !allocateSamples(tried)) tried /= 2;
        if (samples >= count || fewerSamplesLogged) return;
        fewerSamplesLogged = true;
        System.err.println("The driver has no framebuffer of " + newWidth + "x" + newHeight + " with " + count
                + " samples per pixel, using " + samples + ".");
    }

    private boolean allocateSamples(int count) {
        sampledFramebuffer = GL33C.glGenFramebuffers();
        sampledColour = GL33C.glGenRenderbuffers();
        GL33C.glBindFramebuffer(GL33C.GL_FRAMEBUFFER, sampledFramebuffer);
        GL33C.glBindRenderbuffer(GL33C.GL_RENDERBUFFER, sampledColour);
        GL33C.glRenderbufferStorageMultisample(GL33C.GL_RENDERBUFFER, count, GL33C.GL_RGBA8, sampledWidth, sampledHeight);
        GL33C.glFramebufferRenderbuffer(GL33C.GL_FRAMEBUFFER, GL33C.GL_COLOR_ATTACHMENT0, GL33C.GL_RENDERBUFFER,
                sampledColour);
        if (withDepth) {
            sampledDepth = GL33C.glGenRenderbuffers();
            GL33C.glBindRenderbuffer(GL33C.GL_RENDERBUFFER, sampledDepth);
            GL33C.glRenderbufferStorageMultisample(GL33C.GL_RENDERBUFFER, count, GL33C.GL_DEPTH_COMPONENT24, sampledWidth,
                    sampledHeight);
            GL33C.glFramebufferRenderbuffer(GL33C.GL_FRAMEBUFFER, GL33C.GL_DEPTH_ATTACHMENT, GL33C.GL_RENDERBUFFER,
                    sampledDepth);
        }
        if (GL33C.glGetError() == GL33C.GL_NO_ERROR
                && GL33C.glCheckFramebufferStatus(GL33C.GL_FRAMEBUFFER) == GL33C.GL_FRAMEBUFFER_COMPLETE) {
            samples = GL33C.glGetRenderbufferParameteri(GL33C.GL_RENDERBUFFER, GL33C.GL_RENDERBUFFER_SAMPLES);
            return true;
        }
        deleteSamples();
        return false;
    }

    /** The memory is only given back once the framebuffer is gone too. Deleting 0 does nothing. */
    private void deleteSamples() {
        GL33C.glDeleteFramebuffers(sampledFramebuffer);
        GL33C.glDeleteRenderbuffers(sampledColour);
        GL33C.glDeleteRenderbuffers(sampledDepth);
        sampledFramebuffer = 0;
        sampledColour = 0;
        sampledDepth = 0;
        samples = 0;
    }

    private void freeSamples() {
        deleteSamples();
        wantedSamples = 0;
        sampledWidth = 0;
        sampledHeight = 0;
    }

    /**
     * The samples per pixel of the last {@link #bind}, as the driver reports them, which can be more than were asked for.
     * 0 without anti aliasing.
     */
    int samples() {
        return samples;
    }

    /**
     * Waits until everything drawn so far is finished and copies the picture of the last {@link #bind} into
     * {@code target} as 0xRRGGBB with a top byte of 0, the client's top row first. The rest of {@code target} stays as
     * it is. Also answers the messages of the context's hidden window.
     *
     * @throws IllegalStateException when OpenGL reports an error, from here or from the drawing before.
     */
    void read(int[] target) {
        check();
        int count = width * height;
        if (count == 0) throw new IllegalStateException("Nothing was bound yet.");
        if (target.length < count)
            throw new IllegalArgumentException(target.length + " pixels do not hold " + width + "x" + height + ".");
        if (samples > 0) {
            GL33C.glBindFramebuffer(GL33C.GL_READ_FRAMEBUFFER, sampledFramebuffer);
            GL33C.glBindFramebuffer(GL33C.GL_DRAW_FRAMEBUFFER, framebuffer);
            GL33C.glBlitFramebuffer(0, 0, width, height, 0, 0, width, height, GL33C.GL_COLOR_BUFFER_BIT, GL33C.GL_NEAREST);
        }
        GL33C.glBindFramebuffer(GL33C.GL_READ_FRAMEBUFFER, framebuffer);
        GL33C.glReadPixels(0, 0, width, height, GL33C.GL_BGRA, GL33C.GL_UNSIGNED_INT_8_8_8_8_REV, pixels.clear());
        checkError("The picture");
        for (int start = 0; start < count; start += width) {
            pixels.get(start, target, start, width);
            for (int index = start; index < start + width; index++) target[index] &= 0xffffff;
        }
        context.answerMessages();
    }

    private void check() {
        context.check();
        if (closed) throw new IllegalStateException("The framebuffer is closed.");
    }

    /**
     * Throws an {@link IllegalStateException} when OpenGL has reported an error since the last check.
     */
    static void checkError(String what) {
        int error = GL33C.glGetError();
        if (error != GL33C.GL_NO_ERROR)
            throw new IllegalStateException(what + " failed with OpenGL error 0x" + Integer.toHexString(error) + ".");
    }

    private void freePixels() {
        IntBuffer old = pixels;
        pixels = null;
        MemoryUtil.memFree(old);
    }

    /**
     * Frees both framebuffers and the memory for reading them. Does nothing the second time.
     */
    void close() {
        context.check();
        if (closed) return;
        closed = true;
        freePixels();
        freeSamples();
        GL33C.glDeleteFramebuffers(framebuffer);
        GL33C.glDeleteRenderbuffers(colour);
        GL33C.glDeleteRenderbuffers(depth);
    }
}
