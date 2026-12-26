import java.util.Arrays;

/**
 * Finds the way to places outside of the scene the game plays in. It knows where one can walk around the scene from the map
 * files, so a door that somebody opened out there is still closed. Inside of the scene it goes by what the game knows.
 *
 * <p>The server takes only steps inside of the scene. So this gives the way in legs, each of which ends where the way leaves
 * the scene for the first time. The server sends the next scene before the player gets there.</p>
 */
final class FarRoute {

    /** A tile of the world. */
    record Place(int x, int y) { }

    /** The outermost tiles of a scene cannot be walked on. */
    private static final int LAST_TILE = SceneGraph.ADMITTED_SIDE - 2;

    /** The flags of a tile that keep one from stepping on it in each direction, as in {@code client.walk}. */
    private static final int WEST = 0x1280108;
    private static final int EAST = 0x1280180;
    private static final int SOUTH = 0x1280102;
    private static final int NORTH = 0x1280120;
    private static final int SOUTH_WEST = 0x128010e;
    private static final int SOUTH_EAST = 0x1280183;
    private static final int NORTH_WEST = 0x1280138;
    private static final int NORTH_EAST = 0x12801e0;

    private static final int UNSEEN = -1;

    private final int baseX;
    private final int baseY;
    private final int size;
    private final int[][][] masks;

    /** What one search looks at: the flags of the scene, and where its corner lies in here. */
    private int[][] sceneMasks;
    private int sceneX;
    private int sceneY;

    /**
     * @param baseX the world tile x of the corner of the collision, and the same for {@code baseY}.
     * @param collision the squares where one can walk, by plane, all of the same size.
     */
    FarRoute(int baseX, int baseY, ClippingPlane[] collision) {
        this.baseX = baseX;
        this.baseY = baseY;
        masks = new int[collision.length][][];
        for (int plane = 0; plane < masks.length; plane++) masks[plane] = collision[plane].masks;
        size = masks[0].length;
    }

    /**
     * The end of the first leg of the shortest way. If there is no way to the target, the way goes to the tile closest to it
     * that can be reached.
     *
     * @param fromX the world tile the way starts on, and the same for the next three.
     * @param scene the flags of the scene on that plane, {@link ClippingPlane#masks}.
     * @param sceneBaseX the world tile x of the corner of the scene, and the same for {@code sceneBaseY}.
     * @return null if the way has no step, because the player is as close as possible or not in here.
     */
    Place nextLeg(int plane, int fromX, int fromY, int toX, int toY, int[][] scene, int sceneBaseX, int sceneBaseY) {
        int startX = fromX - baseX;
        int startY = fromY - baseY;
        if (startX < 0 || startY < 0 || startX >= size || startY >= size) return null;
        sceneMasks = scene;
        sceneX = sceneBaseX - baseX;
        sceneY = sceneBaseY - baseY;
        int start = startX * size + startY;
        int[] cameFrom = new int[size * size];
        Arrays.fill(cameFrom, UNSEEN);
        int end = search(masks[plane], start, toX - baseX, toY - baseY, cameFrom);
        sceneMasks = null;
        // backwards, so the last change is where the way leaves the scene first
        int leg = end;
        for (int tile = end; tile != start; tile = cameFrom[tile])
            if (!inScene(tile / size, tile % size)) leg = cameFrom[tile];
        return leg == start ? null : new Place(baseX + leg / size, baseY + leg % size);
    }

    /** Goes through the tiles in the order of their distance until it finds the target, and gives the closest one to it. */
    private int search(int[][] far, int start, int toX, int toY, int[] cameFrom) {
        int[] queue = new int[size * size];
        int count = 0;
        queue[count++] = start;
        cameFrom[start] = start;
        int closest = start;
        long closestDistance = Long.MAX_VALUE;
        for (int next = 0; next < count; next++) {
            int tile = queue[next];
            int x = tile / size;
            int y = tile % size;
            long awayX = x - toX;
            long awayY = y - toY;
            long distance = awayX * awayX + awayY * awayY;
            if (distance < closestDistance) {
                closest = tile;
                closestDistance = distance;
                if (distance == 0) break;
            }
            int west = mask(far, x - 1, y);
            int east = mask(far, x + 1, y);
            int south = mask(far, x, y - 1);
            int north = mask(far, x, y + 1);
            boolean canWest = (west & WEST) == 0;
            boolean canEast = (east & EAST) == 0;
            boolean canSouth = (south & SOUTH) == 0;
            boolean canNorth = (north & NORTH) == 0;
            if (canWest) count = add(tile - size, tile, queue, count, cameFrom);
            if (canEast) count = add(tile + size, tile, queue, count, cameFrom);
            if (canSouth) count = add(tile - 1, tile, queue, count, cameFrom);
            if (canNorth) count = add(tile + 1, tile, queue, count, cameFrom);
            if (canWest && canSouth && (mask(far, x - 1, y - 1) & SOUTH_WEST) == 0)
                count = add(tile - size - 1, tile, queue, count, cameFrom);
            if (canEast && canSouth && (mask(far, x + 1, y - 1) & SOUTH_EAST) == 0)
                count = add(tile + size - 1, tile, queue, count, cameFrom);
            if (canWest && canNorth && (mask(far, x - 1, y + 1) & NORTH_WEST) == 0)
                count = add(tile - size + 1, tile, queue, count, cameFrom);
            if (canEast && canNorth && (mask(far, x + 1, y + 1) & NORTH_EAST) == 0)
                count = add(tile + size + 1, tile, queue, count, cameFrom);
        }
        return closest;
    }

    private static int add(int tile, int from, int[] queue, int count, int[] cameFrom) {
        if (cameFrom[tile] != UNSEEN) return count;
        cameFrom[tile] = from;
        queue[count] = tile;
        return count + 1;
    }

    /** The flags of a tile. Those past the edge cannot be walked on. */
    private int mask(int[][] far, int x, int y) {
        if (x < 0 || y < 0 || x >= size || y >= size) return -1;
        return inScene(x, y) ? sceneMasks[x - sceneX][y - sceneY] : far[x][y];
    }

    private boolean inScene(int x, int y) {
        return x > sceneX && y > sceneY && x <= sceneX + LAST_TILE && y <= sceneY + LAST_TILE;
    }
}
