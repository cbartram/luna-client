import java.util.ArrayList;
import java.util.List;

/** Checks the way to places around the scene, and how a walk there goes on from scene to scene. Needs no cache. */
public final class FarWalkTest {

    /** The scene lies 48 tiles inside of the collision, whose corner is this world tile. */
    private static final int BASE_X = 3000;
    private static final int BASE_Y = 6400;
    private static final int PADDING = 48;
    private static final int SCENE_X = BASE_X + PADDING;
    private static final int SCENE_Y = BASE_Y + PADDING;
    private static final int SIZE = 200;
    private static final int BLOCKED = 0x100;
    private static final int UNLOADED = 0x1000000;

    private static final List<String> done = new ArrayList<>();
    private static boolean noWay;

    public static void main(String[] args) {
        straight();
        around();
        closest();
        sceneKnowsBetter();
        corners();
        legs();
        object();
        objectOutOfReach();
        interrupted();
        stopped();
        windows();
        otherActions();
        run();
        System.out.println("FarWalkTest passed");
    }

    private static ClippingPlane[] open(int size) {
        ClippingPlane[] planes = new ClippingPlane[4];
        for (int plane = 0; plane < 4; plane++) {
            planes[plane] = new ClippingPlane(size, 0, size);
            for (int x = 1; x < size - 1; x++)
                for (int y = 1; y < size - 1; y++) planes[plane].masks[x][y] &= ~UNLOADED;
        }
        return planes;
    }

    /** From the middle of the scene to a place with these distances from its corner. */
    private static FarRoute.Place leg(ClippingPlane[] far, ClippingPlane[] scene, int toX, int toY) {
        return new FarRoute(BASE_X, BASE_Y, far).nextLeg(0, SCENE_X + 52, SCENE_Y + 52, SCENE_X + toX, SCENE_Y + toY,
                scene[0].masks, SCENE_X, SCENE_Y);
    }

    private static void straight() {
        ClippingPlane[] far = open(SIZE);
        check(new FarRoute.Place(SCENE_X + 102, SCENE_Y + 52).equals(leg(far, open(104), 140, 52)),
                "a leg ends on the last tile of the scene that one can walk on");
        check(new FarRoute.Place(SCENE_X + 70, SCENE_Y + 60).equals(leg(far, open(104), 70, 60)),
                "a place in the scene takes one leg");
        check(leg(far, open(104), 52, 52) == null, "nobody has to walk to where they are");
        check(new FarRoute(BASE_X, BASE_Y, far).nextLeg(0, BASE_X - 1, BASE_Y, BASE_X + 9, BASE_Y, open(104)[0].masks,
                SCENE_X, SCENE_Y) == null, "there is no way from outside");
    }

    /** A wall outside of the scene with one gap makes the way leave the scene somewhere else. */
    private static void around() {
        ClippingPlane[] far = open(SIZE);
        for (int y = 0; y < SIZE; y++) if (y != PADDING + 98) far[0].masks[PADDING + 110][y] |= BLOCKED;
        FarRoute.Place leg = leg(far, open(104), 130, 52);
        check(leg.x() == SCENE_X + 102 && leg.y() > SCENE_Y + 85, "the way leads to the gap: " + leg);
    }

    /** Behind a river, the bank on this side is as close as one gets. */
    private static void closest() {
        ClippingPlane[] far = open(SIZE);
        ClippingPlane[] scene = open(104);
        for (int y = 0; y < SIZE; y++) far[0].masks[PADDING + 80][y] |= BLOCKED;
        for (int y = 0; y < 104; y++) scene[0].masks[80][y] |= BLOCKED;
        check(new FarRoute.Place(SCENE_X + 79, SCENE_Y + 30).equals(leg(far, scene, 140, 30)), "the way ends at the river");
    }

    /** A door that is open in the game lets the player through, although it is closed in the map files. */
    private static void sceneKnowsBetter() {
        ClippingPlane[] far = open(SIZE);
        ClippingPlane[] scene = open(104);
        for (int y = 0; y < SIZE; y++) far[0].masks[PADDING + 80][y] |= BLOCKED;
        check(leg(far, scene, 140, 52).x() == SCENE_X + 102, "the scene decides about its own tiles");
        far = open(SIZE);
        for (int y = 0; y < 104; y++) scene[0].masks[80][y] |= BLOCKED;
        check(leg(far, scene, 90, 52).x() == SCENE_X + 102 || leg(far, scene, 90, 52).y() != SCENE_Y + 52,
                "and a way around one that is closed leaves the scene");
    }

