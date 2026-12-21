import java.nio.ByteBuffer;
import java.nio.IntBuffer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.List;
import java.util.Locale;
import java.util.Random;

/**
 * Checks which chunks of a ring {@link FarRingView} picks for a camera. The main question is whether it leaves out
 * anything that would show. So every triangle that was left out goes through the calculation of the shader in
 * {@link GlFarRing}, with its integers and its rounding, and has to be out of the picture there. {@link GlFarRingTest}
 * compares the pictures.
 */
public final class FarRingViewTest {

    private static final int NEAR = 50;
    /** The world tile in the south west corner of the scene. */
    private static final int BASE_X = 3168;
    private static final int BASE_Y = 3176;
    private static final int MIDDLE = 52 * 128;
    private static final int EVERYWHERE = 1 << 20;

    private static final GpuCamera CAMERA = new GpuCamera();

    private static int width = 1920;
    private static int height = 1080;
    private static int scale = 512;

    public static void main(String[] args) {
        ranges();
        square();
        behindAndBeside();
        edges();
        landscape();
        speed();
        System.out.println("FarRingViewTest passed");
    }

    /** Chunks next to each other in the ring become one range, and the two kinds of triangles stay apart. */
    private static void ranges() {
        FarRing.Builder builder = new FarRing.Builder();
        int[] west = {0, 1, 200, 2, 3, 4};
        for (int chunk = 0; chunk < west.length; chunk++) {
            builder.chunk(BASE_X / 8 + 6, BASE_Y / 8 + west[chunk]).terrain(0, 0);
            for (int face = 0; face <= chunk; face++) speck(builder, 0, MIDDLE, 0, MIDDLE + 3000);
            if (chunk % 3 != 1) speck(builder, 128, MIDDLE, 0, MIDDLE + 3000);
            if (chunk > 3) builder.texture(chunk * 9, 0).vertex(BASE_X * 128 + MIDDLE, 0, BASE_Y * 128 + MIDDLE + 3000, 0)
                    .vertex(BASE_X * 128 + MIDDLE + 1, 0, BASE_Y * 128 + MIDDLE + 3000, 0)
                    .vertex(BASE_X * 128 + MIDDLE, 1, BASE_Y * 128 + MIDDLE + 3000, 0);
        }
        FarRing ring = builder.build();
        FarRingView view = new FarRingView(ring.chunks());
        camera(MIDDLE, -1000, MIDDLE, 0, 200, 60);
        look(view);
        // The third chunk is too far away. The fifth and the sixth have one textured triangle more.
        check(view.picked() == 5 && list(view.opaque().first()).equals(List.of(0, 18))
                && list(view.opaque().count()).equals(List.of(9, 51)), "the opaque ranges: " + list(view.opaque().first())
                + " and " + list(view.opaque().count()));
        check(list(view.transparent().first()).equals(List.of(69, 75)) && list(view.transparent().count()).equals(List.of(3, 6)),
                "the transparent ranges: " + list(view.transparent().first()) + " and " + list(view.transparent().count()));
        check(view.textures() == (1L << 36 | 1L << 45), "the textures: " + Long.toBinaryString(view.textures()));
        camera(MIDDLE, -1000, MIDDLE, 1024, 200, 60);
        look(view);
        check(view.picked() == 0 && !view.opaque().first().hasRemaining() && !view.opaque().count().hasRemaining()
                && !view.transparent().first().hasRemaining() && !view.transparent().count().hasRemaining()
                && view.textures() == 0, "nothing is left of the last picture");
        FarRingView nothing = new FarRingView(new FarRing.Builder().build().chunks());
        look(nothing);
        check(nothing.picked() == 0, "a ring can be empty");
    }

