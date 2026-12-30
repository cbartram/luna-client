import java.nio.ByteBuffer;
import java.util.Random;

/**
 * The picture the waves are made of, which goes on without a seam when it is repeated. The same one every time.
 *
 * <p>A texel has four bytes. Red and green are how steep the waves rise towards the east and the north, with 128 for
 * level. Blue is an uneven pattern from 0 to 255, which tears foam, scum and falling water apart. Alpha is a net of bright
 * lines, as the sun draws on the ground of shallow water.</p>
 */
final class WaterRipples {

    static final int SIDE = 256;

    /** How many waves the uneven pattern has, and how many times the longest and the shortest repeat in the picture. */
    private static final int WAVES = 48;
    private static final int LONGEST = 2;
    private static final int SHORTEST = 15;
    /**
     * How many waves the light falls on, how many times the shortest repeats, how far one may go to the side for each step
     * to the east, and the power of its repetitions that gives its height.
     */
    private static final int SWELL_WAVES = 90;
    private static final int SWELL_SHORTEST = 12;
    private static final double SPREAD = 1.2;
    private static final double STEEPNESS = -1.6;
    /** The meshes of the net along a side. */
    private static final int MESHES = 7;

    private WaterRipples() {
    }

    /** The texels in rows, the first one in the south. */
    static ByteBuffer paint() {
        Random random = new Random(377);
        float[] height = waves(random);
        float[] net = net(random);
        float[] swell = swell(random);
        float steepest = 0;
        for (int y = 0; y < SIDE; y++)
            for (int x = 0; x < SIDE; x++)
                steepest = Math.max(steepest,
                        Math.max(Math.abs(rise(swell, x, y, 1, 0)), Math.abs(rise(swell, x, y, 0, 1))));
        ByteBuffer texels = ByteBuffer.allocateDirect(SIDE * SIDE * 4);
        for (int y = 0; y < SIDE; y++) {
            for (int x = 0; x < SIDE; x++) {
                texels.put((byte) Math.round(128 + 127 * rise(swell, x, y, 1, 0) / steepest));
                texels.put((byte) Math.round(128 + 127 * rise(swell, x, y, 0, 1) / steepest));
                texels.put((byte) Math.round(255 * height[y * SIDE + x]));
                texels.put((byte) Math.round(255 * net[y * SIDE + x]));
            }
        }
        return texels.flip();
    }

    /** Many waves on top of each other, the longer ones higher, from 0 to 1. */
    private static float[] waves(Random random) {
        double[] sum = new double[SIDE * SIDE];
        for (int wave = 0; wave < WAVES; wave++) {
            // Whole numbers of repetitions along both axes, or there would be a seam.
            int east;
            int north;
            double repeats;
            do {
                east = random.nextInt(2 * SHORTEST + 1) - SHORTEST;
                north = random.nextInt(2 * SHORTEST + 1) - SHORTEST;
                repeats = Math.hypot(east, north);
            } while (repeats < LONGEST || repeats > SHORTEST);
            add(sum, east, north, random.nextDouble() * 2 * Math.PI, Math.pow(repeats, -1.3));
        }
        return spread(sum);
    }

    /** Adds a wave that repeats so many times along each axis. */
    private static void add(double[] sum, int east, int north, double phase, double strength) {
        // With whole repetitions a wave only has as many different values as a row has texels.
        double[] values = new double[SIDE];
        for (int step = 0; step < SIDE; step++) values[step] = strength * Math.sin(2 * Math.PI * step / SIDE + phase);
        for (int y = 0; y < SIDE; y++)
            for (int x = 0; x < SIDE; x++) sum[y * SIDE + x] += values[east * x + north * y & SIDE - 1];
    }

    /**
     * The waves the light falls on. They all run more or less to the east, so that they have crests, and the long ones are
     * much higher than the short ones. Waves that are as steep at every length and in every direction look like dents.
     */
    private static float[] swell(Random random) {
        double[] sum = new double[SIDE * SIDE];
        for (int wave = 0; wave < SWELL_WAVES; wave++) {
            int east;
            int north;
            double repeats;
            do {
                east = 1 + random.nextInt(SWELL_SHORTEST);
                north = random.nextInt(2 * SWELL_SHORTEST + 1) - SWELL_SHORTEST;
                repeats = Math.hypot(east, north);
            } while (repeats < LONGEST || repeats > SWELL_SHORTEST || Math.abs(north) > SPREAD * east);
            add(sum, east, north, random.nextDouble() * 2 * Math.PI, Math.pow(repeats, STEEPNESS));
        }
        return spread(sum);
    }

    /** Bright where a place is as far from one of the scattered points as from another. */
    private static float[] net(Random random) {
        double[] pointsX = new double[MESHES * MESHES];
        double[] pointsY = new double[MESHES * MESHES];
        for (int mesh = 0; mesh < pointsX.length; mesh++) {
            pointsX[mesh] = mesh % MESHES + random.nextDouble();
            pointsY[mesh] = mesh / MESHES + random.nextDouble();
        }
        float[] net = new float[SIDE * SIDE];
        for (int y = 0; y < SIDE; y++) {
            for (int x = 0; x < SIDE; x++) {
                double atX = (x + 0.5) * MESHES / SIDE;
                double atY = (y + 0.5) * MESHES / SIDE;
                double closest = Double.MAX_VALUE;
                double second = Double.MAX_VALUE;
                for (int row = (int) atY - 2; row <= (int) atY + 2; row++) {
                    for (int column = (int) atX - 2; column <= (int) atX + 2; column++) {
                        int mesh = Math.floorMod(row, MESHES) * MESHES + Math.floorMod(column, MESHES);
                        double distance = Math.hypot(pointsX[mesh] + column - Math.floorMod(column, MESHES) - atX,
                                pointsY[mesh] + row - Math.floorMod(row, MESHES) - atY);
                        if (distance < closest) {
                            second = closest;
                            closest = distance;
                        } else if (distance < second) second = distance;
                    }
                }
                double line = Math.max(0, 1 - (second - closest) / 0.45);
                net[y * SIDE + x] = (float) (line * line);
            }
        }
        return net;
    }

    private static float[] spread(double[] values) {
        double lowest = Double.MAX_VALUE;
        double highest = -Double.MAX_VALUE;
        for (double value : values) {
            lowest = Math.min(lowest, value);
            highest = Math.max(highest, value);
        }
        float[] spread = new float[values.length];
        for (int index = 0; index < values.length; index++)
            spread[index] = (float) ((values[index] - lowest) / (highest - lowest));
        return spread;
    }

    private static float rise(float[] height, int x, int y, int east, int north) {
        return height[(y + north & SIDE - 1) * SIDE + (x + east & SIDE - 1)]
                - height[(y - north & SIDE - 1) * SIDE + (x - east & SIDE - 1)];
    }
}
