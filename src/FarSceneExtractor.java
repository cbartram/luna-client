import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * Turns a {@link FarScene} into a {@link FarRing}: the ground and the scenery of every tile as triangles in world
 * coordinates, in the order of their corners and with the colours that {@link SceneGraph} and {@link Model} would hand to
 * the fillers of {@link ThreeDimensionalCanvas}.
 *
 * <p>It leaves out what they never draw: ground without a colour, hidden faces, and what lies on the ground of a tile that
 * has none. Items on the ground are left out too. Whatever depends on the camera, such as faces that look away, is up to
 * the one who draws the ring.</p>
 */
final class FarSceneExtractor {

    /** What a triangle belongs to. */
    enum Part { SIMPLE_TILES, COMPLEX_TILES, WALLS, WALL_DECORATIONS, GROUND_DECORATIONS, OBJECTS }

    /**
     * An object that is animated, or whose shape follows from a value the server sends. In the ring it stands still, as it
     * looked when it was extracted. {@code ObjectDefinition.method431} makes its model from the id, the type, the
     * orientation, the four corners and a frame.
     *
     * @param id the object id.
     * @param type the kind of model, {@link GameObject#anInt1721}.
     * @param orientation {@link GameObject#anInt1722}.
     * @param yaw how far to turn the model after that, where 2048 is a full turn.
     * @param x where the model stands: the world tile x times 128 plus the place in the tile, and the same for {@code y}.
     * @param height the height it stands at, which grows downwards.
     * @param southWest the height of the ground at that corner of its first tile, and the same for the next three.
     * @param logicalPlane the plane that decides whether a roof hides it, as in {@link FarRing}.
     * @param arrayPlane the plane of its tile in the arrays of the scene.
     * @param minTileX the lowest world tile x it stands on. The others are its other edges, all included.
     */
    record AnimatedObject(int id, int type, int orientation, int yaw, int x, int height, int y, int southWest,
            int southEast, int northEast, int northWest, int logicalPlane, int arrayPlane, int minTileX, int minTileY,
            int maxTileX, int maxTileY) { }

    /**
     * What one far scene gives.
     *
     * @param animated the objects that do not stand still in the scene of the game. Those that show nothing at the moment
     *         are listed too.
     * @param triangles how many triangles of the ring belong to each part, for all parts.
     */
    record Extraction(FarRing ring, List<AnimatedObject> animated, Map<Part, Integer> triangles) {

        /** The size of the vertices, which are kept in direct memory and once more on the GPU. */
        long bytes() {
            return 3L * ring.triangles() * FarRing.VERTEX_BYTES;
        }
    }

    /** The colour of ground that is not drawn. */
    private static final int NO_COLOUR = 12345678;

    /** The types of faces, the lowest two bits of {@link Model#faceRenderTypes}. */
    private static final int FLAT = 1;
    private static final int TEXTURE = 2;
    private static final int TEXTURE_IN_ONE_SHADE = 3;
    private static final int HIDDEN = -1;

    /** The sides of a tile that a decoration stands a little off, facing into a corner. */
    private static final int OFF_THE_WALL = 0x100;
    private static final int OFF_THE_WALL_BACKWARDS = 0x200;

    private static final int TEXELS = 128;

    private final FarScene scene;
    private final Tile[][][] tiles;
    /** The corner of the scene in the units of the ring. */
    private final int west;
    private final int south;

    private final FarRing.Builder builder = new FarRing.Builder();
    private final List<AnimatedObject> animated = new ArrayList<>();
    /** The triangles of each part. */
    private final int[] triangles = new int[Part.values().length];

    /** The tile or object whose faces are being added. */
    private int logicalPlane;
    private int arrayPlane;
    private int minTileX;
    private int minTileY;
    private int maxTileX;
    private int maxTileY;

    /** The vertices of the model or tile whose faces are being added, in the units of the ring. */
    private int[] pointX = new int[1024];
    private int[] pointHeight = new int[1024];
    private int[] pointY = new int[1024];

    /** Where the texture of the face starts, and the way along its u and its v. */
    private int textureX;
    private int textureHeight;
    private int textureY;
    private double acrossX;
    private double acrossHeight;
    private double acrossY;
    private double upX;
    private double upHeight;
    private double upY;

