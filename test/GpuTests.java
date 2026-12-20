import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Path;

import javax.imageio.ImageIO;

/**
 * What the fixtures that need a real GPU share: the switch that turns them on, a thread like the game's to run on, and
 * the pictures they leave behind.
 */
final class GpuTests {

    private static final String SWITCH = "LUNA_GPU_TEST";

    private GpuTests() {
    }

    /** Work that may throw anything. */
    interface Work {
        void run() throws Exception;
    }

    /**
     * Runs the work only if the environment variable {@code LUNA_GPU_TEST} is 1, and otherwise prints how to turn it on.
     * OpenGL is used on the thread the client uses it on: a plain one of the lowest priority, as
     * {@code JagApplet.startThread} makes the game's, and neither the main thread nor AWT's.
     *
     * @return whether the work ran. A failure in it is thrown.
     */
    static boolean run(String fixture, Work work) throws Exception {
        if (!"1".equals(System.getenv(SWITCH))) {
            System.out.println(fixture + " skipped, set " + SWITCH + "=1 to run it on this computer's GPU");
            return false;
        }
        Throwable[] failure = new Throwable[1];
        Thread thread = new Thread(() -> {
            try {
                work.run();
            } catch (Throwable thrown) {
                failure[0] = thrown;
            }
        }, "game thread of " + fixture);
        thread.setPriority(Thread.MIN_PRIORITY);
        thread.start();
        thread.join();
        if (failure[0] instanceof Error error) throw error;
        if (failure[0] instanceof Exception exception) throw exception;
        return true;
    }

    /** The largest difference between two colours in any of the three channels. */
    static int distance(int first, int second) {
        int red = Math.abs((first >> 16 & 0xff) - (second >> 16 & 0xff));
        int green = Math.abs((first >> 8 & 0xff) - (second >> 8 & 0xff));
        int blue = Math.abs((first & 0xff) - (second & 0xff));
        return Math.max(red, Math.max(green, blue));
    }

    /**
     * Saves the software picture, the GPU picture and one of the differences, where a pixel is dark grey if both agree,
     * blue if they are within {@code tolerance} per channel, and red if they are further apart.
     */
    static void save(Path folder, String name, int[] software, int[] gpu, int width, int tolerance) throws IOException {
        int[] differences = new int[software.length];
        for (int index = 0; index < differences.length; index++) {
            int distance = distance(software[index], gpu[index]);
            int grey = ((software[index] >> 16 & 0xff) + (software[index] >> 8 & 0xff) + (software[index] & 0xff)) / 12;
            differences[index] = distance == 0 ? grey * 0x010101 : distance <= tolerance ? 0x3070ff : 0xff2020;
        }
        save(folder, name + "-software", software, width);
        save(folder, name + "-gpu", gpu, width);
        save(folder, name + "-differences", differences, width);
    }

    /** Saves one picture as a PNG file. */
    static void save(Path folder, String name, int[] pixels, int width) throws IOException {
        int height = pixels.length / width;
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        image.setRGB(0, 0, width, height, pixels, 0, width);
        ImageIO.write(image, "png", folder.resolve(name + ".png").toFile());
    }
}
