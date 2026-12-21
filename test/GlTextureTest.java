import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Locale;
import java.util.Random;
import java.util.function.IntBinaryOperator;

import luna.ClientConfigurationFixture;

/**
 * Draws the same textured triangles with the software filler and with {@link GlBackend} and compares the pictures. Needs
 * a GPU, see {@link GpuTests}.
 *
 * <p>Saves the software picture, the GPU picture and a picture of the differences for each scene in the folder
 * {@code gl-textures} of the working folder, see {@link GpuTests#save}.</p>
 */
public final class GlTextureTest {

    private static final Path PICTURES = Path.of("gl-textures");
    /** How far a channel may be off before a pixel counts as different. */
    private static final int TOLERANCE = 3;
    private static final int SIDE = GlTextures.SIDE;

    /** Textures whose blue channel, the only one that keeps all its bits, is the column or the row of the texel plus 1. */
    private static final int COLUMNS = 1;
    private static final int ROWS = 2;
    /** Free for the checks that need another texture. */
    private static final int OTHER = 3;
    /** The two textures that the client of {@link GpuRendererTest#client} animates. */
    private static final int WATER = 17;
    private static final int LAVA = 24;

    private static int width;
    private static int height;

    /** A triangle in front of the camera, and three points in its plane where the texture is (0, 0), (1, 0) and (0, 1). */
    private record Face(int[] x, int[] y, int[] z, int[] textureX, int[] textureY, int[] textureZ) {

        /** Projects the corners as the client does and hands the triangle to the filler. */
        void draw(int texture) {
            int xA = screenX(0);
            int xB = screenX(1);
            int xC = screenX(2);
            clip(xA, xB, xC);
            ThreeDimensionalCanvas.textureTriangle(screenY(0), screenY(1), screenY(2), xA, xB, xC, 0, 0, 0, textureX[0],
                    textureX[1], textureX[2], textureY[0], textureY[1], textureY[2], textureZ[0], textureZ[1],
                    textureZ[2], texture);
        }

        private int screenX(int corner) {
            return width / 2 + x[corner] * ThreeDimensionalCanvas.projectionScale / z[corner];
        }

        private int screenY(int corner) {
            return height / 2 + y[corner] * ThreeDimensionalCanvas.projectionScale / z[corner];
        }

        long doubleArea() {
            return Math.abs((long) (screenX(1) - screenX(0)) * (screenY(2) - screenY(0))
                    - (long) (screenY(1) - screenY(0)) * (screenX(2) - screenX(0)));
        }

        /** Where in the texture the pixel lies, from 0 to 1 inside of it. Neither limited nor rounded. */
        double[] texturePoint(int pixelX, int pixelY) {
            double[] p = {textureX[0], textureY[0], textureZ[0]};
            double[] m = {textureX[0] - textureX[1], textureY[0] - textureY[1], textureZ[0] - textureZ[1]};
            double[] n = {textureX[2] - textureX[0], textureY[2] - textureY[0], textureZ[2] - textureZ[0]};
            double[] direction = {pixelX - width / 2, pixelY - height / 2, ThreeDimensionalCanvas.projectionScale};
            double depth = dot(cross(n, m), direction);
            return new double[] {dot(cross(n, p), direction) / depth, dot(cross(m, p), direction) / depth};
        }

        private static double[] cross(double[] a, double[] b) {
            return new double[] {a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0]};
        }

