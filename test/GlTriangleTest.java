import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import java.util.stream.IntStream;

import luna.ClientConfigurationFixture;

/**
 * Draws the same triangles with the software fillers and with {@link GlBackend} and compares the pictures. Needs a GPU,
 * see {@link GpuTests}.
 *
 * <p>Saves the software picture, the GPU picture and a picture of the differences for each scene in the folder
 * {@code gl-triangles} of the working folder. In the last one a pixel is dark grey where both agree, blue where they are
 * within {@value #TOLERANCE} per channel, and red where they are further apart.</p>
 */
public final class GlTriangleTest {

    private static final Path PICTURES = Path.of("gl-triangles");
    /** How far a channel may be off before a pixel counts as different. */
    private static final int TOLERANCE = 3;
    private static final int WHITE = 0xffffff;
    /** The brightness levels of the settings, from dark to bright, as the client passes them on. */
    private static final double[] BRIGHTNESS = {0.9, 0.8, 0.7, 0.6};

    /** The largest sizes of the random triangles, and how many percent of their pixels may be covered differently. */
    private static final int[] CELLS = {300, 60, 12};
    private static final double[] COVERAGE = {0.06, 0.27, 0.81};

    private static int width;
    private static int height;

    /** Triangles drawn by calling the fillers. */
    private interface Scene {
        void draw();
    }

    /** A triangle with palette indices at its corners, or in one colour when {@code rgb} is not negative. */
    private record Face(int xA, int yA, int xB, int yB, int xC, int yC, int a, int b, int c, int rgb, int transparency) {

        static Face gouraud(int[] x, int[] y, int a, int b, int c, int transparency) {
            return new Face(x[0], y[0], x[1], y[1], x[2], y[2], a, b, c, -1, transparency);
        }

        static Face flat(int[] x, int[] y, int rgb, int transparency) {
            return new Face(x[0], y[0], x[1], y[1], x[2], y[2], 0, 0, 0, rgb, transparency);
        }

        /** Sets the state of the fillers as {@code Model} and {@code SceneGraph} do for each face. */
        void draw() {
            ThreeDimensionalCanvas.anInt1531 = transparency;
            ThreeDimensionalCanvas.hClip = Math.min(xA, Math.min(xB, xC)) < 0
                    || Math.max(xA, Math.max(xB, xC)) > Drawable.lastPixelX;
            if (rgb >= 0) ThreeDimensionalCanvas.flatTriangle(yA, yB, yC, xA, xB, xC, rgb);
            else ThreeDimensionalCanvas.gouraudTriangle(yA, yB, yC, xA, xB, xC, a, b, c);
        }

        /** The shorter side of the box around the triangle. */
        int size() {
            return Math.min(Math.max(xA, Math.max(xB, xC)) - Math.min(xA, Math.min(xB, xC)),
                    Math.max(yA, Math.max(yB, yC)) - Math.min(yA, Math.min(yB, yC)));
        }

        long doubleArea() {
            return Math.abs((long) (xB - xA) * (yC - yA) - (long) (yB - yA) * (xC - xA));
        }

        /** The palette index at a point, without any rounding. */
        double index(double x, double y) {
            double area = (double) (xB - xA) * (yC - yA) - (double) (yB - yA) * (xC - xA);
            double partB = ((x - xA) * (yC - yA) - (y - yA) * (xC - xA)) / area;
            double partC = ((xB - xA) * (y - yA) - (yB - yA) * (x - xA)) / area;
            return a + partB * (b - a) + partC * (c - a);
        }

        Face opaque() {
            return new Face(xA, yA, xB, yB, xC, yC, a, b, c, rgb, 0);
        }

        int centreX() {
            return (xA + xB + xC) / 3;
        }

        int centreY() {
            return (yA + yB + yC) / 3;
        }
    }

    public static void main(String[] args) throws Exception {
        boolean ran;
        try (ClientConfigurationFixture configuration = ClientConfigurationFixture.install()) {
            ran = GpuTests.run("GlTriangleTest", () -> {
                Files.createDirectories(PICTURES);
                pictures();
                lifecycle();
            });
        }
        if (ran) System.out.println("GlTriangleTest passed, pictures in " + PICTURES.toAbsolutePath());
    }

