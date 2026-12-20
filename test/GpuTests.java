/**
 * What the fixtures that need a real GPU share: the switch that turns them on, and a thread like the game's to run on.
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
}
