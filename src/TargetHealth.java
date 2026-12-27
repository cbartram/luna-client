import java.util.ArrayList;
import java.util.List;

/**
 * The name and health of whoever the player is fighting, shown at the top of the game view.
 * <p>
 * A hit block does not say who dealt it, so the target is read from two things: whom the player faces, and who faces the
 * player. A hit that the player dealt selects the actor the player faces, or faced a moment ago, as a cast spell ends
 * the facing before it lands. A hit that the player took selects the actor the player faces when it faces back, and
 * otherwise the only monster that faces the player, or the only player when no monster does. A server that knows
 * {@link Hitsplats#CLIENT_BUTTON} tints the hits between others, and those never select anybody.
 * <p>
 * The health is that of the actor's last hit block, which has one byte for each number. A server that knows
 * {@link #CLIENT_BUTTON} adds the exact numbers of monsters that do not fit into them. Players are shown without
 * numbers.
 *
 * @author cbartram
 */
final class TargetHealth {

    /** The virtual button that tells the server this client reads {@link #EXACT_HEALTH} hits. */
    static final int CLIENT_BUTTON = 20091;
    /** Added to the hitsplat number of a hit whose exact health follows it, as two shorts. */
    static final int EXACT_HEALTH = 0x80;
    /** The client cycles of 20 ms for which the target stays after the player's last hit, 10 seconds. */
    static final int LINGER = 500;
    /** The cycles for which a dealt hit still belongs to whom the player faced last, 5 seconds. */
    static final int FACED_MEMORY = 250;
    /** The most health that one byte of a hit block holds. */
    private static final int BYTE_HEALTH = 255;

    static final int WIDTH = 170, HEIGHT = 34;
    /** The highest the box stands, which keeps it below the line that names what a click would do. */
    static final int TOP = 22;
    private static final int BAR_Y = 17, BAR_HEIGHT = 14, BAR_MARGIN = 4;
    private static final int BACKGROUND = 0x000000, OPACITY = 140, EDGE = 0x3a342a;
    private static final int HEALTH = 0x00912c, MISSING = 0x9b1c14, NAME = 0xffff00, NUMBERS = 0xffffff;

    /** The actors on the screen, as the client holds them. */
    interface World {
        /** The player or NPC that an actor faces, or {@code null}. */
        Actor faced(Actor actor);

        /** Every other player and NPC that faces the local player. */
        List<Actor> facing();

        /** Whether an actor is still there. */
        boolean present(Actor actor);
    }

    private final List<Actor> dealt = new ArrayList<>();
    private boolean taken;
    private Actor target, lastFaced;
    private int until, facedUntil;

    /** Whether a hitsplat number stands for a hit that the player may have a part in. */
    private static boolean own(int type) {
        return type == Hitsplats.BLOCKED || type == Hitsplats.NORMAL || type == Hitsplats.MAXIMUM;
    }

    /**
     * Records a hit block, which {@link #update} weighs once all blocks of the tick are read.
     *
     * @param actor The actor that was hit.
     * @param local Whether that is the local player.
     * @param type The hitsplat number, without {@link #EXACT_HEALTH}.
     */
    void hit(Actor actor, boolean local, int type) {
        if (!own(type)) return;
        if (local) taken = true;
        else dealt.add(actor);
    }

    /**
     * Chooses the target from the hits since the last call, and drops one that died, left or was not fought for
     * {@link #LINGER} cycles.
     *
     * @param self The local player.
     * @param world The actors on the screen.
     * @param cycle The client cycle.
     */
    void update(Actor self, World world, int cycle) {
        Actor faced = world.faced(self);
        if (faced != null) {
            lastFaced = faced;
            facedUntil = cycle + FACED_MEMORY;
        }
        if (!dealt.isEmpty() || taken) {
            Actor fought = faced != null ? faced : cycle < facedUntil ? lastFaced : null;
            Actor chosen = fought != null && dealt.contains(fought) ? fought : null;
            if (chosen == null && taken) chosen = attacker(self, faced, world);
            if (chosen != null) {
                forgetOldDeath(chosen, cycle);
                target = chosen;
                until = cycle + LINGER;
            }
            dealt.clear();
            taken = false;
        }
        if (target != null && (cycle >= until || dead(self, cycle) || dead(target, cycle) || !world.present(target))) {
            target = null;
        }
    }

