import java.io.RandomAccessFile;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Random;

/** Reads files of a cache back, up to the largest one that the client takes. */
public final class FileStoreTest {
    public static void main(String[] args) throws Exception {
        Path folder = Files.createTempDirectory("file-store");
        try (RandomAccessFile data = new RandomAccessFile(folder.resolve("cache.dat").toFile(), "rw");
             RandomAccessFile index = new RandomAccessFile(folder.resolve("cache.idx").toFile(), "rw")) {
            FileStore store = new FileStore(1, FileStore.MOST_BYTES, data, index);
            int[] sizes = {1, 600_001, FileStore.MOST_BYTES, FileStore.MOST_BYTES + 1};
            for (int id = 0; id < sizes.length; id++) {
                byte[] content = new byte[sizes[id]];
                new Random(id).nextBytes(content);
                check(store.put(content.length, content, id), "file of " + sizes[id] + " bytes was not written");
                byte[] read = store.get(id);
                if (sizes[id] > FileStore.MOST_BYTES) {
                    check(read == null, "file of " + sizes[id] + " bytes is over the limit and was read");
                } else {
                    check(Arrays.equals(content, read), "file of " + sizes[id] + " bytes came back different");
                }
            }
        } finally {
            Files.deleteIfExists(folder.resolve("cache.dat"));
            Files.deleteIfExists(folder.resolve("cache.idx"));
            Files.deleteIfExists(folder);
        }
        System.out.println("FileStoreTest passed");
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
