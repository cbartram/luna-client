package luna;

import java.io.IOException;
import java.io.InputStream;
import java.io.Reader;
import java.io.StringReader;
import java.math.BigInteger;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.Set;

/**
 * Loads bundled defaults and the corresponding root settings before client services initialize.
 *
 * @author lare96
 */
public final class ClientConfiguration {

    /**
     * Largest world supersampling factor the {@code supersample} setting accepts.
     */
    public static final int MAX_SUPERSAMPLE = 4;
    /** How many colours the {@code xpDropsColour} setting chooses between. */
    public static final int XP_DROP_COLOURS = 9;
    /** The samples per pixel the {@code antiAliasing} setting accepts. 0 is off. */
    public static final List<Integer> ANTI_ALIASING_SAMPLES = List.of(0, 2, 4, 8, 16);
    /** The distances in tiles the {@code farDrawDistance} setting chooses between, besides 0 for off. */
    public static final int MIN_FAR_DRAW_DISTANCE = 60, MAX_FAR_DRAW_DISTANCE = 150, FAR_DRAW_DISTANCE_STEP = 10;
    /** The most tiles the {@code fogDepth} setting accepts. 0 is no fog. */
    public static final int MAX_FOG_DEPTH = 30;
    private static final Set<String> PREFERENCES = Set.of("clientSize", "width", "height", "coloredGameMessages",
            "targetFps", "renderThreads", "drawDistance", "showFps", "rememberUsername", "lastUsername", "stayLoggedIn",
            "loginMusicEnabled", "resizableScale", "supersample", "statusOrbs", "transparentChatbox", "modernSprites",
            "xpDrops", "groupXpDrops", "escClosesInterface", "shiftClickDrop", "tabKeybinds", "hideRoofs",
            "middleMouseCamera", "cameraZoom", "minimapZoom", "clickThroughChatbox", "chatboxShadow", "skillTooltips",
            "tintedHitsplats", "maxHitsplats", "targetHealth",
            "xpDropsPosition", "xpDropsSize", "xpDropsSpeed", "xpDropsColour", "xpDropsIcons", "playerAttackOptions",
            "npcAttackOptions", "brightness", "musicVolume", "soundVolume", "mouseButtons", "chatEffects",
            "splitPrivateChat", "windowMode", "maximized", "transparentSidePanel", "sidePanelHotkeyCloses",
            "gpuRenderer", "antiAliasing", "removeColorBanding", "detailedWater", "farDrawDistance", "skyColour",
            "fogDepth", "modernModels", "shiftClickWalk", "trueTile", "tileMarks", "objectMarks", "npcArea",
            "npcSouthWestTile", "npcOutline", "npcColour", "xpCounter", "xpProgressBar",
            "groundItemLabels", "groundItemMinValue", "groundItemValues", "groundItemColours", "groundItemBlue",
            "groundItemGreen", "groundItemOrange", "groundItemPink", "groundItemMenuColours");
    private static final int DEFAULT_FOG_DEPTH = 10;
    private static final String DEFAULT_MODERN_SPRITE_CACHE = "${user.home}/luna/osrs-cache";
    /**
     * The system property that installed copies of the client start with. An update replaces the folder they run from,
     * so their settings live in the player's home folder.
     */
    static final String INSTALLED_PROPERTY = "luna.installed";
    private static String selectedFile;
    private static ClientConfiguration current;

    private final Path path;
    private final Properties values;
    private final List<String> template;

