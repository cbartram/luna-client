import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.lang.reflect.Field;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import luna.ClientConfigurationFixture;

/**
 * Verifies the boundary between the client and the GPU renderer with a backend that only keeps what it is given: which
 * triangles go to it and which to the software fillers, failures in the middle of a pass, the use stamps and changes of
 * textures, and turning the renderer off. Needs no GPU.
 */
public final class GpuRendererTest {

    private static final int WIDTH = 321;
    private static final int HEIGHT = 241;
    private static final int SENTINEL = 0x5a5a5a;
    private static final int PICTURE = 0x123456;
    private static final int TEXTURES = 50;
    private static final int WATER = 17;
    private static final int LAVA = 24;

    private static final int[] pixels = new int[WIDTH * HEIGHT];

    public static void main(String[] args) throws Exception {
        try (ClientConfigurationFixture fixture = ClientConfigurationFixture.install()) {
            ParallelRasterizerTest.palette();
            textures();
            withoutBackend();
            drawnModel();
            nearPlane();
            texturedModel();
            wideTriangles();
            outsidePass();
            arguments();
            failureInModel();
            failureWhileDrawing();
            outOfMemory();
            useStamps();
            animation();
            textureChanges();
            notices();
            releasing();
            unloading();
        } finally {
            GpuRenderer.setBackend(null);
        }
        System.out.println("GpuRendererTest passed");
    }

    private static void withoutBackend() {
        GpuRenderer.setBackend(null);
        check(!GpuRenderer.available() && !GpuRenderer.begin(WIDTH, HEIGHT, 4, false, new GpuCamera())
                && GpuRenderer.samplesInUse() == 0 && GpuRenderer.takeNotice() == null
                && !GpuRenderer.status().isBlank(), "nothing runs without a backend");
        Model model = layers();
        int[] expected = software(model);
        check(covered(expected) > 1000, "the model is visible");
        GpuRenderer.begin(WIDTH, HEIGHT, 4, false, new GpuCamera());
        check(Arrays.equals(software(model), expected), "a refused pass leaves the software fillers on");
        GpuRenderer.textureChanged(3);
        GpuRenderer.paletteChanged();
        GpuRenderer.abort();
        GpuRenderer.release();
        GpuRenderer.shutdown();
        GpuRenderer.shutdown();
        refused("ending without a pass", IllegalStateException.class, () -> GpuRenderer.end(pixels));
    }

    /**
     * Five overlapping faces in all the untextured kinds. The recorded triangles, drawn by the software fillers, give
     * the picture of the model drawn in software, which needs every one of them, complete and in the right order.
     */
    private static void drawnModel() {
        Model model = layers();
        int[] expected = software(model);
        FakeBackend backend = connect();
        Picture picture = record(backend, () -> render(model, 0, 0, 1000));
        check(picture.triangles() == 5, "every face arrives: " + picture.triangles());
        int[] kinds = {GpuTriangleStream.FLAT, GpuTriangleStream.GOURAUD, GpuTriangleStream.FLAT,
                GpuTriangleStream.GOURAUD, GpuTriangleStream.FLAT};
        int[] transparencies = {0, 0, 128, 64, 0};
        for (int triangle = 0; triangle < kinds.length; triangle++)
            check(picture.kind(triangle) == kinds[triangle] && picture.transparency(triangle) == transparencies[triangle],
                    "triangle " + triangle + " arrives from the back to the front with its transparency");
        check(Arrays.equals(replay(picture), expected), "the recorded triangles give the software picture");
    }

