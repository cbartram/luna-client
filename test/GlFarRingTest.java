import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import java.util.function.IntBinaryOperator;
import java.util.function.IntUnaryOperator;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.IntStream;

import luna.ClientConfigurationFixture;
import org.lwjgl.opengl.GL33C;

/**
 * Draws a {@link FarRing} with {@link GlBackend} and compares it with what the client's own {@link SceneGraph} and
 * {@link Model} make of the same faces: where the corners land, which faces they leave out for looking away, and the
 * colours. Also checks what the ring adds to a picture: the order by depth, transparent faces, hidden planes, the objects it
 * leaves to the scene, the recorded triangles on top of it, that nothing is missing because its chunk was left out, the sky
 * behind it and the fog at its end, and that nothing is left of the ring once it is gone. Needs a GPU, see
 * {@link GpuTests}.
 *
 * <p>There are three pictures of most scenes. One is the software's and one is the ring. For the third, the recorded one,
 * the client projects the faces and {@link GlBackend} draws the result as it draws the classic scene. It has the same
 * rules as the ring for which pixels a triangle covers, so there the ring has to be the same to the pixel, while the
 * software has some other pixels along the edges.</p>
 *
 * <p>Saves pictures in the folder {@code gl-far-ring} of the working folder. The ring is the one called gpu, and the one
 * with the differences is like that of {@link GpuTests#save}.</p>
 */
public final class GlFarRingTest {

    private static final Path PICTURES = Path.of("gl-far-ring");
    private static final int TOLERANCE = 3;
    /** How far the channels of a pixel are apart in two pictures of the same ring with samples. */
    private static final int NOISE = 2;
    private static final int SIDE = 104;
    /** The world tile in the south west corner of the scene. */
    private static final int BASE_X = 3168;
    private static final int BASE_Y = 3176;
    private static final int RING_DISTANCE = 150;
    /** A ring this large ends further away than {@link #CLIENT_REACH}, so it never cuts off a quad. */
    private static final int LARGE_DISTANCE = 260;
    /** The chunk in the middle of the scene, which the cameras are close to. */
    private static final int MIDDLE_CHUNK_X = (BASE_X + SIDE / 2) / 8;
    private static final int MIDDLE_CHUNK_Y = (BASE_Y + SIDE / 2) / 8;
    /** What is closer to the camera is not drawn. */
    private static final int NEAR = 50;
    /** The client's integers can turn points that are less than 32,768 units away. Others end up somewhere else. */
    private static final int CLIENT_REACH = 32_000;
    /** The depth of the furthest corners. The far plane of {@link #RING_DISTANCE} is a little further away. */
    private static final int RING_REACH = 28_000;

    /** The kinds of a face that are not a texture. */
    private static final int GOURAUD = -1;
    private static final int FLAT = -2;

    private static final int COLUMNS = 1;
    private static final int ROWS = 2;
    private static final int HOLES = 3;
    private static final int RAILINGS = 12;
    private static final int WATER = 24;
    private static final int COBBLES = 46;

    /** Entries of {@link #palette} with known colours. */
    private static final int WHITE = 50;
    private static final int RED = 60;
    private static final int GREEN = 70;

    private static final int[] SCALES = {256, 512, 900, 1536};
    private static final int[] YAWS = {0, 1, 200, 512, 777, 1024, 1500, 1536, 2047};
    private static final int[] PITCHES = {128, 171, 256, 383};
    private static final int[] SAMPLES = {0, 2, 4, 16};

    /** The kinds of cameras of {@link #anywhere}. */
    private static final String[] CAMERAS = {"as in play", "looking down", "almost level", "zoomed in",
            "on corners of chunks", "between things"};

    /** Two triangles for each side of a box. Bit 0 of a corner is its x, bit 1 its height and bit 2 its y. */
    private static final int[][] BOX = {{0, 1, 2}, {3, 2, 1}, {4, 6, 5}, {7, 5, 6}, {0, 2, 4}, {6, 4, 2}, {1, 5, 3},
            {7, 3, 5}, {2, 3, 6}, {7, 6, 3}, {0, 4, 1}, {5, 1, 4}};

    private static final GpuCamera CAMERA = new GpuCamera();

    private static GlBackend backend;
    /** A scene without anything in it, for its methods. */
    private static SceneGraph empty;
    private static int width;
    private static int height;
    private static boolean removeBanding;

    /** Something that is drawn by calling the client's methods. */
    private interface Scene {
        void draw();
    }

    /** Where the camera is and looks, in units of the scene. */
    private record View(int x, int height, int y, int yaw, int pitch, int scale, int renderPlane) {

        View(int x, int height, int y, int yaw, int pitch, int scale) {
            this(x, height, y, yaw, pitch, scale, 0);
        }

        static View random(Random random) {
            return new View(52 * 128 + random.nextInt(2000) - 1000, -900 - random.nextInt(900),
                    52 * 128 + random.nextInt(2000) - 1000, random.nextInt(2048), 128 + random.nextInt(256),
                    SCALES[random.nextInt(SCALES.length)]);
        }

        /** Sets everything that the client's methods and the ring read. */
        void use() {
            SceneGraph.setCameraZoom(scale);
            ThreeDimensionalCanvas.projectionScale = scale;
            // Its tables for what is in view start at 128, which does not matter without anything in the scene.
            empty.method280(x, renderPlane, 0, height, y, yaw, Math.max(128, pitch));
            look();
        }

        /** Sets only what the ring reads, which has no limit to the pitch and the scale. */
        void look() {
            ThreeDimensionalCanvas.projectionScale = scale;
            CAMERA.set(x, height, y, yaw, pitch, renderPlane, BASE_X, BASE_Y);
        }

        int sinYaw() {
            return ThreeDimensionalCanvas.sineTable[yaw];
        }

        int cosYaw() {
            return ThreeDimensionalCanvas.cosineTable[yaw];
        }

        int sinPitch() {
            return ThreeDimensionalCanvas.sineTable[pitch];
        }

        int cosPitch() {
            return ThreeDimensionalCanvas.cosineTable[pitch];
        }

        /** The point of the scene at this place in front of the camera, apart from rounding. */
        int[] point(double right, double down, double depth) {
            double level = (depth * cosPitch() - down * sinPitch()) / 65536;
            return new int[] {x + (int) Math.round((right * cosYaw() - level * sinYaw()) / 65536),
                    height + (int) Math.round((down * cosPitch() + depth * sinPitch()) / 65536),
                    y + (int) Math.round((right * sinYaw() + level * cosYaw()) / 65536)};
        }

        /** A point that can be anywhere in the picture. */
        int[] point(Random random, double depth) {
            return point((random.nextDouble() - 0.5) * width * depth / scale,
                    (random.nextDouble() - 0.5) * GlFarRingTest.height * depth / scale, depth);
        }

        /** How far in front of the camera the client finds a point. */
        int depth(int pointX, int pointHeight, int pointY) {
            long level = (long) (pointY - y) * cosYaw() - (long) (pointX - x) * sinYaw() >> 16;
            return (int) ((long) (pointHeight - height) * sinPitch() + level * cosPitch() >> 16);
        }
    }

    /**
     * Four corners in units of the scene, with the two triangles that {@link SceneGraph} makes of the ground of a tile,
     * whose corners go from the south west over the south east around it. The texture is (0, 0) at the first corner, (1, 0)
     * at the second and (0, 1) at the last.
     *
     * @param kind a texture, {@link #GOURAUD} or {@link #FLAT}.
     * @param value the palette index or the shade of each corner. A flat face has the colour of the first.
     */
    private record Quad(int[] x, int[] height, int[] y, int kind, int[] value) {

        private static final int[][] TRIANGLES = {{2, 3, 1}, {0, 1, 3}};
        private static final int[][] TEXELS = {{0, 0}, {128, 0}, {128, 128}, {0, 128}};

        /** Takes the x, the height and the y of each corner, and one value for each or a single one for all. */
        static Quad of(int[][] corners, int kind, int... value) {
            int[][] axes = new int[3][4];
            for (int corner = 0; corner < 4; corner++)
                for (int axis = 0; axis < 3; axis++) axes[axis][corner] = corners[corner][axis];
            return new Quad(axes[0], axes[1], axes[2], kind,
                    value.length == 1 ? new int[] {value[0], value[0], value[0], value[0]} : value);
        }

        /** An upright quad from west to east, between two heights. */
        static Quad wall(int west, int east, int y, int top, int bottom, int kind, int... value) {
            return of(new int[][] {{west, bottom, y}, {east, bottom, y}, {east, top, y}, {west, top, y}}, kind, value);
        }

        /** The same place for whoever looks from the other side. */
        Quad turned() {
            int[][] corners = new int[4][];
            for (int corner = 0; corner < 4; corner++) {
                int from = (4 - corner) % 4;
                corners[corner] = new int[] {x[from], height[from], y[from]};
            }
            return of(corners, kind, value[0], value[3], value[2], value[1]);
        }

        /** Draws it with the client's method for the ground, which leaves the pixels of the corners in its arrays. */
        void draw(View view) {
            ScenegraphMember20 ground = new ScenegraphMember20(0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, -1, 0, 0, 0, 0);
            ground.anIntArray403 = x;
            ground.anIntArray404 = height;
            ground.anIntArray405 = y;
            for (int triangle = 0; triangle < 2; triangle++) {
                int[] corners = TRIANGLES[triangle];
                ground.anIntArray409[triangle] = corners[0];
                ground.anIntArray410[triangle] = corners[1];
                ground.anIntArray411[triangle] = corners[2];
                ground.anIntArray406[triangle] = value[kind == FLAT ? 0 : corners[0]];
                ground.anIntArray407[triangle] = value[kind == FLAT ? 0 : corners[1]];
                ground.anIntArray408[triangle] = value[kind == FLAT ? 0 : corners[2]];
            }
            if (kind >= 0) ground.anIntArray412 = new int[] {kind, kind};
            ground.aBoolean413 = true;
            empty.method283(view.cosPitch(), view.cosYaw(), ground, view.sinPitch(), 0, 0, view.sinYaw(), (byte) 3);
        }

        Scene seenFrom(View view) {
            return () -> draw(view);
        }

        void add(FarRing.Builder builder) {
            add(builder, 0);
        }

        /** @param transparency 0 (opaque) to 256 (invisible), which a texture does not have. */
        void add(FarRing.Builder builder, int transparency) {
            for (int[] triangle : TRIANGLES) {
                face(builder, kind, value[0], transparency);
                for (int corner : triangle)
                    vertex(builder, x[corner], height[corner], y[corner], value[corner], TEXELS[corner]);
            }
        }

        IntStream depths(View view) {
            return IntStream.range(0, 4).map(corner -> view.depth(x[corner], height[corner], y[corner]));
        }

        /** Whether the client can work out all corners and draws them, and the ring reaches that far. */
        boolean inReach(View view) {
            return depths(view).min().orElseThrow() > NEAR && depths(view).max().orElseThrow() < RING_REACH
                    && IntStream.range(0, 4).allMatch(corner -> Math.hypot(Math.hypot(x[corner] - view.x,
                    y[corner] - view.y), height[corner] - view.height) < CLIENT_REACH);
        }
    }

    public static void main(String[] args) throws Exception {
        Archive textures = GlScene.textures();
        boolean ran;
        try (ClientConfigurationFixture configuration = ClientConfigurationFixture.install()) {
            ran = GpuTests.run("GlFarRingTest", () -> {
                Files.createDirectories(PICTURES);
                empty = new SceneGraph(new int[4][SIDE + 1][SIDE + 1], SIDE, 4, SIDE, (byte) 5);
                SceneGraph.lowMemory = false;
                // Gives four pixels in a row the same colour, which the GPU does not copy.
                ThreeDimensionalCanvas.jagged = false;
                try {
                    open();
                    oneQuad();
                    corners();
                    texels();
                    colours();
                    ground(textures);
                    palette();
                    sides();
                    models();
                    depthOrder();
                    transparent();
                    decorations();
                    chunksDrawn();
                    texturesUsed();
                    culling();
                    recordedOnTop();
                    planes();
                    seam();
                    farPlane();
                    sky();
                    fog();
                    nothingLeft();
                    close();
                    reopened();
                    failure();
                    speed();
                } finally {
                    ThreeDimensionalCanvas.jagged = true;
                    close();
                }
            });
        }
        if (ran) System.out.println("GlFarRingTest passed, pictures in " + PICTURES.toAbsolutePath());
    }

    private static void open() {
        backend = new GlBackend();
        GpuRenderer.setBackend(backend);
        palette();
    }

    private static void close() {
        GpuRenderer.setBackend(null);
        if (backend != null) backend.close();
        backend = null;
    }

