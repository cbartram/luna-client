import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import luna.ClientConfigurationFixture;

/**
 * Clicks on the real world around the scene: what {@link FarRingPicker} finds against what the client itself finds in its
 * scene, and whole walks from the click to the last packet with a server that walks where it is told. Needs no GPU.
 */
public final class FarClickTest {

    private static final int LUMBRIDGE_X = 3222;
    private static final int LUMBRIDGE_Y = 3218;
    /** Open ground with trees around it. */
    private static final int FIELD_X = 3190;
    private static final int FIELD_Y = 3250;
    /** The last tile in front of it. */
    private static final int AL_KHARID_GATE = 3267;
    private static final int WIDTH = 1200;
    private static final int HEIGHT = 800;
    private static final int FAR = 60;
    /** What the server takes clicks on objects from, {@code Position.VIEWING_DISTANCE}. */
    private static final int SERVER_REACH = 15;
    private static final int OBJECT_UID = 0x40000000;
    private static final int NO_COLOUR = 12345678;
    /** How many pixels the client rounds by, and how many tiles from the camera it leaves some out. */
    private static final int ROUNDING = 2;
    private static final int AT_CAMERA = 3;

    private static client game;
    private static FarSceneCache cache;

    public static void main(String[] args) throws Exception {
        if (!FarSceneCache.exists()) {
            System.out.println("FarClickTest skipped, there is no cache in data/bootstrap");
            return;
        }
        try (ClientConfigurationFixture fixture = ClientConfigurationFixture.install();
             FarSceneCache opened = FarSceneCache.open()) {
            cache = opened;
            game = opened.game;
            prepare();
            ground();
            objects();
            menu();
            walks();
            useObject();
        } finally {
            GpuRenderer.setBackend(null);
        }
        System.out.println("FarClickTest passed");
    }

    private static void prepare() {
        set("gameViewportImage", new JagImageProducer(WIDTH, HEIGHT, null));
        ThreeDimensionalCanvas.init3D(WIDTH, HEIGHT);
        set("gameViewportOffsets", ThreeDimensionalCanvas.lineOffsets);
        SceneGraph.preCalcFrustrumTable(new int[] {700, 750, 800, 850, 900, 950, 1000, 1050, 1100}, WIDTH, HEIGHT, 500, 800,
                true);
        SceneGraph.setResizableDrawDistanceIncrease(27);
        game.layout = ClientLayout.create(true, WIDTH, HEIGHT);
        client.settings.gpuRenderer = true;
        client.settings.farDrawDistance = FAR;
        client.thisPlayer = new Player();
        game.isLoggedIn = true;
        game.anInt1169 = game.anInt988 = game.anInt1191 = -1;
        game.anIntArrayArray885 = new int[104][104];
        game.cost = new int[104][104];
        game.keyStatus = new int[128];
        game.anInt921 = 8;
        game.walkingPathX = new int[4000];
        game.walkingPathY = new int[4000];
        game.rightClickOptions = new String[500];
        game.anIntArray979 = new int[500];
        game.anIntArray980 = new int[500];
        game.anIntArray981 = new int[500];
        game.anIntArray982 = new int[500];
        GpuRenderer.setBackend(new Backend());
        standOn(LUMBRIDGE_X, LUMBRIDGE_Y);
        load();
    }

    /** Puts the player on a world tile, whatever scene there is. */
    private static void standOn(int x, int y) {
        client.thisPlayer.walkingQueueX[0] = x - game.topLeftTileX;
        client.thisPlayer.walkingQueueY[0] = y - game.topLeftTileY;
        client.thisPlayer.unitX = client.thisPlayer.walkingQueueX[0] * 128 + 64;
        client.thisPlayer.unitY = client.thisPlayer.walkingQueueY[0] * 128 + 64;
    }

    private static int playerX() {
        return client.thisPlayer.walkingQueueX[0] + game.topLeftTileX;
    }

    private static int playerY() {
        return client.thisPlayer.walkingQueueY[0] + game.topLeftTileY;
    }

