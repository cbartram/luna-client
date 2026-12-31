import luna.ClientConfiguration;
import luna.ClientConfigurationFixture;

import java.awt.Canvas;
import java.awt.event.KeyEvent;
import java.awt.geom.Rectangle2D;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Properties;
import java.util.Random;

/**
 * Checks the highlights in the game world: that they land where the client itself projects a place, that a shape partly
 * behind the camera keeps its form, that the tile under a pixel is found, which tiles the true tile, the marks and a
 * large NPC cover, that marks are saved and read back, which menu rows Shift adds and what they do, and the settings.
 */
public final class WorldOverlaysTest {
    private static final int WIDTH = 512, HEIGHT = 334, GROUND = 0x204020;
    private static final int BASE_X = 3200, BASE_Y = 3400;
    private static final int NPC = 77, OTHER_NPC = 78, OBJECT = 1276;

    public static void main(String[] args) throws Exception {
        try (ClientConfigurationFixture fixture = ClientConfigurationFixture.install()) {
            Player previousPlayer = client.thisPlayer;
            ClientSettings previousSettings = client.settings;
            int previousX = ThreeDimensionalCanvas.halfParentWidth, previousY = ThreeDimensionalCanvas.halfParentHeight;
            int[] previousOffsets = ThreeDimensionalCanvas.lineOffsets;
            try {
                client.settings = new ClientSettings();
                ThreeDimensionalCanvas.init3D(WIDTH, HEIGHT);
                projection();
                nearPlane();
                smoothShapes();
                tilePicking();
                trueTile();
                markedTiles();
                npcArea();
                objectOutline();
                savedMarks(fixture);
                brokenFile(fixture);
                menuRows();
                settingsRows(fixture);
            } finally {
                client.thisPlayer = previousPlayer;
                client.settings = previousSettings;
                ThreeDimensionalCanvas.halfParentWidth = previousX;
                ThreeDimensionalCanvas.halfParentHeight = previousY;
                ThreeDimensionalCanvas.lineOffsets = previousOffsets;
            }
            System.out.println("WorldOverlaysTest passed");
        }
    }

    /** The highlights use the camera maths of the client, which also places hitsplats and names. */
    private static void projection() throws Exception {
        client game = newClient(50, 50);
        Random random = new Random(377);
        hills(game, random);
        WorldProjection projection = new WorldProjection();
        int compared = 0;
        for (int round = 0; round < 20_000; round++) {
            lookAt(game, 50 * 128 + random.nextInt(128), 50 * 128 + random.nextInt(128), 128 + random.nextInt(256),
                    random.nextInt(2048));
            projection.set(game.anInt1216, game.anInt1217, game.anInt1218, game.anInt1219, game.anInt1220,
                    ThreeDimensionalCanvas.halfParentWidth, ThreeDimensionalCanvas.halfParentHeight,
                    SceneGraph.viewportProjectionScale());
            int x = (35 + random.nextInt(30)) * 128 + random.nextInt(128);
            int y = (35 + random.nextInt(30)) * 128 + random.nextInt(128);
            boolean shown = projection.look(x, game.getFloorDrawHeight(y, x, game.plane), y);
            // the client rounds to whole units, which is many pixels close to the camera
            if (Math.abs(projection.depth() - WorldProjection.NEAR) < 2 || shown && projection.depth() < 500) continue;
            game.calcEntityScreenPos(x, 0, y, -214);
            if (!shown) {
                check(game.anInt932 == -1 && game.anInt933 == -1, "neither shows what is behind the camera");
                continue;
            }
            // so its rounding also grows away from the middle of the view
            if (Math.abs(projection.screenX() - WIDTH / 2.0) > WIDTH || Math.abs(projection.screenY() - HEIGHT / 2.0) > HEIGHT)
                continue;
            check(Math.abs(projection.screenX() - game.anInt932) < 4 && Math.abs(projection.screenY() - game.anInt933) < 4,
                    "the client shows " + x + "," + y + " at " + game.anInt932 + "," + game.anInt933 + ", not at "
                            + projection.screenX() + "," + projection.screenY());
            compared++;
        }
        check(compared > 5_000, "enough places were in view: " + compared);
    }

    /** A tile the camera is partly past is cut at the near plane instead of vanishing or folding over. */
    private static void nearPlane() {
        WorldProjection projection = new WorldProjection();
        // level with the ground 100 units above it, looking north
        projection.set(0, -100, 0, 0, 0, 256, 167, 512);
        double[] square = {-64, 0, -64, 64, 0, -64, 64, 0, 400, -64, 0, 400};
        WorldShape shape = new WorldShape();
        projection.outline(square, 4, shape);
        Rectangle2D whole = bounds(shape);
        check(Math.abs(whole.getMinY() - (167 + 100 * 512 / 400.0)) < 0.01, "the far edge is where it belongs");
        check(Math.abs(whole.getMaxY() - (167 + 100 * 512 / WorldProjection.NEAR)) < 0.01, "the near edge is cut");
        double[] behind = {-64, 0, -64, 64, 0, -64, 64, 0, -400, -64, 0, -400};
        projection.outline(behind, 4, shape);
        check(shape.size() == 0, "nothing is left of a tile behind the camera");
        shape.draw(new int[4], 2, 2, 0xffffff, 256, 2);
    }

