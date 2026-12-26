import java.nio.ByteBuffer;
import java.util.Arrays;

/**
 * Finds what a point of the picture shows of a {@link FarRing}, so that the player can click on it. It follows the line of
 * sight through that point and goes by the rules that {@link GlFarRing} draws with: planes that are hidden, faces that look
 * away and what lies past the end of the ring do not count.
 *
 * <p>The ring also has what the scene shows, as it is in the map files. That hides what lies behind it, and is never found
 * itself, because the scene knows better what is there.</p>
 */
final class FarRingPicker {

    /**
     * Something the player can click on.
     *
     * @param x the world tile, and the same for {@code y}. Of an object that is its south western one.
     * @param objectId the object, or {@link FarRing#NO_OBJECT} for the ground.
     * @param plane the plane of the tile in the arrays of the scene.
     */
    record Spot(int x, int y, int objectId, int plane) { }

    private static final int UNITS = 128;
    private static final int TRIANGLE_BYTES = 3 * FarRing.VERTEX_BYTES;
    private static final int NONE = -1;
    /** The units a decoration comes forward at most, or eight times what it has to if that is more, as in the shader. */
    private static final double FURTHEST_FORWARD = 96;

    /** Whether the last picture had a ring. */
    private boolean visible;
    private int cameraX;
    private int cameraHeight;
    private int cameraY;
    private int renderPlane;
    private int ringDistance;
    private int sceneX;
    private int sceneY;
    /** {@link GpuCamera#drawnTiles} of that picture. */
    private int[] drawnTiles;
    private int centreX;
    private int centreY;
    private int scale;
    private double sinYaw;
    private double cosYaw;
    private double sinPitch;
    private double cosPitch;

    /** The line of sight, along which one unit is one unit of depth. */
    private double wayX;
    private double wayHeight;
    private double wayY;

    /** The chunks on that line. The upper half of a number is the depth it enters them at, the lower one their number. */
    private long[] onLine = new long[64];

    /**
     * Sets the picture that {@link #ground} and {@link #object} are about. Its values are copied, apart from
     * {@link GpuCamera#drawnTiles}, which {@link #object} reads.
     *
     * @param centreX the x of the projection's centre in the picture, and the same for {@code centreY}.
     */
    void look(GpuCamera camera, int centreX, int centreY, int projectionScale) {
        visible = camera.ringDistance > 0;
        cameraX = camera.baseX * UNITS + camera.x;
        cameraHeight = camera.height;
        cameraY = camera.baseY * UNITS + camera.y;
        renderPlane = camera.renderPlane;
        ringDistance = camera.ringDistance;
        sceneX = camera.baseX;
        sceneY = camera.baseY;
        drawnTiles = camera.drawnTiles;
        this.centreX = centreX;
        this.centreY = centreY;
        scale = projectionScale;
        sinYaw = ThreeDimensionalCanvas.sineTable[camera.yaw] / 65536.0;
        cosYaw = ThreeDimensionalCanvas.cosineTable[camera.yaw] / 65536.0;
        sinPitch = ThreeDimensionalCanvas.sineTable[camera.pitch] / 65536.0;
        cosPitch = ThreeDimensionalCanvas.cosineTable[camera.pitch] / 65536.0;
    }

    /** Says that the picture has no ring, or that something else lies over the mouse. */
    void lookAway() {
        visible = false;
    }

    /**
     * The ground at a point of the picture, whatever stands on it or in front of it, as a click on the scene finds it too.
     *
     * @return null if there is none, such as in the sky.
     */
    Spot ground(FarRing ring, int x, int y) {
        ByteBuffer vertices = ring == null || !visible ? null : ring.vertices();
        int triangle = vertices == null ? NONE : nearest(ring, vertices, x, y, true);
        if (triangle == NONE) return null;
        // the middle, because a corner can belong to the next tile as well
        int from = triangle * TRIANGLE_BYTES + FarRing.POSITION_OFFSET;
        long sumX = 0;
        long sumY = 0;
        for (int corner = 0; corner < 3; corner++) {
            sumX += vertices.getInt(from + corner * FarRing.VERTEX_BYTES);
            sumY += vertices.getInt(from + corner * FarRing.VERTEX_BYTES + 8);
        }
        return new Spot((int) Math.floorDiv(sumX, 3L * UNITS), (int) Math.floorDiv(sumY, 3L * UNITS), FarRing.NO_OBJECT,
                arrayPlane(vertices, triangle));
    }

