import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.PrintStream;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import java.util.stream.Stream;

import luna.ClientConfigurationFixture;

/**
 * Verifies the world pass on the GPU and the way back to the software, with the client's own methods, a whole
 * {@link SceneGraph} and a backend that only counts: the same models and tiles are under the mouse in both, only the
 * fillers write to the screen, and after a failure at any point the frame is complete. Also checks when the backend is
 * opened and closed, and in processes of their own that the client loads nothing of LWJGL while the setting is off and
 * keeps drawing without the library. Needs no GPU.
 */
public final class GpuWorldPassTest {

    private static final int SENTINEL = 0x5a5a5a;
    private static final int PICTURE = 0x123456;
    private static final int WATER = 17;
    /** The fixed layout's game view, and a resizable one. */
    private static final int[][] SIZES = {{512, 334}, {1210, 833}};
    private static final int CAMERA_X = 52 * 128 + 64;
    private static final int CAMERA_Y = 45 * 128;
    private static final int CAMERA_HEIGHT = -1100;
    private static final int PITCH = 383;
    /** The arguments of the processes that draw with the client's own backend. */
    private static final String SETTING_OFF = "off";
    private static final String NO_LIBRARY = "no-library";

    private static final Saboteur saboteur = new Saboteur();
    private static Game game;
    private static SceneGraph scene;
    private static JagImageProducer viewport;
    private static int[] offsets;

    public static void main(String[] args) throws Exception {
        try (ClientConfigurationFixture fixture = ClientConfigurationFixture.install()) {
            world();
            if (args.length == 1) {
                child(args[0]);
                return;
            }
            try {
                for (int[] size : SIZES) {
                    resize(size[0], size[1]);
                    picking();
                    untouchedScreen();
                    for (int supersample = 1; supersample <= 2; supersample++) {
                        SceneSupersampler.setFactor(supersample);
                        failures();
                    }
                    SceneSupersampler.setFactor(1);
                }
                settings();
                drivers();
                messages();
                lostConnection();
                closingFailures();
            } finally {
                GpuRenderer.setBackend(null);
                SceneSupersampler.setFactor(1);
                ParallelRasterizer.shutdown();
            }
            processes();
        }
        System.out.println("GpuWorldPassTest passed");
    }

    /** The grid reaches past all four edges, where the client also asks for the models under the mouse. */
    private static void picking() {
        int width = viewport.width;
        int height = viewport.height;
        FakeBackend backend = new FakeBackend();
        GpuRenderer.setOpener(() -> backend);
        Set<Long> tiles = new HashSet<>();
        Set<Integer> models = new HashSet<>();
        int edges = 0;
        // Points in the view without a tile, because they lie exactly on the line between two.
        int between = 0;
        int points = 0;
        int triangles = 0;
        for (int x : line(width)) {
            for (int y : line(height)) {
                client.settings.gpuRenderer = false;
                check(!draw(x, y), "the setting is off");
                Picks software = Picks.current();
                client.settings.gpuRenderer = true;
                check(draw(x, y), "the GPU draws");
                Picks gpu = Picks.current();
                if (points == 0) triangles = backend.triangles;
                check(backend.triangles == triangles, "the mouse does not change what is drawn: " + backend.triangles
                        + " triangles instead of " + triangles);
                check(gpu.equals(software), "at " + x + "," + y + " of " + width + "x" + height + " the software finds "
                        + software + " and the GPU " + gpu);
                boolean inside = x >= 0 && y >= 0 && x < width && y < height;
                if (inside && software.tileX == -1) between++;
                if (inside && (x == 0 || y == 0 || x == width - 1 || y == height - 1)) edges++;
                tiles.add((long) software.tileX << 32 | software.tileY);
                models.addAll(software.models);
                points++;
            }
        }
        check(backend.pictures == points && triangles > 1000, "every frame reached the backend: " + backend.pictures
                + " frames of " + triangles + " triangles");
        check(tiles.size() > 100 && models.size() >= 5 && edges > 60, "the points differ: " + tiles.size() + " tiles, "
                + models.size() + " models, " + edges + " points on an edge");
        check(between < 5, "the ground covers the view: " + between + " points have no tile");
        System.out.println("Picking at " + width + "x" + height + ": the same at " + points + " points, " + edges
                + " of them on an edge, over " + tiles.size() + " tiles and " + models.size() + " models");
    }

    private static int[] line(int length) {
        int[] near = {-30, -1, 0, 1, 2};
        int[] line = new int[21];
        for (int index = 0; index < near.length; index++) {
            line[index] = near[index];
            line[line.length - 1 - index] = length - 1 - near[index];
        }
        for (int index = near.length; index < line.length - near.length; index++)
            line[index] = length * (index - near.length + 1) / 12;
        return line;
    }