    /** One quad whose corners have different places in every direction, so a mirrored or turned picture is seen. */
    private static void oneQuad() throws IOException {
        size(512, 334);
        View view = new View(6656, -1200, 5300, 0, 200, 512);
        view.use();
        Quad quad = Quad.of(new int[][] {{6400, 0, 6700}, {7000, -80, 6800}, {6900, -300, 7300}, {6500, 0, 7600}}, FLAT,
                WHITE);
        int[] software = software(quad.seenFrom(view));
        int[] x = Arrays.copyOf(ScenegraphMember20.anIntArray418, 4);
        int[] y = Arrays.copyOf(ScenegraphMember20.anIntArray419, 4);
        int[] ring = ring(ringOf(quad), 0);
        GpuTests.save(PICTURES, "one-quad", software, ring, width, TOLERANCE);
        double[][] tips = tips(ring, x, y);
        double furthest = 0;
        for (int corner = 0; corner < 4; corner++) {
            check(inView(x[corner], y[corner]), "the view holds the quad");
            furthest = Math.max(furthest, distance(tips[corner], new double[] {x[corner], y[corner]}));
        }
        System.out.println("One quad: the client's corners are at x " + Arrays.toString(x) + " and y " + Arrays.toString(y)
                + ", and the ring ends within " + furthest + " px of each; " + drawn(ring) + " pixels drawn, "
                + different(ring, software) + " are not the software's");
        check(drawn(ring) > 5000 && furthest <= 1, "the corners are where the client puts them");
        check(different(ring, recorded(quad.seenFrom(view), 0)) == 0, "the ring draws the pixels of the recorded quad");
    }

    /**
     * Flat quads in every direction and at every distance the client can work out, from cameras that are turned, tilted
     * and zoomed. Alone in the picture, a quad shows where its corners are. The client leaves out what looks away, so this
     * checks the culling too, also of faces that are seen almost from the side.
     *
     * <p>The recorded quad has its corners at the client's own integers, so the ring has to have the very same pixels. The
     * same quad with one corner moved by a pixel shows that such an error is noticed. The software picture is only a second
     * opinion. It has some other pixels along the edges, which moves the end of a corner by a pixel to either side, and by
     * many if the corner is as thin as a needle or almost straight, so those are left out of it.</p>
     */
    private static void corners() {
        Random random = new Random(57);
        List<View> views = new ArrayList<>();
        for (int yaw : YAWS)
            for (int pitch : PITCHES)
                for (int scale : SCALES) views.add(new View(6656 + yaw, -1300, 6700, yaw, pitch, scale));
        while (views.size() < 200) views.add(View.random(random));
        int[] quads = new int[SAMPLES.length];
        int hidden = 0;
        int corners = 0;
        int clear = 0;
        int clearApart = 0;
        int moved = 0;
        int unnoticed = 0;
        int nearest = Integer.MAX_VALUE;
        int furthest = 0;
        long pixels = 0;
        long notSoftware = 0;
        double fromSoftware = 0;
        double fromRecorded = 0;
        for (int number = 0; number < views.size(); number++) {
            // Most of them in the fixed layout's view, because comparing the pictures takes the time here.
            if (number == 0) size(512, 334);
            if (number == 175) size(1210, 833);
            View view = views.get(number);
            view.use();
            for (int count = 0; count < 8; count++) {
                Quad quad = random(random, view, FLAT);
                int[] software = software(quad.seenFrom(view));
                int[] x = Arrays.copyOf(ScenegraphMember20.anIntArray418, 4);
                int[] y = Arrays.copyOf(ScenegraphMember20.anIntArray419, 4);
                FarRing ring = ringOf(quad);
                for (int index = 1; index < SAMPLES.length && count % 4 == 0; index++) {
                    int other = different(ring(ring, SAMPLES[index]), recorded(quad.seenFrom(view), SAMPLES[index]));
                    check(other == 0, other + " pixels of quad " + count + " from " + view + " are not those of the"
                            + " client's corners with " + SAMPLES[index] + " samples");
                    quads[index]++;
                }
                int[] picture = ring(ring, 0);
                int[] recorded = recorded(quad.seenFrom(view), 0);
                check(different(picture, recorded) == 0, different(picture, recorded) + " pixels of quad " + count
                        + " from " + view + " are not those of the client's corners");
                quads[0]++;
                nearest = Math.min(nearest, quad.depths(view).min().orElseThrow());
                furthest = Math.max(furthest, quad.depths(view).max().orElseThrow());
                if (drawn(picture) == 0) hidden++;
                if (drawn(picture) < 50) continue;
                pixels += drawn(software);
                notSoftware += different(picture, software);
                double[][] ringTips = tips(picture, x, y);
                double[][] softwareTips = tips(software, x, y);
                double[][] recordedTips = tips(recorded, x, y);
                for (int corner = 0; corner < 4; corner++) {
                    if (!inView(x[corner], y[corner])) continue;
                    corners++;
                    fromRecorded = Math.max(fromRecorded, distance(ringTips[corner], recordedTips[corner]));
                    double angle = angle(x, y, corner);
                    if (angle > 20 && angle < 160) {
                        clear++;
                        double apart = distance(ringTips[corner], softwareTips[corner]);
                        if (apart > 1) clearApart++;
                        fromSoftware = Math.max(fromSoftware, apart);
                    }
                    int[] wrong = x.clone();
                    wrong[corner] += corner % 2 == 0 ? 1 : -1;
                    moved++;
                    if (different(picture, recorded(projected(wrong, y), 0)) == 0) unnoticed++;
                }
            }
        }
        System.out.printf(Locale.ROOT, "Corners: %d quads from %d cameras, %d to %d units away, %d of them look away; the"
                        + " ring has exactly the pixels of the client's corners in each, and in %d with %d, %d and %d samples%n",
                quads[0], views.size(), nearest, furthest, hidden, quads[1], SAMPLES[1], SAMPLES[2], SAMPLES[3]);
        System.out.printf(Locale.ROOT, "The largest error of %d corners in view is %.0f px from the client's integers. In the"
                        + " software picture, which has %.2f%% other pixels along the edges, %d of %d corners between 20 and"
                        + " 160 degrees are more than a pixel away, at most %.0f%n", corners, fromRecorded,
                100.0 * notSoftware / pixels, clearApart, clear, fromSoftware);
        System.out.println("A corner moved by one pixel is noticed in " + (moved - unnoticed) + " of " + moved + " tries");
        check(corners > 1000 && clear > corners / 2 && hidden > quads[0] / 4 && hidden < quads[0] * 3 / 4,
                "there is enough to see");
        check(fromRecorded == 0, "every corner is where the client's integers put it");
        check(clearApart <= clear / 1000 && notSoftware < pixels / 200, "the software agrees");
        check(unnoticed < moved / 100, "an error of a pixel is noticed");
    }

    /**
     * Textures on quads whose corners lie exactly on pixels, seen by a camera that is not turned. There the texel follows
     * from the distances alone, and nothing is rounded before.
     */
    private static void texels() {
        size(512, 334);
        View view = new View(6656, -1000, 6000, 0, 0, 512);
        view.use();
        int[] numbers = IntStream.rangeClosed(1, 128).toArray();
        texture(COLUMNS, numbers, index -> index % 128);
        texture(ROWS, numbers, index -> index / 128);
        // The first corner and the ways to the second and the last, as seen from the camera.
        int[][][] shapes = {{{-200, 100, 512}, {400, 0, 0}, {0, -220, 0}}, {{-200, 100, 512}, {580, 60, 512}, {0, -220, 0}},
                {{-240, 150, 512}, {420, 0, 0}, {60, -390, 1024}}, {{-150, 60, 512}, {450, 60, 512}, {-30, -210, 512}}};
        long all = 0;
        long wrong = 0;
        long recordedWrong = 0;
        for (int[][] shape : shapes) {
            int[][] corners = new int[4][3];
            for (int axis = 0; axis < 3; axis++) {
                int first = shape[0][axis] + (axis == 0 ? view.x : axis == 1 ? view.height : view.y);
                corners[0][axis] = first;
                corners[1][axis] = first + shape[1][axis];
                corners[2][axis] = first + shape[1][axis] + shape[2][axis];
                corners[3][axis] = first + shape[2][axis];
            }
            long pixels = 0;
            long exact = 0;
            long recordedExact = 0;
            for (int kind : new int[] {COLUMNS, ROWS}) {
                Quad quad = Quad.of(corners, kind, 0);
                int[] ring = ring(ringOf(quad), 0);
                int[] recorded = recorded(quad.seenFrom(view), 0);
                for (int index = 0; index < ring.length; index++) {
                    if (ring[index] == 0) continue;
                    double texel = texel(shape, new int[] {index % width - width / 2, index / width - height / 2, 512},
                            kind == COLUMNS);
                    int expected = kind == COLUMNS ? (int) Math.max(0, Math.min(127, texel)) : (int) Math.floor(texel) & 127;
                    // On the line between two texels the rounding decides.
                    if (Math.abs(texel - Math.rint(texel)) < 0.001) continue;
                    pixels++;
                    if ((ring[index] & 0xff) == expected + 1) exact++;
                    if ((recorded[index] & 0xff) == expected + 1) recordedExact++;
                }
            }
            all += pixels;
            wrong += pixels - exact;
            recordedWrong += pixels - recordedExact;
            check(pixels > 50_000, "the quad is seen: " + pixels);
        }
        System.out.println("Texels of quads with corners on whole pixels: " + wrong + " of " + all
                + " are not the exact ones, of the recorded " + recordedWrong);
        check(wrong == 0, "the ring has the exact texels");
    }

    /**
     * Where in the texture a pixel lies, for a camera that looks along the third axis: solves
     * {@code first + u * across + v * up = distance * pixel}.
     */
    private static double texel(int[][] shape, int[] pixel, boolean column) {
        int[] first = {-shape[0][0], -shape[0][1], -shape[0][2]};
        return 128.0 * (column ? determinant(first, shape[2], pixel) : determinant(shape[1], first, pixel))
                / determinant(shape[1], shape[2], pixel);
    }

    private static double determinant(int[] a, int[] b, int[] c) {
        return (double) a[0] * (b[1] * c[2] - b[2] * c[1]) + (double) a[1] * (b[2] * c[0] - b[0] * c[2])
                + (double) a[2] * (b[0] * c[1] - b[1] * c[0]);
    }

    /**
     * Quads with a lightness of their own at each corner, and textures that tell which texel a pixel shows, both compared
     * with the recorded picture.
     *
     * <p>The recorded picture works a texel out from the plane of the face, and the ring has it interpolated between
     * corners that lie on whole pixels. It takes that rounding into account, but not to the last digit, and a pixel can
     * hold many texels when the face is small. So nearly all texels have to be the very same, and the others among those
     * that the recorded picture has around the pixel.</p>
     */
    private static void colours() {
        int[] real = ThreeDimensionalCanvas.anIntArray1548;
        // Entry i is i, so a pixel tells which one it was given.
        ThreeDimensionalCanvas.anIntArray1548 = IntStream.range(0, 0x10000).toArray();
        GpuRenderer.paletteChanged();
        size(512, 334);
        for (int samples : new int[] {0, 4, 16}) {
            Random random = new Random(58);
            for (int kind : new int[] {GOURAUD, COLUMNS, ROWS}) {
                long pixels = 0;
                long same = 0;
                long fitting = 0;
                for (int count = 0; count < 200; count++) {
                    View view = View.random(random);
                    view.use();
                    Quad quad = random(random, view, kind);
                    int[] ring = ring(ringOf(quad), samples);
                    int[] recorded = recorded(quad.seenFrom(view), samples);
                    for (int index = 0; index < ring.length; index++) {
                        // With samples a dark texel at an edge can become black.
                        check(samples > 0 || ring[index] == 0 == (recorded[index] == 0), "the same pixels are drawn");
                        // The pixels at an edge can be mixed with what is behind, and have no texels on the other side.
                        if (recorded[index] == 0 || edge(recorded, index)) continue;
                        pixels++;
                        if (ring[index] == recorded[index]) same++;
                        if (kind == GOURAUD ? ring[index] == recorded[index] : around(recorded, index, ring[index] & 0xff))
                            fitting++;
                    }
                }
                String line = kind == GOURAUD
                        ? String.format(Locale.ROOT, "Lightness with %d samples: %.4f%% of %d pixels are the recorded ones",
                        samples, 100.0 * same / pixels, pixels)
                        : String.format(Locale.ROOT, "Texture %s with %d samples: %.3f%% of %d pixels have a texel from less"
                                + " than a pixel away, %.1f%% the very same", kind == COLUMNS ? "columns" : "rows", samples,
                        100.0 * fitting / pixels, pixels, 100.0 * same / pixels);
                System.out.println(line);
                // Without taking off what the corners lost to the rounding only 60% are the very same.
                check(pixels > 100_000 && fitting >= 0.999 * pixels && same >= 0.9 * pixels, line);
            }
        }
        ThreeDimensionalCanvas.anIntArray1548 = real;
        GpuRenderer.paletteChanged();
    }

    /** Whether a texel lies between those of the pixel and its neighbours, or beside one. The rows of a texture repeat. */
    private static boolean around(int[] picture, int index, int texel) {
        int lowest = 0;
        int highest = 0;
        int middle = picture[index] & 0xff;
        for (int row = index - width; row <= index + width; row += width) {
            for (int at = row - 1; at <= row + 1; at++) {
                int apart = (picture[at] & 0xff) - middle;
                lowest = Math.min(lowest, apart);
                highest = Math.max(highest, apart);
            }
        }
        int apart = texel - middle;
        return highest - lowest > 64 || apart >= lowest - 1 && apart <= highest + 1;
    }

