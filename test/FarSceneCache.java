import java.io.IOException;
import java.io.RandomAccessFile;
import java.lang.reflect.Field;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * The real cache for the fixtures of the far scene: its files, the definitions and textures that a scene is built with,
 * and an on demand fetcher and a client that start no threads.
 */
final class FarSceneCache implements AutoCloseable {

    final FileStore[] stores = new FileStore[5];
    final OnDemandFetcher fetcher = new OnDemandFetcher();
    final client game;

    private final List<RandomAccessFile> open = new ArrayList<>();

    private FarSceneCache(Path folder) throws IOException, ReflectiveOperationException {
        RandomAccessFile data = open(folder.resolve("main_file_cache.dat"));
        for (int store = 0; store < stores.length; store++)
            stores[store] = new FileStore(store + 1, 0x927c0, data, open(folder.resolve("main_file_cache.idx" + store)));
        Field unsafe = sun.misc.Unsafe.class.getDeclaredField("theUnsafe");
        unsafe.setAccessible(true);
        game = (client) ((sun.misc.Unsafe) unsafe.get(null)).allocateInstance(Game.class);
        game.stores = stores;
        game.fileFetcher = fetcher;
        fetcher.init(new Archive(stores[0].get(5)), game);
        Model.init(fetcher.method340(0), fetcher);
        Archive config = new Archive(stores[0].get(2));
        Animation.unpack(config);
        ObjectDefinition.unpack(config);
        TileDefinition.unpack(config);
        // Some objects take their shape from a value of the player.
        Varp.unpack(config);
        Varbit.unpack(config);
        GameObject.aClient1723 = game;
        game.localVarps = new int[Varp.varpTable.length];
        ThreeDimensionalCanvas.unpackTextures(new Archive(stores[0].get(6)));
        ThreeDimensionalCanvas.initColorTable(0.8, (byte) 6);
        Region.lowMemory = false;
        SceneGraph.lowMemory = false;
    }

    private RandomAccessFile open(Path path) throws IOException {
        RandomAccessFile file = new RandomAccessFile(path.toFile(), "r");
        open.add(file);
        return file;
    }

    /** False without the cache that the build prepares. */
    static boolean exists() {
        return InterfaceKeysTest.bootstrapCache() != null;
    }

    static FarSceneCache open() throws IOException, ReflectiveOperationException {
        return new FarSceneCache(InterfaceKeysTest.bootstrapCache());
    }

    FarSceneFiles files() {
        return new FarSceneFiles(stores[4], stores[1], fetcher);
    }

    @Override
    public void close() throws IOException {
        for (RandomAccessFile file : open) file.close();
    }

    /** A client that starts no threads, so the fixture runs the fetcher's steps itself. */
    private static final class Game extends client {
        @Override
        public void startThread(Runnable runnable, int priority) {
        }
    }
}
