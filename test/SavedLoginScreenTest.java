import luna.ClientConfigurationFixture;
import luna.LoginPreferences;
import luna.SavedLogins;

import java.lang.reflect.Field;
import java.util.Arrays;

/**
 * Clicks through the title screen of a computer that is still logged in. The buttons are the ones that
 * {@code drawSavedLogin} draws, in the coordinates of the login box.
 *
 * @author cbartram
 */
public final class SavedLoginScreenTest {

    public static void main(String[] args) throws Exception {
        try (ClientConfigurationFixture configuration = ClientConfigurationFixture.install()) {
            byte[] secret = SavedLogins.newSecret();
            SavedLogins.open().save("Christian", secret);

            LoginClient game = newClient();
            click(game, 180, 90);
            check(game.attempts == 0, "a click before the title screen is drawn does nothing");

            loadSprites(game);
            click(game, 180, 40);
            check(game.attempts == 0, "a click beside the buttons does nothing");
            click(game, 180, 90);
            check(game.attempts == 1 && game.lastUsername.equals("Christian") && game.lastPassword.isEmpty(),
                    "Play now logs in without a password");
            check(Arrays.equals((byte[]) field("savedLoginSecret").get(game), secret), "Play now sends the secret");

            click(game, 100, 142);
            check(game.loginScreenState == 2 && game.thisPlayerName.isEmpty() && game.anInt977 == 0,
                    "Other account asks for a username");
            game.thisPlayerName = "Other";
            game.thisPlayerPassword = "password";
            click(game, 100, 150);
            check(game.attempts == 2 && game.lastUsername.equals("Other") && game.lastPassword.equals("password"),
                    "the form logs in with the password");
            check(field("savedLoginSecret").get(game) == null, "the form does not send the secret");

            click(game, 260, 150);
            check(game.loginScreenState == 0 && game.statusLineTwo.isEmpty(), "Cancel goes back to Play now");
            check(SavedLogins.open().current() != null, "the login is still saved");

            click(game, 260, 142);
            check(SavedLogins.open().current() == null, "Log out removes the login");
            check(game.loginScreenState == 0 && game.attempts == 2, "Log out stays on the title screen");
            click(game, 180, 90);
            check(game.attempts == 2, "Play now is gone");
            click(game, 260, 120);
            check(game.loginScreenState == 2, "Existing User is back");
        }
        System.out.println("SavedLoginScreenTest passed");
    }

    /** Keeps what the title screen would log in with instead of connecting. */
    private static final class LoginClient extends client {
        int attempts;
        String lastUsername;
        String lastPassword;

        @Override
        public void login(String username, String password, boolean reconnecting) {
            attempts++;
            lastUsername = username;
            lastPassword = password;
        }
    }

    private static LoginClient newClient() throws Exception {
        LoginClient game = (LoginClient) unsafe().allocateInstance(LoginClient.class);
        field("loginPreferences").set(game, new LoginPreferences());
        field("savedLogins").set(game, SavedLogins.open());
        game.inputBuffer = new int[128];
        game.width = 765;
        game.height = 503;
        game.clientWidth = 765;
        game.clientHeight = 503;
        game.thisPlayerName = "";
        game.thisPlayerPassword = "";
        game.statusLineOne = "";
        game.statusLineTwo = "";
        return game;
    }

    private static void loadSprites(client game) throws Exception {
        game.titlebutton_1293 = (IndexedSprite) unsafe().allocateInstance(IndexedSprite.class);
        game.titlebutton_1293.width_1518 = 147;
        game.titlebutton_1293.height_1519 = 41;
        game.loginScreenFont = (JagFont) unsafe().allocateInstance(JagFont.class);
        game.loginScreenFont.anIntArray1505 = new int[256];
        Arrays.fill(game.loginScreenFont.anIntArray1505, 7);
    }

    /** Runs one tick of the login screen with a click at a point of the login box. */
    private static void click(client game, int x, int y) {
        game.anInt28 = 1;
        game.anInt29 = 202 + x;
        game.anInt30 = 171 + y;
        game.method149(-1);
        game.anInt28 = 0;
    }

    private static Field field(String name) throws Exception {
        Field field = client.class.getDeclaredField(name);
        field.setAccessible(true);
        return field;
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