    /**
     * Hills of real tiles, drawn by the client's whole traversal and as a ring of the same triangles. Without the cache
     * they have the textures of {@link GpuRendererTest}.
     */
    private static void ground(Archive textures) throws IOException {
        ThreeDimensionalCanvas.lowMemory = false;
        ThreeDimensionalCanvas.clearTexels();
        ThreeDimensionalCanvas.initTextureBufferPool(20);
        if (textures == null) GpuRendererTest.textures();
        else ThreeDimensionalCanvas.unpackTextures(textures);
        ThreeDimensionalCanvas.initColorTable(0.8, (byte) 6);
        int[][][] heights = new int[4][SIDE + 1][SIDE + 1];
        for (int x = 0; x <= SIDE; x++)
            for (int y = 0; y <= SIDE; y++)
                heights[0][x][y] = paved(x, y) || paved(x - 1, y) || paved(x, y - 1) || paved(x - 1, y - 1) ? 0
                        : (int) (-90 * Math.sin(x * 0.7) * Math.cos(y * 0.55) - 60 * Math.sin(x * 0.21 + y * 0.17));
        SceneGraph scene = new SceneGraph(heights, SIDE, 4, SIDE, (byte) 5);
        FarRing.Builder builder = new FarRing.Builder();
        for (int chunk = 0; chunk < SIDE * SIDE / 64; chunk++) {
            int west = chunk % (SIDE / 8) * 8;
            int south = chunk / (SIDE / 8) * 8;
            builder.chunk((BASE_X + west) / 8, (BASE_Y + south) / 8).terrain(0, 0);
            for (int tile = 0; tile < 64; tile++) tile(scene, heights[0], west + tile % 8, south + tile / 8, builder);
        }
        FarRing ring = builder.build();
        size(1210, 833);
        View[] views = {new View(6700, -1100, 5300, 0, 150, 512), new View(6600, -700, 7600, 1100, 128, 512),
                new View(6000, -1600, 6900, 1700, 383, 256), new View(7000, -1000, 5600, 300, 200, 1536)};
        for (int number = 0; number < views.length; number++) {
            View view = views[number];
            view.use();
            Scene traversal = () -> scene.method280(view.x, 0, 0, view.height, view.y, view.yaw, view.pitch);
            int[] software = software(traversal);
            for (int setting = 0; setting < 3; setting++) {
                int samples = setting == 1 ? 4 : 0;
                removeBanding = setting == 2;
                int[] recorded = recorded(traversal, samples);
                int[] picture = ring(ring, samples);
                removeBanding = false;
                String name = "ground-" + number + (setting == 0 ? "" : setting == 1 ? "-4-samples" : "-without-banding");
                GpuTests.save(PICTURES, name, software, picture, width, TOLERANCE);
                GpuTests.save(PICTURES, name + "-recorded", recorded, picture, width, TOLERANCE);
                // The grass is a yellowish green, which none of the textures is.
                long[] drawn = new long[2];
                long[] same = new long[2];
                long nearSoftware = 0;
                long recordedNearSoftware = 0;
                for (int index = 0; index < picture.length; index++) {
                    // The ring goes on where the classic scene ends.
                    if (edge(recorded, index)) continue;
                    int grass = (recorded[index] >> 8 & 0xff) - (recorded[index] & 0xff) > 50 ? 1 : 0;
                    drawn[grass]++;
                    if (picture[index] == recorded[index]) same[grass]++;
                    if (GpuTests.distance(picture[index], software[index]) <= TOLERANCE) nearSoftware++;
                    if (GpuTests.distance(recorded[index], software[index]) <= TOLERANCE) recordedNearSoftware++;
                }
                long all = drawn[0] + drawn[1];
                String line = String.format(Locale.ROOT, "Ground %d with %d samples%s: %.4f%% of %d pixels of grass and %.2f%%"
                                + " of %d textured ones are the recorded ones; %.2f%% of all are within %d of the software's,"
                                + " and %.2f%% of the recorded ones", number, samples,
                        setting == 2 ? " and no banding" : "", 100.0 * same[1] / drawn[1], drawn[1],
                        100.0 * same[0] / drawn[0], drawn[0], 100.0 * nearSoftware / all, TOLERANCE,
                        100.0 * recordedNearSoftware / all);
                System.out.println(line);
                check(drawn[1] > 100_000 && same[1] >= 0.99 * drawn[1] && drawn[0] > 10_000 && same[0] >= 0.8 * drawn[0],
                        line);
            }
        }
    }

    /** Puts the same ground on a tile of the scene and into the ring. */
    private static void tile(SceneGraph scene, int[][] heights, int x, int y, FarRing.Builder builder) {
        int texture = !paved(x, y) ? -1 : y % 18 < 9 ? COBBLES : x < 52 ? WATER : RAILINGS;
        int[][] corners = {{x, y}, {x + 1, y}, {x + 1, y + 1}, {x, y + 1}};
        int[][] points = new int[4][];
        int[] value = new int[4];
        for (int corner = 0; corner < 4; corner++) {
            int cornerX = corners[corner][0];
            int cornerY = corners[corner][1];
            points[corner] = new int[] {cornerX * 128, heights[cornerX][cornerY], cornerY * 128};
            double light = Math.sin(cornerX * 0.9) * Math.cos(cornerY * 0.7);
            value[corner] = texture == -1 ? 11 << 10 | 3 << 7 | (int) (60 + 25 * light) : (int) (45 + 35 * light);
        }
        scene.tiles[0][x][y] = new Tile(0, x, y);
        scene.tiles[0][x][y].class3 = new ScenegraphMember3(value[0], value[1], value[2], value[3], texture, 0, true);
        Quad.of(points, texture == -1 ? GOURAUD : texture, value).add(builder);
    }

    /** Whether the tile has a texture and is level. */
    private static boolean paved(int x, int y) {
        return x >= 0 && y >= 0 && x % 13 < 4 && y % 9 < 5;
    }

    /** A quad in every kind, seen from both sides, and the same quad with its corners the other way round. */
    private static void sides() {
        size(512, 334);
        View[] views = {new View(6600, -500, 5800, 0, 200, 512), new View(6700, -500, 7600, 1024, 200, 512)};
        for (int kind : new int[] {FLAT, GOURAUD, WATER}) {
            Quad wall = Quad.wall(6500, 6800, 6700, -300, 0, kind, 60, 70, 80, 50);
            for (Quad quad : new Quad[] {wall, wall.turned()}) {
                int seen = 0;
                for (View view : views) {
                    view.use();
                    int software = drawn(software(quad.seenFrom(view)));
                    int ring = drawn(ring(ringOf(quad), 0));
                    check(software > 0 == ring > 0, "the ring leaves out what the software does: " + software + " and "
                            + ring + " pixels");
                    check(ring == 0 || ring > 5000, "a side is there as a whole: " + ring);
                    if (ring > 0) seen++;
                }
                check(seen == 1, "a face has one side");
            }
        }
        System.out.println("Sides: a quad is drawn from the side the software draws it from, and not from the other");
    }

    /**
     * Boxes drawn by {@link Model#render}, which has its own way to turn, project and leave out faces, and which cuts off
     * what is closer than {@value #NEAR} units. It looks for the place to cut in a table of 32,768 / i, where its maths
     * needs 65,536 / i, and ends up halfway there. The ring cuts at the right place, so the client gets the other table
     * here.
     */
    private static void models() throws IOException {
        int[] table = Model.reciprocalTable;
        Model.reciprocalTable = ThreeDimensionalCanvas.divTable2;
        try {
            boxes();
        } finally {
            Model.reciprocalTable = table;
        }
    }

    private static void boxes() throws IOException {
        size(512, 334);
        Random random = new Random(59);
        int boxes = 0;
        int cut = 0;
        long cutPixels = 0;
        long cutDifferent = 0;
        for (int count = 0; count < 500; count++) {
            View view = View.random(random);
            view.use();
            int[] at = view.point(random, count % 3 == 0 ? 60 + random.nextInt(250) : 400 + random.nextInt(2800));
            Model box = box(30 + random.nextInt(130), 30 + random.nextInt(130), 60 + random.nextInt(300),
                    random.nextInt(500) << 7);
            Scene scene = () -> box.render(0, view.sinPitch(), view.cosPitch(), view.sinYaw(), view.cosYaw(),
                    at[0] - view.x, at[1] - view.height, at[2] - view.y, 0);
            FarRing.Builder builder = new FarRing.Builder().chunk(MIDDLE_CHUNK_X, MIDDLE_CHUNK_Y).scenery(0, 0, 0, 0, 0, 0);
            add(builder, box, at[0], at[1], at[2]);
            int[] recorded = recorded(scene, 0);
            if (drawn(recorded) == 0) continue;
            int[] picture = ring(builder.build(), 0);
            boolean whole = IntStream.range(0, 8).allMatch(vertex -> view.depth(at[0] + box.verticesX[vertex],
                    at[1] + box.verticesY[vertex], at[2] + box.verticesZ[vertex]) >= NEAR);
            if (whole) {
                boxes++;
                check(IntStream.range(0, picture.length).allMatch(index -> picture[index] == 0 == (recorded[index] == 0)),
                        "box " + count + " covers the pixels of the client's");
                int apart = (int) IntStream.range(0, picture.length)
                        .filter(index -> GpuTests.distance(picture[index], recorded[index]) > 0).count();
                check(apart <= drawn(recorded) / 200 + 1, "box " + count + " looks like the client's: " + apart + " of "
                        + drawn(recorded) + " pixels are different");
                if (boxes == 1) GpuTests.save(PICTURES, "box", software(scene), picture, width, TOLERANCE);
            } else {
                cut++;
                cutPixels += drawn(recorded);
                for (int index = 0; index < picture.length; index++)
                    if (picture[index] == 0 != (recorded[index] == 0)) cutDifferent++;
                if (cut == 1) GpuTests.save(PICTURES, "box-cut-off", software(scene), picture, width, TOLERANCE);
            }
        }
        System.out.printf(Locale.ROOT, "Models: %d boxes cover exactly the client's pixels; of %d that reach behind the near"
                + " plane, %.2f%% of the pixels are drawn by only one of the two%n", boxes, cut,
                100.0 * cutDifferent / cutPixels);
        check(boxes > 200 && cut > 30 && cutDifferent < 0.02 * cutPixels, "boxes are cut off where the client does it");
    }

    /** A box that stands on its place, with faces in one colour and faces with three. */
    private static Model box(int wide, int deep, int high, int hue) {
        Model model = new Model(-1);
        model.verticesCount = 8;
        model.verticesX = IntStream.range(0, 8).map(vertex -> (vertex & 1) == 0 ? -wide : wide).toArray();
        model.verticesY = IntStream.range(0, 8).map(vertex -> (vertex & 2) == 0 ? 0 : -high).toArray();
        model.verticesZ = IntStream.range(0, 8).map(vertex -> (vertex & 4) == 0 ? -deep : deep).toArray();
        model.faceCount = BOX.length;
        model.faceIndicesX = Arrays.stream(BOX).mapToInt(face -> face[0]).toArray();
        model.faceIndicesY = Arrays.stream(BOX).mapToInt(face -> face[1]).toArray();
        model.faceIndicesZ = Arrays.stream(BOX).mapToInt(face -> face[2]).toArray();
        model.faceRenderTypes = IntStream.range(0, BOX.length).map(face -> face / 2 % 2).toArray();
        model.faceColorsA = IntStream.range(0, BOX.length).map(face -> hue + 30 + face / 2 * 9).toArray();
        model.faceColorsB = IntStream.range(0, BOX.length).map(face -> hue + 40 + face / 2 * 9).toArray();
        model.faceColorsC = IntStream.range(0, BOX.length).map(face -> hue + 50 + face / 2 * 9).toArray();
        model.calculateRadius();
        return model;
    }

    private static void add(FarRing.Builder builder, Model model, int x, int height, int y) {
        for (int face = 0; face < model.faceCount; face++) {
            face(builder, model.faceRenderTypes[face] == 1 ? FLAT : GOURAUD, model.faceColorsA[face], 0);
            int[] corners = {model.faceIndicesX[face], model.faceIndicesY[face], model.faceIndicesZ[face]};
            int[] values = {model.faceColorsA[face], model.faceColorsB[face], model.faceColorsC[face]};
            for (int corner = 0; corner < 3; corner++)
                vertex(builder, x + model.verticesX[corners[corner]], height + model.verticesY[corners[corner]],
                        y + model.verticesZ[corners[corner]], values[corner], Quad.TEXELS[0]);
        }
    }

