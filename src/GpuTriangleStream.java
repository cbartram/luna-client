import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;

/**
 * Records the triangles of one world pass in the order they are drawn, as bytes a {@link GpuBackend} can upload without
 * converting them. The methods take their arguments in the order of the fillers in {@link ThreeDimensionalCanvas}, y
 * before x, and store x before y.
 *
 * <p>Nothing is dropped or split: triangles that are empty, very wide or outside the view are recorded like any other.
 * Positions are the client's pixels as given, so a backend has to add the offset that makes it cover the same pixels as
 * the software renderer.</p>
 *
 * <h2>Vertices</h2>
 * {@link #vertices()} holds three vertices per triangle, for all kinds in one format of {@value #VERTEX_BYTES} bytes in
 * native byte order:
 * <table>
 * <caption>One vertex</caption>
 * <tr><th>Offset</th><th>Type</th><th>Content</th></tr>
 * <tr><td>{@value #POSITION_OFFSET}</td><td>two floats</td><td>x, then y</td></tr>
 * <tr><td>{@value #VALUE_OFFSET}</td><td>float</td><td>The value to interpolate. Gouraud: the index into the palette
 * {@link ThreeDimensionalCanvas#anIntArray1548}. Texture: the shade, 0 to 127, darker as it grows. Flat: 0.</td></tr>
 * <tr><td>{@value #DATA_OFFSET}</td><td>int</td><td>Flat: the colour, 0xRRGGBB. Texture: the texture id. Gouraud:
 * 0.</td></tr>
 * <tr><td>{@value #FACE_OFFSET}</td><td>unsigned int</td><td>Bits 0 and 1: the kind, {@link #GOURAUD}, {@link #FLAT} or
 * {@link #TEXTURE}. Bits 2 to 10: the transparency, 0 (opaque) to 256 (invisible). Bits 11 to 31: the triangle's basis
 * index, 0 unless it is textured.</td></tr>
 * </table>
 * The two ints are the same for all three vertices of a triangle, so it does not matter which vertex a flat varying
 * takes them from.
 *
 * <h2>Bases</h2>
 * {@link #bases()} holds {@value #BASIS_FLOATS} floats for each textured triangle, at {@code BASIS_FLOATS * basis index}:
 * the x, y and z of the vectors {@code A}, then {@code B}, then {@code C}. Other triangles have none. With the camera
 * space points {@code p}, {@code m} and {@code n} that {@link #texture} takes, and {@code P = p}, {@code M = p - m},
 * {@code N = n - p}, they are the cross products {@code A = N x P}, {@code B = M x P} and {@code C = N x M}. For a pixel,
 * {@code d = (x - centreX, y - centreY, projectionScale)} gives the texel {@code u = 128 * dot(A, d) / dot(C, d)} and
 * {@code v = 128 * dot(B, d) / dot(C, d)}. A shader for OpenGL 3.3 can read them from a buffer texture as single floats
 * ({@code GL_R32F}); texels of three floats need a newer version.
 *
 * <p>Both buffers are direct and kept between frames. They double when they are full, so a frame that is no larger than
 * an earlier one allocates nothing. If growing fails, the triangle that needed it is missing and everything recorded
 * before it is intact. Until {@link #clear()}, triangles that need a larger buffer then fail at once, because Java waits
 * about half a second for free memory before it gives up. Not safe for use by several threads.</p>
 */
final class GpuTriangleStream {

    /** The kind of a triangle whose colour is looked up in the palette with an interpolated index. */
    static final int GOURAUD = 0;
    /** The kind of a triangle in one colour. */
    static final int FLAT = 1;
    /** The kind of a textured triangle. */
    static final int TEXTURE = 2;

    static final int VERTEX_BYTES = 20;
    static final int POSITION_OFFSET = 0;
    static final int VALUE_OFFSET = 8;
    static final int DATA_OFFSET = 12;
    static final int FACE_OFFSET = 16;

    static final int KIND_MASK = 0x3;
    static final int TRANSPARENCY_SHIFT = 2;
    static final int TRANSPARENCY_MASK = 0x1ff;
    static final int BASIS_SHIFT = 11;

    static final int BASIS_FLOATS = 9;

    private static final int TRIANGLE_BYTES = 3 * VERTEX_BYTES;
    private static final int FIRST_TRIANGLES = 1 << 14;
    private static final int FIRST_BASES = 1 << 11;
    private static final int MAX_BASES = 1 << 32 - BASIS_SHIFT;

    private ByteBuffer vertices;
    private ByteBuffer recordedVertices;
    private FloatBuffer bases;
    private FloatBuffer recordedBases;
    private int triangles;
    private int textured;
    private boolean growthFailed;

    GpuTriangleStream() {
        this(FIRST_TRIANGLES, FIRST_BASES);
    }

    /**
     * Starts with room for the given numbers of triangles and of textured triangles among them, both at least 1.
     */
    GpuTriangleStream(int triangleCapacity, int basisCapacity) {
        setVertices(allocate(triangleCapacity, TRIANGLE_BYTES));
        setBases(allocate(basisCapacity, BASIS_FLOATS * Float.BYTES).asFloatBuffer());
    }

    /**
     * Forgets the recorded triangles and keeps the buffers.
     */
    void clear() {
        triangles = 0;
        textured = 0;
        growthFailed = false;
    }

