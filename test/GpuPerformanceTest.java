import luna.ClientConfigurationFixture;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Verifies what a performance capture says about the GPU renderer: the names and numbers of all stages, that the stages
 * of the GPU are only filled while a capture runs and the GPU draws, and the text that names the GPU, the samples and the
 * triangles. With {@code LUNA_GPU_TEST=1} it also draws with {@link GlBackend}, which has to record them itself, and
 * prints how long they take, see {@link GpuTests}.
 */
public final class GpuPerformanceTest {

    /** In the order of their numbers. Earlier captures have the first fourteen, so those never change. */
    private static final List<String> STAGES = List.of("updates", "scenePreparation", "sceneAndModels", "textures",
            "overlays", "interfaces", "framebufferCopy", "presentationSubmission", "pixelConversion", "canvasUpload",
            "rasterization", "modelProcessing", "visibility", "supersampleResolve", "gpuUpload", "gpuWaitAndReadback",
            "gpuDrawing", "farSceneBuild");
    private static final int[] GPU_STAGES = {ClientPerformance.GPU_UPLOAD, ClientPerformance.GPU_WAIT_AND_READBACK,
            ClientPerformance.GPU_DRAWING};
    private static final String OFF = "; gpu=off; msaa=0; triangles=0";
    private static final int WIDTH = 1210;
    private static final int HEIGHT = 833;
    private static final int FRAMES = 100;

    /** What a capture says about one stage. */
    private record Stage(String name, int samples, double totalMs) { }

    public static void main(String[] args) throws Exception {
        try (ClientConfigurationFixture ignored = ClientConfigurationFixture.install()) {
            stages();
            settingsText();
            GpuTests.run("The part of GpuPerformanceTest that draws", GpuPerformanceTest::drawing);
            System.out.println("GpuPerformanceTest passed");
        }
    }

    private static void stages() {
        check(ClientPerformance.begin(ClientPerformance.GPU_UPLOAD) == 0, "no clock is read without a capture");
        start();
        // Each stage gets another number of samples, so a name at the wrong place is seen.
        for (int stage = 0; stage < STAGES.size(); stage++)
            for (int sample = 0; sample <= stage; sample++) ClientPerformance.addStageNanos(stage, 2_000_000);
        long started = ClientPerformance.begin(ClientPerformance.GPU_UPLOAD);
        check(started != 0, "a capture reads the clock");
        ClientPerformance.end(ClientPerformance.GPU_UPLOAD, started);
        ClientPerformance.stop();
        ClientPerformance.addStageNanos(ClientPerformance.GPU_DRAWING, 1);
        ClientPerformance.end(ClientPerformance.GPU_WAIT_AND_READBACK, started);

        List<Stage> found = captured();
        check(found.stream().map(Stage::name).toList().equals(STAGES), "the stages are " + found);
        for (int stage = 0; stage < STAGES.size(); stage++) {
            int expected = stage + 1 + (stage == ClientPerformance.GPU_UPLOAD ? 1 : 0);
            check(found.get(stage).samples == expected && found.get(stage).totalMs >= 2 * (stage + 1),
                    expected + " samples of stage " + stage + ": " + found.get(stage));
        }
    }

    /** The text says who really draws, whatever the setting is. */
    private static void settingsText() {
        GpuBackend backend = backend();
        try {
            GpuRenderer.setOpener(() -> backend);
            check(NativePerformance.gpuSettings().equals(OFF), "before the first picture: " + NativePerformance.gpuSettings());
            for (int triangles : new int[] {3, 5}) {
                check(draw(triangles), "the GPU draws");
                check(NativePerformance.gpuSettings().equals("; gpu=Fake 9000; msaa=8; triangles=" + triangles),
                        "after a picture: " + NativePerformance.gpuSettings());
            }
            GpuRenderer.prepareFrame(false);
            check(NativePerformance.gpuSettings().equals(OFF), "turned off: " + NativePerformance.gpuSettings());
            check(draw(2) && NativePerformance.gpuSettings().endsWith("triangles=2"), "turned on again");
            GpuRenderer.disable("The driver is gone.");
            check(!draw(2) && NativePerformance.gpuSettings().equals(OFF),
                    "after a failure the setting is still on, but the software draws: " + NativePerformance.gpuSettings());
        } finally {
            GpuRenderer.setBackend(null);
        }
    }

