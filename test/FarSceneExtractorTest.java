import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import luna.ClientConfigurationFixture;

/**
 * Extracts far scenes that are built from the real cache and compares the rings with what the client's own traversal,
 * {@code SceneGraph.method280}, hands to the fillers for the same scenes. Seen from the same camera, every triangle of one
 * has to be in the other, at the same pixels, with the same colours and textures.
 *
 * <p>With {@code LUNA_FAR_SCENE_TIMING=1} it measures the rings and extracts the whole map instead. That needs more memory
 * than fixtures get, {@code -Xmx4g}. Close other programs that use the CPU first.</p>
 */
public final class FarSceneExtractorTest {

    private static final int WIDTH = 1210;
    private static final int HEIGHT = 833;
    private static final int SCALE = 512;
    private static final int NEAR = 50;
    private static final int RADIUS = 25;
    private static final int NO_COLOUR = 12345678;

    /** A place by the world tile in the middle. */
    private record Place(String name, int x, int y) { }

    private static final Place LUMBRIDGE = new Place("Lumbridge", 3222, 3218);
    private static final Place VARROCK = new Place("Varrock", 3213, 3428);
    private static final Place FALADOR = new Place("Falador", 2965, 3380);
    private static final Place WILDERNESS = new Place("Wilderness", 3100, 3700);
    private static final Place VARROCK_SEWERS = new Place("Varrock sewers", 3237, 9858);

    private static final int[] PADDINGS = {48, 88, 136};

    private static final Recorder RECORDER = new Recorder();

    private static FarSceneCache cache;

    public static void main(String[] args) throws Exception {
        if (!FarSceneCache.exists()) {
            System.out.println("FarSceneExtractorTest skipped, there is no cache in data/bootstrap");
            return;
        }
        try (ClientConfigurationFixture fixture = ClientConfigurationFixture.install();
             FarSceneCache opened = FarSceneCache.open()) {
            cache = opened;
            if ("1".equals(System.getenv("LUNA_FAR_SCENE_TIMING"))) {
                measure();
                wholeMap();
                return;
            }
            for (Place place : new Place[] {LUMBRIDGE, VARROCK, VARROCK_SEWERS}) {
                FarScene scene = scene(place, 48);
                FarSceneExtractor.Extraction extraction = FarSceneExtractor.extract(scene);
                Ring ring = new Ring(extraction.ring());
                chunks(place, scene, extraction, ring);
                terrain(place, scene, extraction, ring);
                sameAsDrawn(place, scene, ring);
                owners(place, scene, ring);
                decorations(place, scene, ring);
                forward(place, scene, ring);
                if (place == LUMBRIDGE) knownObjects(scene, extraction, ring);
            }
            planes();
            requestsNothing();
            failure();
        } finally {
            GpuRenderer.setBackend(null);
        }
        System.out.println("FarSceneExtractorTest passed");
    }

    private static FarScene scene(Place place, int padding) {
        return FarScene.build(cache.files(), place.x >> 3, place.y >> 3, padding);
    }

    /** One triangle of a ring. The corners are in the order of the buffer. */
    private record Triangle(int[] x, int[] height, int[] y, int[] value, float[] u, float[] v, int data, int face,
            int[] footprint) {

        int kind() {
            return face & FarRing.KIND_MASK;
        }

        int transparency() {
            return face >> FarRing.TRANSPARENCY_SHIFT & FarRing.TRANSPARENCY_MASK;
        }

        boolean scenery() {
            return (face & FarRing.SCENERY_BIT) != 0;
        }

        int logicalPlane() {
            return face >> FarRing.LOGICAL_PLANE_SHIFT & FarRing.PLANE_MASK;
        }

        int arrayPlane() {
            return face >> FarRing.ARRAY_PLANE_SHIFT & FarRing.PLANE_MASK;
        }

        /** The way a decoration looks along the world x, -1, 0 or 1. */
        int looksX() {
            return face << 30 - FarRing.LOOKS_X_SHIFT >> 30;
        }

        int looksY() {
            return face << 30 - FarRing.LOOKS_Y_SHIFT >> 30;
        }

        boolean looks() {
            return looksX() != 0 || looksY() != 0;
        }

        /** How many units a decoration comes forward. */
        int forward() {
            return face >> FarRing.FORWARD_SHIFT & FarRing.FORWARD_MASK;
        }

        /** The corners as x, height and y. */
        double[][] points() {
            double[][] points = new double[3][];
            for (int corner = 0; corner < 3; corner++)
                points[corner] = new double[] {x[corner], height[corner], y[corner]};
            return points;
        }

        /** The first world tile of the object, or the one of the ground that the middle of the triangle lies in. */
        int tileX() {
            return scenery() ? footprint[0] : (x[0] + x[1] + x[2]) / 3 >> 7;
        }

        int tileY() {
            return scenery() ? footprint[1] : (y[0] + y[1] + y[2]) / 3 >> 7;
        }
    }

    /** A ring that is read back from its buffer, one triangle at a time, because all of them would fill the memory. */
    private record Ring(FarRing ring, ByteBuffer vertices) {

        private Ring(FarRing ring) {
            this(ring, ring.vertices());
            check(vertices.remaining() == 3 * ring.triangles() * FarRing.VERTEX_BYTES, "the buffer holds the triangles");
        }

        private Triangle triangle(int index) {
            int at = 3 * index * FarRing.VERTEX_BYTES;
            Triangle triangle = new Triangle(new int[3], new int[3], new int[3], new int[3], new float[3], new float[3],
                    vertices.getInt(at + FarRing.DATA_OFFSET), vertices.getInt(at + FarRing.FACE_OFFSET), new int[4]);
            for (int side = 0; side < 4; side++)
                triangle.footprint[side] = vertices.getShort(at + FarRing.FOOTPRINT_OFFSET + 2 * side);
            for (int corner = 0; corner < 3; corner++, at += FarRing.VERTEX_BYTES) {
                triangle.x[corner] = vertices.getInt(at + FarRing.POSITION_OFFSET);
                triangle.height[corner] = vertices.getInt(at + FarRing.POSITION_OFFSET + 4);
                triangle.y[corner] = vertices.getInt(at + FarRing.POSITION_OFFSET + 8);
                triangle.value[corner] = (int) vertices.getFloat(at + FarRing.VALUE_OFFSET);
                triangle.u[corner] = vertices.getFloat(at + FarRing.TEXEL_OFFSET);
                triangle.v[corner] = vertices.getFloat(at + FarRing.TEXEL_OFFSET + 4);
            }
            return triangle;
        }

        /** Whether the triangle belongs to an object on exactly these tiles, the lowest x and y and the highest. */
        private boolean onTiles(int index, int[] footprint) {
            int at = 3 * index * FarRing.VERTEX_BYTES;
            if ((vertices.getInt(at + FarRing.FACE_OFFSET) & FarRing.SCENERY_BIT) == 0) return false;
            for (int side = 0; side < 4; side++)
                if (vertices.getShort(at + FarRing.FOOTPRINT_OFFSET + 2 * side) != footprint[side]) return false;
            return true;
        }

        /** The numbers of the triangles of one chunk. */
        private static IntStream numbers(FarRing.Chunk chunk) {
            return IntStream.concat(IntStream.range(chunk.firstOpaque(), chunk.firstOpaque() + chunk.opaqueCount()),
                    IntStream.range(chunk.firstTransparent(), chunk.firstTransparent() + chunk.transparentCount()));
        }
    }