    /** The client clears the screen only for the software, so a write past the fillers would show here. */
    private static void untouchedScreen() {
        FakeBackend backend = new FakeBackend();
        GpuRenderer.setOpener(() -> backend);
        bind(viewport.width / 2, viewport.height / 2);
        Arrays.fill(viewport.pixels, SENTINEL);
        check(GpuRenderer.render(viewport.pixels, viewport.width, viewport.height, 4, false, new GpuCamera(), () -> {
            traverse();
            check(Arrays.stream(viewport.pixels).allMatch(pixel -> pixel == SENTINEL), "the pass leaves the screen alone");
        }), "the GPU draws: " + GpuRenderer.status());
        check(Arrays.stream(viewport.pixels).allMatch(pixel -> pixel == PICTURE), "the screen has the backend's picture");
        check(backend.kinds == 7, "flat, Gouraud and textured triangles arrive: " + backend.kinds);
    }

    /** Each failure comes in the first frame and, where that is possible, in a later one. */
    private static void failures() {
        int[][] points = {{viewport.width / 2, viewport.height / 2 - 20}, {0, 0},
                {viewport.width - 1, viewport.height - 1}, modelPoint()};
        Throwable[] failures = {new IllegalStateException("No driver\n  for this GPU."),
                new UnsatisfiedLinkError("no lwjgl"), new NoClassDefFoundError("org/lwjgl/opengl/GL33C"),
                new OutOfMemoryError("Cannot reserve memory"), new StackOverflowError(), new AssertionError("wrong"),
                new ArrayIndexOutOfBoundsException(50)};
        for (int[] point : points) {
            for (Throwable failure : failures) {
                failure("opening with " + failure, failure, point, 0, () -> {
                    throw sneaky(failure);
                }, null, () -> {
                });
                for (int before : new int[] {0, 2}) {
                    FakeBackend end = new FakeBackend();
                    failure("the end with " + failure, failure, point, before, () -> end, end, () -> end.failure = failure);
                    if (!(failure instanceof Error)) continue;
                    // The scene swallows the exceptions of its models, so only an error leaves the traversal.
                    FakeBackend middle = new FakeBackend();
                    failure("the traversal with " + failure, failure, point, before, () -> middle, middle,
                            () -> saboteur.failure = failure);
                }
            }
            for (int before : new int[] {0, 2}) {
                FakeBackend recording = new FakeBackend();
                failure("recording a texture that does not exist", new ArrayIndexOutOfBoundsException(), point, before,
                        () -> recording, recording, () -> saboteur.badTexture = true);
            }
            FakeBackend speechless = new FakeBackend();
            speechless.vendorFailure = new IllegalStateException("no words");
            failure("asking the driver", speechless.vendorFailure, point, 0, () -> speechless, speechless, () -> {
            });
        }
    }

    /**
     * Lets the GPU draw some frames, then fail, and compares the frame of the failure and the next ones with those of a
     * client that never used the GPU.
     */
    private static void failure(String what, Throwable expected, int[] mouse, int framesBefore,
            Supplier<GpuBackend> opener, FakeBackend backend, Runnable sabotage) {
        String when = what + " at " + mouse[0] + "," + mouse[1] + " after " + framesBefore
                + " frames with supersampling " + SceneSupersampler.factor();
        client.settings.gpuRenderer = false;
        check(!draw(mouse[0], mouse[1]), "the setting is off");
        int[] picture = viewport.pixels.clone();
        Picks picks = Picks.current();
        check(Arrays.stream(picture).filter(pixel -> pixel != 0).count() > picture.length * 99L / 100,
                "the world fills the view");

        int[] opened = new int[1];
        GpuRenderer.setOpener(() -> {
            opened[0]++;
            return opener.get();
        });
        client.settings.gpuRenderer = true;
        List<String> lines = errorsOf(() -> {
            for (int frame = 0; frame < framesBefore; frame++)
                check(draw(mouse[0], mouse[1]), "the GPU draws before " + when);
            sabotage.run();
            for (int frame = 0; frame < 3; frame++) {
                Arrays.fill(viewport.pixels, SENTINEL);
                // The frame of the failure may not disable the renderer before its world pass starts.
                if (frame > 0) GpuRenderer.prepareFrame(true);
                check(!draw(mouse[0], mouse[1]), "the software draws after " + when);
                check(Arrays.equals(viewport.pixels, picture), "frame " + frame + " is complete after " + when);
                check(Picks.current().equals(picks), "frame " + frame + " after " + when + " finds " + Picks.current()
                        + " instead of " + picks);
            }
        });
        saboteur.checkUsed();
        String reason = expected.getMessage() == null ? expected.getClass().getName()
                : expected.getMessage().replace("\n  ", " ");
        check(lines.size() == 1 && lines.get(0).contains(reason), "one line says why after " + when + ": " + lines);
        check(opened[0] == 1 && !GpuRenderer.available(), "the GPU is not tried again after " + when + ": " + opened[0]);
        check(GpuRenderer.status().contains(reason), "the status says why: " + GpuRenderer.status());
        String notice = GpuRenderer.takeNotice();
        check(notice != null && notice.contains(reason) && GpuRenderer.takeNotice() == null,
                "the player is told once: " + notice);
        check(backend == null || backend.closed == 1, "the backend is closed after " + when);
        check(backend == null || backend.pictures == framesBefore, "the failed picture does not count after " + when);
    }

