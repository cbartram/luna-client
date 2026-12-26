import java.lang.management.BufferPoolMXBean;
import java.lang.management.ManagementFactory;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;

/**
 * Verifies the bytes {@link GpuTriangleStream} records for each kind of triangle, their order, growing, reuse without
 * allocating, and the texture bases. The offsets and bits are written out here, because OpenGL code relies on them.
 */
public final class GpuTriangleStreamTest {

    private static final int STRIDE = 20;
    private static final int GOURAUD = 0;
    private static final int FLAT = 1;
    private static final int TEXTURE = 2;
    private static final int WATER = 3;

    public static void main(String[] args) {
        int previousTransparency = ThreeDimensionalCanvas.anInt1531;
        try {
            constants();
            gouraud();
            flat();
            texture();
            mixedOrder();
            extremes();
            handComputedBasis();
            largeBasis();
            basisPlacesTexture();
            water();
            growth();
            views();
            reuse();
            outOfMemory();
        } finally {
            ThreeDimensionalCanvas.anInt1531 = previousTransparency;
        }
        System.out.println("GpuTriangleStreamTest passed");
    }

    private static void constants() {
        check(GpuTriangleStream.VERTEX_BYTES == STRIDE && GpuTriangleStream.POSITION_OFFSET == 0
                        && GpuTriangleStream.VALUE_OFFSET == 8 && GpuTriangleStream.DATA_OFFSET == 12
                        && GpuTriangleStream.FACE_OFFSET == 16 && GpuTriangleStream.BASIS_FLOATS == 9,
                "the layout constants match the documented layout");
        check(GpuTriangleStream.GOURAUD == GOURAUD && GpuTriangleStream.FLAT == FLAT
                        && GpuTriangleStream.TEXTURE == TEXTURE && GpuTriangleStream.WATER == WATER
                        && GpuTriangleStream.KIND_MASK == 3
                        && GpuTriangleStream.TRANSPARENCY_SHIFT == 2 && GpuTriangleStream.TRANSPARENCY_MASK == 0x1ff
                        && GpuTriangleStream.BASIS_SHIFT == 11,
                "the face bits match the documented layout");
    }

    private static void gouraud() {
        GpuTriangleStream stream = new GpuTriangleStream();
        check(stream.triangles() == 0 && stream.vertices().remaining() == 0 && stream.bases().remaining() == 0,
                "a new stream is empty");
        for (int transparency : new int[] {0, 1, 128, 255, 256}) {
            stream.clear();
            stream.gouraud(1, 2, 3, 10, 20, 30, 5120, 65535, 7, transparency);
            check(stream.triangles() == 1 && stream.vertices().remaining() == 3 * STRIDE
                    && stream.bases().remaining() == 0, "a Gouraud triangle is three vertices without a basis");
            vertex(stream, 0, 10, 1, 5120, 0, GOURAUD, transparency, 0);
            vertex(stream, 1, 20, 2, 65535, 0, GOURAUD, transparency, 0);
            vertex(stream, 2, 30, 3, 7, 0, GOURAUD, transparency, 0);
        }
    }

    private static void flat() {
        GpuTriangleStream stream = new GpuTriangleStream();
        stream.flat(1, 2, 3, 10, 20, 30, 0xfedcba, 256);
        check(stream.triangles() == 1 && stream.bases().remaining() == 0, "a flat triangle has no basis");
        vertex(stream, 0, 10, 1, 0, 0xfedcba, FLAT, 256, 0);
        vertex(stream, 1, 20, 2, 0, 0xfedcba, FLAT, 256, 0);
        vertex(stream, 2, 30, 3, 0, 0xfedcba, FLAT, 256, 0);
    }

    private static void texture() {
        GpuTriangleStream stream = new GpuTriangleStream();
        for (int transparency : new int[] {0, 77, 256}) {
            ThreeDimensionalCanvas.anInt1531 = transparency;
            stream.clear();
            stream.texture(1, 2, 3, 10, 20, 30, 0, 64, 127, 1, 4, 2, 2, 6, 9, 3, 8, 7, 49);
            check(stream.triangles() == 1 && stream.bases().remaining() == 9, "a textured triangle has one basis");
            vertex(stream, 0, 10, 1, 0, 49, TEXTURE, 0, 0);
            vertex(stream, 1, 20, 2, 64, 49, TEXTURE, 0, 0);
            vertex(stream, 2, 30, 3, 127, 49, TEXTURE, 0, 0);
        }
        ThreeDimensionalCanvas.anInt1531 = 0;
    }

