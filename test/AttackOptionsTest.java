import luna.ClientConfiguration;
import luna.ClientConfigurationFixture;

import java.lang.reflect.Field;
import java.util.Properties;

/**
 * Checks the player and NPC attack option settings: which row is the left click on a lower and a higher level target in
 * each mode, that the original mode keeps the level, team and pinned option rules, that Hidden leaves only Attack out,
 * and that both settings persist.
 */
public final class AttackOptionsTest {
    private static final int OWN_LEVEL = 50, LOWER = 20, HIGHER = 90;
    private static final int WALK_HERE = 14;
    /** The NPC menu actions of the five option slots, and the player ones. */
    private static final int[] NPC_ACTIONS = {318, 921, 118, 553, 432};
    private static final int[] PLAYER_ACTIONS = {200, 493, 408, 677, 876};

    public static void main(String[] args) throws Exception {
        try (ClientConfigurationFixture fixture = ClientConfigurationFixture.install()) {
            ClientSettings previousSettings = client.settings;
            Player previousPlayer = client.thisPlayer;
            try {
                client.settings = new ClientSettings();
                defaults();
                npcModes();
                playerModes();
                playerTeams();
                pinnedOptions();
                persistence(fixture);
                validation(fixture);
            } finally {
                client.settings = previousSettings;
                client.thisPlayer = previousPlayer;
            }
            System.out.println("AttackOptionsTest passed");
        }
    }

    private static void defaults() {
        check(client.settings.playerAttackOptions == AttackOptions.DEPENDS_ON_COMBAT_LEVELS
                        && client.settings.npcAttackOptions == AttackOptions.DEPENDS_ON_COMBAT_LEVELS,
                "both settings start on the original rule");
        check(AttackOptions.NAMES.length == 4, "the panel names all four modes");
    }

    private static void npcModes() throws Exception {
        for (int mode = 0; mode < 4; mode++) {
            client.settings.npcAttackOptions = mode;
            for (int level : new int[] {LOWER, HIGHER}) {
                String what = AttackOptions.NAMES[mode] + " on a level " + level + " NPC";
                boolean attackFirst = mode == AttackOptions.LEFT_CLICK_WHERE_AVAILABLE
                        || mode == AttackOptions.DEPENDS_ON_COMBAT_LEVELS && level <= OWN_LEVEL;
                client attackOnly = newClient();
                attackOnly.method82(npc(level, null, "Attack"), 0, 0, 0, (byte) -76);
                attackOnly.sortMenuOptions();
                int top = attackOnly.anIntArray981[attackOnly.anInt1183 - 1];
                check(attackFirst ? top == NPC_ACTIONS[1] : top == WALK_HERE,
                        (attackFirst ? "Attack" : "Walk here") + " is the left click: " + what);

                // with another option, a demoted or hidden Attack leaves that option as the left click
                client game = newClient();
                game.method82(npc(level, "Talk-to", "Attack"), 0, 0, 0, (byte) -76);
                game.sortMenuOptions();
                top = game.anIntArray981[game.anInt1183 - 1];
                check(attackFirst ? top == NPC_ACTIONS[1] : top == NPC_ACTIONS[0],
                        (attackFirst ? "Attack" : "Talk-to") + " is the left click beside Talk-to: " + what);
                int attack = find(game, "Attack");
                if (mode == AttackOptions.HIDDEN) {
                    check(attack == -1, "Attack is left out of the menu: " + what);
                } else {
                    check(attack != -1, "Attack stays in the menu: " + what);
                    check(game.anIntArray981[attack] % AttackOptions.DEMOTED == NPC_ACTIONS[1],
                            "Attack keeps its own action under any offset: " + what);
                }
                int talk = find(game, "Talk-to");
                check(talk != -1 && game.anIntArray981[talk] == NPC_ACTIONS[0], "Talk-to is never changed: " + what);
                check(find(game, "Examine") != -1, "Examine is still offered: " + what);
            }
        }
        client.settings.npcAttackOptions = AttackOptions.DEPENDS_ON_COMBAT_LEVELS;
        client game = newClient();
        game.method82(npc(OWN_LEVEL, "Attack"), 0, 0, 0, (byte) -76);
        game.sortMenuOptions();
        check(game.anIntArray981[game.anInt1183 - 1] == NPC_ACTIONS[0], "an NPC of your own level is attacked by a click");
    }