    /** The first face has one vertex behind the near plane, which leaves two triangles, and the second has two. */
    private static void nearPlane() {
        int[][][] corners = {{{-700, 300, -700}, {40, 0, -40}, {100, -190, 100}},
                {{300, -700, 300}, {-40, 0, 40}, {-190, 100, -190}}};
        for (int face = 0; face < corners.length; face++) {
            Model model = model(1);
            face(model, 0, 0, corners[face][0], corners[face][1], corners[face][2], 5000, 5040, 5080, 0);
            model.calculateRadius();
            prepare();
            ThreeDimensionalCanvas.anInt1531 = 0;
            render(model, 700, 0, 200);
            int[] expected = pixels.clone();
            FakeBackend backend = connect();
            Picture picture = record(backend, () -> render(model, 700, 0, 200));
            check(picture.triangles() == 2 - face, "clipped face " + face + " arrives as " + picture.triangles());
            check(covered(expected) > 100, "clipped face " + face + " is visible: " + covered(expected));
            check(Arrays.equals(replay(picture), expected), "clipped face " + face + " gives the software picture");
        }
    }

    /** Texture face kinds 2 and 3 differ in their shades. The texture is placed by three points of the model. */
    private static void texturedModel() {
        Model model = textured(WATER, 49);
        FakeBackend backend = connect();
        Picture picture = record(backend, () -> render(model, 0, 0, 1000));
        GpuTriangleStream expected = new GpuTriangleStream();
        int[] x = Model.projectedX;
        int[] y = Model.projectedY;
        for (int face = 0; face < 2; face++) {
            int a = face * 3;
            int shadeB = face == 0 ? 70 : 50;
            int shadeC = face == 0 ? 90 : 50;
            expected.texture(y[a], y[a + 1], y[a + 2], x[a], x[a + 1], x[a + 2], 50, shadeB, shadeC,
                    Model.cameraX[a], Model.cameraX[a + 1], Model.cameraX[a + 2],
                    Model.cameraY[a], Model.cameraY[a + 1], Model.cameraY[a + 2],
                    Model.cameraZ[a], Model.cameraZ[a + 1], Model.cameraZ[a + 2], face == 0 ? WATER : 49);
        }
        check(Model.cameraZ[0] == 1100 && x[0] == WIDTH / 2 - 200 * 512 / 1100, "the model is in place");
        check(picture.vertices.equals(expected.vertices()) && picture.bases.equals(expected.bases()),
                "both textured faces arrive with their shades, texture and placement");
    }

    /** Software splits these because of its edge arithmetic, or drops them when they miss the picture. */
    private static void wideTriangles() {
        FakeBackend backend = connect();
        GpuTriangleStream expected = new GpuTriangleStream();
        expected.gouraud(0, 0, 240, -40_000, 300, 300, 100, 110, 120, 0);
        expected.flat(0, 10, 240, -40_000, 40_000, 300, 0xabcdef, 0);
        expected.texture(5, 0, 240, 300, 40_000, -300, 1, 2, 3, -64, 64, 0, -64, -64, 64, 512, 512, 512, 7);
        expected.flat(0, 10, 240, -40_000, -39_000, -38_000, 0xabcdef, 0);
        Picture picture = record(backend, () -> {
            ThreeDimensionalCanvas.anInt1531 = 0;
            ThreeDimensionalCanvas.projectionScale = 2 * ThreeDimensionalCanvas.CLASSIC_PROJECTION_SCALE;
            check(ThreeDimensionalCanvas.extendedRange(), "software would split wide triangles now");
            ThreeDimensionalCanvas.gouraudTriangle(0, 0, 240, -40_000, 300, 300, 100, 110, 120);
            ThreeDimensionalCanvas.flatTriangle(0, 10, 240, -40_000, 40_000, 300, 0xabcdef);
            ThreeDimensionalCanvas.textureTriangle(5, 0, 240, 300, 40_000, -300, 1, 2, 3, -64, 64, 0, -64, -64, 64,
                    512, 512, 512, 7);
            ThreeDimensionalCanvas.flatTriangle(0, 10, 240, -40_000, -39_000, -38_000, 0xabcdef);
        });
        check(picture.vertices.equals(expected.vertices()) && picture.bases.equals(expected.bases()),
                "wide triangles and triangles beside the picture arrive whole");
    }