    private static Rectangle2D bounds(WorldShape shape) {
        Rectangle2D bounds = new Rectangle2D.Double(shape.x(0), shape.y(0), 0, 0);
        for (int corner = 1; corner < shape.size(); corner++) bounds.add(shape.x(corner), shape.y(corner));
        return bounds;
    }

    /** The shapes are drawn as exactly as Java's own smooth drawing, wherever they lie and whatever part is in view. */
    private static void smoothShapes() {
        Random random = new Random(7);
        for (int round = 0; round < 400; round++) {
            // four corners around a middle, some far outside of the picture
            double reach = round % 4 == 0 ? 20_000 : 60, middleX = random.nextInt(200), middleY = random.nextInt(150);
            WorldShape shape = new WorldShape();
            java.awt.geom.Path2D path = new java.awt.geom.Path2D.Double();
            for (int corner = 0; corner < 4; corner++) {
                double angle = (corner + random.nextDouble() * 0.8) * Math.PI / 2, far = 8 + random.nextDouble() * reach;
                double x = middleX + Math.cos(angle) * far, y = middleY + Math.sin(angle) * far;
                shape.add(x, y);
                if (corner == 0) path.moveTo(x, y);
                else path.lineTo(x, y);
            }
            path.closePath();
            double lineWidth = 1 + random.nextInt(3);
            java.awt.image.BufferedImage expected = new java.awt.image.BufferedImage(200, 150,
                    java.awt.image.BufferedImage.TYPE_INT_RGB);
            java.awt.Graphics2D graphics = expected.createGraphics();
            graphics.setRenderingHint(java.awt.RenderingHints.KEY_ANTIALIASING, java.awt.RenderingHints.VALUE_ANTIALIAS_ON);
            graphics.setRenderingHint(java.awt.RenderingHints.KEY_STROKE_CONTROL, java.awt.RenderingHints.VALUE_STROKE_PURE);
            graphics.setStroke(new java.awt.BasicStroke((float) lineWidth, java.awt.BasicStroke.CAP_ROUND,
                    java.awt.BasicStroke.JOIN_ROUND));
            graphics.setColor(new java.awt.Color(0, 200, 0, 128));
            graphics.fill(path);
            graphics.setColor(new java.awt.Color(0, 200, 0));
            graphics.draw(path);
            graphics.dispose();
            int[] pixels = new int[200 * 150];
            shape.draw(pixels, 200, 150, 0x00c800, 128, lineWidth);
            long off = 0;
            for (int index = 0; index < pixels.length; index++) {
                int wanted = expected.getRGB(index % 200, index / 200) >> 8 & 0xff, green = pixels[index] >> 8 & 0xff;
                check((pixels[index] & 0xffff00ff) == 0, "no other channel changes");
                off += Math.abs(wanted - green);
                check(Math.abs(wanted - green) < 110, "shape " + round + " at " + index % 200 + "," + index / 200 + " is " + green
                        + ", not " + wanted);
            }
            check(off / pixels.length < 2, "shape " + round + " is " + (double) off / pixels.length + " off on average");
        }

        // corners along a straight edge, as a large NPC has between its tiles, leave no dots on the line
        int[][] pictures = new int[2][60 * 60];
        for (int extra = 0; extra < 2; extra++) {
            WorldShape shape = new WorldShape();
            shape.add(5, 5);
            shape.add(55, 15);
            if (extra == 1) {
                shape.add(55, 15);
                shape.add(45, 25);
                shape.add(30, 40);
                shape.add(30, 40);
            }
            shape.add(15, 55);
            shape.draw(pictures[extra], 60, 60, 0xffffff, 45, 2);
        }
        for (int index = 0; index < pictures[0].length; index++)
            check(Math.abs((pictures[0][index] & 0xff) - (pictures[1][index] & 0xff)) <= 1, "a dot at " + index % 60 + ","
                    + index / 60);
    }