    /** A place in the view where several models lie over each other. */
    private static int[] modelPoint() {
        client.settings.gpuRenderer = false;
        for (int y = viewport.height / 3; y < viewport.height; y += 5)
            for (int x = viewport.width / 4; x < viewport.width * 3 / 4; x += 5) {
                draw(x, y);
                if (Model.hoveredCount >= 2) return new int[] {x, y};
            }
        throw new AssertionError("no two models lie over each other");
    }

    private static void settings() {
        List<FakeBackend> opened = new ArrayList<>();
        GpuRenderer.setOpener(() -> {
            opened.add(new FakeBackend());
            return opened.get(opened.size() - 1);
        });
        check(GpuRenderer.available() && GpuRenderer.status().contains("has not been started yet"),
                "the renderer can start: " + GpuRenderer.status());
        client.settings.gpuRenderer = false;
        frame(false);
        check(opened.isEmpty(), "nothing opens while the setting is off");
        client.settings.gpuRenderer = true;
        GpuRenderer.prepareFrame(true);
        check(opened.isEmpty(), "nothing opens before the world is drawn");
        for (int samples : new int[] {4, 0, 2, 8, 16, 4}) {
            client.settings.antiAliasing = samples;
            frame(true);
            check(opened.size() == 1 && opened.get(0).samples == samples, "the next frame has " + samples + " samples");
        }
        for (boolean remove : new boolean[] {true, false}) {
            client.settings.removeColorBanding = remove;
            frame(true);
            check(opened.size() == 1 && opened.get(0).removeBanding == remove, "the next frame removes banding: " + remove);
        }
        check(GpuRenderer.status().contains("NVIDIA Fake") && GpuRenderer.status().contains("3.3.0"),
                "the status names the GPU: " + GpuRenderer.status());
        camera(opened.get(0));
        water(opened.get(0));
        client.settings.gpuRenderer = false;
        frame(false);
        check(opened.get(0).closed == 1 && GpuRenderer.available() && GpuRenderer.takeNotice() == null,
                "turning the setting off closes the backend and tells nobody");
        client.settings.gpuRenderer = true;
        frame(true);
        check(opened.size() == 2 && opened.get(1).pictures == 1, "turning it on again opens a new one");
        frameWithoutWorld(false);
        check(opened.get(1).closed == 1 && !GpuRenderer.status().contains("NVIDIA"), "logging out closes it");
        frame(true);
        check(opened.size() == 3, "and logging in opens it again");
    }

    /** Every frame hands over where the client's camera is. */
    private static void camera(FakeBackend backend) {
        check(backend.camera.equals(List.of(CAMERA_X, CAMERA_HEIGHT, CAMERA_Y, 0, PITCH, 0, 3168, 3176)),
                "the camera of the frame: " + backend.camera);
        set("anInt1216", CAMERA_X + 5);
        set("anInt1217", CAMERA_HEIGHT - 7);
        set("anInt1218", CAMERA_Y + 11);
        set("anInt1219", PITCH - 13);
        set("anInt1220", 17);
        game.topLeftTileY = 3184;
        bind(200, 200);
        game.drawWorldScene(2);
        check(backend.camera.equals(List.of(CAMERA_X + 5, CAMERA_HEIGHT - 7, CAMERA_Y + 11, 17, PITCH - 13, 2, 3168, 3184)),
                "the camera of the next frame: " + backend.camera);
        set("anInt1216", CAMERA_X);
        set("anInt1217", CAMERA_HEIGHT);
        set("anInt1218", CAMERA_Y);
        set("anInt1219", PITCH);
        set("anInt1220", 0);
        game.topLeftTileY = 3176;
    }

