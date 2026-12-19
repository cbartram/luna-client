import java.nio.ByteBuffer;
import java.util.Locale;

import org.lwjgl.Version;
import org.lwjgl.system.Library;
import org.lwjgl.system.MemoryUtil;

/**
 * Verifies that LWJGL finds and loads its native library, from the Gradle classpath or out of the packed
 * {@code luna-dev.jar}. Needs no GPU and no window.
 */
public final class LwjglNativesTest {

    private static final int BYTES = 4096;

    public static void main(String[] args) {
        String platform = platform();
        if (platform == null) {
            System.out.println("LwjglNativesTest skipped, the client has no natives for " + System.getProperty("os.name")
                    + " on " + System.getProperty("os.arch"));
            return;
        }
        packaged(platform);
        memory();
        System.out.println("LwjglNativesTest passed with LWJGL " + Version.getVersion() + " from "
                + Library.class.getProtectionDomain().getCodeSource().getLocation());
    }

    private static String platform() {
        String architecture = System.getProperty("os.arch").toLowerCase(Locale.ROOT);
        if (!architecture.equals("amd64") && !architecture.equals("x86_64")) return null;
        String system = System.getProperty("os.name").toLowerCase(Locale.ROOT);
        return system.startsWith("windows") ? "windows" : system.startsWith("linux") ? "linux" : null;
    }

    private static void packaged(String platform) {
        String[] natives = platform.equals("windows")
                ? new String[] {"lwjgl.dll", "opengl/lwjgl_opengl.dll", "glfw/glfw.dll"}
                : new String[] {"liblwjgl.so", "opengl/liblwjgl_opengl.so", "glfw/libglfw.so"};
        for (String name : natives) {
            String path = platform + "/x64/org/lwjgl/" + name;
            check(LwjglNativesTest.class.getClassLoader().getResource(path) != null, path + " is on the classpath");
        }
    }

    private static void memory() {
        Library.initialize();
        ByteBuffer buffer = MemoryUtil.memAlloc(BYTES);
        try {
            check(buffer.isDirect() && buffer.remaining() == BYTES, "native memory of the requested size is allocated");
            for (int index = 0; index < BYTES; index++) buffer.put(index, (byte) (index * 31));
            for (int index = 0; index < BYTES; index++)
                check(buffer.get(index) == (byte) (index * 31), "native memory keeps byte " + index);
        } finally {
            MemoryUtil.memFree(buffer);
        }
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