    private ClientConfiguration(Path path, Properties values, String contents) {
        this.path = path;
        this.values = values;
        this.template = contents.lines().toList();
        values.putIfAbsent("rememberUsername", "false");
        values.putIfAbsent("stayLoggedIn", "true");
        values.putIfAbsent("lastUsername", "");
        values.putIfAbsent("loginMusicEnabled", "true");
        values.putIfAbsent("renderThreads", "auto");
        values.putIfAbsent("supersample", "1");
        values.putIfAbsent("gpuRenderer", "false");
        values.putIfAbsent("antiAliasing", "4");
        values.putIfAbsent("removeColorBanding", "false");
        values.putIfAbsent("detailedWater", "false");
        values.putIfAbsent("farDrawDistance", "0");
        values.putIfAbsent("skyColour", "#87B4DC");
        values.putIfAbsent("fogDepth", String.valueOf(DEFAULT_FOG_DEPTH));
        values.putIfAbsent("statusOrbs", "false");
        values.putIfAbsent("transparentChatbox", "false");
        values.putIfAbsent("modernSprites", "false");
        values.putIfAbsent("modernModels", "false");
        values.putIfAbsent("xpDrops", "true");
        values.putIfAbsent("groupXpDrops", "true");
        values.putIfAbsent("escClosesInterface", "true");
        values.putIfAbsent("shiftClickDrop", "false");
        values.putIfAbsent("shiftClickWalk", "false");
        values.putIfAbsent("tabKeybinds", TabKeybinds.DEFAULT);
        values.putIfAbsent("hideRoofs", "false");
        values.putIfAbsent("middleMouseCamera", "true");
        values.putIfAbsent("cameraZoom", "512");
        values.putIfAbsent("minimapZoom", "256");
        values.putIfAbsent("clickThroughChatbox", "false");
        values.putIfAbsent("chatboxShadow", "true");
        values.putIfAbsent("skillTooltips", "true");
        values.putIfAbsent("tintedHitsplats", "true");
        values.putIfAbsent("maxHitsplats", "1");
        values.putIfAbsent("targetHealth", "true");
        values.putIfAbsent("transparentSidePanel", "false");
        values.putIfAbsent("sidePanelHotkeyCloses", "false");
        values.putIfAbsent("xpDropsPosition", "0");
        values.putIfAbsent("xpDropsSize", "1");
        values.putIfAbsent("xpDropsSpeed", "1");
        values.putIfAbsent("xpDropsColour", "0");
        values.putIfAbsent("xpDropsIcons", "true");
        values.putIfAbsent("xpCounter", "0");
        values.putIfAbsent("xpProgressBar", "false");
        values.putIfAbsent("playerAttackOptions", "0");
        values.putIfAbsent("npcAttackOptions", "0");
        values.putIfAbsent("windowMode", "0");
        values.putIfAbsent("maximized", "false");
        values.putIfAbsent("trueTile", "false");
        values.putIfAbsent("tileMarks", "true");
        values.putIfAbsent("objectMarks", "true");
        values.putIfAbsent("npcArea", "true");
        values.putIfAbsent("npcSouthWestTile", "true");
        values.putIfAbsent("npcOutline", "false");
        values.putIfAbsent("npcColour", "#FFFF00");
        values.putIfAbsent("groundItemLabels", "true");
        values.putIfAbsent("groundItemMinValue", "0");
        values.putIfAbsent("groundItemValues", "false");
        values.putIfAbsent("groundItemColours", "0");
        values.putIfAbsent("groundItemBlue", "20000");
        values.putIfAbsent("groundItemGreen", "100000");
        values.putIfAbsent("groundItemOrange", "1000000");
        values.putIfAbsent("groundItemPink", "10000000");
        values.putIfAbsent("groundItemMenuColours", "true");
        validate();
    }

    /**
     * Chooses a complete profile before the first configuration consumer initializes.
     */
    public static synchronized void selectFile(String filename) {
        if (current != null) throw new IllegalStateException("Client configuration is already loaded.");
        selectedFile = filename;
    }

