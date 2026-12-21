import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import java.util.TreeSet;
import java.util.stream.IntStream;

import luna.ClientConfigurationFixture;
import org.lwjgl.opengl.GL33C;

/**
 * Verifies the anti aliasing of {@link GlBackend}: which pixels it may change and to what, which number of samples is
 * used, and that buffers are neither lost nor kept. Needs a GPU, see {@link GpuTests}.
 *
 * <p>Saves {@link GlScene} in software and with each number of samples in the folder {@code gl-msaa} of the working
 * folder, with the differences, see {@link GpuTests#save}. An enlarged part of it is saved without, with 8 and with 16
 * samples next to each other.</p>
 */
public final class GlMsaaTest {

    private static final Path PICTURES = Path.of("gl-msaa");
    private static final int[] COUNTS = {0, 2, 4, 8, 16};
    private static final int WHITE = 0xffffff;
    private static final int TEXTURE = 3;
    /** The part of the scene that is saved enlarged. */
    private static final int PART_TOP = 370;
    private static final int PART_WIDTH = 150;
    private static final int PART_HEIGHT = 190;

    private static final GlScene SCENE = GlScene.courtyard();

    private static GlBackend backend;
    private static int width;
    private static int height;

    /** A triangle in the client's pixels. */
    private record Triangle(int[] x, int[] y) {

        static Triangle random(Random random) {
            int[] x = new int[3];
            int[] y = new int[3];
            int reach = 10 + random.nextInt(Math.min(width, height));
            int left = random.nextInt(width - reach / 2) - reach / 4;
            int top = random.nextInt(height - reach / 2) - reach / 4;
            for (int corner = 0; corner < 3; corner++) {
                x[corner] = left + random.nextInt(reach);
                y[corner] = top + random.nextInt(reach);
            }
            Triangle triangle = new Triangle(x, y);
            return triangle.doubleArea() == 0 ? random(random) : triangle;
        }

        private double doubleArea() {
            return cross(0, x[2], y[2]);
        }

        /** Twice the area between a point and the edge that starts at a corner, with a sign for the side. */
        private double cross(int corner, double pointX, double pointY) {
            int next = (corner + 1) % 3;
            return (double) (x[next] - x[corner]) * (pointY - y[corner])
                    - (double) (y[next] - y[corner]) * (pointX - x[corner]);
        }

        /**
         * 1 if the whole pixel is inside of the triangle, -1 if it is outside, 0 if an edge may cross it. The offset in
         * the vertex shader puts the centre of the pixel (x, y) at (x + 63/64, y).
         */
        int side(int pixelX, int pixelY) {
            double sign = Math.signum(doubleArea());
            boolean inside = true;
            for (int corner = 0; corner < 3; corner++) {
                int within = 0;
                for (double dx = -0.5; dx <= 0.5; dx++)
                    for (double dy = -0.5; dy <= 0.5; dy++)
                        if (sign * cross(corner, pixelX + 63 / 64.0 + dx, pixelY + dy) > 0) within++;
                if (within == 0) return -1;
                inside &= within == 4;
            }
            return inside ? 1 : 0;
        }

        /** How much a value changes from one pixel to the next at most, when it has these values at the corners. */
        double steepest(int[] values) {
            double acrossB = values[1] - values[0];
            double acrossC = values[2] - values[0];
            double alongX = (acrossB * (y[2] - y[0]) - acrossC * (y[1] - y[0])) / doubleArea();
            double alongY = (acrossC * (x[1] - x[0]) - acrossB * (x[2] - x[0])) / doubleArea();
            return Math.max(Math.abs(alongX), Math.abs(alongY));
        }

        void flat(GpuTriangleStream stream, int rgb) {
            stream.flat(y[0], y[1], y[2], x[0], x[1], x[2], rgb, 0);
        }

        void gouraud(GpuTriangleStream stream, int[] index) {
            stream.gouraud(y[0], y[1], y[2], x[0], x[1], x[2], index[0], index[1], index[2], 0);
        }

        void texture(GpuTriangleStream stream, int[] shade) {
            int z = 400;
            stream.texture(y[0], y[1], y[2], x[0], x[1], x[2], shade[0], shade[1], shade[2], -150, 90, -110, -70, -100, 120,
                    z, z + 60, z - 40, TEXTURE);
        }
    }

