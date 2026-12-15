import luna.ClientConfigurationFixture;

import java.lang.reflect.Field;
import java.util.Properties;

/**
 * Checks the Hide roofs setting: the world view normally draws every plane and leaves out the planes above the player
 * while a roof is over the player or between the player and the camera, and with the setting on it always leaves them
 * out. Runs the real roof checks of {@code method117} and {@code method118} on a small hand made map.
 */
public final class HideRoofsTest {
    private static final int ROOF = 4;
    private static final int PLAYER_X = 50, PLAYER_Y = 50;
    /** Above 310 the camera is too steep for the line of sight check. */
    private static final int HIGH_PITCH = 400, LOW_PITCH = 300;

    public static void main(String[] args) throws Exception {
        try (ClientConfigurationFixture configurationFixture = ClientConfigurationFixture.install()) {
            Player previousPlayer = client.thisPlayer;
            boolean previousHideRoofs = client.settings.hideRoofs;
            try {
                client.settings.hideRoofs = false;
                settings(configurationFixture);
                roofsHiddenOnlyUnderARoof();
                roofsAlwaysHidden();
                scriptedCamera();
                commands(configurationFixture);
            } finally {
                client.thisPlayer = previousPlayer;
                client.settings.hideRoofs = previousHideRoofs;
            }
            System.out.println("HideRoofsTest passed");
        }
    }

    private static void settings(ClientConfigurationFixture fixture) throws Exception {
        ClientSettings defaults = ClientSettings.load();
        check(!defaults.hideRoofs, "Hide roofs is off when the file has no setting");
        defaults.hideRoofs = true;
        defaults.save();
        Properties saved = ClientConfigurationFixture.read(fixture.path());
        check("true".equals(saved.getProperty("hideRoofs")), "the setting is written to client.properties");
        check(ClientSettings.load().hideRoofs, "the setting is read back");
        defaults.hideRoofs = false;
        defaults.save();
    }

    private static void roofsHiddenOnlyUnderARoof() throws Exception {
        client game = newClient(0);
        check(game.highestDrawnPlane() == 3, "with no roof near the player every plane is drawn");

        game.aByteArrayArrayArray1125[0][PLAYER_X][PLAYER_Y] |= ROOF;
        check(game.highestDrawnPlane() == 0, "under a roof the planes above the player are left out");
        game.aByteArrayArrayArray1125[0][PLAYER_X][PLAYER_Y] = 0;

        // the camera stands five tiles south; a roof between it and the player only counts when the camera is low
        game.aByteArrayArrayArray1125[0][PLAYER_X][PLAYER_Y - 2] |= ROOF;
        check(game.highestDrawnPlane() == 3, "a roof in front of a steep camera is drawn");
        game.anInt1219 = LOW_PITCH;
        check(game.highestDrawnPlane() == 0, "a roof in front of a low camera hides the planes above the player");

        client upstairs = newClient(1);
        upstairs.aByteArrayArrayArray1125[1][PLAYER_X][PLAYER_Y] |= ROOF;
        check(upstairs.highestDrawnPlane() == 1, "upstairs under a roof, the player's floor is still drawn");
    }

    private static void roofsAlwaysHidden() throws Exception {
        client.settings.hideRoofs = true;
        try {
            client game = newClient(0);
            check(game.highestDrawnPlane() == 0, "with Hide roofs on, the planes above the player are always left out");
            game.anInt1219 = LOW_PITCH;
            game.aByteArrayArrayArray1125[0][PLAYER_X][PLAYER_Y] |= ROOF;
            check(game.highestDrawnPlane() == 0, "and under a roof too");

            client upstairs = newClient(2);
            check(upstairs.highestDrawnPlane() == 2, "upstairs, the floors below and the player's own are drawn");

            // method117 keeps running, so its periodic packet is still sent while the camera is low
            client packets = newClient(0);
            packets.anInt1219 = LOW_PITCH;
            packets.anInt951 = 2000;
            int position = packets.outBuffer.position;
            packets.highestDrawnPlane();
            check(packets.outBuffer.position > position && (packets.outBuffer.buffer[position] & 0xff) == 244,
                    "the roof check still runs with Hide roofs on");
        } finally {
            client.settings.hideRoofs = false;
        }
    }

    private static void scriptedCamera() throws Exception {
        client game = newClient(0);
        game.aBoolean1211 = true;
        game.anInt1216 = PLAYER_X * 128 + 64;
        game.anInt1218 = PLAYER_Y * 128 + 64;
        game.anInt1217 = -500;
        check(game.highestDrawnPlane() == 3, "a scripted camera with no roof under it draws every plane");
        game.aByteArrayArrayArray1125[0][PLAYER_X][PLAYER_Y] |= ROOF;
        check(game.highestDrawnPlane() == 0, "a scripted camera under a roof leaves out the planes above");
        game.aByteArrayArrayArray1125[0][PLAYER_X][PLAYER_Y] = 0;
        client.settings.hideRoofs = true;
        try {
            check(game.highestDrawnPlane() == 0, "with Hide roofs on a scripted camera leaves them out as well");
        } finally {
            client.settings.hideRoofs = false;
        }
    }

    private static void commands(ClientConfigurationFixture fixture) throws Exception {
        client game = newClient(0);
        check(game.handleClientCommand("::hideroofs on") && client.settings.hideRoofs
                && game.aStringArray1298[0].equals("Hide roofs: on."), "::hideroofs on turns the setting on");
        check("true".equals(ClientConfigurationFixture.read(fixture.path()).getProperty("hideRoofs")),
                "the command saves the setting");
        check(game.highestDrawnPlane() == 0, "the world view follows the command at once");
        check(game.handleClientCommand("::hideroofs") && !client.settings.hideRoofs,
                "::hideroofs without an argument flips the setting");
        check(game.handleClientCommand("::hideroofs maybe") && !client.settings.hideRoofs
                        && game.aStringArray1298[0].startsWith("Usage: ::hideroofs"),
                "an unknown argument shows the usage and changes nothing");
        check(!game.handleClientCommand("::hideroofsnow"), "a longer command is not taken");
        check("false".equals(ClientConfigurationFixture.read(fixture.path()).getProperty("hideRoofs")),
                "the setting is back at its default");
    }

    /**
     * A client on a flat 104 by 104 map with no roofs, the player in the middle on the given plane and the camera five
     * tiles south of the player, looking down steeply.
     */
    private static client newClient(int plane) throws Exception {
        client game = (client) unsafe().allocateInstance(client.class);
        game.aByte956 = 1;
        game.outBuffer = new JagBuffer(new byte[5000]);
        game.outBuffer.random = new IsaacRandom(new int[4]) {
            @Override
            public int nextInt() {
                return 0;
            }
        };
        game.aByte901 = -123;
        game.anInt1191 = game.anInt988 = -1;
        game.anIntArray1296 = new int[100];
        game.aStringArray1297 = new String[100];
        game.aStringArray1298 = new String[100];
        game.aByteArrayArrayArray1125 = new byte[4][104][104];
        game.intGroundArray = new int[4][105][105];
        game.plane = plane;
        client.thisPlayer = new Player();
        client.thisPlayer.unitX = PLAYER_X * 128 + 64;
        client.thisPlayer.unitY = PLAYER_Y * 128 + 64;
        game.anInt1216 = client.thisPlayer.unitX;
        game.anInt1218 = client.thisPlayer.unitY - 5 * 128;
        game.anInt1219 = HIGH_PITCH;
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
