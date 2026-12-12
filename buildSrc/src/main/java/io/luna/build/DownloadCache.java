package io.luna.build;

import org.gradle.api.DefaultTask;
import org.gradle.api.GradleException;
import org.gradle.api.file.RegularFileProperty;
import org.gradle.api.provider.Property;
import org.gradle.api.tasks.Input;
import org.gradle.api.tasks.Internal;
import org.gradle.api.tasks.OutputFile;
import org.gradle.api.tasks.TaskAction;
import org.gradle.work.DisableCachingByDefault;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Locale;

/**
 * Downloads a revision 377 cache ZIP and checks its SHA-256, for builds that do not supply one with
 * {@code -PcacheZip}. A verified archive from an earlier build is reused without touching the network.
 *
 * @author cbartram
 */
@DisableCachingByDefault(because = "The archive is a verified download that stays in the build directory.")
public abstract class DownloadCache extends DefaultTask {
    public DownloadCache() {
        getOffline().convention(getProject().getGradle().getStartParameter().isOffline());
    }

    @Input
    public abstract Property<String> getUrl();

    @Input
    public abstract Property<String> getSha256();

    @Internal
    public abstract Property<Boolean> getOffline();

    @OutputFile
    public abstract RegularFileProperty getArchive();

    @TaskAction
    public void download() {
        String url = getUrl().get();
        String expected = getSha256().get().toLowerCase(Locale.ROOT);
        Path archive = getArchive().get().getAsFile().toPath();
        try {
            if (Files.isRegularFile(archive) && ReleaseCache.hash(archive).equals(expected)) {
                return;
            }
            if (getOffline().get()) {
                throw new GradleException("The game cache has not been downloaded yet and Gradle is offline. "
                        + "Run once without --offline, or pass -PcacheZip=<path>.");
            }
            Files.createDirectories(archive.getParent());
            Files.deleteIfExists(archive);
            getLogger().lifecycle("Downloading the revision 377 cache from {}", url);
            fetch(url, archive);
            String actual = ReleaseCache.hash(archive);
            if (!actual.equals(expected)) {
                Files.deleteIfExists(archive);
                throw new GradleException("The downloaded cache has SHA-256 " + actual + ", expected " + expected + ".");
            }
        } catch (IOException | IllegalArgumentException failure) {
            throw new GradleException("Could not download the game cache from " + url + " (" + failure.getMessage()
                    + "). Check your connection, or download a cache yourself and pass -PcacheZip=<path>.", failure);
        }
    }

    /**
     * Saves the response body to the archive, and removes whatever was written when the download does not complete.
     */
    private static void fetch(String url, Path archive) throws IOException {
        HttpRequest request = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofMinutes(10)).GET().build();
        boolean complete = false;
        try (HttpClient client = HttpClient.newBuilder()
                .followRedirects(HttpClient.Redirect.NORMAL)
                .connectTimeout(Duration.ofSeconds(30))
                .build()) {
            int status = client.send(request, HttpResponse.BodyHandlers.ofFile(archive)).statusCode();
            if (status != 200) {
                throw new IOException("the server answered with status " + status);
            }
            complete = true;
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IOException("the download was interrupted");
        } finally {
            if (!complete) {
                Files.deleteIfExists(archive);
            }
        }
    }
}