    public static void main(String[] args) throws Exception {
        usableSamples();
        Archive textures = GlScene.textures();
        boolean ran;
        try (ClientConfigurationFixture configuration = ClientConfigurationFixture.install()) {
            ran = GpuTests.run("GlMsaaTest", () -> {
                Files.createDirectories(PICTURES);
                steppingDown();
                backend = new GlBackend();
                try {
                    requests();
                    edges();
                    sharedEdges();
                    insidePixels();
                    averagedTextures();
                    colourRange();
                    textureEdges();
                    if (textures == null) System.out.println("No cache in data/bootstrap, skipped the scene");
                    else scene(textures);
                    speed(textures != null);
                    memory();
                } finally {
                    ThreeDimensionalCanvas.jagged = true;
                    GpuRenderer.setBackend(null);
                    backend.close();
                }
            });
        }
        if (ran) System.out.println("GlMsaaTest passed, pictures in " + PICTURES.toAbsolutePath());
    }

    private static void usableSamples() {
        int[][] cases = {{0, 32, 0}, {1, 32, 0}, {-4, 32, 0}, {2, 32, 2}, {3, 32, 2}, {4, 32, 4}, {7, 32, 4}, {8, 32, 8},
                {15, 32, 8}, {16, 32, 16}, {32, 32, 16}, {1000, 32, 16}, {16, 16, 16}, {16, 8, 8}, {1000, 8, 8}, {16, 6, 4},
                {16, 4, 4}, {16, 1, 0}, {16, 0, 0}, {2, 8, 2}};
        for (int[] values : cases)
            check(GlTarget.usableSamples(values[0], values[1]) == values[2], values[0] + " samples of a driver with "
                    + values[1] + " are " + GlTarget.usableSamples(values[0], values[1]) + ", not " + values[2]);
    }

    /**
     * An OpenGL error that is already waiting makes the first attempt look as if there was no memory. A real lack of it
     * would take all the memory of the GPU from the other programs.
     */
    private static void steppingDown() {
        PrintStream console = System.err;
        ByteArrayOutputStream log = new ByteArrayOutputStream();
        GlContext context = GlContext.open();
        try {
            System.setErr(new PrintStream(log, true));
            int most = GlTarget.usableSamples(16, context.maxSamples());
            check(most >= 4, "the driver has at least 4 samples: " + most);
            GlTarget target = new GlTarget(context);
            check(target.samples() == 0, "there are no samples before the first picture");
            read(target, 64, 48, 0, 0);
            GL33C.glEnable(-1);
            read(target, 64, 48, most, most / 2);
            read(target, 60, 40, most, most / 2);
            check(log.toString().lines().count() == 1 && log.toString().contains(most + " samples"),
                    "fewer samples are logged: " + log);
            GL33C.glEnable(-1);
            read(target, 64, 48, 2, 0);
            read(target, 64, 48, 0, 0);
            read(target, 64, 48, 4, 4);
            read(target, 640, 480, most, most);
            check(log.toString().lines().count() == 1, "they are logged once: " + log);
            target.close();
            target.close();
        } finally {
            System.setErr(console);
            context.close();
        }
        System.out.println("Without memory for the samples: " + log.toString().strip());
    }

    /** Draws a picture of one colour and checks that it comes back and what it was drawn with. */
    private static void read(GlTarget target, int width, int height, int wanted, int expected) {
        int[] pixels = new int[width * height];
        target.bind(width, height, wanted);
        GL33C.glClearColor(0x12 / 255f, 0x34 / 255f, 0x56 / 255f, 1);
        GL33C.glClear(GL33C.GL_COLOR_BUFFER_BIT);
        target.read(pixels);
        check(Arrays.stream(pixels).allMatch(pixel -> pixel == 0x123456), wanted + " samples read back");
        // A driver may give more than it is asked for.
        check(expected == 0 ? target.samples() == 0 : target.samples() >= expected && target.samples() < 2 * expected,
                wanted + " samples become " + target.samples() + ", not " + expected);
    }

