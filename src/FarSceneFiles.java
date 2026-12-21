import java.util.HashSet;
import java.util.Set;

/**
 * Reads the map files and the models of the world around the scene straight from the client's cache, at once and without
 * asking the server for anything. A square of the map is 64 by 64 tiles and has the number of its world tile divided by
 * 64.
 *
 * <p>Only for the game thread, because the definitions of objects and the models are not safe for several.</p>
 */
final class FarSceneFiles {

    /** The kinds of files as {@link OnDemandFetcher} numbers them. The store of a kind has the next number. */
    private static final int MODEL = 0;
    private static final int MAP = 3;

    private final FileStore maps;
    private final FileStore models;
    private final OnDemandFetcher fetcher;
    /** The kind and number of every file that should be there and could not be read. */
    private final Set<Long> unreadable = new HashSet<>();

    /**
     * @param maps the store of the map files, {@code client.stores[4]}.
     * @param models the store of the models, {@code client.stores[1]}.
     * @param fetcher knows which files belong to a square and what a file that is not stale looks like.
     */
    FarSceneFiles(FileStore maps, FileStore models, OnDemandFetcher fetcher) {
        this.maps = maps;
        this.models = models;
        this.fetcher = fetcher;
    }

    /**
     * The terrain of a square in the form {@code Region.method174} takes, or null if the map has no such square or its
     * file cannot be read.
     */
    byte[] terrain(int fileX, int fileY) {
        return read(maps, MAP, fetcher.method344(0, fileX, fileY, 0));
    }

    /**
     * The objects of a square in the form {@code Region.method179} takes, or null if the map has no such square or its
     * file cannot be read.
     */
    byte[] objects(int fileX, int fileY) {
        return read(maps, MAP, fetcher.method344(0, fileX, fileY, 1));
    }

    /**
     * Unpacks the header of every model that the objects of a square need and that has none yet. Afterwards
     * {@code Model.forId} finds them all without a request, apart from those of files that cannot be read.
     *
     * <p>Some objects take the shape of another one, which a value the server sends picks. The models of all those shapes
     * are loaded too, since asking for the shape would otherwise request them.</p>
     *
     * @param objectFile what {@link #objects} returned. Null needs no models.
     * @return how many headers were unpacked.
     */
    int loadModelHeaders(byte[] objectFile) {
        if (objectFile == null) return 0;
        Set<Integer> objects = new HashSet<>();
        WorldMapRenderer.forEachPlacement(objectFile, (id, x, y, plane, type, rotation) -> objects.add(id));
        int loaded = 0;
        for (int id : objects) {
            ObjectDefinition definition = definition(id);
            if (definition == null) continue;
            loaded += loadModelHeaders(definition);
            if (definition.anIntArray805 == null) continue;
            for (int shape : definition.anIntArray805) {
                ObjectDefinition other = definition(shape);
                if (other != null) loaded += loadModelHeaders(other);
            }
        }
        return loaded;
    }

    private int loadModelHeaders(ObjectDefinition definition) {
        if (definition.anIntArray763 == null) return 0;
        int loaded = 0;
        for (int model : definition.anIntArray763) {
            int id = model & 0xffff;
            if (id >= Model.modelHeaders.length || Model.modelHeaders[id] != null) continue;
            byte[] data = read(models, MODEL, id);
            if (data == null) continue;
            Model.unpackModelHeader(data, id, (byte) 7);
            loaded++;
        }
        return loaded;
    }

    private static ObjectDefinition definition(int id) {
        return id >= 0 && id < ObjectDefinition.count ? ObjectDefinition.forId(id) : null;
    }

    /**
     * How many different files should be in the cache and are missing, stale or damaged, among those asked for so far.
     */
    int failures() {
        return unreadable.size();
    }

    /** The unpacked file, or null for a negative id and for a file that is not in the cache as it should be. */
    private byte[] read(FileStore store, int kind, int id) {
        if (id < 0) return null;
        byte[] data = current(store, kind, id);
        if (data == null) unreadable.add((long) kind << 32 | id);
        return data;
    }

    private byte[] current(FileStore store, int kind, int id) {
        int[] versions = fetcher.anIntArrayArray1377[kind];
        int[] checksums = fetcher.anIntArrayArray1344[kind];
        // A client that has no cache on disk has no stores.
        if (store == null || id >= versions.length || id >= checksums.length) return null;
        byte[] file = store.get(id);
        // Unpacking stops at the end of the packed data, before the two bytes of the version.
        return fetcher.method341(file, 764, versions[id], checksums[id]) ? WorldMap.unzip(file) : null;
    }
}
