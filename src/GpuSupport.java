import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Decides from the strings OpenGL reports whether the GPU renderer may run.
 */
final class GpuSupport {

    /** Whether the GPU renderer runs, runs without having been tested on this kind of GPU, or does not run. */
    enum Level { SUPPORTED, UNTESTED, UNSUPPORTED }

    /** The level, and one short sentence for the settings page. */
    record Verdict(Level level, String reason) { }

    /** The vendors, in lower case, whose own drivers the renderer was tested with. */
    private static final List<String> SUPPORTED_VENDORS = List.of("nvidia corporation");
    /** Parts of the renderer string, in lower case, that name OpenGL drawing on the processor. */
    private static final List<String> SOFTWARE_RENDERERS = List.of("llvmpipe", "softpipe", "swiftshader", "gdi generic",
            "microsoft basic render driver");
    private static final int MAJOR = 3;
    private static final int MINOR = 3;
    /** Two numbers short enough for an int. A longer number is not a version. */
    private static final Pattern VERSION = Pattern.compile("(?<!\\d)(\\d{1,9})\\.(\\d{1,9})");

    private GpuSupport() {
    }

    /**
     * Classifies a driver. No argument makes it throw.
     *
     * @param vendor what OpenGL reports as {@code GL_VENDOR}, or null.
     * @param renderer what it reports as {@code GL_RENDERER}, or null.
     * @param version what it reports as {@code GL_VERSION}, or null.
     * @param osName the system property {@code os.name}, or null.
     */
    static Verdict classify(String vendor, String renderer, String version, String osName) {
        String system = normalize(osName);
        if (system.startsWith("mac") || system.startsWith("darwin"))
            return unsupported("The GPU renderer does not work on macOS.");
        if (system.isEmpty()) return unsupported("The operating system is unknown.");
        String maker = normalize(vendor);
        String gpu = normalize(renderer);
        if (maker.isEmpty() || gpu.isEmpty()) return unsupported("The graphics driver does not say which GPU it is for.");
        String problem = versionProblem(normalize(version));
        if (problem != null) return unsupported(problem);
        if (SOFTWARE_RENDERERS.stream().anyMatch(gpu::contains))
            return unsupported("No graphics driver for a GPU was found, only OpenGL that runs on the processor.");
        if (SUPPORTED_VENDORS.contains(maker)) return new Verdict(Level.SUPPORTED, "This GPU is supported.");
        return new Verdict(Level.UNTESTED, "Not tested with this GPU and driver, so the picture may have errors.");
    }

    /**
     * Says what is wrong with a version such as {@code 3.3.0 NVIDIA 621.47}, or returns null if it is new enough.
     */
    private static String versionProblem(String version) {
        String needed = "Needs OpenGL " + MAJOR + "." + MINOR;
        if (version.contains("opengl es")) return needed + ", this driver only has OpenGL ES.";
        Matcher matcher = VERSION.matcher(version);
        if (!matcher.find()) return needed + ", and the graphics driver does not say which version it has.";
        int major = Integer.parseInt(matcher.group(1));
        int minor = Integer.parseInt(matcher.group(2));
        if (major > MAJOR || major == MAJOR && minor >= MINOR) return null;
        return needed + ", this driver has " + major + "." + minor + ".";
    }

    private static String normalize(String value) {
        return value == null ? "" : value.strip().toLowerCase(Locale.ROOT);
    }

    private static Verdict unsupported(String reason) {
        return new Verdict(Level.UNSUPPORTED, reason);
    }
}
