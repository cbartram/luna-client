package luna;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.AclEntry;
import java.nio.file.attribute.AclEntryPermission;
import java.nio.file.attribute.AclEntryType;
import java.nio.file.attribute.AclFileAttributeView;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.Properties;

/**
 * Keeps this computer logged in, so that playing takes one click instead of the password.
 * <p>
 * The client makes up a secret and sends it along with the password, in the part of the login that only the server can
 * decrypt. The server remembers its hash, and from then on the secret logs in by itself. The password is never saved.
 * The file holds one login for each server address, so a server on this computer does not replace the public one.
 *
 * @author cbartram
 */
public final class SavedLogins {

    /**
     * Tells the server to accept the secret behind it from now on.
     */
    public static final int SAVE = 1;

    /**
     * Tells the server that the secret behind it takes the place of the password.
     */
    public static final int LOG_IN = 2;

    /**
     * The bit of the server's answer that says that it remembers the secret.
     */
    public static final int SAVED_FLAG = 2;

    static final int SECRET_BYTES = 32;

    private static final String COMMENT =
            " Whoever has this file can log in to these accounts, so never share it. Changing the password ends the logins.";

    /**
     * An account that this computer can log in to.
     *
     * @param username The name as the player typed it.
     * @param secret What the server accepts in place of the password.
     */
    public record Login(String username, byte[] secret) {

        /**
         * Leaves the secret out, since whoever reads it could log in with it.
         */
        @Override
        public String toString() {
            return "Login[username=" + username + "]";
        }
    }

    private final Path file;
    private final String usernameKey;
    private final String secretKey;
    private Login current;

    /**
     * @param file Where the logins are kept. It does not have to exist.
     * @param server The address of the server that the client connects to.
     */
    SavedLogins(Path file, String server) {
        this.file = file.toAbsolutePath();
        usernameKey = server.toLowerCase(Locale.ROOT) + ".username";
        secretKey = server.toLowerCase(Locale.ROOT) + ".secret";
        current = read(load());
    }

    /**
     * Opens the logins of the player who uses this computer, for the server of the client's settings.
     */
    public static SavedLogins open() {
        ClientConfiguration configuration = ClientConfiguration.get();
        return new SavedLogins(Path.of(System.getProperty("user.home"), "luna", "credentials.properties"),
                configuration.string("connectHost") + ":" + configuration.integer("connectPort", 1, 65535));
    }

    /**
     * @return A new secret that nobody else has.
     */
    public static byte[] newSecret() {
        byte[] secret = new byte[SECRET_BYTES];
        new SecureRandom().nextBytes(secret);
        return secret;
    }

    /**
     * @return The login that is saved for this server, or {@code null} if there is none.
     */
    public Login current() {
        return current;
    }

    /**
     * Saves a login that the server just accepted, in place of the one before it.
     */
    public void save(String username, byte[] secret) {
        current = new Login(username, secret.clone());
        Properties logins = load();
        logins.setProperty(usernameKey, username);
        logins.setProperty(secretKey, Base64.getUrlEncoder().withoutPadding().encodeToString(secret));
        store(logins);
    }

    /**
     * Removes the login that is saved for this server.
     */
    public void forget() {
        if (current == null) return;
        current = null;
        Properties logins = load();
        logins.remove(usernameKey);
        logins.remove(secretKey);
        store(logins);
    }

    private Login read(Properties logins) {
        String username = logins.getProperty(usernameKey);
        String secret = logins.getProperty(secretKey);
        if (username == null || username.isEmpty() || secret == null || !LoginPreferences.validUsername(username))
            return null;
        try {
            byte[] bytes = Base64.getUrlDecoder().decode(secret);
            return bytes.length == SECRET_BYTES ? new Login(username, bytes) : null;
        } catch (IllegalArgumentException exception) {
            return null;
        }
    }

    /**
     * Reads the file. Without a readable one nothing is saved, and the player enters the password again.
     */
    private Properties load() {
        Properties logins = new Properties();
        if (Files.notExists(file)) return logins;
        try (InputStream input = Files.newInputStream(file)) {
            logins.load(input);
        } catch (IOException | IllegalArgumentException exception) {
            System.err.println("Unable to read the saved logins.");
            logins.clear();
        }
        return logins;
    }

    private void store(Properties logins) {
        Path temporary = null;
        try {
            if (logins.isEmpty()) {
                Files.deleteIfExists(file);
                return;
            }
            ByteArrayOutputStream contents = new ByteArrayOutputStream();
            logins.store(contents, COMMENT);
            Files.createDirectories(file.getParent());
            temporary = Files.createTempFile(file.getParent(), ".credentials-", ".properties");
            restrictToOwner(temporary);
            Files.write(temporary, contents.toByteArray());
            try (FileChannel channel = FileChannel.open(temporary, StandardOpenOption.WRITE)) {
                channel.force(true);
            }
            Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException | SecurityException exception) {
            System.err.println("Unable to save the login.");
            delete(temporary);
        }
    }

    /**
     * Keeps other users of this computer out of a file. A temporary file already belongs to its owner alone on systems
     * with POSIX permissions, while on Windows it takes the permissions of its folder.
     */
    private static void restrictToOwner(Path file) throws IOException {
        AclFileAttributeView view = Files.getFileAttributeView(file, AclFileAttributeView.class);
        if (view == null) return;
        view.setAcl(List.of(AclEntry.newBuilder().setType(AclEntryType.ALLOW).setPrincipal(view.getOwner())
                .setPermissions(Arrays.stream(AclEntryPermission.values()).toArray(AclEntryPermission[]::new)).build()));
    }

    private static void delete(Path temporary) {
        if (temporary == null) return;
        try {
            Files.deleteIfExists(temporary);
        } catch (IOException exception) {
            System.err.println("Unable to delete " + temporary.getFileName() + ".");
        }
    }
}