    private static void outsidePass() {
        Model model = layers();
        int[] expected = software(model);
        FakeBackend backend = connect();
        check(Arrays.equals(software(model), expected), "a model before the first pass is drawn in software");
        record(backend, () -> render(model, 0, 0, 1000));
        check(Arrays.equals(software(model), expected), "a model after a pass is drawn in software");
        check(GpuRenderer.begin(WIDTH, HEIGHT, 0, false, new GpuCamera()), "a second pass starts");
        render(model, 0, 0, 1000);
        GpuRenderer.abort();
        check(Arrays.equals(software(model), expected), "a model after an aborted pass is drawn in software");
        refused("ending an aborted pass", IllegalStateException.class, () -> GpuRenderer.end(pixels));
        check(backend.pictures.size() == 1, "an aborted pass is not drawn");

        GpuRenderer.begin(WIDTH, HEIGHT, 0, false, new GpuCamera());
        render(model, 0, 0, 1000);
        Picture picture = record(backend, () -> ThreeDimensionalCanvas.flatTriangle(1, 2, 3, 4, 5, 6, 7));
        check(picture.triangles() == 1, "a pass that was never ended leaves nothing in the next one");
    }

    /** Size and samples are those of the start of the pass, the projection is that of its end. */
    private static void arguments() {
        FakeBackend backend = connect();
        prepare();
        int[] target = new int[40 * 30 + 1];
        check(GpuRenderer.begin(40, 30, 8, true, new GpuCamera()), "the pass starts");
        ThreeDimensionalCanvas.halfParentWidth = 21;
        ThreeDimensionalCanvas.halfParentHeight = 13;
        ThreeDimensionalCanvas.projectionScale = 700;
        GpuRenderer.end(target);
        Picture picture = backend.pictures.get(0);
        check(picture.width == 40 && picture.height == 30 && picture.samples == 8 && picture.removeBanding
                && picture.centreX == 21 && picture.centreY == 13 && picture.projectionScale == 700 && picture.triangles() == 0,
                "the backend gets the size, the samples, the banding and the projection of an empty pass");
        check(target[0] == PICTURE && target[1199] == PICTURE && target[1200] == 0, "the picture is in the target");
        check(GpuRenderer.samplesInUse() == 8, "the samples are the backend's");
        check(GpuRenderer.available() && GpuRenderer.status().contains("Fake 9000")
                && GpuRenderer.status().contains("3.3.0 fake"), "the status names the GPU: " + GpuRenderer.status());
    }

    /** {@code Model.render} hides exceptions, so the first model fails unnoticed until the end of the pass. */
    private static void failureInModel() {
        Model model = layers();
        int[] expected = software(model);
        FakeBackend backend = connect();
        for (boolean aborted : new boolean[] {false, true}) {
            prepare();
            GpuRenderer.begin(WIDTH, HEIGHT, 0, false, new GpuCamera());
            render(textured(WATER, TEXTURES), 0, 0, 1000);
            render(model, 0, 0, 1000);
            check(covered(pixels) == 0, "nothing is drawn in software after a failure in the pass");
            if (aborted) GpuRenderer.abort();
            else refused("a failed pass", ArrayIndexOutOfBoundsException.class, () -> GpuRenderer.end(pixels));
            check(backend.pictures.isEmpty(), "a failed pass is not drawn");
            check(Arrays.equals(software(model), expected), "the frame can be drawn again in software");
        }
        GpuRenderer.begin(WIDTH, HEIGHT, 0, false, new GpuCamera());
        render(textured(WATER, TEXTURES), 0, 0, 1000);
        check(record(backend, () -> render(model, 0, 0, 1000)).triangles() == 5,
                "a failed pass that was never ended does not spoil the next one");
    }