    /** A camera that looks straight down on a floor sees the chunks that reach into the square, and no others. */
    private static void square() {
        FarRing ring = floor(-30, 43);
        FarRingView view = new FarRingView(ring.chunks());
        width = height = 1_000_000;
        int pictures = 0;
        for (int distance : new int[] {1, 7, 8, 60, 100, 150}) {
            for (int tile = 48; tile < 58; tile++) {
                for (int place : new int[] {0, 127}) {
                    camera(tile * 128 + place, -3000, (105 - tile) * 128 + place, 0, 512, distance);
                    look(view);
                    int expected = 0;
                    for (FarRing.Chunk chunk : ring.chunks()) {
                        boolean near = false;
                        for (int x = chunk.x() * 8; x < chunk.x() * 8 + 8; x++)
                            for (int y = chunk.y() * 8; y < chunk.y() * 8 + 8; y++)
                                near |= Math.abs(x - BASE_X - tile) <= distance
                                        && Math.abs(y - BASE_Y - 105 + tile) <= distance;
                        if (near) expected++;
                        check(near == picked(view, chunk), "chunk " + chunk + " with a camera on tile " + tile
                                + " and a distance of " + distance);
                    }
                    check(view.picked() == expected && expected >= distance * distance / 16, "the square of " + distance
                            + " tiles has " + expected + " chunks: " + view.picked());
                    pictures++;
                }
            }
        }
        width = 1920;
        height = 1080;
        System.out.println("Square: exactly the chunks with a tile within the distance are picked from " + pictures
                + " cameras above a floor");
    }

    /** Objects count with all of their size, also where they reach far past their chunk. */
    private static void behindAndBeside() {
        int[][] places = {{0, 4000}, {0, -4000}, {9000, 2000}, {-9000, 2000}};
        for (int turn = 0; turn < 4; turn++) {
            for (int place = 0; place < places.length; place++) {
                int right = places[place][0];
                int ahead = places[place][1];
                int x = turn == 0 ? right : turn == 1 ? -ahead : turn == 2 ? -right : ahead;
                int y = turn == 0 ? ahead : turn == 1 ? right : turn == 2 ? -ahead : -right;
                camera(MIDDLE, -1000, MIDDLE, turn * 512, 128, 150);
                FarRing.Builder builder = new FarRing.Builder().chunk((BASE_X + 52) / 8, (BASE_Y + 52) / 8).terrain(0, 0);
                speck(builder, 0, MIDDLE + x, 0, MIDDLE + y);
                FarRingView view = new FarRingView(builder.build().chunks());
                look(view);
                check(view.picked() == (place == 0 ? 1 : 0), "a speck at " + x + "," + y + " after a turn of " + turn);
                // The same with a part of it in view.
                builder = new FarRing.Builder().chunk((BASE_X + 52) / 8, (BASE_Y + 52) / 8).terrain(0, 0);
                speck(builder, 0, MIDDLE + x, 0, MIDDLE + y);
                speck(builder, 0, MIDDLE + (turn == 1 ? -5000 : turn == 3 ? 5000 : 0), 0,
                        MIDDLE + (turn == 0 ? 5000 : turn == 2 ? -5000 : 0));
                view = new FarRingView(builder.build().chunks());
                look(view);
                check(view.picked() == 1, "an object that reaches into the view from " + x + "," + y);
            }
        }
    }

    /**
     * Specks that lie on the edges of the view and right in front of the camera, each in a chunk of its own, so that
     * nothing but the stretching of the box and the view decides. The rounding of the shader can move a speck into the
     * picture that lies outside of it by the exact numbers.
     */
    private static void edges() {
        Random random = new Random(58);
        int[] kept = new int[2];
        int[] leftOut = new int[2];
        int rounded = 0;
        for (int number = 0; number < 400; number++) {
            width = number % 2 == 0 ? 1920 : 512;
            height = number % 2 == 0 ? 1080 : 334;
            scale = 200 + random.nextInt(number % 3 == 0 ? 5000 : 1000);
            camera(random.nextInt(104 * 128), -random.nextInt(4000), random.nextInt(104 * 128), random.nextInt(2048),
                    number % 5 == 0 ? 512 : number % 5 == 1 ? 128 : random.nextInt(513), EVERYWHERE);
            FarRing.Builder builder = new FarRing.Builder();
            for (int speck = 0; speck < 1000; speck++) {
                double depth = speck % 8 == 0 ? NEAR + random.nextDouble() * 12 - 6
                        : NEAR * Math.pow(400, random.nextDouble());
                double pixelX = random.nextDouble() * width;
                double pixelY = random.nextDouble() * height;
                double off = random.nextDouble() * 8 - 4;
                if (speck % 4 == 0) pixelX = off;
                if (speck % 4 == 1) pixelX = width + off;
                if (speck % 4 == 2) pixelY = off;
                if (speck % 4 == 3) pixelY = height + off;
                int[] point = point((pixelX - width / 2) * depth / scale, (pixelY - height / 2) * depth / scale, depth);
                builder.chunk(speck, 0).terrain(0, 0);
                speck(builder, 0, point[0], point[1], point[2]);
            }
            FarRing ring = builder.build();
            FarRingView view = new FarRingView(ring.chunks());
            look(view);
            BitSet drawn = drawn(view);
            ByteBuffer vertices = ring.vertices();
            for (int triangle = 0; triangle < ring.triangles(); triangle++) {
                int shows = mayShow(vertices, triangle) ? 1 : 0;
                if (drawn.get(triangle)) kept[shows]++;
                else leftOut[shows]++;
                if (shows == 1 && !exactlyInView(vertices, triangle)) rounded++;
            }
        }
        System.out.println("Edges: of " + (kept[1] + leftOut[1]) + " specks that the shader puts into the picture, "
                + leftOut[1] + " are left out, and of " + (kept[0] + leftOut[0]) + " others " + leftOut[0] + "; " + rounded
                + " are in the picture only because of its rounding");
        check(leftOut[1] == 0, "nothing that shows is left out");
        check(kept[1] > 100_000 && rounded > 100 && leftOut[0] > 10_000, "there is enough on both sides of the edges");
        width = 1920;
        height = 1080;
        scale = 512;
    }