    /** Every triangle is in one chunk, the one its tile lies in, and what is said of the chunk is right. */
    private static void chunks(Place place, FarScene scene, FarSceneExtractor.Extraction extraction, Ring ring) {
        int[] times = new int[ring.ring.triangles()];
        Set<Long> seen = new HashSet<>();
        int decorations = 0;
        for (FarRing.Chunk chunk : ring.ring.chunks()) {
            check(seen.add((long) chunk.x() << 32 | chunk.y()), "a chunk is listed once");
            check(chunk.x() * 8 >= scene.baseX() && chunk.x() * 8 < scene.baseX() + scene.size()
                    && chunk.y() * 8 >= scene.baseY() && chunk.y() * 8 < scene.baseY() + scene.size(),
                    "the chunk " + chunk + " is in the scene");
            long textures = 0;
            int[] lowest = {Integer.MAX_VALUE, Integer.MAX_VALUE, Integer.MAX_VALUE};
            int[] highest = {Integer.MIN_VALUE, Integer.MIN_VALUE, Integer.MIN_VALUE};
            for (int part = 0; part < 2; part++) {
                int first = part == 0 ? chunk.firstOpaque() : chunk.firstTransparent();
                int count = part == 0 ? chunk.opaqueCount() : chunk.transparentCount();
                for (int index = first; index < first + count; index++) {
                    Triangle triangle = ring.triangle(index);
                    times[index]++;
                    check(triangle.transparency() > 0 == (part == 1), "transparent triangles are apart");
                    check(triangle.tileX() >> 3 == chunk.x() && triangle.tileY() >> 3 == chunk.y(),
                            "a triangle of the tile " + triangle.tileX() + "," + triangle.tileY() + " is in the chunk "
                                    + chunk.x() + "," + chunk.y());
                    if (triangle.kind() == GpuTriangleStream.TEXTURE) textures |= 1L << triangle.data;
                    int[][] places = {triangle.x, triangle.y, triangle.height};
                    for (int axis = 0; axis < 3; axis++) {
                        for (int at : places[axis]) {
                            lowest[axis] = Math.min(lowest[axis], at);
                            highest[axis] = Math.max(highest[axis], at);
                        }
                    }
                    if (triangle.looks()) decorations++;
                }
            }
            check(textures == chunk.textures(), "the textures of a chunk");
            check(Arrays.equals(lowest, new int[] {chunk.minX(), chunk.minY(), chunk.minHeight()})
                    && Arrays.equals(highest, new int[] {chunk.maxX(), chunk.maxY(), chunk.maxHeight()}),
                    "the extent of a chunk: " + chunk);
        }
        check(Arrays.stream(times).allMatch(count -> count == 1), "the chunks of " + place.name
                + " cover every triangle once");
        check(decorations == extraction.triangles().get(FarSceneExtractor.Part.WALL_DECORATIONS),
                "every face of a decoration looks somewhere, and nothing else does: " + decorations);
        int counted = extraction.triangles().values().stream().mapToInt(Integer::intValue).sum();
        check(counted == ring.ring.triangles() && extraction.bytes() == ring.ring.vertices().remaining(),
                "the parts add up to the ring: " + extraction.triangles());
    }

    /** The heights of the ground at the corners of every tile, on bridges and under them too, and how much there is. */
    private static void terrain(Place place, FarScene scene, FarSceneExtractor.Extraction extraction, Ring ring) {
        Map<List<Integer>, Set<List<Integer>>> corners = new HashMap<>();
        int ground = 0;
        for (int index = 0; index < ring.ring.triangles(); index++) {
            Triangle triangle = ring.triangle(index);
            if (triangle.scenery()) continue;
            ground++;
            Set<List<Integer>> points = corners.computeIfAbsent(List.of(triangle.arrayPlane(), triangle.tileX(),
                    triangle.tileY()), key -> new HashSet<>());
            for (int corner = 0; corner < 3; corner++)
                points.add(List.of(triangle.x[corner], triangle.height[corner], triangle.y[corner]));
        }
        int simple = 0;
        int complex = 0;
        int bridges = 0;
        for (int plane = 0; plane < 4; plane++) {
            for (int x = 0; x < scene.size(); x++) {
                for (int y = 0; y < scene.size(); y++) {
                    Tile tile = scene.sceneGraph().tiles[plane][x][y];
                    if (tile == null) continue;
                    Set<List<Integer>> points = corners.getOrDefault(List.of(plane, scene.baseX() + x, scene.baseY() + y),
                            Set.of());
                    Tile below = tile.aClass50_Sub3_1419;
                    for (Tile part : below == null ? new Tile[] {tile} : new Tile[] {tile, below}) {
                        simple += part.class3 == null || part.class3.anInt99 == -1 && part.class3.anInt97 == NO_COLOUR
                                ? 0 : 1;
                        for (int face = 0; part.class20 != null && face < part.class20.anIntArray406.length; face++)
                            if (part.class20.anIntArray412 != null && part.class20.anIntArray412[face] != -1
                                    || part.class20.anIntArray406[face] != NO_COLOUR) complex++;
                        if (part.class3 == null || part.class3.anInt99 == -1 && part.class3.anInt97 == NO_COLOUR) continue;
                        // A bridge is on plane 0 of the arrays and has the heights of plane 1.
                        int heightPlane = part == below ? 0 : below != null ? plane + 1 : part.anInt1400;
                        if (below != null && plane == 0 && part == tile) bridges++;
                        for (int corner = 0; corner < 4; corner++) {
                            int cornerX = x + (corner & 1);
                            int cornerY = y + (corner >> 1);
                            List<Integer> point = List.of((scene.baseX() + cornerX) * 128,
                                    scene.heights()[heightPlane][cornerX][cornerY], (scene.baseY() + cornerY) * 128);
                            check(points.contains(point), "the ground of " + plane + "," + x + "," + y + " has a corner at "
                                    + point + ": " + points);
                        }
                    }
                }
            }
        }
        Map<FarSceneExtractor.Part, Integer> counts = extraction.triangles();
        check(simple > 10_000 && counts.get(FarSceneExtractor.Part.SIMPLE_TILES) == 2 * simple
                && counts.get(FarSceneExtractor.Part.COMPLEX_TILES) == complex && ground == 2 * simple + complex,
                place.name + " has " + simple + " simple tiles and " + complex + " triangles of others: " + counts);
        check(place == VARROCK_SEWERS || bridges > 10, "there are bridges in " + place.name + ": " + bridges);
    }

    /** What scenery is said to stand on: a tile on that plane of the arrays, or below its bridge, has such an object. */
    private static void owners(Place place, FarScene scene, Ring ring) {
        Set<List<Integer>> owners = new HashSet<>();
        for (int index = 0; index < ring.ring.triangles(); index++) {
            Triangle triangle = ring.triangle(index);
            if (triangle.scenery()) owners.add(List.of(triangle.arrayPlane(), triangle.footprint[0], triangle.footprint[1],
                    triangle.footprint[2], triangle.footprint[3]));
        }
        int onBridges = 0;
        for (List<Integer> owner : owners) {
            int x = owner.get(1) - scene.baseX();
            int y = owner.get(2) - scene.baseY();
            int wide = owner.get(3) - owner.get(1);
            int deep = owner.get(4) - owner.get(2);
            Tile tile = scene.sceneGraph().tiles[owner.get(0)][x][y];
            check(tile != null && (owns(tile, x, y, wide, deep) || owns(tile.aClass50_Sub3_1419, x, y, wide, deep)),
                    place.name + " has nothing at " + owner);
            if (tile.aClass50_Sub3_1419 != null) onBridges++;
        }
        check(place != LUMBRIDGE || onBridges > 10, "Lumbridge has " + onBridges + " things on bridges");
    }