    /** Only the ground's own water texture becomes water, only while there are shores, and they are made once a scene. */
    private static void water(FakeBackend backend) {
        int water = 1 << GpuTriangleStream.WATER;
        // In low memory mode the ground has the average colour of its texture, so there is no water to replace.
        boolean lowMemory = SceneGraph.lowMemory;
        SceneGraph.lowMemory = false;
        List<Integer> made = new ArrayList<>();
        RuntimeException[] failure = new RuntimeException[1];
        game.waterShores = new WaterShores(padding -> {
            made.add(padding);
            if (failure[0] != null) throw failure[0];
            return ShoreMap.ofScene(scene, 3168, 3176);
        });
        game.drawWorldScene(0);
        check(made.isEmpty() && !backend.detailedWater, "nobody looks for shores while the setting is off");
        client.settings.detailedWater = true;
        game.drawWorldScene(0);
        game.drawWorldScene(0);
        check(made.equals(List.of(0)) && backend.detailedWater && backend.shores != null, "the shores are made once: " + made);
        check((backend.kinds & water) == 0, "another texture stays a texture");
        int triangles = backend.triangles;
        pond(WATER, WaterLook.SEA);
        game.drawWorldScene(0);
        check((backend.kinds & water) != 0 && backend.triangles == triangles, "the pond is water now: kinds "
                + backend.kinds + ", " + backend.triangles + " triangles instead of " + triangles);
        client.settings.detailedWater = false;
        game.drawWorldScene(0);
        check((backend.kinds & water) == 0 && !backend.detailedWater && backend.triangles == triangles,
                "without the setting it is a texture again");
        falls(backend, water, triangles);
        client.settings.detailedWater = true;
        game.waterShores.drop();
        check(backend.shores == null, "a new scene forgets the shores");
        failure[0] = new IllegalStateException("no files");
        List<String> errors = errorsOf(() -> {
            game.drawWorldScene(0);
            game.drawWorldScene(0);
        });
        check(made.size() == 2 && errors.size() == 1 && errors.get(0).contains("no files") && !backend.detailedWater
                && (backend.kinds & water) == 0, "without shores the pond keeps its texture, and it says so once: " + errors);
        failure[0] = null;
        game.waterShores.drop();
        game.drawWorldScene(0);
        check(made.size() == 3 && backend.detailedWater, "the next scene tries again");
        pond(WaterLook.SEA, WATER);
        client.settings.detailedWater = false;
        SceneGraph.lowMemory = lowMemory;
    }

    /** Sloping ground in the colour of a waterfall is water without a texture, and in any other colour it is not. */
    private static void falls(FakeBackend backend, int water, int triangles) {
        pond(WaterLook.SEA, WATER);
        ScenegraphMember3 dry = scene.tiles[0][50][49].class3;
        for (int hue : new int[] {WaterLook.FALL_HUE, WaterLook.FALL_HUE + 1}) {
            int colour = hue << 7 | 40;
            scene.tiles[0][50][49].class3 = new ScenegraphMember3(colour, colour + 9, colour + 4, colour + 13, -1, 0, false);
            for (boolean wanted : new boolean[] {true, false}) {
                client.settings.detailedWater = wanted;
                game.drawWorldScene(0);
                boolean expected = wanted && hue == WaterLook.FALL_HUE;
                check((backend.kinds & water) != 0 == expected && backend.triangles == triangles,
                        "hue " + hue + " is water: " + expected + ", " + backend.kinds + " with " + backend.triangles);
            }
        }
        scene.tiles[0][50][49].class3 = dry;
        pond(WATER, WaterLook.SEA);
    }

    private static void pond(int from, int to) {
        for (Tile[] row : scene.tiles[0])
            for (Tile tile : row)
                if (tile != null && tile.class3 != null && tile.class3.anInt99 == from) tile.class3.anInt99 = to;
    }

    /** A whole frame of a player in the world, from the client's own start of it. */
    private static void frame(boolean gpu) {
        game.isLoggedIn = true;
        game.repaintGame();
        check(game.drawnByGpu == gpu, "the frame is drawn by the " + (gpu ? "GPU" : "software"));
        check(Arrays.stream(viewport.pixels).allMatch(pixel -> pixel == PICTURE) == gpu, "the picture is the right one");
    }

    /** A frame that shows something else. The error screen stands for all of them, because it needs the least. */
    private static void frameWithoutWorld(boolean loggedIn) {
        game.isLoggedIn = loggedIn;
        game.aBoolean1016 = true;
        game.repaintGame();
        game.aBoolean1016 = false;
    }

    private static void drivers() {
        client.settings.gpuRenderer = true;
        FakeBackend old = new FakeBackend();
        old.version = "3.2.0";
        GpuRenderer.setOpener(() -> old);
        List<String> lines = errorsOf(() -> {
            frame(false);
            frame(false);
        });
        check(old.closed == 1 && !GpuRenderer.available() && GpuRenderer.status().contains("3.3")
                && GpuRenderer.takeNotice().contains("3.3") && lines.size() == 1,
                "a driver that is too old is closed and named once: " + lines);

        int[] opened = new int[1];
        GpuRenderer.setOpener(() -> {
            opened[0]++;
            FakeBackend untested = new FakeBackend();
            untested.vendor = "ATI Technologies Inc.";
            return untested;
        });
        frame(true);
        String notice = GpuRenderer.takeNotice();
        check(notice != null && notice.contains("Not tested"), "the player hears of an untested driver: " + notice);
        frameWithoutWorld(false);
        frame(true);
        check(opened[0] == 2 && GpuRenderer.takeNotice() == null, "but only once in a session");

        GpuRenderer.setOpener(FakeBackend::new);
        frame(true);
        check(GpuRenderer.takeNotice() == null, "a supported driver is nothing to talk about");
    }

