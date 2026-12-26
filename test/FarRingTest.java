import java.io.PrintStream;
import java.lang.reflect.Field;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.Consumer;

import luna.ClientConfigurationFixture;

/**
 * Checks the world around the scene as data: every byte of its vertices, the table of its chunks and what a builder
 * refuses. Then that {@link GpuRenderer} gives it to every backend, also to one that is opened later, with the camera of
 * the frame.
 */
public final class FarRingTest {

    public static void main(String[] args) throws Exception {
        layout();
        chunks();
        manyTriangles();
        generations();
        refusals();
        drops();
        try (ClientConfigurationFixture fixture = ClientConfigurationFixture.install()) {
            handoff();
            failure();
            camera();
        } finally {
            GpuRenderer.setBackend(null);
        }
        System.out.println("FarRingTest passed");
    }

    /** The offsets and bits are written out here, so that a change of the format needs a change of this check. */
    private static void layout() {
        FarRing ring = new FarRing.Builder().chunk(400, 401)
                .terrain(1, 2)
                .gouraud(0, 0).vertex(409_600, -240, 410_625, 65_535).vertex(409_728, -248, 410_625, 7)
                .vertex(409_600, -256, 410_753, 0)
                .texture(24, 0).vertex(1, 2, 3, 127, 0, 128).vertex(4, 5, 6, 64, 128, 0.25f).vertex(7, 8, 9, 0, 63.5f, -1)
                .scenery(3, 1, 3200, 3208, 3202, 3209)
                .flat(0xfedcba, 0, 11).vertex(10, 11, 12).vertex(13, 14, 15).vertex(16, 17, 18)
                .flat(0x123456, 256, 5).vertex(19, 20, 21).vertex(22, 23, 24).vertex(25, 26, 27)
                .gouraud(1, 15).vertex(28, 29, 30, 31).vertex(32, 33, 34, 35).vertex(36, 37, 38, 39)
                .build();
        ByteBuffer vertices = ring.vertices();
        check(ring.triangles() == 5 && vertices.position() == 0 && vertices.limit() == 5 * 3 * 40,
                "five triangles of three vertices of 40 bytes: " + vertices);
        check(vertices.isDirect() && vertices.order() == ByteOrder.nativeOrder() && vertices.isReadOnly(),
                "a direct buffer in native order that nobody writes");
        int terrain = 1 << 12 | 2 << 14;
        int scenery = 1 << 11 | 3 << 12 | 1 << 14;
        vertex(vertices, 0, 409_600, -240, 410_625, 65_535, 0, terrain, 0, 0, 0, 0, 0, 0);
        vertex(vertices, 1, 409_728, -248, 410_625, 7, 0, terrain, 0, 0, 0, 0, 0, 0);
        vertex(vertices, 2, 409_600, -256, 410_753, 0, 0, terrain, 0, 0, 0, 0, 0, 0);
        vertex(vertices, 3, 1, 2, 3, 127, 24, terrain | 2, 0, 128, 0, 0, 0, 0);
        vertex(vertices, 4, 4, 5, 6, 64, 24, terrain | 2, 128, 0.25f, 0, 0, 0, 0);
        vertex(vertices, 5, 7, 8, 9, 0, 24, terrain | 2, 63.5f, -1, 0, 0, 0, 0);
        vertex(vertices, 6, 10, 11, 12, 0, 0xfedcba, scenery | 1 | 11 << 16, 0, 0, 3200, 3208, 3202, 3209);
        vertex(vertices, 8, 16, 17, 18, 0, 0xfedcba, scenery | 1 | 11 << 16, 0, 0, 3200, 3208, 3202, 3209);
        vertex(vertices, 9, 19, 20, 21, 0, 0x123456, scenery | 1 | 256 << 2 | 5 << 16, 0, 0, 3200, 3208, 3202, 3209);
        vertex(vertices, 12, 28, 29, 30, 31, 0, scenery | 1 << 2 | 15 << 16, 0, 0, 3200, 3208, 3202, 3209);
        vertex(vertices, 14, 36, 37, 38, 39, 0, scenery | 1 << 2 | 15 << 16, 0, 0, 3200, 3208, 3202, 3209);
        vertices.position(80);
        check(ring.vertices().position() == 0, "every reader has a position of its own");
        decorations();
    }

