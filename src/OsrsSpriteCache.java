import java.io.IOException;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Reads sprites from the sprite index (8) of a newer game cache, see {@link OsrsCache}.
 * <p>
 * The sprite index names every group by the hash of a lowercase name. Sheets that the 377 media archive keeps as one
 * file with many images are split into one group per image named {@code sheet,index} (for example
 * {@code magicon,3}); sheets that stayed whole keep their plain name.
 */
final class OsrsSpriteCache implements AutoCloseable {

    static final int SPRITE_INDEX = 8;

    private final OsrsCache cache;
    private final Map<Integer, Integer> groupsByName;
    private final Map<Integer, OsrsSprite> decoded = new HashMap<>();

    private OsrsSpriteCache(OsrsCache cache, Map<Integer, Integer> groupsByName) {
        this.cache = cache;
        this.groupsByName = groupsByName;
    }

    /**
     * Opens the cache in a folder.
     *
     * @throws IOException when the folder is not a newer cache or its sprite table cannot be read
     */
    static OsrsSpriteCache open(Path directory) throws IOException {
        OsrsCache cache = OsrsCache.open(directory, SPRITE_INDEX);
        try {
            return new OsrsSpriteCache(cache, cache.table(SPRITE_INDEX).names());
        } catch (IOException | RuntimeException exception) {
            cache.close();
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
            byte[] contents = cache.group(SPRITE_INDEX, group);
            if (contents == null) return null;
            try {
                sprite = OsrsSprite.decode(contents);
            } catch (IllegalArgumentException exception) {
                throw new IOException("sprite " + name + " is damaged: " + exception.getMessage(), exception);
            }
            decoded.put(group, sprite);
        }
        return sprite;
    }

    @Override
    public void close() throws IOException {
        cache.close();
    }
}