    private static void playerModes() throws Exception {
        for (int mode = 0; mode < 4; mode++) {
            client.settings.playerAttackOptions = mode;
            for (int level : new int[] {LOWER, HIGHER}) {
                String what = AttackOptions.NAMES[mode] + " on a level " + level + " player";
                boolean attackFirst = mode == AttackOptions.LEFT_CLICK_WHERE_AVAILABLE
                        || mode == AttackOptions.DEPENDS_ON_COMBAT_LEVELS && level <= OWN_LEVEL;
                check(leftClick(level, 0, 0) == (attackFirst ? PLAYER_ACTIONS[0] : WALK_HERE),
                        (attackFirst ? "Attack" : "Walk here") + " is the left click: " + what);

                client game = newClient();
                game.method38(0, 0, 3, player(level, 0), 0);
                game.sortMenuOptions();
                int top = game.anIntArray981[game.anInt1183 - 1];
                check(attackFirst ? top == PLAYER_ACTIONS[0] : top == PLAYER_ACTIONS[2],
                        (attackFirst ? "Attack" : "Follow") + " is the left click beside other options: " + what);
                int attack = find(game, "Attack");
                check(mode == AttackOptions.HIDDEN ? attack == -1 : attack != -1,
                        "Attack is " + (mode == AttackOptions.HIDDEN ? "left out: " : "offered: ") + what);
                int trade = find(game, "Trade with");
                check(trade != -1 && game.anIntArray981[trade] == PLAYER_ACTIONS[3], "Trade with is never changed: " + what);
                check(game.rightClickOptions[find(game, "Walk here")].contains("Tester"),
                        "Walk here still names the player: " + what);
            }
        }
    }

    /** The original rule follows teams over levels; the other modes override both. */
    private static void playerTeams() throws Exception {
        client.settings.playerAttackOptions = AttackOptions.DEPENDS_ON_COMBAT_LEVELS;
        check(leftClick(LOWER, 1, 1) == WALK_HERE, "a lower level teammate is not attacked by a click");
        check(leftClick(HIGHER, 1, 2) == PLAYER_ACTIONS[0], "a higher level rival team member is attacked by a click");
        check(leftClick(HIGHER, 0, 2) == WALK_HERE, "without a team of your own, levels decide");
        client.settings.playerAttackOptions = AttackOptions.LEFT_CLICK_WHERE_AVAILABLE;
        check(leftClick(LOWER, 1, 1) == PLAYER_ACTIONS[0], "left click where available attacks a teammate too");
        client.settings.playerAttackOptions = AttackOptions.ALWAYS_RIGHT_CLICK;
        check(leftClick(HIGHER, 1, 2) == WALK_HERE, "always right click walks even beside a rival team member");
        client.settings.playerAttackOptions = AttackOptions.DEPENDS_ON_COMBAT_LEVELS;
    }

    /** A non attack option the server pinned below Walk here stays there in every mode. */
    private static void pinnedOptions() throws Exception {
        for (int mode = 0; mode < 4; mode++) {
            client.settings.playerAttackOptions = mode;
            client game = newClient();
            game.aBooleanArray1070[2] = true;
            game.method38(0, 0, 3, player(LOWER, 0), 0);
            int follow = find(game, "Follow");
            check(follow != -1 && game.anIntArray981[follow] == PLAYER_ACTIONS[2] + AttackOptions.DEMOTED,
                    "a pinned option keeps its offset with " + AttackOptions.NAMES[mode]);
        }
        client.settings.playerAttackOptions = AttackOptions.DEPENDS_ON_COMBAT_LEVELS;
    }