    private Actor attacker(Actor self, Actor faced, World world) {
        if (faced != null && world.faced(faced) == self) return faced;
        if (target != null && world.faced(target) == self) return target;
        if (faced != null) return null;
        List<Actor> facing = world.facing();
        // a player who only follows must not hide the monster that attacks
        List<Actor> monsters = facing.stream().filter(actor -> actor instanceof Npc).toList();
        List<Actor> likely = monsters.isEmpty() ? facing : monsters;
        return likely.size() == 1 ? likely.get(0) : null;
    }

    /** Whether the actor's last hit left no health, while that hit is still shown over its head. */
    private static boolean dead(Actor actor, int cycle) {
        return actor.hitAmount > 0 && actor.hitType == 0 && actor.lastHitCycle > cycle;
    }

    /** Somebody who came back to life keeps the empty health of the death until the next hit block. */
    private static void forgetOldDeath(Actor actor, int cycle) {
        if (actor.hitType != 0 || actor.lastHitCycle > cycle) return;
        actor.hitAmount = 0;
        actor.exactTotalHealth = 0;
    }

    void reset() {
        dealt.clear();
        taken = false;
        target = null;
        lastFaced = null;
        facedUntil = 0;
    }

    Actor target() {
        return target;
    }

    /**
     * The numbers on the bar.
     *
     * @return The current and maximum health such as {@code 1200 / 3000}, or {@code null} for a player, for a monster
     *         that no hit block has told about, and for one whose health did not fit and was not sent exactly.
     */
    static String numbers(Actor actor) {
        if (!(actor instanceof Npc)) return null;
        if (actor.exactTotalHealth > 0) return actor.exactHealth + " / " + actor.exactTotalHealth;
        if (actor.hitAmount <= 0 || actor.hitAmount >= BYTE_HEALTH) return null;
        return actor.hitType + " / " + actor.hitAmount;
    }

    /**
     * How much of a bar is filled. An actor that no hit block has told about has a full one, and one that is alive
     * always has at least a pixel.
     */
    static int filled(Actor actor, int width) {
        long current = actor.exactTotalHealth > 0 ? actor.exactHealth : actor.hitType;
        long total = actor.exactTotalHealth > 0 ? actor.exactTotalHealth : actor.hitAmount;
        if (total <= 0) return width;
        if (current <= 0) return 0;
        return (int) Math.max(1, Math.min(width, current * width / total));
    }

    /**
     * The left edge of the box: in the middle of the game view, and clear of what covers its right side.
     *
     * @param viewportWidth The width of the game view.
     * @param right The first column, relative to the game view, that the box has to stay out of.
     */
    static int left(int viewportWidth, int right) {
        return Math.max(0, Math.min((viewportWidth - WIDTH) / 2, right - WIDTH));
    }

    /**
     * Draws the box into the current {@link Drawable} target.
     *
     * @param name The target's name.
     * @param left The left edge of the box.
     * @param top The upper edge of the box.
     */
    void draw(JagFont font, String name, int left, int top) {
        Drawable.drawTransparentFullRect(left, top, WIDTH, HEIGHT, BACKGROUND, OPACITY);
        Drawable.drawRect(left, top, WIDTH, HEIGHT, EDGE);
        int centre = left + WIDTH / 2;
        text(font, name, centre, top + 13, NAME);
        int barLeft = left + BAR_MARGIN, barWidth = WIDTH - 2 * BAR_MARGIN;
        int filled = filled(target, barWidth);
        Drawable.drawFullRect(barLeft, top + BAR_Y, filled, BAR_HEIGHT, HEALTH);
        Drawable.drawFullRect(barLeft + filled, top + BAR_Y, barWidth - filled, BAR_HEIGHT, MISSING);
        String numbers = numbers(target);
        if (numbers != null) text(font, numbers, centre, top + BAR_Y + 12, NUMBERS);
    }

    private static void text(JagFont font, String text, int centre, int baseline, int colour) {
        font.drawHorizontallyCenteredString(centre + 1, baseline + 1, 0, text);
        font.drawHorizontallyCenteredString(centre, baseline, colour, text);
    }
}