    private static void tilePicking() throws Exception {
        client game = newClient(50, 50);
        WorldOverlays overlays = game.worldOverlays();
        check(overlays.tileAt(200, 200) == null, "there is no tile before the first frame");
        Random random = new Random(1);
        int found = 0;
        for (int round = 0; round < 60; round++) {
            lookAt(game, 50 * 128 + 64, 50 * 128 + 64, 160 + random.nextInt(220), random.nextInt(2048));
            frame(game);
            for (int count = 0; count < 20; count++) {
                int x = 43 + random.nextInt(14), y = 43 + random.nextInt(14);
                double[] pixel = pixelOf(game, x, y);
                if (pixel == null) continue;
                int[] tile = overlays.tileAt(pixel[0], pixel[1]);
                check(tile != null && tile[0] == x && tile[1] == y, "the middle of " + x + "," + y + " is found, not "
                        + Arrays.toString(tile));
                found++;
            }
        }
        check(found > 400, "enough tiles were in view: " + found);

        // a wall of ground between the camera and the tile behind it
        lookAt(game, 50 * 128 + 64, 50 * 128 + 64, 128, 0);
        frame(game);
        double[] pixel = pixelOf(game, 50, 54);
        for (int x = 40; x < 60; x++) game.intGroundArray[0][x][52] = -900;
        int[] tile = overlays.tileAt(pixel[0], pixel[1]);
        check(tile != null && tile[1] == 51, "a hill hides what is behind it: " + Arrays.toString(tile));
        for (int[] row : game.intGroundArray[0]) Arrays.fill(row, 0);

        lookAt(game, 50 * 128 + 64, 50 * 128 + 64, 256, 0);
        frame(game);
        game.sceneGraph.tiles[0][50][50].class3 = null;
        check(overlays.tileAt(256, 167) == null, "a place without a floor is no tile");
        floor(game, 50, 50);

        // on a bridge the ground is that of the plane above
        lookAt(game, 50 * 128 + 64, 50 * 128 + 64, 256, 0);
        frame(game);
        for (int[] row : game.intGroundArray[1]) Arrays.fill(row, -200);
        int[] onGround = overlays.tileAt(256, 167);
        for (byte[] row : game.aByteArrayArrayArray1125[1]) Arrays.fill(row, (byte) 2);
        int[] onBridge = overlays.tileAt(256, 167);
        check(onGround[1] == 50 && onBridge[1] < 50, "a bridge is closer to the camera: " + onBridge[1]);
    }

    /** The highlight is on the newest step of the walking queue, wherever the drawn player is. */
    private static void trueTile() throws Exception {
        client game = newClient(50, 50);
        client.thisPlayer.walkingQueueX[0] = 52;
        client.thisPlayer.walkingQueueY[0] = 51;
        check(untouched(frame(game)), "nothing is drawn while everything is off");
        client.settings.trueTile = true;
        int[] pixels = frame(game);
        check(tinted(game, pixels, 52, 51) && !tinted(game, pixels, 50, 50) && !tinted(game, pixels, 51, 51),
                "the true tile is the server's, not the one the player is drawn on");

        for (int pixel : pixels) check(pixel >>> 24 == 0, "the pixels stay 0xRRGGBB");

        // the line is blended at its edge, so it moves smoothly
        long shades = Arrays.stream(pixels).filter(pixel -> pixel != GROUND).distinct().count();
        check(shades > 20, "the line is smoothed: " + shades + " colours");
        game.anInt1220 = 700;
        lookAt(game, 50 * 128 + 64, 50 * 128 + 64, 256, 700);
        check(tinted(game, frame(game), 52, 51), "it follows the camera in the same frame");

        client.thisPlayer.walkingQueueX[0] = 103;
        frame(game);
        client.thisPlayer.walkingQueueX[0] = -1;
        check(untouched(frame(game)), "a tile outside of the scene is left out");
        client.settings.trueTile = false;
    }

    private static void markedTiles() throws Exception {
        client game = newClient(50, 50);
        WorldMarks marks = game.worldOverlays().marks;
        marks.toggle(new WorldMarks.TileMark(0, BASE_X + 49, BASE_Y + 52));
        marks.toggle(new WorldMarks.TileMark(1, BASE_X + 51, BASE_Y + 52));
        int[] pixels = frame(game);
        check(tinted(game, pixels, 49, 52), "a marked tile is highlighted");
        check(!tinted(game, pixels, 51, 52), "one on another plane is not");
        game.topLeftTileX += 8;
        check(tinted(game, frame(game), 41, 52) || pixelOf(game, 41, 52) == null, "the mark stays at its place in the world");
        game.topLeftTileX -= 8;
        check(untouched(frame(game, 1)), "nothing is highlighted past the drawn part of the world");
        client.settings.tileMarks = false;
        check(untouched(frame(game)), "Tile marks turns them off");
        client.settings.tileMarks = true;
        marks.toggle(new WorldMarks.TileMark(0, BASE_X + 49, BASE_Y + 52));
        marks.toggle(new WorldMarks.TileMark(1, BASE_X + 51, BASE_Y + 52));
        check(untouched(frame(game)), "and taking the marks away does too");
    }