    /** Hills with objects of up to six tiles that reach past their chunk, from cameras all over them. */
    private static void landscape() {
        Random random = new Random(59);
        FarRing.Builder builder = new FarRing.Builder();
        for (int x = -10; x < 23; x++) {
            for (int y = -10; y < 23; y++) {
                builder.chunk(BASE_X / 8 + x, BASE_Y / 8 + y).terrain(0, 0);
                for (int face = 0; face < 30; face++) {
                    int size = face < 20 ? 128 : 1 + random.nextInt(768);
                    int left = x * 1024 + random.nextInt(1024);
                    int front = y * 1024 + random.nextInt(1024);
                    int top = random.nextInt(500) - 250;
                    builder.flat(1, face % 5 == 0 ? 90 : 0, 0);
                    for (int corner = 0; corner < 3; corner++)
                        vertex(builder, left + random.nextInt(2 * size + 1) - size, top - random.nextInt(size),
                                front + random.nextInt(2 * size + 1) - size);
                }
            }
        }
        FarRing ring = builder.build();
        ByteBuffer vertices = ring.vertices();
        FarRingView view = new FarRingView(ring.chunks());
        long picked = 0;
        long needed = 0;
        long inSquare = 0;
        int cameras = 600;
        for (int number = 0; number < cameras; number++) {
            int distance = 60 + random.nextInt(10) * 10;
            scale = number % 4 == 0 ? 256 + random.nextInt(4000) : 512;
            int x = random.nextInt(104 * 128);
            int y = random.nextInt(104 * 128);
            if (number % 3 == 0) {
                // on the corner of a chunk, or a unit beside it
                x = x / 1024 * 1024 + random.nextInt(3) - 1;
                y = y / 1024 * 1024 + random.nextInt(3) - 1;
            }
            int pitch = number % 6 == 0 ? 512 : number % 6 == 1 ? 128 : number % 6 == 2 ? random.nextInt(60)
                    : 128 + random.nextInt(256);
            camera(x, -random.nextInt(3000), y, number % 5 == 0 ? random.nextInt(8) * 256 : random.nextInt(2048), pitch,
                    distance);
            look(view);
            BitSet drawn = drawn(view);
            int chunks = 0;
            for (FarRing.Chunk chunk : ring.chunks()) {
                boolean shows = false;
                for (int triangle : triangles(chunk)) shows |= mayShow(vertices, triangle);
                boolean near = near(chunk, x, distance, true) && near(chunk, y, distance, false);
                boolean there = picked(view, chunk);
                if (there) chunks++;
                if (near) inSquare++;
                if (near && shows) needed++;
                check(there || !near || !shows, "chunk " + chunk + " would show from camera " + number);
                check(near || !there, "chunk " + chunk + " is outside of the square of camera " + number);
                for (int triangle : triangles(chunk))
                    check(drawn.get(triangle) == there, "a chunk is drawn as a whole or not at all");
            }
            check(chunks == view.picked(), "the number of chunks: " + view.picked() + ", not " + chunks);
            picked += chunks;
        }
        System.out.printf(Locale.ROOT, "Landscape: from %d cameras, %.0f chunks are in the square, %.0f are picked and %.0f"
                + " have a triangle that can be in view, and none of those is left out%n", cameras,
                (double) inSquare / cameras, (double) picked / cameras, (double) needed / cameras);
        check(picked < inSquare / 2 && needed > cameras, "most of the square is out of view");
        scale = 512;
    }

