import luna.ClientConfigurationFixture;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Checks whom the target health box follows, what it says about them and where it stands.
 *
 * @author cbartram
 */
public final class TargetHealthTest {

    public static void main(String[] args) throws Exception {
        try (ClientConfigurationFixture ignored = ClientConfigurationFixture.install()) {
            dealtHits();
            takenHits();
            endOfAFight();
            castsAndCrowds();
            numbers();
            drawing();
            check(new ClientSettings().targetHealth, "the box is on by default");
            System.out.println("TargetHealthTest passed");
        }
    }

    /** Who faces whom, and who is on the screen. */
    private static final class Scene implements TargetHealth.World {
        final Player self = new Player();
        final Map<Actor, Actor> faces = new HashMap<>();
        final List<Actor> actors = new ArrayList<>();
        final TargetHealth health = new TargetHealth();
        int cycle = 1000;

        Npc npc(int current, int total) {
            Npc npc = new Npc();
            npc.hitType = current;
            npc.hitAmount = total;
            actors.add(npc);
            return npc;
        }

        Player player() {
            Player player = new Player();
            player.hitType = 50;
            player.hitAmount = 99;
            actors.add(player);
            return player;
        }

        /** A hit block of one tick. */
        Actor hit(Actor actor, int type) {
            actor.lastHitCycle = cycle + 300;
            health.hit(actor, actor == self, type);
            return tick(1);
        }

        Actor tick(int cycles) {
            cycle += cycles;
            health.update(self, this, cycle);
            return health.target();
        }

        @Override
        public Actor faced(Actor actor) {
            return faces.get(actor);
        }

        @Override
        public List<Actor> facing() {
            return actors.stream().filter(actor -> faces.get(actor) == self).toList();
        }

        @Override
        public boolean present(Actor actor) {
            return actors.contains(actor);
        }
    }

    private static void dealtHits() {
        Scene scene = new Scene();
        Npc goblin = scene.npc(3, 5), other = scene.npc(3, 5);
        check(scene.hit(goblin, Hitsplats.NORMAL) == null, "a hit on somebody the player does not face");
        scene.faces.put(scene.self, goblin);
        check(scene.tick(1) == null, "facing somebody is no fight");
        check(scene.hit(goblin, Hitsplats.TINTED_NORMAL) == null, "a hit of somebody else");
        check(scene.hit(goblin, 2) == null, "poison");
        check(scene.hit(goblin, Hitsplats.BLOCKED) == goblin, "the player's miss selects");
        check(scene.hit(other, Hitsplats.NORMAL) == goblin, "a second monster hit beside the target");
        scene.faces.put(scene.self, other);
        check(scene.hit(other, Hitsplats.MAXIMUM) == other, "the target changes with whom the player attacks");
    }

    private static void takenHits() {
        Scene scene = new Scene();
        Npc goblin = scene.npc(0, 0), guard = scene.npc(0, 0);
        check(scene.hit(scene.self, Hitsplats.NORMAL) == null, "a hit that nobody faces the player for");
        scene.faces.put(goblin, scene.self);
        check(scene.hit(scene.self, Hitsplats.TINTED_NORMAL) == null, "a tinted hit is not the player's");
        check(scene.hit(scene.self, Hitsplats.BLOCKED) == goblin, "the only one that faces the player attacks");
        scene.faces.put(guard, scene.self);
        check(scene.hit(scene.self, Hitsplats.NORMAL) == goblin, "the target stays while a second one joins");

        Player enemy = scene.player();
        scene.faces.put(scene.self, enemy);
        scene.faces.put(enemy, scene.self);
        check(scene.hit(scene.self, Hitsplats.NORMAL) == enemy, "the one the player fights back");

        Scene crowd = new Scene();
        crowd.faces.put(crowd.npc(0, 0), crowd.self);
        crowd.faces.put(crowd.npc(0, 0), crowd.self);
        check(crowd.hit(crowd.self, Hitsplats.NORMAL) == null, "two that face the player, and no way to tell");
        crowd.actors.remove(1);
        crowd.faces.put(crowd.self, crowd.npc(5, 5));
        check(crowd.hit(crowd.self, Hitsplats.NORMAL) == null, "a player busy with somebody else");
    }

    private static void endOfAFight() {
        Scene scene = new Scene();
        Npc goblin = scene.npc(3, 5);
        scene.faces.put(scene.self, goblin);
        scene.hit(goblin, Hitsplats.NORMAL);
        check(scene.tick(TargetHealth.LINGER - 1) == goblin, "stays for a while");
        check(scene.tick(1) == null, "goes some seconds after the fight");

        scene.hit(goblin, Hitsplats.NORMAL);
        goblin.hitType = 0;
        check(scene.tick(1) == null, "goes at its death");
        check(scene.hit(goblin, Hitsplats.NORMAL) == null, "the killing hit shows nothing");

        goblin.hitType = 3;
        scene.hit(goblin, Hitsplats.NORMAL);
        scene.actors.remove(goblin);
        check(scene.tick(1) == null, "goes when the target is gone");

        scene.actors.add(goblin);
        scene.hit(goblin, Hitsplats.NORMAL);
        scene.self.hitType = 0;
        scene.self.hitAmount = 10;
        check(scene.hit(scene.self, Hitsplats.NORMAL) == null, "goes at the player's death");

        scene.self.hitType = 10;
        scene.hit(goblin, Hitsplats.NORMAL);
        scene.self.hitType = 0;
        scene.self.lastHitCycle = scene.cycle + 300;
        check(scene.tick(1) == null, "goes when the player dies of poison, which selects nobody");

        scene.self.hitType = 10;
        scene.hit(goblin, Hitsplats.NORMAL);
        scene.health.reset();
        check(scene.health.target() == null, "a new login starts without a target");
    }

