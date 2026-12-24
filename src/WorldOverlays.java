import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.Set;

/**
 * Highlights drawn over the game world: the tile the server has the player on, and the tiles, objects and NPCs the player
 * marked with Shift and a right click.
 * <p>
 * A character walks smoothly on the screen but stands on one tile for the server, which is a step or two ahead of what is
 * drawn. Its true tile is that one, the newest step in its walking queue. An NPC covers a square of tiles that grows from
 * its south west tile, and that tile is what the server measures from.
 * <p>
 * {@link #draw} runs after the world is drawn and before the frame is shown, with the camera of that frame, so the
 * highlights never trail behind the picture. They are drawn into the finished game view, whichever renderer made it.
 */
final class WorldOverlays {
    /** The menu actions of the marks. The first two carry a place in the world, the others an NPC. */
    static final int MARK_TILE_ACTION = 10070, MARK_OBJECT_ACTION = 10071, MARK_NPC_ACTION = 10072,
            MARK_NPCS_ACTION = 10073;
    static final int TRUE_TILE_COLOUR = 0x00ffff, TILE_COLOUR = 0xff981f, OBJECT_COLOUR = 0x00ff00,
            NPC_COLOUR = 0xffff00;
    /** How much of its colour the inside of a shape has, of 256. The south west tile of a large NPC stands out. */
    private static final int FILL = 45, SOUTH_WEST_FILL = 110;
    private static final double LINE_WIDTH = 2;
    /** The tiles along one side of the scene. */
    private static final int SCENE = 104;
    /** The action of the Examine row that every NPC in a menu has. */
    private static final int EXAMINE_NPC_ACTION = 1668;
    /** What the scene's numbers for its models have in the bits for their kind. */
    private static final int OBJECT_KIND = 2;

    private final client game;
    final WorldMarks marks;
    private final WorldProjection camera = new WorldProjection();
    /** How many tiles from the camera the last frame showed the world, or -1 before the first frame. */
    private int radius = -1;
    /** The world position of the scene's corner in the last frame. */
    private int baseX, baseY;
    private JagImageProducer view;
    private double lineWidth;
    private final WorldShape shape = new WorldShape();
    private double[] points = new double[3 * 8];
    /** The points of a model on the screen, of which {@link #drawHull} finds the outermost. */
    private double[] modelX = new double[1024], modelY = new double[1024];
    private int modelPoints;
    private boolean[] visible = new boolean[1024];

    WorldOverlays(client game, WorldMarks marks) {
        this.game = game;
        this.marks = marks;
    }

    /**
     * Draws the highlights into the game view and remembers the camera, which {@link #tileAt} needs.
     *
     * @param view       the game view with the finished world in it
     * @param radius     how many tiles from the camera the world is drawn
     * @param pixelScale how many pixels of the game view are one of the interface
     */
    void draw(JagImageProducer view, int radius, double pixelScale) {
        this.view = view;
        this.radius = radius;
        baseX = game.topLeftTileX;
        baseY = game.topLeftTileY;
        lineWidth = LINE_WIDTH * pixelScale;
        camera.set(game.anInt1216, game.anInt1217, game.anInt1218, game.anInt1219, game.anInt1220,
                ThreeDimensionalCanvas.halfParentWidth, ThreeDimensionalCanvas.halfParentHeight,
                SceneGraph.viewportProjectionScale());
        ClientSettings settings = client.settings;
        if (settings.tileMarks) drawTiles();
        if (settings.objectMarks) drawObjects();
        if (npcMarks() && marks.anyNpcs()) drawNpcs();
        if (settings.trueTile && client.thisPlayer != null)
            drawArea(client.thisPlayer.walkingQueueX[0], client.thisPlayer.walkingQueueY[0], 1, TRUE_TILE_COLOUR, FILL);
    }

    /** Whether marked NPCs are highlighted in any way. */
    private static boolean npcMarks() {
        return client.settings.npcArea || client.settings.npcSouthWestTile || client.settings.npcOutline;
    }

    private void drawTiles() {
        for (WorldMarks.TileMark tile : marks.tiles()) {
            if (tile.plane() == game.plane)
                drawArea(tile.x() - game.topLeftTileX, tile.y() - game.topLeftTileY, 1, TILE_COLOUR, FILL);
        }
    }