    /**
     * The object that a point of the picture shows.
     *
     * @return null if that is something else, or an object that the player cannot use or that the scene shows.
     */
    Spot object(FarRing ring, int x, int y) {
        ByteBuffer vertices = ring == null || !visible ? null : ring.vertices();
        int triangle = vertices == null ? NONE : nearest(ring, vertices, x, y, false);
        if (triangle == NONE || drawnByScene(vertices, triangle)) return null;
        int id = ring.objectOf(triangle);
        int tiles = triangle * TRIANGLE_BYTES + FarRing.FOOTPRINT_OFFSET;
        return id == FarRing.NO_OBJECT ? null
                : new Spot(vertices.getShort(tiles), vertices.getShort(tiles + 2), id, arrayPlane(vertices, triangle));
    }

    private static int arrayPlane(ByteBuffer vertices, int triangle) {
        return vertices.getInt(triangle * TRIANGLE_BYTES + FarRing.FACE_OFFSET) >> FarRing.ARRAY_PLANE_SHIFT
                & FarRing.PLANE_MASK;
    }

    /** The same as in the shader of {@link GlFarRing}: whether the scene drew one of the tiles an object stands on. */
    private boolean drawnByScene(ByteBuffer vertices, int triangle) {
        int face = vertices.getInt(triangle * TRIANGLE_BYTES + FarRing.FACE_OFFSET);
        if ((face & FarRing.SCENERY_BIT) == 0 || drawnTiles == null) return false;
        int tiles = triangle * TRIANGLE_BYTES + FarRing.FOOTPRINT_OFFSET;
        int firstX = vertices.getShort(tiles) - sceneX;
        int firstY = vertices.getShort(tiles + 2) - sceneY;
        int lastX = vertices.getShort(tiles + 4) - sceneX;
        int lastY = vertices.getShort(tiles + 6) - sceneY;
        int side = SceneGraph.ADMITTED_SIDE;
        if (firstX < 1 || firstY < 1 || firstX > side - 2 || firstY > side - 2 || lastX > side - 1 || lastY > side - 1)
            return false;
        int plane = arrayPlane(vertices, triangle);
        return drawnBefore(plane, lastX + 1, lastY + 1) - drawnBefore(plane, firstX, lastY + 1)
                - drawnBefore(plane, lastX + 1, firstY) + drawnBefore(plane, firstX, firstY) != 0;
    }

    private int drawnBefore(int plane, int x, int y) {
        return drawnTiles[(plane * GpuCamera.DRAWN_SIDE + x) * GpuCamera.DRAWN_SIDE + y];
    }

    /** The first triangle on the line of sight, or {@link #NONE}. */
    private int nearest(FarRing ring, ByteBuffer vertices, int x, int y, boolean groundOnly) {
        double right = (x - centreX) / (double) scale;
        double down = (y - centreY) / (double) scale;
        // back from the turns of SceneGraph.method282
        double level = cosPitch - down * sinPitch;
        wayX = right * cosYaw - level * sinYaw;
        wayHeight = down * cosPitch + sinPitch;
        wayY = right * sinYaw + level * cosYaw;

        int count = chunksOnLine(ring);
        int found = NONE;
        double foundDepth = Double.MAX_VALUE;
        for (int index = 0; index < count && (onLine[index] >> 32) <= foundDepth; index++) {
            FarRing.Chunk chunk = ring.chunks().get((int) onLine[index]);
            for (int part = 0; part < 2; part++) {
                int first = part == 0 ? chunk.firstOpaque() : chunk.firstTransparent();
                int last = first + (part == 0 ? chunk.opaqueCount() : chunk.transparentCount());
                for (int triangle = first; triangle < last; triangle++) {
                    int face = vertices.getInt(triangle * TRIANGLE_BYTES + FarRing.FACE_OFFSET);
                    if ((face >> FarRing.LOGICAL_PLANE_SHIFT & FarRing.PLANE_MASK) > renderPlane
                            || groundOnly && (face & FarRing.SCENERY_BIT) != 0) continue;
                    double depth = depth(vertices, triangle * TRIANGLE_BYTES + FarRing.POSITION_OFFSET);
                    if (depth < GlFarRing.NEAR || Math.max(Math.abs(wayX), Math.abs(wayY)) * depth > ringDistance * UNITS)
                        continue;
                    if ((face & FarRing.SCENERY_BIT) != 0) depth = inFront(face, depth);
                    if (depth < foundDepth) {
                        foundDepth = depth;
                        found = triangle;
                    }
                }
            }
        }
        return found;
    }

