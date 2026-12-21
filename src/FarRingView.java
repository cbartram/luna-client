import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.IntBuffer;
import java.util.List;

/**
 * Picks the chunks of a {@link FarRing} that are close enough to a camera and that it can see, so that nobody draws the
 * others. One that is close enough is left out only if no pixel of the picture can show any part of it.
 *
 * <p>It goes by the box around everything that belongs to a chunk, because objects reach several tiles past the edge of
 * theirs. The box is tested against the four sides of the view and the plane in front of the camera, and is out of view if
 * it lies behind one of them as a whole. A box next to a corner of the view can pass without being seen, which only costs
 * time.</p>
 */
final class FarRingView {

    /**
     * How far the box is stretched to each side, in units. {@link GlFarRing} turns a corner in whole units and rounds down
     * three times on the way, so it can find a corner up to 2.5 units away from where these planes would.
     */
    private static final int ROUNDING = 4;
    /**
     * How far the view is stretched to each side, in pixels. A corner moves by less than one to a whole pixel, and by up
     * to half of one to where the software looks for it.
     */
    private static final int PIXELS = 2;

    private static final int UNITS = 128;

    private final List<FarRing.Chunk> chunks;
    private final Ranges opaque;
    private final Ranges transparent;
    private int picked;
    private long textures;

    /** The camera in the units of the ring. */
    private int cameraX;
    private int cameraHeight;
    private int cameraY;

    /** The planes: a point that lies this way from the camera is in front of one if the sum is not below the last number. */
    private final double[][] planes = new double[5][4];

    /** @param chunks {@link FarRing#chunks()}. The ring itself is not kept, because it is large and may be gone already. */
    FarRingView(List<FarRing.Chunk> chunks) {
        this.chunks = chunks;
        opaque = new Ranges(chunks.size());
        transparent = new Ranges(chunks.size());
    }

    /**
     * Picks the chunks for one picture, which replaces those of the last one.
     *
     * @param camera where it looks from, and how many tiles around it to draw. A chunk that reaches into that square is
     *         picked as a whole.
     * @param width the width of the picture in pixels, and the same for {@code height}.
     * @param centreX the x of the projection's centre in the picture, and the same for {@code centreY}.
     */
    void look(GpuCamera camera, int width, int height, int centreX, int centreY, int projectionScale) {
        opaque.clear();
        transparent.clear();
        picked = 0;
        textures = 0;
        cameraX = camera.baseX * UNITS + camera.x;
        cameraHeight = camera.height;
        cameraY = camera.baseY * UNITS + camera.y;
        planes(camera, width, height, centreX, centreY, projectionScale);
        int tileX = Math.floorDiv(cameraX, UNITS);
        int tileY = Math.floorDiv(cameraY, UNITS);
        for (FarRing.Chunk chunk : chunks) {
            if (!reaches(chunk.x(), tileX, camera.ringDistance) || !reaches(chunk.y(), tileY, camera.ringDistance)
                    || !inView(chunk)) continue;
            picked++;
            textures |= chunk.textures();
            opaque.add(chunk.firstOpaque(), chunk.opaqueCount());
            transparent.add(chunk.firstTransparent(), chunk.transparentCount());
        }
    }

    /** Whether a chunk has tiles that are no more than this many away from the camera's, along one axis. */
    private static boolean reaches(int chunk, int tile, int distance) {
        int first = chunk * FarRing.CHUNK_TILES;
        return first <= tile + distance && first + FarRing.CHUNK_TILES - 1 >= tile - distance;
    }

    /**
     * The turns are those of {@code SceneGraph.method282} without the rounding. They find a point {@code right} and
     * {@code down} of the middle of the view and {@code ahead} of the camera, and the pixel of a point is in view as long
     * as {@code right * scale} is between the distances of the picture's edges from the centre times {@code ahead}.
     */
    private void planes(GpuCamera camera, int width, int height, int centreX, int centreY, int scale) {
        double sinYaw = ThreeDimensionalCanvas.sineTable[camera.yaw] / 65536.0;
        double cosYaw = ThreeDimensionalCanvas.cosineTable[camera.yaw] / 65536.0;
        double sinPitch = ThreeDimensionalCanvas.sineTable[camera.pitch] / 65536.0;
        double cosPitch = ThreeDimensionalCanvas.cosineTable[camera.pitch] / 65536.0;
        double[] right = {cosYaw, 0, sinYaw};
        double[] down = {sinYaw * sinPitch, cosPitch, -cosYaw * sinPitch};
        double[] ahead = {-sinYaw * cosPitch, sinPitch, cosYaw * cosPitch};
        plane(0, right, scale, ahead, centreX + PIXELS);
        plane(1, right, -scale, ahead, width - centreX + PIXELS);
        plane(2, down, scale, ahead, centreY + PIXELS);
        plane(3, down, -scale, ahead, height - centreY + PIXELS);
        plane(4, right, 0, ahead, 1);
        planes[4][3] = GlFarRing.NEAR;
    }

    private void plane(int number, double[] side, int scale, double[] ahead, int edge) {
        for (int axis = 0; axis < 3; axis++) planes[number][axis] = side[axis] * scale + ahead[axis] * edge;
    }

    /** Whether the corner of the box that is furthest in front of each plane is in front of it. */
    private boolean inView(FarRing.Chunk chunk) {
        double minX = chunk.minX() - cameraX - ROUNDING;
        double maxX = chunk.maxX() - cameraX + ROUNDING;
        double minHeight = chunk.minHeight() - cameraHeight - ROUNDING;
        double maxHeight = chunk.maxHeight() - cameraHeight + ROUNDING;
        double minY = chunk.minY() - cameraY - ROUNDING;
        double maxY = chunk.maxY() - cameraY + ROUNDING;
        for (double[] plane : planes) {
            double furthest = plane[0] * (plane[0] > 0 ? maxX : minX) + plane[1] * (plane[1] > 0 ? maxHeight : minHeight)
                    + plane[2] * (plane[2] > 0 ? maxY : minY);
            if (furthest < plane[3]) return false;
        }
        return true;
    }

    /** How many chunks the last {@link #look} picked. */
    int picked() {
        return picked;
    }

    /** The textures of those chunks. Bit {@code n} is set if one of them has the texture {@code n}. */
    long textures() {
        return textures;
    }

    /** Where their opaque triangles are. */
    Ranges opaque() {
        return opaque;
    }

    /** Where their transparent triangles are. */
    Ranges transparent() {
        return transparent;
    }

    /** Parts of the ring as OpenGL wants them, in the order of the ring. */
    static final class Ranges {

        private final IntBuffer first;
        private final IntBuffer count;

        private Ranges(int most) {
            first = ints(most);
            count = ints(most);
        }

        private static IntBuffer ints(int size) {
            return ByteBuffer.allocateDirect(size * Integer.BYTES).order(ByteOrder.nativeOrder()).asIntBuffer();
        }

        private void clear() {
            first.limit(0);
            count.limit(0);
        }

        /** Triangles that follow the last ones become a part of their range. */
        private void add(int triangle, int triangles) {
            if (triangles == 0) return;
            int size = first.limit();
            if (size > 0 && first.get(size - 1) + count.get(size - 1) == 3 * triangle) {
                count.put(size - 1, count.get(size - 1) + 3 * triangles);
                return;
            }
            first.limit(size + 1);
            count.limit(size + 1);
            first.put(size, 3 * triangle);
            count.put(size, 3 * triangles);
        }

        /** The first vertex of each range. */
        IntBuffer first() {
            return first;
        }

        /** How many vertices each range has. */
        IntBuffer count() {
            return count;
        }
    }
}