    /** Windows calls a window hung that does not answer, also while the world map covers the game. */
    private static void messages() {
        FakeBackend backend = new FakeBackend();
        GpuRenderer.setOpener(() -> backend);
        client.settings.gpuRenderer = true;
        frame(true);
        int answered = backend.answered;
        for (int frame = 0; frame < 5; frame++) frameWithoutWorld(true);
        check(backend.answered == answered + 5 && backend.closed == 0, "each frame answers them, also without a world");
        backend.answerFailure = new IllegalStateException("The window is gone.");
        List<String> lines = errorsOf(() -> frame(false));
        check(lines.size() == 1 && backend.closed == 1 && GpuRenderer.status().equals("The window is gone."),
                "a failure there is one like any other: " + lines);
    }

    /** The client draws no frame while it tries to log in again, which can take half a minute. */
    private static void lostConnection() {
        FakeBackend backend = new FakeBackend();
        GpuRenderer.setOpener(() -> backend);
        frame(true);
        int[] closed = {-1};
        game.reconnecting = () -> closed[0] = backend.closed;
        game.method59(1);
        check(closed[0] == 1, "the backend is closed before the client waits for the server: " + closed[0]);
    }

    /** A context that is lost often cannot be closed either. */
    private static void closingFailures() {
        FakeBackend backend = new FakeBackend();
        GpuRenderer.setOpener(() -> backend);
        frame(true);
        backend.failure = new IllegalStateException("The context is lost.");
        backend.closeFailure = new IllegalStateException("It is still lost.");
        List<String> lines = errorsOf(() -> {
            frame(false);
            frame(false);
        });
        check(lines.size() == 1 && lines.get(0).contains("The context is lost.")
                && lines.get(0).contains("It is still lost."), "one line tells both: " + lines);
    }

    /** The lines the work logs as errors. What it prints besides them is the name of the GPU, over and over. */
    private static List<String> errorsOf(Runnable work) {
        PrintStream console = System.err;
        PrintStream output = System.out;
        ByteArrayOutputStream log = new ByteArrayOutputStream();
        System.setErr(new PrintStream(log, true, StandardCharsets.UTF_8));
        System.setOut(new PrintStream(PrintStream.nullOutputStream()));
        try {
            work.run();
        } finally {
            System.setErr(console);
            System.setOut(output);
        }
        return log.toString(StandardCharsets.UTF_8).lines().toList();
    }

    /**
     * Starts processes that draw with the client's own backend: one with the setting off, whose list of loaded classes is
     * read, and one for each set of missing libraries. Those unpack the rest to a folder of their own, because LWJGL
     * finds the missing ones where an earlier run left them.
     */
    private static void processes() throws Exception {
        List<String> classpath = List.of(System.getProperty("java.class.path").split(File.pathSeparator));
        List<String> libraries = new ArrayList<>();
        for (String library : new String[] {"lwjgl-\\d.*-natives-.*", "lwjgl-glfw-.*-natives-.*",
                "lwjgl-opengl-.*-natives-.*", ".*-natives-.*", "lwjgl-opengl-.*", "lwjgl-.*"})
            if (classpath.stream().anyMatch(entry -> name(entry).matches(library))) libraries.add(library);
            else System.out.println("Drawing without " + library + " not checked, it is not a jar of its own here");
        Path folder = Files.createTempDirectory("luna-gpu-world-pass-test-");
        List<Process> processes = new ArrayList<>();
        try {
            processes.add(start(folder, "off", classpath, SETTING_OFF, "-Xlog:class+load"));
            for (String library : libraries) {
                List<String> left = classpath.stream().filter(entry -> !name(entry).matches(library)).toList();
                processes.add(start(folder, String.valueOf(processes.size()), left, NO_LIBRARY));
            }

            List<String> loaded = finished(processes.get(0), folder, "off").lines()
                    .filter(line -> line.contains(" source: ")).toList();
            check(loaded.stream().anyMatch(line -> line.contains(" GpuRenderer ")) && loaded.size() > 500,
                    "the list of loaded classes is there: " + loaded.size());
            List<String> unwanted = loaded.stream()
                    .filter(line -> line.contains("org.lwjgl") || line.matches(".* Gl[A-Z]\\w* source: .*")).toList();
            check(unwanted.isEmpty(), "the client loads nothing of OpenGL while the setting is off: " + unwanted);
            System.out.println("With the setting off: " + loaded.size() + " classes loaded, none of OpenGL");
            for (int number = 1; number < processes.size(); number++) {
                String library = libraries.get(number - 1);
                String status = finished(processes.get(number), folder, String.valueOf(number)).strip();
                // LWJGL adds a hint of its own when it was the one to look for the library. Without a screen GLFW refuses
                // before the OpenGL part of the library is missed.
                List<String> errors = Files.readAllLines(folder.resolve(number + "-errors.txt")).stream()
                        .filter(line -> !line.startsWith("[LWJGL] ") && !line.startsWith("\t")).toList();
                check(errors.size() == 1 && errors.get(0).matches("The GPU renderer is off: "
                        + "(The OpenGL library does not load|OpenGL does not start): .*"),
                        "without " + library + " the client logs one line: " + errors);
                System.out.println("Without " + library + " the software draws. " + status);
            }
        } finally {
            for (Process process : processes) process.destroyForcibly().waitFor();
            try (Stream<Path> files = Files.walk(folder)) {
                for (Path file : files.sorted(Comparator.reverseOrder()).toList()) Files.deleteIfExists(file);
            }
        }
    }

