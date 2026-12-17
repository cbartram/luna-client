import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Rendered world map regions, kept in a least recently used cache whose size is counted in pixels.
 * <p>
 * Views ask for region images while they draw; a region that is not rendered yet is queued, and {@link #renderQueued}
 * paints the queued regions nearest the middle of a view first, within a time budget, on the game thread. The game
 * scene's definitions and the cache files are only read there. Images are never changed once made, so a view can
 * keep drawing one after it has left the cache.
 */
final class WorldMapCache {
    /** Where the map files come from. */
    interface Source {
        /** True if the map index lists the region. */
        boolean exists(int regionX, int regionY);

        /** The region's unzipped terrain file, or null. */
        byte[] terrain(int regionX, int regionY);

        /** The region's unzipped object file, or null. */
        byte[] locs(int regionX, int regionY);
    }

    /** The smallest size of the cache, in pixels: 32 full regions. */
    static final int MINIMUM_PIXELS = 32 * WorldMapRenderer.SIZE * WorldMapRenderer.SIZE;
    /**
     * How many decoded terrains, and how many object files, are kept for the underlay blend and the scenery sprites
     * that cross region borders.
     */
    static final int TERRAIN_CAPACITY = 36;

    /** The image of a region that has no map data. */
    static final int[] ABSENT = new int[0];

    private final Source source;
    private final WorldMapRenderer renderer;
    private final LinkedHashMap<Long, int[]> images = new LinkedHashMap<>(64, 0.75f, true);
    private final LinkedHashMap<Integer, WorldMapTerrain> terrains = new LinkedHashMap<>(64, 0.75f, true);
    /** Unzipped object files, kept for the sprites a region's neighbours draw into it; {@link #NO_FILE} for none. */
    private final LinkedHashMap<Integer, byte[]> objectFiles = new LinkedHashMap<>(64, 0.75f, true);
    private static final byte[] NO_FILE = new byte[0];
    /** Queued regions and how far each is from the middle of the view that wants it; nearer goes first. */
    private final Map<Long, Double> queued = new HashMap<>();
    private final int[] scratch = new int[WorldMapRenderer.SIZE * WorldMapRenderer.SIZE];
    private long pixels;
    private long capacity = MINIMUM_PIXELS;
    private int version;

    WorldMapCache(Source source, WorldMapRenderer renderer) {
        this.source = source;
        this.renderer = renderer;
    }

    private static long key(int regionX, int regionY, int size) {
        return (long) size << 32 | (regionX & 0xffff) << 16 | regionY & 0xffff;
    }

    /**
     * A region's image, {@link #ABSENT} for a region without map data, or null while it is not rendered, in which case
     * it is queued.
     *
     * @param size     the width and height of the image in pixels, at most {@link WorldMapRenderer#SIZE}; smaller
     *                 images are the full one shrunk
     * @param distance how far the region is from the middle of the view, to render the nearest first
     */
    synchronized int[] image(int regionX, int regionY, int size, double distance) {
        long key = key(regionX, regionY, size);
        int[] image = images.get(key);
        if (image != null) return image;
        if (regionX < 0 || regionY < 0 || regionX > 0xff || regionY > 0xff || !source.exists(regionX, regionY)) {
            return ABSENT;
        }
        Double before = queued.get(key);
        if (before == null || distance < before) queued.put(key, distance);
        return null;
    }

    /** Counts up each time a region is added, so a view knows to draw again. */
    synchronized int version() {
        return version;
    }

    /** How many regions wait to be rendered. */
    synchronized int queuedCount() {
        return queued.size();
    }

    /** The pixels the cache holds; never more than {@link #capacity()} after a render. */
    synchronized long pixels() {
        return pixels;
    }

    synchronized long capacity() {
        return capacity;
    }

    /**
     * Sets how many pixels the cache may hold, at least {@link #MINIMUM_PIXELS}, and drops the least recently used
     * regions beyond it. The views size it from what they show, so the regions in sight always fit.
     */
    synchronized void setCapacity(long pixels) {
        capacity = Math.max(MINIMUM_PIXELS, pixels);
        trim();
    }

    /**
     * Renders queued regions, nearest first, until the budget is spent; always at least one. Regions still queued are
     * dropped, as the views ask again for what they still miss.
     *
     * @return how many regions were rendered
     */
    int renderQueued(long budgetNanos) {
        long started = System.nanoTime();
        int rendered = 0;
        while (true) {
            long key;
            synchronized (this) {
                if (queued.isEmpty()) break;
                key = nearest();
                queued.remove(key);
            }
            int size = (int) (key >>> 32);
            int regionX = (int) (key >> 16 & 0xffff), regionY = (int) (key & 0xffff);
            int[] image = render(regionX, regionY, size);
            synchronized (this) {
                int[] old = images.put(key, image);
                if (old != null) pixels -= old.length;
                pixels += image.length;
                version++;
                trim();
            }
            rendered++;
            if (System.nanoTime() - started >= budgetNanos) break;
        }
        synchronized (this) {
            queued.clear();
        }
        return rendered;
    }

    private long nearest() {
        long best = 0;
        double bestDistance = Double.MAX_VALUE;
        for (Map.Entry<Long, Double> entry : queued.entrySet()) {
            if (entry.getValue() < bestDistance) {
                bestDistance = entry.getValue();
                best = entry.getKey();
            }
        }
        return best;
    }

    private void trim() {
        Iterator<Map.Entry<Long, int[]>> eldest = images.entrySet().iterator();
        while (pixels > capacity && eldest.hasNext()) {
            pixels -= eldest.next().getValue().length;
            eldest.remove();
        }
    }

    private int[] render(int regionX, int regionY, int size) {
        WorldMapTerrain[] area = new WorldMapTerrain[9];
        byte[][] locs = new byte[9][];
        for (int dy = -1; dy <= 1; dy++) {
            for (int dx = -1; dx <= 1; dx++) {
                int index = (dx + 1) + (dy + 1) * 3;
                area[index] = terrain(regionX + dx, regionY + dy);
                locs[index] = locs(regionX + dx, regionY + dy);
            }
        }
        renderer.render(area, locs, 0, scratch);
        return size >= WorldMapRenderer.SIZE ? scratch.clone() : shrink(scratch, WorldMapRenderer.SIZE, size);
    }

    /** A region's unzipped object file, kept for the regions around it, or null without one. */
    private byte[] locs(int regionX, int regionY) {
        if (regionX < 0 || regionY < 0 || regionX > 0xff || regionY > 0xff) return null;
        int key = regionX << 8 | regionY;
        byte[] locs = objectFiles.get(key);
        if (locs == null) {
            locs = source.exists(regionX, regionY) ? source.locs(regionX, regionY) : null;
            objectFiles.put(key, locs == null ? NO_FILE : locs);
            Iterator<Integer> eldest = objectFiles.keySet().iterator();
            while (objectFiles.size() > TERRAIN_CAPACITY && eldest.hasNext()) {
                eldest.next();
                eldest.remove();
            }
        }
        return locs == null || locs == NO_FILE ? null : locs;
    }

    private WorldMapTerrain terrain(int regionX, int regionY) {
        if (regionX < 0 || regionY < 0 || regionX > 0xff || regionY > 0xff) return null;
        int key = regionX << 8 | regionY;
        WorldMapTerrain terrain = terrains.get(key);
        if (terrain != null) return terrain;
        terrain = source.exists(regionX, regionY) ? WorldMapTerrain.decode(source.terrain(regionX, regionY))
                : WorldMapTerrain.empty();
        terrains.put(key, terrain);
        Iterator<Integer> eldest = terrains.keySet().iterator();
        while (terrains.size() > TERRAIN_CAPACITY && eldest.hasNext()) {
            eldest.next();
            eldest.remove();
        }
        return terrain;
    }

    /** How many decoded terrains are kept, never more than {@link #TERRAIN_CAPACITY}. */
    int terrainCount() {
        return terrains.size();
    }

    /** How many object files are kept, never more than {@link #TERRAIN_CAPACITY}. */
    int objectFileCount() {
        return objectFiles.size();
    }

    /**
     * Shrinks a square image, each new pixel averaging the old pixels it covers by how much it covers them, so thin
     * walls fade rather than vanish.
     */
    static int[] shrink(int[] source, int size, int target) {
        int[][] spans = spans(target / (double) size, target);
        int[] result = new int[target * target];
        for (int y = 0; y < target; y++) {
            int[] rows = spans[y];
            for (int x = 0; x < target; x++) {
                int[] columns = spans[x];
                int red = 0, green = 0, blue = 0;
                for (int r = 0; r < rows.length; r += 2) {
                    int rowStart = rows[r] * size, rowWeight = rows[r + 1];
                    for (int c = 0; c < columns.length; c += 2) {
                        int weight = rowWeight * columns[c + 1];
                        int pixel = source[rowStart + columns[c]];
                        red += (pixel >> 16 & 0xff) * weight;
                        green += (pixel >> 8 & 0xff) * weight;
                        blue += (pixel & 0xff) * weight;
                    }
                }
                result[x + y * target] = (red >> 16) << 16 | (green >> 16) << 8 | blue >> 16;
            }
        }
        return result;
    }

    /**
     * For each new pixel along one axis, the old pixels it covers and how much, as pairs of index and weight out of
     * 256.
     *
     * @param scale new pixels per old pixel, at most 1
     */
    static int[][] spans(double scale, int count) {
        int[][] spans = new int[count][];
        double step = 1 / scale;
        for (int index = 0; index < count; index++) {
            double start = index * step, end = start + step;
            int first = (int) Math.floor(start), last = (int) Math.ceil(end - 1e-9) - 1;
            int[] span = new int[(last - first + 1) * 2];
            int total = 0, heaviest = 0;
            for (int old = first; old <= last; old++) {
                double covered = Math.min(old + 1, end) - Math.max(old, start);
                int weight = (int) Math.round(covered * scale * 256);
                int slot = (old - first) * 2;
                span[slot] = old;
                span[slot + 1] = weight;
                total += weight;
                if (weight > span[heaviest + 1]) heaviest = slot;
            }
            span[heaviest + 1] += 256 - total;
            spans[index] = span;
        }
        return spans;
    }
}
