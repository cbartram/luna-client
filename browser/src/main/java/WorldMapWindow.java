/**
 * The browser has no windows of its own, so the world map cannot pop out there. {@link #supported()} is false and
 * {@link WorldMap} never builds one; the other methods only match the desktop class.
 */
final class WorldMapWindow {
    static boolean supported() {
        return false;
    }

    WorldMapWindow(WorldMapView.Area[] areas, int zoom) {
        throw new UnsupportedOperationException("The world map pops out only in the desktop client");
    }

    boolean isOpen() {
        return false;
    }

    boolean focused() {
        return false;
    }

    void toFront() {
    }

    void close() {
    }

    void setPlayer(double tileX, double tileY) {
    }

    long sourcePixels() {
        return 0;
    }

    void update(WorldMapCache cache) {
    }
}