    private static Process start(Path folder, String name, List<String> classpath, String mode, String... options)
            throws Exception {
        List<String> command = new ArrayList<>();
        command.add(Path.of(System.getProperty("java.home"), "bin", "java").toString());
        command.add("-Djava.awt.headless=true");
        command.add("-Dorg.lwjgl.system.SharedLibraryExtractPath=" + Files.createDirectory(folder.resolve(name)));
        command.addAll(List.of(options));
        command.addAll(List.of("-cp", String.join(File.pathSeparator, classpath), "GpuWorldPassTest", mode));
        return new ProcessBuilder(command).redirectOutput(folder.resolve(name + "-output.txt").toFile())
                .redirectError(folder.resolve(name + "-errors.txt").toFile()).start();
    }

    private static String finished(Process process, Path folder, String name) throws Exception {
        boolean ended = process.waitFor(2, TimeUnit.MINUTES);
        check(ended && process.exitValue() == 0, "process " + name + (ended ? " ends with " + process.exitValue()
                : " does not end") + ": " + Files.readString(folder.resolve(name + "-errors.txt")));
        return Files.readString(folder.resolve(name + "-output.txt"));
    }

    private static String name(String entry) {
        return Path.of(entry).getFileName().toString();
    }

    private static void child(String mode) {
        resize(SIZES[0][0], SIZES[0][1]);
        client.settings.gpuRenderer = false;
        GpuRenderer.prepareFrame(false);
        check(!draw(200, 200), "the setting is off");
        int[] picture = viewport.pixels.clone();
        Picks picks = Picks.current();
        client.settings.gpuRenderer = mode.equals(NO_LIBRARY);
        for (int frame = 0; frame < 3; frame++) {
            GpuRenderer.prepareFrame(client.settings.gpuRenderer);
            Arrays.fill(viewport.pixels, SENTINEL);
            check(!draw(200, 200) && Arrays.equals(viewport.pixels, picture) && Picks.current().equals(picks),
                    "frame " + frame + " is the software's");
        }
        check(GpuRenderer.available() != client.settings.gpuRenderer, "only the missing library turns the renderer off");
        GpuRenderer.shutdown();
        System.out.println(GpuRenderer.status());
    }

    /**
     * A field of Gouraud tiles with a textured pond, and models on it in the ways the client adds them: as scenery, as a
     * wall and as a pile of items.
     */
    private static void world() throws Exception {
        ParallelRasterizerTest.palette();
        GpuRendererTest.textures();
        // Flat faces take their colour from here, and 0 would be the colour of a hole in the picture.
        for (int colour = 0; colour < Model.colorLookupTable.length; colour++)
            if (Model.colorLookupTable[colour] == 0) Model.colorLookupTable[colour] = 1;
        int[][][] heights = new int[4][105][105];
        for (int x = 0; x < 105; x++)
            for (int y = 0; y < 105; y++) heights[0][x][y] = -(x * 7 + y * 13) % 40;
        scene = new SceneGraph(heights, 104, 4, 104, (byte) 5);
        for (int x = 0; x < 104; x++)
            for (int y = 0; y < 104; y++) {
                int colour = 20_000 + (x * 31 + y * 17) % 60;
                boolean pond = x >= 48 && x < 51 && y >= 47 && y < 51;
                scene.tiles[0][x][y] = new Tile(0, x, y);
                scene.tiles[0][x][y].class3 = pond ? new ScenegraphMember3(20, 40, 60, 30, WATER, 0, false)
                        : new ScenegraphMember3(colour, colour + 9, colour + 4, colour + 13, -1, 0, false);
            }
        scenery(GpuRendererTest.layers(), 52, 47, 1);
        scenery(GpuRendererTest.layers(), 52, 49, 2);
        scenery(GpuRendererTest.textured(WATER, 49), 54, 48, 3);
        scenery(GpuRendererTest.layers(), 55, 51, 4);
        scenery(saboteur, 53, 50, 5);
        scene.addSomethingToScenegraph3(50, 52, 0, 49878, 0, 2, null, uid(50, 52, 6), (byte) 0,
                GpuRendererTest.layers(), 0);
        scene.addSomethingToScenegraph2(0, 51, 46, 0, GpuRendererTest.layers(), null, uid(51, 46, 7), null, 2);

        game = game();
        game.farRing = new FarRingLifecycle(game::buildFarRing, System::nanoTime);
        set("anInt1216", CAMERA_X);
        set("anInt1217", CAMERA_HEIGHT);
        set("anInt1218", CAMERA_Y);
        set("anInt1219", PITCH);
        set("anInt1220", 0);
        game.topLeftTileX = 3168;
        game.topLeftTileY = 3176;
        set("sceneGraph", scene);
        Model.isPickingEnabled = true;
    }