    /**
     * Returns the selected root file independently of startup arguments and system-property overrides.
     */
    public static synchronized ClientConfiguration get() {
        if (current == null) {
            if (selectedFile != null) {
                Path selected = Path.of(selectedFile);
                if (!selected.isAbsolute()) selected = rootDirectory().resolve(selected);
                current = load(selected);
            } else {
                try (InputStream bundled = ClientConfiguration.class.getClassLoader().getResourceAsStream("client.properties")) {
                    if (bundled == null) {
                        current = load(rootDirectory().resolve("client.properties"));
                    } else {
                        String contents = new String(bundled.readAllBytes(), StandardCharsets.UTF_8);
                        Properties defaults = parse(contents);
                        String filename = defaults.getProperty("settingsFile");
                        validateFilename(filename);
                        if (Boolean.getBoolean(INSTALLED_PROPERTY)) return current = installed(filename, defaults, contents);
                        Path external = rootDirectory().resolve(filename).toAbsolutePath().normalize();
                        current = Files.exists(external) ? load(external)
                                : new ClientConfiguration(external, defaults, contents);
                    }
                } catch (IOException exception) {
                    throw new IllegalArgumentException("Unable to read the bundled client.properties.", exception);
                }
            }
        }
        return current;
    }

    /**
     * Combines the bundled settings with the preferences a player saved, and writes the result back to
     * {@code luna/} in the home folder. Only preferences come from the saved file, so an update can bring another server
     * address, other login keys and new settings. A saved value that this version does not accept is left out, because an
     * installed client has no console to say why it does not start.
     */
    private static ClientConfiguration installed(String filename, Properties defaults, String contents) throws IOException {
        Path file = Path.of(System.getProperty("user.home"), "luna", filename).toAbsolutePath().normalize();
        ClientConfiguration configuration = new ClientConfiguration(file, defaults, contents);
        if (!Files.exists(file)) {
            Files.createDirectories(file.getParent());
            return configuration;
        }
        Map<String, String> preferences = new HashMap<>();
        try {
            Properties saved = parse(Files.readString(file, StandardCharsets.UTF_8));
            for (String key : PREFERENCES) {
                String value = saved.getProperty(key);
                if (value != null && accepts(file, defaults, contents, key, value)) preferences.put(key, value);
            }
            configuration.write(configuration.template, preferences);
        } catch (IOException | IllegalArgumentException exception) {
            System.err.println("Unable to bring " + file + " up to date: " + exception.getMessage());
            configuration.values.putAll(preferences);
        }
        return configuration;
    }

    /** Whether the bundled settings are still valid with one saved preference in them. */
    private static boolean accepts(Path file, Properties defaults, String contents, String key, String value) {
        Properties candidate = new Properties();
        candidate.putAll(defaults);
        candidate.setProperty(key, value);
        try {
            new ClientConfiguration(file, candidate, contents);
            return true;
        } catch (IllegalArgumentException exception) {
            return false;
        }
    }

    /**
     * Forgets the selected and loaded configuration so a regression fixture can select its own file.
     */
    static synchronized void reset() {
        current = null;
        selectedFile = null;
    }

    /**
     * Reads a complete configuration without changing the running client's selected profile.
     */
    public static ClientConfiguration load(Path file) {
        Path path = file.toAbsolutePath().normalize();
        String contents;
        Properties values;
        try {
            contents = Files.readString(path, StandardCharsets.UTF_8);
            values = parse(contents);
        } catch (IOException | IllegalArgumentException exception) {
            throw new IllegalArgumentException("Unable to read client configuration " + path
                    + ". Restore the properties file in the Luna client root folder.", exception);
        }
        return new ClientConfiguration(path, values, contents);
    }

    private static Properties parse(String contents) throws IOException {
        Properties values = new Properties();
        if (contents.startsWith("\uFEFF")) contents = contents.substring(1);
        try (Reader reader = new StringReader(contents)) {
            values.load(reader);
        }
        return values;
    }

    private static void validateFilename(String filename) {
        if (filename == null || !filename.matches("[A-Za-z0-9][A-Za-z0-9 ._()-]*\\.properties"))
            throw new IllegalArgumentException("Client setting 'settingsFile' must be a properties filename in the client root.");
    }

