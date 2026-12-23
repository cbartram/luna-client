package luna;

import javax.sound.midi.MidiSystem;
import javax.sound.midi.Soundbank;
import java.io.IOException;
import java.io.InputStream;

/**
 * Verifies packaged startup resources without a working-directory resource tree or audio device.
 *
 * @author lare96
 */
public final class ClientResourcesTest {

    public static void main(String[] args) throws Exception {
        try (ClientConfigurationFixture fixture = ClientConfigurationFixture.install()) {
            ClientConfiguration configuration = ClientConfiguration.load(fixture.path());
            check(configuration.rsaModulus().intValueExact() == 3233
                            && configuration.rsaExponent().intValueExact() == 17,
                    "the public login key comes from the selected root configuration");
        }
        check(ClientResourcesTest.class.getClassLoader().getResource("rsa/rsapub.toml") == null,
                "the public key is no longer supplied by an invisible packaged TOML fallback");
        try (InputStream stream = ClientResources.openBundled("data/soundbank.sf2")) {
            Soundbank soundbank = MidiSystem.getSoundbank(stream);
            check(soundbank != null && soundbank.getInstruments().length > 0,
                    "the bundled soundbank parses without external files or audio devices");
        }
        try {
            ClientResources.open("missing-luna-resource.bin");
            throw new AssertionError("missing required resources must fail explicitly");
        } catch (IOException exception) {
            check(exception.getMessage().contains("missing-luna-resource.bin"),
                    "resource failure identifies the missing packaged asset");
        }
        System.out.println("ClientResourcesTest passed");
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