    private static void scenery(Entity entity, int x, int y, int id) {
        check(scene.method251(0, 1, y, entity, (byte) 0, 0, x, -1, 1, 0, uid(x, y, id)), "the model fits on its tile");
    }

    private static int uid(int x, int y, int id) {
        return 0x40000000 | id << 14 | y << 7 | x;
    }

    private static void resize(int width, int height) {
        viewport = new JagImageProducer(width, height, null);
        set("gameViewportImage", viewport);
        boolean fixed = width == SIZES[0][0];
        game.layout = fixed ? ClientLayout.create(false, client.REGULAR_WIDTH, client.REGULAR_HEIGHT)
                : ClientLayout.create(true, width, height);
        check(game.layout.viewport.width == width && game.layout.viewport.height == height, "the layout has this view");
        ThreeDimensionalCanvas.init3D(width, height);
        offsets = ThreeDimensionalCanvas.lineOffsets;
        int[] heights = new int[9];
        for (int index = 0; index < heights.length; index++) {
            int angle = 128 + index * 32 + 15;
            heights[index] = (600 + angle * 3) * ThreeDimensionalCanvas.sineTable[angle] >> 16;
        }
        SceneGraph.preCalcFrustrumTable(heights, width, height, 500, 800, false);
    }

    private static void set(String name, Object value) {
        try {
            Field field = client.class.getDeclaredField(name);
            field.setAccessible(true);
            field.set(game, value);
        } catch (ReflectiveOperationException missing) {
            throw new AssertionError("the client has no " + name, missing);
        }
    }

    private static void bind(int mouseX, int mouseY) {
        viewport.pushPixels();
        ThreeDimensionalCanvas.lineOffsets = offsets;
        Model.hoveredCount = 0;
        Model.mouseX = mouseX;
        Model.mouseY = mouseY;
        scene.method279(0, mouseX, mouseY);
        ThreeDimensionalCanvas.projectionScale = ThreeDimensionalCanvas.CLASSIC_PROJECTION_SCALE;
        // A face that crosses the near plane takes the transparency of the face before it.
        ThreeDimensionalCanvas.anInt1531 = 0;
    }

    private static void traverse() {
        scene.method280(CAMERA_X, 0, 0, CAMERA_HEIGHT, CAMERA_Y, 0, PITCH);
    }

    /**
     * Lets the client draw the world with a click at the mouse.
     *
     * @return whether the GPU drew it.
     */
    private static boolean draw(int mouseX, int mouseY) {
        bind(mouseX, mouseY);
        int before = FakeBackend.drawn;
        game.drawWorldScene(0);
        return FakeBackend.drawn > before;
    }

    /** A client that was never constructed, since a headless fixture cannot. */
    private static Game game() throws ReflectiveOperationException {
        Field unsafe = sun.misc.Unsafe.class.getDeclaredField("theUnsafe");
        unsafe.setAccessible(true);
        Game game = (Game) ((sun.misc.Unsafe) unsafe.get(null)).allocateInstance(Game.class);
        game.farPicker = new FarRingPicker();
        game.farWalk = new FarWalk(game.new FarWalker());
        return game;
    }