    private void drawObjects() {
        for (WorldMarks.ObjectMark object : marks.objects()) {
            int x = object.x() - game.topLeftTileX, y = object.y() - game.topLeftTileY;
            if (object.plane() != game.plane || !inView(x, y, 1)) continue;
            modelPoints = 0;
            addObject(game.sceneGraph.tiles[game.plane][x][y], object.id());
            drawHull(OBJECT_COLOUR, FILL);
        }
    }

    private void drawNpcs() {
        ClientSettings settings = client.settings;
        for (int count = 0; count < game.localNpcCount; count++) {
            int index = game.anIntArray1134[count];
            Npc npc = game.npcs[index];
            String name = name(npc);
            if (name == null || !marks.namedNpc(name) && !marks.singleNpc(index, name)) continue;
            int x = npc.walkingQueueX[0], y = npc.walkingQueueY[0], size = npc.anInt1601;
            if (settings.npcOutline && inView(npc.unitX >> 7, npc.unitY >> 7, 1)) {
                modelPoints = 0;
                addModel(npc.method569(), npc.anInt1612, npc.unitX,
                        game.getFloorDrawHeight(npc.unitY, npc.unitX, game.plane), npc.unitY);
                drawHull(NPC_COLOUR, 0);
            }
            boolean area = settings.npcArea && size > 1;
            if (area) drawArea(x, y, size, NPC_COLOUR, FILL);
            // an NPC of one tile has the same tile for both
            if (settings.npcSouthWestTile || settings.npcArea && size == 1)
                drawArea(x, y, 1, NPC_COLOUR, area ? SOUTH_WEST_FILL : FILL);
        }
    }

    /** The name an NPC has in the menu, or null when it cannot be seen or has none. */
    private static String name(Npc npc) {
        if (npc == null || npc.def == null) return null;
        NpcDefinition shown = npc.def.anIntArray622 == null ? npc.def : npc.def.method363(false);
        return shown == null ? null : shown.name;
    }

    private void drawShape(int colour, int fill) {
        shape.draw(view.pixels, view.width, view.height, colour, fill, lineWidth);
    }

    /** Whether a square of tiles is inside the loaded scene and as close as the world is drawn. */
    private boolean inView(int x, int y, int size) {
        return x >= 0 && y >= 0 && x + size <= SCENE && y + size <= SCENE
                && Math.abs(x - camera.cameraTileX()) <= radius && Math.abs(y - camera.cameraTileY()) <= radius;
    }

    /**
     * Draws a square of tiles that is in view. Its edge follows the ground from tile to tile.
     *
     * @param x the south west tile, counted from the corner of the scene
     */
    private void drawArea(int x, int y, int size, int colour, int fill) {
        if (!inView(x, y, size)) return;
        int count = size * 8;
        if (points.length < count * 3) points = new double[count * 3];
        int last = size - 1, at = 0;
        for (int step = 0; step < size; step++) at = addEdge(at, x + step, y, 0, 0, 1, 0);
        for (int step = 0; step < size; step++) at = addEdge(at, x + last, y + step, 1, 0, 1, 1);
        for (int step = 0; step < size; step++) at = addEdge(at, x + last - step, y + last, 1, 1, 0, 1);
        for (int step = 0; step < size; step++) at = addEdge(at, x, y + last - step, 0, 1, 0, 0);
        camera.outline(points, count, shape);
        drawShape(colour, fill);
    }

    /** Adds one side of a tile to {@link #points}, from one of its corners to the next. */
    private int addEdge(int at, int x, int y, int fromX, int fromY, int toX, int toY) {
        return addCorner(addCorner(at, x, y, fromX, fromY), x, y, toX, toY);
    }

    private int addCorner(int at, int x, int y, int cornerX, int cornerY) {
        points[at] = x + cornerX << 7;
        points[at + 1] = game.intGroundArray[groundPlane(x, y)][x + cornerX][y + cornerY];
        points[at + 2] = y + cornerY << 7;
        return at + 3;
    }

    /** The plane whose heights a tile has: that of the player, or the one above it on a bridge. */
    private int groundPlane(int x, int y) {
        return game.plane < 3 && (game.aByteArrayArrayArray1125[1][x][y] & 2) == 2 ? game.plane + 1 : game.plane;
    }

