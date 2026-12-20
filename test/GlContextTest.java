import java.io.File;
import java.lang.management.ManagementFactory;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Random;
import java.util.stream.Stream;

import org.lwjgl.glfw.GLFW;
import org.lwjgl.opengl.GL33C;

/**
 * Verifies the hidden OpenGL context and the framebuffer that is read back: exact colours and row order at several
 * sizes, memory over many sizes and many contexts, use from a wrong thread, and the message when LWJGL or its native
 * libraries are missing. Prints what the driver reports and how long reading back takes. Needs a GPU, see
 * {@link GpuTests}.
 */
public final class GlContextTest {

    private static final int[][] SIZES = {{1, 1}, {512, 334}, {1210, 833}, {3840, 2160}};
    private static final int SENTINEL = 0x5a5a5a5a;
    private static final long MEGABYTE = 1 << 20;
    /** The argument of the process that runs without some of the libraries. */
    private static final String REFUSED = "refused";

    public static void main(String[] args) throws Exception {
        if (args.length == 1 && args[0].equals(REFUSED)) {
            refused();
            return;
        }
        boolean ran = GpuTests.run("GlContextTest", () -> {
            drawing();
            ownership();
            sizeChanges();
            reopening();
            missingLibraries();
        });
        if (ran) System.out.println("GlContextTest passed");
    }

    private static void drawing() {
        GlContext context = GlContext.open();
        try {
            Thread thread = Thread.currentThread();
            System.out.println("Thread: " + thread.getName() + ", priority " + thread.getPriority());
            System.out.println("GL_VENDOR: " + context.vendor());
            System.out.println("GL_RENDERER: " + context.renderer());
            System.out.println("GL_VERSION: " + context.version());
            System.out.println("GL_MAX_SAMPLES: " + context.maxSamples());
            System.out.println("GLFW: " + GLFW.glfwGetVersionString());
            System.out.println("Verdict: " + GpuSupport.classify(context.vendor(), context.renderer(),
                    context.version(), System.getProperty("os.name")));
            check(!context.vendor().isBlank() && !context.renderer().isBlank() && !context.version().isBlank(),
                    "the driver names itself");
            check(context.maxSamples() >= 4, "OpenGL 3.3 has at least 4 samples, this is " + context.maxSamples());
            check(GL33C.glGetInteger(GL33C.GL_VERTEX_ARRAY_BINDING) != 0, "a vertex array is bound");
            check((GL33C.glGetInteger(GL33C.GL_CONTEXT_PROFILE_MASK) & GL33C.GL_CONTEXT_CORE_PROFILE_BIT) != 0,
                    "the context has the core profile");
            GlTarget target = new GlTarget(context);
            for (int[] size : SIZES) {
                colours(target, size[0], size[1]);
                quadrants(target, size[0], size[1]);
            }
            // The storage is now 3840x2160, so these are drawn into a corner of it.
            for (int[] size : new int[][] {{512, 334}, {1210, 833}, {1, 2160}, {3840, 1}})
                quadrants(target, size[0], size[1]);
            refusals(target);
            for (int[] size : new int[][] {{1210, 833}, {3840, 2160}}) timing(target, size[0], size[1]);
            target.close();
        } finally {
            context.close();
        }
    }

    /** Every byte of a colour is different, so a swapped channel is seen. The alpha of the clear is never returned. */
    private static void colours(GlTarget target, int width, int height) {
        int[] pixels = new int[width * height + 3];
        for (int alpha = 0; alpha <= 1; alpha++) {
            for (int rgb : new int[] {0x123456, 0x000000, 0xffffff, 0x010203, 0xfefdfc, 0x7f8081}) {
                Arrays.fill(pixels, SENTINEL);
                target.bind(width, height);
                clear(rgb, alpha);
                target.read(pixels);
                for (int index = 0; index < width * height; index++)
                    check(pixels[index] == rgb, "a clear to " + Integer.toHexString(rgb) + " with alpha " + alpha + " at "
                            + width + "x" + height + " reads back " + Integer.toHexString(pixels[index]) + " at " + index);
                for (int index = width * height; index < pixels.length; index++)
                    check(pixels[index] == SENTINEL, "nothing is written behind the picture");
            }
        }
    }