    @SuppressWarnings("unchecked")
    private static <T extends Throwable> RuntimeException sneaky(Throwable failure) throws T {
        throw (T) failure;
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    /** The client with nothing but the world to draw, and without a server. */
    private static final class Game extends client {

        private boolean drawnByGpu;
        private Runnable reconnecting;

        @Override
        public void drawGame() {
            drawnByGpu = draw(100, 100);
        }

        @Override
        public void drawErrorScreen() {
        }

        @Override
        public void method125(String s, String s1) {
        }

        @Override
        public void login(String username, String password, boolean again) {
            check(again, "the client logs in again by itself");
            reconnecting.run();
            isLoggedIn = true;
        }
    }

    /** What the client builds its menu from, and the tile a click walks to. */
    private record Picks(List<Integer> models, int tileX, int tileY) {

        static Picks current() {
            List<Integer> models = new ArrayList<>();
            List<Integer> menu = new ArrayList<>();
            for (int index = 0; index < Model.hoveredCount; index++) {
                int model = Model.hoveredModels[index];
                // The menu leaves out a model that follows itself, such as the two sides of a wall.
                if (models.isEmpty() || models.get(models.size() - 1) != model) menu.add(model);
                models.add(model);
            }
            check(new HashSet<>(menu).size() == menu.size(), "no model is in the menu twice: " + menu);
            return new Picks(models, SceneGraph.anInt485, SceneGraph.anInt486);
        }
    }

    /** Scenery that spoils one pass once it is told to. Otherwise it is an ordinary model. */
    private static final class Saboteur extends Entity {

        private final Model model = GpuRendererTest.layers();
        private Throwable failure;
        private boolean badTexture;

        @Override
        public Model getModel() {
            return model;
        }

        @Override
        public void render(int yaw, int sinViewPitch, int cosViewPitch, int sinViewYaw, int cosViewYaw, int relativeX,
                int relativeY, int relativeZ, int modelId) {
            super.render(yaw, sinViewPitch, cosViewPitch, sinViewYaw, cosViewYaw, relativeX, relativeY, relativeZ, modelId);
            if (failure != null) {
                Throwable thrown = failure;
                failure = null;
                throw sneaky(thrown);
            }
            if (!badTexture) return;
            badTexture = false;
            ThreeDimensionalCanvas.textureTriangle(5, 0, 240, 300, 40, 30, 1, 2, 3, -64, 64, 0, -64, -64, 64, 512, 512, 512,
                    50);
        }

        private void checkUsed() {
            check(failure == null && !badTexture, "the sabotage took place");
        }
    }

    private static final class FakeBackend implements GpuBackend {

        /** The pictures of all backends so far. */
        private static int drawn;

        private String vendor = "NVIDIA Corporation";
        private String version = "3.3.0 NVIDIA";
        private Throwable failure;
        private RuntimeException vendorFailure;
        private RuntimeException answerFailure;
        private RuntimeException closeFailure;
        private int pictures;
        private int triangles;
        /** A bit for each kind of triangle in the last picture. */
        private int kinds;
        private int samples;
        private boolean removeBanding;
        private boolean detailedWater;
        private ShoreMap shores;
        private int answered;
        private int closed;
        /** What the last picture was drawn with: the camera's position, angles, plane and scene. */
        private List<Integer> camera;

        @Override
        public String vendor() {
            if (vendorFailure != null) throw vendorFailure;
            return vendor;
        }

        @Override
        public String renderer() {
            return "NVIDIA Fake 9000";
        }

        @Override
        public String version() {
            return version;
        }

        @Override
        public int maxSamples() {
            return 16;
        }

        @Override
        public int samplesInUse() {
            return samples;
        }

        /** Like a real one, it can have written a part of the picture before it fails. */
        @Override
        public void draw(GpuTriangleStream stream, int width, int height, int samples, boolean removeBanding,
                int centreX, int centreY, int projectionScale, GpuCamera camera, int[] target) {
            check(closed == 0, "a closed backend is not drawn with");
            if (failure != null) {
                Arrays.fill(target, 0, width * height / 2, 0xff00ff);
                throw sneaky(failure);
            }
            check(width == viewport.width && height == viewport.height && target == viewport.pixels,
                    "the picture is for the view, not " + width + "x" + height);
            check(centreX == width / 2 && centreY == height / 2
                    && projectionScale == ThreeDimensionalCanvas.CLASSIC_PROJECTION_SCALE, "the projection is the view's");
            pictures++;
            drawn++;
            triangles = stream.triangles();
            kinds = 0;
            for (int triangle = 0; triangle < triangles; triangle++)
                kinds |= 1 << (stream.vertices().getInt(triangle * 3 * GpuTriangleStream.VERTEX_BYTES
                        + GpuTriangleStream.FACE_OFFSET) & GpuTriangleStream.KIND_MASK);
            this.samples = samples;
            this.removeBanding = removeBanding;
            detailedWater = camera.detailedWater;
            this.camera = List.of(camera.x, camera.height, camera.y, camera.yaw, camera.pitch, camera.renderPlane,
                    camera.baseX, camera.baseY);
            Arrays.fill(target, 0, width * height, PICTURE);
        }

        @Override
        public void setFarRing(FarRing ring) {
        }

        @Override
        public void setShores(ShoreMap shores) {
            this.shores = shores;
        }

        @Override
        public void textureChanged(int id) {
        }

        @Override
        public void paletteChanged() {
        }

        @Override
        public void answerMessages() {
            check(closed == 0, "a closed backend has no messages");
            answered++;
            if (answerFailure != null) throw answerFailure;
        }

        @Override
        public void close() {
            closed++;
            if (closeFailure != null) throw closeFailure;
        }
    }
}