    /**
     * The tile of the player's plane that the last frame shows at a pixel of the game view. Where a hill hides another
     * tile, it is the one in front. Ground that a wall hides does not count, nor does a place without any floor.
     *
     * @return x and y counted from the corner of the scene, or null when there is no ground at that pixel
     */
    int[] tileAt(double pixelX, double pixelY) {
        if (radius < 0) return null;
        int[] found = null;
        double nearest = Double.MAX_VALUE;
        double[] screenX = new double[4], screenY = new double[4];
        for (int x = Math.max(0, camera.cameraTileX() - radius); x < SCENE && x <= camera.cameraTileX() + radius; x++) {
            for (int y = Math.max(0, camera.cameraTileY() - radius); y < SCENE && y <= camera.cameraTileY() + radius; y++) {
                int[][] heights = game.intGroundArray[groundPlane(x, y)];
                double depth = 0;
                boolean shown = true;
                for (int corner = 0; corner < 4 && shown; corner++) {
                    // around the tile: south west, south east, north east, north west
                    int cornerX = x + (corner == 1 || corner == 2 ? 1 : 0), cornerY = y + (corner >> 1);
                    shown = camera.look(cornerX << 7, heights[cornerX][cornerY], cornerY << 7);
                    screenX[corner] = camera.screenX();
                    screenY[corner] = camera.screenY();
                    depth += camera.depth();
                }
                if (!shown || depth >= nearest) continue;
                // the ground is drawn as two triangles that meet between the south east and the north west corner
                if ((inTriangle(pixelX, pixelY, screenX, screenY, 0, 1, 3)
                        || inTriangle(pixelX, pixelY, screenX, screenY, 1, 2, 3)) && hasGround(x, y)) {
                    nearest = depth;
                    found = new int[] {x, y};
                }
            }
        }
        return found;
    }

    /** Whether a tile has a floor and the scene did not leave it out of the last frame because walls are in front of it. */
    private boolean hasGround(int x, int y) {
        Tile tile = game.sceneGraph.tiles[game.plane][x][y];
        return tile != null && (tile.class3 != null || tile.class20 != null)
                && !game.sceneGraph.method287(groundPlane(x, y), x, y);
    }

    /** Whether a point is in a triangle whose corners go around it as on ground that is seen from above. */
    private static boolean inTriangle(double x, double y, double[] cornerX, double[] cornerY, int a, int b, int c) {
        return turn(cornerX[a], cornerY[a], cornerX[b], cornerY[b], x, y) <= 0
                && turn(cornerX[b], cornerY[b], cornerX[c], cornerY[c], x, y) <= 0
                && turn(cornerX[c], cornerY[c], cornerX[a], cornerY[a], x, y) <= 0
                && turn(cornerX[a], cornerY[a], cornerX[b], cornerY[b], cornerX[c], cornerY[c]) < 0;
    }

    /** Below zero when the way from a over b to the point turns left on the screen, above zero when it turns right. */
    private static double turn(double aX, double aY, double bX, double bY, double x, double y) {
        return (bX - aX) * (y - aY) - (bY - aY) * (x - aX);
    }

    /** Adds the models that a tile of the scene has for an object, turned and placed as {@link SceneGraph} draws them. */
    private void addObject(Tile tile, int id) {
        if (tile == null) return;
        ScenegraphMember44 wall = tile.aClass44_1403;
        if (wall != null && isObject(wall.uid, id)) {
            addEntity(wall.aClass50_Sub1_Sub4_724, 0, wall.anInt720, wall.anInt719, wall.anInt721);
            addEntity(wall.aClass50_Sub1_Sub4_725, 0, wall.anInt720, wall.anInt719, wall.anInt721);
        }
        ScenegraphMember35 decoration = tile.aClass35_1404;
        if (decoration != null && isObject(decoration.anInt609, id)) addDecoration(decoration);
        for (int index = 0; index < tile.anInt1407; index++) {
            ScenegraphRelated5 object = tile.class5[index];
            if (isObject(object.anInt125, id))
                addEntity(object.entity, object.anInt118, object.anInt115, object.anInt114, object.anInt116);
        }
        ScenegraphMember28 ground = tile.aClass28_1405;
        if (ground != null && isObject(ground.anInt571, id))
            addEntity(ground.aClass50_Sub1_Sub4_570, 0, ground.anInt568, ground.anInt567, ground.anInt569);
    }

