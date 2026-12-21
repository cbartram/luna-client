import java.io.ByteArrayOutputStream;
import java.io.RandomAccessFile;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.zip.CRC32;
import java.util.zip.GZIPOutputStream;

import luna.ClientConfigurationFixture;

/**
 * Checks that the files of the far scene come out of the real cache as the on demand fetcher delivers them, that every
 * model an object needs has its header afterwards, that nothing is ever requested, and that missing, stale and damaged
 * files are holes instead of failures.
 */
public final class FarSceneFilesTest {

    private static final int MODEL = 0, MAP = 3;
    private static final int LUMBRIDGE_X = 50, LUMBRIDGE_Y = 50;

    private static OnDemandFetcher fetcher;
    private static FileStore[] stores;

    public static void main(String[] args) throws Exception {
        // fixtures run in build/client-test-work, two folders below the repository
        Path cache = Path.of("..", "..", "data", "bootstrap");
        if (!Files.exists(cache.resolve("main_file_cache.idx4"))) cache = Path.of("data", "bootstrap");
        if (!Files.exists(cache.resolve("main_file_cache.idx4"))) {
            System.out.println("FarSceneFilesTest skipped, there is no cache in data/bootstrap");
            return;
        }
        List<RandomAccessFile> open = new ArrayList<>();
        try (ClientConfigurationFixture fixture = ClientConfigurationFixture.install()) {
            open(cache, open);
            sameAsOnDemand();
            missingSquares();
            damagedFiles();
            withoutStores();
            oneChecksumForTwoThreads();
            models();
            wholeMap();
        } finally {
            for (RandomAccessFile file : open) file.close();
        }
        System.out.println("FarSceneFilesTest passed");
    }

    private static void open(Path cache, List<RandomAccessFile> open) throws Exception {
        RandomAccessFile data = new RandomAccessFile(cache.resolve("main_file_cache.dat").toFile(), "r");
        open.add(data);
        stores = new FileStore[5];
        for (int store = 0; store < stores.length; store++) {
            RandomAccessFile index = new RandomAccessFile(cache.resolve("main_file_cache.idx" + store).toFile(), "r");
            open.add(index);
            stores[store] = new FileStore(store + 1, 0x927c0, data, index);
        }
        Field unsafe = sun.misc.Unsafe.class.getDeclaredField("theUnsafe");
        unsafe.setAccessible(true);
        Game game = (Game) ((sun.misc.Unsafe) unsafe.get(null)).allocateInstance(Game.class);
        game.stores = stores;
        fetcher = new OnDemandFetcher();
        fetcher.init(new Archive(stores[0].get(5)), game);
        ObjectDefinition.unpack(new Archive(stores[0].get(2)));
        Model.init(fetcher.method340(MODEL), fetcher);
    }

    /** A client that starts no threads, so the fixture runs the fetcher's steps itself. */
    private static final class Game extends client {
        @Override
        public void startThread(Runnable runnable, int priority) {
        }
    }

    private static FarSceneFiles files() {
        return new FarSceneFiles(stores[4], stores[1], fetcher);
    }

    /** What the client gets for a file it asked the fetcher for. */
    private static byte[] onDemand(int type, int id) {
        fetcher.request(type, id);
        fetcher.method338(true);
        FileNode node = fetcher.method330();
        check(node != null && node.type == type && node.id == id && node.buf != null, "the fetcher has " + type + "," + id);
        nothingRequested("after the fetcher delivered");
        return node.buf;
    }

    private static void nothingRequested(String when) {
        check(fetcher.method333() == 0, "no request waits " + when + ": " + fetcher.method333());
    }

    private static void sameAsOnDemand() {
        FarSceneFiles files = files();
        for (int[] square : new int[][] {{LUMBRIDGE_X, LUMBRIDGE_Y}, {49, 50}, {50, 53}, {46, 52}, {48, 57}, {50, 154}}) {
            String name = square[0] + "," + square[1];
            byte[] terrain = files.terrain(square[0], square[1]);
            byte[] objects = files.objects(square[0], square[1]);
            check(terrain != null && terrain.length > 1000 && objects != null, "square " + name + " is there");
            nothingRequested("after reading " + name);
            check(Arrays.equals(terrain, onDemand(MAP, fetcher.method344(0, square[0], square[1], 0))),
                    "the terrain of " + name + " is the one the scene gets");
            check(Arrays.equals(objects, onDemand(MAP, fetcher.method344(0, square[0], square[1], 1))),
                    "the objects of " + name + " are the ones the scene gets");
        }
        check(files.failures() == 0, "no file failed: " + files.failures());
        check(files.terrain(50, 50) != files.terrain(50, 50), "every call reads an array of its own");
    }