    private FarSceneExtractor(FarScene scene) {
        this.scene = scene;
        tiles = scene.sceneGraph().tiles;
        west = scene.baseX() * 128;
        south = scene.baseY() * 128;
    }

    /**
     * Copies everything there is to see out of the scene, which is not needed afterwards. Only for the game thread, because
     * animated objects take their models from the caches the game uses. Nothing is requested from the server.
     */
    static Extraction extract(FarScene scene) {
        ModelProvider onDemand = Model.modelProvider;
        try {
            // A provider that does nothing, because a model whose file is damaged would be requested.
            Model.modelProvider = new ModelProvider();
            return new FarSceneExtractor(scene).extract();
        } finally {
            Model.modelProvider = onDemand;
            ObjectDefinition.lruHashTable.clear();
        }
    }

    private Extraction extract() {
        for (int x = 0; x < scene.size(); x += FarRing.CHUNK_TILES)
            for (int y = 0; y < scene.size(); y += FarRing.CHUNK_TILES) chunk(x, y);
        Map<Part, Integer> parts = new EnumMap<>(Part.class);
        for (Part part : Part.values()) parts.put(part, triangles[part.ordinal()]);
        return new Extraction(builder.build(), List.copyOf(animated), Collections.unmodifiableMap(parts));
    }

    /** The ground comes first, so that what lies flat on it is on top where both have the same depth. */
    private void chunk(int fromX, int fromY) {
        builder.chunk((scene.baseX() + fromX) / FarRing.CHUNK_TILES, (scene.baseY() + fromY) / FarRing.CHUNK_TILES);
        for (boolean ground : new boolean[] {true, false}) {
            for (int plane = 0; plane < tiles.length; plane++) {
                for (int x = fromX; x < fromX + FarRing.CHUNK_TILES; x++) {
                    for (int y = fromY; y < fromY + FarRing.CHUNK_TILES; y++) {
                        Tile tile = tiles[plane][x][y];
                        if (tile == null) continue;
                        if (ground) ground(tile, plane, x, y);
                        else scenery(tile, plane, x, y);
                    }
                }
            }
        }
    }

    private void ground(Tile tile, int plane, int x, int y) {
        logicalPlane = tile.anInt1411;
        arrayPlane = plane;
        Tile below = tile.aClass50_Sub3_1419;
        if (below != null) surface(below, 0, x, y);
        surface(tile, tile.anInt1400, x, y);
    }

    /**
     * @param heightPlane the plane of its heights, which is another one than its own if the tile was moved down to make a
     *         bridge.
     */
    private void surface(Tile tile, int heightPlane, int x, int y) {
        if (tile.class3 != null) simple(tile.class3, scene.heights()[heightPlane], x, y);
        else if (tile.class20 != null) complex(tile.class20);
    }

    /** The two triangles of {@code SceneGraph.method282}. */
    private void simple(ScenegraphMember3 tile, int[][] heights, int x, int y) {
        // around the tile from the south west over the south east
        point(0, x * 128, heights[x][y], y * 128);
        point(1, x * 128 + 128, heights[x + 1][y], y * 128);
        point(2, x * 128 + 128, heights[x + 1][y + 1], y * 128 + 128);
        point(3, x * 128, heights[x][y + 1], y * 128 + 128);
        int texture = tile.anInt99;
        builder.terrain(logicalPlane, arrayPlane);
        if (texture != -1) {
            if (tile.aBoolean100) placeTexture(0, 1, 3);
            else placeTexture(2, 3, 1);
            textured(Part.SIMPLE_TILES, texture, 0, 2, 3, 1, tile.anInt97, tile.anInt98, tile.anInt96);
            placeTexture(0, 1, 3);
            textured(Part.SIMPLE_TILES, texture, 0, 0, 1, 3, tile.anInt95, tile.anInt96, tile.anInt98);
            return;
        }
        if (tile.anInt97 != NO_COLOUR)
            shaded(Part.SIMPLE_TILES, 0, 0, 2, 3, 1, tile.anInt97, tile.anInt98, tile.anInt96);
        if (tile.anInt95 != NO_COLOUR)
            shaded(Part.SIMPLE_TILES, 0, 0, 0, 1, 3, tile.anInt95, tile.anInt96, tile.anInt98);
    }