    private static void failureWhileDrawing() {
        Model model = layers();
        int[] expected = software(model);
        FakeBackend backend = connect();
        for (Throwable failure : new Throwable[] {new IllegalStateException("lost"), new OutOfMemoryError("lost"),
                new UnsatisfiedLinkError("lost")}) {
            backend.failure = failure;
            check(GpuRenderer.begin(WIDTH, HEIGHT, 0, false, new GpuCamera()), "the pass starts");
            Throwable thrown = null;
            try {
                GpuRenderer.end(pixels);
            } catch (RuntimeException | Error caught) {
                thrown = caught;
            }
            check(thrown == failure, "the backend's own failure reaches the caller: " + thrown);
            check(Arrays.equals(software(model), expected), "a failed draw ends the pass");
        }
    }

    /** Growing the buffer throws an {@link Error}, which {@code Model.render} lets through. */
    private static void outOfMemory() {
        if (Runtime.getRuntime().maxMemory() > 512L << 20) {
            System.out.println("GpuRendererTest skips running out of memory, which needs -Xmx512m");
            return;
        }
        FakeBackend backend = connect();
        GpuRenderer.begin(WIDTH, HEIGHT, 0, false, new GpuCamera());
        for (int triangle = 0; triangle < 5_000_000; triangle++)
            ThreeDimensionalCanvas.flatTriangle(1, 2, 3, 4, 5, 6, triangle);
        refused("a pass too large for the memory", OutOfMemoryError.class, () -> GpuRenderer.end(pixels));
        check(backend.pictures.isEmpty(), "an incomplete pass is not drawn");
        GpuRenderer.release();
        check(backend.closed == 1, "the backend is closed");
    }

    private static void useStamps() {
        Model model = textured(WATER, 49);
        Arrays.fill(ThreeDimensionalCanvas.anIntArray1546, 0);
        ThreeDimensionalCanvas.anInt1547 = 1000;
        software(model);
        int[] expected = ThreeDimensionalCanvas.anIntArray1546.clone();
        check(ThreeDimensionalCanvas.anInt1547 == 1002 && expected[WATER] == 1000 && expected[49] == 1001,
                "software stamps both textures in the order they are drawn");
        Arrays.fill(ThreeDimensionalCanvas.anIntArray1546, 0);
        ThreeDimensionalCanvas.anInt1547 = 1000;
        record(connect(), () -> render(model, 0, 0, 1000));
        check(ThreeDimensionalCanvas.anInt1547 == 1002 && Arrays.equals(ThreeDimensionalCanvas.anIntArray1546, expected),
                "the GPU path stamps them alike");
    }

    /** Runs the client's own animation, which scrolls water and lava only if this frame drew them. */
    private static void animation() throws Exception {
        client game = client();
        FakeBackend backend = connect();
        Model model = textured(WATER, 49);
        byte[] water = ThreeDimensionalCanvas.textures[WATER].pixels_1516.clone();
        byte[] lava = ThreeDimensionalCanvas.textures[LAVA].pixels_1516.clone();
        int frame = ThreeDimensionalCanvas.anInt1547;
        record(backend, () -> render(model, 0, 0, 1000));
        game.animateTexture_65(frame);
        byte[] scrolled = ThreeDimensionalCanvas.textures[WATER].pixels_1516;
        for (int index = 0; index < scrolled.length; index++)
            check(scrolled[index] == water[index - 128 * 2 & scrolled.length - 1], "water moves by two rows");
        check(!Arrays.equals(scrolled, water) && Arrays.equals(ThreeDimensionalCanvas.textures[LAVA].pixels_1516, lava),
                "only the texture that was drawn moves");
        check(backend.changes.equals(List.of("texture " + WATER)), "the backend hears of it: " + backend.changes);
        game.animateTexture_65(ThreeDimensionalCanvas.anInt1547);
        check(backend.changes.size() == 1, "a frame without water leaves it alone");
    }