        private static double dot(double[] a, double[] b) {
            return a[0] * b[0] + a[1] * b[1] + a[2] * b[2];
        }
    }

    public static void main(String[] args) throws Exception {
        Archive textures = GlScene.textures();
        boolean ran;
        try (ClientConfigurationFixture configuration = ClientConfigurationFixture.install()) {
            ran = GpuTests.run("GlTextureTest", () -> {
                Files.createDirectories(PICTURES);
                GlBackend backend = new GlBackend();
                GpuRenderer.setBackend(backend);
                // Gives four pixels in a row the same Gouraud colour, which the GPU does not copy.
                ThreeDimensionalCanvas.jagged = false;
                try {
                    coordinates();
                    nearPlane();
                    shades();
                    smoothShades();
                    holes();
                    animation();
                    brightness();
                    realTextures(textures);
                } finally {
                    ThreeDimensionalCanvas.jagged = true;
                    GpuRenderer.setBackend(null);
                    backend.close();
                }
            });
        }
        if (ran) System.out.println("GlTextureTest passed, pictures in " + PICTURES.toAbsolutePath());
    }

    /** Counts how far apart the texels of the software and the GPU are. */
    private static final class Texels {
        long drawn;
        long near;
        long onlyOne;
        long left;
        long right;
        long aboveOrBelow;
        long exactKnown;
        long softwareExact;
        long gpuExact;

        double within() {
            return 100.0 * near / drawn;
        }

        boolean gpuIsExact() {
            return gpuExact >= 0.999 * exactKnown;
        }

        @Override
        public String toString() {
            return String.format(Locale.ROOT, "%d pixels, %.2f%% within one texel (%.3f%% drawn by only one); %.1f%% lie left"
                            + " of the texture, %.1f%% right of it, %.1f%% above or below; the exact texel: GPU %.3f%%,"
                            + " software %.2f%%", drawn, within(), 100.0 * onlyOne / drawn, 100.0 * left / drawn,
                    100.0 * right / drawn, 100.0 * aboveOrBelow / drawn, 100.0 * gpuExact / exactKnown,
                    100.0 * softwareExact / exactKnown);
        }
    }

    /**
     * Single faces at random angles and depths of 300 to 1,500 that reach over every side of their texture. In low memory
     * textures are 64 wide, and without it they can be.
     *
     * <p>The software limits u to the texture at every eighth pixel and draws a straight line between the limited values,
     * so it is wrong for up to eight pixels around the place where u leaves the texture, and nearly exact elsewhere. How
     * close the two are depends on how often that happens. The first faces have a texture as large as on the game's floor
     * tiles. On the others it is as small as 0.4 of the face, which the software draws too badly to compare with, so for
     * those only the exact texel counts.</p>
     */
    private static void coordinates() throws IOException {
        size(512, 334);
        for (boolean tiles : new boolean[] {true, false}) {
            coordinates(128, false, tiles);
            coordinates(64, false, tiles);
            coordinates(64, true, tiles);
        }
    }

    private static void coordinates(int side, boolean lowMemory, boolean tiles) throws IOException {
        memory(lowMemory);
        coordinateTextures(side);
        for (int projection : new int[] {512, 900}) {
            ThreeDimensionalCanvas.projectionScale = projection;
            Random random = new Random(45);
            Texels texels = new Texels();
            String name = (tiles ? "tile-" : "small-") + side + (lowMemory ? "-low-memory-" : "-") + projection;
            for (int faces = 0; faces < 600;) {
                Face face = face(random, tiles);
                if (face.doubleArea() < 400) continue;
                compare(faces == 0 ? name : null, () -> face.draw(COLUMNS), () -> face.draw(ROWS), face, side, texels);
                faces++;
            }
            String line = (tiles ? "Textures" : "Squeezed textures") + " of " + side + (lowMemory ? " in low memory" : "")
                    + ", projection " + projection + ": " + texels;
            System.out.println(line);
            check(texels.left > 10_000 && texels.right > 10_000 && texels.aboveOrBelow > 10_000,
                    "every side of the texture is seen: " + line);
            if (tiles) check(texels.within() >= 97, "the GPU shows the software's texels: " + line);
            check(texels.gpuIsExact(), "the GPU shows the exact texel: " + line);
        }
        ThreeDimensionalCanvas.projectionScale = ThreeDimensionalCanvas.CLASSIC_PROJECTION_SCALE;
        memory(false);
    }

    private static void coordinateTextures(int side) {
        int[] colours = new int[SIDE];
        for (int index = 0; index < colours.length; index++) colours[index] = index + 1;
        texture(COLUMNS, side, colours, (u, v) -> u);
        texture(ROWS, side, colours, (u, v) -> v);
    }

    /**
     * A face with its texture in the middle of it: a square of 128 units in the plane of the face if it is a tile, and
     * otherwise the shape of the face itself at 0.4 to 1 times its size.
     */
    private static Face face(Random random, boolean tile) {
        int[] middle = {random.nextInt(600) - 300, random.nextInt(400) - 200, 400 + random.nextInt(1000)};
        int[] reach = {150, 150, 100};
        double scale = 0.4 + 0.6 * random.nextDouble();
        int[][] corners = new int[3][3];
        double[] right = new double[3];
        double[] down = new double[3];
        for (int axis = 0; axis < 3; axis++) {
            for (int corner = 0; corner < 3; corner++)
                corners[axis][corner] = middle[axis] + random.nextInt(2 * reach[axis]) - reach[axis];
            right[axis] = scale * (corners[axis][1] - corners[axis][0]);
            down[axis] = scale * (corners[axis][2] - corners[axis][0]);
        }
        double first = 1 / 3.0;
        if (tile) {
            double along = Face.dot(right, down) / Face.dot(right, right);
            for (int axis = 0; axis < 3; axis++) down[axis] -= along * right[axis];
            double wide = Math.sqrt(Face.dot(right, right));
            double high = Math.sqrt(Face.dot(down, down));
            for (int axis = 0; axis < 3; axis++) {
                right[axis] *= 128 / wide;
                down[axis] *= 128 / high;
            }
            first = 0.5;
        }
        int[][] points = new int[3][3];
        for (int axis = 0; axis < 3; axis++) {
            double start = Arrays.stream(corners[axis]).average().orElseThrow() - first * (right[axis] + down[axis]);
            points[axis][0] = (int) Math.round(start);
            points[axis][1] = (int) Math.round(start + right[axis]);
            points[axis][2] = (int) Math.round(start + down[axis]);
        }
        return new Face(corners[0], corners[1], corners[2], points[0], points[1], points[2]);
    }

    /**
     * Draws a face once with each of the {@link #coordinateTextures} and compares the texels, also with the exact ones. A
     * pixel that only one of the two draws counts as different. The last column does not count, because the software
     * leaves it out of every triangle that crosses the edge of the view.
     */
    private static void compare(String name, Runnable columns, Runnable rows, Face face, int side, Texels texels)
            throws IOException {
        int[] softwareU = software(columns);
        int[] softwareV = software(rows);
        int[] gpuU = gpu(columns);
        int[] gpuV = gpu(rows);
        if (name != null) {
            GpuTests.save(PICTURES, name + "-columns", softwareU, gpuU, width, 1);
            GpuTests.save(PICTURES, name + "-rows", softwareV, gpuV, width, 1);
        }
        for (int index = 0; index < gpuU.length; index++) {
            boolean inSoftware = softwareU[index] != 0;
            boolean onGpu = gpuU[index] != 0;
            check(inSoftware == (softwareV[index] != 0) && onGpu == (gpuV[index] != 0), "both textures cover the same");
            if (index % width == width - 1 || !inSoftware && !onGpu) continue;
            texels.drawn++;
            if (inSoftware != onGpu) {
                texels.onlyOne++;
                continue;
            }
            int rowsApart = Math.abs(softwareV[index] - gpuV[index]);
            if (Math.abs(softwareU[index] - gpuU[index]) <= 1 && Math.min(rowsApart, side - rowsApart) <= 1) texels.near++;
            double[] point = face.texturePoint(index % width, index / width);
            double u = point[0] * side;
            double v = point[1] * side;
            if (u < 0) texels.left++;
            if (u >= side) texels.right++;
            if (v < 0 || v >= side) texels.aboveOrBelow++;
            // So close to the edge of a texel the rounding decides.
            if (Math.abs(u - Math.rint(u)) < 0.02 || Math.abs(v - Math.rint(v)) < 0.02) continue;
            texels.exactKnown++;
            int exactU = 1 + (int) Math.max(0, Math.min(side - 1, Math.floor(u)));
            int exactV = 1 + Math.floorMod((int) Math.floor(v), side);
            if (gpuU[index] == exactU && gpuV[index] == exactV) texels.gpuExact++;
            if (softwareU[index] == exactU && softwareV[index] == exactV) texels.softwareExact++;
        }
    }

    /**
     * Models with one and with two corners of a face behind the near plane, where the client cuts them off. The points
     * that place the texture stay behind the camera.
     */
    private static void nearPlane() throws IOException {
        size(512, 334);
        coordinateTextures(SIDE);
        int[][][] corners = {{{-700, 300, -700}, {40, 0, -40}, {100, -190, 100}},
                {{300, -700, 300}, {-40, 0, 40}, {-190, 100, -190}}};
        int modelX = 700;
        int modelZ = 200;
        for (int projection : new int[] {512, 900}) {
            ThreeDimensionalCanvas.projectionScale = projection;
            for (int behind = 1; behind <= 2; behind++) {
                int[] x = corners[behind - 1][0];
                int[] y = corners[behind - 1][1];
                int[] z = corners[behind - 1][2];
                Model columns = model(x, y, z, COLUMNS);
                Model rows = model(x, y, z, ROWS);
                int[] cameraX = Arrays.stream(x).map(value -> value + modelX).toArray();
                int[] cameraZ = Arrays.stream(z).map(value -> value + modelZ).toArray();
                check(Arrays.stream(cameraZ).filter(depth -> depth < 50).count() == behind, "corners are behind the plane");
                Texels texels = new Texels();
                compare("near-plane-" + behind + "-" + projection,
                        () -> columns.render(0, 0, 65536, 0, 65536, modelX, 0, modelZ, 0),
                        () -> rows.render(0, 0, 65536, 0, 65536, modelX, 0, modelZ, 0),
                        new Face(cameraX, y, cameraZ, cameraX, y, cameraZ), SIDE, texels);
                String line = "Face with " + behind + " of 3 corners behind the near plane, projection " + projection + ": "
                        + texels;
                System.out.println(line);
                check(texels.drawn > 1000, "the rest of the face is visible: " + line);
                check(texels.within() >= 97, "a cut face shows the software's texels: " + line);
                check(texels.gpuIsExact(), "a cut face keeps its texture in place: " + line);
            }
        }
        ThreeDimensionalCanvas.projectionScale = ThreeDimensionalCanvas.CLASSIC_PROJECTION_SCALE;
    }

    /** One textured face whose corners also place the texture. */
    private static Model model(int[] x, int[] y, int[] z, int texture) {
        Model model = new Model(-1);
        model.verticesCount = 3;
        model.verticesX = x;
        model.verticesY = y;
        model.verticesZ = z;
        model.faceCount = 1;
        model.faceIndicesX = new int[] {0};
        model.faceIndicesY = new int[] {1};
        model.faceIndicesZ = new int[] {2};
        model.faceRenderTypes = new int[] {2};
        model.faceColorsA = new int[1];
        model.faceColorsB = new int[1];
        model.faceColorsC = new int[1];
        model.faceTransparency = new int[1];
        model.colors = new int[] {texture};
        model.textureVertexCount = 1;
        model.textureVertexIndicesA = new int[] {0};
        model.textureVertexIndicesB = new int[] {1};
        model.textureVertexIndicesC = new int[] {2};
        model.calculateRadius();
        return model;
    }

    /** A square for each shade from 0 to 127 in each of 49 colours, the darkest and the lightest possible among them. */
    private static void shades() throws IOException {
        int square = 8;
        int[] colours = new int[49];
        int[] special = {0x000001, 0x000800, 0x080000, 0x080808, 0x000007, 0xffffff, 0xf8f8ff, 0x0000ff, 0x00ff00, 0xff0000};
        Random random = new Random(8);
        for (int row = 0; row < colours.length; row++) {
            colours[row] = row < special.length ? special[row] : random.nextInt(0x1000000) | 1;
            texture(1 + row, SIDE, new int[] {colours[row]}, (u, v) -> 0);
        }
        size(128 * square, colours.length * square);
        int background = 0x35608a;
        Runnable scene = () -> {
            rectangle(0, 0, width, height, background);
            for (int row = 0; row < colours.length; row++) {
                for (int shade = 0; shade < 128; shade++) {
                    int left = shade * square;
                    int top = row * square;
                    int[] shades = {shade, shade, shade};
                    facing(new int[] {left, left + square, left}, new int[] {top, top, top + square}, shades, 1 + row);
                    facing(new int[] {left + square, left + square, left}, new int[] {top, top + square, top + square},
                            shades, 1 + row);
                }
            }
        };
        int[] software = software(scene);
        int[] gpu = gpu(scene);
        GpuTests.save(PICTURES, "shades", software, gpu, width, TOLERANCE);
        for (int index = 0; index < gpu.length; index++) {
            int shade = index % width / square;
            int texel = colours[index / width / square] & GlTextures.COLOUR_MASK;
            check(software[index] == shaded(texel, shade), "the software draws every square");
            check(gpu[index] == software[index], "colour " + Integer.toHexString(texel) + " at shade " + shade + " is "
                    + Integer.toHexString(software[index]) + ", not " + Integer.toHexString(gpu[index]));
        }
        System.out.println("Shades 0 to 127 of " + colours.length + " colours: exactly the software's colour");
    }

    /** The colour the software gives a texel at a shade. */
    private static int shaded(int texel, int shade) {
        int level = shade >> 4 & 3;
        int less = level == 0 ? 0 : level == 1 ? texel >>> 3 : level == 2 ? texel >>> 2 : (texel >>> 2) + (texel >>> 3);
        return (texel - less & GlTextures.COLOUR_MASK) >>> (shade >> 6);
    }

    /**
     * Faces whose corners have different shades. The software keeps a level for eight pixels in a row, so the borders
     * between two levels are not in the same place. The GPU has the level of the point (x + 1/2, y).
     */
    private static void smoothShades() throws IOException {
        size(512, 334);
        int texel = 0xf8f8ff;
        texture(OTHER, SIDE, new int[] {texel}, (u, v) -> 0);
        Random random = new Random(16);
        long drawn = 0;
        long same = 0;
        long beside = 0;
        long exact = 0;
        for (int faces = 0; faces < 300; faces++) {
            int[] x = new int[3];
            int[] y = new int[3];
            int[] shade = new int[3];
            for (int corner = 0; corner < 3; corner++) {
                x[corner] = random.nextInt(width);
                y[corner] = random.nextInt(height);
                shade[corner] = random.nextInt(128);
            }
            Runnable scene = () -> facing(x, y, shade, OTHER);
            int[] software = software(scene);
            int[] gpu = gpu(scene);
            if (faces == 0) GpuTests.save(PICTURES, "smooth-shades", software, gpu, width, TOLERANCE);
            double area = (double) (x[1] - x[0]) * (y[2] - y[0]) - (double) (y[1] - y[0]) * (x[2] - x[0]);
            for (int index = 0; index < gpu.length; index++) {
                if (software[index] == 0 || gpu[index] == 0) continue;
                drawn++;
                int apart = Math.abs(level(texel, software[index]) - level(texel, gpu[index]));
                if (apart == 0) same++;
                if (apart == 1) beside++;
                double right = index % width + 0.5 - x[0];
                double down = index / width - y[0];
                double value = shade[0] + ((shade[1] - shade[0]) * (right * (y[2] - y[0]) - down * (x[2] - x[0]))
                        + (shade[2] - shade[0]) * (down * (x[1] - x[0]) - right * (y[1] - y[0]))) / area;
                if (gpu[index] == shaded(texel, (int) Math.max(0, Math.min(127, value)))) exact++;
            }
        }
        String line = String.format(Locale.ROOT, "Faces with a different shade at each corner: %.2f%% of the pixels have the"
                        + " software's level, %.2f%% the one before or after it, %.2f%% another; the GPU has the exact level"
                        + " in %.3f%%", 100.0 * same / drawn, 100.0 * beside / drawn, 100.0 * (drawn - same - beside) / drawn,
                100.0 * exact / drawn);
        System.out.println(line);
        check(same + beside > 0.99 * drawn && exact > 0.999 * drawn, line);
    }

    private static int level(int texel, int colour) {
        for (int level = 0; level < 8; level++) if (shaded(texel, level << 4) == colour) return level;
        throw new AssertionError(Integer.toHexString(colour) + " is no shade of the texture");
    }

    /**
     * A texture with holes over a pattern, at each of the eight levels of shade, and with a transparency set, which the
     * software ignores for textures. A dark texel of which the shade leaves nothing is a hole as well. In the row below
     * is a texture without holes, where the same texels are black.
     */
    private static void holes() throws IOException {
        int[] colours = {0, 0xe0a010, 0x000001, 0x000800, 0x40c080, 0x080000, 0x080808, 0xf8f8ff};
        int[] solid = colours.clone();
        solid[0] = 0x3050f0;
        IntBinaryOperator blocks = (u, v) -> (u / 16 + v / 16) % 8;
        texture(OTHER, SIDE, colours, blocks);
        texture(OTHER + 1, SIDE, solid, blocks);
        int side = 2 * SIDE;
        size(8 * side, 2 * side);
        Runnable pattern = () -> {
            for (int y = 0; y < height; y += 8)
                for (int x = 0; x < width; x += 8)
                    rectangle(x, y, 8, 8, 0x402010 + 0x1f3b57 * ((x / 8 * 5 + y / 8 * 3) % 8) & 0xffffff);
        };
        Runnable scene = () -> {
            pattern.run();
            ThreeDimensionalCanvas.anInt1531 = 128;
            for (int level = 0; level < 8; level++)
                for (int row = 0; row < 2; row++) square(level * side, row * side, level * 16 + 8, OTHER + row);
        };
        int[] behind = gpu(pattern);
        int[] software = software(scene);
        int[] gpu = gpu(scene);
        GpuTests.save(PICTURES, "holes", software, gpu, width, TOLERANCE);
        check(Arrays.equals(behind, software(pattern)), "both draw the same pattern");
        int checked = 0;
        int seen = 0;
        int darkened = 0;
        for (int index = 0; index < gpu.length; index++) {
            int x = index % width;
            int y = index / width;
            // On the edge of two blocks the rounding decides.
            if (x % 32 == 0 || y % 32 == 0) continue;
            int texel = (y < side ? colours : solid)[blocks.applyAsInt(x % side / 2, y % side / 2)] & GlTextures.COLOUR_MASK;
            int colour = shaded(texel, x / side * 16 + 8);
            boolean hole = y < side && colour == 0;
            checked++;
            if (hole) seen++;
            if (hole && texel != 0) darkened++;
            String expected = Integer.toHexString(hole ? behind[index] : colour) + " at " + x + "," + y;
            check(software[index] == (hole ? behind[index] : colour), "the software shows " + expected);
            check(gpu[index] == software[index], "the GPU shows " + expected + ", not " + Integer.toHexString(gpu[index]));
        }
        System.out.println("Holes: " + checked + " pixels are the software's, " + seen + " of them show what is behind, "
                + darkened + " through texels too dark for their shade. A transparency of 128 changes nothing");
    }

    /**
     * Lets the client scroll its water and changes two other textures without telling anyone. Only water was reported, so
     * only water may look different.
     */
    private static void animation() throws Exception {
        int side = 2 * SIDE;
        size(3 * side, side);
        int[] ids = {WATER, LAVA, OTHER};
        int[] colours = greys();
        for (int id : ids) texture(id, SIDE, colours, (u, v) -> 1 + (v + id) % 100);
        Runnable scene = () -> {
            for (int column = 0; column < ids.length; column++) square(column * side, 0, 0, ids[column]);
        };
        int[] before = gpu(scene);
        check(sameInside(before, software(scene)), "the textures are drawn as in software");
        client game = GpuRendererTest.client();
        // The client animates textures that were used since a given stamp.
        ThreeDimensionalCanvas.anIntArray1546[WATER] = 10;
        ThreeDimensionalCanvas.anIntArray1546[LAVA] = 0;
        game.animateTexture_65(5);
        for (int id : new int[] {LAVA, OTHER}) Arrays.fill(ThreeDimensionalCanvas.textures[id].pixels_1516, (byte) 100);
        int[] after = gpu(scene);
        GpuTests.save(PICTURES, "animation", before, after, width, TOLERANCE);
        for (int y = 1; y < side; y += 2) {
            for (int x = 1; x < width; x += 2) {
                int id = ids[x / side];
                int row = id == WATER ? y / 2 - 2 & SIDE - 1 : y / 2;
                int expected = colours[1 + (row + id) % 100] & GlTextures.COLOUR_MASK;
                check(after[y * width + x] == expected, "texture " + id + " at " + x + "," + y + " is "
                        + Integer.toHexString(expected) + ", not " + Integer.toHexString(after[y * width + x]));
            }
        }
        check(Arrays.equals(after, gpu(scene)), "nothing more changes without a report");
        for (int id : new int[] {LAVA, OTHER}) ThreeDimensionalCanvas.pushTexture(id);
        int[] reported = gpu(scene);
        check(!sameInside(after, reported) && sameInside(reported, software(scene)), "the others are new once reported");
        System.out.println("Animation: the water the client scrolled is new in the next picture, two textures that changed"
                + " without a report are not");
    }

    /** Another brightness changes the colours of every texture. */
    private static void brightness() {
        int side = 2 * SIDE;
        size(2 * side, side);
        for (int id : new int[] {OTHER, LAVA}) texture(id, SIDE, greys(), (u, v) -> 1 + (v + id) % 100);
        Runnable scene = () -> {
            square(0, 0, 0, OTHER);
            square(side, 0, 0, LAVA);
        };
        int[] before = gpu(scene);
        for (double brightness : new double[] {0.9, 0.6}) {
            ThreeDimensionalCanvas.initColorTable(brightness, (byte) 6);
            int[] gpu = gpu(scene);
            check(sameInside(gpu, software(scene)), "textures have the software's colours at brightness " + brightness);
            check(!sameInside(gpu, before), "brightness " + brightness + " changes the textures");
            before = gpu;
        }
        System.out.println("Brightness: all textures change with it, to exactly the software's colours");
    }

    private static int[] greys() {
        int[] colours = new int[101];
        for (int colour = 1; colour < colours.length; colour++) colours[colour] = colour * 0x20202;
        return colours;
    }

    /** Whether two pictures of {@link #square}s agree in the middle of every texel. */
    private static boolean sameInside(int[] first, int[] second) {
        for (int y = 1; y < height; y += 2)
            for (int x = 1; x < width; x += 2) if (first[y * width + x] != second[y * width + x]) return false;
        return true;
    }

    /** The game's own textures, unpacked as the client does it, in {@link GlScene}. */
    private static void realTextures(Archive textures) throws IOException {
        if (textures == null) {
            System.out.println("No cache in data/bootstrap, skipped the scenes with the game's textures");
            return;
        }
        size(1210, 833);
        for (boolean lowMemory : new boolean[] {false, true}) {
            memory(lowMemory);
            ThreeDimensionalCanvas.unpackTextures(textures);
            check(ThreeDimensionalCanvas.loadedTextures == 50, "every texture loads");
            for (int brightness : new int[] {1, 4}) {
                ThreeDimensionalCanvas.initColorTable(1 - brightness / 10.0, (byte) 6);
                for (int projection : new int[] {512, 900}) scene(brightness, projection, lowMemory);
            }
        }
        ThreeDimensionalCanvas.projectionScale = ThreeDimensionalCanvas.CLASSIC_PROJECTION_SCALE;
        memory(false);
    }

    /**
     * The texel beside the right one can have any other colour, so this also counts the pixels that have the colour of the
     * software's pixel or of one beside it.
     */
    private static void scene(int brightness, int projection, boolean lowMemory) throws IOException {
        ThreeDimensionalCanvas.projectionScale = projection;
        GlScene scene = GlScene.courtyard();
        int[] software = software(scene::draw);
        int[] gpu = gpu(scene::draw);
        GpuTests.save(PICTURES, "scene-brightness-" + brightness + "-projection-" + projection
                + (lowMemory ? "-low-memory" : ""), software, gpu, width, TOLERANCE);
        long drawn = 0;
        long within = 0;
        long near = 0;
        for (int y = 1; y < height - 1; y++) {
            for (int x = 1; x < width - 2; x++) {
                int at = y * width + x;
                drawn++;
                if (GpuTests.distance(software[at], gpu[at]) <= TOLERANCE) within++;
                boolean close = false;
                for (int beside = -width; beside <= width; beside += width)
                    for (int other = at + beside - 1; other <= at + beside + 1; other++)
                        close |= GpuTests.distance(software[other], gpu[at]) <= TOLERANCE;
                if (close) near++;
            }
        }
        String line = String.format(Locale.ROOT, "Scene, brightness %d, projection %d%s: %.2f%% of the pixels within %d of"
                        + " the software, %.2f%% within %d of the same pixel or one beside it", brightness, projection,
                lowMemory ? ", low memory" : "", 100.0 * within / drawn, TOLERANCE, 100.0 * near / drawn, TOLERANCE);
        System.out.println(line);
        check(near >= 0.97 * drawn, "the scene looks like the software's: " + line);
    }

    /** Switches between textures of 64 and of up to 128 texels, which the client does only before it loads them. */
    private static void memory(boolean low) {
        ThreeDimensionalCanvas.lowMemory = low;
        ThreeDimensionalCanvas.clearTexels();
        ThreeDimensionalCanvas.initTextureBufferPool(20);
    }

    /** Puts a texture into its slot. {@code index} picks the entry of {@code colours} for a texel. */
    private static void texture(int id, int side, int[] colours, IntBinaryOperator index) {
        byte[] indices = new byte[side * side];
        for (int v = 0; v < side; v++)
            for (int u = 0; u < side; u++) indices[v * side + u] = (byte) index.applyAsInt(u, v);
        ThreeDimensionalCanvas.textures[id] = new IndexedSprite(side, side, 0, 0, side, side, indices, colours);
        ThreeDimensionalCanvas.anIntArrayArray1549[id] = colours.clone();
        ThreeDimensionalCanvas.loadedTextures = 50;
        ThreeDimensionalCanvas.pushTexture(id);
    }

    /** A whole texture on the screen, with two by two pixels for each of its 128 by 128 texels. */
    private static void square(int left, int top, int shade, int texture) {
        int right = left + 2 * SIDE;
        int bottom = top + 2 * SIDE;
        int x = (left - width / 2) / 2;
        int y = (top - height / 2) / 2;
        int z = ThreeDimensionalCanvas.projectionScale / 2;
        clip(left, right);
        ThreeDimensionalCanvas.textureTriangle(top, top, bottom, left, right, left, shade, shade, shade, x, x + SIDE, x, y,
                y, y + SIDE, z, z, z, texture);
        ThreeDimensionalCanvas.textureTriangle(top, bottom, bottom, right, right, left, shade, shade, shade, x, x + SIDE, x,
                y, y, y + SIDE, z, z, z, texture);
    }

    /** A triangle on the screen with a texture of one colour, so it does not matter where that lies. */
    private static void facing(int[] x, int[] y, int[] shade, int texture) {
        clip(x);
        ThreeDimensionalCanvas.textureTriangle(y[0], y[1], y[2], x[0], x[1], x[2], shade[0], shade[1], shade[2], -100, 100,
                -100, -100, -100, 100, 500, 500, 500, texture);
    }

    private static void rectangle(int left, int top, int wide, int high, int rgb) {
        int right = left + wide;
        int bottom = top + high;
        clip(left, right);
        ThreeDimensionalCanvas.flatTriangle(top, top, bottom, left, right, left, rgb);
        ThreeDimensionalCanvas.flatTriangle(top, bottom, bottom, right, right, left, rgb);
    }

    /** The fillers look for the edges of the view only when told to, and then leave the last column out. */
    private static void clip(int... x) {
        ThreeDimensionalCanvas.hClip = Arrays.stream(x).anyMatch(corner -> corner < 0 || corner > width);
    }

    private static void size(int width, int height) {
        GlTextureTest.width = width;
        GlTextureTest.height = height;
    }

    private static int[] software(Runnable scene) {
        int[] pixels = new int[width * height];
        prepare(pixels);
        scene.run();
        return pixels;
    }

    /** Starts from a picture full of rubbish, because every pixel has to be written. */
    private static int[] gpu(Runnable scene) {
        int[] pixels = new int[width * height];
        Arrays.fill(pixels, 0x5a5a5a5a);
        prepare(pixels);
        check(GpuRenderer.begin(width, height, 0, false, new GpuCamera()), "a pass starts");
        scene.run();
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
