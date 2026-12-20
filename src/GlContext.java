import java.util.concurrent.atomic.AtomicBoolean;

import org.lwjgl.PointerBuffer;
import org.lwjgl.glfw.GLFW;
import org.lwjgl.opengl.GL;
import org.lwjgl.opengl.GL33C;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;

/**
 * An OpenGL 3.3 core context that draws to no window of its own. It belongs to a GLFW window that is never shown, which
 * takes no focus and has no taskbar button.
 *
 * <p>The thread that calls {@link #open()} owns the context, and only it may use the context and close it. In the client
 * that is the game thread. GLFW asks for its windows to be made on the main thread, but only macOS enforces that: in the
 * running client on Windows the game thread opens, uses and closes the context, and the client keeps the focus, its frame
 * rate and its scale. This was not tried on Linux.</p>
 *
 * <p>Windows sends messages to hidden windows too, and only the owner can take them. It counts a window as hung when they
 * wait for more than a few seconds, so the owner has to call {@link #answerMessages()} regularly.
 * {@link GlTarget#read} does so once for each picture.</p>
 *
 * <p>GLFW is started and stopped with the context, so there can be only one at a time.</p>
 */
final class GlContext {

    private static final AtomicBoolean OPEN = new AtomicBoolean();

    private final Thread owner = Thread.currentThread();
    private final long window;
    private final String vendor;
    private final String renderer;
    private final String version;
    private final int maxSamples;
    private boolean closed;

    private GlContext(long window) {
        this.window = window;
        vendor = GL33C.glGetString(GL33C.GL_VENDOR);
        renderer = GL33C.glGetString(GL33C.GL_RENDERER);
        version = GL33C.glGetString(GL33C.GL_VERSION);
        maxSamples = GL33C.glGetInteger(GL33C.GL_MAX_SAMPLES);
    }

    /**
     * Opens a context on the calling thread and makes it current there, with a vertex array bound, because a core
     * profile has none and cannot draw without one.
     *
     * @throws IllegalStateException when there can be no context, with a readable reason and the cause. Nothing is left
     *         open then.
     */
    static GlContext open() {
        if (!OPEN.compareAndSet(false, true)) throw new IllegalStateException("An OpenGL context is already open.");
        try {
            return start();
        } catch (LinkageError failure) {
            OPEN.set(false);
            throw new IllegalStateException("The OpenGL library does not load: " + failure.getMessage(), failure);
        } catch (RuntimeException | Error failure) {
            OPEN.set(false);
            throw new IllegalStateException("OpenGL does not start: " + failure.getMessage(), failure);
        }
    }

    private static GlContext start() {
        if (!GLFW.glfwInit()) throw new IllegalStateException(glfwError());
        long window = MemoryUtil.NULL;
        try {
            GLFW.glfwDefaultWindowHints();
            GLFW.glfwWindowHint(GLFW.GLFW_VISIBLE, GLFW.GLFW_FALSE);
            GLFW.glfwWindowHint(GLFW.GLFW_FOCUSED, GLFW.GLFW_FALSE);
            GLFW.glfwWindowHint(GLFW.GLFW_CONTEXT_VERSION_MAJOR, 3);
            GLFW.glfwWindowHint(GLFW.GLFW_CONTEXT_VERSION_MINOR, 3);
            GLFW.glfwWindowHint(GLFW.GLFW_OPENGL_PROFILE, GLFW.GLFW_OPENGL_CORE_PROFILE);
            GLFW.glfwWindowHint(GLFW.GLFW_DEPTH_BITS, 0);
            GLFW.glfwWindowHint(GLFW.GLFW_STENCIL_BITS, 0);
            window = GLFW.glfwCreateWindow(1, 1, "Luna GPU renderer", MemoryUtil.NULL, MemoryUtil.NULL);
            if (window == MemoryUtil.NULL) throw new IllegalStateException(glfwError());
            GLFW.glfwMakeContextCurrent(window);
            if (GLFW.glfwGetCurrentContext() != window) throw new IllegalStateException(glfwError());
            if (!GL.createCapabilities().OpenGL33) throw new IllegalStateException("The driver has no OpenGL 3.3.");
            GL33C.glBindVertexArray(GL33C.glGenVertexArrays());
            return new GlContext(window);
        } catch (RuntimeException | Error failure) {
            try {
                stop(window);
            } catch (RuntimeException | Error second) {
                failure.addSuppressed(second);
            }
            throw failure;
        }
    }

    /**
     * Destroying the window also destroys the context and everything made in it. GLFW comes first, because the other
     * call fails when it was the OpenGL part of the library that did not load.
     */
    private static void stop(long window) {
        if (window != MemoryUtil.NULL) GLFW.glfwDestroyWindow(window);
        GLFW.glfwTerminate();
        GL.setCapabilities(null);
    }

    private static String glfwError() {
        try (MemoryStack stack = MemoryStack.stackPush()) {
            PointerBuffer description = stack.mallocPointer(1);
            int error = GLFW.glfwGetError(description);
            return error == GLFW.GLFW_NO_ERROR ? "GLFW gives no reason."
                    : MemoryUtil.memUTF8(description.get(0)) + " (GLFW error 0x" + Integer.toHexString(error) + ")";
        }
    }

    /** {@code GL_VENDOR}. */
    String vendor() {
        return vendor;
    }

    /** {@code GL_RENDERER}, the name of the GPU. */
    String renderer() {
        return renderer;
    }

    /** {@code GL_VERSION}, which starts with the version of the context. */
    String version() {
        return version;
    }

    /** {@code GL_MAX_SAMPLES}, the most samples per pixel a renderbuffer can have. */
    int maxSamples() {
        return maxSamples;
    }

    /**
     * Throws an {@link IllegalStateException} unless the caller may use the context. An OpenGL call without a current
     * context ends the whole process, so classes that make such calls check this first.
     */
    void check() {
        if (Thread.currentThread() != owner)
            throw new IllegalStateException("The OpenGL context belongs to thread " + owner.getName() + ".");
        if (closed) throw new IllegalStateException("The OpenGL context is closed.");
    }

    /**
     * Answers the messages Windows has for the hidden window.
     */
    void answerMessages() {
        check();
        GLFW.glfwPollEvents();
    }

    /**
     * Closes the context and frees everything made in it. Does nothing the second time.
     */
    void close() {
        if (closed) return;
        check();
        closed = true;
        try {
            stop(window);
        } finally {
            OPEN.set(false);
        }
    }
}