    /** The triangles of {@code SceneGraph.method283}. */
    private void complex(ScenegraphMember20 tile) {
        for (int corner = 0; corner < tile.anIntArray403.length; corner++)
            point(corner, tile.anIntArray403[corner], tile.anIntArray404[corner], tile.anIntArray405[corner]);
        builder.terrain(logicalPlane, arrayPlane);
        for (int face = 0; face < tile.anIntArray409.length; face++) {
            int a = tile.anIntArray409[face];
            int b = tile.anIntArray410[face];
            int c = tile.anIntArray411[face];
            int valueA = tile.anIntArray406[face];
            int valueB = tile.anIntArray407[face];
            int valueC = tile.anIntArray408[face];
            if (tile.anIntArray412 != null && tile.anIntArray412[face] != -1) {
                if (tile.aBoolean413) placeTexture(0, 1, 3);
                else placeTexture(a, b, c);
                textured(Part.COMPLEX_TILES, tile.anIntArray412[face], 0, a, b, c, valueA, valueB, valueC);
            } else if (valueA != NO_COLOUR) {
                shaded(Part.COMPLEX_TILES, 0, 0, a, b, c, valueA, valueB, valueC);
            }
        }
    }

    /** What {@code SceneGraph.method281} draws on a tile, wherever the camera is. */
    private void scenery(Tile tile, int plane, int x, int y) {
        arrayPlane = plane;
        Tile below = tile.aClass50_Sub3_1419;
        if (below != null) {
            onTile(tile, x, y);
            ScenegraphMember44 wall = below.aClass44_1403;
            if (wall != null)
                entity(Part.WALLS, wall.aClass50_Sub1_Sub4_724, 0, wall.anInt720, wall.anInt719, wall.anInt721);
            objects(below, x, y);
        }
        onTile(tile, x, y);
        ScenegraphMember44 wall = tile.aClass44_1403;
        if (wall != null) {
            entity(Part.WALLS, wall.aClass50_Sub1_Sub4_724, 0, wall.anInt720, wall.anInt719, wall.anInt721);
            entity(Part.WALLS, wall.aClass50_Sub1_Sub4_725, 0, wall.anInt720, wall.anInt719, wall.anInt721);
        }
        if (tile.aClass35_1404 != null) decoration(tile.aClass35_1404);
        ScenegraphMember28 ground = tile.aClass28_1405;
        if (ground != null && (tile.class3 != null || tile.class20 != null))
            entity(Part.GROUND_DECORATIONS, ground.aClass50_Sub1_Sub4_570, 0, ground.anInt568, ground.anInt567,
                    ground.anInt569);
        objects(tile, x, y);
    }

    /** A decoration can hang on a wall that runs across the tile, on either side of it or on both. */
    private void decoration(ScenegraphMember35 decoration) {
        int sides = decoration.anInt606;
        int turn = decoration.anInt607;
        int x = decoration.anInt604;
        int height = decoration.anInt603;
        int y = decoration.anInt605;
        Entity entity = decoration.aClass50_Sub1_Sub4_608;
        if ((sides & (OFF_THE_WALL | OFF_THE_WALL_BACKWARDS)) == 0)
            entity(Part.WALL_DECORATIONS, entity, turn, x, height, y);
        if ((sides & OFF_THE_WALL) != 0)
            entity(Part.WALL_DECORATIONS, entity, turn * 512 + 256, x + SceneGraph.anIntArray478[turn], height,
                    y + SceneGraph.anIntArray479[turn]);
        if ((sides & OFF_THE_WALL_BACKWARDS) != 0)
            entity(Part.WALL_DECORATIONS, entity, turn * 512 + 1280 & 0x7ff, x + SceneGraph.anIntArray480[turn], height,
                    y + SceneGraph.anIntArray481[turn]);
    }