    private static void npcArea() throws Exception {
        client game = newClient(50, 50);
        WorldOverlays overlays = game.worldOverlays();
        Npc npc = addNpc(game, NPC, "Giant Mole", 3, 48, 49);
        // still drawn a tile behind
        npc.unitX -= 128;
        check(untouched(frame(game)), "an NPC without a mark is left alone");
        overlays.marks.toggleNpc(NPC, "Giant Mole");

        int[] pixels = frame(game);
        for (int x = 47; x <= 51; x++) {
            for (int y = 48; y <= 52; y++) {
                boolean covered = x >= 48 && x <= 50 && y >= 49 && y <= 51;
                check(tinted(game, pixels, x, y) == covered, "tile " + x + "," + y + (covered ? " is" : " is not") + " covered");
            }
        }
        int corner = pixel(game, pixels, 48, 49), rest = pixel(game, pixels, 50, 51);
        check((corner >> 16 & 0xff) > (rest >> 16 & 0xff) + 20, "the south west tile stands out");
        client.settings.npcColour = 0x0000ff;
        int blue = pixel(game, frame(game), 48, 49);
        check((blue & 0xff) > (corner & 0xff) + 20 && (blue >> 16 & 0xff) < (corner >> 16 & 0xff) - 20,
                "the highlight has the chosen colour, " + Integer.toHexString(blue) + " and not " + Integer.toHexString(corner));
        client.settings.npcColour = 0xffff00;

        client.settings.npcArea = false;
        pixels = frame(game);
        check(tinted(game, pixels, 48, 49) && !tinted(game, pixels, 49, 50), "the south west tile can be shown alone");
        client.settings.npcSouthWestTile = false;
        check(untouched(frame(game)), "and be turned off");
        client.settings.npcArea = true;
        pixels = frame(game);
        check(pixel(game, pixels, 48, 49) == pixel(game, pixels, 50, 51), "the area alone has one shade");
        client.settings.npcSouthWestTile = true;

        Npc small = addNpc(game, OTHER_NPC, "Giant Mole", 1, 53, 50);
        check(!tinted(game, frame(game), 53, 50), "another NPC with the name has no mark of its own");
        overlays.marks.toggleNpcs("Giant Mole");
        check(tinted(game, frame(game), 53, 50), "marking all of them includes it");
        client.settings.npcSouthWestTile = false;
        check(tinted(game, frame(game), 53, 50), "the area of a small NPC is its tile");
        client.settings.npcSouthWestTile = true;
        overlays.marks.toggleNpcs("Giant Mole");
        check(untouched(frame(game)), "taking the mark off all takes it off the single one too");

        overlays.marks.toggleNpc(OTHER_NPC, "Giant Mole");
        small.def.name = "Rat";
        check(untouched(frame(game)), "an NPC that got the number of a marked one is not marked");
    }

    /** The line runs around the model as it is turned and placed in the scene, and leaves out hidden faces. */
    private static void objectOutline() throws Exception {
        client game = newClient(50, 50);
        lookAt(game, 50 * 128 + 64, 50 * 128 + 64, 256, 0);
        WorldMarks marks = game.worldOverlays().marks;
        marks.toggle(new WorldMarks.ObjectMark(0, BASE_X + 50, BASE_Y + 50, OBJECT));
        check(untouched(frame(game)), "an object that is not there is not highlighted");

        ScenegraphRelated5 placed = new ScenegraphRelated5();
        placed.anInt125 = uid(50, 50, OBJECT);
        placed.anInt115 = placed.anInt116 = 50 * 128 + 64;
        // a flat board, 40 units to either side and 200 high, with a hidden face that is far wider
        Model board = (Model) unsafe().allocateInstance(Model.class);
        board.verticesCount = 5;
        board.verticesX = new int[] {-40, 40, 40, -40, 900};
        board.verticesY = new int[] {0, 0, -200, -200, 0};
        board.verticesZ = new int[5];
        board.faceCount = 3;
        board.faceIndicesX = new int[] {0, 0, 0};
        board.faceIndicesY = new int[] {1, 2, 1};
        board.faceIndicesZ = new int[] {2, 3, 4};
        board.faceRenderTypes = new int[] {0, 0, -1};
        placed.entity = board;
        Tile tile = game.sceneGraph.tiles[0][50][50];
        tile.class5[tile.anInt1407++] = placed;

        Rectangle2D facing = drawn(frame(game));
        double scale = SceneGraph.viewportProjectionScale() / depth(game, 50, 50);
        check(Math.abs(facing.getWidth() - 80 * scale) < 80 * scale * 0.3 + 3, "the line is as wide as the board: " + facing);
        check(facing.getHeight() > facing.getWidth(), "and as high: " + facing);
        placed.anInt118 = 512;
        check(drawn(frame(game)).getWidth() < facing.getWidth() / 2, "a quarter turn shows the board from its side");
        placed.anInt118 = 0;
        placed.anInt125 = uid(50, 50, OBJECT + 1);
        check(untouched(frame(game)), "another object at the place is not highlighted");
        placed.anInt125 = uid(50, 50, OBJECT);

        // the same model as a wall and as decoration on a diagonal wall
        tile.anInt1407 = 0;
        ScenegraphMember44 wall = tile.aClass44_1403 = new ScenegraphMember44();
        wall.uid = uid(50, 50, OBJECT);
        wall.anInt720 = wall.anInt721 = 50 * 128 + 64;
        wall.aClass50_Sub1_Sub4_724 = board;
        check(drawn(frame(game)).equals(facing), "a wall is highlighted the same way");
        tile.aClass44_1403 = null;
        ScenegraphMember35 decoration = tile.aClass35_1404 = new ScenegraphMember35();
        decoration.anInt609 = uid(50, 50, OBJECT);
        decoration.anInt604 = decoration.anInt605 = 50 * 128 + 64;
        decoration.anInt606 = 0x100;
        decoration.aClass50_Sub1_Sub4_608 = board;
        Rectangle2D side = drawn(frame(game));
        check(side.getCenterX() > facing.getCenterX() + 5, "decoration of a diagonal wall is beside its middle: " + side);
        decoration.anInt606 = 0x300;
        check(drawn(frame(game)).getWidth() > side.getWidth() * 1.5, "or on both sides");
        client.settings.objectMarks = false;
        check(untouched(frame(game)), "Object marks turns them off");
        client.settings.objectMarks = true;
        marks.toggle(new WorldMarks.ObjectMark(0, BASE_X + 50, BASE_Y + 50, OBJECT));
    }