    /**
     * The software draws without {@code jagged}, which gives four pixels in a row the same colour and which the GPU does
     * not copy.
     */
    private static void pictures() throws IOException {
        GlBackend backend = new GlBackend();
        GpuRenderer.setBackend(backend);
        ThreeDimensionalCanvas.jagged = false;
        try {
            oneTriangle();
            coverage();
            indices();
            sameIndex();
            order();
            transparency();
            world();
            edges();
            speed();
        } finally {
            ThreeDimensionalCanvas.jagged = true;
            GpuRenderer.setBackend(null);
            backend.close();
        }
    }

    /** A shape that looks different when it is mirrored, turned or moved by a pixel. */
    private static void oneTriangle() throws IOException {
        size(64, 48);
        Comparison one = compare("one-triangle",
                Face.flat(new int[] {10, 50, 22}, new int[] {4, 12, 41}, WHITE, 0)::draw);
        System.out.println("One triangle: " + one);
        check(one.equal == one.drawn && one.drawn > 600, "one triangle is the same");
    }

    /**
     * One random triangle in each cell of a grid, so no pixel has more than one that could cover it. Without the offset in
     * the vertex shader 3%, 14% and 50% of the pixels would differ.
     */
    private static void coverage() throws IOException {
        for (int[] size : new int[][] {{321, 241}, {512, 334}, {1210, 833}, {1367, 771}, {3840, 2160}}) {
            size(size[0], size[1]);
            StringBuilder line = new StringBuilder("Coverage at " + width + "x" + height + ":");
            for (int kind = 0; kind < CELLS.length; kind++) {
                int cell = CELLS[kind];
                Random random = new Random(377);
                long drawn = 0;
                long different = 0;
                for (int triangles = 0; triangles < 4000;) {
                    List<Face> faces = grid(random, cell, (x, y) -> Face.flat(x, y, WHITE, 0));
                    Comparison cells = compare(triangles == 0 && width == 1210 ? "coverage-" + cell : null, faces);
                    drawn += cells.softwareDrawn;
                    different += cells.different;
                    triangles += faces.size();
                }
                double percent = 100.0 * different / drawn;
                line.append(String.format(Locale.ROOT, "  up to %d px %.3f%%", cell, percent));
                check(percent < COVERAGE[kind] + 0.005, line.toString());
            }
            System.out.println(line);
        }
    }

    /**
     * Draws with a palette where entry i is i, so a pixel tells which index it was given. The GPU has the exact index of
     * the point (x + 1/2, y). The software starts with the index on the left edge of a row, wherever in the pixel that is,
     * and adds a step that is cut off to 1/256 for each pixel, so it is close to that but not the same.
     */
    private static void indices() throws IOException {
        int[] real = palette(IntStream.range(0, 0x10000).toArray());
        size(1210, 833);
        for (int range : new int[] {8, 120}) {
            for (int cell : CELLS) {
                Random random = new Random(5);
                long[] off = new long[6];
                long sum = 0;
                long pixels = 0;
                long gpuInexact = 0;
                long softwareInexact = 0;
                for (int triangles = 0; triangles < 4000;) {
                    List<Face> faces = grid(random, cell, (x, y) -> {
                        int base = (random.nextInt(512) << 7) + 2 + random.nextInt(121 - range);
                        return Face.gouraud(x, y, base + random.nextInt(range), base + random.nextInt(range),
                                base + random.nextInt(range), 0);
                    });
                    Comparison cells = compare(triangles == 0 ? "indices-" + range + "-" + cell : null, faces);
                    for (int index = 0; index < cells.gpu.length; index++) {
                        int software = cells.software[index];
                        int gpu = cells.gpu[index];
                        if (software == 0 || gpu == 0) continue;
                        check(software >> 7 == gpu >> 7, "index " + gpu + " has the hue of index " + software);
                        off[Math.min(off.length - 1, Math.abs(gpu - software))]++;
                        sum += gpu - software;
                        pixels++;
                        int x = index % width;
                        int y = index / width;
                        int hue = gpu >> 7 << 7;
                        double exact = faces.get(y / cell * (width / cell) + x / cell).index(x + 0.5, y);
                        int expected = hue + (int) Math.max(0, Math.min(127, Math.floor(exact - hue)));
                        if (gpu != expected) gpuInexact++;
                        if (software != expected) softwareInexact++;
                    }
                    triangles += faces.size();
                }
                StringBuilder line = new StringBuilder("Lightness off by 0, 1, 2, 3, 4, more, with corners up to "
                        + range + " apart, up to " + cell + " px:");
                for (long count : off) line.append(String.format(Locale.ROOT, " %.2f%%", 100.0 * count / pixels));
                System.out.println(line.append(String.format(Locale.ROOT,
                        ", mean %.3f; not the exact index: GPU %.3f%%, software %.2f%%", (double) sum / pixels,
                        100.0 * gpuInexact / pixels, 100.0 * softwareInexact / pixels)));
                check(gpuInexact * 500 < pixels, "the GPU has the exact index: " + line);
            }
        }
        palette(real);
    }