    /** Puts the chunks whose box is on the line of sight into {@link #onLine}, the closest first, and counts them. */
    private int chunksOnLine(FarRing ring) {
        int count = 0;
        int number = 0;
        for (FarRing.Chunk chunk : ring.chunks()) {
            double enters = 0;
            double leaves = Double.MAX_VALUE;
            for (int axis = 0; axis < 3 && enters <= leaves; axis++) {
                double way = axis == 0 ? wayX : axis == 1 ? wayHeight : wayY;
                double lowest = axis == 0 ? chunk.minX() - cameraX : axis == 1 ? chunk.minHeight() - cameraHeight
                        : chunk.minY() - cameraY;
                double highest = axis == 0 ? chunk.maxX() - cameraX : axis == 1 ? chunk.maxHeight() - cameraHeight
                        : chunk.maxY() - cameraY;
                if (way == 0) {
                    if (lowest > 0 || highest < 0) leaves = -1;
                    continue;
                }
                enters = Math.max(enters, Math.min(lowest / way, highest / way));
                leaves = Math.min(leaves, Math.max(lowest / way, highest / way));
            }
            if (enters <= leaves) {
                if (count == onLine.length) onLine = Arrays.copyOf(onLine, 2 * count);
                // decorations count as closer than they are
                onLine[count++] = (long) Math.max(0, enters - 8 * FarRing.FORWARD_MASK) << 32 | number;
            }
            number++;
        }
        Arrays.sort(onLine, 0, count);
        return count;
    }

    /** How deep in the picture the line of sight meets the front of a triangle, or -1 if it does not. */
    private double depth(ByteBuffer vertices, int from) {
        int second = from + FarRing.VERTEX_BYTES;
        int third = second + FarRing.VERTEX_BYTES;
        double aX = vertices.getInt(from) - cameraX;
        double aHeight = vertices.getInt(from + 4) - cameraHeight;
        double aY = vertices.getInt(from + 8) - cameraY;
        double abX = vertices.getInt(second) - cameraX - aX;
        double abHeight = vertices.getInt(second + 4) - cameraHeight - aHeight;
        double abY = vertices.getInt(second + 8) - cameraY - aY;
        double acX = vertices.getInt(third) - cameraX - aX;
        double acHeight = vertices.getInt(third + 4) - cameraHeight - aHeight;
        double acY = vertices.getInt(third + 8) - cameraY - aY;
        double pX = wayHeight * acY - wayY * acHeight;
        double pHeight = wayY * acX - wayX * acY;
        double pY = wayX * acHeight - wayHeight * acX;
        // above 0 where ThreeDimensionalCanvas.frontFacing says so
        double front = abX * pX + abHeight * pHeight + abY * pY;
        if (front <= 0) return -1;
        double u = -(aX * pX + aHeight * pHeight + aY * pY);
        if (u < 0 || u > front) return -1;
        double qX = abHeight * aY - abY * aHeight;
        double qHeight = abY * aX - abX * aY;
        double qY = abX * aHeight - abHeight * aX;
        double v = wayX * qX + wayHeight * qHeight + wayY * qY;
        if (v < 0 || u + v > front) return -1;
        return (acX * qX + acHeight * qHeight + acY * qY) / front;
    }

    /** The depth that the shader gives a decoration, so that the wall it hangs on is not in front of it. */
    private double inFront(int face, double depth) {
        int forward = face >> FarRing.FORWARD_SHIFT & FarRing.FORWARD_MASK;
        if (forward == 0) return depth;
        int lookX = face << 30 - FarRing.LOOKS_X_SHIFT >> 30;
        int lookY = face << 30 - FarRing.LOOKS_Y_SHIFT >> 30;
        double before = -(lookX * wayX + lookY * wayY) * depth;
        if (before <= 0) return depth;
        double closer = Math.min(depth * forward * Math.hypot(lookX, lookY) / before,
                Math.max(FURTHEST_FORWARD, 8.0 * forward));
        return Math.max(depth - closer, GlFarRing.NEAR);
    }
}