    /**
     * Quads behind each other, across each other and behind the holes of a texture, in every order in the buffer. The
     * nearest hides the others where it is drawn, and only there.
     */
    private static void depthOrder() throws IOException {
        size(512, 334);
        texture(HOLES, new int[] {0, 0x40c0f8}, index -> (index % 128 / 16 + index / 128 / 16) % 2);
        new View(6650, -500, 5800, 0, 128, 512).use();
        Quad near = Quad.wall(6450, 6700, 6600, -260, 0, HOLES, 0);
        Quad middle = Quad.wall(6400, 6800, 6900, -200, 0, FLAT, RED);
        // Not in round numbers, because where two are equally far away the last one in the buffer wins.
        Quad across = Quad.of(new int[][] {{6553, -100, 6403}, {6907, -100, 7297}, {6907, -300, 7297}, {6553, -300, 6403}},
                GOURAUD, GREEN, GREEN + 9, GREEN + 18, GREEN + 27);
        Quad[][] orders = {{near, middle, across}, {near, across, middle}, {middle, near, across}, {middle, across, near},
                {across, near, middle}, {across, middle, near}};
        for (int samples : SAMPLES) {
            int[] first = ring(ringOf(orders[0]), samples);
            for (Quad[] order : orders)
                check(Arrays.equals(first, ring(ringOf(order), samples)), "the order in the buffer does not matter with "
                        + samples + " samples");
            if (samples == 0) GpuTests.save(PICTURES, "depth", first, width);
        }
        int[] nearAlone = ring(ringOf(near), 0);
        int[] middleAlone = ring(ringOf(middle), 0);
        int[] acrossAlone = ring(ringOf(across), 0);
        for (Quad[] order : new Quad[][] {{near, middle}, {middle, near}}) {
            int[] both = ring(ringOf(order), 0);
            int hiding = 0;
            int holes = 0;
            for (int index = 0; index < both.length; index++) {
                if (nearAlone[index] != 0 && middleAlone[index] != 0) hiding++;
                if (nearAlone[index] == 0 && middleAlone[index] != 0) holes++;
                check(both[index] == (nearAlone[index] != 0 ? nearAlone[index] : middleAlone[index]),
                        "the nearest one is in front at " + index % width + "," + index / width);
            }
            check(hiding > 1000 && holes > 1000, "it hides the other and has holes: " + hiding + ", " + holes);
        }
        int[] crossing = ring(ringOf(middle, across), 0);
        int inFront = 0;
        int inTheBack = 0;
        for (int index = 0; index < crossing.length; index++) {
            if (middleAlone[index] == 0 || acrossAlone[index] == 0) continue;
            if (crossing[index] == middleAlone[index]) inTheBack++;
            else if (crossing[index] == acrossAlone[index]) inFront++;
            else throw new AssertionError("a pixel has the colour of one of the two");
        }
        check(inFront > 300 && inTheBack > 300, "each of two crossing quads is in front somewhere: " + inFront + ", "
                + inTheBack);
        System.out.println("Depth: the nearest of three quads is in front in all six orders, with and without samples; what"
                + " is behind the holes of a texture shows; two quads that cross each hide a part of the other");
    }

    /**
     * Transparent walls between opaque ones, in chunks of their own and in every order in the buffer. They mix with the
     * opaque wall behind them, an opaque one in front hides them, and they hide nothing, also not when they are invisible.
     */
    private static void transparent() throws IOException {
        size(512, 334);
        new View(6650, -500, 5800, 0, 128, 512).use();
        Quad back = Quad.wall(6300, 6950, 7100, -300, 100, FLAT, RED);
        Quad window = Quad.wall(6400, 6800, 6800, -240, 0, FLAT, WHITE);
        Quad front = Quad.wall(6600, 6750, 6600, -300, 100, FLAT, GREEN);
        int red = ThreeDimensionalCanvas.anIntArray1548[RED];
        int green = ThreeDimensionalCanvas.anIntArray1548[GREEN];
        int[] windowAlone = ring(ringOf(window), 0);
        int[] both = ring(ringOf(back, front), 0);
        int[][] orders = {{0, 1, 2}, {0, 2, 1}, {1, 0, 2}, {1, 2, 0}, {2, 0, 1}, {2, 1, 0}};
        for (int transparency : new int[] {1, 64, 128, 219, 255, 256}) {
            for (int[] order : orders) {
                for (boolean oneChunk : new boolean[] {true, false}) {
                    FarRing.Builder builder = new FarRing.Builder().chunk(MIDDLE_CHUNK_X, MIDDLE_CHUNK_Y).terrain(0, 0);
                    for (int number : order) {
                        if (!oneChunk) builder.chunk(MIDDLE_CHUNK_X + 1 + number, MIDDLE_CHUNK_Y).terrain(0, 0);
                        if (number == 0) back.add(builder);
                        else if (number == 1) window.add(builder, transparency);
                        else front.add(builder);
                    }
                    FarRing ring = builder.build();
                    for (int samples : new int[] {0, 4}) {
                        int[] picture = ring(ring, samples);
                        int mixed = 0;
                        int hidden = 0;
                        for (int index = 0; index < picture.length; index++) {
                            if (samples > 0 && (border(windowAlone, index) || border(both, index))) continue;
                            boolean through = windowAlone[index] != 0 && both[index] != green;
                            int behind = both[index];
                            int expected = through ? mixed(0xffffff, behind, transparency) : behind;
                            check(GpuTests.distance(picture[index], expected) <= 1, "with a transparency of " + transparency
                                    + " the pixel " + index % width + "," + index / width + " is "
                                    + Integer.toHexString(picture[index]) + ", not " + Integer.toHexString(expected));
                            if (through && behind == red) mixed++;
                            if (windowAlone[index] != 0 && behind == green) hidden++;
                        }
                        check(mixed > 5000 && hidden > 1000, "a part is seen through the window and a part of it is hidden: "
                                + mixed + ", " + hidden);
                        if (transparency == 128 && samples == 4 && order == orders[0] && oneChunk)
                            GpuTests.save(PICTURES, "transparent", picture, width);
                    }
                }
            }
        }
        // Two windows behind each other mix in the order of the ring, whichever is closer.
        Quad second = Quad.wall(6400, 6800, 6900, -240, 0, FLAT, GREEN);
        for (boolean nearestLast : new boolean[] {true, false}) {
            FarRing.Builder builder = new FarRing.Builder().chunk(MIDDLE_CHUNK_X, MIDDLE_CHUNK_Y).terrain(0, 0);
            (nearestLast ? second : window).add(builder, 128);
            (nearestLast ? window : second).add(builder, 128);
            back.add(builder);
            int[] picture = ring(builder.build(), 0);
            int[] secondAlone = ring(ringOf(second), 0);
            int inBoth = 0;
            for (int index = 0; index < picture.length; index++) {
                if (windowAlone[index] == 0 || secondAlone[index] == 0) continue;
                inBoth++;
                int expected = nearestLast ? mixed(0xffffff, mixed(green, red, 128), 128)
                        : mixed(green, mixed(0xffffff, red, 128), 128);
                check(GpuTests.distance(picture[index], expected) <= 2, "both windows are seen: "
                        + Integer.toHexString(picture[index]) + ", not " + Integer.toHexString(expected));
            }
            check(inBoth > 5000, "the windows are behind each other");
        }
        System.out.println("Transparent: walls with a transparency of 1 to 256 mix with the opaque one behind them and are"
                + " hidden by the one in front, in every order and in one chunk or three; two of them mix in the order of the"
                + " ring");
    }

    /** The colour of a transparent pixel in front of another one. */
    private static int mixed(int colour, int behind, int transparency) {
        int mixed = 0;
        for (int shift = 0; shift < 24; shift += 8)
            mixed |= Math.round(((colour >> shift & 0xff) * (256 - transparency) + (behind >> shift & 0xff) * transparency)
                    / 256f) << shift;
        return mixed;
    }

    /**
     * A decoration that lies inside of its wall, with a face to each side. It shows from the side it looks to, at the same
     * pixels as without the wall. From the other side the wall hides it, which is only a little thicker, and so does what
     * stands in front of the wall, also right in front of it.
     */
    private static void decorations() throws IOException {
        size(300, 200);
        int middle = 52 * 128;
        for (int turn = 0; turn < 8; turn++) {
            int lookX = new int[] {0, 1, 1, 1, 0, -1, -1, -1}[turn];
            int lookY = new int[] {1, 1, 0, -1, -1, -1, 0, 1}[turn];
            double unit = Math.hypot(lookX, lookY);
            for (int inside : new int[] {1, 16, 22, 40}) {
                // From the way it looks: how far to the side, how high and how far in front.
                int[][] places = {{0, -300, 1500}, {900, -300, 1200}, {-2200, -900, 1300}, {300, -1500, 900},
                        {-1500, -200, 3000}, {2600, -250, 560}, {0, -300, -1500}, {1200, -500, -1200}};
                for (int[] place : places) {
                    boolean before = place[2] > 0;
                    int x = middle + (int) ((place[0] * lookY + place[2] * lookX) / unit);
                    int y = middle + (int) ((-place[0] * lookX + place[2] * lookY) / unit);
                    double level = Math.hypot(x - middle, y - middle);
                    int yaw = (int) Math.round(Math.atan2(x - middle, middle - y) / Math.PI * 1024) & 2047;
                    int pitch = (int) Math.round(Math.atan2(-place[1] - 60, level) / Math.PI * 1024);
                    new View(x, place[1], y, yaw, pitch, 700).look();
                    Quad wall = upright(lookX, lookY, 0, 400, 0, 300, RED);
                    Quad wallBack = upright(lookX, lookY, -inside - 10, 400, 0, 300, RED);
                    Quad slit = upright(lookX, lookY, -inside, 40, 30, 90, GREEN);
                    int[] alone = ring(hanging(lookX, lookY, slit, inside + 4), 0);
                    int[] wallAlone = ring(hanging(0, 0, wall, 0, wallBack), 0);
                    int[] picture = ring(hanging(lookX, lookY, slit, inside + 4, wall, wallBack), 0);
                    int slitPixels = drawn(alone);
                    // From the side at 12 degrees the decoration has only a few dozen pixels.
                    check(slitPixels > 30 && drawn(wallAlone) > 4 * slitPixels, "both are in view: " + slitPixels);
                    for (int index = 0; index < picture.length; index++)
                        check(picture[index] == (before && alone[index] != 0 ? alone[index] : wallAlone[index]),
                                "a decoration " + inside + " units inside of its wall that looks to " + lookX + "," + lookY
                                        + ", seen from " + Arrays.toString(place));
                    if (turn == 1 && inside == 16 && place == places[1])
                        GpuTests.save(PICTURES, "decoration", ring(hanging(lookX, lookY, slit, inside + 4, wall, wallBack,
                                upright(lookX, lookY, 100, 60, 0, 60, WHITE)), 4), width);
                    if (!before || inside == 1 || inside == 22) continue;
                    for (int apart : new int[] {10, 25, 100}) {
                        Quad crate = upright(lookX, lookY, apart, 60, 0, 60, WHITE);
                        int[] crateAlone = ring(hanging(0, 0, crate, 0), 0);
                        int[] all = ring(hanging(lookX, lookY, slit, inside + 4, wall, wallBack, crate), 0);
                        for (int index = 0; index < all.length; index++)
                            check(crateAlone[index] == 0 || all[index] == crateAlone[index], "what stands " + apart
                                    + " units in front of the wall hides a decoration, seen from " + Arrays.toString(place));
                    }
                }
            }
        }
        System.out.println("Decorations: 1 to 40 units inside of their wall, they show in all eight directions from the side"
                + " they look to, at the same pixels as without the wall, never from behind, and never through what stands 10"
                + " units or more in front of the wall");
    }

    /** A quad with a side to look at from the front and one from behind, that faces a way from the middle of the scene. */
    private static Quad upright(int lookX, int lookY, int before, int halfWidth, int bottom, int top, int colour) {
        double unit = Math.hypot(lookX, lookY);
        int[][] corners = new int[4][];
        for (int corner = 0; corner < 4; corner++) {
            int side = corner == 0 || corner == 3 ? -halfWidth : halfWidth;
            corners[corner] = new int[] {52 * 128 + (int) Math.round((before * lookX - side * lookY) / unit),
                    corner < 2 ? -bottom : -top, 52 * 128 + (int) Math.round((before * lookY + side * lookX) / unit)};
        }
        return Quad.of(corners, FLAT, colour);
    }

    /** A decoration that comes forward, and other things, with both sides of each. The decoration comes first. */
    private static FarRing hanging(int lookX, int lookY, Quad decoration, int forward, Quad... others) {
        FarRing.Builder builder = new FarRing.Builder().chunk(MIDDLE_CHUNK_X, MIDDLE_CHUNK_Y).scenery(0, 0, 0, 0, 0, 0);
        builder.decoration(lookX, lookY, forward);
        decoration.add(builder);
        decoration.turned().add(builder);
        builder.scenery(0, 0, 0, 0, 0, 0);
        for (Quad other : others) {
            other.add(builder);
            other.turned().add(builder);
        }
        return builder.build();
    }

    /** The GPU gets the triangles of the chunks inside of the square and the view, and no others. */
    private static void chunksDrawn() {
        size(512, 334);
        // One quad in each direction from the camera, 40 tiles away. A chunk to the north has one more triangle than the rest.
        FarRing.Builder builder = new FarRing.Builder();
        int[][] ways = {{0, 1}, {1, 0}, {0, -1}, {-1, 0}};
        for (int way = 0; way < 4; way++) {
            builder.chunk(MIDDLE_CHUNK_X + 5 * ways[way][0], MIDDLE_CHUNK_Y + 5 * ways[way][1]).terrain(0, 0);
            int x = 6656 + ways[way][0] * 40 * 128;
            int y = 6656 + ways[way][1] * 40 * 128;
            for (int count = 0; count < 1 << way; count++)
                Quad.of(new int[][] {{x - 60, 0, y - 60}, {x + 60, 0, y - 60}, {x + 60, 0, y + 60}, {x - 60, 0, y + 60}}, FLAT,
                        WHITE).add(builder, count % 2 * 128);
        }
        FarRing ring = builder.build();
        for (int way = 0; way < 4; way++) {
            // A turn of 512 looks to the west.
            int seen = (4 - way) % 4;
            new View(6656, -1500, 6656, way * 512, 128, 512).look();
            check(trianglesFor(ring, RING_DISTANCE) == 2 << seen, "only the chunk in view is drawn: "
                    + trianglesFor(ring, RING_DISTANCE) + " triangles after a turn of " + way);
            check(trianglesFor(ring, 30) == 0, "nothing of a chunk beyond the distance is drawn");
        }
        new View(6656, -30_000, 6656, 0, 512, 512).look();
        check(trianglesFor(ring, RING_DISTANCE) == 30, "from high above, all of them are");
        System.out.println("Chunks: the GPU gets the triangles of the chunk in front, and none of those behind, beside or"
                + " beyond the distance");
    }

