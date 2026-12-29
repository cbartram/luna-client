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

    private static final int SCENE_SIZE = 104;

    final FileStore[] stores = new FileStore[5];
    final OnDemandFetcher fetcher = new OnDemandFetcher();
    final client game;

    private final List<RandomAccessFile> open = new ArrayList<>();

    private FarSceneCache(Path folder) throws IOException, ReflectiveOperationException {
        RandomAccessFile data = open(folder.resolve("main_file_cache.dat"));
        for (int store = 0; store < stores.length; store++)
            stores[store] = new FileStore(store + 1, FileStore.MOST_BYTES, data, open(folder.resolve("main_file_cache.idx" + store)));
        Field unsafe = sun.misc.Unsafe.class.getDeclaredField("theUnsafe");
        unsafe.setAccessible(true);
        game = (client) ((sun.misc.Unsafe) unsafe.get(null)).allocateInstance(Game.class);
        game.stores = stores;
        game.fileFetcher = fetcher;
        game.layout = ClientLayout.create(false, client.REGULAR_WIDTH, client.REGULAR_HEIGHT);
        game.farRing = new FarRingLifecycle(game::buildFarRing, System::nanoTime);
        game.waterShores = new WaterShores(game::buildShores);
        game.farPicker = new FarRingPicker();
        game.farWalk = new FarWalk(game.new FarWalker());
        fetcher.init(new Archive(stores[0].get(5)), game);
        Model.init(fetcher.method340(0), fetcher);
        Archive config = new Archive(stores[0].get(2));
        Animation.unpack(config);
        ObjectDefinition.unpack(config);
        NpcDefinition.unpack(config);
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

    /** Lets the client build its scene with this chunk in the middle, as when the map files of a region have arrived. */
    void loadRegion(int chunkX, int chunkY) {
        FarSceneFiles files = files();
        game.chunkX = chunkX;
        game.chunkY = chunkY;
        game.nextTopLeftTileX = (chunkX - 6) * 8;
        game.nextTopLeftTileY = (chunkY - 6) * 8;
        List<byte[]> terrain = new ArrayList<>();
        List<byte[]> objects = new ArrayList<>();
        List<Integer> squares = new ArrayList<>();
        for (int x = (chunkX - 6) / 8; x <= (chunkX + 6) / 8; x++) {
            for (int y = (chunkY - 6) / 8; y <= (chunkY + 6) / 8; y++) {
                squares.add((x << 8) + y);
                terrain.add(files.terrain(x, y));
                objects.add(files.objects(x, y));
                files.loadModelHeaders(objects.get(objects.size() - 1));
            }
        }
        game.coordinates = squares.stream().mapToInt(square -> square).toArray();
        game.aByteArrayArray838 = terrain.toArray(new byte[0][]);
        game.aByteArrayArray1232 = objects.toArray(new byte[0][]);
        game.aClass6_1210 = new LinkedList();
        game.projectileQueue = new LinkedList();
        game.gameObjectSpawnsRequestList = new LinkedList();
        game.groundItems = new LinkedList[4][SCENE_SIZE][SCENE_SIZE];
        game.outBuffer = new JagBuffer(new byte[5000]);
        game.outBuffer.random = new IsaacRandom(new int[4]);
        game.anInt1318 = 416;
        game.intGroundArray = new int[4][SCENE_SIZE + 1][SCENE_SIZE + 1];
        game.aByteArrayArrayArray1125 = new byte[4][SCENE_SIZE][SCENE_SIZE];
        game.clippingPlanes = new ClippingPlane[4];
        for (int plane = 0; plane < 4; plane++)
            game.clippingPlanes[plane] = new ClippingPlane(SCENE_SIZE, 0, SCENE_SIZE);
        game.sceneGraph = new SceneGraph(game.intGroundArray, SCENE_SIZE, 4, SCENE_SIZE, (byte) 5);
        game.loadRegion();
        // loadRegion ends quietly when something throws. Once the scene is built, it fills the lowest plane with tiles.
        if (game.sceneGraph.tiles[0][SCENE_SIZE - 1][SCENE_SIZE - 1] == null)
            throw new AssertionError("the client did not build its scene");
    }

    /** What the client does instead of logging in again after it lost the connection. */
    void reconnecting(Runnable work) {
        ((Game) game).reconnecting = work;
    }

    @Override
    public void close() throws IOException {
        for (RandomAccessFile file : open) file.close();
    }

    /** A client that starts no threads, so the fixture runs the fetcher's steps itself. */
    private static final class Game extends client {

        private Runnable reconnecting;

        @Override
        public void startThread(Runnable runnable, int priority) {
        }

        @Override
        public void drawErrorScreen() {
        }

        @Override
        public void login(String username, String password, boolean reconnecting) {
            this.reconnecting.run();
        }

        @Override
        public void method125(String s, String s1) {
        }

        /** Stops the music when the player logs out. */
        @Override
        public void method50(boolean flag) {
        }

        /** Nothing but the world, from the top plane. */
        @Override
        public void drawGame() {
            drawWorldScene(3);
        }
    }
}