    /** More samples than there are give the most there are, and a picture without samples is the same before and after. */
    private static void requests() {
        size(200, 150);
        GpuTriangleStream stream = new GpuTriangleStream();
        Random random = new Random(1);
        for (int triangle = 0; triangle < 50; triangle++)
            Triangle.random(random).flat(stream, random.nextInt(0x1000000));
        int[] plain = draw(stream, 0);
        check(backend.samplesInUse() == 0, "no samples are in use");
        StringBuilder line = new StringBuilder("Samples in use on a card with " + backend.maxSamples() + ":");
        int[] most = draw(stream, 16);
        for (int wanted : new int[] {1, 2, 3, 4, 8, 12, 16, 24, 32, 64, 1_000_000, -1}) {
            int[] pixels = draw(stream, wanted);
            int expected = GlTarget.usableSamples(wanted, backend.maxSamples());
            int used = backend.samplesInUse();
            line.append(' ').append(wanted).append("->").append(used);
            check(expected == 0 ? used == 0 : used >= expected, line.toString());
            if (wanted >= 16) check(Arrays.equals(pixels, most), wanted + " samples look like the highest number");
            if (expected == 0) check(Arrays.equals(pixels, plain), wanted + " samples look like none");
            check(Arrays.equals(draw(stream, 0), plain), "after " + wanted + " samples a picture without is the same");
        }
        System.out.println(line);
    }

    /** A white triangle on black. Only pixels that an edge crosses may be grey. */
    private static void edges() throws IOException {
        size(200, 150);
        int greysBefore = 0;
        int pixelsBefore = 0;
        for (int count : COUNTS) {
            Random random = new Random(46);
            TreeSet<Integer> greys = new TreeSet<>();
            int greyPixels = 0;
            int whole = 0;
            for (int number = 0; number < 100; number++) {
                Triangle triangle = Triangle.random(random);
                GpuTriangleStream stream = new GpuTriangleStream();
                triangle.flat(stream, WHITE);
                int[] pixels = draw(stream, count);
                if (number == 0) GpuTests.save(PICTURES, "edge-" + count, enlarged(pixels, 0, 0, width, height, 4), 4 * width);
                for (int index = 0; index < pixels.length; index++) {
                    int pixel = pixels[index];
                    check(pixel == (pixel & 0xff) * 0x010101, "white on black gives greys: " + Integer.toHexString(pixel));
                    int side = triangle.side(index % width, index / width);
                    if (side != 0) {
                        whole++;
                        check(pixel == (side > 0 ? WHITE : 0), "with " + count + " samples a pixel "
                                + (side > 0 ? "inside" : "outside") + " is " + Integer.toHexString(pixel));
                    } else if (pixel != 0 && pixel != WHITE) {
                        greyPixels++;
                        greys.add(pixel & 0xff);
                    }
                }
            }
            System.out.println("White on black with " + count + " samples: " + greys.size() + " greys in " + greyPixels
                    + " pixels, " + whole + " pixels without an edge are unchanged");
            check(count == 0 ? greys.isEmpty() : greys.size() > greysBefore && greyPixels > pixelsBefore,
                    "more samples give more greys: " + greys);
            greysBefore = greys.size();
            pixelsBefore = greyPixels;
        }
    }

    /** Connected triangles of all shapes over the whole view, in front of red. */
    private static void sharedEdges() {
        size(640, 480);
        int triangles = 0;
        for (int round = 0; round < 20; round++) {
            Random random = new Random(round);
            int cell = 8 + round * 4;
            int columns = width / cell + 3;
            int rows = height / cell + 3;
            int[][] x = new int[rows + 1][columns + 1];
            int[][] y = new int[rows + 1][columns + 1];
            for (int row = 0; row <= rows; row++) {
                for (int column = 0; column <= columns; column++) {
                    x[row][column] = (column - 1) * cell + random.nextInt(cell * 3 / 4) - cell / 4;
                    y[row][column] = (row - 1) * cell + random.nextInt(cell * 3 / 4) - cell / 4;
                }
            }
            GpuTriangleStream stream = new GpuTriangleStream();
            stream.flat(-10, -10, 3 * height, -10, 3 * width, -10, 0xff0000, 0);
            for (int row = 0; row < rows; row++) {
                for (int column = 0; column < columns; column++) {
                    Triangle upper = new Triangle(new int[] {x[row][column], x[row][column + 1], x[row + 1][column]},
                            new int[] {y[row][column], y[row][column + 1], y[row + 1][column]});
                    Triangle lower = new Triangle(new int[] {x[row + 1][column + 1], x[row + 1][column], x[row][column + 1]},
                            new int[] {y[row + 1][column + 1], y[row + 1][column], y[row][column + 1]});
                    upper.flat(stream, WHITE);
                    lower.flat(stream, WHITE);
                    triangles += 2;
                }
            }
            for (int count : COUNTS) {
                int[] pixels = draw(stream, count);
                for (int index = 0; index < pixels.length; index++)
                    check(pixels[index] == WHITE, "with " + count + " samples the background shows between two triangles at "
                            + index % width + "," + index / width + ": " + Integer.toHexString(pixels[index]));
            }
        }
        System.out.println("Shared edges: no pixel shows the background between " + triangles
                + " connected triangles, with any number of samples");
    }