    /** One cannot cut the corner of a blocked tile. */
    private static void corners() {
        ClippingPlane[] scene = open(104);
        for (int[] tile : new int[][] {{53, 52}, {51, 52}, {52, 51}, {52, 53}}) scene[0].masks[tile[0]][tile[1]] |= BLOCKED;
        check(leg(open(SIZE), scene, 140, 140) == null, "four blocked tiles around the player leave no way out");
    }

    private static FarWalk walk() {
        done.clear();
        noWay = false;
        return new FarWalk(new FarWalk.Walker() {
            @Override
            public boolean walk(int x, int y) {
                done.add("walk " + (x - SCENE_X) + "," + (y - SCENE_Y));
                return !noWay;
            }

            @Override
            public void use(FarWalk.Target target) {
                done.add("use " + target.objectId() + " option " + target.option());
            }

            @Override
            public void outOfReach() {
                done.add("out of reach");
            }
        });
    }

    private static FarWalk.Target target(int x, int y, int objectId) {
        return new FarWalk.Target(SCENE_X + x, SCENE_Y + y, 0, objectId, 1, false);
    }

    /** The player on this tile, counted from the first scene, in a scene moved by some tiles to the east. */
    private static FarWalk.Situation at(int x, int y, int moved, boolean interfaceOpen) {
        return new FarWalk.Situation(new FarRoute(BASE_X + moved, BASE_Y, open(SIZE)), open(104)[0].masks, SCENE_X + moved,
                SCENE_Y, SCENE_X + x, SCENE_Y + y, 0, interfaceOpen);
    }

    private static void legs() {
        FarWalk walk = walk();
        walk.start(target(150, 52, FarRing.NO_OBJECT), SCENE_X + 52, SCENE_Y + 52);
        for (int x = 52; x < 88; x++) walk.update(at(x, 52, 0, false));
        check(done.equals(List.of("walk 102,52")), "one leg for one scene: " + done);
        for (int wait = 0; wait < 2 * FarWalk.STOPPED; wait++) walk.update(null);
        check(done.size() == 1 && walk.active(), "it waits for the next scene");
        for (int x = 88; x < 142; x++) walk.update(at(x, 52, 40, false));
        check(done.equals(List.of("walk 102,52", "walk 142,52")) && walk.active(), "the next scene brings the next leg: " + done);
        for (int x = 142; x <= 150; x++) walk.update(at(x, 52, 80, false));
        check(done.get(2).equals("walk 150,52") && !walk.active(), "it ends there: " + done);
    }

    private static void object() {
        FarWalk walk = walk();
        walk.start(target(80, 52, 1276), SCENE_X + 52, SCENE_Y + 52);
        for (int x = 52; x < 66; x++) walk.update(at(x, 52, 0, false));
        check(done.equals(List.of("walk 80,52")), "the server would not take the click yet: " + done);
        walk.update(at(66, 52, 0, false));
        check(done.get(1).equals("use 1276 option 1") && !walk.active(), "14 tiles away it does: " + done);
    }

    private static void objectOutOfReach() {
        FarWalk walk = walk();
        ClippingPlane[] scene = open(104);
        for (int y = 0; y < 104; y++) scene[0].masks[54][y] |= BLOCKED;
        ClippingPlane[] far = open(SIZE);
        for (int y = 0; y < SIZE; y++) far[0].masks[PADDING + 54][y] |= BLOCKED;
        walk.start(target(90, 52, 1276), SCENE_X + 53, SCENE_Y + 52);
        walk.update(new FarWalk.Situation(new FarRoute(BASE_X, BASE_Y, far), scene[0].masks, SCENE_X, SCENE_Y,
                SCENE_X + 53, SCENE_Y + 52, 0, false));
        check(done.equals(List.of("out of reach")) && !walk.active(), "the player hears about it: " + done);
        walk.start(target(90, 52, 1276), SCENE_X + 53, SCENE_Y + 52);
        walk.update(new FarWalk.Situation(null, scene[0].masks, SCENE_X, SCENE_Y, SCENE_X + 53, SCENE_Y + 52, 0, false));
        check(done.size() == 1 && !walk.active(), "without a ring it ends quietly: " + done);
    }