    /** Replaces the palette and returns the one before. */
    private static int[] palette(int[] entries) {
        int[] before = ThreeDimensionalCanvas.anIntArray1548;
        ThreeDimensionalCanvas.anIntArray1548 = entries;
        GpuRenderer.paletteChanged();
        return before;
    }

    /** The first index of each hue is the one where the smallest error shows another hue. */
    private static void sameIndex() throws IOException {
        brightness(0);
        size(1210, 833);
        for (int round = 0; round < 20; round++) {
            Random random = new Random(round);
            int[] next = new int[1];
            List<Face> faces = grid(random, 38, (x, y) -> {
                int index = next[0]++ % 512 << 7;
                return Face.gouraud(x, y, index, index, index, 0);
            });
            check(faces.size() >= 512, "every hue is drawn");
            int[] pixels = compare(round == 0 ? "same-index" : null, faces).gpu;
            int columns = width / 38;
            int drawn = 0;
            for (int y = 0; y < height; y++) {
                for (int x = 0; x < width; x++) {
                    int pixel = pixels[y * width + x];
                    if (pixel == 0) continue;
                    drawn++;
                    int expected = ThreeDimensionalCanvas.anIntArray1548[faces.get(y / 38 * columns + x / 38).a];
                    check(pixel == expected, "every pixel has the palette's colour " + Integer.toHexString(expected)
                            + ", not " + Integer.toHexString(pixel));
                }
            }
            check(drawn > 50_000, "the triangles are drawn");
        }
        for (int hue = 0; hue < 512; hue++) {
            int index = hue << 7;
            int[] pixels = gpu(Face.gouraud(new int[] {-3000, 5000, -700}, new int[] {-900, 20, 6000}, index, index,
                    index, 0)::draw);
            for (int pixel : pixels)
                check(pixel == ThreeDimensionalCanvas.anIntArray1548[index], "a triangle over the whole view is one colour");
        }
        System.out.println("Triangles of one index: exactly the palette's colour, for all 512 hues");
    }