    private static void textureChanges() {
        List<String> all = new ArrayList<>();
        for (int id = 0; id < TEXTURES; id++) all.add("texture " + id);
        FakeBackend backend = connect();

        ThreeDimensionalCanvas.pushTexture(5);
        check(backend.take().equals(List.of("texture 5")), "a texture that software never drew is reported");
        ThreeDimensionalCanvas.getTexels(5);
        check(backend.take().isEmpty(), "building texels is no change");
        ThreeDimensionalCanvas.pushTexture(5);
        check(backend.take().equals(List.of("texture 5")) && ThreeDimensionalCanvas.activeTexels[5] == null,
                "a texture with software texels is reported and still dropped");

        for (byte mode : new byte[] {0, 6}) {
            ThreeDimensionalCanvas.initColorTable(0.8, mode);
            List<String> changes = backend.take();
            check(changes.get(0).equals("palette " + FakeBackend.colours()), "the finished palette is reported");
            check(changes.subList(1, changes.size()).equals(mode == 6 ? all : List.of()),
                    "mode " + mode + " drops the textures as before: " + changes);
        }
        ParallelRasterizerTest.palette();

        ThreeDimensionalCanvas.unpackTextures(new TextureArchive());
        check(ThreeDimensionalCanvas.loadedTextures == 2 && backend.take().equals(all),
                "new textures are all reported, also those the archive does not have");
        textures();
    }

    private static void notices() {
        Model model = layers();
        int[] expected = software(model);
        FakeBackend backend = connect();
        GpuRenderer.begin(WIDTH, HEIGHT, 0, false, new GpuCamera());
        GpuRenderer.disable("The driver is gone.");
        check(Arrays.equals(software(model), expected), "disabling ends the pass");
        check(backend.closed == 1 && !GpuRenderer.available()
                        && !GpuRenderer.begin(WIDTH, HEIGHT, 0, false, new GpuCamera()),
                "a disabled renderer closes its backend and starts no pass");
        check(GpuRenderer.status().equals("The driver is gone."), "the status is the reason");
        GpuRenderer.disable("Another reason.");
        check(GpuRenderer.status().equals("The driver is gone."), "the first reason stays");
        String notice = GpuRenderer.takeNotice();
        check(notice != null && notice.contains("The driver is gone.") && GpuRenderer.takeNotice() == null,
                "the player is told once: " + notice);
        GpuRenderer.release();
        GpuRenderer.shutdown();
        check(backend.closed == 1 && !GpuRenderer.available(), "a disabled renderer stays disabled");

        connect();
        GpuRenderer.release();
        String released = GpuRenderer.status();
        connect();
        GpuRenderer.disable(null);
        notice = GpuRenderer.takeNotice();
        check(!GpuRenderer.available() && !GpuRenderer.status().equals(released) && !notice.contains("null"),
                "a failure without a message disables too: " + GpuRenderer.status() + " " + notice);
    }

    private static void releasing() {
        FakeBackend backend = connect();
        GpuRenderer.begin(WIDTH, HEIGHT, 0, false, new GpuCamera());
        GpuRenderer.release();
        GpuRenderer.release();
        check(backend.closed == 1 && GpuRenderer.takeNotice() == null, "releasing closes the backend once, silently");
        refused("ending a released pass", IllegalStateException.class, () -> GpuRenderer.end(pixels));
        ThreeDimensionalCanvas.pushTexture(5);
        check(backend.changes.isEmpty(), "a closed backend hears nothing");

        FakeBackend stubborn = connect();
        stubborn.closeFailure = new IllegalStateException("The OpenGL context belongs to another thread.");
        GpuRenderer.release();
        check(stubborn.closed == 1 && !GpuRenderer.available(), "a backend that does not close cleanly is let go");
    }

    /** Last, because it takes the fillers' tables away. */
    private static void unloading() {
        FakeBackend backend = connect();
        ThreeDimensionalCanvas.unload();
        ThreeDimensionalCanvas.unload();
        check(backend.closed == 1, "unloading closes the backend");
    }

    private static FakeBackend connect() {
        FakeBackend backend = new FakeBackend();
        GpuRenderer.setBackend(backend);
        check(GpuRenderer.available(), "a backend makes the renderer available");
        return backend;
    }

