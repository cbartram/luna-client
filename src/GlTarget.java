import java.nio.IntBuffer;

import org.lwjgl.opengl.GL33C;
import org.lwjgl.system.MemoryUtil;

/**
 * An offscreen framebuffer with one colour buffer and no depth buffer, and the way back from it into the client's
 * pixels.
 *
 * <p>Nothing is flipped. OpenGL counts rows from the bottom and reads the bottom row first, so what is drawn at the
 * bottom of the viewport is the client's top row: {@code ndc = 2 * position / size - 1} for x and for y.</p>
 *
 * <p>The storage only grows, so a window that changes its size costs an allocation only when it gets larger than ever
 * before. All methods are called on the thread that owns the context, and {@link #close()} before the context is
 * closed.</p>
 */
final class GlTarget {

    private final GlContext context;
    private final int framebuffer;
    private final int colour;
    private int storageWidth;
    private int storageHeight;
    private int width;
    private int height;
    private IntBuffer pixels;
    private boolean closed;

    GlTarget(GlContext context) {
        context.check();
        this.context = context;
        framebuffer = GL33C.glGenFramebuffers();
        colour = GL33C.glGenRenderbuffers();
    }

    /**
     * Makes this framebuffer the one that is drawn to, with a viewport of the given size. What it holds is undefined, so
     * clear it first. A clear covers the whole storage, which can be larger than the viewport.
     *
     * @throws IllegalStateException when the driver has no framebuffer of this size.
     */
    void bind(int width, int height) {
        check();
        if (width < 1 || height < 1) throw new IllegalArgumentException("No picture is " + width + "x" + height + ".");
        GL33C.glBindFramebuffer(GL33C.GL_FRAMEBUFFER, framebuffer);
        if (width > storageWidth || height > storageHeight)
            allocate(Math.max(width, storageWidth), Math.max(height, storageHeight));
        int count = Math.multiplyExact(width, height);
        if (pixels == null || pixels.capacity() < count) {
            freePixels();
            pixels = MemoryUtil.memAllocInt(count);
        }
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
        checkError("A framebuffer of " + newWidth + "x" + newHeight);
        int status = GL33C.glCheckFramebufferStatus(GL33C.GL_FRAMEBUFFER);
        if (status != GL33C.GL_FRAMEBUFFER_COMPLETE)
            throw new IllegalStateException("The driver refuses a framebuffer of " + newWidth + "x" + newHeight
                    + " (status 0x" + Integer.toHexString(status) + ").");
        storageWidth = newWidth;
        storageHeight = newHeight;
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

    private static void checkError(String what) {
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
     * Frees the framebuffer and the memory for reading it. Does nothing the second time.
     */
    void close() {
        context.check();
        if (closed) return;
        closed = true;
        freePixels();
        GL33C.glDeleteFramebuffers(framebuffer);
        GL33C.glDeleteRenderbuffers(colour);
    }
}
