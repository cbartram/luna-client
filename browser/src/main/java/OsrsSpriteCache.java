import java.io.IOException;
import java.nio.file.Path;

/**
 * The browser has no folder to read a newer game cache from, so the newer interface art stays off there.
 */
final class OsrsSpriteCache implements AutoCloseable {

    private OsrsSpriteCache() {
    }

    static OsrsSpriteCache open(Path directory) throws IOException {
        throw new IOException("the browser client cannot read a local cache");
    }

    boolean contains(String name) {
        return false;
    }

    OsrsSprite sprite(String name) throws IOException {
        return null;
    }

    @Override
    public void close() throws IOException {
    }
}