    private static void persistence(ClientConfigurationFixture fixture) throws Exception {
        client game = newClient();
        game.setPlayerAttackOptions(AttackOptions.LEFT_CLICK_WHERE_AVAILABLE);
        game.setNpcAttackOptions(AttackOptions.HIDDEN);
        Properties saved = ClientConfigurationFixture.read(fixture.path());
        check("2".equals(saved.getProperty("playerAttackOptions")) && "3".equals(saved.getProperty("npcAttackOptions")),
                "both settings are written to client.properties");
        ClientSettings loaded = ClientSettings.load();
        check(loaded.playerAttackOptions == AttackOptions.LEFT_CLICK_WHERE_AVAILABLE
                && loaded.npcAttackOptions == AttackOptions.HIDDEN, "both settings are read back");
        game.setPlayerAttackOptions(AttackOptions.DEPENDS_ON_COMBAT_LEVELS);
        game.setNpcAttackOptions(AttackOptions.DEPENDS_ON_COMBAT_LEVELS);
    }

    private static void validation(ClientConfigurationFixture fixture) throws Exception {
        Properties broken = ClientConfigurationFixture.read(fixture.path());
        broken.setProperty("npcAttackOptions", "4");
        java.nio.file.Path file = fixture.directory().resolve("broken.properties");
        ClientConfigurationFixture.write(file, broken);
        boolean rejected = false;
        try {
            ClientConfiguration.load(file);
        } catch (IllegalArgumentException expected) {
            rejected = expected.getMessage().contains("npcAttackOptions");
        }
        check(rejected, "a mode out of range is rejected and named");
    }

    /** The left click on a player who offers only Attack, with the teams of both players. */
    private static int leftClick(int level, int ownTeam, int theirTeam) throws Exception {
        client game = newClient();
        game.aStringArray1069[2] = game.aStringArray1069[3] = null;
        client.thisPlayer.team = ownTeam;
        game.method38(0, 0, 3, player(level, theirTeam), 0);
        game.sortMenuOptions();
        client.thisPlayer.team = 0;
        return game.anIntArray981[game.anInt1183 - 1];
    }

    /** The row whose option starts with some text, or -1. */
    private static int find(client game, String option) {
        for (int row = 0; row < game.anInt1183; row++) {
            if (game.rightClickOptions[row].startsWith(option)) return row;
        }
        return -1;
    }

    private static NpcDefinition npc(int level, String... options) {
        NpcDefinition npc = new NpcDefinition();
        npc.name = "Guard";
        npc.anInt639 = level;
        npc.aStringArray646 = new String[5];
        System.arraycopy(options, 0, npc.aStringArray646, 0, options.length);
        return npc;
    }

    private static Player player(int level, int team) {
        Player player = new Player();
        player.username = "Tester";
        player.anInt1753 = level;
        player.team = team;
        return player;
    }

    /**
     * A client allocated without its window, holding a menu with Cancel and Walk here as the world view builds it, and
     * the options the server gives other players: Attack, Follow and Trade with.
     */
    private static client newClient() throws Exception {
        client game = (client) unsafe().allocateInstance(client.class);
        game.rightClickOptions = new String[500];
        game.anIntArray979 = new int[500];
        game.anIntArray980 = new int[500];
        game.anIntArray981 = new int[500];
        game.anIntArray982 = new int[500];
        game.rightClickOptions[0] = "Cancel";
        game.anIntArray981[0] = 1016;
        game.rightClickOptions[1] = "Walk here";
        game.anIntArray981[1] = WALK_HERE;
        game.anInt1183 = 2;
        game.aStringArray1069 = new String[5];
        game.aBooleanArray1070 = new boolean[5];
        game.aStringArray1069[0] = "Attack";
        game.aStringArray1069[2] = "Follow";
        game.aStringArray1069[3] = "Trade with";
        client.thisPlayer = player(OWN_LEVEL, 0);
        client.thisPlayer.username = "Me";
        return game;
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