    private static void mixedOrder() {
        GpuTriangleStream stream = new GpuTriangleStream();
        stream.texture(1, 2, 3, 4, 5, 6, 7, 8, 9, 1, 4, 2, 2, 6, 9, 3, 8, 7, 17);
        stream.flat(11, 12, 13, 14, 15, 16, 0x123456, 100);
        stream.gouraud(21, 22, 23, 24, 25, 26, 27, 28, 29, 200);
        stream.texture(31, 32, 33, 34, 35, 36, 37, 38, 39, 100, 0, 0, 0, 100, 0, 0, 0, 100, 0);
        stream.flat(41, 42, 43, 44, 45, 46, 0, 0);
        check(stream.triangles() == 5 && stream.vertices().remaining() == 15 * STRIDE
                && stream.bases().remaining() == 18, "every triangle is recorded once");
        vertex(stream, 2, 6, 3, 9, 17, TEXTURE, 0, 0);
        vertex(stream, 3, 14, 11, 0, 0x123456, FLAT, 100, 0);
        vertex(stream, 7, 25, 22, 28, 0, GOURAUD, 200, 0);
        vertex(stream, 9, 34, 31, 37, 0, TEXTURE, 0, 1);
        vertex(stream, 14, 46, 43, 0, 0, FLAT, 0, 0);
        basis(stream, 0, 13, 1, -5, -2, 4, -2, -19, -7, 17);
        // p = (100, 0, 0), m = (0, 100, 0) and n = (0, 0, 100), so M = (100, -100, 0) and N = (-100, 0, 100).
        basis(stream, 1, 0, 10_000, 0, 0, 0, 10_000, 10_000, 10_000, 10_000);
    }

    /** Empty, very wide and off screen triangles are kept, whole and unchanged. */
    private static void extremes() {
        GpuTriangleStream stream = new GpuTriangleStream();
        stream.flat(5, 5, 5, 5, 5, 5, 1, 0);
        stream.gouraud(-90_000, 40_000, 7, -1_000_000, 1_000_000, 70_000, 1, 2, 3, 0);
        check(stream.triangles() == 2, "nothing is dropped or split");
        vertex(stream, 1, 5, 5, 0, 1, FLAT, 0, 0);
        vertex(stream, 3, -1_000_000, -90_000, 1, 0, GOURAUD, 0, 0);
        vertex(stream, 4, 1_000_000, 40_000, 2, 0, GOURAUD, 0, 0);
        vertex(stream, 5, 70_000, 7, 3, 0, GOURAUD, 0, 0);
    }

    /** P = (1, 2, 3), M = P - (4, 6, 8) = (-3, -4, -5) and N = (2, 9, 7) - P = (1, 7, 4), multiplied out by hand. */
    private static void handComputedBasis() {
        GpuTriangleStream stream = new GpuTriangleStream();
        stream.texture(0, 0, 0, 0, 0, 0, 0, 0, 0, 1, 4, 2, 2, 6, 9, 3, 8, 7, 0);
        basis(stream, 0, 13, 1, -5, -2, 4, -2, -19, -7, 17);
    }

    /** Products of these differences are up to 10 billion, far past the range of an int. */
    private static void largeBasis() {
        long[] p = {50_000, -49_999, 48_000};
        long[] m = {-50_000, 50_001, 47_000};
        long[] n = {49_000, 50_000, -50_000};
        GpuTriangleStream stream = new GpuTriangleStream();
        stream.texture(0, 0, 0, 0, 0, 0, 0, 0, 0, (int) p[0], (int) m[0], (int) n[0], (int) p[1], (int) m[1],
                (int) n[1], (int) p[2], (int) m[2], (int) n[2], 0);
        long[] mBasis = {p[0] - m[0], p[1] - m[1], p[2] - m[2]};
        long[] nBasis = {n[0] - p[0], n[1] - p[1], n[2] - p[2]};
        long[][] expected = {cross(nBasis, p), cross(mBasis, p), cross(nBasis, mBasis)};
        boolean pastInt = false;
        for (int vector = 0; vector < 3; vector++) {
            for (int axis = 0; axis < 3; axis++) {
                long value = expected[vector][axis];
                pastInt |= value != (int) value;
                check(stream.bases().get(vector * 3 + axis) == (float) value, "large basis value " + vector + "/" + axis
                        + " is " + stream.bases().get(vector * 3 + axis) + " instead of " + value);
            }
        }
        check(pastInt, "the values do not fit an int");

        stream.clear();
        stream.texture(0, 0, 0, 0, 0, 0, 0, 0, 0, Integer.MIN_VALUE, Integer.MAX_VALUE, 0, 0, 0, 0, 0, 0, 1, 0);
        // M.x = -(2^32 - 1), N = (2^31, 0, 1), so C.y = N.z * M.x - N.x * M.z.
        check(stream.bases().get(7) == -4294967295f, "a difference past the range of an int is kept");
    }

