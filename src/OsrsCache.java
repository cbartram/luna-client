import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.util.function.IntPredicate;
import java.util.zip.GZIPInputStream;

/**
 * Reads the files of a newer game cache: a {@code main_file_cache.dat2} data file with one {@code .idx} file per index.
 * An index holds groups and a group holds one or more files. The table that describes an index names its groups and the
 * files in them. Everything is opened read only.
 */
final class OsrsCache implements AutoCloseable {

    private static final int REFERENCE_INDEX = 255;
    private static final int SECTOR_SIZE = 520;
    private static final String DATA_FILE = "main_file_cache.dat2";

    private final Path directory;
    private final RandomAccessFile data;
    private final Map<Integer, RandomAccessFile> indexes = new HashMap<>();
    private final Map<Integer, Table> tables = new HashMap<>();

    /** What the table of an index says: the files of each group, and the group with each name hash. */
    record Table(Map<Integer, int[]> files, Map<Integer, Integer> names) { }

    private OsrsCache(Path directory, RandomAccessFile data) {
        this.directory = directory;
        this.data = data;
    }

    /**
     * Opens the cache in a folder.
     *
     * @param required the indexes that must be there.
     * @throws IOException when the folder is not a newer cache with these indexes.
     */
    static OsrsCache open(Path directory, int... required) throws IOException {
        requireFile(directory.resolve(DATA_FILE));
        requireFile(indexFile(directory, REFERENCE_INDEX));
        for (int index : required) requireFile(indexFile(directory, index));
        OsrsCache cache = new OsrsCache(directory, new RandomAccessFile(directory.resolve(DATA_FILE).toFile(), "r"));
        try {
            for (int index : required) cache.index(index);
            return cache;
        } catch (IOException exception) {
            cache.close();
            throw exception;
        }
    }

    private static Path indexFile(Path directory, int index) {
        return directory.resolve("main_file_cache.idx" + index);
    }

    private static void requireFile(Path file) throws IOException {
        if (!Files.isRegularFile(file)) throw new IOException("missing " + file);
    }

    private RandomAccessFile index(int index) throws IOException {
        RandomAccessFile file = indexes.get(index);
        if (file == null) {
            file = new RandomAccessFile(indexFile(directory, index).toFile(), "r");
            indexes.put(index, file);
        }
        return file;
    }

    /** The table that describes an index, read the first time it is asked for. */
    Table table(int index) throws IOException {
        Table table = tables.get(index);
        if (table == null) {
            byte[] container = read(data, index(REFERENCE_INDEX), REFERENCE_INDEX, index);
            if (container == null) throw new IOException("the cache has no table for index " + index);
            table = readTable(unpack(container));
            tables.put(index, table);
        }
        return table;
    }

    /** The unpacked bytes of a whole group, or null when the index has no such group. */
    byte[] group(int index, int group) throws IOException {
        byte[] container = group < 0 ? null : read(data, index(index), index, group);
        return container == null ? null : unpack(container);
    }

    /**
     * The files of a group by their id.
     *
     * @param wanted which file ids to copy out of the group.
     * @return the files, empty when the index has no such group.
     */
    Map<Integer, byte[]> files(int index, int group, IntPredicate wanted) throws IOException {
        int[] ids = table(index).files().get(group);
        byte[] contents = ids == null ? null : group(index, group);
        return contents == null ? Map.of() : split(contents, ids, wanted);
    }

    @Override
    public void close() throws IOException {
        IOException failure = null;
        for (RandomAccessFile index : indexes.values()) {
            try {
                index.close();
            } catch (IOException exception) {
                failure = exception;
            }
        }
        data.close();
        if (failure != null) throw failure;
    }