    /** What the server sends when the player gets close to the edge of the scene. */
    private static void load() {
        int x = playerX();
        int y = playerY();
        game.loadingStage = 1;
        cache.loadRegion(x >> 3, y >> 3);
        game.topLeftTileX = game.nextTopLeftTileX;
        game.topLeftTileY = game.nextTopLeftTileY;
        standOn(x, y);
        game.loadingStage = 2;
        game.mapLoading = false;
        check(game.farRing.ring() != null, "the scene has its ring");
    }

    /** Behind and above the player, as the client does it. */
    private static void look(int yaw, int pitch) {
        int distance = 600 + pitch * 3;
        int level = distance * ThreeDimensionalCanvas.cosineTable[pitch] >> 16;
        game.anInt1220 = yaw;
        game.anInt1219 = pitch;
        game.anInt1216 = client.thisPlayer.unitX + (level * ThreeDimensionalCanvas.sineTable[yaw] >> 16);
        game.anInt1218 = client.thisPlayer.unitY - (level * ThreeDimensionalCanvas.cosineTable[yaw] >> 16);
        game.anInt1217 = game.intGroundArray[0][client.thisPlayer.unitX >> 7][client.thisPlayer.unitY >> 7] - 50
                - (distance * ThreeDimensionalCanvas.sineTable[pitch] >> 16);
    }

    private static void frame(int mouseX, int mouseY, boolean click) {
        Model.isPickingEnabled = true;
        Model.hoveredCount = 0;
        Model.mouseX = mouseX;
        Model.mouseY = mouseY;
        SceneGraph.anInt485 = -1;
        if (click) game.sceneGraph.method279(0, mouseX, mouseY);
        game.drawWorldScene(3);
        check(GpuRenderer.available(), "the renderer still runs: " + GpuRenderer.status());
    }

    /**
     * On all ground of the scene both have to find the same tile, give or take the pixels by which the client rounds the
     * corners of a tile, see {@link FarRingView}. The scene also finds ground without a colour, such as that of an upper
     * floor around a building, which nobody sees and the ring lacks. Right at the camera it leaves out whole tiles that the
     * ring cuts off, so those do not count.
     */
    private static void ground() {
        int same = 0;
        int rounded = 0;
        int beyond = 0;
        int unseen = 0;
        List<String> wrong = new ArrayList<>();
        for (int yaw = 0; yaw < 2048; yaw += 341) {
            for (int pitch : new int[] {128, 250}) {
                look(yaw, pitch);
                for (int x = 7; x < WIDTH; x += 133) {
                    for (int y = 5; y < HEIGHT; y += 71) {
                        client.settings.farDrawDistance = FAR;
                        frame(x, y, true);
                        FarRingPicker.Spot spot = game.farPicker.ground(game.farRing.ring(), x, y);
                        if (SceneGraph.anInt485 == -1) {
                            if (spot != null) beyond++;
                            check(game.farWalk.active() == (spot != null), "a click on far ground starts a walk");
                            game.farWalk.stop();
                            continue;
                        }
                        check(!game.farWalk.active(), "a click on the scene is up to the scene");
                        if (Math.max(Math.abs(SceneGraph.anInt485 - (game.anInt1216 >> 7)),
                                Math.abs(SceneGraph.anInt486 - (game.anInt1218 >> 7))) <= AT_CAMERA) continue;
                        if (sceneTile(x, y)) same++;
                        else if (sceneTileNear(x, y)) rounded++;
                        else if (withoutColour(SceneGraph.anInt485, SceneGraph.anInt486)) unseen++;
                        else wrong.add(x + "," + y + " with yaw " + yaw + " and pitch " + pitch + " is " + spot
                                + " and in the scene " + (SceneGraph.anInt485 + game.topLeftTileX) + ","
                                + (SceneGraph.anInt486 + game.topLeftTileY));
                    }
                }
            }
        }
        System.out.println("Ground: " + same + " the same, " + rounded + " a pixel off, " + unseen + " unseen, " + beyond + " only in the ring, "
                + wrong.size() + " wrong " + wrong.subList(0, Math.min(5, wrong.size())));
        check(same > 500 && rounded * 10 < same && unseen * 20 < same && beyond > 50, "the ring finds the same ground");
        check(wrong.size() * 200 < same, "nothing else: " + wrong);
    }

