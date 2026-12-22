import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Rewrites a model of a newer game cache in the layout of the 377 cache, which {@link Model#unpackModelHeader} reads.
 * <p>
 * A model is a row of blocks followed by a footer with their sizes. The last two bytes tell the newer layouts apart:
 * {@code FF FE} has the 377 blocks plus skeletal weights, {@code FF FF} and {@code FF FD} keep the texture of a face
 * apart from its colour and have the blocks in another order. Anything else is already in the 377 layout. Most blocks
 * hold the same bytes in every layout, so they are copied. Only what a face looks like has to be written anew.
 */
final class ModernModelConverter {

    /** The client has the textures 0 to 49. */
    static final int TEXTURES = 50;
    /** A face names its texture triangle with the six bits above the two that hold its kind. */
    private static final int MAX_TEXTURE_TRIANGLES = 64;
    private static final int HIGHEST_PRIORITY = 11;
    /** The kinds of face in the newer layouts, besides 0 for smooth and 1 for flat shading. */
    private static final int HIDDEN = 2, BLACK = 3;
    /** The bit of a 377 face kind that makes its colour a texture. */
    private static final int TEXTURED = 2;
    private static final int TRANSPARENT = 255;

    private final byte[] data;
    private int vertices, faces, triangles, priority;
    private boolean kinds, transparency, faceLabels, faceTextures, vertexLabels;
    private int lengthX, lengthY, lengthZ, lengthIndices, lengthTextureFaces, lengthLabels;
    /** Where each block starts. A block that the model does not have starts at 0 and is never read. */
    private int atVertexFlags, atFaceTypes, atPriorities, atFaceLabels, atKinds, atVertexLabels, atTransparency, atIndices,
            atColours, atTriangles, atX, atY, atZ, atTriangleKinds, atTextures, atTextureFaces;

    private ModernModelConverter(byte[] data) {
        this.data = data;
    }

    /**
     * Converts a model.
     *
     * @return the model in the 377 layout, which is the given array if it is in that layout already.
     * @throws IllegalArgumentException if the model is damaged, or needs something the client does not have.
     */
    static byte[] convert(byte[] model) {
        try {
            return new ModernModelConverter(model).convert();
        } catch (IndexOutOfBoundsException | NegativeArraySizeException exception) {
            throw new IllegalArgumentException("model is cut short", exception);
        }
    }

    private byte[] convert() {
        int layout = data[data.length - 2] == -1 ? data[data.length - 1] : 0;
        if (layout == -1 || layout == -3) {
            readSeparateTextures(layout == -3);
        } else {
            readClassicOrder(layout == -2);
        }
        checkPriorities();
        if (layout == -1 || layout == -3) return write(separateFaces());
        checkClassicTextures();
        return layout == -2 ? write(new Faces(kinds ? block(atKinds, faces) : null,
                transparency ? block(atTransparency, faces) : null, block(atColours, faces * 2),
                block(atTriangles, triangles * 6))) : data;
    }

    /** What the faces look like in the 377 layout. The first two are null if no face needs them. */
    private record Faces(byte[] kinds, byte[] transparency, byte[] colours, byte[] triangles) { }

    /** The 377 layout, with or without the skeletal weights that newer models add behind the vertex labels. */
    private void readClassicOrder(boolean weights) {
        int footer = data.length - (weights ? 23 : 18);
        readCounts(footer);
        vertexLabels = unsignedByte(footer + 9) == 1;
        int lengths = footer + (weights ? 11 : 10);
        readLengths(lengths);
        lengthLabels = weights ? unsignedShort(lengths + 8) : vertexLabels ? vertices : 0;
        int end = 0;
        atVertexFlags = end;
        atFaceTypes = end += vertices;
        atPriorities = end += faces;
        atFaceLabels = end += priority == 255 ? faces : 0;
        atKinds = end += faceLabels ? faces : 0;
        atVertexLabels = end += kinds ? faces : 0;
        atTransparency = end += lengthLabels;
        atIndices = end += transparency ? faces : 0;
        atColours = end += lengthIndices;
        atTriangles = end += faces * 2;
        atX = end += triangles * 6;
        atY = end += lengthX;
        atZ = end + lengthY;
    }

    /** The layouts that keep textures apart from colours. */
    private void readSeparateTextures(boolean weights) {
        int footer = data.length - (weights ? 26 : 23);
        readCounts(footer);
        faceTextures = unsignedByte(footer + 9) == 1;
        vertexLabels = unsignedByte(footer + 10) == 1;
        int lengths = footer + (weights ? 12 : 11);
        readLengths(lengths);
        lengthTextureFaces = unsignedShort(lengths + 8);
        lengthLabels = weights ? unsignedShort(lengths + 10) : vertexLabels ? vertices : 0;
        int end = 0;
        atTriangleKinds = end;
        atVertexFlags = end += triangles;
        atKinds = end += vertices;
        atFaceTypes = end += kinds ? faces : 0;
        atPriorities = end += faces;
        atFaceLabels = end += priority == 255 ? faces : 0;
        atVertexLabels = end += faceLabels ? faces : 0;
        atTransparency = end += lengthLabels;
        atIndices = end += transparency ? faces : 0;
        atTextures = end += lengthIndices;
        atTextureFaces = end += faceTextures ? faces * 2 : 0;
        atColours = end += lengthTextureFaces;
        atX = end += faces * 2;
        atY = end += lengthX;
        atZ = end += lengthY;
        atTriangles = end + lengthZ;
    }

    private void readCounts(int footer) {
        vertices = unsignedShort(footer);
        faces = unsignedShort(footer + 2);
        triangles = unsignedByte(footer + 4);
        kinds = unsignedByte(footer + 5) == 1;
        priority = unsignedByte(footer + 6);
        transparency = unsignedByte(footer + 7) == 1;
        faceLabels = unsignedByte(footer + 8) == 1;
    }

    private void readLengths(int lengths) {
        lengthX = unsignedShort(lengths);
        lengthY = unsignedShort(lengths + 2);
        lengthZ = unsignedShort(lengths + 4);
        lengthIndices = unsignedShort(lengths + 6);
    }

    private void checkPriorities() {
        if (priority != 255) {
            if (priority > HIGHEST_PRIORITY) throw new IllegalArgumentException("priority " + priority);
            return;
        }
        for (byte value : block(atPriorities, faces))
            if ((value & 0xff) > HIGHEST_PRIORITY) throw new IllegalArgumentException("priority " + (value & 0xff));
    }

    private void checkClassicTextures() {
        for (int face = 0; kinds && face < faces; face++)
            if ((data[atKinds + face] & TEXTURED) != 0) checkTexture(unsignedShort(atColours + face * 2));
    }

    private static void checkTexture(int texture) {
        if (texture >= TEXTURES) throw new IllegalArgumentException("texture " + texture + " is newer than the client's");
    }

    /** Puts the texture of each face where the 377 layout has its colour. */
    private Faces separateFaces() {
        int[][] corners = null;
        List<int[]> used = new ArrayList<>();
        byte[] outKinds = new byte[faces];
        byte[] outTransparency = transparency ? block(atTransparency, faces) : new byte[faces];
        byte[] colours = block(atColours, faces * 2);
        int textureFace = 0;
        for (int face = 0; face < faces; face++) {
            int kind = kinds ? unsignedByte(atKinds + face) : 0;
            int texture = faceTextures ? unsignedShort(atTextures + face * 2) - 1 : -1;
            int triangle = -1;
            if (texture >= 0 && textureFace < lengthTextureFaces)
                triangle = unsignedByte(atTextureFaces + textureFace++) - 1;
            if (kind == HIDDEN || kind == BLACK && texture >= 0) {
                outTransparency[face] = (byte) TRANSPARENT;
            } else if (texture >= 0) {
                checkTexture(texture);
                int[] mapping;
                // Only the plain kind of triangle has corners to map with. Without one the face maps its whole texture.
                if (triangle >= 0 && triangle < triangles && data[atTriangleKinds + triangle] == 0) {
                    mapping = simpleTriangle(triangle);
                } else {
                    if (corners == null) corners = corners();
                    mapping = corners[face];
                }
                outKinds[face] = (byte) (index(used, mapping) << 2 | TEXTURED | kind);
                colours[face * 2] = 0;
                colours[face * 2 + 1] = (byte) texture;
            } else if (kind == BLACK) {
                outKinds[face] = 1;
                colours[face * 2] = 0;
                colours[face * 2 + 1] = 0;
            } else {
                outKinds[face] = (byte) kind;
            }
        }
        ByteArrayOutputStream mappings = new ByteArrayOutputStream(used.size() * 6);
        for (int[] mapping : used) for (int vertex : mapping) writeShort(mappings, vertex);
        return new Faces(anySet(outKinds) ? outKinds : null, transparency || anySet(outTransparency) ? outTransparency : null,
                colours, mappings.toByteArray());
    }

    /** The corners of a texture triangle. Only those of the plain kind are stored in this block. */
    private int[] simpleTriangle(int triangle) {
        int before = 0;
        for (int i = 0; i < triangle; i++) if (data[atTriangleKinds + i] == 0) before++;
        int at = atTriangles + before * 6;
        return new int[] {unsignedShort(at), unsignedShort(at + 2), unsignedShort(at + 4)};
    }

    private static int index(List<int[]> used, int[] mapping) {
        for (int i = 0; i < used.size(); i++) if (Arrays.equals(used.get(i), mapping)) return i;
        if (used.size() == MAX_TEXTURE_TRIANGLES) throw new IllegalArgumentException("too many texture triangles");
        used.add(mapping);
        return used.size() - 1;
    }

    /** The three vertices of every face, from the differences they are stored as. */
    private int[][] corners() {
        int[][] corners = new int[faces][];
        JagBuffer indices = new JagBuffer(data);
        indices.position = atIndices;
        int a = 0, b = 0, c = 0, last = 0;
        for (int face = 0; face < faces; face++) {
            switch (data[atFaceTypes + face]) {
                case 1 -> {
                    a = indices.getSignedSmart() + last;
                    b = indices.getSignedSmart() + a;
                    last = b;
                }
                case 2 -> b = c;
                case 3 -> a = c;
                case 4 -> {
                    int swap = a;
                    a = b;
                    b = swap;
                }
                default -> throw new IllegalArgumentException("unknown kind of face");
            }
            c = indices.getSignedSmart() + last;
            last = c;
            corners[face] = new int[] {a, b, c};
        }
        return corners;
    }

    private byte[] write(Faces look) {
        ByteArrayOutputStream out = new ByteArrayOutputStream(data.length);
        copy(out, atVertexFlags, vertices);
        copy(out, atFaceTypes, faces);
        if (priority == 255) copy(out, atPriorities, faces);
        if (faceLabels) copy(out, atFaceLabels, faces);
        if (look.kinds != null) out.writeBytes(look.kinds);
        if (vertexLabels) copy(out, atVertexLabels, vertices);
        if (look.transparency != null) out.writeBytes(look.transparency);
        copy(out, atIndices, lengthIndices);
        out.writeBytes(look.colours);
        out.writeBytes(look.triangles);
        copy(out, atX, lengthX);
        copy(out, atY, lengthY);
        copy(out, atZ, lengthZ);
        writeShort(out, vertices);
        writeShort(out, faces);
        out.write(look.triangles.length / 6);
        out.write(look.kinds != null ? 1 : 0);
        out.write(priority);
        out.write(look.transparency != null ? 1 : 0);
        out.write(faceLabels ? 1 : 0);
        out.write(vertexLabels ? 1 : 0);
        writeShort(out, lengthX);
        writeShort(out, lengthY);
        writeShort(out, lengthZ);
        writeShort(out, lengthIndices);
        return out.toByteArray();
    }

    private void copy(ByteArrayOutputStream out, int from, int length) {
        out.write(data, from, length);
    }

    private byte[] block(int from, int length) {
        if (from + length > data.length) throw new IndexOutOfBoundsException(from + length);
        return Arrays.copyOfRange(data, from, from + length);
    }

    private static boolean anySet(byte[] values) {
        for (byte value : values) if (value != 0) return true;
        return false;
    }

    private static void writeShort(ByteArrayOutputStream out, int value) {
        out.write(value >> 8);
        out.write(value);
    }

    private int unsignedByte(int at) {
        return data[at] & 0xff;
    }

    private int unsignedShort(int at) {
        return unsignedByte(at) << 8 | unsignedByte(at + 1);
    }
}