    /**
     * Reads a group's container by following its chain of sectors in the data file.
     *
     * @return the container, or null when the index has no entry for the group
     */
    static byte[] read(RandomAccessFile data, RandomAccessFile index, int indexId, int group) throws IOException {
        long entry = (long) group * 6;
        if (entry + 6 > index.length()) return null;
        byte[] header = new byte[6];
        index.seek(entry);
        index.readFully(header);
        int size = (header[0] & 0xff) << 16 | (header[1] & 0xff) << 8 | header[2] & 0xff;
        int sector = (header[3] & 0xff) << 16 | (header[4] & 0xff) << 8 | header[5] & 0xff;
        if (size == 0 || sector == 0) return null;

        boolean wideGroup = group > 0xffff;
        int headerSize = wideGroup ? 10 : 8;
        byte[] buffer = new byte[SECTOR_SIZE];
        byte[] out = new byte[size];
        int read = 0;
        for (int part = 0; read < size; part++) {
            long position = (long) sector * SECTOR_SIZE;
            int chunk = Math.min(size - read, SECTOR_SIZE - headerSize);
            if (sector == 0 || position + headerSize + chunk > data.length())
                throw new IOException("group " + group + " of index " + indexId + " runs past the data file");
            data.seek(position);
            data.readFully(buffer, 0, headerSize + chunk);
            int sectorGroup, sectorPart, next, sectorIndex;
            if (wideGroup) {
                sectorGroup = (buffer[0] & 0xff) << 24 | (buffer[1] & 0xff) << 16 | (buffer[2] & 0xff) << 8 | buffer[3] & 0xff;
                sectorPart = (buffer[4] & 0xff) << 8 | buffer[5] & 0xff;
                next = (buffer[6] & 0xff) << 16 | (buffer[7] & 0xff) << 8 | buffer[8] & 0xff;
                sectorIndex = buffer[9] & 0xff;
            } else {
                sectorGroup = (buffer[0] & 0xff) << 8 | buffer[1] & 0xff;
                sectorPart = (buffer[2] & 0xff) << 8 | buffer[3] & 0xff;
                next = (buffer[4] & 0xff) << 16 | (buffer[5] & 0xff) << 8 | buffer[6] & 0xff;
                sectorIndex = buffer[7] & 0xff;
            }
            if (sectorGroup != group || sectorPart != part || sectorIndex != indexId)
                throw new IOException("group " + group + " of index " + indexId + " has a broken sector chain");
            System.arraycopy(buffer, headerSize, out, read, chunk);
            read += chunk;
            sector = next;
        }
        return out;
    }

    /**
     * Unpacks a container: a compression type, the stored length, then for compressed data the unpacked length.
     * Type 0 is stored as is, 1 is bzip2 without its four byte header, and 2 is gzip. Trailing version bytes are
     * ignored.
     */
    static byte[] unpack(byte[] container) throws IOException {
        if (container.length < 5) throw new IOException("container is too short");
        int compression = container[0] & 0xff;
        int length = readInt(container, 1);
        if (compression == 0) {
            if (length < 0 || 5 + length > container.length) throw new IOException("container length is wrong");
            return Arrays.copyOfRange(container, 5, 5 + length);
        }
        if (container.length < 9) throw new IOException("container is too short");
        int unpacked = readInt(container, 5);
        if (length < 0 || unpacked < 0 || 9 + length > container.length) throw new IOException("container length is wrong");
        byte[] out = new byte[unpacked];
        if (compression == 1) {
            Bzip2.decompress(out, unpacked, container, length, 9);
            return out;
        }
        if (compression == 2) {
            try (GZIPInputStream in = new GZIPInputStream(new ByteArrayInputStream(container, 9, length))) {
                int read = in.readNBytes(out, 0, unpacked);
                if (read != unpacked) throw new IOException("container unpacked to " + read + " of " + unpacked + " bytes");
            }
            return out;
        }
        throw new IOException("unsupported container compression " + compression);
    }