    /**
     * A decoration that hangs on the edge of its tile looks away from that edge, so on the way it looks its back is about
     * half a tile behind the middle. One on a wall across the tile looks into a corner, and there can be one on each side
     * of the wall.
     */
    private static void decorations(Place place, FarScene scene, Ring ring) {
        Map<List<Integer>, Integer> backs = new HashMap<>();
        for (int index = 0; index < ring.ring.triangles(); index++) {
            Triangle triangle = ring.triangle(index);
            if (!triangle.looks()) continue;
            for (int corner = 0; corner < 3; corner++)
                backs.merge(List.of(triangle.arrayPlane(), triangle.tileX(), triangle.tileY(), triangle.looksX(),
                        triangle.looksY()), triangle.looksX() * (triangle.x[corner] - triangle.tileX() * 128 - 64)
                        + triangle.looksY() * (triangle.y[corner] - triangle.tileY() * 128 - 64), Math::min);
        }
        int onEdges = 0;
        int across = 0;
        for (Map.Entry<List<Integer>, Integer> decoration : backs.entrySet()) {
            List<Integer> key = decoration.getKey();
            int sides = scene.sceneGraph().tiles[key.get(0)][key.get(1) - scene.baseX()][key.get(2) - scene.baseY()]
                    .aClass35_1404.anInt606;
            int x = key.get(3);
            int y = key.get(4);
            if ((sides & 0x300) != 0) {
                across++;
                check(x != 0 && y != 0 && ((sides & 0x300) != 0x300 || backs.containsKey(List.of(key.get(0), key.get(1),
                        key.get(2), -x, -y))), "a decoration across the tile looks into a corner: " + key);
            } else {
                onEdges++;
                check((x == 0) != (y == 0) && decoration.getValue() > -90 && decoration.getValue() < -8,
                        "a decoration looks away from its edge: " + key + ", its back is at " + decoration.getValue());
            }
        }
        System.out.println(place.name + ": " + onEdges + " decorations look away from the edge they hang on, and " + across
                + " into a corner");
        check(place == VARROCK_SEWERS || onEdges > 500 && across > 30, "there are decorations of both kinds");
    }

    /**
     * Follows the way that every decoration looks, from several points of each of its faces, to the last face of its wall in
     * front of it that looks the same way. A decoration has to come forward that far. It may come as far as a part of the
     * wall that is in front of it at 45 degrees to the side or up and down, which hides its edge from there, and hardly
     * further, because then it would hide what stands in front of the wall.
     */
    private static void forward(Place place, FarScene scene, Ring ring) {
        Map<List<Integer>, List<Triangle>> decorations = new HashMap<>();
        for (int index = 0; index < ring.ring.triangles(); index++) {
            Triangle triangle = ring.triangle(index);
            if (triangle.looks()) decorations.computeIfAbsent(List.of(triangle.arrayPlane(), triangle.tileX(),
                    triangle.tileY(), triangle.looksX(), triangle.looksY()), key -> new ArrayList<>()).add(triangle);
        }
        int inside = 0;
        int spare = 0;
        int most = 0;
        List<Integer> tooFar = new ArrayList<>();
        List<List<Integer>> tooLittle = new ArrayList<>();
        for (Map.Entry<List<Integer>, List<Triangle>> decoration : decorations.entrySet()) {
            List<Integer> key = decoration.getKey();
            double unit = Math.hypot(key.get(3), key.get(4));
            double[] way = {key.get(3) / unit, 0, key.get(4) / unit};
            List<double[][]> wall = wall(scene, key.get(0), key.get(1) - scene.baseX(), key.get(2) - scene.baseY(),
                    key.get(3), key.get(4));
            int forward = decoration.getValue().get(0).forward();
            double needed = -1;
            double aslant = -1;
            double[] across = {-way[2], 0, way[0]};
            double[][] ways = {way, sum(way, across), sum(way, minus(across)), sum(way, new double[] {0, 1, 0}),
                    sum(way, new double[] {0, -1, 0})};
            for (Triangle face : decoration.getValue()) {
                check(face.forward() == forward, "a decoration comes forward as a whole");
                double[][] corners = face.points();
                if (dot(normal(corners), way) <= 0.2 * Math.sqrt(dot(normal(corners), normal(corners)))) continue;
                for (double[] weights : new double[][] {{1 / 3.0, 1 / 3.0, 1 / 3.0}, {0.8, 0.1, 0.1}, {0.1, 0.8, 0.1},
                        {0.1, 0.1, 0.8}}) {
                    double[] from = new double[3];
                    for (int corner = 0; corner < 3; corner++)
                        for (int axis = 0; axis < 3; axis++) from[axis] += weights[corner] * corners[corner][axis];
                    for (double[][] other : wall) {
                        for (double[] direction : ways) {
                            // how far the wall is in front of this point, as the decoration looks
                            double distance = distance(from, direction, other) * dot(direction, way);
                            if (distance > 64) continue;
                            aslant = Math.max(aslant, distance);
                            if (direction == way) needed = Math.max(needed, distance);
                        }
                    }
                }
            }
            if (needed >= 0 && forward < needed + 3) tooLittle.add(key);
            if (needed > 0) inside++;
            spare += forward - (int) Math.max(0, needed);
            most = Math.max(most, forward);
            if (forward - Math.max(0, aslant) > 12) tooFar.add(forward);
        }
        System.out.printf(Locale.ROOT, "%s: %d of %d decorations lie inside of their wall; they come forward by %d units at"
                        + " most, %.1f more than they have to on average, and %d by more than 12 beyond what is in front of"
                        + " them at an angle%n", place.name, inside,
                decorations.size(), most, (double) spare / decorations.size(), tooFar.size());
        check(tooFar.size() <= decorations.size() / 100, "they hardly come further than they have to: " + tooFar);
        // The slanted end of a wall around a corner can lie in front of a decoration without being what it hangs on.
        check(tooLittle.size() <= decorations.size() / 500, place.name + ": these have to come further: " + tooLittle);
        check(place == VARROCK_SEWERS || inside > 50, "some lie inside of their wall");
    }

    /** The opaque faces of what a decoration hangs on: the walls of its tile and the next, or those across the tile. */
    private static List<double[][]> wall(FarScene scene, int plane, int x, int y, int lookX, int lookY) {
        List<double[][]> faces = new ArrayList<>();
        Tile tile = scene.sceneGraph().tiles[plane][x][y];
        if (lookX != 0 && lookY != 0) {
            for (int index = 0; index < tile.anInt1407; index++) {
                ScenegraphRelated5 object = tile.class5[index];
                if ((object.aByte126 & 0x1f) == 9)
                    faces(faces, scene, object.entity, object.anInt118, object.anInt115, object.anInt114, object.anInt116);
            }
            return faces;
        }
        for (Tile at : new Tile[] {tile, scene.sceneGraph().tiles[plane][x - lookX][y - lookY]}) {
            if (at == null || at.aClass44_1403 == null) continue;
            ScenegraphMember44 wall = at.aClass44_1403;
            for (Entity part : new Entity[] {wall.aClass50_Sub1_Sub4_724, wall.aClass50_Sub1_Sub4_725})
                faces(faces, scene, part, 0, wall.anInt720, wall.anInt719, wall.anInt721);
        }
        return faces;
    }