    /**
     * Gouraud shaded and textured triangles: a pixel that the triangle covers as a whole keeps its colour. NVIDIA's driver
     * works the colour out in four places of each pixel when there are 16 samples and takes the average, so with that many
     * the lightness only has to be close where it changes by less than a step per pixel. {@link #averagedTextures} checks
     * the textures.
     */
    private static void insidePixels() {
        size(300, 220);
        indexPalette();
        noiseTexture();
        long compared = 0;
        long averaged = 0;
        long averagedPixels = 0;
        for (int number = 0; number < 400; number++) {
            Random random = new Random(number);
            Triangle triangle = Triangle.random(random);
            GpuTriangleStream stream = new GpuTriangleStream();
            boolean gouraud = number % 2 == 0;
            int hue = gouraud ? random.nextInt(512) << 7 : 0;
            int[] values = {hue + random.nextInt(128), hue + random.nextInt(128), hue + random.nextInt(128)};
            if (gouraud) triangle.gouraud(stream, values);
            else triangle.texture(stream, values);
            boolean gentle = gouraud && triangle.steepest(values) <= 1;
            int[] plain = draw(stream, 0);
            for (int count : COUNTS) {
                if (count == 0) continue;
                int[] pixels = draw(stream, count);
                for (int index = 0; index < pixels.length; index++) {
                    int side = triangle.side(index % width, index / width);
                    if (side == 0) continue;
                    String change = "with " + count + " samples the pixel " + index % width + "," + index / width
                            + " changes from " + Integer.toHexString(plain[index]) + " to " + Integer.toHexString(pixels[index])
                            + " in triangle " + number;
                    if (side > 0 && count == 16) {
                        averagedPixels++;
                        if (pixels[index] != plain[index]) averaged++;
                        if (gentle) check(Math.abs(pixels[index] - plain[index]) <= 1, change);
                        continue;
                    }
                    if (side > 0) compared++;
                    // With samples the value also stays between those of the corners, which a step to the left can leave.
                    boolean limited = side > 0 && gouraud && (plain[index] < Arrays.stream(values).min().getAsInt()
                            || plain[index] > Arrays.stream(values).max().getAsInt());
                    check(pixels[index] == plain[index] || limited, change);
                }
            }
        }
        System.out.printf(Locale.ROOT, "Gouraud and textures: %d pixels inside of a triangle are with 2, 4 and 8 samples as"
                + " without; with 16 samples %.1f%% of them differ, because the driver averages%n", compared,
                100.0 * averaged / averagedPixels);
    }

    /**
     * Textures with 16 samples. A pixel inside of a triangle either has its one texel or the average of the texels a
     * quarter of a pixel to the left and right of its place and above and below. In a picture four times as large without
     * samples those are pixels of their own.
     */
    private static void averagedTextures() {
        noiseTexture();
        int wide = 150;
        int high = 110;
        long compared = 0;
        long one = 0;
        long average = 0;
        for (int number = 0; number < 100; number++) {
            size(wide, high);
            Triangle triangle = Triangle.random(new Random(number));
            Triangle large = new Triangle(Arrays.stream(triangle.x).map(x -> 4 * x).toArray(),
                    Arrays.stream(triangle.y).map(y -> 4 * y).toArray());
            GpuTriangleStream stream = new GpuTriangleStream();
            GpuTriangleStream largeStream = new GpuTriangleStream();
            triangle.texture(stream, new int[3]);
            large.texture(largeStream, new int[3]);
            int[] plain = draw(stream, 0);
            int[] pixels = draw(stream, 16);
            int[] places = new int[4 * wide * 4 * high];
            backend.draw(largeStream, 4 * wide, 4 * high, 0, false, 4 * (wide / 2), 4 * (high / 2), 4 * 512,
                    new GpuCamera(), places);
            for (int y = 1; y < high; y++) {
                for (int x = 1; x < wide; x++) {
                    // The larger picture covers a pixel one to the right, so the last of the four has to be inside as well.
                    if (triangle.side(x, y) <= 0 || triangle.side(x - 1, y) <= 0) continue;
                    int pixel = pixels[y * wide + x];
                    int expected = 0;
                    for (int shift = 0; shift <= 16; shift += 8) {
                        int sum = 2;
                        for (int row = 4 * y - 1; row <= 4 * y + 1; row += 2)
                            for (int column = 4 * x - 1; column <= 4 * x + 1; column += 2)
                                sum += places[row * 4 * wide + column] >> shift & 0xff;
                        expected |= sum / 4 << shift;
                    }
                    compared++;
                    if (GpuTests.distance(pixel, expected) <= 1) average++;
                    if (pixel == plain[y * wide + x]) one++;
                }
            }
        }
        String line = "Textures with 16 samples: of " + compared + " pixels inside of a triangle " + average
                + " are the average of four places, and " + one + " have the one texel they have without samples";
        System.out.println(line);
        check(average == compared || one == compared, "the driver does one or the other: " + line);
    }