    /** An object of several tiles is on the list of each. It is added with its south western one. */
    private void objects(Tile tile, int x, int y) {
        for (int index = 0; index < tile.anInt1407; index++) {
            ScenegraphRelated5 object = tile.class5[index];
            if (object.anInt119 != x || object.anInt121 != y) continue;
            minTileX = scene.baseX() + object.anInt119;
            minTileY = scene.baseY() + object.anInt121;
            maxTileX = scene.baseX() + object.anInt120;
            maxTileY = scene.baseY() + object.anInt122;
            logicalPlane = lowestPlane(object);
            entity(Part.OBJECTS, object.entity, object.anInt118, object.anInt115, object.anInt114, object.anInt116);
        }
    }

    /** An object is drawn as soon as one of its tiles is, so the tile that is hidden last decides. */
    private int lowestPlane(ScenegraphRelated5 object) {
        int lowest = Integer.MAX_VALUE;
        for (Tile[][] plane : tiles) {
            for (int x = object.anInt119; x <= object.anInt120; x++) {
                for (int y = object.anInt121; y <= object.anInt122; y++) {
                    Tile tile = plane[x][y];
                    if (tile != null && (holds(tile, object) || holds(tile.aClass50_Sub3_1419, object)))
                        lowest = Math.min(lowest, tile.anInt1411);
                }
            }
        }
        return lowest;
    }

    private static boolean holds(Tile tile, ScenegraphRelated5 object) {
        if (tile == null) return false;
        for (int index = 0; index < tile.anInt1407; index++) if (tile.class5[index] == object) return true;
        return false;
    }

    /** What is added next stands on this tile alone. What is under a bridge is hidden with the bridge. */
    private void onTile(Tile tile, int x, int y) {
        logicalPlane = tile.anInt1411;
        minTileX = maxTileX = scene.baseX() + x;
        minTileY = maxTileY = scene.baseY() + y;
    }

    /**
     * @param yaw how far {@code Model.render} turns the model.
     * @param x the place in the scene in units, and the same for {@code y}.
     */
    private void entity(Part part, Entity entity, int yaw, int x, int height, int y) {
        if (entity == null) return;
        Model model;
        if (entity instanceof GameObject object) {
            animated.add(new AnimatedObject(object.objectId, object.anInt1721, object.anInt1722, yaw, west + x, height,
                    south + y, object.anInt1715, object.anInt1716, object.anInt1717, object.anInt1718, logicalPlane,
                    arrayPlane, minTileX, minTileY, maxTileX, maxTileY));
            model = object.getModel();
            if (model == null) return;
        } else {
            model = (Model) entity;
        }
        place(model, yaw, x, height, y);
        builder.scenery(logicalPlane, arrayPlane, minTileX, minTileY, maxTileX, maxTileY);
        for (int face = 0; face < model.faceCount; face++) face(part, model, face);
    }

    /** Turns the vertices with the integers of {@code Model.render}, and moves them to their place. */
    private void place(Model model, int yaw, int x, int height, int y) {
        if (model.verticesCount > pointX.length) {
            pointX = new int[model.verticesCount];
            pointHeight = new int[model.verticesCount];
            pointY = new int[model.verticesCount];
        }
        int sine = Model.sineTable[yaw];
        int cosine = Model.cosineTable[yaw];
        for (int vertex = 0; vertex < model.verticesCount; vertex++) {
            int vertexX = model.verticesX[vertex];
            int vertexY = model.verticesZ[vertex];
            if (yaw != 0) {
                int turned = vertexY * sine + vertexX * cosine >> 16;
                vertexY = vertexY * cosine - vertexX * sine >> 16;
                vertexX = turned;
            }
            point(vertex, x + vertexX, height + model.verticesY[vertex], y + vertexY);
        }
    }