    private static void faces(List<double[][]> faces, FarScene scene, Entity entity, int yaw, int x, int height, int y) {
        if (!(entity instanceof Model model)) return;
        double sine = Math.sin(yaw * Math.PI / 1024);
        double cosine = Math.cos(yaw * Math.PI / 1024);
        for (int face = 0; face < model.faceCount; face++) {
            if (model.faceRenderTypes != null && model.faceRenderTypes[face] == -1
                    || model.faceTransparency != null && model.faceTransparency[face] != 0) continue;
            int[] corners = {model.faceIndicesX[face], model.faceIndicesY[face], model.faceIndicesZ[face]};
            double[][] points = new double[3][];
            for (int corner = 0; corner < 3; corner++) {
                double east = model.verticesX[corners[corner]];
                double north = model.verticesZ[corners[corner]];
                points[corner] = new double[] {scene.baseX() * 128 + x + north * sine + east * cosine,
                        height + model.verticesY[corners[corner]], scene.baseY() * 128 + y + north * cosine - east * sine};
            }
            faces.add(points);
        }
    }

    /** The same direction with a length of 1. */
    private static double[] sum(double[] first, double[] second) {
        double[] sum = {first[0] + second[0], first[1] + second[1], first[2] + second[2]};
        double length = Math.sqrt(dot(sum, sum));
        return new double[] {sum[0] / length, sum[1] / length, sum[2] / length};
    }

    private static double[] minus(double[] vector) {
        return new double[] {-vector[0], -vector[1], -vector[2]};
    }

    /** How far a face that looks the given way lies in that direction, or infinity if it is not there. */
    private static double distance(double[] from, double[] way, double[][] face) {
        double[] normal = normal(face);
        double steep = dot(normal, way);
        if (steep <= 0.2 * Math.sqrt(dot(normal, normal))) return Double.POSITIVE_INFINITY;
        double distance = dot(normal, new double[] {face[0][0] - from[0], face[0][1] - from[1], face[0][2] - from[2]}) / steep;
        if (distance < 0) return Double.POSITIVE_INFINITY;
        double[] at = {from[0] + distance * way[0], from[1] + distance * way[1], from[2] + distance * way[2]};
        for (int corner = 0; corner < 3; corner++)
            if (dot(normal, normal(new double[][] {face[corner], face[(corner + 1) % 3], at})) < 0)
                return Double.POSITIVE_INFINITY;
        return distance;
    }

    /** Points to where a face can be seen from, for corners as x, height and y. */
    private static double[] normal(double[][] corners) {
        double[] first = new double[3];
        double[] second = new double[3];
        for (int axis = 0; axis < 3; axis++) {
            first[axis] = corners[1][axis] - corners[0][axis];
            second[axis] = corners[2][axis] - corners[0][axis];
        }
        return new double[] {first[1] * second[2] - first[2] * second[1], first[2] * second[0] - first[0] * second[2],
                first[0] * second[1] - first[1] * second[0]};
    }

    private static double dot(double[] first, double[] second) {
        return first[0] * second[0] + first[1] * second[1] + first[2] * second[2];
    }

    private static boolean owns(Tile tile, int x, int y, int wide, int deep) {
        if (tile == null) return false;
        if (wide == 0 && deep == 0 && (tile.aClass44_1403 != null || tile.aClass35_1404 != null || tile.aClass28_1405 != null))
            return true;
        for (int index = 0; index < tile.anInt1407; index++) {
            ScenegraphRelated5 object = tile.class5[index];
            if (object.anInt119 == x && object.anInt121 == y && object.anInt120 - x == wide && object.anInt122 - y == deep)
                return true;
        }
        return false;
    }

    /**
     * The client draws an object as soon as one of its tiles shows, and what is under a bridge together with the bridge.
     * So the logical planes in the ring have to follow the lowest tile and the bridge.
     */
    private static void planes() {
        FarScene scene = scene(LUMBRIDGE, 48);
        Tile corner = tile(scene, 3212, 3232);
        ScenegraphRelated5 tree = corner.class5[0];
        check(tree.anInt120 > tree.anInt119, "the tree stands on several tiles");
        for (int x = tree.anInt119; x <= tree.anInt120; x++)
            for (int y = tree.anInt121; y <= tree.anInt122; y++) scene.sceneGraph().tiles[0][x][y].anInt1411 = 3;
        scene.sceneGraph().tiles[0][tree.anInt120][tree.anInt122].anInt1411 = 2;
        Tile bridge = null;
        for (Tile[] column : scene.sceneGraph().tiles[0])
            for (Tile tile : column)
                if (tile != null && tile.aClass50_Sub3_1419 != null) bridge = tile;
        Tile water = bridge.aClass50_Sub3_1419;
        for (Tile tile : new Tile[] {bridge, water}) {
            tile.aClass44_1403 = null;
            tile.aClass35_1404 = null;
            tile.aClass28_1405 = null;
            tile.anInt1407 = 0;
        }
        // The water under the bridge gets the tree as well, once as a wall and once as an object.
        bridge.anInt1411 = 2;
        water.anInt1411 = 0;
        water.aClass44_1403 = new ScenegraphMember44();
        water.aClass44_1403.aClass50_Sub1_Sub4_724 = tree.entity;
        ScenegraphRelated5 sunken = new ScenegraphRelated5();
        sunken.entity = tree.entity;
        sunken.anInt119 = sunken.anInt120 = bridge.anInt1398;
        sunken.anInt121 = sunken.anInt122 = bridge.anInt1399;
        water.class5[0] = sunken;
        water.anInt1407 = 1;
        Ring ring = new Ring(FarSceneExtractor.extract(scene).ring());
        int[] stands = {scene.baseX() + tree.anInt119, scene.baseY() + tree.anInt121, scene.baseX() + tree.anInt120,
                scene.baseY() + tree.anInt122};
        int bridgeX = scene.baseX() + bridge.anInt1398;
        int bridgeY = scene.baseY() + bridge.anInt1399;
        int[] sinks = {bridgeX, bridgeY, bridgeX, bridgeY};
        int standing = 0;
        int sinking = 0;
        for (int index = 0; index < ring.ring.triangles(); index++) {
            boolean tall = ring.onTiles(index, stands);
            if (!tall && !ring.onTiles(index, sinks)) continue;
            Triangle triangle = ring.triangle(index);
            check(triangle.logicalPlane() == 2 && triangle.arrayPlane() == 0, "a face of " + (tall ? "the tree" : "the bridge")
                    + " is hidden above plane " + triangle.logicalPlane() + " and lies on " + triangle.arrayPlane());
            if (tall) standing++;
            else sinking++;
        }
        check(standing > 10 && sinking == 2 * standing, "the tree is there once and twice under the bridge: " + standing
                + " and " + sinking + " faces");
    }

    /** What a triangle looks like on the screen. A flat face has the same value at its corners. */
    private record Drawn(int xA, int yA, int xB, int yB, int xC, int yC, int valueA, int valueB, int valueC, int texture,
            int transparency) { }

    /** The camera of a picture, with the integer maths of the client. */
    private record View(int x, int height, int y, int yaw, int pitch, int plane) {

        /** Right, down and away of a point, all in units from the camera. */
        int[] seen(int pointX, int pointHeight, int pointY) {
            int sinYaw = ThreeDimensionalCanvas.sineTable[yaw];
            int cosYaw = ThreeDimensionalCanvas.cosineTable[yaw];
            int sinPitch = ThreeDimensionalCanvas.sineTable[pitch];
            int cosPitch = ThreeDimensionalCanvas.cosineTable[pitch];
            int right = (pointY - y) * sinYaw + (pointX - x) * cosYaw >> 16;
            int level = (pointY - y) * cosYaw - (pointX - x) * sinYaw >> 16;
            return new int[] {right, (pointHeight - height) * cosPitch - level * sinPitch >> 16,
                    (pointHeight - height) * sinPitch + level * cosPitch >> 16};
        }
    }