    /**
     * Wide opaque triangles in colours of their own. Away from edges a pixel shows which triangle is on top. Then known
     * colours where an opaque and a transparent square cross in both orders.
     */
    private static void order() throws IOException {
        size(1210, 833);
        Random random = new Random(44);
        List<Face> faces = new ArrayList<>();
        while (faces.size() < 2000) {
            int[] x = new int[3];
            int[] y = new int[3];
            int left = random.nextInt(width - 120);
            int top = random.nextInt(height - 120);
            for (int corner = 0; corner < 3; corner++) {
                x[corner] = left + random.nextInt(120);
                y[corner] = top + random.nextInt(120);
            }
            Face face = Face.flat(x, y, (faces.size() + 1) * 0x050301 & 0xffffff, 0);
            if (face.doubleArea() > 5000) faces.add(face);
        }
        Comparison opaque = compare("order", faces);
        int inside = 0;
        for (int y = 1; y < height - 1; y++) {
            for (int x = 1; x < width - 1; x++) {
                int at = y * width + x;
                int pixel = opaque.software[at];
                boolean edge = false;
                for (int dy = -width; dy <= width; dy += width)
                    for (int dx = -1; dx <= 1; dx++) edge |= opaque.software[at + dy + dx] != pixel;
                if (edge) continue;
                inside++;
                check(opaque.gpu[at] == pixel, "the triangle on top at " + x + "," + y);
            }
        }
        check(inside > 500_000, "most pixels are away from edges: " + inside);
        System.out.println("Order of 2,000 opaque triangles: " + opaque + ", none of " + inside + " away from edges");
        check(opaque.within() > 99.9, "only edges differ");

        size(40, 30);
        List<Face> first = square(5, 5, 20, 0xc04020, 0);
        List<Face> second = square(15, 10, 15, 0x2060e0, 64);
        int[] over = compare("order-transparent-last", join(first, second)).gpu;
        int[] under = compare("order-transparent-first", join(second, first)).gpu;
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                int at = y * width + x;
                boolean inFirst = x >= 5 && x < 25 && y >= 5 && y < 25;
                boolean inSecond = x >= 15 && x < 30 && y >= 10 && y < 25;
                int below = inFirst ? 0xc04020 : 0;
                int above = inSecond ? mixed(0x2060e0, below, 64) : below;
                check(GpuTests.distance(over[at], above) <= 2, "a transparent square over an opaque one at " + x + "," + y);
                above = inFirst ? 0xc04020 : inSecond ? mixed(0x2060e0, 0, 64) : 0;
                check(GpuTests.distance(under[at], above) <= 2, "an opaque square over a transparent one at " + x + "," + y);
            }
        }
    }

    /** What a pixel becomes when a face of this transparency is drawn over it. */
    private static int mixed(int rgb, int below, int transparency) {
        int mixed = 0;
        for (int shift = 0; shift <= 16; shift += 8)
            mixed |= ((rgb >> shift & 0xff) * (256 - transparency) + (below >> shift & 0xff) * transparency) / 256 << shift;
        return mixed;
    }

    private static List<Face> square(int left, int top, int side, int rgb, int transparency) {
        int right = left + side;
        int bottom = top + side;
        return List.of(Face.flat(new int[] {left, right, left}, new int[] {top, top, bottom}, rgb, transparency),
                Face.flat(new int[] {right, right, left}, new int[] {top, bottom, bottom}, rgb, transparency));
    }

    private static List<Face> join(List<Face> first, List<Face> second) {
        List<Face> both = new ArrayList<>(first);
        both.addAll(second);
        return both;
    }

    /**
     * Every transparency from opaque to invisible over several colours, as one layer and as a stack of them. The colours
     * reach further to the right than the layers, because the software mixes with the pixel to the right of the one it
     * draws.
     */
    private static void transparency() throws IOException {
        size(33 * 32 + 1, 160);
        int[] below = {0x000000, 0xffffff, 0x4080c0, 0x13579b, 0xe0a010};
        int[] above = {0xe06020, 0x000000, 0xffffff, 0x7f8081};
        for (int layers : new int[] {1, 2, 4, 8}) {
            List<Face> faces = new ArrayList<>();
            for (int row = 0; row < below.length; row++)
                for (int left = 0; left < width - 1; left += 32)
                    faces.addAll(square(left, row * 32, 32, below[row], 0));
            for (int layer = 0; layer < layers; layer++)
                for (int transparency = 0; transparency <= 256; transparency++)
                    for (int row = 0; row < 40; row++)
                        faces.addAll(square(transparency * 4, row * 4, 4, above[(row + layer) % above.length],
                                transparency));
            Comparison stack = compare("transparency-" + layers, faces);
            int worst = 0;
            long sum = 0;
            for (int index = 0; index < stack.gpu.length; index++) {
                worst = Math.max(worst, GpuTests.distance(stack.software[index], stack.gpu[index]));
                sum += (stack.gpu[index] & 0xff) - (stack.software[index] & 0xff);
            }
            System.out.printf(Locale.ROOT, "Transparency, %d layers: at most %d of 255 off, blue on average %.2f%n", layers,
                    worst, (double) sum / stack.gpu.length);
            if (layers == 1) check(worst <= 2, "one layer is within 2: " + worst);
        }
    }

    /**
     * Ground of connected triangles about 48 pixels wide, with objects of larger and a few smaller ones in front, some of
     * them transparent, at each brightness.
     */
    private static void world() throws IOException {
        size(1210, 833);
        centres(ground());
        int[] before = null;
        for (int level = 0; level < BRIGHTNESS.length; level++) {
            brightness(level);
            List<Face> ground = ground();
            Comparison alone = compare("ground-brightness-" + (level + 1), ground);
            report("Ground, brightness " + (level + 1), ground, alone);
            check(alone.within() >= 99, "the ground looks like the software's at brightness " + (level + 1));
            for (int index = 0; index < alone.gpu.length; index++)
                check(alone.gpu[index] != 0, "there is no hole between connected triangles");
            List<Face> all = join(ground, objects());
            Comparison world = compare("world-brightness-" + (level + 1), all);
            report("World, brightness " + (level + 1), all, world);
            Comparison inPlace = new Comparison(mixedInPlace(all), world.gpu);
            inPlace.save("world-in-place-brightness-" + (level + 1));
            report("World, brightness " + (level + 1) + ", transparent faces mixed in place", all, inPlace);
            check(inPlace.within() >= 99, "apart from what is behind transparent faces the world looks like the"
                    + " software's at brightness " + (level + 1));
            check(before == null || !Arrays.equals(before, world.gpu), "the new palette is used");
            before = world.gpu;
        }
    }

    /**
     * The software picture as it would be if transparent faces were mixed with the pixels they cover. The software mixes
     * them with the pixel to the right of each ({@code ai[i++] = j + (ai[i] & ...)} reads after it has moved on), which
     * moves everything behind them to the left by a pixel and which OpenGL's blending cannot copy.
     */
    private static int[] mixedInPlace(List<Face> faces) {
        int[] picture = new int[width * height];
        int[] single = new int[picture.length];
        ThreeDimensionalCanvas.init3D(width, height);
        for (Face face : faces) {
            Drawable.putPixels(width, height, face.transparency == 0 ? picture : single);
            if (face.transparency == 0) {
                face.draw();
                continue;
            }
            Arrays.fill(single, -1);
            face.opaque().draw();
            for (int index = 0; index < single.length; index++)
                if (single[index] != -1) picture[index] = mixed(single[index], picture[index], face.transparency);
        }
        return picture;
    }

    /** One step of lightness can be more than {@link #TOLERANCE} in a strong colour, so this counts in steps. */
    private static void centres(List<Face> faces) {
        int[] real = palette(IntStream.range(0, 0x10000).toArray());
        Scene scene = () -> faces.forEach(Face::draw);
        int[] software = software(scene);
        int[] gpu = gpu(scene);
        palette(real);
        int same = 0;
        int centres = 0;
        for (Face face : faces) {
            int at = face.centreY() * width + face.centreX();
            if (face.centreX() < 0 || face.centreY() < 0 || face.centreX() >= width - 1 || face.centreY() >= height)
                continue;
            centres++;
            if (software[at] == gpu[at]) same++;
            check(software[at] >> 7 == gpu[at] >> 7 && Math.abs(software[at] - gpu[at]) <= 1,
                    "the centre of a face has index " + gpu[at] + ", in software " + software[at]);
        }
        System.out.println("Centres of the ground's triangles: " + same + " of " + centres
                + " have the same index, the others are one step of lightness off");
    }

    private static void report(String name, List<Face> faces, Comparison picture) {
        int large = 0;
        int centres = 0;
        int wrong = 0;
        for (Face face : faces) {
            if (face.size() > 30) large++;
            int x = face.centreX();
            int y = face.centreY();
            if (face.size() <= 8 || x < 0 || y < 0 || x >= width - 1 || y >= height) continue;
            centres++;
            int at = y * width + x;
            if (GpuTests.distance(picture.software[at], picture.gpu[at]) > TOLERANCE) wrong++;
        }
        System.out.println(name + ": " + picture + ", " + wrong + " of " + centres + " centres different, " + large
                + " of " + faces.size() + " triangles over 30 px");
    }

    private static List<Face> ground() {
        Random random = new Random(1);
        int cell = 48;
        int columns = width / cell + 2;
        int rows = height / cell + 2;
        int[][] x = new int[rows + 1][columns + 1];
        int[][] y = new int[rows + 1][columns + 1];
        int[][] light = new int[rows + 1][columns + 1];
        for (int row = 0; row <= rows; row++) {
            for (int column = 0; column <= columns; column++) {
                x[row][column] = (column - 1) * cell + random.nextInt(17) + 8;
                y[row][column] = (row - 1) * cell + random.nextInt(17) + 8;
                light[row][column] = 60 + (int) (30 * Math.sin(row * 0.4) * Math.cos(column * 0.3));
            }
        }
        List<Face> faces = new ArrayList<>();
        for (int row = 0; row < rows; row++) {
            for (int column = 0; column < columns; column++) {
                int hue = 60 + random.nextInt(40) << 7;
                int r = row;
                int c = column;
                faces.add(Face.gouraud(new int[] {x[r][c], x[r][c + 1], x[r + 1][c]},
                        new int[] {y[r][c], y[r][c + 1], y[r + 1][c]}, hue + light[r][c], hue + light[r][c + 1],
                        hue + light[r + 1][c], 0));
                faces.add(Face.gouraud(new int[] {x[r + 1][c + 1], x[r + 1][c], x[r][c + 1]},
                        new int[] {y[r + 1][c + 1], y[r + 1][c], y[r][c + 1]}, hue + light[r + 1][c + 1],
                        hue + light[r + 1][c], hue + light[r][c + 1], 0));
            }
        }
        return faces;
    }

    /** Fans of triangles around a middle, like the faces of a model. */
    private static List<Face> objects() {
        Random random = new Random(2);
        List<Face> faces = new ArrayList<>();
        for (int object = 0; object < 110; object++) {
            int radius = object % 10 == 0 ? 6 + random.nextInt(8) : 40 + random.nextInt(60);
            int corners = 5 + random.nextInt(4);
            int middleX = radius + random.nextInt(width - 2 * radius);
            int middleY = radius + random.nextInt(height - 2 * radius);
            int hue = random.nextInt(512) << 7;
            int light = 30 + random.nextInt(60);
            int transparency = object % 3 == 0 ? 40 + random.nextInt(180) : 0;
            int[] x = new int[corners];
            int[] y = new int[corners];
            int[] index = new int[corners];
            for (int corner = 0; corner < corners; corner++) {
                double angle = 2 * Math.PI * corner / corners;
                x[corner] = middleX + (int) (radius * Math.cos(angle));
                y[corner] = middleY + (int) (radius * Math.sin(angle));
                index[corner] = hue + light + random.nextInt(8);
            }
            for (int corner = 0; corner < corners; corner++) {
                int next = (corner + 1) % corners;
                int[] faceX = {middleX, x[corner], x[next]};
                int[] faceY = {middleY, y[corner], y[next]};
                faces.add(object % 2 == 0
                        ? Face.gouraud(faceX, faceY, hue + light + 4, index[corner], index[next], transparency)
                        : Face.flat(faceX, faceY, ThreeDimensionalCanvas.anIntArray1548[index[corner]], transparency));
            }
        }
        return faces;
    }

    /** Triangles that cross every edge of the view. The software leaves the last column out of those, the GPU does not. */
    private static void edges() throws IOException {
        size(512, 334);
        for (int reach : new int[] {300, 3000, 15_000}) {
            Random random = new Random(7);
            long drawn = 0;
            long different = 0;
            for (int triangle = 0; triangle < 1000; triangle++) {
                int[] x = new int[3];
                int[] y = new int[3];
                for (int corner = 0; corner < 3; corner++) {
                    x[corner] = random.nextInt(width + 2 * reach) - reach;
                    y[corner] = random.nextInt(height + 2 * reach) - reach;
                }
                Comparison picture = compare(triangle == 0 ? "edges-" + reach : null,
                        List.of(Face.flat(x, y, WHITE, 0)));
                drawn += picture.drawn;
                different += picture.different;
            }
            System.out.printf(Locale.ROOT, "Triangles up to %d px outside the view: %.3f%% different%n", reach,
                    100.0 * different / drawn);
            check(100.0 * different / drawn < COVERAGE[0], "triangles across the edges match");
        }
    }

    /** The time from the recorded triangles to the finished picture. */
    private static void speed() throws IOException {
        size(1210, 833);
        brightness(1);
        Random random = new Random(50);
        List<Face> faces = new ArrayList<>();
        while (faces.size() < 50_000) {
            int[] x = new int[3];
            int[] y = new int[3];
            int left = random.nextInt(width - 12);
            int top = random.nextInt(height - 12);
            for (int corner = 0; corner < 3; corner++) {
                x[corner] = left + random.nextInt(12);
                y[corner] = top + random.nextInt(12);
            }
            int index = random.nextInt(512) << 7 | 20 + random.nextInt(80);
            int transparency = faces.size() % 8 == 0 ? 128 : 0;
            faces.add(faces.size() % 2 == 0 ? Face.gouraud(x, y, index, index + 5, index + 9, transparency)
                    : Face.flat(x, y, ThreeDimensionalCanvas.anIntArray1548[index], transparency));
        }
        Comparison picture = compare("many-small", faces);
        System.out.println("50,000 triangles up to 12 px: " + picture);
        int[] pixels = new int[width * height];
        long[] recording = new long[300];
        long[] drawing = new long[recording.length];
        for (int run = -100; run < recording.length; run++) {
            long started = System.nanoTime();
            check(GpuRenderer.begin(width, height, 0, false, new GpuCamera()), "a pass starts");
            for (Face face : faces) face.draw();
            long recorded = System.nanoTime();
            GpuRenderer.end(pixels);
            long finished = System.nanoTime();
            if (run < 0) continue;
            recording[run] = recorded - started;
            drawing[run] = finished - recorded;
        }
        check(Arrays.equals(pixels, picture.gpu), "every run gives the same picture");
        Arrays.sort(recording);
        Arrays.sort(drawing);
        System.out.printf(Locale.ROOT, "50,000 triangles at %dx%d: draw and read back median %.2f ms, 99%% under %.2f ms;"
                + " recording them median %.2f ms%n", width, height, drawing[150] / 1e6, drawing[297] / 1e6,
                recording[150] / 1e6);
    }

    /**
     * Opens and closes the backend several times. A wrong call is an exception, because without a context OpenGL would
     * end the whole process. The memory for reading the picture back is 4 MB, so if it stayed behind each time that would
     * be 80 MB in the end.
     */
    private static void lifecycle() throws Exception {
        size(1210, 833);
        GpuTriangleStream stream = new GpuTriangleStream();
        for (int triangle = 0; triangle < 100_000; triangle++)
            stream.flat(triangle % 800, triangle % 800 + 9, triangle % 800 + 5, triangle % 1200, triangle % 1200,
                    triangle % 1200 + 7, triangle * 0x1f31 & 0xffffff, triangle % 3 * 100);
        int[] first = null;
        long[] memory = new long[22];
        for (int round = 0; round < memory.length; round++) {
            GlBackend backend = new GlBackend();
            try {
                int[] pixels = draw(backend, stream);
                check(first == null || Arrays.equals(first, pixels), "a new backend draws the same picture");
                first = pixels;
                if (round == 0) {
                    refusals(backend, stream);
                    leftOut(backend);
                    check(Arrays.equals(first, draw(backend, stream)), "refused calls change nothing");
                }
            } finally {
                backend.close();
            }
            backend.close();
            refused("a draw after closing", "closed", () -> draw(backend, stream));
            memory[round] = GlContextTest.nativeMemory();
        }
        long grown = memory[memory.length - 1] - memory[1] >> 20;
        System.out.println("Opened and closed " + memory.length + " times, " + grown + " MB more after the last than the second");
        check(grown < 40, "closing frees the memory: " + grown + " MB more");
    }

    private static void refusals(GlBackend backend, GpuTriangleStream stream) throws InterruptedException {
        refused("a second backend", "already open", GlBackend::new);
        Throwable[] failure = new Throwable[1];
        Thread stranger = new Thread(() -> {
            try {
                refused("a draw on another thread", "belongs to thread", () -> draw(backend, stream));
                refused("closing on another thread", "belongs to thread", backend::close);
            } catch (Throwable thrown) {
                failure[0] = thrown;
            }
        }, "stranger");
        stranger.start();
        stranger.join();
        if (failure[0] != null) throw new AssertionError("calls from another thread", failure[0]);
        String version = "#version 330 core\n";
        String vertex = version + "out float value; void main() { value = 1.0; gl_Position = vec4(value); }";
        String fragment = version + "in float value; out vec4 pixel; void main() { pixel = vec4(value); }";
        refused("a vertex shader that does not compile", "missing_name",
                () -> GlBackend.program(vertex.replace("1.0", "missing_name"), fragment));
        refused("a fragment shader that does not compile", "missing_name",
                () -> GlBackend.program(vertex, fragment.replace("vec4(value)", "missing_name")));
        refused("a shader that calls a function nobody wrote", "does not link",
                () -> GlBackend.program(vertex, fragment.replace("void main", "float missing_name(); void main")
                        .replace("vec4(value)", "vec4(missing_name())")));
    }

    /** Nothing recorded gives a black picture, and a triangle whose texture did not load changes nothing. */
    private static void leftOut(GlBackend backend) {
        GpuTriangleStream stream = new GpuTriangleStream();
        for (int pixel : draw(backend, stream)) check(pixel == 0, "a picture of nothing is black");
        stream.flat(10, 10, 40, 10, 40, 10, 0x112233, 0);
        int[] alone = draw(backend, stream);
        stream.clear();
        stream.texture(300, 300, 400, 300, 400, 300, 0, 0, 0, -100, 100, -100, -100, -100, 100, 500, 500, 500, 1);
        stream.flat(10, 10, 40, 10, 40, 10, 0x112233, 0);
        check(alone[15 * width + 15] == 0x112233, "a flat triangle is drawn");
        check(Arrays.equals(alone, draw(backend, stream)),
                "a triangle without its texture is left out, and the one after it is not");
    }

    private static int[] draw(GlBackend backend, GpuTriangleStream stream) {
        int[] pixels = new int[width * height];
        Arrays.fill(pixels, 0x5a5a5a5a);
        backend.draw(stream, width, height, 0, false, width / 2, height / 2, 512, new GpuCamera(), pixels);
        return pixels;
    }

    private static void refused(String what, String reason, Runnable call) {
        try {
            call.run();
        } catch (IllegalStateException expected) {
            check(expected.getMessage().contains(reason), what + " gives " + expected);
            return;
        }
        throw new AssertionError(what + " was accepted");
    }

    /** Makes the face of one grid cell from its corners. */
    private interface Cell {
        Face face(int[] x, int[] y);
    }

    /** One triangle with random corners in each cell of a grid over the view, row by row. */
    private static List<Face> grid(Random random, int cell, Cell maker) {
        int columns = Math.max(1, width / cell);
        int rows = Math.max(1, height / cell);
        List<Face> faces = new ArrayList<>();
        for (int index = 0; index < columns * rows; index++) {
            int[] x = new int[3];
            int[] y = new int[3];
            for (int corner = 0; corner < 3; corner++) {
                x[corner] = Math.min(width - 1, index % columns * cell + random.nextInt(cell));
                y[corner] = Math.min(height, index / columns * cell + random.nextInt(cell));
            }
            faces.add(maker.face(x, y));
        }
        return faces;
    }

    /** Builds the real palette as the settings do, which tells the backend through the client's own call. */
    private static void brightness(int level) {
        ThreeDimensionalCanvas.initColorTable(BRIGHTNESS[level], (byte) 6);
    }

    private static void size(int width, int height) {
        GlTriangleTest.width = width;
        GlTriangleTest.height = height;
    }

    private static int[] software(Scene scene) {
        int[] pixels = new int[width * height];
        Drawable.putPixels(width, height, pixels);
        ThreeDimensionalCanvas.init3D(width, height);
        ThreeDimensionalCanvas.anInt1531 = 0;
        scene.draw();
        return pixels;
    }

    /** Starts from a picture full of rubbish, because every pixel has to be written. */
    private static int[] gpu(Scene scene) {
        int[] pixels = new int[width * height];
        Arrays.fill(pixels, 0x5a5a5a5a);
        ThreeDimensionalCanvas.anInt1531 = 0;
        check(GpuRenderer.begin(width, height, 0, false, new GpuCamera()), "a pass starts");
        scene.draw();
        GpuRenderer.end(pixels);
        return pixels;
    }

    /** Draws the scene both ways and saves the pictures under the name, unless it is null. */
    private static Comparison compare(String name, Scene scene) throws IOException {
        Comparison comparison = new Comparison(software(scene), gpu(scene));
        if (name != null) comparison.save(name);
        return comparison;
    }

    private static Comparison compare(String name, List<Face> faces) throws IOException {
        return compare(name, () -> faces.forEach(Face::draw));
    }

    /**
     * Two pictures of one scene. A pixel that is black in both was not drawn and does not count, and neither does the last
     * column, because the software leaves it out of every triangle that crosses the edge of the view.
     */
    private static final class Comparison {
        final int[] software;
        final int[] gpu;
        long softwareDrawn;
        long drawn;
        long equal;
        long different;

        Comparison(int[] software, int[] gpu) {
            this.software = software;
            this.gpu = gpu;
            for (int index = 0; index < software.length; index++) {
                check(gpu[index] >>> 24 == 0, "the top byte of a pixel is 0");
                if (index % width == width - 1) continue;
                if (software[index] != 0) softwareDrawn++;
                if (software[index] == 0 && gpu[index] == 0) continue;
                drawn++;
                int distance = GpuTests.distance(software[index], gpu[index]);
                if (distance == 0) equal++;
                if (distance > TOLERANCE) different++;
            }
        }

        void save(String name) throws IOException {
            GpuTests.save(PICTURES, name, software, gpu, width, TOLERANCE);
        }

        /** How many percent of the pixels are no further apart than {@link #TOLERANCE}. */
        double within() {
            return 100.0 * (drawn - different) / drawn;
        }

        @Override
        public String toString() {
            return String.format(Locale.ROOT, "%d pixels drawn, %.3f%% the same, %.3f%% within %d, %d different", drawn,
                    100.0 * equal / drawn, within(), TOLERANCE, different);
        }
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