    /** How many triangles OpenGL is given for a picture without recorded ones. */
    private static int trianglesFor(FarRing ring, int distance) {
        int query = GL33C.glGenQueries();
        GL33C.glBeginQuery(GL33C.GL_PRIMITIVES_GENERATED, query);
        ringWith(ring, distance, () -> { }, 0);
        GL33C.glEndQuery(GL33C.GL_PRIMITIVES_GENERATED);
        int triangles = GL33C.glGetQueryObjecti(query, GL33C.GL_QUERY_RESULT);
        GL33C.glDeleteQueries(query);
        return triangles;
    }

    /** The client animates the textures of the chunks that are drawn, as it does those of its own scene, and no others. */
    private static void texturesUsed() {
        size(512, 334);
        FarRing.Builder builder = new FarRing.Builder();
        int[] textures = {WATER, RAILINGS, COBBLES};
        int[] norths = {0, 5, -5};
        for (int number = 0; number < 3; number++) {
            builder.chunk(MIDDLE_CHUNK_X, MIDDLE_CHUNK_Y + norths[number]).terrain(0, 0);
            Quad.wall(6500, 6800, 6656 + norths[number] * 1024 + (number == 0 ? 2000 : 0), -200, 0, textures[number], 0)
                    .add(builder);
        }
        FarRing ring = builder.build();
        // All textures were used last at the same time, which was long ago.
        Arrays.fill(ThreeDimensionalCanvas.anIntArray1546, 0);
        ThreeDimensionalCanvas.anInt1547 = 1000;
        View north = new View(6656, -600, 6656, 0, 128, 512);
        View south = new View(6656, -600, 6656, 1024, 128, 512);
        for (int round = 0; round < 3; round++) {
            for (int kind = 0; kind < 4; kind++) {
                (kind == 1 ? south : north).look();
                int[] expected = kind == 0 ? new int[] {WATER, RAILINGS} : kind == 1 ? new int[] {COBBLES}
                        : kind == 2 ? new int[] {WATER} : new int[0];
                int before = ThreeDimensionalCanvas.anInt1547;
                ringWith(ring, kind == 2 ? 30 : kind == 3 ? 0 : RING_DISTANCE, () -> { }, 0);
                int[] used = IntStream.range(0, 50).filter(id -> ThreeDimensionalCanvas.anIntArray1546[id] >= before)
                        .toArray();
                check(Arrays.equals(used, Arrays.stream(expected).sorted().toArray()), "the textures "
                        + Arrays.toString(expected) + " are used, not " + Arrays.toString(used));
                // The client compares with the count before the frame, so each frame has to raise it.
                check(ThreeDimensionalCanvas.anInt1547 == before + expected.length, "each is counted once");
            }
        }
        System.out.println("Textures: those of the chunks that are drawn count as used, and stop once their chunk is out of"
                + " view, beyond the distance or not shown");
    }

    /**
     * The same triangles as a ring in chunks and as a ring in a single one, which is always drawn as a whole, have to give
     * the same picture from everywhere. One ring is made of hills with boxes that reach past their chunk, the other is
     * Lumbridge.
     *
     * <p>Without samples every pixel has to be the same. With samples the GPU does not repeat itself: two pictures of the
     * very same ring have a few pixels that are {@value #NOISE} of 255 apart at most, so that much is allowed there. The
     * fixture prints how many there are of both.</p>
     */
    private static void culling() throws Exception {
        ThreeDimensionalCanvas.initColorTable(0.8, (byte) 6);
        GpuRenderer.paletteChanged();
        same("hills", hills(200, 300_000), GlFarRingTest::hill, 600);
        if (FarSceneCache.exists()) {
            try (FarSceneCache cache = FarSceneCache.open()) {
                GpuRenderer.paletteChanged();
                FarScene scene = FarScene.build(cache.files(), MIDDLE_CHUNK_X, MIDDLE_CHUNK_Y, 48);
                int[][] ground = scene.heights()[0];
                int west = BASE_X - scene.baseX();
                int south = BASE_Y - scene.baseY();
                FarRing ring = FarSceneExtractor.extract(scene).ring();
                same("Lumbridge", ring, (x, y) -> ground[(x >> 7) + west][(y >> 7) + south], 1200);
            }
        }
        palette();
    }

    private static void same(String name, FarRing ring, IntBinaryOperator ground, int cameras) throws IOException {
        size(640, 420);
        Random random = new Random(62);
        FarRing whole = inOneChunk(ring);
        check(whole.chunks().size() == 1 && whole.triangles() == ring.triangles()
                && whole.vertices().equals(ring.vertices()), "both rings have the same triangles in the same order");
        // The share of the triangles that are drawn, for each kind of camera.
        double[] shares = new double[CAMERAS.length];
        int[] seen = new int[CAMERAS.length];
        int empty = 0;
        int withSamples = 0;
        long rounded = 0;
        long roundedAnyway = 0;
        // Changing the ring uploads it again, so it changes only once for this many cameras.
        int batch = 150;
        for (int first = 0; first < cameras; first += batch) {
            List<View> views = new ArrayList<>();
            List<int[]> pictures = new ArrayList<>();
            for (int number = 0; number < batch; number++) {
                int kind = number % CAMERAS.length;
                View view = anywhere(random, kind, ground);
                views.add(view);
                view.look();
                pictures.add(ring(ring, 0));
                if (number % 5 > 0) continue;
                shares[kind] += (double) trianglesFor(ring, RING_DISTANCE) / ring.triangles();
                seen[kind]++;
            }
            for (int number = 0; number < batch; number++) {
                views.get(number).look();
                int[] expected = ring(whole, 0);
                same(name, views.get(number), expected, pictures.get(number), 0);
                if (drawn(expected) < width * height / 10) empty++;
                if (first == 0 && number < CAMERAS.length)
                    GpuTests.save(PICTURES, "culling-" + name + "-" + number, expected, width);
                pictures.set(number, number % 10 == 9 ? ring(whole, 4) : null);
                if (number % 10 == 9) roundedAnyway += different(pictures.get(number), ring(whole, 4));
            }
            for (int number = 9; number < batch; number += 10) {
                views.get(number).look();
                int[] picture = ring(ring, 4);
                same(name + " with samples", views.get(number), pictures.get(number), picture, NOISE);
                rounded += different(pictures.get(number), picture);
                withSamples++;
            }
        }
        StringBuilder drawn = new StringBuilder();
        for (int kind = 0; kind < CAMERAS.length; kind++)
            drawn.append(String.format(Locale.ROOT, "%s %.0f%% %s", kind == 0 ? "" : ",", 100 * shares[kind] / seen[kind],
                    CAMERAS[kind]));
        System.out.println("Culling: " + name + " looks the same from " + cameras + " cameras with and without leaving out"
                + " chunks. Of its " + ring.triangles() + " triangles the GPU gets" + drawn);
        System.out.println("  In " + withSamples + " of those with 4 samples, " + rounded + " pixels are up to " + NOISE
                + " of 255 apart, and " + roundedAnyway + " between two pictures of the same ring");
        check(empty < cameras / 4 && Arrays.stream(shares).sum() < Arrays.stream(seen).sum() / 2.0,
                "most pictures show something, and most chunks are left out: " + empty);
    }

    private static void same(String name, View view, int[] expected, int[] picture, int tolerance) throws IOException {
        for (int index = 0; index < expected.length; index++) {
            if (GpuTests.distance(expected[index], picture[index]) <= tolerance) continue;
            GpuTests.save(PICTURES, "culling-failed", expected, picture, width, tolerance);
            throw new AssertionError(different(expected, picture) + " pixels of the " + name + " change when chunks are left"
                    + " out, the first at " + index % width + "," + index / width + ", seen from " + view);
        }
    }

    /** A camera over the scene, of one of the kinds in {@link #CAMERAS}. */
    private static View anywhere(Random random, int kind, IntBinaryOperator ground) {
        int x = (20 + random.nextInt(64)) * 128 + random.nextInt(128);
        int y = (20 + random.nextInt(64)) * 128 + random.nextInt(128);
        if (kind == 4) {
            x = (x + 512) / 1024 * 1024 + random.nextInt(3) - 1;
            y = (y + 512) / 1024 * 1024 + random.nextInt(3) - 1;
        }
        int above = kind == 5 ? random.nextInt(200) : 400 + random.nextInt(1400);
        int pitch = kind == 1 ? 512 - random.nextInt(2) * random.nextInt(130) : kind == 2 ? random.nextInt(140)
                : 128 + random.nextInt(256);
        int yaw = kind == 4 && random.nextBoolean() ? random.nextInt(8) * 256 : random.nextInt(2048);
        // The zoom ends at 1,536, for a picture as high as the classic one. It grows with the height of the window.
        int scale = kind == 3 ? 1536 + random.nextInt(4000) : SCALES[random.nextInt(3)];
        return new View(x, ground.applyAsInt(x, y) - above, y, yaw, pitch, scale, random.nextInt(4));
    }

    /** The triangles of a ring in the same order, but all in one chunk. */
    private static FarRing inOneChunk(FarRing ring) {
        FarRing.Builder builder = new FarRing.Builder().chunk(MIDDLE_CHUNK_X, MIDDLE_CHUNK_Y);
        ByteBuffer vertices = ring.vertices();
        for (int at = 0; at < vertices.limit(); ) {
            int face = vertices.getInt(at + FarRing.FACE_OFFSET);
            int logicalPlane = face >> FarRing.LOGICAL_PLANE_SHIFT & FarRing.PLANE_MASK;
            int arrayPlane = face >> FarRing.ARRAY_PLANE_SHIFT & FarRing.PLANE_MASK;
            if ((face & FarRing.SCENERY_BIT) == 0) {
                builder.terrain(logicalPlane, arrayPlane);
            } else {
                int tiles = at + FarRing.FOOTPRINT_OFFSET;
                builder.scenery(logicalPlane, arrayPlane, vertices.getShort(tiles), vertices.getShort(tiles + 2),
                        vertices.getShort(tiles + 4), vertices.getShort(tiles + 6));
                if ((face & FarRing.DROPS_BIT) != 0)
                    builder.drops((face & FarRing.ON_FALL_BIT) != 0);
                else
                    // The two bits of each as a number from -1 to 1.
                    builder.decoration(face << 30 - FarRing.LOOKS_X_SHIFT >> 30,
                            face << 30 - FarRing.LOOKS_Y_SHIFT >> 30, face >> FarRing.FORWARD_SHIFT & FarRing.FORWARD_MASK);
            }
            int data = vertices.getInt(at + FarRing.DATA_OFFSET);
            int transparency = face >> FarRing.TRANSPARENCY_SHIFT & FarRing.TRANSPARENCY_MASK;
            int priority = face >> FarRing.PRIORITY_SHIFT & FarRing.PRIORITY_MASK;
            switch (face & FarRing.KIND_MASK) {
                case GpuTriangleStream.GOURAUD -> builder.gouraud(transparency, priority);
                case GpuTriangleStream.FLAT -> builder.flat(data, transparency, priority);
                default -> builder.texture(data, priority);
            }
            for (int corner = 0; corner < 3; corner++, at += FarRing.VERTEX_BYTES)
                builder.vertex(vertices.getInt(at), vertices.getInt(at + 4), vertices.getInt(at + 8),
                        (int) vertices.getFloat(at + FarRing.VALUE_OFFSET), vertices.getFloat(at + FarRing.TEXEL_OFFSET),
                        vertices.getFloat(at + FarRing.TEXEL_OFFSET + 4));
        }
        return builder.build();
    }