    private static boolean near(FarRing.Chunk chunk, int place, int distance, boolean alongX) {
        int first = alongX ? chunk.x() * 8 - BASE_X : chunk.y() * 8 - BASE_Y;
        int tile = Math.floorDiv(place, 128);
        for (int at = first; at < first + 8; at++) if (Math.abs(at - tile) <= distance) return true;
        return false;
    }

    /** The time for the chunks of the largest ring, of which the camera sees some. */
    private static void speed() {
        FarRing ring = floor(-17, 30);
        FarRingView view = new FarRingView(ring.chunks());
        long[] times = new long[2000];
        long picked = 0;
        for (int number = -8000; number < times.length; number++) {
            camera(MIDDLE + number % 900, -1300, MIDDLE, number & 2047, 170, 150);
            long started = System.nanoTime();
            look(view);
            if (number < 0) continue;
            times[number] = System.nanoTime() - started;
            picked += view.picked();
        }
        Arrays.sort(times);
        System.out.printf(Locale.ROOT, "Speed: picking %d of %d chunks at 150 tiles takes %.3f ms, and %.3f ms at the 99th"
                        + " percentile%n", picked / times.length, ring.chunks().size(), times[times.length / 2] / 1e6,
                times[times.length * 99 / 100] / 1e6);
    }

    /** One tile of ground in each chunk of a square, as the far scene has it. */
    private static FarRing floor(int from, int to) {
        FarRing.Builder builder = new FarRing.Builder();
        for (int x = from; x < to; x++) {
            for (int y = from; y < to; y++) {
                builder.chunk(BASE_X / 8 + x, BASE_Y / 8 + y).terrain(0, 0).flat(1, 0, 0);
                vertex(builder, x * 1024, 0, y * 1024);
                vertex(builder, x * 1024 + 1024, 0, y * 1024);
                vertex(builder, x * 1024, 0, y * 1024 + 1024);
            }
        }
        return builder.build();
    }

    private static void camera(int x, int cameraHeight, int y, int yaw, int pitch, int distance) {
        CAMERA.set(x, cameraHeight, y, yaw, pitch, 3, BASE_X, BASE_Y);
        CAMERA.ringDistance = distance;
    }

    private static void look(FarRingView view) {
        view.look(CAMERA, width, height, width / 2, height / 2, scale);
    }

    /** A triangle of a single unit, at a place in the scene. */
    private static void speck(FarRing.Builder builder, int transparency, int x, int pointHeight, int y) {
        builder.flat(1, transparency, 0);
        vertex(builder, x, pointHeight, y);
        vertex(builder, x + 1, pointHeight, y);
        vertex(builder, x, pointHeight, y + 1);
    }

    private static void vertex(FarRing.Builder builder, int x, int pointHeight, int y) {
        builder.vertex(BASE_X * 128 + x, pointHeight, BASE_Y * 128 + y);
    }

    /** The point of the scene at this place in front of the camera, apart from rounding. */
    private static int[] point(double right, double down, double depth) {
        double sinYaw = ThreeDimensionalCanvas.sineTable[CAMERA.yaw] / 65536.0;
        double cosYaw = ThreeDimensionalCanvas.cosineTable[CAMERA.yaw] / 65536.0;
        double sinPitch = ThreeDimensionalCanvas.sineTable[CAMERA.pitch] / 65536.0;
        double cosPitch = ThreeDimensionalCanvas.cosineTable[CAMERA.pitch] / 65536.0;
        double level = depth * cosPitch - down * sinPitch;
        return new int[] {CAMERA.x + (int) Math.round(right * cosYaw - level * sinYaw),
                CAMERA.height + (int) Math.round(down * cosPitch + depth * sinPitch),
                CAMERA.y + (int) Math.round(right * sinYaw + level * cosYaw)};
    }