    private static boolean sceneTileNear(int x, int y) {
        for (int right = -ROUNDING; right <= ROUNDING; right++)
            for (int down = -ROUNDING; down <= ROUNDING; down++) if (sceneTile(x + right, y + down)) return true;
        return false;
    }

    /** Whether the ring has the tile at this point that the scene found last. */
    private static boolean sceneTile(int x, int y) {
        FarRingPicker.Spot spot = game.farPicker.ground(game.farRing.ring(), x, y);
        return spot != null && spot.x() == SceneGraph.anInt485 + game.topLeftTileX
                && spot.y() == SceneGraph.anInt486 + game.topLeftTileY;
    }

    private static boolean withoutColour(int x, int y) {
        for (Tile[][] plane : game.sceneGraph.tiles) {
            Tile tile = plane[x][y];
            if (tile != null && tile.class3 != null && (tile.class3.anInt95 == NO_COLOUR || tile.class3.anInt97 == NO_COLOUR))
                return true;
            if (tile != null && tile.class20 != null)
                for (int value : tile.class20.anIntArray406) if (value == NO_COLOUR) return true;
        }
        return false;
    }

    /**
     * Whatever the ring finds among the objects of the scene is in the scene, and mostly under the mouse there too. The
     * client first tries a rough box around a model, which is too small for some that are close to the camera.
     */
    private static void objects() {
        int found = 0;
        int missing = 0;
        GpuCamera camera = new GpuCamera();
        for (int yaw = 0; yaw < 2048; yaw += 512) {
            for (int pitch : new int[] {128, 300}) {
                look(yaw, pitch);
                for (int x = 7; x < WIDTH; x += 97) {
                    for (int y = 5; y < HEIGHT; y += 71) {
                        frame(x, y, false);
                        FarRingPicker.Spot spot = game.farPicker.object(game.farRing.ring(), x, y);
                        check(spot == null || ObjectDefinition.forId(spot.objectId()).aBoolean759, "it can be used: " + spot);
                        // without the tiles that the scene drew, the ring finds those of the scene too
                        camera.set(game.anInt1216, game.anInt1217, game.anInt1218, yaw, pitch, 3, game.topLeftTileX,
                                game.topLeftTileY);
                        camera.ringDistance = 20;
                        FarRingPicker near = new FarRingPicker();
                        near.look(camera, ThreeDimensionalCanvas.halfParentWidth, ThreeDimensionalCanvas.halfParentHeight,
                                ThreeDimensionalCanvas.projectionScale);
                        spot = near.object(game.farRing.ring(), x, y);
                        if (spot == null) continue;
                        int uid = OBJECT_UID | spot.objectId() << 14 | spot.y() - game.topLeftTileY << 7
                                | spot.x() - game.topLeftTileX;
                        boolean hovered = false;
                        for (int index = 0; index < Model.hoveredCount; index++) hovered |= Model.hoveredModels[index] == uid;
                        check(game.sceneGraph.method271(spot.plane(), spot.x() - game.topLeftTileX,
                                spot.y() - game.topLeftTileY, uid) >= 0, "the scene has it as well: " + spot);
                        if (hovered) found++;
                        else missing++;
                    }
                }
            }
        }
        System.out.println("Objects: " + found + " under the mouse in the scene too, " + missing + " not");
        check(found > 60 && missing * 3 < found, "the ring finds the objects that the scene finds");
    }

