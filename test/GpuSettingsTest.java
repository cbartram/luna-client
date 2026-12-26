import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.List;
import java.util.Properties;

import luna.ClientConfiguration;
import luna.ClientConfigurationFixture;

/**
 * Verifies the saved settings of the GPU renderer, {@code gpuRenderer}, {@code antiAliasing},
 * {@code removeColorBanding}, {@code detailedWater}, {@code farDrawDistance}, {@code skyColour} and {@code fogDepth}:
 * their defaults, what is refused, what is pulled into its range, and that they survive a save and a reload.
 */
public final class GpuSettingsTest {

    public static void main(String[] args) throws Exception {
        try (ClientConfigurationFixture fixture = ClientConfigurationFixture.install()) {
            defaults(fixture);
            accepted(fixture);
            refused(fixture);
            farDistances(fixture);
            skyColours(fixture);
            saved(fixture);
            savedFar(fixture);
        }
        System.out.println("GpuSettingsTest passed");
    }

    private static void defaults(ClientConfigurationFixture fixture) throws Exception {
        Properties file = ClientConfigurationFixture.read(fixture.path());
        check(!file.containsKey("gpuRenderer") && !file.containsKey("antiAliasing")
                && !file.containsKey("removeColorBanding") && !file.containsKey("detailedWater")
                && !file.containsKey("farDrawDistance")
                && !file.containsKey("skyColour") && !file.containsKey("fogDepth"), "the file has none of the keys");
        ClientSettings settings = ClientSettings.load();
        check(!settings.gpuRenderer && settings.antiAliasing == 4 && !new ClientSettings().gpuRenderer
                && new ClientSettings().antiAliasing == 4 && !settings.removeColorBanding
                && !new ClientSettings().removeColorBanding && !settings.detailedWater
                && !new ClientSettings().detailedWater, "a file without the keys loads the defaults");
        for (ClientSettings loaded : new ClientSettings[] {settings, new ClientSettings()})
            check(loaded.farDrawDistance == 0 && loaded.skyColour == 0x87b4dc && loaded.fogDepth == 10,
                    "no far draw distance, a day sky and ten tiles of fog are the defaults");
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
        check(load(fixture, "detailedWater", "true").bool("detailedWater")
                && !load(fixture, "detailedWater", "false").bool("detailedWater"), "both water values load");
    }

    private static void refused(ClientConfigurationFixture fixture) throws Exception {
        for (String value : new String[] {"1", "3", "5", "15", "17", "32", "-1", "-4", "x", "4x", "4.0", "", " "}) {
            String message = refusal(fixture, "antiAliasing", value);
            check(message.contains("Invalid client setting 'antiAliasing'"), "the message names the setting: " + message);
            check(value.isBlank() || message.contains("[0, 2, 4, 8, 16]"), "the message lists the values: " + message);
        }
        for (String key : new String[] {"gpuRenderer", "removeColorBanding", "detailedWater"})
            for (String value : new String[] {"yes", "1", ""})
                check(refusal(fixture, key, value).contains("Invalid client setting '" + key + "'"),
                        "the message names the setting " + key);
    }

    /** No number stops the client from starting, because each stands for one the slider has. */
    private static void farDistances(ClientConfigurationFixture fixture) throws Exception {
        String[][] distances = {{"0", "0"}, {"1", "0"}, {"55", "0"}, {"59", "0"}, {"60", "60"}, {"69", "60"}, {"70", "70"},
                {"100", "100"}, {"149", "140"}, {"150", "150"}, {"151", "150"}, {"999", "150"}, {"-1", "0"}, {"far", "0"},
                {"", "0"}, {"99999999999", "0"}};
        for (String[] distance : distances)
            check(load(fixture, "farDrawDistance", distance[0]).farDrawDistance() == Integer.parseInt(distance[1]),
                    "a far draw distance of '" + distance[0] + "' counts as " + distance[1]);
        String[][] depths = {{"0", "0"}, {"1", "1"}, {"30", "30"}, {"31", "30"}, {"99", "30"}, {"-5", "0"}, {"deep", "10"},
                {"", "10"}};
        for (String[] depth : depths)
            check(load(fixture, "fogDepth", depth[0]).fogDepth() == Integer.parseInt(depth[1]),
                    "a fog depth of '" + depth[0] + "' counts as " + depth[1]);
        check(load(fixture, "farDrawDistance", "150").integer("drawDistance", 0, 27) == 20,
                "the draw distance of the Display page is one of its own");
    }