    /**
     * Draws the far scene with the client's traversal from cameras all over it, and looks for each of the triangles in the
     * other one. The traversal leaves out what is further away or not in view, so a triangle of the ring is only missed
     * there if it is close, lies in the picture as a whole, and the client's tables say that its tile is visible.
     */
    private static void sameAsDrawn(Place place, FarScene scene, Ring ring) {
        int[] palette = ThreeDimensionalCanvas.anIntArray1548;
        // The colour of a flat face is the index it comes from.
        ThreeDimensionalCanvas.anIntArray1548 = Model.colorLookupTable = IntStream.range(0, 0x10000).toArray();
        GpuRenderer.setBackend(RECORDER);
        int[] pixels = new int[WIDTH * HEIGHT];
        Drawable.putPixels(WIDTH, HEIGHT, pixels);
        ThreeDimensionalCanvas.init3D(WIDTH, HEIGHT);
        SceneGraph.setCameraZoom(SCALE);
        ThreeDimensionalCanvas.projectionScale = SCALE;
        int[] tableHeights = new int[9];
        for (int index = 0; index < tableHeights.length; index++) {
            int angle = 128 + index * 32 + 15;
            tableHeights[index] = (600 + angle * 3) * ThreeDimensionalCanvas.sineTable[angle] >> 16;
        }
        SceneGraph.preCalcFrustrumTable(tableHeights, WIDTH, HEIGHT, 500, 800, false);
        // Nothing hides behind the walls of the last scene.
        Arrays.fill(SceneGraph.anIntArray488, 0);
        int shaded = 0;
        int textured = 0;
        List<Double> texelsApart = new ArrayList<>();
        List<Double> tiltedApart = new ArrayList<>();
        List<Double> groundApart = new ArrayList<>();
        for (int number = 0; number < 16; number++) {
            int tileX = 30 + number * 53 % (scene.size() - 60);
            int tileY = 30 + number * 89 % (scene.size() - 60);
            int pitch = 128 + number * 71 % 256;
            // Higher than any roof, because the client cuts off faces that reach behind the camera.
            View view = new View(tileX * 128 + 64, scene.heights()[0][tileX][tileY] - 1500, tileY * 128 + 64,
                    number * 197 % 2048, pitch, number % 4);
            check(GpuRenderer.render(pixels, WIDTH, HEIGHT, 0, false, new GpuCamera(), () -> scene.sceneGraph()
                    .method280(view.x, view.plane, 0, view.height, view.y, view.yaw, view.pitch)), "the scene is recorded");
            Map<Drawn, Integer> recorded = new HashMap<>();
            Map<Drawn, float[]> bases = new HashMap<>();
            RECORDER.read(recorded, bases);
            Map<Drawn, Integer> drawn = new HashMap<>();
            Map<Drawn, Integer> sure = new HashMap<>();
            int[] near = ring.ring.chunks().stream().filter(chunk -> Math.abs(chunk.x() * 8 - scene.baseX() - tileX) < 48
                    && Math.abs(chunk.y() * 8 - scene.baseY() - tileY) < 48).flatMapToInt(Ring::numbers).toArray();
            for (int index : near) {
                Triangle triangle = ring.triangle(index);
                int[][] corners = new int[3][];
                boolean close = true;
                for (int corner = 0; corner < 3; corner++) {
                    int x = triangle.x[corner] - scene.baseX() * 128;
                    int y = triangle.y[corner] - scene.baseY() * 128;
                    close &= Math.abs(x - view.x) < 45 * 128 && Math.abs(y - view.y) < 45 * 128;
                    corners[corner] = view.seen(x, triangle.height[corner], y);
                    close &= corners[corner][2] >= NEAR;
                }
                if (!close || triangle.logicalPlane() > view.plane) continue;
                Drawn face = drawn(triangle, corners);
                if (!front(face)) continue;
                drawn.merge(face, 1, Integer::sum);
                boolean expected = expected(scene, view, triangle, corners);
                if (expected) sure.merge(face, 1, Integer::sum);
                if (recorded.containsKey(face)) {
                    // Two leaves in the same place, with the texture turned on one of them, cannot be told apart here.
                    if (triangle.kind() == GpuTriangleStream.TEXTURE && recorded.get(face) == 1)
                        (!triangle.scenery() ? groundApart : flat(corners, bases.get(face)) ? texelsApart : tiltedApart)
                                .add(apart(triangle, corners, bases.get(face)));
                } else if (expected) {
                    throw new AssertionError(place.name + ": the client does not draw " + face + " of the tile "
                            + triangle.tileX() + "," + triangle.tileY() + ", scenery " + triangle.scenery() + ", from "
                            + view);
                }
            }
            for (Map.Entry<Drawn, Integer> face : recorded.entrySet()) {
                check(drawn.containsKey(face.getKey()), place.name + ": the ring does not have " + face.getKey() + " from "
                        + view);
                check(sure.getOrDefault(face.getKey(), 0) <= face.getValue(), place.name + ": the ring has "
                        + face.getKey() + " more often than the client draws it from " + view);
                if (face.getKey().texture == -1) shaded++;
                else textured++;
            }
        }
        ThreeDimensionalCanvas.anIntArray1548 = Model.colorLookupTable = palette;
        double[] ground = groundApart.stream().mapToDouble(Double::doubleValue).sorted().toArray();
        double[] scenery = texelsApart.stream().mapToDouble(Double::doubleValue).sorted().toArray();
        double[] tilted = tiltedApart.stream().mapToDouble(Double::doubleValue).sorted().toArray();
        System.out.printf(Locale.ROOT, "%s: all %d shaded and %d textured triangles are in the ring, and no others; the"
                        + " textures are apart by %s texels on the ground, %s on %d flat faces of scenery and %s on %d others%n",
                place.name, shaded, textured, spread(ground), spread(scenery), scenery.length, spread(tilted), tilted.length);
        check(shaded > 100_000 && textured > 1000, "enough is drawn");
        // The client rounds the corners of the texture to whole units, and a tile has as many of them as texels.
        check(ground[ground.length - 1] < 6, "the textures of the ground lie where the client has them");
        // Faces that are not flat on their texture have it elsewhere from every side, so they do not count. Small ones round
        // more.
        check(scenery[scenery.length / 2] < 3 && scenery[scenery.length * 9 / 10] < 40, "most textures of scenery do too");
    }

    private static String spread(double[] sorted) {
        return String.format(Locale.ROOT, "%.1f (half), %.1f (90%%), %.1f (99%%)", sorted[sorted.length / 2],
                sorted[sorted.length * 9 / 10], sorted[sorted.length * 99 / 100]);
    }

    private static Drawn drawn(Triangle triangle, int[][] corners) {
        int[] x = new int[3];
        int[] y = new int[3];
        for (int corner = 0; corner < 3; corner++) {
            x[corner] = WIDTH / 2 + corners[corner][0] * SCALE / corners[corner][2];
            y[corner] = HEIGHT / 2 + corners[corner][1] * SCALE / corners[corner][2];
        }
        return new Drawn(x[0], y[0], x[1], y[1], x[2], y[2], triangle.value[0], triangle.value[1], triangle.value[2],
                triangle.kind() == GpuTriangleStream.TEXTURE ? triangle.data : -1, triangle.transparency());
    }

