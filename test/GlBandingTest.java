import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Locale;
import java.util.Random;
import java.util.Set;

import luna.ClientConfigurationFixture;

/**
 * Verifies how {@link GlBackend} removes colour banding: shades run into each other without steps and never leave those of
 * their face, a texture is as bright as the middle of its bands, and everything that has no bands stays as it is. Needs a
 * GPU, see {@link GpuTests}.
 *
 * <p>Saves {@link GlScene} with and without banding in the folder {@code gl-banding} of the working folder, where the
 * picture with banding is called software, see {@link GpuTests#save}.</p>
 */
public final class GlBandingTest {

    private static final Path PICTURES = Path.of("gl-banding");
    private static final int[] COUNTS = {0, 4, 16};
    private static final double[] BRIGHTNESS = {0.9, 0.8, 0.7, 0.6};
    private static final int TEXTURE = 3;
    private static final int BACKGROUND = 0xff00ff;
    /** All its channels are even, so that half of it is exact. */
    private static final int TEXEL = 0xf8a058;
    /** Every level of the software's shading, as how much is left of a colour. */
    private static final double[] LEVELS = {1, 7 / 8.0, 6 / 8.0, 5 / 8.0, 4 / 8.0, 7 / 16.0, 6 / 16.0, 5 / 16.0};

    private static GlBackend backend;
    private static int width;
    private static int height;

    public static void main(String[] args) throws Exception {
        Archive textures = GlScene.textures();
        boolean ran;
        try (ClientConfigurationFixture configuration = ClientConfigurationFixture.install()) {
            ran = GpuTests.run("GlBandingTest", () -> {
                Files.createDirectories(PICTURES);
                backend = new GlBackend();
                GpuRenderer.setBackend(backend);
                try {
                    for (int samples : COUNTS) {
                        if (samples != 0) edges(samples);
                        for (double brightness : BRIGHTNESS) {
                            ThreeDimensionalCanvas.initColorTable(brightness, (byte) 6);
                            gouraudRamp(samples);
                            singleShades(samples);
                        }
                        textureRamp(samples);
                        textureLevels(samples);
                        holes(samples);
                    }
                    scene(textures);
                } finally {
                    GpuRenderer.setBackend(null);
                    backend.close();
                }
            });
        }
        if (ran) System.out.println("GlBandingTest passed, pictures in " + PICTURES.toAbsolutePath());
    }

    /** A shade that gets lighter over the whole width, in several hues and saturations. */
    private static void gouraudRamp(int samples) {
        size(1024, 16);
        for (int hue : new int[] {0, 20 << 3 | 4, 43 << 3 | 7, 63 << 3 | 2}) {
            GpuTriangleStream stream = new GpuTriangleStream();
            int left = hue << 7 | 20;
            int right = hue << 7 | 60;
            stream.gouraud(-10, -10, 40, -10, 1034, -10, left, right, left, 0);
            stream.gouraud(-10, 40, 40, 1034, 1034, -10, right, right, left, 0);
            int[] banded = draw(stream, samples, false);
            int[] smooth = draw(stream, samples, true);
            String what = "hue " + hue + " with " + samples + " samples";
            check(largestStep(banded) > 1, "there are bands to remove in " + what);
            check(largestStep(smooth) <= 1, "no step is visible in " + what + ": " + largestStep(smooth));
            check(colours(smooth) > colours(banded), "there are colours between the bands in " + what);
            if (samples == 16) continue;
            for (int x = 0; x < width; x++) {
                int at = 8 * width + x;
                int light = lightness(hue, banded[at]);
                int next = ThreeDimensionalCanvas.anIntArray1548[hue << 7 | light + 1];
                check(between(smooth[at], banded[at], next), "pixel " + x + " lies between its band and the next in " + what
                        + ": " + Integer.toHexString(smooth[at]));
            }
        }
    }

    private static int lightness(int hue, int rgb) {
        for (int light = 0; light < 127; light++)
            if (ThreeDimensionalCanvas.anIntArray1548[hue << 7 | light] == rgb) return light;
        throw new AssertionError(Integer.toHexString(rgb) + " is not in the palette");
    }

    private static boolean between(int rgb, int first, int second) {
        for (int shift = 0; shift <= 16; shift += 8) {
            int value = rgb >> shift & 0xff;
            int a = first >> shift & 0xff;
            int b = second >> shift & 0xff;
            if (value < Math.min(a, b) - 1 || value > Math.max(a, b) + 1) return false;
        }
        return true;
    }

    /** Faces in one colour or one shade, from the darkest to the lightest, opaque and transparent. */
    private static void singleShades(int samples) {
        size(1024, 64);
        GpuTriangleStream stream = new GpuTriangleStream();
        rectangle(stream, -10, -10, 1044, 84, 0x406080);
        for (int light = 0; light < 128; light++) {
            for (int row = 0; row < 8; row++) {
                int index = row * 73 % 512 << 7 | light;
                int left = light * 8;
                int top = row * 8;
                int transparency = row % 2 * 100;
                if (row == 7) {
                    stream.flat(top, top, top + 8, left, left + 8, left, index * 0x1f31 & 0xffffff, transparency);
                    continue;
                }
                stream.gouraud(top, top, top + 8, left, left + 8, left, index, index, index, transparency);
                stream.gouraud(top, top + 8, top + 8, left + 8, left + 8, left, index, index, index, transparency);
            }
        }
        check(Arrays.equals(draw(stream, samples, false), draw(stream, samples, true)),
                "faces without bands stay the same with " + samples + " samples");
    }

