/**
 * Brings the player to a place they clicked on in the world around the scene, and uses the object there if they clicked on
 * one. The server takes a walk only inside of the scene and a click on an object only from close by. So this walks one leg
 * of a {@link FarRoute} after the other, the next one whenever the server has sent another scene, and leaves the object to
 * the client once the server takes the click. Only for the game thread.
 *
 * <p>It ends as soon as the player walks somewhere else, is teleported, changes the plane or cannot get on. It also ends if
 * the player stands still after doing something else, such as making arrows, which another step would interrupt.</p>
 */
final class FarWalk {

    /** What the client does for it. */
    interface Walker {

        /** Asks the server to walk to a world tile of the scene. Returns false if there is no way. */
        boolean walk(int x, int y);

        /** Uses an object, which is close enough now. */
        void use(Target target);

        /** The player got as close to an object as possible, and that is not close enough. */
        void outOfReach();
    }

    /**
     * Where to go.
     *
     * @param x the world tile, and the same for {@code y}. Of an object that is its south western one.
     * @param objectId the object to use there, or {@link FarRing#NO_OBJECT} to only walk.
     * @param option which of its options to use, from 0.
     * @param invertRun whether Ctrl was held at the click, which makes a player who walks run and the other way round.
     */
    record Target(int x, int y, int plane, int objectId, int option, boolean invertRun) { }

    /**
     * What the client knows at the moment.
     *
     * @param route the way around the scene, or null without a ring.
     * @param scene the flags of the scene on the plane of the player, {@link ClippingPlane#masks}.
     * @param sceneX the world tile x of the corner of the scene, and the same for {@code sceneY}.
     * @param x the world tile the player is on or about to step on, and the same for {@code y}.
     * @param interfaceOpen whether an interface or a dialogue is open. The server closes those when the player walks.
     */
    record Situation(FarRoute route, int[][] scene, int sceneX, int sceneY, int x, int y, int plane,
            boolean interfaceOpen) { }

    /** How close the server wants the player to be to an object, less one tile for the step it may be ahead. */
    static final int REACH = 14;
    /** Nobody gets further than this many tiles between two updates, which is four server ticks of running. */
    private static final int TELEPORT = 8;
    /** How many updates of 20 milliseconds the player stands still before the walk counts as stopped: four server ticks. */
    static final int STOPPED = 120;
    /**
     * How often a walk may stop on its way. A packet has room for 25 corners, so a leg with more of them ends early, and
     * something can stand in the way that the client knows nothing of.
     */
    private static final int MOST_STOPS = 5;

    private final Walker walker;
    /** Null while there is nothing to do. */
    private Target target;
    /** The target while the client is asked to walk there right now, which is no reason to end this, and otherwise null. */
    private Target walking;
    /** Whether the player did something else since the last step. */
    private boolean acted;
    /** Whether a leg was sent, and in which scene. */
    private boolean sent;
    private int sentSceneX;
    private int sentSceneY;
    private int lastX;
    private int lastY;
    private int standing;
    private int stops;

    FarWalk(Walker walker) {
        this.walker = walker;
    }

    /** Sets out from this world tile with the next {@link #update}. */
    void start(Target target, int fromX, int fromY) {
        this.target = target;
        sent = false;
        acted = false;
        lastX = fromX;
        lastY = fromY;
        standing = 0;
        stops = 0;
    }

    boolean active() {
        return target != null;
    }

    /** Has to be called whenever the player walks. Ends this, unless it is this that walks. */
    void playerWalks() {
        if (walking == null) target = null;
    }

    /** Has to be called whenever the player chooses anything from a menu. */
    void playerActs() {
        acted = true;
    }

    /** Whether a step that is sent now inverts the run setting, for a client that knows this of the player. */
    boolean invertsRun(boolean ctrlHeld) {
        return walking == null ? ctrlHeld : walking.invertRun;
    }

    void stop() {
        target = null;
    }

    /**
     * Has to be called with every update of the game.
     *
     * @param now null while the client waits for a scene or for the place of the player in it.
     */
    void update(Situation now) {
        if (target == null) return;
        if (now == null) {
            standing = 0;
            return;
        }
        int moved = distance(now.x, now.y, lastX, lastY);
        if (now.plane != target.plane || moved > TELEPORT) {
            stop();
            return;
        }
        standing = moved == 0 ? standing + 1 : 0;
        acted &= moved == 0;
        lastX = now.x;
        lastY = now.y;
        if (target.objectId != FarRing.NO_OBJECT && !now.interfaceOpen
                && distance(now.x, now.y, target.x, target.y) <= REACH) {
            walking = target;
            stop();
            try {
                walker.use(walking);
            } finally {
                walking = null;
            }
            return;
        }
        if (now.x == target.x && now.y == target.y) {
            stop();
            return;
        }
        boolean stopped = standing >= STOPPED;
        if (stopped && (now.interfaceOpen || acted || ++stops > MOST_STOPS)) {
            stop();
            return;
        }
        boolean otherScene = !sent || sentSceneX != now.sceneX || sentSceneY != now.sceneY;
        if (stopped || otherScene && !(sent && now.interfaceOpen)) leg(now);
    }

    private void leg(Situation now) {
        FarRoute.Place next = now.route == null ? null
                : now.route.nextLeg(now.plane, now.x, now.y, target.x, target.y, now.scene, now.sceneX, now.sceneY);
        if (next == null) {
            boolean outOfReach = target.objectId != FarRing.NO_OBJECT && now.route != null;
            stop();
            if (outOfReach) walker.outOfReach();
            return;
        }
        sent = true;
        sentSceneX = now.sceneX;
        sentSceneY = now.sceneY;
        standing = 0;
        walking = target;
        try {
            if (!walker.walk(next.x(), next.y())) stop();
        } finally {
            walking = null;
        }
    }

    /** The larger one of the ways along the two axes, which is how the server measures too. */
    private static int distance(int x, int y, int toX, int toY) {
        return Math.max(Math.abs(x - toX), Math.abs(y - toY));
    }
}