    private static boolean front(Drawn face) {
        return (long) (face.xA - face.xB) * (face.yC - face.yB) - (long) (face.yA - face.yB) * (face.xC - face.xB) > 0;
    }

    private static boolean expected(FarScene scene, View view, Triangle triangle, int[][] corners) {
        Drawn face = drawn(triangle, corners);
        for (int[] point : new int[][] {{face.xA, face.yA}, {face.xB, face.yB}, {face.xC, face.yC}})
            if (point[0] < 0 || point[0] >= WIDTH || point[1] < 0 || point[1] >= HEIGHT) return false;
        for (int[] corner : corners) if (corner[2] < NEAR + 300 || corner[2] > 2500) return false;
        int west = triangle.tileX() - scene.baseX();
        int south = triangle.tileY() - scene.baseY();
        int east = triangle.scenery() ? triangle.footprint[2] - scene.baseX() : west;
        int north = triangle.scenery() ? triangle.footprint[3] - scene.baseY() : south;
        for (int x = west; x <= east; x++) {
            for (int y = south; y <= north; y++) {
                int apartX = x - (view.x >> 7);
                int apartY = y - (view.y >> 7);
                if (Math.abs(apartX) >= RADIUS || Math.abs(apartY) >= RADIUS) continue;
                Tile tile = scene.sceneGraph().tiles[triangle.arrayPlane()][x][y];
                if (tile != null && tile.anInt1411 <= view.plane
                        && SceneGraph.aBooleanArrayArray507[apartX + RADIUS][apartY + RADIUS]) return true;
            }
        }
        return false;
    }

    /** Whether the corners are equally far from the plane of the texture, give or take what the client rounds. */
    private static boolean flat(int[][] corners, float[] basis) {
        double length = Math.sqrt(basis[6] * (double) basis[6] + basis[7] * (double) basis[7] + basis[8] * (double) basis[8]);
        double[] away = Arrays.stream(corners).mapToDouble(corner -> dot(basis, 6, corner) / length).sorted().toArray();
        return away[2] - away[0] < 3;
    }

    /** How far the ring's place in the texture is from the client's at the corners, in texels, at most. */
    private static double apart(Triangle triangle, int[][] corners, float[] basis) {
        double most = 0;
        for (int corner = 0; corner < 3; corner++) {
            double depth = dot(basis, 6, corners[corner]);
            if (depth == 0) return 0;
            most = Math.max(most, Math.abs(128 * dot(basis, 0, corners[corner]) / depth - triangle.u[corner]));
            most = Math.max(most, Math.abs(128 * dot(basis, 3, corners[corner]) / depth - triangle.v[corner]));
        }
        return most;
    }

    private static double dot(float[] basis, int at, int[] point) {
        return (double) basis[at] * point[0] + (double) basis[at + 1] * point[1] + (double) basis[at + 2] * point[2];
    }

    /** One known object of every kind is where the map has it, with every face that shows. */
    private static void knownObjects(FarScene scene, FarSceneExtractor.Extraction extraction, Ring ring) {
        check(extraction.triangles().values().stream().allMatch(count -> count > 1000), "Lumbridge has something of every kind: "
                + extraction.triangles());
        Tile castle = tile(scene, 3201, 3210);
        ScenegraphMember44 wall = castle.aClass44_1403;
        check(object(wall.uid) == 1911, "the castle has a wall at 3201,3210: " + object(wall.uid));
        inRing(ring, (Model) wall.aClass50_Sub1_Sub4_724, scene, wall.anInt720, wall.anInt719, wall.anInt721, 3201, 3210,
                3201, 3210);
        ScenegraphMember35 slit = tile(scene, 3201, 3212).aClass35_1404;
        check(object(slit.anInt609) == 1646 && slit.anInt607 == 0, "an arrow slit is in that wall: " + object(slit.anInt609));
        inRing(ring, (Model) slit.aClass50_Sub1_Sub4_608, scene, slit.anInt604, slit.anInt603, slit.anInt605, 3201, 3212, 3201,
                3212);
        ScenegraphMember28 grass = tile(scene, 3203, 3211).aClass28_1405;
        check(object(grass.anInt571) == 4735, "grass grows at 3203,3211: " + object(grass.anInt571));
        inRing(ring, (Model) grass.aClass50_Sub1_Sub4_570, scene, grass.anInt568, grass.anInt567, grass.anInt569, 3203, 3211,
                3203, 3211);
        ScenegraphRelated5 tree = tile(scene, 3212, 3232).class5[0];
        check("Tree".equals(ObjectDefinition.forId(object(tree.anInt125)).name), "a tree stands at 3212,3232");
        inRing(ring, (Model) tree.entity, scene, tree.anInt115, tree.anInt114, tree.anInt116, 3212, 3232, 3212 + tree.anInt120
                - tree.anInt119, 3232 + tree.anInt122 - tree.anInt121);
        ScenegraphRelated5 fountain = null;
        for (int x = 3218; x < 3226; x++) {
            for (int y = 3205; y < 3220; y++) {
                Tile tile = tile(scene, x, y);
                for (int index = 0; tile != null && index < tile.anInt1407; index++)
                    if ("Fountain".equals(ObjectDefinition.forId(object(tile.class5[index].anInt125)).name))
                        fountain = tile.class5[index];
            }
        }
        check(fountain != null && fountain.anInt120 > fountain.anInt119 && fountain.anInt122 > fountain.anInt121,
                "the yard has a fountain of several tiles");
        inRing(ring, (Model) fountain.entity, scene, fountain.anInt115, fountain.anInt114, fountain.anInt116,
                scene.baseX() + fountain.anInt119, scene.baseY() + fountain.anInt121, scene.baseX() + fountain.anInt120,
                scene.baseY() + fountain.anInt122);
        sails(scene, extraction, ring);
    }

    /** The mill north west of Lumbridge turns, so it is on the list and stands still in the ring. */
    private static void sails(FarScene scene, FarSceneExtractor.Extraction extraction, Ring ring) {
        List<FarSceneExtractor.AnimatedObject> found = extraction.animated().stream()
                .filter(object -> "Sails".equals(ObjectDefinition.forId(object.id()).name)).toList();
        check(found.size() == 1, "one mill has sails: " + found);
        FarSceneExtractor.AnimatedObject sails = found.get(0);
        ScenegraphRelated5 object = Arrays.stream(scene.sceneGraph().tiles).map(plane -> plane[sails.minTileX() - scene.baseX()]
                        [sails.minTileY() - scene.baseY()]).filter(tile -> tile != null && tile.anInt1407 > 0)
                .flatMap(tile -> Arrays.stream(tile.class5, 0, tile.anInt1407))
                .filter(candidate -> candidate.entity instanceof GameObject).findFirst().orElseThrow();
        GameObject entity = (GameObject) object.entity;
        check(sails.id() == 1779 && sails.type() == 10 && sails.yaw() == object.anInt118 && sails.orientation() == entity.anInt1722
                        && sails.x() == scene.baseX() * 128 + object.anInt115 && sails.height() == object.anInt114
                        && sails.y() == scene.baseY() * 128 + object.anInt116
                        && sails.maxTileX() - sails.minTileX() == object.anInt120 - object.anInt119
                        && sails.maxTileY() - sails.minTileY() == object.anInt122 - object.anInt121,
                "the sails are listed as they stand: " + sails);
        Model model = ObjectDefinition.forId(sails.id()).method431(sails.type(), sails.orientation(), sails.southWest(),
                sails.southEast(), sails.northEast(), sails.northWest(), entity.aClass14_1724.anIntArray295[entity.frame]);
        inRing(ring, model, scene, object.anInt115, object.anInt114, object.anInt116, sails.minTileX(), sails.minTileY(),
                sails.maxTileX(), sails.maxTileY());
        int sloping = 0;
        for (FarSceneExtractor.AnimatedObject other : extraction.animated()) {
            int x = other.minTileX() - scene.baseX();
            int y = other.minTileY() - scene.baseY();
            List<Integer> corners = List.of(other.southWest(), other.southEast(), other.northEast(), other.northWest());
            // Things below the bridge or of a tile that was moved down have the ground of another plane than their own.
            check(Arrays.stream(scene.heights()).anyMatch(heights -> corners.equals(List.of(heights[x][y], heights[x + 1][y],
                    heights[x + 1][y + 1], heights[x][y + 1]))), "the ground under " + other);
            if (new HashSet<>(corners).size() == 4) sloping++;
        }
        check(sloping > 0, "some stand on ground that slopes both ways");
        int listed = 0;
        for (Tile[][] plane : scene.sceneGraph().tiles)
            for (int column = 0; column < scene.size(); column++)
                for (int row = 0; row < scene.size(); row++) listed += animated(plane[column][row], column, row);
        check(extraction.animated().size() == listed, "every animated object is listed: " + extraction.animated().size()
                + " of " + listed);
    }

