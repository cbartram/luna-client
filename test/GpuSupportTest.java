import java.util.Locale;
import java.util.Random;

/**
 * Verifies which drivers {@link GpuSupport} lets the GPU renderer run on, and that its reasons name the cause.
 */
public final class GpuSupportTest {

    private static final String WINDOWS = "Windows 11";
    private static final String LINUX = "Linux";
    private static final String NVIDIA = "NVIDIA Corporation";
    private static final String RTX = "NVIDIA GeForce RTX 4090/PCIe/SSE2";
    private static final String NVIDIA_VERSION = "3.3.0 NVIDIA 621.47";
    private static final int LONGEST_REASON = 100;

    /** Vendor, renderer, version, operating system, level, and text the reason has to contain. */
    private static final String[][] DRIVERS = {
            {NVIDIA, RTX, NVIDIA_VERSION, WINDOWS, "SUPPORTED", "supported"},
            {NVIDIA, RTX, NVIDIA_VERSION, LINUX, "SUPPORTED", "supported"},
            {NVIDIA, RTX, "4.0.0 NVIDIA 300.00", WINDOWS, "SUPPORTED", "supported"},
            {NVIDIA, RTX, "4.6.0 NVIDIA 621.47", WINDOWS, "SUPPORTED", "supported"},
            {" " + NVIDIA + " ", RTX, "10.0", WINDOWS, "SUPPORTED", "supported"},
            {NVIDIA, RTX, NVIDIA_VERSION, "Linux on a Mac", "SUPPORTED", "supported"},

            {NVIDIA, RTX, "4.1 NVIDIA", "Mac OS X", "UNSUPPORTED", "macOS"},
            {"Apple", "Apple M1", "4.1 Metal - 83", "macOS", "UNSUPPORTED", "macOS"},
            {"Apple", "Apple M1", "4.1 Metal - 83", "Darwin", "UNSUPPORTED", "macOS"},
            {null, null, null, "Mac OS X", "UNSUPPORTED", "macOS"},

            {null, RTX, NVIDIA_VERSION, WINDOWS, "UNSUPPORTED", "which GPU"},
            {NVIDIA, null, NVIDIA_VERSION, WINDOWS, "UNSUPPORTED", "which GPU"},
            {NVIDIA, RTX, null, WINDOWS, "UNSUPPORTED", "which version"},
            {NVIDIA, RTX, NVIDIA_VERSION, null, "UNSUPPORTED", "operating system"},
            {"", RTX, NVIDIA_VERSION, WINDOWS, "UNSUPPORTED", "which GPU"},
            {NVIDIA, "  ", NVIDIA_VERSION, WINDOWS, "UNSUPPORTED", "which GPU"},
            {NVIDIA, RTX, "", WINDOWS, "UNSUPPORTED", "which version"},
            {NVIDIA, RTX, NVIDIA_VERSION, "", "UNSUPPORTED", "operating system"},
            {NVIDIA, RTX, "four point six", WINDOWS, "UNSUPPORTED", "which version"},
            {NVIDIA, RTX, "99999999999999999999.1", WINDOWS, "UNSUPPORTED", "which version"},
            {"Qualcomm", "Adreno (TM) 740", "OpenGL ES 3.2 V@0676.0", LINUX, "UNSUPPORTED", "OpenGL ES"},
            {NVIDIA, RTX, "OpenGL ES-CM 4.6", WINDOWS, "UNSUPPORTED", "OpenGL ES"},
            {NVIDIA, "GeForce 8400", "3.1.0 NVIDIA 100.00", WINDOWS, "UNSUPPORTED",
                    "Needs OpenGL 3.3, this driver has 3.1"},
            {NVIDIA, "GeForce 8400", "3.2.0 NVIDIA 340.00", WINDOWS, "UNSUPPORTED",
                    "Needs OpenGL 3.3, this driver has 3.2"},
            {"Intel", "Intel(R) HD Graphics", "2.9 - Build 9.17.10", WINDOWS, "UNSUPPORTED", "this driver has 2.9"},

            {"Mesa", "llvmpipe (LLVM 17.0.6, 256 bits)", "4.5 (Core Profile) Mesa 24.0.5", LINUX, "UNSUPPORTED",
                    "processor"},
            {"Mesa", "softpipe", "3.3 (Core Profile) Mesa 24.0.5", LINUX, "UNSUPPORTED", "processor"},
            {"Google Inc.", "Google SwiftShader", "4.6", LINUX, "UNSUPPORTED", "processor"},
            {"Microsoft Corporation", "GDI Generic", "3.3", WINDOWS, "UNSUPPORTED", "processor"},
            {"Microsoft Corporation", "D3D12 (Microsoft Basic Render Driver)", "4.6", WINDOWS, "UNSUPPORTED",
                    "processor"},
            {NVIDIA, "llvmpipe", "4.6", LINUX, "UNSUPPORTED", "processor"},
            {"Microsoft Corporation", "GDI Generic", "1.1.0", WINDOWS, "UNSUPPORTED", "this driver has 1.1"},

            {"ATI Technologies Inc.", "AMD Radeon RX 7900 XTX", "4.6.0 Core Profile Context 24.1", WINDOWS, "UNTESTED",
                    "Not tested"},
            {"AMD", "AMD Radeon RX 6600 (radeonsi)", "4.6 (Core Profile) Mesa 24.0.5", LINUX, "UNTESTED", "Not tested"},
            {"Intel", "Intel(R) Arc(TM) A770 Graphics", "3.3.0 - Build 31.0", WINDOWS, "UNTESTED", "Not tested"},
            {"nouveau", "NV167", "4.3 (Core Profile) Mesa 24.0.5", LINUX, "UNTESTED", "Not tested"},
            {"Mesa", "zink Vulkan 1.3 (NVIDIA GeForce RTX 4090)", "4.6 (Core Profile) Mesa 24.0.5", LINUX, "UNTESTED",
                    "Not tested"},
            {"NVIDIA", "NV167", "4.3 (Core Profile) Mesa 24.0.5", LINUX, "UNTESTED", "Not tested"},
            {NVIDIA + " through Mesa", RTX, "4.6 (Core Profile) Mesa 24.0.5", LINUX, "UNTESTED", "Not tested"},
            {"Makers of llvmpipe", "Some GPU", "4.6", LINUX, "UNTESTED", "Not tested"},
            {"Microsoft Corporation", "D3D12 (NVIDIA GeForce RTX 4090)", "4.6 (Core Profile) Mesa 24.0.5", WINDOWS,
                    "UNTESTED", "Not tested"},
    };