    /** Runs one pass and returns what reached the backend. The screen is only touched by the end of the pass. */
    private static Picture record(FakeBackend backend, Runnable pass) {
        int before = backend.pictures.size();
        prepare();
        check(GpuRenderer.begin(WIDTH, HEIGHT, 4, false, new GpuCamera()), "the pass starts");
        pass.run();
        check(covered(pixels) == 0, "the pass does not touch the screen");
        check(backend.pictures.size() == before, "the backend draws at the end of the pass");
        GpuRenderer.end(pixels);
        check(backend.pictures.size() == before + 1, "the backend draws once");
        check(Arrays.stream(pixels).allMatch(pixel -> pixel == PICTURE), "the screen has the backend's picture");
        return backend.pictures.get(before);
    }

    private static int[] software(Model model) {
        prepare();
        render(model, 0, 0, 1000);
        return pixels.clone();
    }

    private static void prepare() {
        Arrays.fill(pixels, SENTINEL);
        Drawable.putPixels(WIDTH, HEIGHT, pixels);
        ThreeDimensionalCanvas.init3D(WIDTH, HEIGHT);
        ThreeDimensionalCanvas.projectionScale = ThreeDimensionalCanvas.CLASSIC_PROJECTION_SCALE;
    }

    private static void render(Model model, int x, int y, int z) {
        model.render(0, 0, 65536, 0, 65536, x, y, z, 0);
    }

    private static long covered(int[] picture) {
        return Arrays.stream(picture).filter(pixel -> pixel != SENTINEL).count();
    }

    /** Draws recorded triangles without a texture with the software fillers, over the sentinel colour. */
    private static int[] replay(Picture picture) {
        prepare();
        for (int triangle = 0; triangle < picture.triangles(); triangle++) {
            int[] x = new int[3];
            int[] y = new int[3];
            int[] value = new int[3];
            int first = triangle * 3 * GpuTriangleStream.VERTEX_BYTES;
            for (int corner = 0; corner < 3; corner++) {
                int at = first + corner * GpuTriangleStream.VERTEX_BYTES;
                x[corner] = (int) picture.vertices.getFloat(at + GpuTriangleStream.POSITION_OFFSET);
                y[corner] = (int) picture.vertices.getFloat(at + GpuTriangleStream.POSITION_OFFSET + 4);
                value[corner] = (int) picture.vertices.getFloat(at + GpuTriangleStream.VALUE_OFFSET);
            }
            ThreeDimensionalCanvas.hClip = Arrays.stream(x).anyMatch(corner -> corner < 0 || corner > Drawable.lastPixelX);
            ThreeDimensionalCanvas.anInt1531 = picture.transparency(triangle);
            if (picture.kind(triangle) == GpuTriangleStream.GOURAUD)
                ThreeDimensionalCanvas.gouraudTriangle(y[0], y[1], y[2], x[0], x[1], x[2], value[0], value[1], value[2]);
            else
                ThreeDimensionalCanvas.flatTriangle(y[0], y[1], y[2], x[0], x[1], x[2],
                        picture.vertices.getInt(first + GpuTriangleStream.DATA_OFFSET));
        }
        return pixels.clone();
    }

    /** Faces one behind the other, each covering part of those behind it. */
    static Model layers() {
        Model model = model(5);
        int[] types = {1, 0, 1, 0, 1};
        int[] transparencies = {0, 0, 128, 64, 0};
        for (int face = 0; face < types.length; face++) {
            int shift = face * 30 - 60;
            int colour = 5000 + 300 * face;
            face(model, face, types[face], new int[] {-200 + shift, shift, 200 + shift},
                    new int[] {-200 + shift, 200 + shift, -200 + shift}, filled(160 - 80 * face),
                    colour, colour + 40, colour + 80, transparencies[face]);
        }
        model.calculateRadius();
        return model;
    }