    /** The way a decoration looks, which ends with the next object. */
    private static void decorations() {
        FarRing.Builder builder = new FarRing.Builder().chunk(1, 1);
        int[][] ways = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}, {1, 1}, {-1, 1}, {1, -1}, {-1, -1}};
        int[] bits = {1, 3, 1 << 2, 3 << 2, 1 | 1 << 2, 3 | 1 << 2, 1 | 3 << 2, 3 | 3 << 2};
        for (int[] way : ways) triangle(triangle(builder.scenery(3, 1, 1, 1, 1, 1)).decoration(1, 1, 127)
                .decoration(way[0], way[1], 13 * (way[0] + 5 + 3 * way[1])));
        triangle(builder.scenery(3, 1, 1, 1, 1, 1));
        ByteBuffer vertices = builder.build().vertices();
        int plain = 1 << 11 | 3 << 12 | 1 << 14 | 1;
        for (int way = 0; way < ways.length; way++) {
            check(vertices.getInt(2 * way * 120 + 20) == plain, "an object is no decoration before it is made one");
            for (int corner = 0; corner < 3; corner++)
                check(vertices.getInt((2 * way + 1) * 120 + corner * 40 + 20) == (plain | bits[way] << 20
                                | 13 * (ways[way][0] + 5 + 3 * ways[way][1]) << 24),
                        "a decoration that looks to " + Arrays.toString(ways[way]));
        }
        check(vertices.getInt(2 * ways.length * 120 + 20) == plain, "the next object is no decoration");
    }

    private static void vertex(ByteBuffer vertices, int number, int x, int height, int y, float value, int data, int face,
            float u, float v, int... footprint) {
        int at = number * 40;
        check(vertices.getInt(at) == x && vertices.getInt(at + 4) == height && vertices.getInt(at + 8) == y,
                "the position of vertex " + number);
        check(vertices.getFloat(at + 12) == value && vertices.getInt(at + 16) == data, "the value and data of " + number);
        check(vertices.getInt(at + 20) == face, "the face of vertex " + number + ": "
                + Integer.toBinaryString(vertices.getInt(at + 20)) + " instead of " + Integer.toBinaryString(face));
        check(vertices.getFloat(at + 24) == u && vertices.getFloat(at + 28) == v, "the texel of vertex " + number);
        for (int index = 0; index < 4; index++)
            check(vertices.getShort(at + 32 + 2 * index) == footprint[index], "the footprint of vertex " + number);
    }

    /** Opaque and transparent faces come mixed, and one chunk has none at all. */
    private static void chunks() {
        FarRing.Builder builder = new FarRing.Builder();
        builder.chunk(10, 20).terrain(0, 0);
        faces(builder, 1, 0, -100, -1);
        faces(builder, 2, 80, -500, -1);
        faces(builder, 3, 0, 40, 5);
        builder.chunk(11, 20).terrain(0, 0);
        builder.chunk(11, 21).terrain(0, 0);
        faces(builder, 4, 200, 7, -1);
        builder.chunk(10, 21).terrain(0, 0);
        faces(builder, 5, 0, -3, 0);
        faces(builder, 6, 0, -2, 49);
        faces(builder, 7, 9, -1, -1);
        FarRing ring = builder.build();
        check(ring.chunks().equals(List.of(
                new FarRing.Chunk(10, 20, 0, 4, 15, 2, 0, 1, 0, 1, -502, 40, 1 << 5),
                new FarRing.Chunk(11, 21, 4, 0, 17, 4, 0, 1, 0, 1, 5, 7, 0),
                new FarRing.Chunk(10, 21, 4, 11, 21, 7, 0, 1, 0, 1, -5, -1, 1L << 49 | 1))), "the table: " + ring.chunks());
        check(ring.triangles() == 28, "28 triangles: " + ring.triangles());

        // every triangle belongs to exactly one chunk, and lies in the part it is listed in
        int[] listed = new int[ring.triangles()];
        for (FarRing.Chunk chunk : ring.chunks()) {
            for (int index = 0; index < chunk.opaqueCount(); index++) {
                check(transparency(ring, chunk.firstOpaque() + index) == 0, "opaque triangles are opaque");
                listed[chunk.firstOpaque() + index]++;
            }
            for (int index = 0; index < chunk.transparentCount(); index++) {
                check(transparency(ring, chunk.firstTransparent() + index) > 0, "transparent triangles are transparent");
                listed[chunk.firstTransparent() + index]++;
            }
        }
        check(Arrays.stream(listed).allMatch(times -> times == 1), "each triangle is listed once: " + Arrays.toString(listed));
        boolean refused = false;
        try {
            ring.chunks().remove(0);
        } catch (UnsupportedOperationException expected) {
            refused = true;
        }
        check(refused, "the table cannot be changed");
        // the extent is that of the vertices, wherever the chunk is, and starts over with the next chunk
        FarRing far = new FarRing.Builder().chunk(1, 1).scenery(0, 0, 8, 8, 8, 8)
                .flat(1, 0, 0).vertex(900, 10, 1300).vertex(2500, -20, 1200).vertex(1000, 5, -70)
                .flat(1, 9, 0).vertex(-800, 0, 1000).vertex(1100, 700, 1000).vertex(1000, 0, 4000)
                .chunk(2, 1).terrain(0, 0).flat(1, 0, 0).vertex(2049, 3, 1026).vertex(2048, 1, 1025).vertex(2050, 2, 1024)
                .build();
        check(far.chunks().equals(List.of(new FarRing.Chunk(1, 1, 0, 1, 2, 1, -800, 2500, -70, 4000, -20, 700, 0),
                new FarRing.Chunk(2, 1, 1, 1, 3, 0, 2048, 2050, 1024, 1026, 1, 3, 0))), "the extents: " + far.chunks());
        check(new FarRing.Builder().build().triangles() == 0 && new FarRing.Builder().chunk(1, 1).build().chunks().isEmpty(),
                "a ring can be empty");
    }

    /** Adds faces whose vertices are at the given height and one and two above it. */
    private static void faces(FarRing.Builder builder, int count, int transparency, int height, int texture) {
        for (int face = 0; face < count; face++) {
            if (texture < 0) builder.gouraud(transparency, 0);
            else builder.texture(texture, 0);
            builder.vertex(0, height, 0, 1).vertex(1, height - 1, 0, 2).vertex(0, height - 2, 1, 3);
        }
    }

    private static int transparency(FarRing ring, int triangle) {
        return ring.vertices().getInt(triangle * 120 + 20) >> 2 & 0x1ff;
    }

    /** More than a builder keeps in one piece, with both parts growing at once. */
    private static void manyTriangles() {
        FarRing.Builder builder = new FarRing.Builder();
        int count = 50_000;
        for (int triangle = 0; triangle < count; triangle++) {
            if (triangle % 1000 == 0) builder.chunk(triangle / 1000, 0).terrain(0, 0);
            builder.flat(triangle, triangle % 2, 0).vertex(triangle, 0, 0).vertex(triangle, 0, 1).vertex(triangle, 0, 2);
        }
        FarRing ring = builder.build();
        check(ring.triangles() == count && ring.chunks().size() == 50, "all triangles arrive: " + ring.triangles());
        ByteBuffer vertices = ring.vertices();
        for (int index = 0; index < count; index++) {
            int triangle = index < count / 2 ? 2 * index : 2 * (index - count / 2) + 1;
            for (int corner = 0; corner < 3; corner++) {
                int at = (3 * index + corner) * 40;
                check(vertices.getInt(at) == triangle && vertices.getInt(at + 8) == corner
                        && vertices.getInt(at + 16) == triangle, "triangle " + triangle + " is at " + index);
            }
        }
        FarRing.Chunk last = ring.chunks().get(49);
        check(last.firstOpaque() == 24_500 && last.opaqueCount() == 500 && last.firstTransparent() == 49_500
                && last.transparentCount() == 500, "the last chunk: " + last);
    }

    private static void generations() {
        FarRing.Builder early = new FarRing.Builder();
        FarRing first = new FarRing.Builder().build();
        FarRing second = new FarRing.Builder().build();
        FarRing third = early.build();
        check(first.generation() < second.generation() && second.generation() < third.generation(),
                "every ring built has a higher number");
        check(first.generation() > 0, "0 is free for a backend without a ring");
    }

    /** The drops of an object take the highest bit, and one more on a waterfall, and end with the object. */
    private static void drops() {
        FarRing.Builder builder = new FarRing.Builder().chunk(1, 1);
        triangle(builder.scenery(3, 2, 9, 9, 9, 9).drops(false));
        triangle(builder.scenery(3, 2, 9, 9, 9, 9).drops(true));
        triangle(builder.scenery(3, 2, 9, 9, 9, 9));
        triangle(builder.terrain(3, 2));
        ByteBuffer vertices = builder.build().vertices();
        int[] faces = new int[4];
        for (int triangle = 0; triangle < 4; triangle++)
            faces[triangle] = vertices.getInt(3 * triangle * FarRing.VERTEX_BYTES + FarRing.FACE_OFFSET);
        check(faces[0] == (faces[2] | 1 << 31) && faces[1] == (faces[2] | 1 << 31 | 1 << 20) && faces[2] > 0
                && faces[3] > 0, "the bits of drops: " + Arrays.toString(faces));
    }

    private static void refusals() {
        refused("a tile without a chunk", builder -> builder.terrain(0, 0));
        refused("a face without a chunk", builder -> builder.flat(1, 0, 0));
        refused("a face without a tile", builder -> builder.chunk(1, 1).flat(1, 0, 0));
        refused("a face without a tile in the next chunk",
                builder -> triangle(builder.chunk(1, 1).terrain(0, 0)).chunk(1, 2).flat(1, 0, 0));
        refused("a decoration without an object", builder -> builder.chunk(1, 1).decoration(1, 0, 0));
        refused("a decoration that comes too far",
                builder -> builder.chunk(1, 1).scenery(0, 0, 1, 1, 1, 1).decoration(1, 0, 128));
        refused("a decoration that looks too far",
                builder -> builder.chunk(1, 1).scenery(0, 0, 1, 1, 1, 1).decoration(2, 0, 5));
        refused("a decoration that looks too far to the south",
                builder -> builder.chunk(1, 1).scenery(0, 0, 1, 1, 1, 1).decoration(0, -2, 5));
        refused("a decoration that goes back",
                builder -> builder.chunk(1, 1).scenery(0, 0, 1, 1, 1, 1).decoration(1, 0, -1));
        refused("drops without an object", builder -> builder.chunk(1, 1).drops(false));
        refused("ground with drops of its own", builder -> builder.chunk(1, 1).terrain(0, 0).drops(true));
        refused("ground that hangs on a wall", builder -> builder.chunk(1, 1).terrain(0, 0).decoration(1, 0, 0));
        refused("two vertices and a decoration",
                builder -> builder.chunk(1, 1).scenery(0, 0, 1, 1, 1, 1).flat(1, 0, 0).vertex(0, 0, 0).vertex(1, 0, 0)
                        .decoration(1, 0, 0));
        refused("a vertex without a face", builder -> builder.chunk(1, 1).terrain(0, 0).vertex(1, 2, 3));
        refused("a fourth vertex", builder -> triangle(builder.chunk(1, 1).terrain(0, 0)).vertex(1, 2, 3));
        refused("two vertices and the next face", builder -> unfinished(builder).flat(1, 0, 0));
        refused("two vertices and the next tile", builder -> unfinished(builder).terrain(0, 0));
        refused("two vertices and the next chunk", builder -> unfinished(builder).chunk(1, 2));
        refused("two vertices and the end", builder -> unfinished(builder).build());
        refused("a chunk twice", builder -> triangle(builder.chunk(1, 1).terrain(0, 0)).chunk(2, 1).chunk(1, 1));
        refused("a second ring", builder -> built(builder).build());
        refused("a chunk after the ring", builder -> built(builder).chunk(5, 5));
        refused("a tile after the ring", builder -> built(builder).terrain(0, 0));
        refused("a face after the ring", builder -> built(builder).flat(1, 0, 0));
        refused("a texture without a bit", builder -> builder.chunk(1, 1).terrain(0, 0).texture(64, 0));
        refused("a texture below 0", builder -> builder.chunk(1, 1).terrain(0, 0).texture(-1, 0));
        refused("a transparency above 256", builder -> builder.chunk(1, 1).terrain(0, 0).gouraud(257, 0));
        refused("a transparency below 0", builder -> builder.chunk(1, 1).terrain(0, 0).flat(1, -1, 0));
    }

    private static FarRing.Builder triangle(FarRing.Builder builder) {
        return builder.flat(1, 0, 0).vertex(0, 0, 0).vertex(1, 0, 0).vertex(0, 0, 1);
    }

    private static FarRing.Builder built(FarRing.Builder builder) {
        check(triangle(builder.chunk(1, 1).terrain(0, 0)).build().triangles() == 1, "the ring is built");
        return builder;
    }

    private static FarRing.Builder unfinished(FarRing.Builder builder) {
        return builder.chunk(1, 1).terrain(0, 0).flat(1, 0, 0).vertex(0, 0, 0).vertex(1, 0, 0);
    }

    private static void refused(String what, Consumer<FarRing.Builder> calls) {
        try {
            calls.accept(new FarRing.Builder());
        } catch (IllegalStateException | IllegalArgumentException expected) {
            return;
        }
        throw new AssertionError(what + " was accepted");
    }

    /** The client builds a ring before there is a backend, and backends come and go while it stays. */
    private static void handoff() {
        List<FakeBackend> opened = new ArrayList<>();
        GpuRenderer.setOpener(() -> {
            opened.add(new FakeBackend());
            return opened.get(opened.size() - 1);
        });
        FarRing first = new FarRing.Builder().build();
        GpuRenderer.setFarRing(first);
        check(opened.isEmpty(), "a ring opens nothing");
        check(frame() && opened.size() == 1 && opened.get(0).rings.equals(List.of(first)),
                "the backend has the ring before its first picture");
        check(opened.get(0).drawnWith == first, "and draws with it");
        frame();
        check(opened.get(0).rings.size() == 1, "it is not given again for each picture");
        FarRing second = new FarRing.Builder().build();
        GpuRenderer.setFarRing(second);
        check(opened.get(0).rings.equals(List.of(first, second)), "an open backend gets the next ring at once");

        GpuRenderer.prepareFrame(false);
        check(opened.get(0).closed && frame() && opened.size() == 2 && opened.get(1).rings.equals(List.of(second)),
                "a backend that is opened after a close gets the ring too");
        GpuRenderer.setFarRing(null);
        frame();
        check(opened.get(1).rings.size() == 2 && opened.get(1).drawnWith == null, "null takes the ring away");
        GpuRenderer.release();
        frame();
        check(opened.size() == 3 && opened.get(2).rings.isEmpty(), "and the next backend gets none");
        GpuRenderer.setFarRing(first);
        GpuRenderer.shutdown();
        frame();
        check(opened.size() == 4 && opened.get(3).rings.isEmpty(), "closing the client forgets the ring");
    }

    /** A backend that fails on the ring is a failure like any other, and the software draws from then on. */
    private static void failure() throws ReflectiveOperationException {
        FakeBackend backend = new FakeBackend();
        backend.refuses = true;
        GpuRenderer.setOpener(() -> backend);
        GpuRenderer.setFarRing(new FarRing.Builder().build());
        PrintStream console = System.err;
        System.setErr(new PrintStream(PrintStream.nullOutputStream()));
        try {
            check(!frame() && backend.closed && !GpuRenderer.available(), "the renderer is off");
        } finally {
            System.setErr(console);
        }
        // nothing draws again in this session, so a ring would only take up memory
        Field kept = GpuRenderer.class.getDeclaredField("farRing");
        kept.setAccessible(true);
        check(kept.get(null) == null, "the ring is let go");
        GpuRenderer.setFarRing(new FarRing.Builder().build());
        check(kept.get(null) == null && backend.rings.isEmpty(), "and so is a later one");
    }

    private static void camera() {
        FakeBackend backend = new FakeBackend();
        GpuRenderer.setOpener(() -> backend);
        GpuCamera camera = new GpuCamera();
        camera.ringDistance = 100;
        camera.fogDepth = 12;
        camera.skyColour = 0x87b4dc;
        camera.set(1, 2, 3, 4, 5, 6, 7, 8);
        check(camera.x == 1 && camera.height == 2 && camera.y == 3 && camera.yaw == 4 && camera.pitch == 5
                && camera.renderPlane == 6 && camera.baseX == 7 && camera.baseY == 8, "the camera keeps its values apart");
        check(camera.ringDistance == 100 && camera.fogDepth == 12 && camera.skyColour == 0x87b4dc,
                "moving the camera leaves the ring, the fog and the sky alone");
        check(GpuRenderer.render(new int[12], 4, 3, 0, false, camera, () -> { }) && backend.camera == camera,
                "the backend draws with the camera of the frame");
    }

    private static boolean frame() {
        return GpuRenderer.render(new int[12], 4, 3, 0, false, new GpuCamera(), () -> { });
    }

    private static final class FakeBackend implements GpuBackend {

        private final List<FarRing> rings = new ArrayList<>();
        private FarRing drawnWith;
        private GpuCamera camera;
        private boolean refuses;
        private boolean closed;

        @Override
        public String vendor() {
            return "NVIDIA Corporation";
        }

        @Override
        public String renderer() {
            return "Fake";
        }

        @Override
        public String version() {
            return "3.3.0";
        }

        @Override
        public int maxSamples() {
            return 0;
        }

        @Override
        public int samplesInUse() {
            return 0;
        }

        @Override
        public void draw(GpuTriangleStream stream, int width, int height, int samples, boolean removeBanding,
                int centreX, int centreY, int projectionScale, GpuCamera camera, int[] target) {
            check(!closed, "a closed backend is not drawn with");
            drawnWith = rings.isEmpty() ? null : rings.get(rings.size() - 1);
            this.camera = camera;
        }

        @Override
        public void setFarRing(FarRing ring) {
            check(!closed, "a closed backend gets no ring");
            if (refuses) throw new IllegalStateException("No memory for the ring.");
            rings.add(ring);
        }

        @Override
        public void textureChanged(int id) {
        }

        @Override
        public void paletteChanged() {
        }

        @Override
        public void close() {
            closed = true;
        }
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