    private static void savedMarks(ClientConfigurationFixture fixture) throws Exception {
        Path file = fixture.path().resolveSibling(WorldMarks.FILE);
        Files.deleteIfExists(file);
        WorldMarks marks = newClient(50, 50).worldOverlays().marks;
        check(!Files.exists(file) && marks.tiles().isEmpty(), "without marks there is no file");
        WorldMarks.TileMark tile = new WorldMarks.TileMark(0, 3222, 3218), other = new WorldMarks.TileMark(2, 1, 2);
        WorldMarks.ObjectMark object = new WorldMarks.ObjectMark(1, 3200, 3201, OBJECT);
        marks.toggle(tile);
        marks.toggle(other);
        marks.toggle(object);
        marks.toggleNpcs("Giant rat");
        marks.toggleNpc(5, "Man");
        WorldMarks loaded = newClient(50, 50).worldOverlays().marks;
        check(loaded.tiles().equals(marks.tiles()) && loaded.tiles().size() == 2 && loaded.objects().contains(object)
                && loaded.namedNpc("Giant rat"), "the marks come back: " + Files.readAllLines(file));
        check(!loaded.singleNpc(5, "Man") && marks.singleNpc(5, "Man"), "a single NPC is only marked for the session");
        marks.forgetSingleNpcs();
        check(!marks.singleNpc(5, "Man") && marks.namedNpc("Giant rat"), "a new session forgets it");
        marks.toggle(tile);
        marks.toggleNpcs("Giant rat");
        loaded = new WorldMarks(file);
        check(loaded.tiles().equals(java.util.Set.of(other)) && !loaded.namedNpc("Giant rat"), "taking a mark away is saved");
        try (var files = Files.list(file.getParent())) {
            check(files.noneMatch(path -> path.getFileName().toString().startsWith(".world-marks")), "no copy is left behind");
        }
        Files.delete(file);
    }

    private static void brokenFile(ClientConfigurationFixture fixture) throws Exception {
        Path file = fixture.path().resolveSibling(WorldMarks.FILE);
        Files.write(file, List.of("# comment", "", "tile 0 1", "tile 0 1 x", "tile 7 1 2", "house 1 2 3", "npc", "object 0 1 2",
                "  tile 0 10 20  ", "npc Giant rat"));
        java.io.PrintStream errors = System.err;
        System.setErr(new java.io.PrintStream(java.io.OutputStream.nullOutputStream()));
        try {
            WorldMarks marks = new WorldMarks(file);
            check(marks.tiles().equals(java.util.Set.of(new WorldMarks.TileMark(0, 10, 20))) && marks.objects().isEmpty()
                    && marks.namedNpc("Giant rat"), "lines that make no sense do not take the others with them");
            marks.toggle(new WorldMarks.TileMark(0, 1, 1));
            List<String> saved = Files.readAllLines(file);
            check(saved.containsAll(List.of("tile 0 1 x", "house 1 2 3", "tile 0 10 20", "tile 0 1 1", "npc Giant rat")),
                    "and are kept when the marks are saved: " + saved);

            // the mark an editor puts in front of a file, and a name in another encoding
            Files.write(file, "\uFEFFtile 0 1 1\nnpc Caf".getBytes(java.nio.charset.StandardCharsets.UTF_8));
            Files.write(file, new byte[] {(byte) 0xe9}, java.nio.file.StandardOpenOption.APPEND);
            check(new WorldMarks(file).tiles().contains(new WorldMarks.TileMark(0, 1, 1)), "files of other editors are read");

            // something that is there but cannot be read as a file is not replaced
            Path folder = file.resolveSibling("unreadable");
            Files.createDirectory(folder);
            WorldMarks unread = new WorldMarks(folder);
            unread.toggle(new WorldMarks.TileMark(0, 1, 1));
            check(Files.isDirectory(folder) && unread.tiles().size() == 1, "what could not be read is not overwritten");
        } finally {
            System.setErr(errors);
        }
        Files.delete(file);
    }