    /** Two faces, the first behind the second. */
    static Model textured(int first, int second) {
        Model model = model(2);
        face(model, 0, 2, new int[] {-200, 0, 200}, new int[] {-200, 200, -200}, filled(100), 50, 70, 90, 0);
        face(model, 1, 3 | 1 << 2, new int[] {-100, 0, 100}, new int[] {-100, 100, -100}, new int[] {-100, -90, -80},
                50, 70, 90, 0);
        model.colors = new int[] {first, second};
        model.textureVertexCount = 2;
        model.textureVertexIndicesA = new int[] {0, 3};
        model.textureVertexIndicesB = new int[] {1, 4};
        model.textureVertexIndicesC = new int[] {2, 5};
        model.calculateRadius();
        return model;
    }

    private static Model model(int faces) {
        Model model = new Model(-1);
        model.verticesCount = faces * 3;
        model.verticesX = new int[faces * 3];
        model.verticesY = new int[faces * 3];
        model.verticesZ = new int[faces * 3];
        model.faceCount = faces;
        model.faceIndicesX = new int[faces];
        model.faceIndicesY = new int[faces];
        model.faceIndicesZ = new int[faces];
        model.faceRenderTypes = new int[faces];
        model.faceColorsA = new int[faces];
        model.faceColorsB = new int[faces];
        model.faceColorsC = new int[faces];
        model.faceTransparency = new int[faces];
        return model;
    }

    private static void face(Model model, int face, int type, int[] x, int[] y, int[] z, int colourA, int colourB,
            int colourC, int transparency) {
        int at = face * 3;
        System.arraycopy(x, 0, model.verticesX, at, 3);
        System.arraycopy(y, 0, model.verticesY, at, 3);
        System.arraycopy(z, 0, model.verticesZ, at, 3);
        model.faceIndicesX[face] = at;
        model.faceIndicesY[face] = at + 1;
        model.faceIndicesZ[face] = at + 2;
        model.faceRenderTypes[face] = type;
        model.faceColorsA[face] = colourA;
        model.faceColorsB[face] = colourB;
        model.faceColorsC[face] = colourC;
        model.faceTransparency[face] = transparency;
    }

    private static int[] filled(int value) {
        return new int[] {value, value, value};
    }

    /** Textures whose rows differ, so moving one by a row is seen. */
    static void textures() {
        ThreeDimensionalCanvas.lowMemory = false;
        ThreeDimensionalCanvas.loadedTextures = TEXTURES;
        for (int id = 0; id < TEXTURES; id++) {
            byte[] indices = new byte[128 * 128];
            for (int index = 0; index < indices.length; index++) indices[index] = (byte) (1 + (index / 128 + id) % 100);
            int[] palette = new int[101];
            for (int colour = 1; colour < palette.length; colour++) palette[colour] = colour * 0x20202;
            ThreeDimensionalCanvas.textures[id] = new IndexedSprite(128, 128, 0, 0, 128, 128, indices, palette);
            ThreeDimensionalCanvas.anIntArrayArray1549[id] = palette.clone();
        }
        ThreeDimensionalCanvas.clearTexels();
        ThreeDimensionalCanvas.initTextureBufferPool(20);
    }

    /** A client that was never constructed, since a headless fixture cannot, with only what the animation reads. */
    static client client() throws Exception {
        Field unsafe = sun.misc.Unsafe.class.getDeclaredField("theUnsafe");
        unsafe.setAccessible(true);
        client game = (client) ((sun.misc.Unsafe) unsafe.get(null)).allocateInstance(client.class);
        client.lowMemory = false;
        game.anInt951 = 1;
        game.anIntArray1290 = new int[] {WATER, LAVA};
        game.aByteArray1245 = new byte[128 * 128];
        return game;
    }