    private static void interrupted() {
        FarWalk walk = walk();
        walk.start(target(150, 52, 7), SCENE_X + 52, SCENE_Y + 52);
        walk.update(at(52, 52, 0, false));
        walk.playerWalks();
        check(!walk.active(), "another click ends it");
        walk.start(target(150, 52, 7), SCENE_X + 52, SCENE_Y + 52);
        walk.update(at(52, 52, 0, false));
        walk.update(at(52, 80, 0, false));
        check(!walk.active() && done.size() == 2, "a teleport ends it: " + done);
        walk.start(target(150, 52, 7), SCENE_X + 52, SCENE_Y + 52);
        walk.update(new FarWalk.Situation(null, null, SCENE_X, SCENE_Y, SCENE_X + 52, SCENE_Y + 52, 1, false));
        check(!walk.active() && done.size() == 2, "a ladder ends it: " + done);
        noWay = true;
        walk.start(target(150, 52, 7), SCENE_X + 52, SCENE_Y + 52);
        walk.update(at(52, 52, 0, false));
        check(!walk.active(), "a walk the client refuses ends it");
    }

    private static void stopped() {
        FarWalk walk = walk();
        walk.start(target(150, 52, FarRing.NO_OBJECT), SCENE_X + 52, SCENE_Y + 52);
        for (int wait = 0; wait < FarWalk.STOPPED; wait++) walk.update(at(52, 52, 0, false));
        check(done.size() == 1, "four ticks without a step are normal: " + done);
        walk.update(at(52, 52, 0, false));
        check(done.size() == 2, "after that it asks again: " + done);
        for (int wait = 0; wait < 20 * FarWalk.STOPPED && walk.active(); wait++) walk.update(at(52, 52, 0, false));
        check(!walk.active() && done.size() == 6, "but not for ever: " + done);
    }

    /** The server closes interfaces when the player walks, so none that is open may be closed by the next leg. */
    private static void windows() {
        FarWalk walk = walk();
        walk.start(target(150, 52, FarRing.NO_OBJECT), SCENE_X + 52, SCENE_Y + 52);
        walk.update(at(52, 52, 0, true));
        check(done.size() == 1, "the click itself may close one");
        for (int x = 53; x < 100; x++) walk.update(at(x, 52, 40, true));
        check(done.size() == 1 && walk.active(), "the next leg waits: " + done);
        walk.update(at(100, 52, 40, false));
        check(done.size() == 2, "until it is closed: " + done);
        for (int wait = 0; wait <= FarWalk.STOPPED; wait++) walk.update(at(100, 52, 40, true));
        check(done.size() == 2 && !walk.active(), "and a player who stands and reads stays: " + done);
    }

    /** Whoever eats goes on, and whoever starts to make something is not interrupted. */
    private static void otherActions() {
        FarWalk walk = walk();
        walk.start(target(150, 52, FarRing.NO_OBJECT), SCENE_X + 52, SCENE_Y + 52);
        walk.update(at(52, 52, 0, false));
        walk.playerActs();
        walk.update(at(53, 52, 0, false));
        for (int wait = 0; wait < FarWalk.STOPPED; wait++) walk.update(at(53, 52, 0, false));
        check(done.size() == 2 && walk.active(), "a player who acted and went on is brought further: " + done);
        walk.playerActs();
        for (int wait = 0; wait < FarWalk.STOPPED; wait++) walk.update(at(53, 52, 0, false));
        check(done.size() == 2 && !walk.active(), "one who acted and stands is left alone: " + done);
        walk.start(target(66, 52, 7), SCENE_X + 52, SCENE_Y + 52);
        walk.update(at(52, 52, 0, true));
        check(done.size() == 3 && walk.active(), "an object is not used while an interface is open: " + done);
        walk.update(at(52, 52, 0, false));
        check(done.get(3).equals("use 7 option 1"), "but once it is closed: " + done);
    }

    /** Ctrl counts as it was at the click, for every leg and for the last steps to the object. */
    private static void run() {
        for (boolean ctrl : new boolean[] {true, false}) {
            FarWalk[] walk = new FarWalk[1];
            List<Boolean> inverted = new ArrayList<>();
            walk[0] = new FarWalk(new FarWalk.Walker() {
                @Override
                public boolean walk(int x, int y) {
                    return inverted.add(walk[0].invertsRun(!ctrl));
                }

                @Override
                public void use(FarWalk.Target target) {
                    inverted.add(walk[0].invertsRun(!ctrl));
                }

                @Override
                public void outOfReach() {
                }
            });
            walk[0].start(new FarWalk.Target(SCENE_X + 80, SCENE_Y + 52, 0, 7, 0, ctrl), SCENE_X + 65, SCENE_Y + 52);
            walk[0].update(at(65, 52, 0, false));
            walk[0].update(at(66, 52, 0, false));
            check(inverted.equals(List.of(ctrl, ctrl)), "the walk runs as it was clicked: " + inverted);
            check(walk[0].invertsRun(true) && !walk[0].invertsRun(false), "other walks go by the key");
        }
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