    private static void missingSquares() {
        FarSceneFiles files = files();
        for (int[] square : new int[][] {{30, 30}, {0, 0}, {-1, 50}, {50, -1}, {255, 255}, {1000, 1000}})
            check(files.terrain(square[0], square[1]) == null && files.objects(square[0], square[1]) == null,
                    "there is no square " + square[0] + "," + square[1]);
        check(files.failures() == 0, "the open sea is no failure");
    }

    /** Each kind of damage to the files of Lumbridge. */
    private static void damagedFiles() throws Exception {
        int id = fetcher.method344(0, LUMBRIDGE_X, LUMBRIDGE_Y, 0);
        byte[] good = stores[4].get(id);
        byte[] flipped = good.clone();
        flipped[good.length / 2] ^= 1;
        byte[] stale = good.clone();
        stale[good.length - 1]++;
        for (byte[] file : new byte[][] {null, {}, {1}, {1, 2}, flipped, stale, Arrays.copyOf(good, good.length - 10)})
            hole(file);

        // the right checksum and version around data that cannot be unpacked, and around a very large file
        int checksum = fetcher.anIntArrayArray1344[MAP][id];
        try {
            hole(signed("not packed at all".getBytes(StandardCharsets.UTF_8), id));
            byte[] packed = packed(new byte[5000]);
            hole(signed(Arrays.copyOf(packed, packed.length - 12), id));
            byte[] large = new byte[200_000];
            for (int index = 0; index < large.length; index++) large[index] = (byte) (index * 31 >> 3);
            FarSceneFiles files = new FarSceneFiles(store(signed(packed(large), id)), stores[1], fetcher);
            check(Arrays.equals(files.terrain(LUMBRIDGE_X, LUMBRIDGE_Y), large),
                    "a file can be larger than the 65,000 bytes the fetcher has room for");
        } finally {
            fetcher.anIntArrayArray1344[MAP][id] = checksum;
        }

        // a map index that points past the version list
        FarSceneFiles files = files();
        int[] versions = fetcher.anIntArrayArray1377[MAP];
        fetcher.anIntArrayArray1377[MAP] = Arrays.copyOf(versions, id);
        check(files.terrain(LUMBRIDGE_X, LUMBRIDGE_Y) == null && files.failures() == 1, "a file without a version");
        fetcher.anIntArrayArray1377[MAP] = versions;
        check(files.terrain(LUMBRIDGE_X, LUMBRIDGE_Y) != null, "the version list is whole again");
    }

    /** The client goes on without a cache on disk, and then has no stores. */
    private static void withoutStores() {
        byte[] objects = files().objects(LUMBRIDGE_X, LUMBRIDGE_Y);
        FarSceneFiles files = new FarSceneFiles(null, null, fetcher);
        check(files.terrain(LUMBRIDGE_X, LUMBRIDGE_Y) == null && files.objects(LUMBRIDGE_X, LUMBRIDGE_Y) == null
                && files.loadModelHeaders(objects) == 0 && files.failures() > 2, "without a cache everything is a hole");
        nothingRequested("without a cache");
    }

    private static void hole(byte[] file) {
        FarSceneFiles files = new FarSceneFiles(store(file), stores[1], fetcher);
        String what = file == null ? "a missing file" : "a damaged file of " + file.length + " bytes";
        check(files.terrain(LUMBRIDGE_X, LUMBRIDGE_Y) == null, what + " is a hole");
        check(files.terrain(LUMBRIDGE_X, LUMBRIDGE_Y) == null && files.failures() == 1, what + " is counted once");
        check(files.objects(LUMBRIDGE_X, LUMBRIDGE_Y) == null && files.failures() == 2, "a second file is counted too");
        nothingRequested("after " + what);
    }

    /** A store that has the same file under every number. */
    private static FileStore store(byte[] file) {
        return new FileStore(5, 0x927c0, null, null) {
            @Override
            public byte[] get(int id) {
                return file;
            }
        };
    }

    private static byte[] packed(byte[] data) throws Exception {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        try (GZIPOutputStream gzip = new GZIPOutputStream(output)) {
            gzip.write(data);
        }
        return output.toByteArray();
    }

    /** Appends the version of a map file and makes its checksum the expected one. */
    private static byte[] signed(byte[] data, int id) {
        CRC32 checksum = new CRC32();
        checksum.update(data);
        fetcher.anIntArrayArray1344[MAP][id] = (int) checksum.getValue();
        byte[] file = Arrays.copyOf(data, data.length + 2);
        int version = fetcher.anIntArrayArray1377[MAP][id];
        file[data.length] = (byte) (version >> 8);
        file[data.length + 1] = (byte) version;
        return file;
    }

