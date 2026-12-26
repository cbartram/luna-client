import luna.ClientConfigurationFixture;

import java.lang.reflect.Field;

/**
 * Checks that the camera and the minimap do not drift: a new session faces exactly north with no camera or minimap
 * offsets, and the offsets stay at 0 however many client cycles pass.
 */
public final class CameraDriftTest {
    /** The drift moves every 500 client cycles, so this covers several of its steps. */
    private static final int CYCLES = 5_000;

    public static void main(String[] args) throws Exception {
        try (ClientConfigurationFixture ignored = ClientConfigurationFixture.install()) {
            check(!client.CAMERA_DRIFT, "the drift is off");
            newSessionFacesNorth();
            offsetsStayZero();
            System.out.println("CameraDriftTest passed");
        }
    }

    private static void newSessionFacesNorth() throws Exception {
        client game = newClient();
        game.anInt853 = 40;
        game.anInt1009 = -30;
        game.anInt1255 = 25;
        game.anInt916 = -50;
        game.anInt1233 = 8;
        game.anInt1252 = 2040;
        game.anInt1253 = 24;
        game.resetCameraDrift();
        checkNoOffsets(game, "a new session");
        check(game.anInt1252 == 0, "a new session faces exactly north, not " + game.anInt1252);
        check(game.anInt1253 == 0, "a turn under way at logout does not carry on: " + game.anInt1253);
    }

    private static void offsetsStayZero() throws Exception {
        client game = newClient();
        game.resetCameraDrift();
        // the steps and counters the drift would use, as the constructor sets them
        game.anInt854 = 2;
        game.anInt1010 = 2;
        game.anInt1256 = 1;
        game.anInt917 = 2;
        game.anInt1234 = 1;
        for (int cycle = 0; cycle < CYCLES; cycle++) {
            game.updateCameraDrift();
            checkNoOffsets(game, "after " + (cycle + 1) + " cycles");
        }
        check(game.anInt1252 == 0, "the camera yaw only turns when the player turns it");
    }

    private static void checkNoOffsets(client game, String when) {
        check(game.anInt853 == 0 && game.anInt1009 == 0, when + " the camera position has no offset: "
                + game.anInt853 + ", " + game.anInt1009);
        check(game.anInt1255 == 0, when + " the camera yaw has no offset: " + game.anInt1255);
        check(game.anInt916 == 0, when + " the minimap angle has no offset: " + game.anInt916);
        check(game.anInt1233 == 0, when + " the minimap scale has no offset: " + game.anInt1233);
    }

    /** A client allocated without its constructor, which needs a window. The drift only reads int fields. */
    private static client newClient() throws Exception {
        return (client) unsafe().allocateInstance(client.class);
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