    private static void menuRows() throws Exception {
        client game = newClient(50, 50);
        lookAt(game, 50 * 128 + 64, 50 * 128 + 64, 256, 0);
        WorldMarks marks = game.worldOverlays().marks;
        addNpc(game, NPC, "Man", 1, 50, 50);
        ObjectDefinition[] previous = objectDefinitions();
        ObjectDefinition[] definitions = new ObjectDefinition[OBJECT + 1];
        definitions[OBJECT] = (ObjectDefinition) unsafe().allocateInstance(ObjectDefinition.class);
        definitions[OBJECT].name = "Tree";
        setObjectDefinitions(definitions);
        try {
            ScenegraphRelated5 tree = new ScenegraphRelated5();
            tree.anInt125 = uid(50, 51, OBJECT);
            Tile tile = game.sceneGraph.tiles[0][50][51];
            tile.class5[tile.anInt1407++] = tree;
            frame(game);
            double[] pixel = pixelOf(game, 50, 51);
            Model.mouseX = (int) pixel[0];
            Model.mouseY = (int) pixel[1];
            // the scene can find the same object twice, and one of another plane
            Model.hoveredModels[0] = Model.hoveredModels[1] = tree.anInt125;
            Model.hoveredModels[2] = uid(51, 51, OBJECT);
            Model.hoveredCount = 3;

            openMenu(game, true);
            game.addMarkRows();
            check(rows(game).equals(List.of("Cancel", "Walk here", "Examine Man")), "without Shift the menu stays: " + rows(game));

            game.keyCodeHeld[KeyEvent.VK_SHIFT] = true;
            game.addMarkRows();
            List<String> marked = List.of("Cancel", "Mark tile", "Mark @cya@Tree", "Mark all @yel@Man", "Mark @yel@Man");
            check(rows(game).equals(with(marked, "Walk here", "Examine Man")), "Shift adds the marks above Cancel: " + rows(game));
            check(game.anIntArray981[5] == client.WALK_ACTION && game.anIntArray982[6] == NPC, "the other rows keep their values");

            openMenu(game, true);
            game.menuOverWorld = false;
            game.addMarkRows();
            check(rows(game).size() == 3, "over a button in the game view there are no marks: " + rows(game));
            game.topLeftTileX += 8;
            openMenu(game, true);
            game.addMarkRows();
            check(rows(game).size() == 3, "and none until the new part of the world was drawn: " + rows(game));
            game.topLeftTileX -= 8;

            // a second man on the tile, and the first one a second time
            addNpc(game, OTHER_NPC, "Man", 1, 50, 50);
            openMenu(game, true);
            addRow(game, "Examine Man", 1668, OTHER_NPC);
            addRow(game, "Examine Man", 1668, NPC);
            game.addMarkRows();
            check(rows(game).equals(with(List.of("Cancel", "Mark tile", "Mark @cya@Tree", "Mark all @yel@Man", "Mark @yel@Man",
                    "Mark @yel@Man"), "Walk here", "Examine Man", "Examine Man", "Examine Man")),
                    "each man has a row, and all of them one: " + rows(game));

            for (String row : List.of("Mark tile", "Mark @cya@Tree", "Mark @yel@Man")) {
                openMenu(game, true);
                game.addMarkRows();
                game.sendOutgoingPackets(rows(game).indexOf(row), 8);
            }
            check(marks.tiles().contains(new WorldMarks.TileMark(0, BASE_X + 50, BASE_Y + 51)), "the tile is marked");
            check(marks.objects().contains(new WorldMarks.ObjectMark(0, BASE_X + 50, BASE_Y + 51, OBJECT)), "the tree is");
            check(marks.singleNpc(NPC, "Man") && !marks.namedNpc("Man"), "this one man is");
            check(game.outBuffer.position == 0, "the server hears nothing of it");

            openMenu(game, true);
            game.addMarkRows();
            check(rows(game).containsAll(List.of("Unmark tile", "Unmark @cya@Tree", "Mark all @yel@Man", "Unmark @yel@Man")),
                    "what is marked can be unmarked: " + rows(game));
            game.sendOutgoingPackets(rows(game).indexOf("Mark all @yel@Man"), 8);
            openMenu(game, true);
            game.addMarkRows();
            check(rows(game).contains("Unmark all @yel@Man") && !rows(game).contains("Unmark @yel@Man")
                    && !rows(game).contains("Mark @yel@Man"), "marked by name there is only that row: " + rows(game));
            int unmark = rows(game).indexOf("Unmark all @yel@Man");
            Npc man = game.npcs[NPC];
            game.npcs[NPC] = null;
            game.sendOutgoingPackets(unmark, 8);
            check(marks.namedNpc("Man"), "a row about an NPC that is gone does nothing");
            game.npcs[NPC] = man;
            game.sendOutgoingPackets(unmark, 8);
            check(!marks.anyNpcs(), "all men are unmarked");

            openMenu(game, false);
            game.addMarkRows();
            check(rows(game).equals(List.of("Cancel", "Examine Man")), "with an item or a spell selected there are no marks");
            client.settings.tileMarks = client.settings.objectMarks = false;
            client.settings.npcArea = client.settings.npcSouthWestTile = false;
            openMenu(game, true);
            game.addMarkRows();
            check(rows(game).size() == 3, "marks that are turned off are not offered: " + rows(game));
        } finally {
            setObjectDefinitions(previous);
            client.settings = new ClientSettings();
            Model.hoveredCount = 0;
            Files.deleteIfExists(ClientConfiguration.get().path().resolveSibling(WorldMarks.FILE));
        }
    }