    /**
     * Finds source, build/libs, or distribution roots from the loaded executable rather than the working directory.
     */
    public static Path rootDirectory() {
        try {
            Path location = Path.of(ClientConfiguration.class.getProtectionDomain().getCodeSource().getLocation().toURI())
                    .toAbsolutePath().normalize();
            if (Files.isDirectory(location)) {
                for (Path directory = location; directory != null; directory = directory.getParent()) {
                    if (Files.isRegularFile(directory.resolve("build.gradle"))) return directory;
                }
                for (Path directory = location; directory != null; directory = directory.getParent()) {
                    if (Files.isRegularFile(directory.resolve("client.properties"))) return directory;
                }
                return location;
            }
            Path start = location.getParent();
            Path parent = start.getParent();
            if (start.getFileName() != null && start.getFileName().toString().equals("libs")
                    && parent != null && parent.getFileName() != null && parent.getFileName().toString().equals("build")
                    && parent.getParent() != null && Files.isRegularFile(parent.getParent().resolve("build.gradle")))
                return parent.getParent();
            if (start.getFileName() != null && start.getFileName().toString().equals("lib")
                    && parent != null && Files.isDirectory(parent.resolve("bin"))) return parent;
            return start;
        } catch (URISyntaxException | SecurityException exception) {
            throw new IllegalStateException("Unable to locate the Luna client root directory.", exception);
        }
    }

    public Path path() {
        return path;
    }

    public String string(String key) {
        String value = values.getProperty(key);
        if (value == null || value.isBlank()) throw invalid(key, "is required");
        return value.trim();
    }

    /**
     * Reads optional text without discarding spaces or rejecting an empty saved preference.
     */
    public String optionalString(String key, String fallback) {
        return values.getProperty(key, fallback);
    }

    /**
     * Reads the saved resizable interface scale, defaulting to the original size.
     */
    public int resizableScale() {
        return switch (optionalString("resizableScale", "100")) {
            case "125" -> 125;
            case "150" -> 150;
            default -> 100;
        };
    }

    public boolean bool(String key) {
        String value = string(key);
        if (value.equalsIgnoreCase("true")) return true;
        if (value.equalsIgnoreCase("false")) return false;
        throw invalid(key, "must be true or false");
    }

    /**
     * Reads a number that is pulled into its range instead of rejected, or the fallback when it is not a number, for
     * values the client saves by itself such as the zoom.
     */
    public int clampedInteger(String key, int minimum, int maximum, int fallback) {
        try {
            return Math.max(minimum, Math.min(maximum, Integer.parseInt(optionalString(key, "").trim())));
        } catch (NumberFormatException exception) {
            return fallback;
        }
    }

    public int integer(String key, int minimum, int maximum) {
        try {
            int value = Integer.parseInt(string(key));
            if (value >= minimum && value <= maximum) return value;
        } catch (NumberFormatException exception) {
            // The error names the setting without echoing its contents.
        }
        throw invalid(key, "must be between " + minimum + " and " + maximum);
    }

    /**
     * Returns the configured raster thread count, or {@code -1} when set to {@code auto}.
     */
    public int renderThreads(int maximum) {
        String value = string("renderThreads");
        if (value.equalsIgnoreCase("auto")) return -1;
        try {
            int parsed = Integer.parseInt(value);
            if (parsed >= 0 && parsed <= maximum) return parsed;
        } catch (NumberFormatException exception) {
            // The error names the setting without echoing its contents.
        }
        throw invalid("renderThreads", "must be auto or an integer between 0 and " + maximum);
    }

    /**
     * The samples per pixel the GPU renderer smooths edges with, one of {@link #ANTI_ALIASING_SAMPLES}.
     */
    public int antiAliasing() {
        try {
            int samples = Integer.parseInt(string("antiAliasing"));
            if (ANTI_ALIASING_SAMPLES.contains(samples)) return samples;
        } catch (NumberFormatException exception) {
            // The error names the setting without echoing its contents.
        }
        throw invalid("antiAliasing", "must be one of " + ANTI_ALIASING_SAMPLES);
    }