    /** The menu over a far object has its options between Walk here and what the scene shows. */
    private static void menu() {
        standOn(FIELD_X, FIELD_Y);
        load();
        int menus = 0;
        Set<Integer> kinds = new HashSet<>();
        for (int yaw = 0; yaw < 2048; yaw += 256) {
            look(yaw, 128);
            frame(-1, -1, false);
            // as if the scene had nothing there, so that the rows of the ring are the only ones
            Model.hoveredCount = 0;
            for (int x = 7; x < WIDTH; x += 31) {
                for (int y = 5; y < HEIGHT; y += 23) {
                    Model.mouseX = x;
                    Model.mouseY = y;
                    FarRingPicker.Spot spot = game.farPicker.object(game.farRing.ring(), x, y);
                    if (spot == null || spot.plane() != 0) continue;
                    game.anInt1183 = 1;
                    game.generateContextOptions43((byte) 7);
                    check(game.anIntArray981[1] == client.WALK_ACTION, "Walk here comes first");
                    if (game.anInt1183 < 3) continue;
                    int last = game.anInt1183 - 1;
                    check(game.rightClickOptions[last].startsWith("Examine @cya@"), "Examine is there");
                    for (int row = 2; row < last; row++)
                        check(game.anIntArray981[row] >= client.FAR_OBJECT_ACTION && game.anIntArray981[row] < client.FAR_OBJECT_ACTION + 5
                                && game.anIntArray979[row] == spot.x() && game.anIntArray980[row] == spot.y()
                                && game.anIntArray982[row] == spot.objectId(), "a row has the object: " + game.rightClickOptions[row]);
                    if (last > 2) menus++;
                    kinds.add(spot.objectId());
                }
            }
        }
        System.out.println("Menus: " + menus + " with options, over " + kinds.size() + " kinds of objects");
        check(menus > 10 && kinds.size() > 5, "far objects have options");
        set("anInt1146", 1);
        game.anInt1183 = 1;
        game.generateContextOptions43((byte) 7);
        check(game.anInt1183 == 1, "a selected item is only for the scene");
        set("anInt1146", 0);
    }

    /** Runs the game's updates and the server until the walk is over, and gives what the client sent at the end. */
    private static List<Integer> run() {
        List<int[]> steps = new ArrayList<>();
        List<Integer> sent = new ArrayList<>();
        for (int update = 0; update < 20_000 && (game.farWalk.active() || !steps.isEmpty()); update++) {
            int from = game.outBuffer.position;
            if (game.farWalk.active()) game.farWalk.update(situation());
            for (int packet = from; packet < game.outBuffer.position; packet++)
                sent.add(game.outBuffer.buffer[packet] & 0xff);
            if (game.outBuffer.position > from) steps = route(from);
            game.outBuffer.position = 0;
            if (update % 30 != 29 || steps.isEmpty()) continue;
            int[] step = steps.remove(0);
            check(Math.max(Math.abs(step[0] - playerX()), Math.abs(step[1] - playerY())) <= 1, "the way has no gap");
            standOn(step[0], step[1]);
            int x = client.thisPlayer.walkingQueueX[0];
            int y = client.thisPlayer.walkingQueueY[0];
            if (x <= 15 || y <= 15 || x >= 88 || y >= 88) load();
        }
        check(!game.farWalk.active(), "the walk ends");
        return sent;
    }

    private static FarWalk.Situation situation() {
        try {
            var method = client.class.getDeclaredMethod("farSituation");
            method.setAccessible(true);
            return (FarWalk.Situation) method.invoke(game);
        } catch (ReflectiveOperationException missing) {
            throw new AssertionError(missing);
        }
    }

    /** The steps to the corners in a walking packet, which all have to be in the scene. */
    private static List<int[]> route(int at) {
        byte[] buffer = game.outBuffer.buffer;
        int corners = (buffer[at + 1] - 3) / 2;
        int firstX = (buffer[at + 2] - 128 & 0xff) + ((buffer[at + 3] & 0xff) << 8);
        int firstY = (buffer[at + 5] - 128 & 0xff) + ((buffer[at + 6] & 0xff) << 8);
        List<int[]> steps = new ArrayList<>();
        int x = playerX();
        int y = playerY();
        for (int corner = 0; corner < corners; corner++) {
            int toX = firstX + (corner == 0 ? 0 : buffer[at + 5 + 2 * corner]);
            int toY = firstY + (corner == 0 ? 0 : buffer[at + 6 + 2 * corner]);
            check(toX > game.topLeftTileX && toY > game.topLeftTileY && toX < game.topLeftTileX + 103
                    && toY < game.topLeftTileY + 103, "the server takes no corner outside of the scene");
            while (x != toX || y != toY) {
                x += Integer.signum(toX - x);
                y += Integer.signum(toY - y);
                steps.add(new int[] {x, y});
            }
        }
        return steps;
    }

