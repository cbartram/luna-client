package luna;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.Properties;
import java.util.stream.Stream;

/**
 * Gives local fixtures a complete configuration and cache owned by a temporary directory.
 *
 * @author lare96
 */
public final class ClientConfigurationFixture implements AutoCloseable {

    private final Path directory;
    private final Path path;
    private final String previousHome;

    private ClientConfigurationFixture() throws IOException {
        directory = Files.createTempDirectory("luna-client-configuration-").toAbsolutePath().normalize();
        path = directory.resolve("client.properties");
        previousHome = System.getProperty("user.home");
        System.setProperty("user.home", directory.resolve("user").toString());
        write(path, defaults());
        ClientConfiguration.selectFile(path.toString());
    }

    /**
     * Selects an isolated configuration before any client class is initialized.
     */
    public static ClientConfigurationFixture install() throws IOException {
        return new ClientConfigurationFixture();
    }

    /**
     * Returns complete, valid settings with a tiny public RSA example and no live endpoint.
     */
    public static Properties defaults() {
        Properties properties = new Properties();
        properties.setProperty("settingsFile", "client.properties");
        properties.setProperty("clientName", "Luna configuration fixture");
        properties.setProperty("connectHost", "127.0.0.1");
        properties.setProperty("connectPort", "43594");
        properties.setProperty("jaggrabPort", "43595");
        properties.setProperty("httpPort", "80");
        properties.setProperty("portOffset", "0");
        properties.setProperty("rsaEnabled", "true");
        properties.setProperty("rsaModulus", "3233");
        properties.setProperty("rsaExponent", "17");
        properties.setProperty("debug", "false");
        properties.setProperty("cacheDirectory", "${user.home}/luna/cache");
        properties.setProperty("cacheStoreId", "32");
        properties.setProperty("world", "10");
        properties.setProperty("members", "true");
        properties.setProperty("lowMemory", "false");
        properties.setProperty("clientSize", "0");
        properties.setProperty("width", "1280");
        properties.setProperty("height", "800");
        properties.setProperty("defaultWidth", "1280");
        properties.setProperty("defaultHeight", "800");
        properties.setProperty("coloredGameMessages", "true");
        properties.setProperty("targetFps", "60");
        properties.setProperty("renderThreads", "4");
        properties.setProperty("drawDistance", "20");
        properties.setProperty("showFps", "false");
        properties.setProperty("graphicsD3d", "false");
        properties.setProperty("graphicsOpenGl", "false");
        properties.setProperty("graphicsNoDraw", "true");
        properties.setProperty("brightness", "2");
        properties.setProperty("musicVolume", "0");
        properties.setProperty("soundVolume", "0");
        properties.setProperty("mouseButtons", "0");
        properties.setProperty("chatEffects", "0");
        properties.setProperty("splitPrivateChat", "0");
        properties.setProperty("bankInsertMode", "0");
        properties.setProperty("publicChatMode", "0");
        properties.setProperty("privateChatMode", "0");
        properties.setProperty("tradeChatMode", "0");
        return properties;
    }

    /**
     * Writes a fixture configuration without accessing the real root configuration.
     */
    public static void write(Path path, Properties properties) throws IOException {
        Files.createDirectories(path.toAbsolutePath().getParent());
        try (Writer writer = Files.newBufferedWriter(path, StandardCharsets.UTF_8)) {
            properties.store(writer, "Luna local test configuration");
        }
    }

    /**
     * Reads the complete saved configuration for preservation assertions.
     */
    public static Properties read(Path path) throws IOException {
        Properties properties = new Properties();
        try (Reader reader = Files.newBufferedReader(path, StandardCharsets.UTF_8)) {
            properties.load(reader);
        }
        return properties;
    }

    public Path directory() {
        return directory;
    }

    public Path path() {
        return path;
    }

    @Override
    public void close() throws IOException {
        if (previousHome == null) System.clearProperty("user.home");
        else System.setProperty("user.home", previousHome);
        try (Stream<Path> paths = Files.walk(directory)) {
            for (Path entry : paths.sorted(Comparator.reverseOrder()).toArray(Path[]::new)) Files.delete(entry);
        }
    }
}
