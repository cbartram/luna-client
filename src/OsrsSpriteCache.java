import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.zip.GZIPInputStream;

/**
 * Reads sprites from a newer game cache: a {@code main_file_cache.dat2} data file with one {@code .idx} file per
 * index. Only the sprite index (8) and the table that describes it are read, and the files are opened read only.
 * <p>
 * The sprite index names every group by the hash of a lowercase name. Sheets that the 377 media archive keeps as one
 * file with many images are split into one group per image named {@code sheet,index} (for example
 * {@code magicon,3}); sheets that stayed whole keep their plain name.
 */
final class OsrsSpriteCache implements AutoCloseable {

    static final int SPRITE_INDEX = 8;
    private static final int REFERENCE_INDEX = 255;
    private static final int SECTOR_SIZE = 520;
    private static final String DATA_FILE = "main_file_cache.dat2";

    private final RandomAccessFile data;
    private final RandomAccessFile spriteIndex;
    private final Map<Integer, Integer> groupsByName;
    private final Map<Integer, OsrsSprite> decoded = new HashMap<>();

    private OsrsSpriteCache(RandomAccessFile data, RandomAccessFile spriteIndex, Map<Integer, Integer> groupsByName) {
        this.data = data;
        this.spriteIndex = spriteIndex;
        this.groupsByName = groupsByName;
    }

    /**
     * Opens the cache in a folder.
     *
     * @throws IOException when the folder is not a newer cache or its sprite table cannot be read
     */
    static OsrsSpriteCache open(Path directory) throws IOException {
        Path dataFile = directory.resolve(DATA_FILE);
        Path spriteFile = directory.resolve("main_file_cache.idx" + SPRITE_INDEX);
        Path referenceFile = directory.resolve("main_file_cache.idx" + REFERENCE_INDEX);
        for (Path required : new Path[] {dataFile, spriteFile, referenceFile}) {
            if (!Files.isRegularFile(required)) throw new IOException("missing " + required);
        }
        RandomAccessFile data = new RandomAccessFile(dataFile.toFile(), "r");
        RandomAccessFile sprites = null;
        try (RandomAccessFile reference = new RandomAccessFile(referenceFile.toFile(), "r")) {
            sprites = new RandomAccessFile(spriteFile.toFile(), "r");
            byte[] table = read(data, reference, REFERENCE_INDEX, SPRITE_INDEX);
            if (table == null) throw new IOException("the cache has no sprite index");
            return new OsrsSpriteCache(data, sprites, groupNames(unpack(table)));
        } catch (IOException | RuntimeException exception) {
            data.close();
            if (sprites != null) sprites.close();
            throw exception instanceof IOException io ? io : new IOException("unreadable sprite index", exception);
        }
    }

    /** Hashes a group name the way the cache does. */
    static int nameHash(String name) {
        return name.toLowerCase(Locale.ROOT).hashCode();
    }

    /** True if the cache has a group with this name. */
    boolean contains(String name) {
        return groupsByName.containsKey(nameHash(name));
    }

    /**
     * Reads and decodes the sprite group with a name.
     *
     * @return the group, or null when the cache has no group with that name
     */
    OsrsSprite sprite(String name) throws IOException {
        Integer group = groupsByName.get(nameHash(name));
        if (group == null) return null;
        OsrsSprite sprite = decoded.get(group);
        if (sprite == null) {
            byte[] container = read(data, spriteIndex, SPRITE_INDEX, group);
            if (container == null) return null;
            try {
                sprite = OsrsSprite.decode(unpack(container));
            } catch (IllegalArgumentException exception) {
                throw new IOException("sprite " + name + " is damaged: " + exception.getMessage(), exception);
            }
            decoded.put(group, sprite);
        }
        return sprite;
    }

    @Override
    public void close() throws IOException {
        try {
            data.close();
        } finally {
            spriteIndex.close();
        }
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
     * Reads the group name hashes from the table that describes an index.
     *
     * @return the group with each name hash; the first group wins when two share a hash
     */
    static Map<Integer, Integer> groupNames(byte[] table) throws IOException {
        int[] position = {0};
        int protocol = table[position[0]++] & 0xff;
        if (protocol < 5 || protocol > 7) throw new IOException("unsupported reference table protocol " + protocol);
        if (protocol >= 6) position[0] += 4;
        int flags = table[position[0]++] & 0xff;
        int count = protocol >= 7 ? bigSmart(table, position) : unsignedShort(table, position);
        int[] groups = new int[count];
        int id = 0;
        for (int i = 0; i < count; i++) {
            id += protocol >= 7 ? bigSmart(table, position) : unsignedShort(table, position);
            groups[i] = id;
        }
        Map<Integer, Integer> names = new HashMap<>();
        if ((flags & 1) == 0) return names;
        for (int group : groups) {
            names.putIfAbsent(readInt(table, position[0]), group);
            position[0] += 4;
        }
        return names;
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