    /**
     * Cuts a group into its files. A group of one file is that file. Otherwise every file is stored in one or more
     * chunks, and the sizes of the chunks are at the end, each as the difference to the size before it.
     */
    static Map<Integer, byte[]> split(byte[] group, int[] ids, IntPredicate wanted) throws IOException {
        Map<Integer, byte[]> files = new HashMap<>();
        if (ids.length == 1) {
            if (wanted.test(ids[0])) files.put(ids[0], group);
            return files;
        }
        int chunks = group.length == 0 ? 0 : group[group.length - 1] & 0xff;
        int sizes = group.length - 1 - chunks * ids.length * 4;
        if (chunks == 0 || sizes < 0) throw new IOException("group of " + ids.length + " files is cut short");
        int[] lengths = new int[ids.length];
        int[][] chunkLengths = new int[chunks][ids.length];
        int position = sizes;
        for (int chunk = 0; chunk < chunks; chunk++) {
            int length = 0;
            for (int file = 0; file < ids.length; file++, position += 4) {
                length += readInt(group, position);
                if (length < 0) throw new IOException("group has a file of negative length");
                chunkLengths[chunk][file] = length;
                lengths[file] += length;
            }
        }
        int[] written = new int[ids.length];
        int read = 0;
        for (int file = 0; file < ids.length; file++)
            if (wanted.test(ids[file])) files.put(ids[file], new byte[lengths[file]]);
        for (int[] chunk : chunkLengths) {
            for (int file = 0; file < ids.length; file++) {
                if (read + chunk[file] > sizes) throw new IOException("group is shorter than its files");
                byte[] out = files.get(ids[file]);
                if (out != null) System.arraycopy(group, read, out, written[file], chunk[file]);
                written[file] += chunk[file];
                read += chunk[file];
            }
        }
        return files;
    }

    /** Reads the table that describes an index. The first group wins when two share a name hash. */
    static Table readTable(byte[] table) throws IOException {
        try {
            int[] position = {0};
            int protocol = table[position[0]++] & 0xff;
            if (protocol < 5 || protocol > 7) throw new IOException("unsupported reference table protocol " + protocol);
            if (protocol >= 6) position[0] += 4;
            int flags = table[position[0]++] & 0xff;
            int[] groups = ids(table, position, protocol, count(table, position, protocol));
            Map<Integer, Integer> names = new HashMap<>();
            if ((flags & 1) != 0) {
                for (int group : groups) {
                    names.putIfAbsent(readInt(table, position[0]), group);
                    position[0] += 4;
                }
            }
            int perGroup = 4 + ((flags & 8) != 0 ? 4 : 0) + ((flags & 2) != 0 ? 64 : 0) + ((flags & 4) != 0 ? 8 : 0) + 4;
            position[0] += perGroup * groups.length;
            int[] counts = new int[groups.length];
            for (int i = 0; i < groups.length; i++) counts[i] = count(table, position, protocol);
            Map<Integer, int[]> files = new HashMap<>();
            for (int i = 0; i < groups.length; i++) files.put(groups[i], ids(table, position, protocol, counts[i]));
            return new Table(files, names);
        } catch (IndexOutOfBoundsException exception) {
            throw new IOException("reference table is cut short", exception);
        }
    }

    private static int[] ids(byte[] table, int[] position, int protocol, int count) {
        int[] ids = new int[count];
        int id = 0;
        for (int i = 0; i < count; i++) {
            id += count(table, position, protocol);
            ids[i] = id;
        }
        return ids;
    }

    private static int count(byte[] table, int[] position, int protocol) {
        return protocol >= 7 ? bigSmart(table, position) : unsignedShort(table, position);
    }

    private static int bigSmart(byte[] data, int[] position) {
        if ((data[position[0]] & 0x80) != 0) {
            int value = readInt(data, position[0]) & 0x7fffffff;
            position[0] += 4;
            return value;
        }
        return unsignedShort(data, position);
    }

    private static int unsignedShort(byte[] data, int[] position) {
        int value = (data[position[0]] & 0xff) << 8 | data[position[0] + 1] & 0xff;
        position[0] += 2;
        return value;
    }

    private static int readInt(byte[] data, int offset) {
        return (data[offset] & 0xff) << 24 | (data[offset + 1] & 0xff) << 16 | (data[offset + 2] & 0xff) << 8
                | data[offset + 3] & 0xff;
    }
}