    /** The bottom of OpenGL's viewport is the client's top, and its left is the client's left. */
    private static void quadrants(GlTarget target, int width, int height) {
        int splitX = width / 2;
        int splitY = height / 2;
        int[][] areas = {{0, 0, splitX, splitY, 0xff0000}, {splitX, 0, width - splitX, splitY, 0x00ff00},
                {0, splitY, splitX, height - splitY, 0x0000ff},
                {splitX, splitY, width - splitX, height - splitY, 0xffff00}};
        target.bind(width, height);
        clear(0x808080, 1);
        GL33C.glEnable(GL33C.GL_SCISSOR_TEST);
        for (int[] area : areas) {
            GL33C.glScissor(area[0], area[1], area[2], area[3]);
            clear(area[4], 1);
        }
        GL33C.glDisable(GL33C.GL_SCISSOR_TEST);
        int[] pixels = new int[width * height];
        target.read(pixels);
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                int expected = areas[(y < splitY ? 0 : 2) + (x < splitX ? 0 : 1)][4];
                check(pixels[y * width + x] == expected, "the client's pixel " + x + "," + y + " of " + width + "x"
                        + height + " is " + Integer.toHexString(pixels[y * width + x]) + " instead of "
                        + Integer.toHexString(expected));
            }
        }
    }

    private static void refusals(GlTarget target) {
        target.bind(512, 334);
        refused("a target that is too small", IllegalArgumentException.class, () -> target.read(new int[512 * 334 - 1]));
        refused("an empty picture", IllegalArgumentException.class, () -> target.bind(0, 334));
        int tooWide = GL33C.glGetInteger(GL33C.GL_MAX_RENDERBUFFER_SIZE) + 1;
        refused("a picture wider than the driver allows", IllegalStateException.class, () -> target.bind(tooWide, 1));
        colours(target, 512, 334);
        GL33C.glEnable(-1);
        refused("an error from the drawing before", IllegalStateException.class, () -> target.read(new int[512 * 334]));
        colours(target, 512, 334);
    }

    private static void timing(GlTarget target, int width, int height) {
        int[] pixels = new int[width * height];
        int warmup = 200;
        long[] times = new long[300];
        for (int run = -warmup; run < times.length; run++) {
            target.bind(width, height);
            clear(run & 0xff, 1);
            GL33C.glFinish();
            long started = System.nanoTime();
            target.read(pixels);
            if (run >= 0) times[run] = System.nanoTime() - started;
            check(pixels[pixels.length - 1] == (run & 0xff), "every picture is the newest one");
        }
        Arrays.sort(times);
        System.out.printf("Readback of %dx%d: median %.2f ms, 99%% under %.2f ms%n", width, height,
                times[times.length / 2] / 1e6, times[times.length * 99 / 100] / 1e6);
    }

    /** A wrong call is an exception. Without the check it would end the whole process. */
    private static void ownership() throws Exception {
        GlContext context = GlContext.open();
        GlTarget target = new GlTarget(context);
        target.bind(4, 4);
        refused("a second context", IllegalStateException.class, GlContext::open);
        Throwable[] failure = new Throwable[1];
        Thread stranger = new Thread(() -> {
            try {
                refused("bind on another thread", IllegalStateException.class, () -> target.bind(4, 4));
                refused("read on another thread", IllegalStateException.class, () -> target.read(new int[16]));
                refused("closing the target on another thread", IllegalStateException.class, target::close);
                refused("closing the context on another thread", IllegalStateException.class, context::close);
            } catch (Throwable thrown) {
                failure[0] = thrown;
            }
        }, "stranger");
        stranger.start();
        stranger.join();
        if (failure[0] != null) throw new AssertionError("calls from another thread", failure[0]);
        colours(target, 4, 4);
        target.close();
        target.close();
        refused("bind after closing the target", IllegalStateException.class, () -> target.bind(4, 4));
        refused("read after closing the target", IllegalStateException.class, () -> target.read(new int[16]));
        check(GL33C.glGetError() == GL33C.GL_NO_ERROR, "a refused call does not reach OpenGL");
        context.close();
        context.close();
        nothingOpen();
        refused("bind after closing the context", IllegalStateException.class, () -> target.bind(4, 4));
        refused("a target in a closed context", IllegalStateException.class, () -> new GlTarget(context));
    }

    /**
     * The first changes grow the storage with each step, as dragging a window larger does, which is where an old buffer
     * could be left behind. The driver keeps some memory of its own, so the first rounds do not count.
     */
    private static void sizeChanges() {
        GlContext context = GlContext.open();
        try {
            int[] pixels = new int[1920 * 1080];
            for (int round = 0; round < 3; round++) changeSizes(context, pixels);
            long before = nativeMemory();
            StringBuilder steps = new StringBuilder();
            long most = 0;
            for (int round = 0; round < 4; round++) {
                changeSizes(context, pixels);
                long grown = nativeMemory() - before;
                most = Math.max(most, grown);
                steps.append(round == 0 ? "" : ", ").append(grown / MEGABYTE);
            }
            System.out.println("Memory after each further 200 size changes, in MB above the start: " + steps);
            check(most < 16 * MEGABYTE, "200 size changes keep the memory: " + most / MEGABYTE + " MB more");
        } finally {
            context.close();
        }
    }

    private static void changeSizes(GlContext context, int[] pixels) {
        GlTarget target = new GlTarget(context);
        Random random = new Random(42);
        for (int change = 0; change < 200; change++) {
            int width = change < 100 ? 930 + change * 10 : 1 + random.nextInt(1920);
            int height = change < 100 ? 585 + change * 5 : 1 + random.nextInt(1080);
            target.bind(width, height);
            clear(change, 1);
            target.read(pixels);
            check(pixels[0] == change && pixels[width * height - 1] == change, "size change " + change + " reads back");
        }
        target.close();
    }

    private static void reopening() {
        long[] memory = new long[10];
        for (int round = 0; round < memory.length; round++) {
            GlContext context = GlContext.open();
            GlTarget target = new GlTarget(context);
            colours(target, 64, 48);
            target.close();
            context.close();
            memory[round] = nativeMemory();
        }
        long grown = memory[9] - memory[1];
        System.out.println("Opened and closed 10 times, " + grown / MEGABYTE + " MB more after the last than the second");
    }

    /**
     * Each case runs in its own process, because a class that failed to load stays broken in this one, and unpacks the
     * libraries it still has to its own folder. Otherwise LWJGL finds the missing ones where an earlier run left them.
     */
    private static void missingLibraries() throws Exception {
        List<String> classpath = List.of(System.getProperty("java.class.path").split(File.pathSeparator));
        if (classpath.stream().noneMatch(entry -> Path.of(entry).getFileName().toString().contains("-natives-"))) {
            System.out.println("Missing libraries not checked, they are not in jars of their own on this classpath");
            return;
        }
        String[] cases = {"lwjgl-\\d.*-natives-.*", "lwjgl-glfw-.*-natives-.*", "lwjgl-opengl-.*-natives-.*",
                ".*-natives-.*", "lwjgl-.*"};
        Process[] processes = new Process[cases.length];
        Path unpacked = Files.createTempDirectory("luna-gl-context-test-");
        try {
            for (int index = 0; index < cases.length; index++) {
                String missing = cases[index];
                List<String> left = classpath.stream()
                        .filter(entry -> !Path.of(entry).getFileName().toString().matches(missing)).toList();
                check(left.size() < classpath.size(), missing + " names a library");
                Path folder = Files.createDirectory(unpacked.resolve(String.valueOf(index)));
                processes[index] = new ProcessBuilder(
                        Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                        "-Dorg.lwjgl.system.SharedLibraryExtractPath=" + folder,
                        "-cp", String.join(File.pathSeparator, left), "GlContextTest", REFUSED)
                        .redirectError(folder.resolve("errors.txt").toFile()).start();
            }
            for (int index = 0; index < cases.length; index++) {
                String output = new String(processes[index].getInputStream().readAllBytes()).strip();
                boolean passed = processes[index].waitFor() == 0 && output.startsWith("refused: ");
                check(passed, "without " + cases[index] + " the process ends with " + processes[index].exitValue() + ": "
                        + output + Files.readString(unpacked.resolve(String.valueOf(index)).resolve("errors.txt")));
                System.out.println("Without " + cases[index] + " " + output);
            }
        } finally {
            for (Process process : processes) if (process != null) process.destroyForcibly().waitFor();
            try (Stream<Path> files = Files.walk(unpacked)) {
                for (Path file : files.sorted(Comparator.reverseOrder()).toList()) Files.deleteIfExists(file);
            }
        }
    }

    /** Runs in a process without some of the libraries. Trying again must not change the answer into something else. */
    private static void refused() {
        for (int attempt = 0; attempt < 2; attempt++) {
            try {
                GlContext.open();
                throw new AssertionError("a context opened without the library");
            } catch (IllegalStateException expected) {
                check(expected.getCause() instanceof LinkageError, "the cause is kept: " + expected.getCause());
                nothingOpen();
                if (attempt == 0) System.out.println("refused: " + expected.getMessage());
            }
        }
    }

    /** Asks GLFW itself, which has no current context and refuses the question once it is stopped. */
    private static void nothingOpen() {
        long current;
        int error;
        try {
            current = GLFW.glfwGetCurrentContext();
            error = GLFW.glfwGetError(null);
        } catch (LinkageError notLoaded) {
            return;
        }
        check(current == 0 && error == GLFW.GLFW_NOT_INITIALIZED,
                "GLFW is stopped: context " + current + ", error 0x" + Integer.toHexString(error));
    }

    private static void refused(String what, Class<? extends RuntimeException> type, Runnable call) {
        try {
            call.run();
        } catch (RuntimeException expected) {
            check(expected.getClass() == type && expected.getMessage() != null, what + " gives " + expected);
            return;
        }
        throw new AssertionError(what + " was accepted");
    }

    private static void clear(int rgb, float alpha) {
        GL33C.glClearColor((rgb >> 16 & 0xff) / 255f, (rgb >> 8 & 0xff) / 255f, (rgb & 0xff) / 255f, alpha);
        GL33C.glClear(GL33C.GL_COLOR_BUFFER_BIT);
    }

    /**
     * The memory the process has outside the Java heap, where the driver and the buffers for reading back are. Do not
     * collect garbage for it: the process gives a shrunken heap back later than Java reports it.
     */
    private static long nativeMemory() {
        return ((com.sun.management.OperatingSystemMXBean) ManagementFactory.getOperatingSystemMXBean())
                .getCommittedVirtualMemorySize() - Runtime.getRuntime().totalMemory();
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
