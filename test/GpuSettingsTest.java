import java.nio.file.Path;
import java.util.List;
import java.util.Properties;

import luna.ClientConfiguration;
import luna.ClientConfigurationFixture;

/**
 * Verifies the saved settings of the GPU renderer, {@code gpuRenderer}, {@code antiAliasing} and
 * {@code removeColorBanding}: their defaults, what is refused, and that they survive a save and a reload.
 */
public final class GpuSettingsTest {

    public static void main(String[] args) throws Exception {
        try (ClientConfigurationFixture fixture = ClientConfigurationFixture.install()) {
            defaults(fixture);
            accepted(fixture);
            refused(fixture);
            saved(fixture);
        }
        System.out.println("GpuSettingsTest passed");
    }

    private static void defaults(ClientConfigurationFixture fixture) throws Exception {
        Properties file = ClientConfigurationFixture.read(fixture.path());
        check(!file.containsKey("gpuRenderer") && !file.containsKey("antiAliasing")
                && !file.containsKey("removeColorBanding"), "the file has none of the keys");
        ClientSettings settings = ClientSettings.load();
        check(!settings.gpuRenderer && settings.antiAliasing == 4 && !new ClientSettings().gpuRenderer
                && new ClientSettings().antiAliasing == 4 && !settings.removeColorBanding
                && !new ClientSettings().removeColorBanding, "a file without the keys loads the defaults");
    }

    private static void accepted(ClientConfigurationFixture fixture) throws Exception {
        check(ClientConfiguration.ANTI_ALIASING_SAMPLES.equals(List.of(0, 2, 4, 8, 16)),
                "the settings page offers these sample counts");
        for (int samples : ClientConfiguration.ANTI_ALIASING_SAMPLES)
            check(load(fixture, "antiAliasing", String.valueOf(samples)).antiAliasing() == samples,
                    samples + " samples load");
        check(load(fixture, "gpuRenderer", "true").bool("gpuRenderer")
                && !load(fixture, "gpuRenderer", "false").bool("gpuRenderer"), "both renderer values load");
        check(load(fixture, "removeColorBanding", "true").bool("removeColorBanding")
                && !load(fixture, "removeColorBanding", "false").bool("removeColorBanding"), "both banding values load");
    }

    private static void refused(ClientConfigurationFixture fixture) throws Exception {
        for (String value : new String[] {"1", "3", "5", "15", "17", "32", "-1", "-4", "x", "4x", "4.0", "", " "}) {
            String message = refusal(fixture, "antiAliasing", value);
            check(message.contains("Invalid client setting 'antiAliasing'"), "the message names the setting: " + message);
            check(value.isBlank() || message.contains("[0, 2, 4, 8, 16]"), "the message lists the values: " + message);
        }
        for (String key : new String[] {"gpuRenderer", "removeColorBanding"})
            for (String value : new String[] {"yes", "1", ""})
                check(refusal(fixture, key, value).contains("Invalid client setting '" + key + "'"),
                        "the message names the setting " + key);
    }

    private static void saved(ClientConfigurationFixture fixture) throws Exception {
        ClientSettings settings = ClientSettings.load();
        for (int samples : ClientConfiguration.ANTI_ALIASING_SAMPLES) {
            for (boolean renderer : new boolean[] {true, false}) {
                settings.gpuRenderer = renderer;
                settings.antiAliasing = samples;
                settings.removeColorBanding = !renderer;
                settings.save();
                Properties file = ClientConfigurationFixture.read(fixture.path());
                check(file.getProperty("gpuRenderer").equals(String.valueOf(renderer))
                        && file.getProperty("antiAliasing").equals(String.valueOf(samples))
                        && file.getProperty("removeColorBanding").equals(String.valueOf(!renderer)),
                        "all values are written");
                ClientSettings reloaded = ClientSettings.load();
                check(reloaded.gpuRenderer == renderer && reloaded.antiAliasing == samples
                                && reloaded.removeColorBanding == !renderer,
                        "all values survive a save and a reload");
                check(new ClientSettings().gpuRenderer == renderer && new ClientSettings().antiAliasing == samples
                                && new ClientSettings().removeColorBanding == !renderer,
                        "the running client's configuration has the saved values");
            }
        }
    }

    private static ClientConfiguration load(ClientConfigurationFixture fixture, String key, String value)
            throws Exception {
        Path file = fixture.directory().resolve("gpu.properties");
        Properties properties = ClientConfigurationFixture.defaults();
        properties.setProperty(key, value);
        ClientConfigurationFixture.write(file, properties);
        return ClientConfiguration.load(file);
    }

    private static String refusal(ClientConfigurationFixture fixture, String key, String value) throws Exception {
        try {
            load(fixture, key, value);
        } catch (IllegalArgumentException expected) {
            return expected.getMessage();
        }
        throw new AssertionError(key + "='" + value + "' was accepted");
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
