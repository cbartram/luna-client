import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.IntBuffer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * The terrain and scenery around the scene as triangles in world coordinates, which a {@link GpuBackend} uploads once
 * and draws with a camera of its own. A {@link Builder} makes it, and nothing changes it afterwards.
 *
 * <h2>Vertices</h2>
 * {@link #vertices()} holds three vertices per triangle, for all kinds in one format of {@value #VERTEX_BYTES} bytes in
 * native byte order:
 * <table>
 * <caption>One vertex</caption>
 * <tr><th>Offset</th><th>Type</th><th>Content</th></tr>
 * <tr><td>{@value #POSITION_OFFSET}</td><td>three ints</td><td>The world x, the height and the world y in 1/128 tile: the
 * world tile times 128 plus the place in the tile. Heights grow downwards, as they do everywhere in the client. As ints,
 * so that a shader can subtract the camera without losing anything.</td></tr>
 * <tr><td>{@value #VALUE_OFFSET}</td><td>float</td><td>The value to interpolate. Gouraud: the index into the palette
 * {@link ThreeDimensionalCanvas#anIntArray1548}. Texture: the shade, 0 to 127, darker as it grows. Flat: 0.</td></tr>
 * <tr><td>{@value #DATA_OFFSET}</td><td>int</td><td>Flat: the colour, 0xRRGGBB. Texture: the texture id. Gouraud:
 * 0.</td></tr>
 * <tr><td>{@value #FACE_OFFSET}</td><td>unsigned int</td><td>Bits 0 and 1: the kind, {@link GpuTriangleStream#GOURAUD},
 * {@link GpuTriangleStream#FLAT} or {@link GpuTriangleStream#TEXTURE}. Bits 2 to 10: the transparency, 0 (opaque) to 256
 * (invisible). Bit 11: set for scenery, not set for terrain. Bits 12 and 13: the logical plane of the tile,
 * {@link Tile#anInt1411}, which decides whether a roof hides it. Bits 14 and 15: the plane the tile has in the arrays of
 * the scene, which a bridge makes a different one. Bits 16 to 19: the priority of the face in its model, 0 for
 * terrain. Bits 20 and 21, and 22 and 23: the way a decoration on a wall looks along the world x and the world y, each as
 * a number of two bits from -1 to 1. Bits 24 to 30: how many units it has to come forward to be in front of that wall. All
 * of these are 0 for everything else. Bit 31: set for objects with drops of water, and then bit 20 is set for
 * {@link WaterLook#isDropsOnFall} and not for {@link WaterLook#isFountain}. Neither ever hangs on a wall.</td></tr>
 * <tr><td>{@value #TEXEL_OFFSET}</td><td>two floats</td><td>Texture: u and v in texels, 0 to 128 over the texture. Others:
 * 0.</td></tr>
 * <tr><td>{@value #FOOTPRINT_OFFSET}</td><td>four shorts</td><td>Scenery: the world tiles its object stands on, as the
 * lowest x, lowest y, highest x and highest y, all four included. Terrain: 0.</td></tr>
 * </table>
 * Everything but the position, the value and the texel is the same for all three vertices of a triangle. They are in the
 * order the software renderer has them in, which tells the front of a face from its back.
 *
 * <h2>Chunks</h2>
 * All opaque triangles come first and all transparent ones after them, and in both parts the triangles of a chunk of 8 by
 * 8 tiles are next to each other. {@link #chunks()} says where, in the order the chunks were built in. Together its
 * chunks cover every triangle once. A chunk without any triangle is not listed.
 *
 * <h2>For the player</h2>
 * Beside what there is to see, a ring knows which object a triangle belongs to ({@link #objectOf}) and where one can walk
 * ({@link #route()}), so that the player can click on it.
 */
final class FarRing {

    static final int VERTEX_BYTES = 40;
    static final int POSITION_OFFSET = 0;
    static final int VALUE_OFFSET = 12;
    static final int DATA_OFFSET = 16;
    static final int FACE_OFFSET = 20;
    static final int TEXEL_OFFSET = 24;
    static final int FOOTPRINT_OFFSET = 32;

    static final int KIND_MASK = GpuTriangleStream.KIND_MASK;
    static final int TRANSPARENCY_SHIFT = GpuTriangleStream.TRANSPARENCY_SHIFT;
    static final int TRANSPARENCY_MASK = GpuTriangleStream.TRANSPARENCY_MASK;
    static final int SCENERY_BIT = 1 << 11;
    static final int LOGICAL_PLANE_SHIFT = 12;
    static final int ARRAY_PLANE_SHIFT = 14;
    static final int PLANE_MASK = 0x3;
    static final int PRIORITY_SHIFT = 16;
    static final int PRIORITY_MASK = 0xf;
    static final int LOOKS_X_SHIFT = 20;
    static final int LOOKS_Y_SHIFT = 22;
    static final int LOOKS_MASK = 0x3;
    static final int FORWARD_SHIFT = 24;
    static final int FORWARD_MASK = 0x7f;
    static final int DROPS_BIT = 1 << 31;
    static final int ON_FALL_BIT = 1 << LOOKS_X_SHIFT;

    /** For triangles that belong to nothing the player can use. */
    static final int NO_OBJECT = -1;

    /** The tiles along one side of a chunk. */
    static final int CHUNK_TILES = 8;

    private static final int TRIANGLE_BYTES = 3 * VERTEX_BYTES;
    private static final int VERTEX_INTS = VERTEX_BYTES / Integer.BYTES;
    private static final int TRIANGLE_INTS = 3 * VERTEX_INTS;

    private static long lastGeneration;

    private final ByteBuffer vertices;
    private final int triangles;
    private final List<Chunk> chunks;
    private final long generation;
    /** The triangles from which on another object id counts, in rising order, and those ids. */
    private final int[] objectStarts;
    private final int[] objectIds;
    private final FarRoute route;

    private FarRing(ByteBuffer vertices, int triangles, List<Chunk> chunks, int[] objectStarts, int[] objectIds,
            FarRoute route) {
        this.vertices = vertices;
        this.triangles = triangles;
        this.chunks = chunks;
        this.objectStarts = objectStarts;
        this.objectIds = objectIds;
        this.route = route;
        generation = ++lastGeneration;
    }

    /**
     * One entry of the chunk table. The numbers of triangles count from the start of the ring, so the first vertex of a
     * triangle is three times its number.
     *
     * @param x the world tile x of the chunk divided by 8. Its triangles belong to its tiles, but objects can reach several
     *         tiles past its edge.
     * @param y the world tile y of the chunk divided by 8.
     * @param firstOpaque the first opaque triangle, which means nothing if there are none. The same goes for the
     *         transparent ones.
     * @param minX the lowest x among its vertices, in their units. The same goes for {@code maxX}, {@code minY} and
     *         {@code maxY}.
     * @param minHeight the lowest number among the heights of its vertices, which is the highest point.
     * @param maxHeight the highest number, which is the lowest point.
     * @param textures bit {@code n} is set if a triangle has the texture {@code n}.
     */
    record Chunk(int x, int y, int firstOpaque, int opaqueCount, int firstTransparent, int transparentCount,
            int minX, int maxX, int minY, int maxY, int minHeight, int maxHeight, long textures) { }

    /**
     * The vertices from position to limit, ready to upload. Every call returns a view of its own that cannot be written.
     */
    ByteBuffer vertices() {
        return vertices.asReadOnlyBuffer().order(ByteOrder.nativeOrder());
    }

    int triangles() {
        return triangles;
    }

    List<Chunk> chunks() {
        return chunks;
    }

    /**
     * A number that is higher than that of every ring built before, so a backend can tell whether it has this one.
     */
    long generation() {
        return generation;
    }

    /**
     * The id of the object that a triangle belongs to, or {@link #NO_OBJECT} for the ground and for objects that the player
     * cannot use. The object stands on the footprint of the triangle.
     */
    int objectOf(int triangle) {
        int found = Arrays.binarySearch(objectStarts, triangle);
        if (found < 0) found = -found - 2;
        return found < 0 ? NO_OBJECT : objectIds[found];
    }

    /** Where one can walk in and around the scene, or null if nobody said so. */
    FarRoute route() {
        return route;
    }

    /**
     * Collects the triangles of one ring. The calls follow the structure of the data: {@link #chunk}, then for each tile
     * or object {@link #terrain} or {@link #scenery}, then for each face {@link #gouraud}, {@link #flat} or
     * {@link #texture} with three times {@link #vertex} after it. Any other order throws an
     * {@link IllegalStateException}.
     *
     * <p>Faces may come in any order, because opaque and transparent ones are collected apart. The triangles stay on the
     * heap until {@link #build()}, so a ring needs twice its size while it is built. Not safe for use by several
     * threads.</p>
     */
    static final class Builder {

        private final Triangles opaque = new Triangles();
        private final Triangles transparent = new Triangles();
        private final List<Chunk> chunks = new ArrayList<>();
        private final Set<Long> started = new HashSet<>();

        private boolean built;
        private boolean inChunk;
        private int chunkX;
        private int chunkY;
        private int firstOpaque;
        private int firstTransparent;
        private int minX;
        private int maxX;
        private int minY;
        private int maxY;
        private int minHeight;
        private int maxHeight;
        private long textures;

        /** The bits of the face that the tile or object decides, or -1 without one. */
        private int owner = -1;
        /** The object that the player can use, or {@link #NO_OBJECT}. */
        private int objectId = NO_OBJECT;
        private FarRoute route;
        /** The footprint of the owner, its two lowest and its two highest tiles as the bytes of two shorts each. */
        private int firstTiles;
        private int lastTiles;

        /** Where the next vertex goes. */
        private int[] page;
        private int at;
        private int data;
        private int face;
        private int verticesLeft;

        /**
         * Starts a chunk, which all triangles up to the next call belong to. Each chunk can be started once.
         *
         * @param chunkX the world tile x divided by 8.
         * @param chunkY the world tile y divided by 8.
         */
        Builder chunk(int chunkX, int chunkY) {
            requireUnbuilt();
            endChunk();
            if (!started.add((long) chunkX << 32 | chunkY & 0xffffffffL))
                throw new IllegalStateException("Chunk " + chunkX + "," + chunkY + " was started before.");
            inChunk = true;
            this.chunkX = chunkX;
            this.chunkY = chunkY;
            firstOpaque = opaque.count;
            firstTransparent = transparent.count;
            minX = minY = minHeight = Integer.MAX_VALUE;
            maxX = maxY = maxHeight = Integer.MIN_VALUE;
            textures = 0;
            return this;
        }

        /**
         * Makes the next faces a part of the ground.
         *
         * @param logicalPlane {@link Tile#anInt1411} of the tile.
         * @param arrayPlane the plane the tile has in the arrays of the scene.
         */
        Builder terrain(int logicalPlane, int arrayPlane) {
            return owner(0, logicalPlane, arrayPlane, 0, 0, 0, 0);
        }

        /**
         * Makes the next faces a part of an object that stands on the world tiles from {@code minTileX, minTileY} to
         * {@code maxTileX, maxTileY}, both included.
         */
        Builder scenery(int logicalPlane, int arrayPlane, int minTileX, int minTileY, int maxTileX, int maxTileY) {
            return owner(SCENERY_BIT, logicalPlane, arrayPlane, minTileX, minTileY, maxTileX, maxTileY);
        }

        /**
         * Makes the next faces a decoration on a wall, which is drawn over that wall even if it lies inside of it. Has to
         * come after {@link #scenery}, and the next call of that or of {@link #terrain} ends it.
         *
         * @param lookX -1, 0 or 1, the way it looks away from the wall along the world x, and the same for {@code lookY}.
         * @param forward how many units it has to come that way to be in front of the wall, 0 to {@value #FORWARD_MASK}.
         */
        Builder decoration(int lookX, int lookY, int forward) {
            requireCompleteFace();
            if (owner == -1 || (owner & SCENERY_BIT) == 0) throw new IllegalStateException("There is no object that hangs.");
            if (Math.abs(lookX) > 1 || Math.abs(lookY) > 1)
                throw new IllegalArgumentException("A decoration cannot look " + lookX + "," + lookY);
            if (forward < 0 || forward > FORWARD_MASK)
                throw new IllegalArgumentException("A decoration cannot come forward by " + forward);
            owner = owner & (1 << LOOKS_X_SHIFT) - 1 | (lookX & LOOKS_MASK) << LOOKS_X_SHIFT
                    | (lookY & LOOKS_MASK) << LOOKS_Y_SHIFT | forward << FORWARD_SHIFT;
            return this;
        }

        /**
         * Says that the object has drops of water. Has to come after {@link #scenery}, and the next call of that or of
         * {@link #terrain} ends it.
         *
         * @param onFall whether they lie on a waterfall instead of falling from a fountain.
         */
        Builder drops(boolean onFall) {
            requireCompleteFace();
            if (owner == -1 || (owner & SCENERY_BIT) == 0) throw new IllegalStateException("There is no object with drops.");
            owner = owner & (1 << LOOKS_X_SHIFT) - 1 | DROPS_BIT | (onFall ? ON_FALL_BIT : 0);
            return this;
        }

        /**
         * Says that the player can use the object. Has to come after {@link #scenery}, and the next call of that or of
         * {@link #terrain} ends it.
         */
        Builder object(int id) {
            requireCompleteFace();
            if (owner == -1 || (owner & SCENERY_BIT) == 0) throw new IllegalStateException("There is no object to use.");
            objectId = id;
            return this;
        }

        /** Says where one can walk in and around the scene. */
        Builder route(FarRoute route) {
            this.route = route;
            return this;
        }

        private Builder owner(int kind, int logicalPlane, int arrayPlane, int minTileX, int minTileY, int maxTileX,
                int maxTileY) {
            requireCompleteFace();
            if (!inChunk) throw new IllegalStateException("There is no chunk for this tile.");
            owner = kind | (logicalPlane & PLANE_MASK) << LOGICAL_PLANE_SHIFT
                    | (arrayPlane & PLANE_MASK) << ARRAY_PLANE_SHIFT;
            objectId = NO_OBJECT;
            firstTiles = shorts(minTileX, minTileY);
            lastTiles = shorts(maxTileX, maxTileY);
            return this;
        }

        /** Starts a face whose vertices have indices into the palette as their values. */
        Builder gouraud(int transparency, int priority) {
            return face(GpuTriangleStream.GOURAUD, 0, transparency, priority);
        }

        /** Starts a face in one colour, 0xRRGGBB. Its vertices need no values. */
        Builder flat(int rgb, int transparency, int priority) {
            return face(GpuTriangleStream.FLAT, rgb, transparency, priority);
        }

        /**
         * Starts a face with a texture, whose vertices have shades as their values and places in the texture. It is always
         * opaque, because the software renderer ignores the transparency of such faces.
         */
        Builder texture(int texture, int priority) {
            if (texture < 0 || texture >= Long.SIZE) throw new IllegalArgumentException("There is no texture " + texture);
            face(GpuTriangleStream.TEXTURE, texture, 0, priority);
            textures |= 1L << texture;
            return this;
        }

        private Builder face(int kind, int data, int transparency, int priority) {
            requireCompleteFace();
            if (owner == -1) throw new IllegalStateException("There is no tile or object for this face.");
            if (transparency < 0 || transparency > 256)
                throw new IllegalArgumentException("The transparency is not 0 to 256: " + transparency);
            Triangles kept = transparency == 0 ? opaque : transparent;
            page = kept.next();
            kept.belongsTo(objectId);
            at = (kept.count - 1) % Triangles.PAGE_TRIANGLES * TRIANGLE_INTS;
            this.data = data;
            face = owner | kind | transparency << TRANSPARENCY_SHIFT | (priority & PRIORITY_MASK) << PRIORITY_SHIFT;
            verticesLeft = 3;
            return this;
        }

        /** Adds a vertex to a flat face. */
        Builder vertex(int x, int height, int y) {
            return vertex(x, height, y, 0, 0, 0);
        }

        /** Adds a vertex to a Gouraud shaded face. */
        Builder vertex(int x, int height, int y, int value) {
            return vertex(x, height, y, value, 0, 0);
        }

        /**
         * Adds a vertex to a face.
         *
         * @param x the world tile times 128 plus the place in the tile, and the same for {@code y}.
         * @param value the index into the palette or the shade.
         * @param u the place in the texture in texels, 0 to 128 over the texture, and the same for {@code v}.
         */
        Builder vertex(int x, int height, int y, int value, float u, float v) {
            if (verticesLeft == 0) throw new IllegalStateException("There is no face for this vertex.");
            int[] page = this.page;
            int at = this.at;
            page[at] = x;
            page[at + 1] = height;
            page[at + 2] = y;
            page[at + 3] = Float.floatToRawIntBits(value);
            page[at + 4] = data;
            page[at + 5] = face;
            page[at + 6] = Float.floatToRawIntBits(u);
            page[at + 7] = Float.floatToRawIntBits(v);
            page[at + 8] = firstTiles;
            page[at + 9] = lastTiles;
            this.at = at + VERTEX_INTS;
            minX = Math.min(minX, x);
            maxX = Math.max(maxX, x);
            minY = Math.min(minY, y);
            maxY = Math.max(maxY, y);
            minHeight = Math.min(minHeight, height);
            maxHeight = Math.max(maxHeight, height);
            verticesLeft--;
            return this;
        }

        /** Makes the ring. The builder cannot be used again. */
        FarRing build() {
            requireUnbuilt();
            endChunk();
            built = true;
            int triangles = Math.addExact(opaque.count, transparent.count);
            ByteBuffer vertices = ByteBuffer.allocateDirect(Math.multiplyExact(triangles, TRIANGLE_BYTES))
                    .order(ByteOrder.nativeOrder());
            IntBuffer ints = vertices.asIntBuffer();
            opaque.moveTo(ints);
            transparent.moveTo(ints);
            List<Chunk> placed = new ArrayList<>(chunks.size());
            for (Chunk chunk : chunks)
                placed.add(new Chunk(chunk.x, chunk.y, chunk.firstOpaque, chunk.opaqueCount,
                        opaque.count + chunk.firstTransparent, chunk.transparentCount, chunk.minX, chunk.maxX,
                        chunk.minY, chunk.maxY, chunk.minHeight, chunk.maxHeight, chunk.textures));
            int[] objectStarts = Arrays.copyOf(opaque.objectStarts, opaque.objects + transparent.objects);
            int[] objectIds = Arrays.copyOf(opaque.objectIds, objectStarts.length);
            for (int index = 0; index < transparent.objects; index++) {
                objectStarts[opaque.objects + index] = opaque.count + transparent.objectStarts[index];
                objectIds[opaque.objects + index] = transparent.objectIds[index];
            }
            return new FarRing(vertices, triangles, List.copyOf(placed), objectStarts, objectIds, route);
        }

        /** The int that lies in memory like these two shorts. */
        private static int shorts(int first, int second) {
            return ByteOrder.nativeOrder() == ByteOrder.LITTLE_ENDIAN ? first & 0xffff | second << 16
                    : first << 16 | second & 0xffff;
        }

        private void endChunk() {
            requireCompleteFace();
            int opaqueCount = opaque.count - firstOpaque;
            int transparentCount = transparent.count - firstTransparent;
            if (inChunk && opaqueCount + transparentCount > 0)
                chunks.add(new Chunk(chunkX, chunkY, firstOpaque, opaqueCount, firstTransparent, transparentCount,
                        minX, maxX, minY, maxY, minHeight, maxHeight, textures));
            inChunk = false;
            owner = -1;
        }

        private void requireUnbuilt() {
            if (built) throw new IllegalStateException("The ring of this builder is built already.");
        }

        private void requireCompleteFace() {
            if (verticesLeft > 0) throw new IllegalStateException("The last face has only " + (3 - verticesLeft)
                    + " vertices.");
        }
    }

    /** Triangles in pages on the heap, so that nothing is copied while they grow. */
    private static final class Triangles {

        private static final int PAGE_TRIANGLES = 1 << 13;

        private final List<int[]> pages = new ArrayList<>();
        private int count;
        /** Like the fields of the ring, with room for more. */
        private int[] objectStarts = new int[1024];
        private int[] objectIds = new int[1024];
        private int objects;

        /** The page that has room for one more triangle, which the caller fills before it asks for the next. */
        int[] next() {
            if (count % PAGE_TRIANGLES == 0) pages.add(new int[PAGE_TRIANGLES * TRIANGLE_INTS]);
            count++;
            return pages.get(pages.size() - 1);
        }

        /** Says which object the last triangle belongs to. */
        void belongsTo(int objectId) {
            if (objects > 0 && objectIds[objects - 1] == objectId) return;
            if (objects == objectIds.length) {
                objectStarts = Arrays.copyOf(objectStarts, 2 * objects);
                objectIds = Arrays.copyOf(objectIds, 2 * objects);
            }
            objectStarts[objects] = count - 1;
            objectIds[objects++] = objectId;
        }

        void moveTo(IntBuffer target) {
            int left = count * TRIANGLE_INTS;
            for (int[] page : pages) {
                target.put(page, 0, Math.min(left, page.length));
                left -= page.length;
            }
            pages.clear();
        }
    }
}