    /** The recorded triangles cover the ring, also where the ring is closer, and transparent ones mix with it. */
    private static void recordedOnTop() throws IOException {
        size(512, 334);
        new View(6650, -500, 5800, 0, 200, 512).use();
        FarRing near = ringOf(Quad.wall(5600, 7700, 6000, -900, 300, FLAT, RED));
        int red = ThreeDimensionalCanvas.anIntArray1548[RED];
        int blue = 0x2040c0;
        for (int transparency : new int[] {0, 128}) {
            Scene square = () -> {
                ThreeDimensionalCanvas.anInt1531 = transparency;
                ThreeDimensionalCanvas.flatTriangle(100, 100, 200, 150, 350, 150, blue);
                ThreeDimensionalCanvas.flatTriangle(100, 200, 200, 350, 350, 150, blue);
                ThreeDimensionalCanvas.anInt1531 = 0;
            };
            int covered = transparency == 0 ? blue : (blue >> 1 & 0x7f7f7f) + (red >> 1 & 0x7f7f7f);
            for (int samples : SAMPLES) {
                int[] picture = ringWith(near, RING_DISTANCE, square, samples);
                if (samples == 4) GpuTests.save(PICTURES, "recorded-on-top-" + transparency, picture, width);
                for (int y = 0; y < height; y++) {
                    for (int x = 0; x < width; x++) {
                        boolean inside = x > 150 && x < 348 && y > 101 && y < 198;
                        boolean outside = x < 148 || x > 351 || y < 98 || y > 201;
                        if (!inside && !outside) continue;
                        int expected = inside ? covered : red;
                        check(GpuTests.distance(picture[y * width + x], expected) <= 2, "at " + x + "," + y + " with "
                                + samples + " samples is " + Integer.toHexString(picture[y * width + x]) + ", not "
                                + Integer.toHexString(expected));
                    }
                }
            }
        }
        System.out.println("Recorded triangles: they cover a ring that is closer, and transparent ones mix with it");
    }

    /** A quad for each plane beside each other. The plane in the arrays of the scene is another one and does not count. */
    private static void planes() {
        size(512, 334);
        FarRing.Builder builder = new FarRing.Builder().chunk(BASE_X / 8, BASE_Y / 8);
        Quad[] quads = new Quad[4];
        for (int plane = 0; plane < 4; plane++) {
            int west = 6300 + plane * 180;
            quads[plane] = Quad.wall(west, west + 120, 6700, -200, 0, plane % 2 == 0 ? FLAT : GOURAUD, RED + plane);
            if (plane < 2) builder.terrain(plane, 3 - plane);
            else builder.scenery(plane, 3 - plane, 1, 1, 1, 1);
            quads[plane].add(builder);
        }
        FarRing ring = builder.build();
        for (int renderPlane = 0; renderPlane < 4; renderPlane++) {
            new View(6600, -500, 5800, 0, 200, 512, renderPlane).use();
            int[] picture = ring(ring, 0);
            check(Arrays.equals(picture, ring(ringOf(Arrays.copyOf(quads, renderPlane + 1)), 0))
                    && drawn(picture) > 2000 * (renderPlane + 1), "only the planes up to " + renderPlane + " are drawn: "
                    + drawn(picture) + " pixels");
        }
        System.out.println("Planes: with the render plane at 0 to 3, the quads up to that plane are drawn and no others");
    }

    /** An object of {@link #seam}: the first and the last tile it stands on, counted from the corner of the scene. */
    private record Stands(int minX, int minY, int maxX, int maxY, int arrayPlane, boolean ground) {

        /** Whether the scene can have it and drew one of its tiles, counted one by one. */
        boolean drawnByScene(byte[] admitted) {
            if (ground || minX < 1 || minY < 1 || minX > SIDE - 2 || minY > SIDE - 2 || maxX >= SIDE || maxY >= SIDE) return false;
            for (int x = minX; x <= maxX; x++)
                for (int y = minY; y <= maxY; y++) if (admitted[(arrayPlane * SIDE + x) * SIDE + y] != 0) return true;
            return false;
        }
    }

    /**
     * The ring leaves out the objects that the scene drew, and nothing else. The picture has to be that of a ring that only
     * has the others. First some objects whose answer is known, and then many on random tiles.
     */
    private static void seam() throws IOException {
        size(512, 334);
        new View(6600, -500, 5800, 0, 200, 512, 3).use();
        byte[] admitted = new byte[4 * SIDE * SIDE];
        admitted[(SIDE + 40) * SIDE + 50] = 1;
        for (int along = 0; along < SIDE; along++) {
            admitted[along] = admitted[along * SIDE] = 1;
            admitted[(SIDE - 1) * SIDE + along] = admitted[along * SIDE + SIDE - 1] = 1;
        }
        Stands[] known = {
                new Stands(40, 50, 40, 50, 1, false), new Stands(40, 50, 42, 53, 1, false),
                new Stands(38, 47, 40, 50, 1, false), new Stands(39, 49, 41, 51, 1, false),
                new Stands(101, 60, 103, 61, 0, false), new Stands(60, 102, 60, 103, 0, false),
                // From here on it is up to the ring.
                new Stands(41, 50, 41, 50, 1, false), new Stands(37, 47, 39, 50, 1, false),
                new Stands(38, 47, 40, 49, 1, false), new Stands(40, 50, 40, 50, 0, false),
                new Stands(40, 50, 40, 50, 2, false), new Stands(40, 50, 40, 50, 1, true),
                new Stands(0, 30, 0, 30, 0, false), new Stands(30, 103, 31, 103, 0, false),
                new Stands(102, 60, 104, 61, 0, false), new Stands(-1, 30, 1, 30, 0, false),
                new Stands(140, 50, 140, 50, 1, false), new Stands(-60, -60, -58, -58, 1, false)};
        for (int index = 0; index < known.length; index++)
            check(known[index].drawnByScene(admitted) == index < 6, "the fixture knows the rule for " + known[index]);
        same("seam", known, admitted);

        Random random = new Random(59);
        int left = 0;
        int drawn = 0;
        for (int count = 0; count < 300; count++) {
            int density = new int[] {2, 20, 300}[count % 3];
            for (int index = 0; index < admitted.length; index++) admitted[index] = (byte) (random.nextInt(density) == 0 ? 1 : 0);
            Stands[] objects = new Stands[known.length];
            for (int index = 0; index < objects.length; index++) {
                int minX = random.nextInt(4) == 0 ? random.nextInt(SIDE + 8) - 4 : random.nextInt(SIDE);
                int minY = random.nextInt(4) == 0 ? SIDE - 1 - random.nextInt(4) : random.nextInt(SIDE);
                objects[index] = new Stands(minX, minY, minX + random.nextInt(4), minY + random.nextInt(4),
                        random.nextInt(4), random.nextInt(10) == 0);
                if (objects[index].drawnByScene(admitted)) left++;
                else drawn++;
            }
            same("seam-" + count, objects, admitted);
        }
        check(drawn(ring(seamRing(known, null), 0)) > drawn(ring(seamRing(new Stands[0], null), 0)) + 10_000,
                "all are drawn if the scene does not say what it drew");
        check(left > 500 && drawn > 500, "both happen: " + left + ", " + drawn);
        System.out.println("Seam: of 5,400 objects the ring leaves " + left + " to the scene, draws " + drawn
                + " and gets none wrong, on the scene's edges, over several tiles and on all planes");
    }

    private static void same(String name, Stands[] objects, byte[] admitted) throws IOException {
        SceneGraph.setFarRingDrawn(true);
        System.arraycopy(admitted, 0, SceneGraph.admittedTiles(), 0, admitted.length);
        int[] picture = ring(seamRing(objects, null), 0);
        SceneGraph.setFarRingDrawn(false);
        int[] expected = ring(seamRing(objects, admitted), 0);
        boolean right = Arrays.equals(expected, picture);
        if (name.equals("seam") || !right) GpuTests.save(PICTURES, name, expected, picture, width, 0);
        check(right, different(expected, picture) + " pixels are wrong in " + name + ": " + Arrays.toString(objects));
    }

    /** A quad for each object beside each other, or only for those that the scene did not draw if there is a mask. */
    private static FarRing seamRing(Stands[] objects, byte[] admitted) {
        FarRing.Builder builder = new FarRing.Builder().chunk(MIDDLE_CHUNK_X, MIDDLE_CHUNK_Y).terrain(0, 0);
        Quad.wall(6140, 6150, 6700, -300, 0, FLAT, WHITE).add(builder);
        for (int index = 0; index < objects.length; index++) {
            Stands object = objects[index];
            if (admitted != null && object.drawnByScene(admitted)) continue;
            if (object.ground) builder.terrain(0, object.arrayPlane);
            else builder.scenery(0, object.arrayPlane, BASE_X + object.minX, BASE_Y + object.minY, BASE_X + object.maxX,
                    BASE_Y + object.maxY);
            int west = 6170 + index % 6 * 145;
            int bottom = -index / 6 * 90;
            Quad.wall(west, west + 120, 6700, bottom - 70, bottom, index % 2 == 0 ? FLAT : GOURAUD, RED + index)
                    .add(builder, index % 5 == 0 ? 100 : 0);
        }
        return builder.build();
    }

    /**
     * The ring reaches to the corners of the square it is drawn in and ends a little behind them. What is further away
     * than the client's integers reach does not come back from the other side.
     */
    private static void farPlane() {
        size(512, 334);
        Random random = new Random(60);
        for (int count = 0; count < 100; count++) {
            View view = View.random(random);
            view.use();
            List<Quad> beyond = new ArrayList<>();
            for (int number = 0; number < 500; number++) {
                int far = 34_000 + random.nextInt(31_000);
                // Ahead beyond the far plane, behind the camera, or to one side.
                int[] middle = switch (number % 3) {
                    case 0 -> view.point(random, far - 3500);
                    case 1 -> view.point(random.nextInt(2000) - 1000, random.nextInt(2000) - 1000, -far);
                    default -> view.point(random.nextBoolean() ? far : -far, random.nextInt(2000) - 1000,
                            100 + random.nextInt(RING_REACH));
                };
                Quad quad = parallelogram(middle, direction(random, 900), direction(random, 900), FLAT, WHITE);
                beyond.add(quad);
                beyond.add(quad.turned());
            }
            int drawn = drawn(ringWith(ringOf(beyond.toArray(new Quad[0])), RING_DISTANCE, () -> { }, 0));
            check(drawn == 0, "what lies beyond the ring, behind the camera or beside the view is not drawn, but " + drawn
                    + " pixels are from " + view);
        }
        for (int tiles : new int[] {60, 100, 150}) {
            int end = 6656 + tiles * 128;
            int wide = 900;
            // The ring ends right behind them. The last two meet in the corner of the square.
            Quad side = Quad.wall(6656 - wide, 6656 + wide, end - 1, -2500, 0, FLAT, WHITE);
            Quad north = Quad.wall(end - wide, end - 1, end - 1, -2500, 0, FLAT, WHITE);
            Quad east = Quad.of(new int[][] {{end - 1, 0, end - 1}, {end - 1, 0, end - wide},
                    {end - 1, -2500, end - wide}, {end - 1, -2500, end - 1}}, FLAT, WHITE);
            for (Quad last : new Quad[] {side, north}) {
                new View(6656, -1500, 6656, last == side ? 0 : 2048 - 256, 128, 256).use();
                FarRing ring = last == side ? ringOf(side, side.turned())
                        : ringOf(north, north.turned(), east, east.turned());
                int[] picture = ringWith(ring, tiles, () -> { }, 0);
                int there = drawn(picture);
                // The camera looks straight at the corner.
                check(IntStream.range(0, height).filter(y -> picture[y * width + width / 2] != 0).count() > 10,
                        "a ring of " + tiles + " tiles is drawn in the middle of the picture");
                check(there > 200, "a ring of " + tiles + " tiles reaches its " + (last == side ? "side: " : "corner: ")
                        + there + " pixels");
                check(drawn(ringWith(ring, tiles / 3, () -> { }, 0)) == 0, "a ring of a third of that does not");
            }
        }
        System.out.println("Far plane: 50,000 quads beyond the ring, behind the camera and beside the view are not drawn, and the sides and"
                + " corners of 60, 100 and 150 tiles are");
    }

    /** What nothing covers has the sky colour while a ring is drawn, and is black without one, whatever the camera says. */
    private static void sky() {
        size(512, 334);
        View view = new View(6650, -500, 5800, 0, 200, 512);
        view.use();
        FarRing ring = ringOf(Quad.wall(6500, 6800, 6300, -300, -100, FLAT, RED));
        int red = ThreeDimensionalCanvas.anIntArray1548[RED];
        int blue = 0x2040c0;
        for (int samples : SAMPLES) {
            for (int colour : new int[] {0x000000, 0x87b4dc, 0xc8dceb, 0x8c9196, 0xc8825a, 0x141c30, 0xffffff, 0x010203}) {
                CAMERA.skyColour = colour;
                int[] picture = ring(ring, samples);
                String where = Integer.toHexString(colour) + " with " + samples + " samples";
                check(picture[0] == colour && picture[picture.length - 1] == colour, "the corners are " + where);
                check(Arrays.stream(picture).anyMatch(pixel -> pixel == red), "the ring is in front of " + where);
                int other = (int) Arrays.stream(picture).filter(pixel -> pixel != colour && pixel != red).count();
                check(samples == 0 ? other == 0 : other < 2000, other + " pixels are neither the ring nor " + where);
                int[] covered = ringWith(ring, RING_DISTANCE, () -> {
                    ThreeDimensionalCanvas.anInt1531 = 128;
                    ThreeDimensionalCanvas.flatTriangle(0, 0, 60, 0, 120, 0, blue);
                    ThreeDimensionalCanvas.anInt1531 = 0;
                }, samples);
                check(GpuTests.distance(covered[10 * width + 10], (blue >> 1 & 0x7f7f7f) + (colour >> 1 & 0x7f7f7f)) <= 2,
                        "a transparent recorded triangle mixes with " + where);
                check(drawn(ringWith(ring, 0, () -> { }, samples)) == 0, "it is black while the camera asks for no ring");
                check(drawn(ringWith(null, RING_DISTANCE, () -> { }, samples)) == 0, "it is black without a ring");
            }
        }
        CAMERA.skyColour = 0;
        System.out.println("Sky: it has the colour of the camera behind a ring, and is black without one");
    }