    private static void castsAndCrowds() {
        Scene scene = new Scene();
        Npc goblin = scene.npc(3, 5);
        scene.faces.put(scene.self, goblin);
        scene.tick(1);
        scene.faces.remove(scene.self);
        scene.tick(90);
        check(scene.hit(goblin, Hitsplats.NORMAL) == goblin, "a spell lands after the player stopped facing");
        scene.health.reset();
        scene.tick(TargetHealth.FACED_MEMORY);
        check(scene.hit(goblin, Hitsplats.NORMAL) == null, "long after facing somebody");

        Scene followed = new Scene();
        followed.faces.put(followed.player(), followed.self);
        Npc attacker = followed.npc(0, 0);
        followed.faces.put(attacker, followed.self);
        check(followed.hit(followed.self, Hitsplats.NORMAL) == attacker, "a follower does not hide the monster");

        Scene respawned = new Scene();
        Player enemy = respawned.player();
        enemy.hitType = 0;
        respawned.faces.put(enemy, respawned.self);
        check(respawned.hit(respawned.self, Hitsplats.NORMAL) == enemy && TargetHealth.filled(enemy, 100) == 100,
                "an old death is not a death now");
    }

    private static void numbers() {
        Npc npc = new Npc();
        check(TargetHealth.numbers(npc) == null && TargetHealth.filled(npc, 100) == 100, "never hit");
        npc.hitType = 40;
        npc.hitAmount = 80;
        check("40 / 80".equals(TargetHealth.numbers(npc)) && TargetHealth.filled(npc, 100) == 50, "the bytes");
        npc.hitType = 128;
        npc.hitAmount = 255;
        check(TargetHealth.numbers(npc) == null, "scaled numbers are not shown");
        npc.exactHealth = 1500;
        npc.exactTotalHealth = 3000;
        check("1500 / 3000".equals(TargetHealth.numbers(npc)) && TargetHealth.filled(npc, 100) == 50, "exact");
        npc.exactHealth = 1;
        check(TargetHealth.filled(npc, 100) == 1, "alive shows at least a pixel");

        Player player = new Player();
        player.hitType = 40;
        player.hitAmount = 80;
        check(TargetHealth.numbers(player) == null && TargetHealth.filled(player, 100) == 50, "players: bar only");

        check(TargetHealth.left(512, 512) == (512 - TargetHealth.WIDTH) / 2, "in the middle");
        check(TargetHealth.left(765, 400) == 400 - TargetHealth.WIDTH, "beside what covers the right side");
        check(TargetHealth.left(200, 100) == 0, "never off the view");
    }

    private static void drawing() throws Exception {
        Scene scene = new Scene();
        Npc boss = scene.npc(255, 255);
        boss.exactHealth = 750;
        boss.exactTotalHealth = 3000;
        scene.faces.put(scene.self, boss);
        scene.hit(boss, Hitsplats.NORMAL);

        int width = 320, height = 80, left = 40, top = 22;
        int[] pixels = new int[width * height];
        Drawable.putPixels(width, height, pixels);
        scene.health.draw(blankFont(), "Boss", left, top);

        int barRow = top + 18;
        int health = pixels[barRow * width + left + 6], missing = pixels[barRow * width + left + TargetHealth.WIDTH - 6];
        check(health != 0 && missing != 0 && health != missing, "two colours on the bar");
        int filled = 0;
        for (int x = 0; x < width; x++) if (pixels[barRow * width + x] == health) filled++;
        check(filled == (TargetHealth.WIDTH - 8) / 4, "a quarter of the bar is filled: " + filled);
        for (int x = 0; x < width; x++) {
            check(pixels[(top - 1) * width + x] == 0 && pixels[(top + TargetHealth.HEIGHT) * width + x] == 0,
                    "nothing outside the box");
        }
    }

    /** A font that draws nothing. */
    private static JagFont blankFont() throws Exception {
        Field field = sun.misc.Unsafe.class.getDeclaredField("theUnsafe");
        field.setAccessible(true);
        JagFont font = (JagFont) ((sun.misc.Unsafe) field.get(null)).allocateInstance(JagFont.class);
        font.glyphData = new byte[256][0];
        font.glyphWidth = new int[256];
        font.glyphHeight = new int[256];
        font.glyphAttribute1_1503 = new int[256];
        font.glyphAttribute2_1504 = new int[256];
        font.anIntArray1505 = new int[256];
        font.anInt1506 = 10;
        return font;
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