    /**
     * Whether OpenGL can give a pixel to a triangle, by the numbers the vertex shader hands to it: not if all three
     * corners are beyond the same edge of the picture, or closer than anything that is drawn.
     */
    private static boolean mayShow(ByteBuffer vertices, int triangle) {
        boolean[] inside = new boolean[5];
        for (int corner = 0; corner < 3; corner++) {
            int at = (3 * triangle + corner) * FarRing.VERTEX_BYTES;
            long x = vertices.getInt(at) - (BASE_X * 128 + CAMERA.x);
            long down = vertices.getInt(at + 4) - CAMERA.height;
            long y = vertices.getInt(at + 8) - (BASE_Y * 128 + CAMERA.y);
            long sinYaw = ThreeDimensionalCanvas.sineTable[CAMERA.yaw];
            long cosYaw = ThreeDimensionalCanvas.cosineTable[CAMERA.yaw];
            long sinPitch = ThreeDimensionalCanvas.sineTable[CAMERA.pitch];
            long cosPitch = ThreeDimensionalCanvas.cosineTable[CAMERA.pitch];
            long level = y * cosYaw - x * sinYaw >> 16;
            long seenX = y * sinYaw + x * cosYaw >> 16;
            long seenY = down * cosPitch - level * sinPitch >> 16;
            long depth = down * sinPitch + level * cosPitch >> 16;
            double pixelX = (double) (width / 2) * depth + seenX * scale;
            double pixelY = (double) (height / 2) * depth + seenY * scale;
            if (depth >= NEAR) {
                pixelX = (double) (width / 2 + seenX * scale / depth) * depth;
                pixelY = (double) (height / 2 + seenY * scale / depth) * depth;
            }
            pixelX -= 31 / 64.0 * depth;
            pixelY += depth / 2.0;
            inside[0] |= pixelX >= 0;
            inside[1] |= pixelX <= (double) width * depth;
            inside[2] |= pixelY >= 0;
            inside[3] |= pixelY <= (double) height * depth;
            inside[4] |= depth >= NEAR;
        }
        return inside[0] && inside[1] && inside[2] && inside[3] && inside[4];
    }

    /** The same without any rounding, for a speck. */
    private static boolean exactlyInView(ByteBuffer vertices, int triangle) {
        int at = 3 * triangle * FarRing.VERTEX_BYTES;
        double x = vertices.getInt(at) - (BASE_X * 128 + CAMERA.x);
        double down = vertices.getInt(at + 4) - CAMERA.height;
        double y = vertices.getInt(at + 8) - (BASE_Y * 128 + CAMERA.y);
        double sinYaw = ThreeDimensionalCanvas.sineTable[CAMERA.yaw] / 65536.0;
        double cosYaw = ThreeDimensionalCanvas.cosineTable[CAMERA.yaw] / 65536.0;
        double sinPitch = ThreeDimensionalCanvas.sineTable[CAMERA.pitch] / 65536.0;
        double cosPitch = ThreeDimensionalCanvas.cosineTable[CAMERA.pitch] / 65536.0;
        double level = y * cosYaw - x * sinYaw;
        double depth = down * sinPitch + level * cosPitch;
        double pixelX = width / 2 + (y * sinYaw + x * cosYaw) * scale / depth;
        double pixelY = height / 2 + (down * cosPitch - level * sinPitch) * scale / depth;
        return depth >= NEAR && pixelX >= 0 && pixelX <= width && pixelY >= 0 && pixelY <= height;
    }

    private static int[] triangles(FarRing.Chunk chunk) {
        int[] triangles = new int[chunk.opaqueCount() + chunk.transparentCount()];
        for (int index = 0; index < triangles.length; index++)
            triangles[index] = index < chunk.opaqueCount() ? chunk.firstOpaque() + index
                    : chunk.firstTransparent() + index - chunk.opaqueCount();
        return triangles;
    }

    /** Whether the ranges hold the first triangle of a chunk. */
    private static boolean picked(FarRingView view, FarRing.Chunk chunk) {
        return drawn(view).get(triangles(chunk)[0]);
    }

    /** The triangles in all ranges, each at most once. */
    private static BitSet drawn(FarRingView view) {
        BitSet drawn = new BitSet();
        for (FarRingView.Ranges ranges : new FarRingView.Ranges[] {view.opaque(), view.transparent()}) {
            List<Integer> first = list(ranges.first());
            List<Integer> count = list(ranges.count());
            check(first.size() == count.size(), "a range has two numbers");
            for (int range = 0; range < first.size(); range++) {
                int from = first.get(range) / 3;
                int to = from + count.get(range) / 3;
                check(first.get(range) % 3 == 0 && count.get(range) % 3 == 0 && to > from, "a range has whole triangles");
                check(drawn.nextSetBit(from) == -1, "the ranges are in the order of the ring");
                drawn.set(from, to);
            }
        }
        return drawn;
    }

    private static List<Integer> list(IntBuffer numbers) {
        List<Integer> list = new ArrayList<>();
        for (int index = numbers.position(); index < numbers.limit(); index++) list.add(numbers.get(index));
        return list;
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