    /**
     * An endless floor, on which the place of every pixel is known, so each has to have the fog of its distance. It is seen
     * from places within a tile, along the axes and across the corners of the square.
     */
    private static void fog() throws IOException {
        size(512, 334);
        int uniform = 0x40a060;
        texture(HOLES, new int[] {0, uniform}, index -> 1);
        ThreeDimensionalCanvas.anIntArray1548[GREEN] = uniform;
        GpuRenderer.paletteChanged();
        CAMERA.skyColour = 0x87b4dc;
        int[][] fogs = {{60, 0}, {60, 1}, {60, 10}, {60, 30}, {100, 10}, {150, 30}, {40, 30}, {28, 10}, {26, 30}};
        int[] yaws = {0, 256, 700, 1536};
        int fogged = 0;
        int clear = 0;
        int gone = 0;
        for (int kind : new int[] {FLAT, GOURAUD, HOLES}) {
            int far = 6656 + 250 * 128;
            int near = 6656 - 250 * 128;
            Quad floor = Quad.of(new int[][] {{near, 0, near}, {far, 0, near}, {far, 0, far}, {near, 0, far}}, kind,
                    kind == HOLES ? 0 : GREEN);
            FarRing ring = ringOf(floor);
            for (int number = 0; number < fogs.length * yaws.length; number++) {
                int distance = fogs[number / yaws.length][0];
                CAMERA.fogDepth = fogs[number / yaws.length][1];
                View view = new View(6656 + number * 37 % 128, -1900, 6656 + number * 53 % 128, yaws[number % yaws.length],
                        140, 400);
                view.look();
                double start = Math.max(26, distance - CAMERA.fogDepth);
                for (int samples : new int[] {0, 4}) {
                    removeBanding = number % 2 == 0;
                    int[] picture = ringWith(ring, distance, () -> { }, samples);
                    if (kind == FLAT && samples == 4 && number % yaws.length == 1)
                        GpuTests.save(PICTURES, "fog-" + distance + "-" + CAMERA.fogDepth, picture, width);
                    for (int index = 0; index < picture.length; index++) {
                        // The corners of the floor lie on whole pixels, and the client looks for a pixel's colour next to its
                        // centre. So what is seen here lies between these.
                        double closest = Double.MAX_VALUE;
                        double furthest = 0;
                        for (int corner = 0; corner < 4; corner++) {
                            double tiles = tilesAway(view, index % width - 2 + corner % 2 * 5,
                                    index / width - 2 + corner / 2 * 5);
                            closest = Math.min(closest, tiles);
                            furthest = Math.max(furthest, tiles);
                        }
                        if (furthest < start) {
                            clear++;
                            check(GpuTests.distance(picture[index], uniform) <= 1, "there is no fog " + furthest + " tiles away: "
                                    + Integer.toHexString(picture[index]) + " with " + distance + ", " + CAMERA.fogDepth);
                            continue;
                        }
                        if (closest > distance) {
                            gone++;
                            check(picture[index] == CAMERA.skyColour, "the ring ends before " + closest + " tiles: "
                                    + Integer.toHexString(picture[index]) + " with " + distance + ", " + CAMERA.fogDepth);
                            continue;
                        }
                        fogged++;
                        int least = fogged(uniform, closest, start, distance);
                        int most = fogged(uniform, furthest, start, distance);
                        for (int shift = 0; shift <= 16; shift += 8) {
                            int channel = picture[index] >> shift & 0xff;
                            check(channel >= (least >> shift & 0xff) - 2 && channel <= (most >> shift & 0xff) + 2, "the fog from "
                                    + closest + " to " + furthest + " tiles: " + Integer.toHexString(picture[index]) + ", not "
                                    + Integer.toHexString(least) + " to " + Integer.toHexString(most) + " with " + distance + ", "
                                    + CAMERA.fogDepth);
                        }
                    }
                }
            }
        }
        removeBanding = false;
        fogOnWalls(uniform);
        CAMERA.fogDepth = 0;
        CAMERA.skyColour = 0;
        palette();
        System.out.println("Fog: " + fogged + " pixels have the fog of their distance, " + clear + " closer ones have none and "
                + gone + " beyond the ring have the sky colour");
    }

    /** Upright quads right at the ends of the fog, and a new fog and sky in the next picture without another ring. */
    private static void fogOnWalls(int uniform) {
        int sky = CAMERA.skyColour;
        View view = new View(6700, -1000, 6700, 0, 0, 512);
        view.look();
        int middle = height / 2 * width + width / 2;
        CAMERA.fogDepth = 10;
        for (int samples : SAMPLES) {
            for (int[] at : new int[][] {{100 * 128 - 1, 100}, {95 * 128, 50}, {90 * 128, 0}, {26 * 128, 0}}) {
                Quad wall = Quad.wall(6200, 7200, 6700 + at[0], -2000, 0, FLAT, GREEN);
                int expected = mix(uniform, sky, at[1] / 100.0);
                int pixel = ringWith(ringOf(wall), 100, () -> { }, samples)[middle];
                check(GpuTests.distance(pixel, expected) <= 1, "a wall " + at[0] / 128.0 + " tiles away is "
                        + Integer.toHexString(pixel) + ", not " + Integer.toHexString(expected));
                FarRing.Builder builder = new FarRing.Builder().chunk(MIDDLE_CHUNK_X, MIDDLE_CHUNK_Y).terrain(0, 0);
                wall.add(builder, 128);
                pixel = ringWith(builder.build(), 100, () -> { }, samples)[middle];
                expected = mix(expected, sky, 0.5);
                check(GpuTests.distance(pixel, expected) <= 2, "a transparent one is " + Integer.toHexString(pixel)
                        + ", not " + Integer.toHexString(expected));
            }
        }
        FarRing ring = ringOf(Quad.wall(6200, 7200, 6700 + 95 * 128, -2000, 0, FLAT, GREEN));
        ringWith(ring, 100, () -> { }, 0);
        int[] pixels = new int[width * height];
        for (int[] choice : new int[][] {{10, 0xc8825a}, {20, 0xc8825a}, {0, 0x141c30}, {5, 0x141c30}}) {
            CAMERA.fogDepth = choice[0];
            CAMERA.skyColour = choice[1];
            prepare(pixels);
            check(GpuRenderer.begin(width, height, 0, false, CAMERA), "a pass starts");
            GpuRenderer.end(pixels);
            double fog = choice[0] == 0 ? 0 : Math.max(0, (95.0 - 100 + choice[0]) / choice[0]);
            check(pixels[0] == choice[1] && GpuTests.distance(pixels[middle], mix(uniform, choice[1], fog)) <= 1,
                    "the next picture has a fog of " + choice[0] + " tiles into " + Integer.toHexString(choice[1]) + ": "
                            + Integer.toHexString(pixels[middle]));
        }
    }

    /** How far the point of the ground at height 0 that lies behind this point of the picture is, along the longer axis. */
    private static double tilesAway(View view, double pixelX, double pixelY) {
        double right = pixelX - width / 2;
        double down = pixelY - height / 2;
        double level = (view.scale * (double) view.cosPitch() - down * view.sinPitch()) / 65536;
        double drop = (down * view.cosPitch() + view.scale * (double) view.sinPitch()) / 65536;
        if (drop <= 0) return Double.MAX_VALUE;
        double times = -view.height / drop / 65536 / 128;
        return times * Math.max(Math.abs(right * view.cosYaw() - level * view.sinYaw()),
                Math.abs(right * view.sinYaw() + level * view.cosYaw()));
    }

    private static int fogged(int colour, double tiles, double start, int distance) {
        return mix(colour, CAMERA.skyColour, start >= distance ? tiles > distance ? 1 : 0
                : Math.max(0, Math.min(1, (tiles - start) / (distance - start))));
    }

    private static int mix(int first, int second, double share) {
        int mixed = 0;
        for (int shift = 0; shift <= 16; shift += 8)
            mixed |= (int) Math.round((first >> shift & 0xff) * (1 - share) + (second >> shift & 0xff) * share) << shift;
        return mixed;
    }

    /** Pictures without a ring are the same before, between and after pictures with one. */
    private static void nothingLeft() {
        size(1210, 833);
        GlScene courtyard = GlScene.courtyard();
        new View(6650, -500, 5800, 0, 200, 512).use();
        close();
        open();
        int[][] before = new int[SAMPLES.length][];
        for (int index = 0; index < SAMPLES.length; index++) before[index] = recorded(courtyard::draw, SAMPLES[index]);
        FarRing ring = ringOf(Quad.wall(5600, 7700, 6000, -900, 300, FLAT, RED));
        for (int index = SAMPLES.length - 1; index >= 0; index--) {
            String with = " with " + SAMPLES[index] + " samples";
            check(drawn(ring(ring, SAMPLES[index])) == width * height, "the ring is drawn" + with);
            check(Arrays.equals(before[index], ringWith(ring, 0, courtyard::draw, SAMPLES[index])),
                    "a camera that asks for no ring gets the picture without one" + with);
            check(drawn(ringWith(ring, RING_DISTANCE, courtyard::draw, SAMPLES[index])) > 0, "both are drawn" + with);
            check(Arrays.equals(before[index], recorded(courtyard::draw, SAMPLES[index])),
                    "nothing is left of a ring that was taken away" + with);
        }
        System.out.println("Without a ring: the same picture before one was set, while the camera asks for none and after it"
                + " was taken away");
    }

    /** The renderer closes its backend when nobody is logged in, and opens another one later. */
    private static void reopened() {
        size(512, 334);
        new View(6650, -500, 5800, 0, 200, 512).use();
        FarRing first = ringOf(Quad.wall(6450, 6700, 6600, -260, 0, FLAT, RED));
        FarRing second = ringOf(Quad.wall(6450, 6700, 6600, -260, 0, FLAT, GREEN));
        int[] opened = new int[1];
        GpuRenderer.setOpener(() -> {
            opened[0]++;
            return new GlBackend();
        });
        CAMERA.ringDistance = RING_DISTANCE;
        GpuRenderer.setFarRing(first);
        int[] picture = pass();
        check(drawn(picture) > 5000, "a ring from before there was a backend is drawn");
        for (int round = 0; round < 3; round++) {
            GpuRenderer.release();
            check(Arrays.equals(picture, pass()), "a new backend draws the ring again");
        }
        GpuRenderer.setFarRing(second);
        int[] other = pass();
        check(drawn(other) == drawn(picture) && !Arrays.equals(other, picture), "another ring takes its place");
        GpuRenderer.release();
        GpuRenderer.setFarRing(first);
        check(Arrays.equals(picture, pass()), "a ring that was changed while there was no backend is drawn");
        GpuRenderer.setFarRing(null);
        check(drawn(pass()) == 0, "without a ring the picture is black");
        GpuRenderer.release();
        check(drawn(pass()) == 0 && opened[0] == 6, "and stays black in a new backend: " + opened[0]);
        GpuRenderer.release();
        System.out.println("Reopened: the ring is drawn again by every new backend, and replaced or gone when told so");
    }

    private static int[] pass() {
        int[] pixels = new int[width * height];
        Arrays.fill(pixels, 0x5a5a5a5a);
        prepare(pixels);
        check(GpuRenderer.render(pixels, width, height, 4, false, CAMERA, () -> { }), GpuRenderer.status());
        return pixels;
    }

    /** An OpenGL error while the ring is uploaded turns the renderer off, and the caller draws in software. */
    private static void failure() {
        GpuRenderer.setOpener(GlBackend::new);
        GpuRenderer.setFarRing(ringOf(Quad.wall(6450, 6700, 6600, -260, 0, FLAT, RED)));
        pass();
        GpuRenderer.setFarRing(ringOf(Quad.wall(6450, 6700, 6600, -260, 0, FLAT, GREEN)));
        // There is no such thing to turn on, so whoever asks for errors next finds this one.
        GL33C.glEnable(GL33C.GL_TRIANGLES);
        PrintStream errors = System.err;
        ByteArrayOutputStream lines = new ByteArrayOutputStream();
        System.setErr(new PrintStream(lines, true));
        try {
            check(!GpuRenderer.render(new int[width * height], width, height, 4, false, CAMERA, () -> { }),
                    "the software has to draw");
        } finally {
            System.setErr(errors);
        }
        check(!GpuRenderer.available() && GpuRenderer.status().contains("Uploading 2 triangles")
                && lines.toString().contains(GpuRenderer.status()), "the renderer says why it is off: " + lines);
        System.out.println("Failure: the renderer turns itself off. " + GpuRenderer.status());
    }