    /** Adds what hangs on a wall. On a diagonal wall it is on one side or on both, away from the middle of the tile. */
    private void addDecoration(ScenegraphMember35 decoration) {
        Entity entity = decoration.aClass50_Sub1_Sub4_608;
        int x = decoration.anInt604, height = decoration.anInt603, y = decoration.anInt605, side = decoration.anInt607;
        if ((decoration.anInt606 & 0x300) == 0) {
            addEntity(entity, side, x, height, y);
            return;
        }
        if ((decoration.anInt606 & 0x100) != 0)
            addEntity(entity, side * 512 + 256, x + SceneGraph.anIntArray478[side], height,
                    y + SceneGraph.anIntArray479[side]);
        if ((decoration.anInt606 & 0x200) != 0)
            addEntity(entity, side * 512 + 1280 & 0x7ff, x + SceneGraph.anIntArray480[side], height,
                    y + SceneGraph.anIntArray481[side]);
    }

    private static boolean isObject(int uid, int id) {
        return (uid >> 29 & 3) == OBJECT_KIND && (uid >> 14 & 0x7fff) == id;
    }

    private void addEntity(Entity entity, int yaw, int x, int height, int y) {
        if (entity != null) addModel(entity instanceof Model model ? model : entity.getModel(), yaw, x, height, y);
    }

    /** Adds the corners of the faces of a model that can be seen, where they are on the screen. */
    private void addModel(Model model, int yaw, int x, int height, int y) {
        if (model == null) return;
        int vertices = model.verticesCount;
        if (visible.length < vertices) visible = new boolean[vertices];
        Arrays.fill(visible, 0, vertices, false);
        for (int face = 0; face < model.faceCount; face++) {
            if (model.faceRenderTypes != null && model.faceRenderTypes[face] == -1) continue;
            visible[model.faceIndicesX[face]] = true;
            visible[model.faceIndicesY[face]] = true;
            visible[model.faceIndicesZ[face]] = true;
        }
        if (modelX.length < modelPoints + vertices) {
            modelX = Arrays.copyOf(modelX, modelPoints + vertices);
            modelY = Arrays.copyOf(modelY, modelPoints + vertices);
        }
        double sin = ThreeDimensionalCanvas.sineTable[yaw] / 65536.0, cos = ThreeDimensionalCanvas.cosineTable[yaw] / 65536.0;
        for (int vertex = 0; vertex < vertices; vertex++) {
            if (!visible[vertex]) continue;
            double east = model.verticesX[vertex], north = model.verticesZ[vertex];
            if (camera.look(x + north * sin + east * cos, height + model.verticesY[vertex], y + north * cos - east * sin)) {
                modelX[modelPoints] = camera.screenX();
                modelY[modelPoints++] = camera.screenY();
            }
        }
    }

    /**
     * Draws the line around the model points, like a rubber band: from the leftmost point on, each next one is the point
     * that leaves all others on the same side.
     */
    private void drawHull(int colour, int fill) {
        if (modelPoints < 3) return;
        int first = 0;
        for (int point = 1; point < modelPoints; point++) {
            if (modelX[point] < modelX[first] || modelX[point] == modelX[first] && modelY[point] < modelY[first])
                first = point;
        }
        shape.clear();
        shape.add(modelX[first], modelY[first]);
        int current = first;
        for (int corners = 0; corners < modelPoints; corners++) {
            int next = -1;
            for (int point = 0; point < modelPoints; point++) {
                double x = modelX[point], y = modelY[point];
                if (x == modelX[current] && y == modelY[current]) continue;
                if (next == -1) {
                    next = point;
                    continue;
                }
                double turn = turn(modelX[current], modelY[current], modelX[next], modelY[next], x, y);
                // of points in one line, the far one
                if (turn < 0 || turn == 0 && distance(current, point) > distance(current, next)) next = point;
            }
            if (next == -1 || modelX[next] == modelX[first] && modelY[next] == modelY[first]) break;
            shape.add(modelX[next], modelY[next]);
            current = next;
        }
        drawShape(colour, fill);
    }

