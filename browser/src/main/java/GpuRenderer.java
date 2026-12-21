/**
 * Keeps the world in software, because the browser client has no GPU renderer.
 */
final class GpuRenderer {

    private GpuRenderer() {
    }

    static boolean available() {
        return false;
    }

    static String status() {
        return "The GPU renderer needs the desktop client.";
    }

    static int samplesInUse() {
        return 0;
    }

    static String rendererInUse() {
        return "off";
    }

    static int trianglesDrawn() {
        return 0;
    }

    static void prepareFrame(boolean wanted) {
    }

    static boolean render(int[] target, int width, int height, int samples, boolean removeBanding, GpuCamera camera,
            Runnable worldPass) {
        return false;
    }

    static boolean begin(int width, int height, int samples, boolean removeBanding, GpuCamera camera) {
        return false;
    }

    static boolean gouraud(int yA, int yB, int yC, int xA, int xB, int xC, int cA, int cB, int cC) {
        return false;
    }

    static boolean flat(int yA, int yB, int yC, int xA, int xB, int xC, int rgb) {
        return false;
    }

    static boolean texture(int yA, int yB, int yC, int xA, int xB, int xC, int cA, int cB, int cC,
            int pX, int mX, int nX, int pY, int mY, int nY, int pZ, int mZ, int nZ, int texture) {
        return false;
    }

    static void end(int[] target) {
    }

    static void abort() {
    }

    static void disable(String reason) {
    }

    static void release() {
    }

    static String takeNotice() {
        return null;
    }

    static void textureChanged(int id) {
    }

    static void paletteChanged() {
    }

    static void setFarRing(FarRing ring) {
    }

    static void shutdown() {
    }
}