    /** The documented formula gives the texture's corners at the points that place it. */
    private static void basisPlacesTexture() {
        int[] p = {-120, 80, 600};
        int[] m = {200, 60, 700};
        int[] n = {-90, -230, 650};
        GpuTriangleStream stream = new GpuTriangleStream();
        stream.texture(0, 0, 0, 0, 0, 0, 0, 0, 0, p[0], m[0], n[0], p[1], m[1], n[1], p[2], m[2], n[2], 0);
        FloatBuffer bases = stream.bases();
        int[][] points = {p, m, n};
        double[][] texels = {{0, 0}, {128, 0}, {0, 128}};
        for (int index = 0; index < points.length; index++) {
            double scale = 512.0 / points[index][2];
            double[] d = {points[index][0] * scale, points[index][1] * scale, 512};
            double u = 128 * dot(bases, 0, d) / dot(bases, 6, d);
            double v = 128 * dot(bases, 3, d) / dot(bases, 6, d);
            check(Math.abs(u - texels[index][0]) < 1e-3 && Math.abs(v - texels[index][1]) < 1e-3,
                    "corner " + index + " is at texel " + u + ", " + v);
        }
    }

    private static void growth() {
        for (GpuTriangleStream stream : new GpuTriangleStream[] {new GpuTriangleStream(1, 1),
                new GpuTriangleStream(3, 2), new GpuTriangleStream()}) {
            record(stream, 50_000);
            verify(stream, 50_000);
            stream.clear();
            check(stream.triangles() == 0 && stream.vertices().remaining() == 0 && stream.bases().remaining() == 0,
                    "clear forgets every triangle");
            record(stream, 10);
            verify(stream, 10);
        }
    }

    private static void views() {
        GpuTriangleStream stream = new GpuTriangleStream(4, 4);
        record(stream, 3);
        ByteBuffer vertices = stream.vertices();
        FloatBuffer bases = stream.bases();
        check(vertices.isDirect() && vertices.order() == ByteOrder.nativeOrder() && vertices.position() == 0
                && vertices.remaining() == 9 * STRIDE, "the vertices are direct, in native order and ready to upload");
        check(bases.isDirect() && bases.order() == ByteOrder.nativeOrder() && bases.position() == 0
                && bases.remaining() == 9, "the bases are direct, in native order and ready to upload");
        vertices.position(vertices.limit());
        bases.position(bases.limit());
        stream.flat(3, 3, 3, 3, 3, 3, 3, 3);
        check(stream.vertices().position() == 0 && stream.vertices().remaining() == 12 * STRIDE
                && stream.bases().position() == 0 && stream.bases().remaining() == 9,
                "an upload that moves the position does not disturb the recording");
        vertex(stream, 11, 3, 3, 0, 3, FLAT, 3, 0);
    }

    private static void reuse() {
        int count = 60_000;
        GpuTriangleStream stream = new GpuTriangleStream();
        com.sun.management.ThreadMXBean threads =
                (com.sun.management.ThreadMXBean) ManagementFactory.getThreadMXBean();
        BufferPoolMXBean direct = ManagementFactory.getPlatformMXBeans(BufferPoolMXBean.class).stream()
                .filter(pool -> pool.getName().equals("direct")).findFirst().orElseThrow();
        // Earlier frames load classes and grow the buffers.
        for (int frame = 0; frame < 3; frame++) {
            stream.clear();
            record(stream, count);
            threads.getCurrentThreadAllocatedBytes();
        }
        ByteBuffer vertices = stream.vertices();
        FloatBuffer bases = stream.bases();
        long directMemory = direct.getTotalCapacity();
        long before = threads.getCurrentThreadAllocatedBytes();
        stream.clear();
        record(stream, count);
        boolean sameBuffers = stream.vertices() == vertices && stream.bases() == bases;
        long allocated = threads.getCurrentThreadAllocatedBytes() - before;
        check(allocated == 0, "a second frame of the same size allocated " + allocated + " bytes");
        check(sameBuffers && direct.getTotalCapacity() == directMemory, "a second frame reuses the buffers");
        verify(stream, count);
    }