    /**
     * At the edge of a face anti aliasing colours pixels whose centre lies outside of it, where the lightness would go on
     * past that of the corners. The palette is green for every lightness that no corner reaches.
     */
    private static void edges(int samples) {
        int darkest = 40;
        int lightest = 60;
        int[] palette = new int[0x10000];
        for (int index = 0; index < palette.length; index++) {
            int light = index & 127;
            palette[index] = light < darkest || light > lightest ? 0x00ff00 : 0x800000 | light;
        }
        ThreeDimensionalCanvas.anIntArray1548 = palette;
        backend.paletteChanged();
        size(1024, 512);
        Random random = new Random(12);
        GpuTriangleStream stream = new GpuTriangleStream();
        for (int triangle = 0; triangle < 4000; triangle++) {
            int left = random.nextInt(width - 24);
            int top = random.nextInt(height - 24);
            stream.gouraud(top + random.nextInt(24), top + random.nextInt(24), top + random.nextInt(24),
                    left + random.nextInt(24), left + random.nextInt(24), left + random.nextInt(24), darkest, lightest,
                    random.nextBoolean() ? darkest : lightest, 0);
        }
        int drawn = 0;
        for (int pixel : draw(stream, samples, true)) {
            if (pixel != 0) drawn++;
            check((pixel >> 8 & 0xff) == 0, "a face only has the shades of its corners with " + samples + " samples: "
                    + Integer.toHexString(pixel));
        }
        check(drawn > 10_000, "the faces are visible: " + drawn);
    }

    /** The face reaches past the view, because anti aliasing mixes its edges with the black beside it. */
    private static void textureRamp(int samples) {
        solidTexture();
        size(1024, 16);
        GpuTriangleStream stream = new GpuTriangleStream();
        textured(stream, -8, -8, 1040, 32, 0, 127);
        int[] banded = draw(stream, samples, false);
        int[] smooth = draw(stream, samples, true);
        check(colours(banded) <= 8 + (samples == 16 ? 3 * 7 : 0), "a texture has eight bands: " + colours(banded));
        check(largestStep(smooth) <= 1, "no step is visible in a texture with " + samples + " samples: "
                + largestStep(smooth));
        for (int x = 0; x < width; x++) {
            double level = Math.max(0, Math.min(7, 127.0 * (x + 8.5) / 1040 / 16 - 0.5));
            int lower = Math.min(6, (int) level);
            double left = LEVELS[lower] + (LEVELS[lower + 1] - LEVELS[lower]) * (level - lower);
            check(GpuTests.distance(smooth[8 * width + x], scaled(left)) <= 1, "pixel " + x + " has the shade between the"
                    + " levels: " + Integer.toHexString(smooth[8 * width + x]) + ", not " + Integer.toHexString(scaled(left)));
        }
    }

    /** In the middle of each level the brightness is that of the level, apart from the bits the software cuts off. */
    private static void textureLevels(int samples) {
        solidTexture();
        size(1024, 16);
        GpuTriangleStream stream = new GpuTriangleStream();
        for (int level = 0; level < 8; level++) textured(stream, level * 128, 0, 128, 16, level * 16 + 8, level * 16 + 8);
        int[] banded = draw(stream, samples, false);
        int[] smooth = draw(stream, samples, true);
        for (int level = 0; level < 8; level++) {
            int at = 8 * width + level * 128 + 64;
            check(GpuTests.distance(smooth[at], scaled(LEVELS[level])) <= 1, "level " + level + " keeps its brightness");
            check(GpuTests.distance(smooth[at], banded[at]) <= 8, "level " + level + " is close to the software's");
            if (level % 4 == 0) check(smooth[at] == banded[at], "level " + level + " cuts nothing off");
        }
    }

    private static int scaled(double left) {
        int rgb = 0;
        for (int shift = 0; shift <= 16; shift += 8) rgb |= (int) Math.round((TEXEL >> shift & 0xff) * left) << shift;
        return rgb;
    }

    /** Dark texels beside holes turn into holes at some shades, and have to do so at the same ones. */
    private static void holes(int samples) {
        Random random = new Random(4);
        int[] colours = {0, 0x000001, 0x000002, 0x080800, 0x100008, 0x305070, 0xf8f8ff};
        byte[] texels = new byte[GlTextures.SIDE * GlTextures.SIDE];
        for (int index = 0; index < texels.length; index++) texels[index] = (byte) random.nextInt(colours.length);
        texture(texels, colours);
        size(1024, 256);
        GpuTriangleStream stream = new GpuTriangleStream();
        rectangle(stream, -10, -10, 1044, 276, BACKGROUND);
        textured(stream, 0, 0, 1024, 256, 0, 127);
        int[] banded = draw(stream, samples, false);
        int[] smooth = draw(stream, samples, true);
        int holes = 0;
        for (int index = 0; index < banded.length; index++) {
            if (banded[index] == BACKGROUND) holes++;
            check((banded[index] == BACKGROUND) == (smooth[index] == BACKGROUND), "pixel " + index + " is a hole in both or"
                    + " in none with " + samples + " samples");
        }
        check(holes > 0 && holes < banded.length, "some pixels are holes: " + holes);
    }