    /**
     * The time the GPU needs for a million triangles, hills of 376 by 376 tiles with boxes on them: for the chunks in view,
     * and for all of them.
     */
    private static void speed() throws IOException {
        open();
        ThreeDimensionalCanvas.initColorTable(0.8, (byte) 6);
        FarRing ring = hills(376, 1_000_000);
        FarRing whole = inOneChunk(ring);
        View view = new View(6656, -1300, 6656, 200, 170, 512);
        // An idle card has low clocks and takes twice as long. It needs about a second of work to raise them.
        size(1920, 1080);
        view.use();
        long started = System.nanoTime();
        while (System.nanoTime() - started < 1_500_000_000L) ring(whole, 16);
        for (int[] size : new int[][] {{1210, 833}, {1920, 1080}}) {
            size(size[0], size[1]);
            view.use();
            int[] pixels = new int[width * height];
            for (int samples : new int[] {0, 4, 16}) {
                double[] times = new double[3];
                for (int with = 0; with < 3; with++) {
                    GpuRenderer.setFarRing(with == 0 ? null : with == 1 ? whole : ring);
                    CAMERA.ringDistance = RING_DISTANCE;
                    for (int frame = -20; frame < 100; frame++) {
                        if (frame == 0) ClientPerformance.start(60, "GlFarRingTest", 60, "", "");
                        prepare(pixels);
                        check(GpuRenderer.begin(width, height, samples, false, CAMERA), "a pass starts");
                        GpuRenderer.end(pixels);
                    }
                    ClientPerformance.stop();
                    times[with] = drawingTime();
                }
                if (samples == 4) GpuTests.save(PICTURES, "million-triangles-" + width, pixels, width);
                check(drawn(pixels) > pixels.length / 2, "the hills fill the view");
                System.out.printf(Locale.ROOT, "%d triangles at %dx%d with %d samples: the GPU draws for %.2f ms, for %.2f"
                        + " ms if no chunk is left out, and for %.2f ms without the ring (medians)%n", ring.triangles(),
                        width, height, samples, times[2], times[1], times[0]);
            }
        }
        close();
    }

    /** The median time the GPU spent on a picture in the last capture, in milliseconds. */
    private static double drawingTime() {
        Matcher matcher = Pattern.compile("\"gpuDrawing\":\\{\"samples\":100,.*?\"medianMs\":([0-9.E-]+)")
                .matcher(ClientPerformance.json());
        check(matcher.find(), "the capture has the time of 100 pictures");
        return Double.parseDouble(matcher.group(1));
    }

    private static FarRing hills(int tiles, int triangles) {
        Random random = new Random(61);
        FarRing.Builder builder = new FarRing.Builder();
        int first = 52 - tiles / 2;
        int side = tiles / 8;
        long boxes = (triangles - 2 * tiles * tiles) / BOX.length;
        for (int chunk = 0; chunk < side * side; chunk++) {
            int west = (first + chunk % side * 8) * 128;
            int south = (first + chunk / side * 8) * 128;
            builder.chunk((BASE_X + first) / 8 + chunk % side, (BASE_Y + first) / 8 + chunk / side).terrain(0, 0);
            for (int tile = 0; tile < 64; tile++) {
                int x = west + tile % 8 * 128;
                int y = south + tile / 8 * 128;
                int[][] corners = {{x, 0, y}, {x + 128, 0, y}, {x + 128, 0, y + 128}, {x, 0, y + 128}};
                for (int[] corner : corners) corner[1] = hill(corner[0], corner[2]);
                Quad.of(corners, GOURAUD, Arrays.stream(corners)
                        .mapToInt(corner -> 11 << 10 | 3 << 7 | 50 - corner[1] / 12).toArray()).add(builder);
            }
            builder.scenery(0, 0, 0, 0, 0, 0);
            for (long box = boxes * chunk / (side * side); box < boxes * (chunk + 1) / (side * side); box++) {
                int x = west + random.nextInt(1024);
                int y = south + random.nextInt(1024);
                add(builder, box(20 + random.nextInt(40), 20 + random.nextInt(40), 60 + random.nextInt(260),
                        random.nextInt(60) << 7), x, hill(x, y) + 10, y);
            }
        }
        return builder.build();
    }

    private static int hill(int x, int y) {
        return (int) (-200 * Math.sin(x * 0.0011) * Math.cos(y * 0.0013) - 120 * Math.sin(x * 0.004 + y * 0.003));
    }

    /**
     * A parallelogram somewhere in the view, in any direction, up to 300 pixels long. With a texture it is at least as
     * large as a tile, because the client rounds the corners to whole units, which bends a smaller one right in front of
     * the camera.
     */
    private static Quad random(Random random, View view, int kind) {
        while (true) {
            double depth = 120 * Math.pow(220, random.nextDouble());
            double wide = (10 + random.nextInt(140)) * depth / view.scale;
            double high = (10 + random.nextInt(140)) * depth / view.scale;
            if (kind >= 0 && Math.min(wide, high) < 64) continue;
            double[] along = direction(random, wide);
            double[] up = direction(random, high);
            int hue = 1 + random.nextInt(511) << 7;
            int[] value = IntStream.range(0, 4).map(corner -> kind == GOURAUD ? hue + 4 + random.nextInt(120)
                    : kind == FLAT ? WHITE : 0).toArray();
            Quad quad = parallelogram(view.point(random, depth), along, up, kind, value);
            if (quad.inReach(view)) return quad;
        }
    }

    private static Quad parallelogram(int[] middle, double[] along, double[] up, int kind, int... value) {
        int[][] corners = new int[4][3];
        for (int axis = 0; axis < 3; axis++) {
            int first = (int) Math.round(along[axis]);
            int second = (int) Math.round(up[axis]);
            corners[0][axis] = middle[axis] - first - second;
            corners[1][axis] = middle[axis] + first - second;
            corners[2][axis] = middle[axis] + first + second;
            corners[3][axis] = middle[axis] - first + second;
        }
        return Quad.of(corners, kind, value);
    }

    private static double[] direction(Random random, double length) {
        double[] direction = {random.nextGaussian(), random.nextGaussian(), random.nextGaussian()};
        double now = Math.sqrt(Arrays.stream(direction).map(part -> part * part).sum());
        return Arrays.stream(direction).map(part -> part * length / now).toArray();
    }

    private static void face(FarRing.Builder builder, int kind, int value, int transparency) {
        if (kind == FLAT) builder.flat(ThreeDimensionalCanvas.anIntArray1548[value], transparency, 0);
        else if (kind == GOURAUD) builder.gouraud(transparency, 0);
        else builder.texture(kind, 0);
    }

    private static void vertex(FarRing.Builder builder, int x, int height, int y, int value, int[] texel) {
        builder.vertex(BASE_X * 128 + x, height, BASE_Y * 128 + y, value, texel[0], texel[1]);
    }

    private static FarRing ringOf(Quad... quads) {
        FarRing.Builder builder = new FarRing.Builder().chunk(MIDDLE_CHUNK_X, MIDDLE_CHUNK_Y).terrain(0, 0);
        for (Quad quad : quads) quad.add(builder);
        return builder.build();
    }

    /** The two white triangles of a quad whose corners are pixels already, if they look this way. */
    private static Scene projected(int[] x, int[] y) {
        return () -> {
            for (int[] corners : Quad.TRIANGLES) {
                int a = corners[0];
                int b = corners[1];
                int c = corners[2];
                if (ThreeDimensionalCanvas.frontFacing(x[a] - x[b], y[c] - y[b], y[a] - y[b], x[c] - x[b]))
                    ThreeDimensionalCanvas.flatTriangle(y[a], y[b], y[c], x[a], x[b], x[c], 0xffffff);
            }
        };
    }

    /** Fills the client's palette with colours of which none is black. */
    private static void palette() {
        int[] palette = ThreeDimensionalCanvas.anIntArray1548;
        for (int index = 0; index < palette.length; index++) palette[index] = index * 0x1f3b57 & 0xffffff | 1;
        palette[WHITE] = 0xffffff;
        palette[RED] = 0xc02010;
        palette[GREEN] = 0x10b030;
        GpuRenderer.paletteChanged();
    }

    /** Puts a texture into its slot. {@code entry} picks the colour of a texel from its number. */
    private static void texture(int id, int[] colours, IntUnaryOperator entry) {
        byte[] texels = new byte[GlTextures.SIDE * GlTextures.SIDE];
        for (int index = 0; index < texels.length; index++) texels[index] = (byte) entry.applyAsInt(index);
        ThreeDimensionalCanvas.textures[id] = new IndexedSprite(GlTextures.SIDE, GlTextures.SIDE, 0, 0, GlTextures.SIDE,
                GlTextures.SIDE, texels, colours);
        ThreeDimensionalCanvas.anIntArrayArray1549[id] = colours.clone();
        GpuRenderer.textureChanged(id);
    }

    private static int drawn(int[] picture) {
        int count = 0;
        for (int pixel : picture) if (pixel != 0) count++;
        return count;
    }

    private static int different(int[] first, int[] second) {
        int count = 0;
        for (int index = 0; index < first.length; index++) if (first[index] != second[index]) count++;
        return count;
    }

    /** Whether the pixel, one beside it or the end of the picture is black, so that an edge can lie there. */
    private static boolean edge(int[] picture, int index) {
        int x = index % width;
        int y = index / width;
        if (x == 0 || y == 0 || x == width - 1 || y == height - 1) return true;
        for (int row = index - width; row <= index + width; row += width)
            for (int at = row - 1; at <= row + 1; at++) if (picture[at] == 0) return true;
        return false;
    }

    /** Whether a pixel beside this one has another colour, or the picture ends. */
    private static boolean border(int[] picture, int index) {
        int x = index % width;
        int y = index / width;
        if (x == 0 || y == 0 || x == width - 1 || y == height - 1) return true;
        for (int row = index - width; row <= index + width; row += width)
            for (int at = row - 1; at <= row + 1; at++) if (picture[at] != picture[index]) return true;
        return false;
    }

    private static boolean inView(int x, int y) {
        return x > 1 && y > 1 && x < width - 2 && y < height - 2;
    }

    /**
     * Where the drawn part of the picture ends at each of the four corners, in the client's pixels: the pixel furthest in
     * the direction between the two edges of the corner. No other point of the quad is as far in that direction.
     */
    private static double[][] tips(int[] picture, int[] x, int[] y) {
        double[][] outwards = new double[4][2];
        for (int corner = 0; corner < 4; corner++) {
            for (int beside = 1; beside <= 3; beside += 2) {
                double fromX = x[corner] - x[(corner + beside) % 4];
                double fromY = y[corner] - y[(corner + beside) % 4];
                double length = Math.hypot(fromX, fromY);
                outwards[corner][0] += fromX / length;
                outwards[corner][1] += fromY / length;
            }
        }
        double[] furthest = new double[4];
        Arrays.fill(furthest, Double.NEGATIVE_INFINITY);
        double[][] tips = new double[4][2];
        for (int index = 0; index < picture.length; index++) {
            if (picture[index] == 0) continue;
            // The client fills the pixel (x, y) for the point (x + 1, y).
            double pointX = index % width + 1;
            double pointY = index / width;
            for (int corner = 0; corner < 4; corner++) {
                double along = pointX * outwards[corner][0] + pointY * outwards[corner][1];
                if (along <= furthest[corner]) continue;
                furthest[corner] = along;
                tips[corner][0] = pointX;
                tips[corner][1] = pointY;
            }
        }
        return tips;
    }

    /** The angle of a quad at one of its corners in the picture, in degrees. */
    private static double angle(int[] x, int[] y, int corner) {
        int next = (corner + 1) % 4;
        int last = (corner + 3) % 4;
        double turn = Math.atan2(y[next] - y[corner], x[next] - x[corner])
                - Math.atan2(y[last] - y[corner], x[last] - x[corner]);
        return Math.toDegrees(Math.abs(Math.IEEEremainder(turn, 2 * Math.PI)));
    }

    private static double distance(double[] first, double[] second) {
        return Math.max(Math.abs(first[0] - second[0]), Math.abs(first[1] - second[1]));
    }

    private static void size(int width, int height) {
        GlFarRingTest.width = width;
        GlFarRingTest.height = height;
        int[] heights = new int[9];
        for (int index = 0; index < heights.length; index++) {
            int angle = 128 + index * 32 + 15;
            heights[index] = (600 + angle * 3) * ThreeDimensionalCanvas.sineTable[angle] >> 16;
        }
        SceneGraph.preCalcFrustrumTable(heights, width, height, 500, 800, false);
    }

    private static int[] software(Scene scene) {
        int[] pixels = new int[width * height];
        prepare(pixels);
        scene.draw();
        return pixels;
    }

    /** The scene as the client projects it, drawn by the backend without a ring. */
    private static int[] recorded(Scene scene, int samples) {
        return ringWith(null, RING_DISTANCE, scene, samples);
    }

    private static int[] ring(FarRing ring, int samples) {
        return ringWith(ring, LARGE_DISTANCE, () -> { }, samples);
    }

    /** Starts from a picture full of rubbish, because every pixel has to be written. */
    private static int[] ringWith(FarRing ring, int distance, Scene scene, int samples) {
        int[] pixels = new int[width * height];
        Arrays.fill(pixels, 0x5a5a5a5a);
        prepare(pixels);
        CAMERA.ringDistance = distance;
        GpuRenderer.setFarRing(ring);
        check(GpuRenderer.begin(width, height, samples, removeBanding, CAMERA), "a pass starts");
        scene.draw();
        GpuRenderer.end(pixels);
        return pixels;
    }

    private static void prepare(int[] pixels) {
        Drawable.putPixels(width, height, pixels);
        ThreeDimensionalCanvas.init3D(width, height);
        ThreeDimensionalCanvas.anInt1531 = 0;
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