    /** The Gradle task gives fixtures 512 MB, which the doubled buffer does not fit into. */
    private static void outOfMemory() {
        if (Runtime.getRuntime().maxMemory() > 512L << 20) {
            System.out.println("GpuTriangleStreamTest skips running out of memory, which needs -Xmx512m");
            return;
        }
        int capacity = 1 << 22;
        GpuTriangleStream stream = new GpuTriangleStream(capacity, 1);
        for (int index = 0; index < capacity; index++) stream.flat(1, 2, 3, 4, 5, index, index, 0);
        try {
            stream.flat(0, 0, 0, 0, 0, 0, 0, 0);
            throw new AssertionError("the buffer grew past the memory limit");
        } catch (OutOfMemoryError expected) {
            check(stream.triangles() == capacity, "the triangle that did not fit is not counted");
        }
        long start = System.nanoTime();
        for (int index = 0; index < 1000; index++) {
            try {
                stream.flat(0, 0, 0, 0, 0, 0, 0, 0);
                throw new AssertionError("a full stream took a triangle");
            } catch (IllegalStateException expected) {
                // Every triangle after the first failure is refused.
            }
        }
        check(System.nanoTime() - start < 400_000_000L, "triangles after a failure do not wait for memory");
        check(stream.triangles() == capacity, "a failure keeps what was recorded");
        vertex(stream, 2, 0, 3, 0, 0, FLAT, 0, 0);
        vertex(stream, capacity * 3 - 1, capacity - 1, 3, 0, capacity - 1, FLAT, 0, 0);
        stream.clear();
        // The second basis needs a larger buffer, which there is memory for.
        record(stream, 4);
        verify(stream, 4);
    }

    /** Every third triangle is textured, flat or Gouraud, with arguments derived from its number. */
    private static void record(GpuTriangleStream stream, int count) {
        for (int index = 0; index < count; index++) {
            int y = index % 700;
            int x = index % 1100;
            switch (index % 3) {
                case 0 -> stream.texture(y, y + 1, y + 2, x, x + 3, x + 5, index & 127, 1, 2, index, 0, 0, 0, index, 0,
                        0, 0, index, index % 50);
                case 1 -> stream.flat(y, y + 1, y + 2, x, x + 3, x + 5, index, index % 257);
                default -> stream.gouraud(y, y + 1, y + 2, x, x + 3, x + 5, index & 0xffff, 1, 2, index % 257);
            }
        }
    }

    private static void verify(GpuTriangleStream stream, int count) {
        check(stream.triangles() == count && stream.vertices().remaining() == count * 3 * STRIDE
                && stream.bases().remaining() == (count + 2) / 3 * 9, "all " + count + " triangles are recorded");
        ByteBuffer vertices = stream.vertices();
        FloatBuffer bases = stream.bases();
        for (int index = 0; index < count; index++) {
            int y = index % 700;
            int x = index % 1100;
            int kind = index % 3 == 0 ? TEXTURE : index % 3 == 1 ? FLAT : GOURAUD;
            int value = kind == TEXTURE ? index & 127 : kind == GOURAUD ? index & 0xffff : 0;
            int data = kind == TEXTURE ? index % 50 : kind == FLAT ? index : 0;
            int transparency = kind == TEXTURE ? 0 : index % 257;
            int basis = kind == TEXTURE ? index / 3 : 0;
            int last = kind == FLAT ? 0 : 1;
            vertex(vertices, index * 3, x, y, value, data, kind, transparency, basis);
            vertex(vertices, index * 3 + 1, x + 3, y + 1, last, data, kind, transparency, basis);
            vertex(vertices, index * 3 + 2, x + 5, y + 2, 2 * last, data, kind, transparency, basis);
            // p = (index, 0, 0), m = (0, index, 0) and n = (0, 0, index), so A = (0, index * index, 0).
            if (kind == TEXTURE)
                check(bases.get(basis * 9) == 0 && bases.get(basis * 9 + 1) == (float) ((long) index * index)
                        && bases.get(basis * 9 + 2) == 0, "basis " + basis + " belongs to triangle " + index);
        }
    }