    public static void main(String[] args) {
        Locale previous = Locale.getDefault();
        try {
            // Turkish turns an upper case I into a letter that is not i.
            for (Locale locale : new Locale[] {previous, Locale.forLanguageTag("tr-TR")}) {
                Locale.setDefault(locale);
                drivers();
            }
        } finally {
            Locale.setDefault(previous);
        }
        anyInput();
        System.out.println("GpuSupportTest passed");
    }

    private static void drivers() {
        for (String[] driver : DRIVERS) {
            for (int letters = 0; letters < 3; letters++) {
                String[] strings = new String[4];
                for (int index = 0; index < 4; index++)
                    strings[index] = driver[index] == null || letters == 0 ? driver[index]
                            : letters == 1 ? driver[index].toUpperCase(Locale.ROOT) : driver[index].toLowerCase(Locale.ROOT);
                GpuSupport.Verdict verdict = classify(strings);
                check(verdict.level() == GpuSupport.Level.valueOf(driver[4]) && verdict.reason().contains(driver[5]),
                        String.join(" | ", java.util.Arrays.copyOf(strings, 4, String[].class)) + " gave " + verdict);
            }
        }
    }

    private static void anyInput() {
        String[] parts = {null, "", " ", ".", "3.", ".3", "3.3", "-1.-1", "\0", "\u0663.\u0663", "\ud800", NVIDIA, RTX,
                NVIDIA_VERSION, WINDOWS, "OpenGL ES", "x".repeat(10_000), "9".repeat(50) + ".9"};
        for (String vendor : parts)
            for (String renderer : parts)
                for (String version : parts)
                    for (String system : parts) classify(vendor, renderer, version, system);
        long start = System.nanoTime();
        classify(NVIDIA, RTX, "9".repeat(1_000_000), WINDOWS);
        check(System.nanoTime() - start < 5_000_000_000L, "a very long number does not hold up the client");
        Random random = new Random(377);
        for (int round = 0; round < 20_000; round++) {
            String[] strings = new String[4];
            for (int index = 0; index < 4; index++) {
                char[] letters = new char[random.nextInt(12)];
                for (int letter = 0; letter < letters.length; letter++)
                    letters[letter] = (char) (random.nextBoolean() ? ' ' + random.nextInt(95) : random.nextInt(0x10000));
                strings[index] = new String(letters);
            }
            classify(strings);
        }
    }

    private static GpuSupport.Verdict classify(String... strings) {
        GpuSupport.Verdict verdict = GpuSupport.classify(strings[0], strings[1], strings[2], strings[3]);
        check(verdict != null && verdict.level() != null, "every input gets a level");
        String reason = verdict.reason();
        check(reason.endsWith(".") && reason.length() <= LONGEST_REASON && reason.equals(reason.strip()),
                "the reason is one short sentence: " + reason);
        return verdict;
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