    /**
     * A triangle on a background of its own hue, in a palette where entry i is i. The blue channel is then the lightness
     * with the lowest bit of the hue, and green is the rest of the hue.
     */
    private static void colourRange() {
        size(200, 150);
        indexPalette();
        int edgePixels = 0;
        for (int number = 0; number < 400; number++) {
            Random random = new Random(number);
            Triangle triangle = Triangle.random(random);
            int hue = random.nextInt(512) << 7;
            int background = hue + random.nextInt(128);
            int base = random.nextInt(100);
            int[] values = {hue + base + random.nextInt(28), hue + base + random.nextInt(28), hue + base + random.nextInt(28)};
            if (number % 4 == 0) values = new int[] {hue, hue + 127, hue + random.nextInt(128)};
            GpuTriangleStream stream = new GpuTriangleStream();
            stream.gouraud(-10, -10, 3 * height, -10, 3 * width, -10, background, background, background, 0);
            triangle.gouraud(stream, values);
            int least = Arrays.stream(values).min().getAsInt();
            int most = Arrays.stream(values).max().getAsInt();
            for (int count : COUNTS) {
                if (count == 0) continue;
                int[] pixels = draw(stream, count);
                for (int index = 0; index < pixels.length; index++) {
                    int side = triangle.side(index % width, index / width);
                    int pixel = pixels[index];
                    if (side == 0) edgePixels++;
                    int low = side > 0 ? least : side < 0 ? background : Math.min(least, background);
                    int high = side > 0 ? most : side < 0 ? background : Math.max(most, background);
                    check(pixel >= low && pixel <= high, "with " + count + " samples index " + pixel + " is not between "
                            + low + " and " + high + " at " + index % width + "," + index / width + " of triangle " + number);
                }
            }
        }
        System.out.println("Colours: " + edgePixels + " pixels on an edge have an index between those of the corners and the"
                + " background");
    }

    /**
     * A texture that ends exactly where the face does, with a red upper and a blue lower half, on green. v starts over at
     * 128, so a texel from just outside of the face is one from its opposite edge.
     */
    private static void textureEdges() {
        size(300, 220);
        byte[] texels = new byte[GlTextures.SIDE * GlTextures.SIDE];
        for (int index = 0; index < texels.length; index++) texels[index] = (byte) (index < texels.length / 2 ? 1 : 2);
        texture(texels, new int[] {0, 0xf80000, 0x0000ff});
        int half = 0;
        for (int number = 0; number < 100; number++) {
            Random random = new Random(number);
            int left = random.nextInt(60);
            int right = left + 40 + random.nextInt(180);
            int top = 5 + random.nextInt(60);
            int bottom = top + 40 + random.nextInt(100);
            int z = 512;
            GpuTriangleStream stream = new GpuTriangleStream();
            stream.flat(-10, -10, 3 * height, -10, 3 * width, -10, 0x00ff00, 0);
            int p = left - width / 2;
            int m = right - width / 2;
            int up = top - height / 2;
            int down = bottom - height / 2;
            stream.texture(top, top, bottom, left, right, left, 0, 0, 0, p, m, p, up, up, down, z, z, z, TEXTURE);
            stream.texture(bottom, bottom, top, right, left, right, 0, 0, 0, p, m, p, up, up, down, z, z, z, TEXTURE);
            for (int count : COUNTS) {
                int[] pixels = draw(stream, count);
                for (int x = left + 2; x < right - 2; x++) {
                    for (int distance = -3; distance <= 3; distance++) {
                        int above = pixels[(top + distance) * width + x];
                        int below = pixels[(bottom + distance) * width + x];
                        String where = "with " + count + " samples, " + distance + " rows from the edge at column " + x + ": ";
                        check((above & 0xff) == 0, "the lower half shows at the top " + where + Integer.toHexString(above));
                        check(below >> 16 == 0, "the upper half shows at the bottom " + where + Integer.toHexString(below));
                        if ((below & 0xff) != 0 && (below >> 8 & 0xff) != 0) half++;
                    }
                }
            }
        }
        check(half > 1000, "there are pixels that the lower edge crosses: " + half);
        System.out.println("Textures: none of " + half + " pixels on a lower edge shows the upper edge of the texture");
    }