    /** Every row of the page changes its own setting, which is saved and read back. */
    private static void settingsRows(ClientConfigurationFixture fixture) throws Exception {
        client game = newClient(50, 50);
        OptionsPanel panel = game.optionsPanel();
        OptionsRows.open(panel, "Overlays");
        String[][] rows = {{"True tile", "trueTile", "false"}, {"Tile marks", "tileMarks", "true"},
                {"Object marks", "objectMarks", "true"}, {"NPC area", "npcArea", "true"},
                {"NPC south west tile", "npcSouthWestTile", "true"}, {"NPC outline", "npcOutline", "false"}};
        for (String[] row : rows) {
            Field setting = ClientSettings.class.getField(row[1]);
            boolean before = Boolean.parseBoolean(row[2]);
            check(setting.getBoolean(client.settings) == before, row[0] + " starts as " + before);
            int element = OptionsRows.element(panel, row[0], 0);
            for (boolean expected : new boolean[] {!before, before}) {
                panel.use(element, false);
                Properties saved = ClientConfigurationFixture.read(fixture.path());
                check(setting.getBoolean(client.settings) == expected && setting.getBoolean(ClientSettings.load()) == expected
                        && String.valueOf(expected).equals(saved.getProperty(row[1])), row[0] + " becomes " + expected);
                for (String[] other : rows) {
                    if (other != row) check(other[2].equals(saved.getProperty(other[1])), row[0] + " leaves " + other[0]);
                }
            }
        }
    }

    /** The menu as the client builds it over an NPC, without the rows of the NPC's own options. */
    private static void openMenu(client game, boolean walk) {
        game.anInt1183 = 0;
        game.menuOverWorld = true;
        addRow(game, "Cancel", 1016, 0);
        if (walk) addRow(game, "Walk here", client.WALK_ACTION, 0);
        addRow(game, "Examine Man", 1668, NPC);
    }

    private static List<String> with(List<String> rows, String... more) {
        List<String> all = new ArrayList<>(rows);
        all.addAll(List.of(more));
        return all;
    }

    private static void addRow(client game, String text, int action, int id) {
        game.rightClickOptions[game.anInt1183] = text;
        game.anIntArray981[game.anInt1183] = action;
        game.anIntArray982[game.anInt1183++] = id;
    }

    private static List<String> rows(client game) {
        return new ArrayList<>(Arrays.asList(game.rightClickOptions).subList(0, game.anInt1183));
    }

    private static Npc addNpc(client game, int index, String name, int size, int x, int y) throws Exception {
        Npc npc = new Npc();
        npc.def = new NpcDefinition();
        npc.def.name = name;
        npc.def.id = index + 1000;
        npc.anInt1601 = size;
        npc.teleport(x, y, true);
        game.npcs[index] = npc;
        game.anIntArray1134[game.localNpcCount++] = index;
        return npc;
    }

    private static int uid(int x, int y, int id) {
        return x + (y << 7) + (id << 14) + 0x40000000;
    }

    private static JagImageProducer view;

    /** Draws the highlights over plain ground and returns the picture. */
    private static int[] frame(client game) {
        return frame(game, 25);
    }

    private static int[] frame(client game, int radius) {
        if (view == null) view = new JagImageProducer(WIDTH, HEIGHT, new Canvas());
        Arrays.fill(view.pixels, GROUND);
        game.worldOverlays().draw(view, radius, 1);
        return view.pixels.clone();
    }

    private static boolean untouched(int[] pixels) {
        return Arrays.stream(pixels).allMatch(pixel -> pixel == GROUND);
    }