    /** The fetcher checks files on its own thread while the game reads the far scene. Neither may spoil the other. */
    private static void oneChecksumForTwoThreads() throws Exception {
        AtomicInteger wrong = new AtomicInteger();
        List<Thread> threads = new ArrayList<>();
        for (int id : new int[] {fetcher.method344(0, 50, 50, 0), fetcher.method344(0, 49, 50, 1)}) {
            byte[] file = stores[4].get(id);
            threads.add(new Thread(() -> {
                for (int round = 0; round < 20_000; round++)
                    if (!fetcher.method341(file, 764, fetcher.anIntArrayArray1377[MAP][id],
                            fetcher.anIntArrayArray1344[MAP][id])) wrong.incrementAndGet();
            }));
        }
        for (Thread thread : threads) thread.start();
        for (Thread thread : threads) thread.join();
        check(wrong.get() == 0, wrong.get() + " good files looked stale while two threads checked them");
    }

    private static void models() {
        FarSceneFiles files = files();
        byte[] objects = files.objects(LUMBRIDGE_X, LUMBRIDGE_Y);
        Set<Integer> needed = modelsOf(objects);
        check(needed.size() > 100 && needed.stream().allMatch(id -> Model.modelHeaders[id] == null),
                "none of the " + needed.size() + " models is loaded yet");
        int first = needed.iterator().next();
        ModelHeader before = new ModelHeader();
        Model.modelHeaders[first] = before;
        check(files.loadModelHeaders(objects) == needed.size() - 1, "every other one is loaded");
        check(Model.modelHeaders[first] == before, "a header that is there already stays");
        Model.modelHeaders[first] = null;
        check(files.loadModelHeaders(objects) == 1 && files.loadModelHeaders(objects) == 0, "only missing ones are loaded");
        check(files.failures() == 0, "no model failed: " + files.failures());
        nothingRequested("after loading the models");
        // The check that holds the scene back until its models are there. It requests what is missing.
        check(Region.isCached(0, 0, objects), "the scene finds every model of the square");
        nothingRequested("after the scene looked for them");
        int number = 0;
        for (int id : needed) {
            if (number++ % 10 != 0) continue;
            check(Arrays.equals(Model.modelHeaders[id].rawModelData, onDemand(MODEL, id)), "model " + id + " is the right one");
            check(Model.forId(id) != null, "model " + id + " can be made");
        }

        // a damaged model leaves the others alone
        Arrays.fill(Model.modelHeaders, null);
        FarSceneFiles damaged = new FarSceneFiles(stores[4], new FileStore(2, 0x927c0, null, null) {
            @Override
            public byte[] get(int id) {
                return id == first ? new byte[50] : stores[1].get(id);
            }
        }, fetcher);
        check(damaged.loadModelHeaders(objects) == needed.size() - 1 && damaged.failures() == 1
                && Model.modelHeaders[first] == null, "one damaged model is one hole");
        check(damaged.loadModelHeaders(new byte[] {0}) == 0 && damaged.loadModelHeaders(files.objects(30, 30)) == 0,
                "a square can be without objects, and the sea has none");
        check(damaged.loadModelHeaders(Arrays.copyOf(objects, objects.length / 2)) == 0, "a file cut short does not throw");
        nothingRequested("after a damaged model");
    }

    /** All models that the objects of a square and their other shapes are made of. */
    private static Set<Integer> modelsOf(byte[] objects) {
        Set<ObjectDefinition> definitions = new HashSet<>();
        WorldMapRenderer.forEachPlacement(objects, (id, x, y, plane, type, rotation) -> {
            ObjectDefinition definition = ObjectDefinition.forId(id);
            definitions.add(definition);
            if (definition.anIntArray805 != null)
                for (int shape : definition.anIntArray805) if (shape != -1) definitions.add(ObjectDefinition.forId(shape));
        });
        Set<Integer> models = new HashSet<>();
        for (ObjectDefinition definition : definitions)
            if (definition.anIntArray763 != null)
                for (int model : definition.anIntArray763) models.add(model & 0xffff);
        return models;
    }

    /** Every square of the map can be read, and every object of it has its models afterwards. */
    private static void wholeMap() {
        Arrays.fill(Model.modelHeaders, null);
        FarSceneFiles files = files();
        int loaded = 0;
        for (int square : fetcher.anIntArray1346) {
            String name = (square >> 8) + "," + (square & 0xff);
            byte[] objects = files.objects(square >> 8, square & 0xff);
            check(files.terrain(square >> 8, square & 0xff) != null && objects != null, "the cache has square " + name);
            loaded += files.loadModelHeaders(objects);
            for (int id : modelsOf(objects)) check(Model.isDownloaded(id), "model " + id + " of " + name + " is loaded");
        }
        long headers = Arrays.stream(Model.modelHeaders).filter(Objects::nonNull).count();
        check(headers == loaded && loaded > 5000, "each header is loaded once: " + loaded + " for " + headers);
        check(files.failures() == 0, "no file failed: " + files.failures());
        nothingRequested("after the whole map");
        System.out.println("The whole map: " + fetcher.anIntArray1346.length + " squares and " + loaded + " models");
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