    /** A world pass of that many small flat triangles. */
    private static boolean draw(int triangles) {
        return GpuRenderer.render(new int[WIDTH * HEIGHT], WIDTH, HEIGHT, 8, false, new GpuCamera(), () -> {
            for (int triangle = 0; triangle < triangles; triangle++)
                check(GpuRenderer.flat(10, 20, 20, 10 + triangle, triangle, 20 + triangle, 0x336699), "it is recorded");
        });
    }

    /** A backend that draws nothing and uses eight samples. */
    private static GpuBackend backend() {
        return (GpuBackend) Proxy.newProxyInstance(GpuPerformanceTest.class.getClassLoader(),
                new Class<?>[] {GpuBackend.class}, (proxy, method, arguments) -> switch (method.getName()) {
                    case "vendor" -> "NVIDIA Corporation";
                    case "renderer" -> "Fake 9000";
                    case "version" -> "3.3.0";
                    case "maxSamples" -> 16;
                    case "samplesInUse" -> 8;
                    default -> null;
                });
    }

    /** The real backend fills its stages once for each picture, and only during a capture. */
    private static void drawing() {
        GpuTriangleStream stream = new GpuTriangleStream();
        for (int triangle = 0; triangle < 50_000; triangle++) {
            int x = triangle * 7 % WIDTH;
            int y = triangle * 13 % HEIGHT;
            stream.flat(y, y + 12, y + 9, x, x + 3, x + 14, triangle * 331 & 0xffffff, 0);
        }
        int[] target = new int[WIDTH * HEIGHT];
        GlBackend backend = new GlBackend();
        try {
            for (int samples : new int[] {0, 4, 16}) {
                draw(backend, stream, samples, target);
                int[] expected = target.clone();
                start();
                draw(backend, stream, samples, target);
                ClientPerformance.stop();
                // These must not count.
                draw(backend, stream, samples, target);
                check(java.util.Arrays.equals(target, expected), "a capture does not change the picture");
                List<Stage> found = captured();
                for (int stage : GPU_STAGES)
                    check(found.get(stage).samples == FRAMES && found.get(stage).totalMs > 0, "one sample for each of "
                            + FRAMES + " pictures: " + found.get(stage));
                double upload = found.get(ClientPerformance.GPU_UPLOAD).totalMs;
                double readback = found.get(ClientPerformance.GPU_WAIT_AND_READBACK).totalMs;
                double drawing = found.get(ClientPerformance.GPU_DRAWING).totalMs;
                System.out.printf(Locale.ROOT, "%d triangles at %dx%d with %d samples: upload %.2f ms, wait and readback "
                        + "%.2f ms, of which the GPU may have drawn for %.2f ms%n", stream.triangles(), WIDTH, HEIGHT,
                        backend.samplesInUse(), upload / FRAMES, readback / FRAMES, drawing / FRAMES);
                // The GPU draws after the upload began and before the readback ended. 2% for two clocks.
                check(drawing <= (upload + readback) * 1.02, "the GPU draws while the game thread uploads and waits");
            }
            start();
            ClientPerformance.stop();
            draw(backend, stream, 4, target);
            for (int stage : GPU_STAGES) check(captured().get(stage).samples == 0, "nothing is recorded after a capture");
        } finally {
            backend.close();
        }
    }

    private static void draw(GlBackend backend, GpuTriangleStream stream, int samples, int[] target) {
        for (int frame = 0; frame < FRAMES; frame++)
            backend.draw(stream, WIDTH, HEIGHT, samples, false, WIDTH / 2, HEIGHT / 2, 512, new GpuCamera(), target);
    }

    private static void start() {
        ClientPerformance.start(60, "GpuPerformanceTest", 60, "", "");
    }

    /** The stages of the last capture in the order the report has them. */
    private static List<Stage> captured() {
        String json = ClientPerformance.json();
        String stages = json.substring(json.indexOf("\"stages\":{"), json.indexOf("\"rawMs\""));
        Matcher matcher = Pattern.compile("\"(\\w+)\":\\{\"samples\":(\\d+),.*?\"totalMs\":([0-9.E-]+)").matcher(stages);
        List<Stage> found = new ArrayList<>();
        while (matcher.find())
            found.add(new Stage(matcher.group(1), Integer.parseInt(matcher.group(2)), Double.parseDouble(matcher.group(3))));
        return found;
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
