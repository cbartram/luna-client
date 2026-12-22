package luna;

import java.io.IOException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.Map;
import java.util.Properties;
import java.util.stream.Stream;

/**
 * Checks that an installed client keeps its settings in the home folder, and that a newer version replaces everything in
 * them except for the player's preferences.
 *
 * @author cbartram
 */
public final class InstalledSettingsTest {

    public static void main(String[] args) throws Exception {
        String home = System.getProperty("user.home");
        Path fixture = Files.createTempDirectory("luna-installed-settings-").toAbsolutePath().normalize();
        try {
            System.setProperty("user.home", fixture.resolve("home").toString());
            System.setProperty(ClientConfiguration.INSTALLED_PROPERTY, "true");
            Path saved = fixture.resolve("home/luna/client.properties");

            Object first = start(version(fixture, "first", "old.example.com", "3233", "1"));
            check(saved.equals(call(first, "path")), "the settings are in the home folder");
            check("old.example.com".equals(string(first, "connectHost")), "a new player gets the bundled settings");
            check(!Files.exists(saved), "nothing is written before a preference is saved");
            first.getClass().getMethod("savePreferences", Map.class).invoke(first,
                    Map.of("width", "1111", "lastUsername", "Zezima", "brightness", "4"));
            check(Files.exists(saved), "a preference is saved in the home folder");

            Path second = version(fixture, "second", "new.example.com", "3127", "2");
            Object updated = start(second);
            check("new.example.com".equals(string(updated, "connectHost")), "an update brings its server address");
            check("3127".equals(string(updated, "rsaModulus")), "an update brings its login key");
            check("1111".equals(string(updated, "width")) && "Zezima".equals(string(updated, "lastUsername"))
                    && "4".equals(string(updated, "brightness")), "an update keeps the player's preferences");
            check("2".equals(string(updated, "xpDropsSpeed")), "a preference the old version did not have is the bundled one");

            Properties file = ClientConfigurationFixture.read(saved);
            check("new.example.com".equals(file.getProperty("connectHost")) && "1111".equals(file.getProperty("width"))
                    && "2".equals(file.getProperty("xpDropsSpeed")), "the settings file is brought up to date");
            check("1111".equals(string(start(second), "width")), "the next start reads the same preferences");

            file.setProperty("height", "tall");
            file.setProperty("brightness", "9");
            ClientConfigurationFixture.write(saved, file);
            Object repaired = start(second);
            String height = ClientConfigurationFixture.defaults().getProperty("height");
            check(height.equals(string(repaired, "height")) && !"9".equals(string(repaired, "brightness"))
                    && "1111".equals(string(repaired, "width")), "only the values that are not valid are replaced");
            check(height.equals(ClientConfigurationFixture.read(saved).getProperty("height")), "the file is repaired");

            Files.writeString(saved, "width=\\u00zz");
            check("new.example.com".equals(string(start(second), "connectHost")), "an unreadable file does not stop the client");
        } finally {
            System.clearProperty(ClientConfiguration.INSTALLED_PROPERTY);
            System.setProperty("user.home", home);
            delete(fixture);
        }
        System.out.println("InstalledSettingsTest passed");
    }

    /** Writes the bundled settings of one version of the client. Only versions after the first know xpDropsSpeed. */
    private static Path version(Path fixture, String name, String host, String modulus, String speed) throws IOException {
        Path resources = Files.createDirectories(fixture.resolve(name));
        Properties settings = ClientConfigurationFixture.defaults();
        settings.setProperty("connectHost", host);
        settings.setProperty("rsaModulus", modulus);
        if (!speed.equals("1")) settings.setProperty("xpDropsSpeed", speed);
        ClientConfigurationFixture.write(resources.resolve("client.properties"), settings);
        return resources;
    }

    /** Loads the configuration in classes of its own, as a newly started client does. */
    private static Object start(Path resources) throws Exception {
        URL classes = ClientConfiguration.class.getProtectionDomain().getCodeSource().getLocation();
        try (URLClassLoader loader = new URLClassLoader(new URL[] {resources.toUri().toURL(), classes},
                ClassLoader.getPlatformClassLoader())) {
            return loader.loadClass("luna.ClientConfiguration").getMethod("get").invoke(null);
        }
    }

    private static Object call(Object configuration, String method) throws Exception {
        return configuration.getClass().getMethod(method).invoke(configuration);
    }

    private static String string(Object configuration, String key) throws Exception {
        return (String) configuration.getClass().getMethod("string", String.class).invoke(configuration, key);
    }

    private static void delete(Path directory) throws IOException {
        try (Stream<Path> paths = Files.walk(directory)) {
            for (Path path : paths.sorted(Comparator.reverseOrder()).toList()) Files.delete(path);
        }
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
