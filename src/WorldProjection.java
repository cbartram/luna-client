/**
 * The camera of one frame, for drawing shapes that lie in the world over the finished picture of it.
 * <p>
 * Positions are the client's: 128 units a tile, counted from the south west corner of the loaded scene, with heights that
 * get smaller upwards. The maths is that of {@link Model#render} and {@link SceneGraph} without their rounding to whole
 * units and pixels, so a shape lies on the ground it marks and glides with the camera instead of jumping from pixel to
 * pixel.
 */
final class WorldProjection {
    /** Nothing closer to the camera than this is drawn, as in the scene. */
    static final double NEAR = 50;
    /** The client's sines and cosines are whole numbers, with this for 1. */
    private static final double TRIG_ONE = 65536;

    private double cameraX, cameraHeight, cameraY;
    private double sinPitch, cosPitch, sinYaw, cosYaw;
    private double centreX, centreY, scale;
    /** The point last given to {@link #turn}, seen from the camera: to the right, downwards and into the picture. */
    private double right, down, depth;

    /**
     * Takes over the camera of a frame.
     *
     * @param pitch   how far the camera looks down, in 2048ths of a turn
     * @param yaw     where the camera looks, in 2048ths of a turn
     * @param centreX the middle of the game view in its own pixels
     * @param scale   see {@link SceneGraph#viewportProjectionScale}
     */
    void set(int cameraX, int cameraHeight, int cameraY, int pitch, int yaw, int centreX, int centreY, int scale) {
        this.cameraX = cameraX;
        this.cameraHeight = cameraHeight;
        this.cameraY = cameraY;
        sinPitch = ThreeDimensionalCanvas.sineTable[pitch] / TRIG_ONE;
        cosPitch = ThreeDimensionalCanvas.cosineTable[pitch] / TRIG_ONE;
        sinYaw = ThreeDimensionalCanvas.sineTable[yaw] / TRIG_ONE;
        cosYaw = ThreeDimensionalCanvas.cosineTable[yaw] / TRIG_ONE;
        this.centreX = centreX;
        this.centreY = centreY;
        this.scale = scale;
    }

    /** The tile the camera is over, counted from the south west corner of the scene. */
    int cameraTileX() {
        return (int) cameraX >> 7;
    }

    int cameraTileY() {
        return (int) cameraY >> 7;
    }

    /**
     * Looks at a point of the world. {@link #screenX}, {@link #screenY} and {@link #depth} are about it afterwards.
     *
     * @return true when the point is far enough in front of the camera to be on the screen
     */
    boolean look(double x, double height, double y) {
        turn(x, height, y);
        return depth >= NEAR;
    }

    double screenX() {
        return centreX + right * scale / depth;
    }

    double screenY() {
        return centreY + down * scale / depth;
    }

    double depth() {
        return depth;
    }

    private void turn(double x, double height, double y) {
        double east = x - cameraX, north = y - cameraY, below = height - cameraHeight;
        right = north * sinYaw + east * cosYaw;
        double ahead = north * cosYaw - east * sinYaw;
        down = below * cosPitch - ahead * sinPitch;
        depth = below * sinPitch + ahead * cosPitch;
    }

    /**
     * The closed outline through some points of the world, as it is on the screen. What lies behind the camera is cut off
     * where it gets closer than {@link #NEAR}, so a tile that the camera is partly past keeps its shape.
     *
     * @param points x, height and y of each point in turn
     * @param count  how many points there are
     * @param shape  gets the outline, which is empty when all of it is behind the camera
     */
    void outline(double[] points, int count, WorldShape shape) {
        shape.clear();
        int last = (count - 1) * 3;
        turn(points[last], points[last + 1], points[last + 2]);
        for (int index = 0; index < count * 3; index += 3) {
            double fromRight = right, fromDown = down, fromDepth = depth;
            turn(points[index], points[index + 1], points[index + 2]);
            if (fromDepth >= NEAR != depth >= NEAR) {
                double part = (NEAR - fromDepth) / (depth - fromDepth);
                shape.add(centreX + (fromRight + (right - fromRight) * part) * scale / NEAR,
                        centreY + (fromDown + (down - fromDown) * part) * scale / NEAR);
            }
            if (depth >= NEAR) shape.add(screenX(), screenY());
        }
    }
}