    /** The animated objects of a tile that the client draws. Under a bridge that is one wall and the objects. */
    private static int animated(Tile tile, int x, int y) {
        if (tile == null) return 0;
        int count = animatedObjects(tile, x, y);
        Tile below = tile.aClass50_Sub3_1419;
        if (below != null) {
            count += animatedObjects(below, x, y);
            if (below.aClass44_1403 != null && below.aClass44_1403.aClass50_Sub1_Sub4_724 instanceof GameObject) count++;
        }
        ScenegraphMember44 wall = tile.aClass44_1403;
        if (wall != null && wall.aClass50_Sub1_Sub4_724 instanceof GameObject) count++;
        if (wall != null && wall.aClass50_Sub1_Sub4_725 instanceof GameObject) count++;
        ScenegraphMember35 decoration = tile.aClass35_1404;
        // The kind that crosses a corner on both sides is there twice.
        if (decoration != null && decoration.aClass50_Sub1_Sub4_608 instanceof GameObject)
            count += (decoration.anInt606 & 0x300) == 0x300 ? 2 : 1;
        if ((tile.class3 != null || tile.class20 != null) && tile.aClass28_1405 != null
                && tile.aClass28_1405.aClass50_Sub1_Sub4_570 instanceof GameObject) count++;
        return count;
    }

    private static int animatedObjects(Tile tile, int x, int y) {
        int count = 0;
        for (int index = 0; index < tile.anInt1407; index++)
            if (tile.class5[index].entity instanceof GameObject && tile.class5[index].anInt119 == x
                    && tile.class5[index].anInt121 == y) count++;
        return count;
    }

    private static Tile tile(FarScene scene, int x, int y) {
        return scene.sceneGraph().tiles[0][x - scene.baseX()][y - scene.baseY()];
    }

    private static int object(int uid) {
        return uid >> 14 & 0x7fff;
    }

    /**
     * Every face of the model that shows is in the ring once, on exactly these tiles. Its texture lies there as the three
     * vertices of the model place it.
     */
    private static void inRing(Ring ring, Model model, FarScene scene, int x, int height, int y, int... footprint) {
        List<Triangle> found = IntStream.range(0, ring.ring.triangles()).filter(index -> ring.onTiles(index, footprint))
                .mapToObj(ring::triangle).collect(Collectors.toCollection(ArrayList::new));
        String name = "the object at " + Arrays.toString(footprint);
        Set<List<Integer>> faces = new HashSet<>();
        int shown = 0;
        for (int face = 0; face < model.faceCount; face++) {
            int type = model.faceRenderTypes == null ? 0 : model.faceRenderTypes[face];
            if (type == -1) continue;
            shown++;
            List<Integer> corners = new ArrayList<>();
            for (int vertex : new int[] {model.faceIndicesX[face], model.faceIndicesY[face], model.faceIndicesZ[face]})
                corners.addAll(List.of(scene.baseX() * 128 + x + model.verticesX[vertex], height + model.verticesY[vertex],
                        scene.baseY() * 128 + y + model.verticesZ[vertex]));
            faces.add(corners);
            Triangle triangle = found.stream().filter(candidate -> corners(candidate).equals(corners)).findFirst()
                    .orElseThrow(() -> new AssertionError(name + " has the face " + corners));
            found.remove(triangle);
            check((type & 2) != 0 == (triangle.kind() == GpuTriangleStream.TEXTURE), name + " has textures where the model does");
            if ((type & 2) != 0) texture(name, model, face, triangle);
        }
        check(shown > 5, name + " shows " + shown + " faces");
        check(found.stream().noneMatch(left -> faces.contains(corners(left))), name + " is there once");
    }

    private static List<Integer> corners(Triangle triangle) {
        List<Integer> corners = new ArrayList<>();
        for (int corner = 0; corner < 3; corner++)
            corners.addAll(List.of(triangle.x[corner], triangle.height[corner], triangle.y[corner]));
        return corners;
    }

    /** From u and v, the way the model places its texture leads back to the corner, if that lies on its plane. */
    private static void texture(String name, Model model, int face, Triangle triangle) {
        int place = model.faceRenderTypes[face] >> 2;
        check(triangle.data == model.colors[face], name + " has the texture " + model.colors[face]);
        double[] origin = vertex(model, model.textureVertexIndicesA[place]);
        double[] across = vertex(model, model.textureVertexIndicesB[place]);
        double[] up = vertex(model, model.textureVertexIndicesC[place]);
        int[] vertices = {model.faceIndicesX[face], model.faceIndicesY[face], model.faceIndicesZ[face]};
        for (int corner = 0; corner < 3; corner++) {
            double[] vertex = vertex(model, vertices[corner]);
            double[] away = new double[3];
            for (int axis = 0; axis < 3; axis++)
                away[axis] = vertex[axis] - origin[axis] - triangle.u[corner] / 128 * (across[axis] - origin[axis])
                        - triangle.v[corner] / 128 * (up[axis] - origin[axis]);
            // What is left is the way from the plane to the corner, which has a right angle with both sides.
            for (double[] side : new double[][] {across, up}) {
                double along = 0;
                double length = 0;
                for (int axis = 0; axis < 3; axis++) {
                    along += away[axis] * (side[axis] - origin[axis]);
                    length += (side[axis] - origin[axis]) * (side[axis] - origin[axis]);
                }
                check(Math.abs(along) <= 0.01 * length, name + " has its texture " + along / length + " apart");
            }
        }
    }

    private static double[] vertex(Model model, int index) {
        return new double[] {model.verticesX[index], model.verticesY[index], model.verticesZ[index]};
    }

    /** Objects that are animated ask for their models when they are extracted. Without them they are left out. */
    private static void requestsNothing() {
        FarScene scene = scene(LUMBRIDGE, 0);
        FarSceneExtractor.Extraction whole = FarSceneExtractor.extract(scene);
        ModelHeader[] headers = Model.modelHeaders.clone();
        Arrays.fill(Model.modelHeaders, null);
        ObjectDefinition.aClass33_762.clear();
        FarSceneExtractor.Extraction without = FarSceneExtractor.extract(scene);
        System.arraycopy(headers, 0, Model.modelHeaders, 0, headers.length);
        check(cache.fetcher.method333() == 0, "an extraction requests nothing: " + cache.fetcher.method333());
        check(Model.modelProvider == cache.fetcher, "the client requests models as before afterwards");
        check(without.ring().triangles() < whole.ring().triangles()
                        && without.animated().size() == whole.animated().size() && !whole.animated().isEmpty(),
                "an object without its model is only on the list: " + without.ring().triangles() + " of "
                        + whole.ring().triangles() + " triangles, " + without.animated().size() + " objects");
    }