    /**
     * The same scene with each number of samples. The railings and the cobweb in the enlarged part are textures with holes,
     * which anti aliasing does not smooth, unlike the posts and the ropes.
     */
    private static void scene(Archive textures) throws IOException {
        size(1210, 833);
        ThreeDimensionalCanvas.lowMemory = false;
        ThreeDimensionalCanvas.jagged = false;
        ThreeDimensionalCanvas.unpackTextures(textures);
        ThreeDimensionalCanvas.clearTexels();
        ThreeDimensionalCanvas.initTextureBufferPool(20);
        GpuRenderer.setBackend(backend);
        ThreeDimensionalCanvas.initColorTable(0.7, (byte) 6);
        List<int[]> parts = new ArrayList<>();
        int[] software = new int[width * height];
        Drawable.putPixels(width, height, software);
        ThreeDimensionalCanvas.init3D(width, height);
        SCENE.draw();
        int[] plain = null;
        for (int count : COUNTS) {
            int[] pixels = scene(count);
            if (plain == null) plain = pixels;
            int changed = 0;
            for (int index = 0; index < pixels.length; index++) if (pixels[index] != plain[index]) changed++;
            System.out.printf(Locale.ROOT, "Scene with %d samples: %.2f%% of the pixels differ from the one without%n", count,
                    100.0 * changed / pixels.length);
            GpuTests.save(PICTURES, "scene-" + count, software, pixels, width, 3);
            if (count == 0 || count >= 8) parts.add(enlarged(pixels, 370, PART_TOP, PART_WIDTH, PART_HEIGHT, 4));
        }
        check(Arrays.equals(scene(0), plain), "without samples the scene is the same as before");
        int wide = 4 * PART_WIDTH;
        int[] together = new int[parts.get(0).length * parts.size()];
        for (int row = 0; row < 4 * PART_HEIGHT; row++)
            for (int part = 0; part < parts.size(); part++)
                System.arraycopy(parts.get(part), row * wide, together, (row * parts.size() + part) * wide, wide);
        GpuTests.save(PICTURES, "railings-and-posts-0-8-16", together, wide * parts.size());
    }

    private static int[] scene(int samples) {
        int[] pixels = new int[width * height];
        recordScene(samples, pixels);
        GpuRenderer.end(pixels);
        return pixels;
    }

    private static void recordScene(int samples, int[] pixels) {
        Drawable.putPixels(width, height, pixels);
        ThreeDimensionalCanvas.init3D(width, height);
        check(GpuRenderer.begin(width, height, samples, false, new GpuCamera()), "a pass starts");
        SCENE.draw();
    }

    /** The time from the recorded triangles to the finished picture, for small triangles and for the scene. */
    private static void speed(boolean withScene) {
        size(1210, 833);
        Random random = new Random(50);
        GpuTriangleStream small = new GpuTriangleStream();
        while (small.triangles() < 50_000) {
            int left = random.nextInt(width - 12);
            int top = random.nextInt(height - 12);
            int[] x = {left + random.nextInt(12), left + random.nextInt(12), left + random.nextInt(12)};
            int[] y = {top + random.nextInt(12), top + random.nextInt(12), top + random.nextInt(12)};
            int index = random.nextInt(512) << 7 | 20 + random.nextInt(80);
            int transparency = small.triangles() % 8 == 0 ? 128 : 0;
            if (small.triangles() % 2 == 0)
                small.gouraud(y[0], y[1], y[2], x[0], x[1], x[2], index, index + 5, index + 9, transparency);
            else small.flat(y[0], y[1], y[2], x[0], x[1], x[2], index * 0x1f31 & WHITE, transparency);
        }
        int[] pixels = new int[width * height];
        for (int count : COUNTS) {
            System.out.printf(Locale.ROOT, "Draw and read back with %d samples at %dx%d: 50,000 small triangles %s", count,
                    width, height, time(() -> { }, () -> backend.draw(small, width, height, count, false, width / 2,
                            height / 2, 512, new GpuCamera(), pixels)));
            if (withScene)
                System.out.print("; the scene " + time(() -> recordScene(count, pixels), () -> GpuRenderer.end(pixels)));
            System.out.println();
        }
    }