    /**
     * How many tiles around the camera the GPU renderer draws in the resizable layout: 0 for off, or a multiple of
     * {@link #FAR_DRAW_DISTANCE_STEP} from {@link #MIN_FAR_DRAW_DISTANCE} to {@link #MAX_FAR_DRAW_DISTANCE}. A saved
     * number between those counts as the one below it, one above them as the highest, and anything else as off.
     */
    public int farDrawDistance() {
        int tiles = clampedInteger("farDrawDistance", 0, MAX_FAR_DRAW_DISTANCE, 0);
        return tiles < MIN_FAR_DRAW_DISTANCE ? 0 : tiles - tiles % FAR_DRAW_DISTANCE_STEP;
    }

    /**
     * The colour behind the world as 0xRRGGBB, which the settings file holds in the form of {@link #colourName}.
     */
    public int skyColour() {
        return colour("skyColour");
    }

    /**
     * The colour of the highlights of marked NPCs as 0xRRGGBB.
     */
    public int npcColour() {
        return colour("npcColour");
    }

    private int colour(String key) {
        String value = string(key);
        if (!value.matches("#[0-9A-Fa-f]{6}")) throw invalid(key, "must be a colour such as #87B4DC");
        return Integer.parseInt(value.substring(1), 16);
    }

    /**
     * Writes 0xRRGGBB as {@code #RRGGBB}, the form colours have in the settings file.
     */
    public static String colourName(int rgb) {
        return "#" + Integer.toHexString(1 << 24 | rgb & 0xffffff).substring(1).toUpperCase(Locale.ROOT);
    }

    /**
     * Over how many tiles the far end of the world fades into the sky colour, from 0 for no fog to
     * {@link #MAX_FOG_DEPTH}. A number outside of that range is pulled into it.
     */
    public int fogDepth() {
        return clampedInteger("fogDepth", 0, MAX_FOG_DEPTH, DEFAULT_FOG_DEPTH);
    }

    /**
     * The key that opens each side tab, see {@link TabKeybinds#parse}.
     */
    public TabKeybinds tabKeybinds() {
        try {
            return TabKeybinds.parse(string("tabKeybinds"));
        } catch (IllegalArgumentException exception) {
            throw invalid("tabKeybinds", "must be none or list one key per tab (0 to 13), such as 0:F1,3:Q; W, A, S and D are taken");
        }
    }

    public BigInteger rsaModulus() {
        return publicInteger("rsaModulus");
    }

    public BigInteger rsaExponent() {
        return publicInteger("rsaExponent");
    }

    /**
     * Expands the operating-system home directory while keeping settings outside the game cache.
     */
    public Path cacheDirectory() {
        String configured = string("cacheDirectory").replace("${user.home}", System.getProperty("user.home"));
        try {
            Path cache = Path.of(configured);
            if (!cache.isAbsolute()) cache = path.getParent().resolve(cache);
            cache = cache.toAbsolutePath().normalize();
            if (cache.getParent() == null || !cache.endsWith(Path.of("luna", "cache")))
                throw invalid("cacheDirectory", "must end in luna/cache for the verified cache installer");
            return cache;
        } catch (InvalidPathException exception) {
            throw invalid("cacheDirectory", "must contain a valid filesystem path ending in luna/cache");
        }
    }