    /** A texture that no texture set has, in the middle of the scene. */
    private static void failure() {
        FarScene scene = scene(LUMBRIDGE, 0);
        scene.sceneGraph().tiles[0][50][50].class20 = null;
        scene.sceneGraph().tiles[0][50][50].class3 = new ScenegraphMember3(1, 1, 1, 1, 64, 0, true);
        try {
            FarSceneExtractor.extract(scene);
        } catch (IllegalArgumentException expected) {
            check(Model.modelProvider == cache.fetcher, "the client requests models as before after a failure");
            return;
        }
        throw new AssertionError("a texture that does not exist cannot be extracted");
    }

    /** Prints a table of what the rings cost. */
    private static void measure() {
        System.out.println("| Place | S | Build | Extract | Triangles | Ring | Ground | Walls | On walls | On the ground | Objects"
                + " | Transparent | Textured | Animated |");
        System.out.println("| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |");
        for (Place place : new Place[] {LUMBRIDGE, VARROCK, FALADOR, WILDERNESS}) {
            for (int padding : PADDINGS) {
                double[] build = new double[7];
                double[] extract = new double[build.length];
                FarSceneExtractor.Extraction extraction = null;
                for (int round = 0; round < build.length; round++) {
                    extraction = null;
                    // loadRegion drops both caches of models and collects the garbage before it builds.
                    ObjectDefinition.aClass33_762.clear();
                    ObjectDefinition.lruHashTable.clear();
                    System.gc();
                    long start = System.nanoTime();
                    FarScene scene = scene(place, padding);
                    long built = System.nanoTime();
                    extraction = FarSceneExtractor.extract(scene);
                    build[round] = (built - start) / 1e6;
                    extract[round] = (System.nanoTime() - built) / 1e6;
                }
                Arrays.sort(build);
                Arrays.sort(extract);
                Map<FarSceneExtractor.Part, Integer> parts = extraction.triangles();
                int transparent = extraction.ring().chunks().stream().mapToInt(FarRing.Chunk::transparentCount).sum();
                ByteBuffer vertices = extraction.ring().vertices();
                int textured = 0;
                for (int at = FarRing.FACE_OFFSET; at < vertices.limit(); at += 3 * FarRing.VERTEX_BYTES)
                    if ((vertices.getInt(at) & FarRing.KIND_MASK) == GpuTriangleStream.TEXTURE) textured++;
                System.out.printf(Locale.ROOT, "| %s | %d | %.0f ms | %.0f ms | %,d | %.0f MB | %,d | %,d | %,d | %,d | %,d | %,d"
                                + " | %,d | %d |%n", place.name, 104 + 2 * padding, build[build.length / 2],
                        extract[extract.length / 2], extraction.ring().triangles(), extraction.bytes() / 1e6,
                        parts.get(FarSceneExtractor.Part.SIMPLE_TILES) + parts.get(FarSceneExtractor.Part.COMPLEX_TILES),
                        parts.get(FarSceneExtractor.Part.WALLS), parts.get(FarSceneExtractor.Part.WALL_DECORATIONS),
                        parts.get(FarSceneExtractor.Part.GROUND_DECORATIONS), parts.get(FarSceneExtractor.Part.OBJECTS),
                        transparent, textured, extraction.animated().size());
            }
        }
    }

    /** Extracts the whole map in pieces, so that nothing on it can break the extraction. */
    private static void wholeMap() {
        int scenes = 0;
        int most = 0;
        for (int squareX = 0; squareX < 128; squareX += 3) {
            for (int squareY = 0; squareY < 256; squareY += 3) {
                int x = squareX;
                int y = squareY;
                if (Arrays.stream(cache.fetcher.anIntArray1346).noneMatch(square -> Math.abs((square >> 8) - x) <= 1
                        && Math.abs((square & 0xff) - y) <= 1)) continue;
                Place place = new Place("square " + x + "," + y, x * 64 + 32, y * 64 + 32);
                most = Math.max(most, FarSceneExtractor.extract(scene(place, 48)).ring().triangles());
                scenes++;
            }
        }
        System.out.println("The whole map: " + scenes + " scenes of 200 tiles, at most " + most + " triangles in one");
    }

    /** Keeps the triangles of the last pass. */
    private static final class Recorder implements GpuBackend {

        private ByteBuffer vertices;
        private FloatBuffer bases;

        private void read(Map<Drawn, Integer> triangles, Map<Drawn, float[]> places) {
            for (int at = 0; at < vertices.limit(); at += 3 * GpuTriangleStream.VERTEX_BYTES) {
                int[] x = new int[3];
                int[] y = new int[3];
                int[] value = new int[3];
                int face = vertices.getInt(at + GpuTriangleStream.FACE_OFFSET);
                int data = vertices.getInt(at + GpuTriangleStream.DATA_OFFSET);
                int kind = face & GpuTriangleStream.KIND_MASK;
                for (int corner = 0; corner < 3; corner++) {
                    int vertex = at + corner * GpuTriangleStream.VERTEX_BYTES;
                    x[corner] = (int) vertices.getFloat(vertex + GpuTriangleStream.POSITION_OFFSET);
                    y[corner] = (int) vertices.getFloat(vertex + GpuTriangleStream.POSITION_OFFSET + 4);
                    value[corner] = kind == GpuTriangleStream.FLAT ? data
                            : (int) vertices.getFloat(vertex + GpuTriangleStream.VALUE_OFFSET);
                }
                Drawn drawn = new Drawn(x[0], y[0], x[1], y[1], x[2], y[2], value[0], value[1], value[2],
                        kind == GpuTriangleStream.TEXTURE ? data : -1,
                        face >> GpuTriangleStream.TRANSPARENCY_SHIFT & GpuTriangleStream.TRANSPARENCY_MASK);
                triangles.merge(drawn, 1, Integer::sum);
                if (kind != GpuTriangleStream.TEXTURE) continue;
                float[] basis = new float[GpuTriangleStream.BASIS_FLOATS];
                bases.get((face >>> GpuTriangleStream.BASIS_SHIFT) * GpuTriangleStream.BASIS_FLOATS, basis);
                places.put(drawn, basis);
            }
        }

        @Override
        public String vendor() {
            return "Fake";
        }

        @Override
        public String renderer() {
            return "Fake 9000";
        }

        @Override
        public String version() {
            return "3.3.0 fake";
        }

        @Override
        public int maxSamples() {
            return 0;
        }

        @Override
        public int samplesInUse() {
            return 0;
        }

        @Override
        public void draw(GpuTriangleStream stream, int width, int height, int samples, boolean removeBanding, int centreX,
                int centreY, int projectionScale, GpuCamera camera, int[] target) {
            ByteBuffer drawn = stream.vertices();
            vertices = ByteBuffer.allocate(drawn.remaining()).order(ByteOrder.nativeOrder()).put(drawn).flip();
            FloatBuffer places = stream.bases();
            bases = FloatBuffer.allocate(places.remaining()).put(places).flip();
        }

        @Override
        public void setFarRing(FarRing ring) {
        }

        @Override
        public void textureChanged(int id) {
        }

        @Override
        public void paletteChanged() {
        }

        @Override
        public void close() {
        }
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