    private static String time(Runnable recording, Runnable picture) {
        long[] times = new long[300];
        for (int run = -100; run < times.length; run++) {
            recording.run();
            long started = System.nanoTime();
            picture.run();
            if (run >= 0) times[run] = System.nanoTime() - started;
        }
        Arrays.sort(times);
        return String.format(Locale.ROOT, "median %.2f ms, 99%% under %.2f ms", times[150] / 1e6, times[297] / 1e6);
    }

    /** The driver keeps some memory of its own, so the first rounds do not count. */
    private static void memory() {
        GpuTriangleStream stream = new GpuTriangleStream();
        stream.flat(-10, -10, 5000, -10, 8000, -10, 0x123456, 0);
        for (int round = 0; round < 3; round++) changes(stream);
        long before = GlContextTest.nativeMemory();
        StringBuilder steps = new StringBuilder();
        long most = 0;
        for (int round = 0; round < 4; round++) {
            changes(stream);
            long grown = GlContextTest.nativeMemory() - before >> 20;
            most = Math.max(most, grown);
            steps.append(round == 0 ? "" : ", ").append(grown);
        }
        System.out.println("Memory after each further 200 changes of size and samples, in MB above the start: " + steps);
        check(most < 16, "200 changes of size and samples keep the memory: " + most + " MB more");
    }

    private static void changes(GpuTriangleStream stream) {
        Random random = new Random(42);
        for (int change = 0; change < 200; change++) {
            size(1 + random.nextInt(1920), 1 + random.nextInt(1080));
            int count = COUNTS[random.nextInt(COUNTS.length)];
            int[] pixels = draw(stream, count);
            check(pixels[0] == 0x123456 && pixels[pixels.length - 1] == 0x123456, "change " + change + " is drawn");
            check(count == 0 ? backend.samplesInUse() == 0 : backend.samplesInUse() > 0, "change " + change + " has its samples");
        }
    }

    /** Entry i is i, so a pixel tells which index it was given. */
    private static void indexPalette() {
        ThreeDimensionalCanvas.anIntArray1548 = IntStream.range(0, 0x10000).toArray();
        backend.paletteChanged();
    }

    private static void noiseTexture() {
        Random random = new Random(9);
        int[] colours = new int[101];
        for (int colour = 1; colour < colours.length; colour++) colours[colour] = random.nextInt(0x1000000) | 1;
        byte[] texels = new byte[GlTextures.SIDE * GlTextures.SIDE];
        for (int index = 0; index < texels.length; index++) texels[index] = (byte) random.nextInt(colours.length);
        texture(texels, colours);
    }

    private static void texture(byte[] texels, int[] colours) {
        int side = GlTextures.SIDE;
        ThreeDimensionalCanvas.textures[TEXTURE] = new IndexedSprite(side, side, 0, 0, side, side, texels, colours);
        ThreeDimensionalCanvas.anIntArrayArray1549[TEXTURE] = colours;
        backend.textureChanged(TEXTURE);
    }

    private static int[] enlarged(int[] pixels, int left, int top, int wide, int high, int scale) {
        int[] large = new int[wide * scale * high * scale];
        for (int y = 0; y < high * scale; y++)
            for (int x = 0; x < wide * scale; x++)
                large[y * wide * scale + x] = pixels[(top + y / scale) * width + left + x / scale];
        return large;
    }

    private static void size(int width, int height) {
        GlMsaaTest.width = width;
        GlMsaaTest.height = height;
    }

    /** Starts from a picture full of rubbish, because every pixel has to be written. */
    private static int[] draw(GpuTriangleStream stream, int samples) {
        int[] pixels = new int[width * height];
        Arrays.fill(pixels, 0x5a5a5a5a);
        backend.draw(stream, width, height, samples, false, width / 2, height / 2, 512, new GpuCamera(), pixels);
        return pixels;
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