    private static void refused(String what, Class<? extends Throwable> type, Runnable call) {
        Throwable thrown = null;
        try {
            call.run();
        } catch (RuntimeException | Error caught) {
            thrown = caught;
        }
        check(thrown != null && thrown.getClass() == type, what + " gives " + thrown);
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    /** What one draw of the backend was given. The buffers are copies, because the stream is reused. */
    private record Picture(ByteBuffer vertices, FloatBuffer bases, int width, int height, int samples,
            boolean removeBanding, int centreX, int centreY, int projectionScale) {

        int triangles() {
            return vertices.limit() / 3 / GpuTriangleStream.VERTEX_BYTES;
        }

        int kind(int triangle) {
            return face(triangle) & GpuTriangleStream.KIND_MASK;
        }

        int transparency(int triangle) {
            return face(triangle) >> GpuTriangleStream.TRANSPARENCY_SHIFT & GpuTriangleStream.TRANSPARENCY_MASK;
        }

        private int face(int triangle) {
            return vertices.getInt(triangle * 3 * GpuTriangleStream.VERTEX_BYTES + GpuTriangleStream.FACE_OFFSET);
        }
    }

    private static final class FakeBackend implements GpuBackend {

        private final List<Picture> pictures = new ArrayList<>();
        private List<String> changes = new ArrayList<>();
        private Throwable failure;
        private RuntimeException closeFailure;
        private int closed;
        private int samples;

        @Override
        public String vendor() {
            return "Fake";
        }

        @Override
        public String renderer() {
            return "Fake 9000";
        }

        @Override
        public String version() {
            return "3.3.0 fake";
        }

        @Override
        public int maxSamples() {
            return 16;
        }

        @Override
        public int samplesInUse() {
            return samples;
        }

        @Override
        public void draw(GpuTriangleStream stream, int width, int height, int samples, boolean removeBanding,
                int centreX, int centreY, int projectionScale, GpuCamera camera, int[] target) {
            check(closed == 0, "a closed backend is not drawn with");
            if (failure instanceof Error error) throw error;
            if (failure != null) throw (RuntimeException) failure;
            ByteBuffer vertices = stream.vertices();
            FloatBuffer bases = stream.bases();
            pictures.add(new Picture(ByteBuffer.allocate(vertices.remaining()).put(vertices).flip()
                    .order(ByteOrder.nativeOrder()), FloatBuffer.allocate(bases.remaining()).put(bases).flip(), width,
                    height, samples, removeBanding, centreX, centreY, projectionScale));
            this.samples = samples;
            Arrays.fill(target, 0, width * height, PICTURE);
        }

        @Override
        public void setFarRing(FarRing ring) {
        }

        @Override
        public void textureChanged(int id) {
            changes.add("texture " + id);
        }

        @Override
        public void paletteChanged() {
            changes.add("palette " + colours());
        }

        @Override
        public void close() {
            closed++;
            if (closeFailure != null) throw closeFailure;
        }

        private List<String> take() {
            List<String> taken = changes;
            changes = new ArrayList<>();
            return taken;
        }

        /** Identifies the colour tables, so a report that comes before they are finished is seen. */
        private static int colours() {
            return 31 * Arrays.hashCode(ThreeDimensionalCanvas.anIntArray1548)
                    + Arrays.deepHashCode(ThreeDimensionalCanvas.anIntArrayArray1549);
        }
    }

    /** Has the textures 0 and 3, 128 pixels wide and high, and no others. */
    private static final class TextureArchive extends Archive {

        private final byte[] index;

        private TextureArchive() {
            super(new byte[8]);
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            try (DataOutputStream output = new DataOutputStream(bytes)) {
                output.writeShort(128);
                output.writeShort(128);
                output.writeByte(2);
                output.write(new byte[] {10, 20, 30, 0, 0});
                output.writeShort(128);
                output.writeShort(128);
                output.writeByte(0);
            } catch (IOException impossible) {
                throw new AssertionError(impossible);
            }
            index = bytes.toByteArray();
        }

        @Override
        public byte[] get(String name) {
            if (name.equals("index.dat")) return index;
            return name.equals("0.dat") || name.equals("3.dat") ? new byte[2 + 128 * 128] : null;
        }
    }
}