    /** The game's own textures beside shaded floors, whose brightness may not change as a whole. */
    private static void scene(Archive textures) throws IOException {
        if (textures == null) {
            System.out.println("No cache in data/bootstrap, skipped the scene with the game's textures");
            return;
        }
        size(1210, 833);
        ThreeDimensionalCanvas.lowMemory = false;
        ThreeDimensionalCanvas.unpackTextures(textures);
        ThreeDimensionalCanvas.clearTexels();
        ThreeDimensionalCanvas.initTextureBufferPool(20);
        ThreeDimensionalCanvas.initColorTable(0.8, (byte) 6);
        GlScene scene = GlScene.courtyard();
        for (int samples : COUNTS) {
            int[] banded = scene(scene, samples, false);
            int[] smooth = scene(scene, samples, true);
            GpuTests.save(PICTURES, "scene-" + samples, banded, smooth, width, 3);
            int changed = 0;
            long brighter = 0;
            for (int index = 0; index < banded.length; index++) {
                if (banded[index] != smooth[index]) changed++;
                for (int shift = 0; shift <= 16; shift += 8)
                    brighter += (smooth[index] >> shift & 0xff) - (banded[index] >> shift & 0xff);
            }
            double average = brighter / 3.0 / banded.length;
            System.out.printf(Locale.ROOT, "Scene with %d samples: %.1f%% of the pixels change, %.2f of 255 brighter on"
                    + " average%n", samples, 100.0 * changed / banded.length, average);
            check(changed > banded.length / 10 && Math.abs(average) < 3, "the scene is smoother and as bright as before");
        }
    }

    private static int[] scene(GlScene scene, int samples, boolean removeBanding) {
        int[] pixels = new int[width * height];
        Drawable.putPixels(width, height, pixels);
        ThreeDimensionalCanvas.init3D(width, height);
        check(GpuRenderer.begin(width, height, samples, removeBanding, new GpuCamera()), "a pass starts");
        scene.draw();
        GpuRenderer.end(pixels);
        return pixels;
    }

    /** The largest difference between two pixels beside each other in the middle row. */
    private static int largestStep(int[] pixels) {
        int largest = 0;
        int row = height / 2 * width;
        for (int at = row + 1; at < row + width; at++)
            largest = Math.max(largest, GpuTests.distance(pixels[at - 1], pixels[at]));
        return largest;
    }

    private static int colours(int[] pixels) {
        Set<Integer> colours = new HashSet<>();
        int row = height / 2 * width;
        for (int at = row; at < row + width; at++) colours.add(pixels[at]);
        return colours.size();
    }

    private static void solidTexture() {
        texture(new byte[GlTextures.SIDE * GlTextures.SIDE], new int[] {TEXEL});
    }

    private static void texture(byte[] texels, int[] colours) {
        int side = GlTextures.SIDE;
        ThreeDimensionalCanvas.textures[TEXTURE] = new IndexedSprite(side, side, 0, 0, side, side, texels, colours);
        ThreeDimensionalCanvas.anIntArrayArray1549[TEXTURE] = colours;
        backend.textureChanged(TEXTURE);
    }

    private static void rectangle(GpuTriangleStream stream, int left, int top, int wide, int high, int rgb) {
        stream.flat(top, top, top + high, left, left + wide, left, rgb, 0);
        stream.flat(top, top + high, top + high, left + wide, left + wide, left, rgb, 0);
    }

    /** A face straight in front of the camera, with one shade at its left and another at its right. */
    private static void textured(GpuTriangleStream stream, int left, int top, int wide, int high, int shadeLeft,
            int shadeRight) {
        int right = left + wide;
        int bottom = top + high;
        stream.texture(top, top, bottom, left, right, left, shadeLeft, shadeRight, shadeLeft, -100, 100, -100, -100, -100,
                100, 500, 500, 500, TEXTURE);
        stream.texture(top, bottom, bottom, right, right, left, shadeRight, shadeRight, shadeLeft, -100, 100, -100, -100,
                -100, 100, 500, 500, 500, TEXTURE);
    }

    private static void size(int width, int height) {
        GlBandingTest.width = width;
        GlBandingTest.height = height;
    }

    /** Starts from a picture full of rubbish, because every pixel has to be written. */
    private static int[] draw(GpuTriangleStream stream, int samples, boolean removeBanding) {
        int[] pixels = new int[width * height];
        Arrays.fill(pixels, 0x5a5a5a5a);
        backend.draw(stream, width, height, samples, removeBanding, width / 2, height / 2, 512, new GpuCamera(), pixels);
        return pixels;
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