    /**
     * How many triangles have been recorded since the last {@link #clear()}.
     */
    int triangles() {
        return triangles;
    }

    /**
     * Records a triangle whose palette index runs from {@code cA} over {@code cB} to {@code cC}.
     */
    void gouraud(int yA, int yB, int yC, int xA, int xB, int xC, int cA, int cB, int cC, int transparency) {
        triangle(yA, yB, yC, xA, xB, xC, cA, cB, cC, 0, face(GOURAUD, transparency, 0));
    }

    /**
     * Records a triangle in one colour, 0xRRGGBB.
     */
    void flat(int yA, int yB, int yC, int xA, int xB, int xC, int rgb, int transparency) {
        triangle(yA, yB, yC, xA, xB, xC, 0, 0, 0, rgb, face(FLAT, transparency, 0));
    }

    /**
     * Records a textured triangle. It is always opaque, because the software renderer ignores the transparency of
     * textured faces. The camera space points {@code p}, {@code m} and {@code n} place the texture.
     */
    void texture(int yA, int yB, int yC, int xA, int xB, int xC, int cA, int cB, int cC,
            int pX, int mX, int nX, int pY, int mY, int nY, int pZ, int mZ, int nZ, int texture) {
        if (textured == MAX_BASES) throw new IllegalStateException("More than " + MAX_BASES + " textured triangles.");
        int at = textured * BASIS_FLOATS;
        if (at == bases.capacity()) growBases();
        triangle(yA, yB, yC, xA, xB, xC, cA, cB, cC, texture, face(TEXTURE, 0, textured));
        long mx = (long) pX - mX;
        long my = (long) pY - mY;
        long mz = (long) pZ - mZ;
        long nx = (long) nX - pX;
        long ny = (long) nY - pY;
        long nz = (long) nZ - pZ;
        cross(at, nx, ny, nz, pX, pY, pZ);
        cross(at + 3, mx, my, mz, pX, pY, pZ);
        cross(at + 6, nx, ny, nz, mx, my, mz);
        textured++;
    }

    /**
     * The recorded vertices from position to limit, ready to upload. The same view is returned until the buffer grows,
     * and its content is valid until the next triangle is recorded or {@link #clear()} is called. Moving its position
     * does not disturb the recording.
     */
    ByteBuffer vertices() {
        return recordedVertices.clear().limit(triangles * TRIANGLE_BYTES);
    }

    /**
     * The bases of the recorded textured triangles from position to limit, under the same terms as {@link #vertices()}.
     */
    FloatBuffer bases() {
        return recordedBases.clear().limit(textured * BASIS_FLOATS);
    }

    private static int face(int kind, int transparency, int basis) {
        return kind | (transparency & TRANSPARENCY_MASK) << TRANSPARENCY_SHIFT | basis << BASIS_SHIFT;
    }

    private void triangle(int yA, int yB, int yC, int xA, int xB, int xC, int valueA, int valueB, int valueC, int data,
            int face) {
        int at = triangles * TRIANGLE_BYTES;
        if (at == vertices.capacity()) growVertices();
        vertex(at, xA, yA, valueA, data, face);
        vertex(at + VERTEX_BYTES, xB, yB, valueB, data, face);
        vertex(at + 2 * VERTEX_BYTES, xC, yC, valueC, data, face);
        triangles++;
    }

    private void vertex(int at, int x, int y, int value, int data, int face) {
        vertices.putFloat(at + POSITION_OFFSET, x);
        vertices.putFloat(at + POSITION_OFFSET + Float.BYTES, y);
        vertices.putFloat(at + VALUE_OFFSET, value);
        vertices.putInt(at + DATA_OFFSET, data);
        vertices.putInt(at + FACE_OFFSET, face);
    }

    private void cross(int at, long aX, long aY, long aZ, long bX, long bY, long bZ) {
        bases.put(at, aY * bZ - aZ * bY);
        bases.put(at + 1, aZ * bX - aX * bZ);
        bases.put(at + 2, aX * bY - aY * bX);
    }

    private void growVertices() {
        ByteBuffer grown = allocateDouble(triangles, TRIANGLE_BYTES);
        grown.put(0, vertices, 0, vertices.capacity());
        setVertices(grown);
    }

    private void growBases() {
        FloatBuffer grown = allocateDouble(textured, BASIS_FLOATS * Float.BYTES).asFloatBuffer();
        grown.put(0, bases, 0, bases.capacity());
        setBases(grown);
    }

    private ByteBuffer allocateDouble(int count, int bytes) {
        if (growthFailed) throw new IllegalStateException("No memory for more triangles.");
        growthFailed = true;
        ByteBuffer grown = allocate(Math.multiplyExact(count, 2), bytes);
        growthFailed = false;
        return grown;
    }

    private void setVertices(ByteBuffer buffer) {
        vertices = buffer;
        recordedVertices = buffer.duplicate().order(ByteOrder.nativeOrder());
    }

    private void setBases(FloatBuffer buffer) {
        bases = buffer;
        recordedBases = buffer.duplicate();
    }

    private static ByteBuffer allocate(int count, int bytes) {
        return ByteBuffer.allocateDirect(Math.multiplyExact(count, bytes)).order(ByteOrder.nativeOrder());
    }
}