    private static void vertex(GpuTriangleStream stream, int vertex, int x, int y, int value, int data, int kind,
            int transparency, int basis) {
        vertex(stream.vertices(), vertex, x, y, value, data, kind, transparency, basis);
    }

    private static void vertex(ByteBuffer vertices, int vertex, int x, int y, int value, int data, int kind,
            int transparency, int basis) {
        int at = vertex * STRIDE;
        int face = vertices.getInt(at + 16);
        if (vertices.getFloat(at) != x || vertices.getFloat(at + 4) != y || vertices.getFloat(at + 8) != value
                || vertices.getInt(at + 12) != data || (face & 3) != kind || (face >>> 2 & 0x1ff) != transparency
                || face >>> 11 != basis)
            throw new AssertionError("vertex " + vertex + " is x " + vertices.getFloat(at) + ", y "
                    + vertices.getFloat(at + 4) + ", value " + vertices.getFloat(at + 8) + ", data "
                    + vertices.getInt(at + 12) + ", kind " + (face & 3) + ", transparency " + (face >>> 2 & 0x1ff)
                    + ", basis " + (face >>> 11));
    }

    /** Level water has its height. For a slope the documented formula gives the points it was recorded with. */
    private static void water() {
        int[] p = {-120, 80, 600};
        int[] m = {200, 60, 700};
        int[] n = {-90, -230, 650};
        GpuTriangleStream stream = new GpuTriangleStream();
        stream.texture(0, 0, 0, 0, 0, 0, 0, 0, 0, 1, 4, 2, 2, 6, 9, 3, 8, 7, 0);
        stream.levelWater(1, 2, 3, 10, 20, 30, 40, 50, 60, 1, -176);
        stream.slopingWater(4, 5, 6, 70, 80, 90, 7, 8, 9, p[0], m[0], n[0], p[1], m[1], n[1], p[2], m[2], n[2], 1);
        check(stream.triangles() == 3 && stream.bases().remaining() == 27, "water has a basis too");
        vertex(stream, 3, 10, 1, 40, 1, WATER, 0, 1);
        vertex(stream, 5, 30, 3, 60, 1, WATER, 0, 1);
        vertex(stream, 7, 80, 5, 8, 1, WATER, 0, 2);
        basis(stream, 1, 1, -176, 0, 0, 0, 0, 0, 0, 0);
        FloatBuffer bases = stream.bases();
        check(bases.get(18) == 0, "the slope is not level");
        for (int[] point : new int[][] {p, m, n}) {
            double scale = 512.0 / point[2];
            double[] d = {point[0] * scale, point[1] * scale, 512};
            double far = bases.get(23) / dot(bases, 20, d);
            for (int axis = 0; axis < 3; axis++)
                check(Math.abs(d[axis] * far - point[axis]) < 1e-2, "the line of sight meets the slope at "
                        + d[axis] * far + " instead of " + point[axis]);
        }
        // Water in a basin has its place in the texture, with the vectors of a textured triangle.
        stream.clear();
        stream.texturedWater(1, 2, 3, 10, 20, 30, 40, 50, 60, 1, 4, 2, 2, 6, 9, 3, 8, 7, WaterLook.BASIN);
        vertex(stream, 0, 10, 1, 40, WaterLook.BASIN, WATER, 0, 0);
        basis(stream, 0, 13, 1, -5, -2, 4, -2, -19, -7, 17);
        // After a longer use the numbers of an earlier frame must not be left over.
        stream.clear();
        stream.texture(0, 0, 0, 0, 0, 0, 0, 0, 0, 1, 4, 2, 2, 6, 9, 3, 8, 7, 0);
        stream.clear();
        stream.levelWater(1, 2, 3, 10, 20, 30, 40, 50, 60, 1, 8);
        basis(stream, 0, 1, 8, 0, 0, 0, 0, 0, 0, 0);
    }

    private static void basis(GpuTriangleStream stream, int basis, float... expected) {
        FloatBuffer bases = stream.bases();
        for (int index = 0; index < 9; index++)
            check(bases.get(basis * 9 + index) == expected[index], "basis " + basis + " value " + index + " is "
                    + bases.get(basis * 9 + index) + " instead of " + expected[index]);
    }

    private static long[] cross(long[] a, long[] b) {
        return new long[] {a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0]};
    }

    private static double dot(FloatBuffer bases, int at, double[] d) {
        return bases.get(at) * d[0] + bases.get(at + 1) * d[1] + bases.get(at + 2) * d[2];
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
