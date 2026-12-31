package luna;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.AclFileAttributeView;
import java.nio.file.attribute.PosixFileAttributeView;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.Arrays;
import java.util.Comparator;
import java.util.stream.Stream;

/**
 * Checks what the file of saved logins holds, for whom, and that a damaged one only costs a login with the password.
 *
 * @author cbartram
 */
public final class SavedLoginsTest {

    private static final String SERVER = "Play.Example.com:43594";

    public static void main(String[] args) throws Exception {
        try (ClientConfigurationFixture configuration = ClientConfigurationFixture.install()) {
            Path folder = Files.createTempDirectory("luna-saved-logins-test-");
            try {
                opensNextToTheOtherFilesOfThePlayer();
                savesAndForgets(folder.resolve("home"));
                keepsServersApart(folder.resolve("servers"));
                belongsToItsOwner(folder.resolve("owner"));
                ignoresDamage(folder.resolve("damage"));
                secretsDiffer();
            } finally {
                try (Stream<Path> paths = Files.walk(folder)) {
                    for (Path path : paths.sorted(Comparator.reverseOrder()).toArray(Path[]::new)) Files.delete(path);
                }
            }
        }
        System.out.println("SavedLoginsTest passed");
    }

    private static void opensNextToTheOtherFilesOfThePlayer() {
        SavedLogins logins = SavedLogins.open();
        check(logins.current() == null, "a new home has no login");
        logins.save("Christian", SavedLogins.newSecret());
        Path file = Path.of(System.getProperty("user.home"), "luna", "credentials.properties");
        check(Files.isRegularFile(file), "the file is " + file);
        check(SavedLogins.open().current().username().equals("Christian"), "the next start finds the login");
        logins.forget();
    }

    private static void savesAndForgets(Path folder) throws Exception {
        Path file = folder.resolve("credentials.properties");
        SavedLogins logins = new SavedLogins(file, SERVER);
        logins.forget();
        check(Files.notExists(file), "forgetting nothing writes nothing");

        byte[] secret = SavedLogins.newSecret();
        logins.save("Chris £1", secret);
        SavedLogins.Login saved = new SavedLogins(file, SERVER.toLowerCase()).current();
        check(saved.username().equals("Chris £1"), "the name survives");
        check(Arrays.equals(saved.secret(), secret), "the secret survives");
        check(saved.toString().equals("Login[username=Chris £1]"), "the secret stays out of logs");

        logins.save("Other", SavedLogins.newSecret());
        check(new SavedLogins(file, SERVER).current().username().equals("Other"), "a new login replaces the old one");
        try (Stream<Path> files = Files.list(folder)) {
            check(files.count() == 1, "no temporary file stays");
        }

        logins.forget();
        check(logins.current() == null, "the login is forgotten");
        check(Files.notExists(file), "the last login takes the file with it");
    }

    private static void keepsServersApart(Path folder) {
        Path file = folder.resolve("credentials.properties");
        SavedLogins home = new SavedLogins(file, "127.0.0.1:43594");
        SavedLogins away = new SavedLogins(file, SERVER);
        home.save("Tester", SavedLogins.newSecret());
        away.save("Christian", SavedLogins.newSecret());
        check(new SavedLogins(file, "127.0.0.1:43594").current().username().equals("Tester"), "each server has its own");
        check(new SavedLogins(file, "127.0.0.1:43595").current() == null, "another port is another server");

        home.forget();
        check(new SavedLogins(file, "127.0.0.1:43594").current() == null, "one login is forgotten");
        check(new SavedLogins(file, SERVER).current().username().equals("Christian"), "the other one stays");
    }

    private static void belongsToItsOwner(Path folder) throws Exception {
        Path file = folder.resolve("credentials.properties");
        new SavedLogins(file, SERVER).save("Christian", SavedLogins.newSecret());
        PosixFileAttributeView posix = Files.getFileAttributeView(file, PosixFileAttributeView.class);
        if (posix != null) {
            String permissions = PosixFilePermissions.toString(posix.readAttributes().permissions());
            check(permissions.equals("rw-------"), "only the owner may read the file, not " + permissions);
        }
        AclFileAttributeView acl = Files.getFileAttributeView(file, AclFileAttributeView.class);
        if (acl != null && posix == null) {
            check(acl.getAcl().size() == 1, "one user may read the file, not " + acl.getAcl());
            check(acl.getAcl().get(0).principal().equals(acl.getOwner()), "that user is the owner");
        }
    }

    private static void ignoresDamage(Path folder) throws Exception {
        Path file = folder.resolve("credentials.properties");
        Files.createDirectories(folder);
        String name = "server.username=Christian\n";
        for (String damage : new String[]{"", "\0\0\0\0", "\\u12", name, "server.secret=abc", name + "server.secret=abc",
                name + "server.secret=???", "server.username=a name that is too long\nserver.secret=" + "A".repeat(43)}) {
            Files.write(file, damage.getBytes(StandardCharsets.ISO_8859_1));
            check(new SavedLogins(file, "server").current() == null, "nothing is saved in: " + damage);
        }
        Files.write(file, (name + "server.secret=" + "A".repeat(43)).getBytes(StandardCharsets.ISO_8859_1));
        check(new SavedLogins(file, "server").current() != null, "a whole login is read");

        Files.write(file, "\\u12".getBytes(StandardCharsets.ISO_8859_1));
        SavedLogins logins = new SavedLogins(file, "server");
        logins.save("Christian", SavedLogins.newSecret());
        check(new SavedLogins(file, "server").current() != null, "saving repairs the file");
    }

    private static void secretsDiffer() {
        byte[] secret = SavedLogins.newSecret();
        check(secret.length == 32, "a secret has 256 bits");
        check(!Arrays.equals(secret, SavedLogins.newSecret()), "every secret is new");
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