    /** The part of the picture that something was drawn on. */
    private static Rectangle2D drawn(int[] pixels) {
        Rectangle2D drawn = null;
        for (int index = 0; index < pixels.length; index++) {
            if (pixels[index] == GROUND) continue;
            Rectangle2D pixel = new Rectangle2D.Double(index % WIDTH, index / WIDTH, 1, 1);
            if (drawn == null) drawn = pixel;
            else drawn.add(pixel);
        }
        check(drawn != null, "something is drawn");
        return drawn;
    }

    private static boolean tinted(client game, int[] pixels, int x, int y) {
        double[] pixel = pixelOf(game, x, y);
        return pixel != null && pixels[(int) pixel[0] + (int) pixel[1] * WIDTH] != GROUND;
    }

    private static int pixel(client game, int[] pixels, int x, int y) {
        double[] pixel = pixelOf(game, x, y);
        return pixels[(int) pixel[0] + (int) pixel[1] * WIDTH];
    }

    /** Where the client itself shows the middle of a tile, or null when that is not in the view. */
    private static double[] pixelOf(client game, int x, int y) {
        game.calcEntityScreenPos(x * 128 + 64, 0, y * 128 + 64, -214);
        boolean inside = game.anInt932 > 0 && game.anInt932 < WIDTH && game.anInt933 > 0 && game.anInt933 < HEIGHT;
        return inside ? new double[] {game.anInt932, game.anInt933} : null;
    }

    private static double depth(client game, int x, int y) {
        double east = x * 128 + 64 - game.anInt1216, north = y * 128 + 64 - game.anInt1218;
        return Math.sqrt(east * east + north * north + (double) game.anInt1217 * game.anInt1217);
    }

    /** Puts the camera where the game has it for this angle, behind and above a point on the ground. */
    private static void lookAt(client game, int x, int y, int pitch, int yaw) {
        double distance = 600 + pitch * 3;
        double sinPitch = Math.sin(pitch * Math.PI / 1024), cosPitch = Math.cos(pitch * Math.PI / 1024);
        double sinYaw = Math.sin(yaw * Math.PI / 1024), cosYaw = Math.cos(yaw * Math.PI / 1024);
        game.anInt1216 = (int) (x + distance * sinYaw * cosPitch);
        game.anInt1218 = (int) (y - distance * cosYaw * cosPitch);
        game.anInt1217 = (int) (-distance * sinPitch);
        game.anInt1219 = pitch;
        game.anInt1220 = yaw;
    }

    private static void floor(client game, int x, int y) {
        Tile tile = game.sceneGraph.tiles[0][x][y] = new Tile(0, x, y);
        tile.class3 = new ScenegraphMember3(0, 0, 0, 0, -1, 0, false);
    }

    private static void hills(client game, Random random) {
        for (int[] row : game.intGroundArray[0])
            for (int y = 0; y < row.length; y++) row[y] = -random.nextInt(120);
    }

    /** A client on flat ground with the player on a tile and the camera above and south of it. */
    private static client newClient(int playerX, int playerY) throws Exception {
        client game = (client) unsafe().allocateInstance(client.class);
        game.farWalk = new FarWalk(game.new FarWalker());
        game.anInt921 = 8;
        game.outBuffer = new JagBuffer(new byte[5000]);
        game.keyCodeHeld = new boolean[256];
        game.localVarps = new int[2000];
        game.rightClickOptions = new String[500];
        game.anIntArray979 = new int[500];
        game.anIntArray980 = new int[500];
        game.anIntArray981 = new int[500];
        game.anIntArray982 = new int[500];
        game.npcs = new Npc[100];
        game.anIntArray1134 = new int[100];
        game.aByteArrayArrayArray1125 = new byte[4][104][104];
        game.intGroundArray = new int[4][105][105];
        game.sceneGraph = new SceneGraph(game.intGroundArray, 104, 4, 104, (byte) 5);
        for (int x = 0; x < 104; x++)
            for (int y = 0; y < 104; y++) floor(game, x, y);
        game.topLeftTileX = BASE_X;
        game.topLeftTileY = BASE_Y;
        client.thisPlayer = new Player();
        client.thisPlayer.teleport(playerX, playerY, true);
        lookAt(game, playerX * 128 + 64, playerY * 128 + 64, 256, 0);
        return game;
    }

    private static Field objectCache() throws Exception {
        Field field = ObjectDefinition.class.getDeclaredField("cache");
        field.setAccessible(true);
        return field;
    }

    private static ObjectDefinition[] objectDefinitions() throws Exception {
        return (ObjectDefinition[]) objectCache().get(null);
    }

    private static void setObjectDefinitions(ObjectDefinition[] definitions) throws Exception {
        objectCache().set(null, definitions);
    }

    private static sun.misc.Unsafe unsafe() throws Exception {
        Field field = sun.misc.Unsafe.class.getDeclaredField("theUnsafe");
        field.setAccessible(true);
        return (sun.misc.Unsafe) field.get(null);
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