    private double distance(int from, int to) {
        double x = modelX[to] - modelX[from], y = modelY[to] - modelY[from];
        return x * x + y * y;
    }

    /**
     * Adds a row for each NPC and object and for the tile under the mouse to a menu that is about to open over the game
     * world, in this order and between the last row and Cancel. Their kind of mark has to be turned on. While the last
     * frame shows another part of the world than the one being loaded there are none, since its places are not known.
     */
    void addMenuRows() {
        if (radius < 0 || baseX != game.topLeftTileX || baseY != game.topLeftTileY) return;
        if (npcMarks()) addNpcRows();
        if (client.settings.objectMarks) addObjectRows();
        if (client.settings.tileMarks) {
            int[] tile = tileAt(Model.mouseX, Model.mouseY);
            if (tile != null) {
                int x = tile[0] + game.topLeftTileX, y = tile[1] + game.topLeftTileY;
                boolean marked = marks.tiles().contains(new WorldMarks.TileMark(game.plane, x, y));
                game.addMarkRow((marked ? "Unmark" : "Mark") + " tile", MARK_TILE_ACTION, x, y, game.plane);
            }
        }
    }

    private void addObjectRows() {
        Set<Integer> added = new HashSet<>();
        for (int index = 0; index < Model.hoveredCount; index++) {
            int uid = Model.hoveredModels[index];
            int x = uid & 0x7f, y = uid >> 7 & 0x7f, id = uid >> 14 & 0x7fff;
            if ((uid >> 29 & 3) != OBJECT_KIND || game.sceneGraph.method271(game.plane, x, y, uid) < 0 || !added.add(uid))
                continue;
            ObjectDefinition shown = ObjectDefinition.forId(id);
            if (shown.anIntArray805 != null) shown = shown.method424(0);
            if (shown == null) continue;
            WorldMarks.ObjectMark object = new WorldMarks.ObjectMark(game.plane, x + game.topLeftTileX,
                    y + game.topLeftTileY, id);
            game.addMarkRow((marks.objects().contains(object) ? "Unmark" : "Mark") + " @cya@" + shown.name,
                    MARK_OBJECT_ACTION, object.x(), object.y(), id << 2 | game.plane);
        }
    }

    /** NPCs that stand on one tile are drawn as one, but each has its Examine row, so those say which are there. */
    private void addNpcRows() {
        Set<Integer> found = new LinkedHashSet<>();
        for (int row = game.anInt1183 - 1; row >= 0; row--) {
            if (game.anIntArray981[row] == EXAMINE_NPC_ACTION && name(game.npcs[game.anIntArray982[row]]) != null)
                found.add(game.anIntArray982[row]);
        }
        for (int index : found) {
            String name = name(game.npcs[index]);
            if (!marks.namedNpc(name))
                game.addMarkRow((marks.singleNpc(index, name) ? "Unmark" : "Mark") + " @yel@" + name, MARK_NPC_ACTION,
                        index, 0, (int) game.npcs[index].def.id);
        }
        Set<String> names = new HashSet<>();
        for (int index : found) {
            String name = name(game.npcs[index]);
            if (names.add(name))
                game.addMarkRow((marks.namedNpc(name) ? "Unmark" : "Mark") + " all @yel@" + name, MARK_NPCS_ACTION, index, 0,
                        (int) game.npcs[index].def.id);
        }
    }

    static boolean isAction(int action) {
        return action >= MARK_TILE_ACTION && action <= MARK_NPCS_ACTION;
    }

    /** Runs a row of {@link #addMenuRows}, with the values it was added with. */
    void use(int action, int first, int second, int id) {
        switch (action) {
            case MARK_TILE_ACTION -> marks.toggle(new WorldMarks.TileMark(id, first, second));
            case MARK_OBJECT_ACTION -> marks.toggle(new WorldMarks.ObjectMark(id & 3, first, second, id >> 2));
            default -> {
                // the menu can stay open after the NPC is gone, or while another one gets its number
                Npc npc = game.npcs[first];
                String name = npc != null && npc.def != null && npc.def.id == id ? name(npc) : null;
                if (name == null) return;
                if (action == MARK_NPCS_ACTION) marks.toggleNpcs(name);
                else marks.toggleNpc(first, name);
            }
        }
    }
}