    /**
     * The folder of a newer game cache ({@code main_file_cache.dat2} and its {@code .idx} files) whose interface art
     * and models the client can draw instead of its own. Only read, never written. A relative path is resolved against the
     * folder of this configuration file.
     */
    public Path modernSpriteCache() {
        String configured = optionalString("modernSpriteCache", "").trim();
        if (configured.isEmpty()) configured = DEFAULT_MODERN_SPRITE_CACHE;
        configured = configured.replace("${user.home}", System.getProperty("user.home", ""));
        try {
            Path cache = Path.of(configured);
            if (!cache.isAbsolute()) cache = path.getParent().resolve(cache);
            return cache.toAbsolutePath().normalize();
        } catch (InvalidPathException exception) {
            throw invalid("modernSpriteCache", "must contain a valid filesystem path");
        }
    }

    /**
     * Updates only mutable preferences, preserving connection keys, RSA values, comments and unrelated entries.
     */
    public synchronized void savePreferences(Map<String, String> preferences) throws IOException {
        if (!PREFERENCES.containsAll(preferences.keySet()))
            throw new IllegalArgumentException("Only client preferences may be saved automatically.");
        write(Files.exists(path) ? Files.readAllLines(path, StandardCharsets.UTF_8) : template, preferences);
    }

    /** Writes the lines to the settings file with the values of the given preferences in place of their own. */
    private void write(List<String> lines, Map<String, String> preferences) throws IOException {
        List<String> updated = new ArrayList<>();
        Set<String> remaining = new HashSet<>(preferences.keySet());
        for (int index = 0; index < lines.size(); index++) {
            String line = lines.get(index);
            int first = index;
            boolean comment = line.stripLeading().startsWith("#") || line.stripLeading().startsWith("!");
            while (!comment && continued(line) && index + 1 < lines.size()) line = lines.get(++index);
            List<String> block = lines.subList(first, index + 1);
            Properties property = parse(String.join("\n", block));
            String key = property.size() == 1 ? property.stringPropertyNames().iterator().next() : null;
            if (key != null && preferences.containsKey(key)) {
                if (remaining.remove(key)) updated.add(preferenceLine(key, preferences.get(key)));
            } else {
                updated.addAll(block);
            }
        }
        remaining.stream().sorted().forEach(key -> updated.add(preferenceLine(key, preferences.get(key))));
        Path temporary = Files.createTempFile(path.getParent(), ".client-settings-", ".properties");
        try {
            Files.write(temporary, updated, StandardCharsets.UTF_8);
            load(temporary);
            try {
                Files.move(temporary, path, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException exception) {
                Files.move(temporary, path, StandardCopyOption.REPLACE_EXISTING);
            }
            values.putAll(preferences);
        } finally {
            Files.deleteIfExists(temporary);
        }
    }

    private static String preferenceLine(String key, String value) {
        StringBuilder output = new StringBuilder(key).append('=');
        for (int index = 0; index < value.length(); index++) {
            char character = value.charAt(index);
            switch (character) {
                case '\\' -> output.append("\\\\");
                case '\n' -> output.append("\\n");
                case '\r' -> output.append("\\r");
                case '\t' -> output.append("\\t");
                case '\f' -> output.append("\\f");
                case '=', ':' -> output.append('\\').append(character);
                case ' ' -> output.append(index == 0 ? "\\ " : " ");
                default -> output.append(character);
            }
        }
        return output.toString();
    }

    private static boolean continued(String line) {
        int backslashes = 0;
        for (int index = line.length() - 1; index >= 0 && line.charAt(index) == '\\'; index--) backslashes++;
        return backslashes % 2 != 0;
    }

    private BigInteger publicInteger(String key) {
        try {
            BigInteger value = new BigInteger(optionalString(key, "").trim());
            if (value.compareTo(BigInteger.ONE) > 0) return value;
        } catch (NumberFormatException exception) {
            // RSA contents are never included in diagnostic messages.
        }
        throw invalid(key, "must contain the server's positive public RSA value, from its data/net/rsa/rsapub.json");
    }

    private IllegalArgumentException invalid(String key, String requirement) {
        return new IllegalArgumentException("Invalid client setting '" + key + "' in " + path + ": " + requirement);
    }

    private void validate() {
        try {
            validateFilename(string("settingsFile"));
        } catch (IllegalArgumentException exception) {
            throw invalid("settingsFile", "must be a properties filename in the client root");
        }
        string("clientName");
        string("connectHost");
        bool("rememberUsername");
        bool("stayLoggedIn");
        bool("loginMusicEnabled");
        if (!LoginPreferences.validUsername(optionalString("lastUsername", "")))
            throw invalid("lastUsername", "must contain at most twelve valid login characters");
        for (String key : List.of("connectPort", "jaggrabPort", "httpPort")) integer(key, 1, 65535);
        int offset = integer("portOffset", 0, 65534);
        if ((long) integer("connectPort", 1, 65535) + offset > 65535
                || (long) integer("httpPort", 1, 65535) + offset > 65535)
            throw invalid("portOffset", "must keep effective ports at or below 65535");
        integer("world", 0, 65535);
        integer("cacheStoreId", 0, 255);
        for (String key : List.of("members", "lowMemory", "debug", "rsaEnabled", "coloredGameMessages", "showFps",
                "graphicsD3d", "graphicsOpenGl", "graphicsNoDraw", "statusOrbs", "transparentChatbox", "modernSprites",
                "xpDrops", "groupXpDrops", "escClosesInterface", "shiftClickDrop", "hideRoofs", "middleMouseCamera",
                "clickThroughChatbox", "chatboxShadow", "skillTooltips", "xpDropsIcons", "maximized",
                "transparentSidePanel", "sidePanelHotkeyCloses", "gpuRenderer", "removeColorBanding", "detailedWater",
                "modernModels", "shiftClickWalk", "trueTile", "tileMarks", "objectMarks", "npcArea", "npcSouthWestTile",
                "npcOutline", "xpProgressBar", "groundItemLabels", "groundItemValues",
                "groundItemMenuColours"))
            bool(key);
        integer("groundItemMinValue", 0, Integer.MAX_VALUE);
        integer("groundItemColours", 0, 3);
        for (String key : List.of("groundItemBlue", "groundItemGreen", "groundItemOrange", "groundItemPink"))
            integer(key, 0, Integer.MAX_VALUE);
        bool("tintedHitsplats");
        bool("targetHealth");
        integer("maxHitsplats", 0, 2);
        tabKeybinds();
        for (String key : List.of("xpDropsPosition", "xpDropsSize", "xpDropsSpeed")) integer(key, 0, 2);
        integer("xpDropsColour", 0, XP_DROP_COLOURS - 1);
        integer("xpCounter", 0, 3);
        for (String key : List.of("playerAttackOptions", "npcAttackOptions")) integer(key, 0, 3);
        if (bool("rsaEnabled")) {
            BigInteger modulus = rsaModulus();
            BigInteger exponent = rsaExponent();
            if (!modulus.testBit(0) || !exponent.testBit(0) || exponent.compareTo(modulus) >= 0)
                throw invalid("rsaModulus/rsaExponent", "must be an odd public modulus and an odd exponent below it");
        }
        cacheDirectory();
        integer("clientSize", 0, 1);
        integer("windowMode", 0, 2);
        for (String key : List.of("width", "defaultWidth")) integer(key, 765, 32768);
        for (String key : List.of("height", "defaultHeight")) integer(key, 503, 32768);
        integer("targetFps", 1, 1000);
        renderThreads(16);
        integer("supersample", 1, MAX_SUPERSAMPLE);
        antiAliasing();
        skyColour();
        npcColour();
        integer("drawDistance", 0, 27);
        integer("brightness", 1, 4);
        integer("musicVolume", 0, 4);
        integer("soundVolume", 0, 4);
        for (String key : List.of("mouseButtons", "chatEffects", "splitPrivateChat", "bankInsertMode")) integer(key, 0, 1);
        integer("publicChatMode", 0, 3);
        integer("privateChatMode", 0, 2);
        integer("tradeChatMode", 0, 2);
    }
}