    /** One face, as {@code Model.drawFace} hands it to the fillers. */
    private void face(Part part, Model model, int face) {
        int type = model.faceRenderTypes == null ? 0 : model.faceRenderTypes[face];
        if (type == HIDDEN) return;
        int a = model.faceIndicesX[face];
        int b = model.faceIndicesY[face];
        int c = model.faceIndicesZ[face];
        int transparency = model.faceTransparency == null ? 0 : model.faceTransparency[face];
        int priority = model.facePriorities == null ? 0 : model.facePriorities[face];
        int valueA = model.faceColorsA[face];
        int kind = type & 3;
        if (kind == FLAT) {
            // As a palette index and not as the colour it has now, so that the ring follows the brightness setting.
            shaded(part, transparency, priority, a, b, c, valueA, valueA, valueA);
            return;
        }
        int valueB = kind == TEXTURE_IN_ONE_SHADE ? valueA : model.faceColorsB[face];
        int valueC = kind == TEXTURE_IN_ONE_SHADE ? valueA : model.faceColorsC[face];
        if (kind != TEXTURE && kind != TEXTURE_IN_ONE_SHADE) {
            shaded(part, transparency, priority, a, b, c, valueA, valueB, valueC);
            return;
        }
        int texture = type >> 2;
        placeTexture(model.textureVertexIndicesA[texture], model.textureVertexIndicesB[texture],
                model.textureVertexIndicesC[texture]);
        textured(part, model.colors[face], priority, a, b, c, valueA, valueB, valueC);
    }

    private void point(int index, int x, int height, int y) {
        pointX[index] = west + x;
        pointHeight[index] = height;
        pointY[index] = south + y;
    }

    private void shaded(Part part, int transparency, int priority, int a, int b, int c, int valueA, int valueB,
            int valueC) {
        builder.gouraud(transparency, priority);
        builder.vertex(pointX[a], pointHeight[a], pointY[a], valueA);
        builder.vertex(pointX[b], pointHeight[b], pointY[b], valueB);
        builder.vertex(pointX[c], pointHeight[c], pointY[c], valueC);
        triangles[part.ordinal()]++;
    }

    private void textured(Part part, int texture, int priority, int a, int b, int c, int shadeA, int shadeB, int shadeC) {
        builder.texture(texture, priority);
        texturedVertex(a, shadeA);
        texturedVertex(b, shadeB);
        texturedVertex(c, shadeC);
        triangles[part.ordinal()]++;
    }

    /**
     * Takes the place in the texture of the point on its plane that is closest to the vertex. All faces of the ground lie on
     * that plane, and most of those of models. For the others the software follows the line of sight to the plane instead,
     * so their texture moves with the camera.
     */
    private void texturedVertex(int index, int shade) {
        double awayX = pointX[index] - textureX;
        double awayHeight = pointHeight[index] - textureHeight;
        double awayY = pointY[index] - textureY;
        double across = acrossX * awayX + acrossHeight * awayHeight + acrossY * awayY;
        double up = upX * awayX + upHeight * awayHeight + upY * awayY;
        builder.vertex(pointX[index], pointHeight[index], pointY[index], shade, (float) across, (float) up);
    }

    /**
     * Places the texture of the next faces. It has its origin at the first of these vertices, u grows towards the second and
     * v towards the third, and both are full there. If they lie on one line there is no such plane, and the face gets the
     * texel at the origin.
     */
    private void placeTexture(int origin, int u, int v) {
        textureX = pointX[origin];
        textureHeight = pointHeight[origin];
        textureY = pointY[origin];
        double uX = pointX[u] - textureX;
        double uHeight = pointHeight[u] - textureHeight;
        double uY = pointY[u] - textureY;
        double vX = pointX[v] - textureX;
        double vHeight = pointHeight[v] - textureHeight;
        double vY = pointY[v] - textureY;
        double uu = uX * uX + uHeight * uHeight + uY * uY;
        double uv = uX * vX + uHeight * vHeight + uY * vY;
        double vv = vX * vX + vHeight * vHeight + vY * vY;
        double area = uu * vv - uv * uv;
        double scale = area == 0 ? 0 : TEXELS / area;
        acrossX = (uX * vv - vX * uv) * scale;
        acrossHeight = (uHeight * vv - vHeight * uv) * scale;
        acrossY = (uY * vv - vY * uv) * scale;
        upX = (vX * uu - uX * uv) * scale;
        upHeight = (vHeight * uu - uHeight * uv) * scale;
        upY = (vY * uu - uY * uv) * scale;
    }
}