    /** From Lumbridge to places far outside of its scene, and up to the closed gate that Al Kharid lies behind. */
    private static void walks() {
        for (int[] place : new int[][] {{3222, 3295}, {3150, 3230}, {3150, 3290}, {3290, 3224}}) {
            standOn(LUMBRIDGE_X, LUMBRIDGE_Y);
            if (game.topLeftTileX != ((LUMBRIDGE_X >> 3) - 6) * 8 || game.topLeftTileY != ((LUMBRIDGE_Y >> 3) - 6) * 8) load();
            FarRoute.Place leg = game.farRing.ring().route().nextLeg(0, playerX(), playerY(), place[0], place[1],
                    game.clippingPlanes[0].masks, game.topLeftTileX, game.topLeftTileY);
            check(leg != null, "there is a way");
            game.farWalk.start(new FarWalk.Target(place[0], place[1], 0, FarRing.NO_OBJECT, 0, false), playerX(), playerY());
            run();
            int away = Math.max(Math.abs(playerX() - place[0]), Math.abs(playerY() - place[1]));
            System.out.println("Walked to " + playerX() + "," + playerY() + ", " + away + " from " + place[0] + ","
                    + place[1]);
            check(place[0] == 3290 ? playerX() == AL_KHARID_GATE : away <= 2, "the walk ends where the click was");
        }
    }

    /** Uses the furthest tree or door that the view shows: the last packet is the click, from as close as the server wants. */
    private static void useObject() {
        standOn(FIELD_X, FIELD_Y);
        load();
        FarRingPicker.Spot furthest = null;
        int option = -1;
        for (int yaw = 0; yaw < 2048; yaw += 128) {
            look(yaw, 128);
            frame(-1, -1, false);
            for (int x = 7; x < WIDTH; x += 31) {
                for (int y = 5; y < 400; y += 11) {
                    FarRingPicker.Spot spot = game.farPicker.object(game.farRing.ring(), x, y);
                    if (spot == null || spot.plane() != 0 || furthest != null && away(spot) <= away(furthest)) continue;
                    String[] options = ObjectDefinition.forId(spot.objectId()).options;
                    if (options == null || options[0] == null) continue;
                    furthest = spot;
                    option = 0;
                }
            }
        }
        check(furthest != null && away(furthest) > 52, "there is something to use outside of the scene: " + furthest);
        int[] row = {client.FAR_OBJECT_ACTION + option, furthest.objectId(), furthest.x(), furthest.y()};
        game.anInt1183 = 1;
        game.anIntArray981[0] = row[0];
        game.anIntArray982[0] = row[1];
        game.anIntArray979[0] = row[2];
        game.anIntArray980[0] = row[3];
        game.sendOutgoingPackets(0, 8);
        check(game.farWalk.active(), "the menu row starts a walk");
        List<Integer> sent = run();
        int count = sent.size();
        int x = (sent.get(count - 6) << 8) + (sent.get(count - 5) - 128 & 0xff);
        int y = (sent.get(count - 3) << 8) + sent.get(count - 4);
        int id = (sent.get(count - 1) << 8) + sent.get(count - 2);
        System.out.println("Used " + ObjectDefinition.forId(id).name + " at " + x + "," + y);
        check(x == furthest.x() && y == furthest.y() && id == furthest.objectId(), "the click is on " + furthest + ": " + x + ","
                + y + " " + id);
        check(away(furthest) <= SERVER_REACH, "it comes from close by: " + away(furthest));
    }

    private static int away(FarRingPicker.Spot spot) {
        return Math.max(Math.abs(spot.x() - playerX()), Math.abs(spot.y() - playerY()));
    }

    private static void set(String name, Object value) {
        try {
            Field field = client.class.getDeclaredField(name);
            field.setAccessible(true);
            field.set(game, value);
        } catch (ReflectiveOperationException missing) {
            throw new AssertionError("the client has no " + name, missing);
        }
    }

    /** Draws nothing. */
    private static final class Backend implements GpuBackend {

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