    private static void skyColours(ClientConfigurationFixture fixture) throws Exception {
        Object[][] colours = {{"#000000", 0}, {"#FFFFFF", 0xffffff}, {"#87b4dc", 0x87b4dc}, {"#00000A", 10},
                {" #0a0B0c ", 0x0a0b0c}};
        for (Object[] colour : colours)
            check(load(fixture, "skyColour", (String) colour[0]).skyColour() == (int) colour[1], colour[0] + " loads");
        for (String value : new String[] {"87B4DC", "#87B4D", "#87B4DCF", "#87B4DG", "0x87B4DC", "blue", "#-1B4DC", "", " "})
            check(refusal(fixture, "skyColour", value).contains("Invalid client setting 'skyColour'"),
                    "the message names the setting for '" + value + "'");
        for (int rgb : new int[] {0, 10, 0x0a0b0c, 0x87b4dc, 0xffffff}) {
            String name = ClientConfiguration.colourName(rgb);
            check(name.matches("#[0-9A-F]{6}") && load(fixture, "skyColour", name).skyColour() == rgb, name + " is kept");
        }
        // as a player types it, where # could be taken for the start of a comment, and as the client saves it
        for (String line : new String[] {"skyColour=#12AB34", "skyColour = #12ab34", "skyColour=\\#12AB34"}) {
            Path file = fixture.directory().resolve("typed.properties");
            ClientConfigurationFixture.write(file, ClientConfigurationFixture.defaults());
            Files.writeString(file, line + System.lineSeparator(), StandardOpenOption.APPEND);
            check(ClientConfiguration.load(file).skyColour() == 0x12ab34, "a file with the line " + line + " loads");
        }
    }

    private static void savedFar(ClientConfigurationFixture fixture) throws Exception {
        ClientSettings settings = ClientSettings.load();
        int[][] choices = {{60, 0x000000, 0}, {150, 0x123abc, 30}, {0, 0xffffff, 1}};
        for (int[] choice : choices) {
            settings.farDrawDistance = choice[0];
            settings.skyColour = choice[1];
            settings.fogDepth = choice[2];
            settings.save();
            for (ClientSettings loaded : new ClientSettings[] {ClientSettings.load(), new ClientSettings()})
                check(loaded.farDrawDistance == choice[0] && loaded.skyColour == choice[1] && loaded.fogDepth == choice[2],
                        "the far draw distance, the sky and the fog survive a save: " + choice[0]);
            check(Files.readAllLines(fixture.path()).contains("skyColour=" + ClientConfiguration.colourName(choice[1])),
                    "the file has the colour as a player would type it");
            Properties file = ClientConfigurationFixture.read(fixture.path());
            check(file.getProperty("skyColour").equals(ClientConfiguration.colourName(choice[1]))
                    && file.getProperty("drawDistance").equals("20"), "the file has the colour's name and the old distance");
        }

        // changed in the file while the client runs, which then still has the values it saved last
        Properties typed = ClientConfigurationFixture.read(fixture.path());
        typed.setProperty("farDrawDistance", "85");
        typed.setProperty("skyColour", "#0b0c0d");
        typed.setProperty("fogDepth", "22");
        ClientConfigurationFixture.write(fixture.path(), typed);
        ClientSettings loaded = ClientSettings.load();
        check(loaded.farDrawDistance == 80 && loaded.skyColour == 0x0b0c0d && loaded.fogDepth == 22,
                "loading reads the file: " + loaded.farDrawDistance + ", " + loaded.skyColour + ", " + loaded.fogDepth);
    }

    private static void saved(ClientConfigurationFixture fixture) throws Exception {
        ClientSettings settings = ClientSettings.load();
        for (int samples : ClientConfiguration.ANTI_ALIASING_SAMPLES) {
            for (boolean renderer : new boolean[] {true, false}) {
                settings.gpuRenderer = renderer;
                settings.antiAliasing = samples;
                settings.removeColorBanding = !renderer;
                settings.detailedWater = renderer;
                settings.save();
                Properties file = ClientConfigurationFixture.read(fixture.path());
                check(file.getProperty("gpuRenderer").equals(String.valueOf(renderer))
                        && file.getProperty("antiAliasing").equals(String.valueOf(samples))
                        && file.getProperty("removeColorBanding").equals(String.valueOf(!renderer))
                        && file.getProperty("detailedWater").equals(String.valueOf(renderer)),
                        "all values are written");
                ClientSettings reloaded = ClientSettings.load();
                check(reloaded.gpuRenderer == renderer && reloaded.antiAliasing == samples
                                && reloaded.removeColorBanding == !renderer && reloaded.detailedWater == renderer,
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
