package dev.goldberry.assets.download;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.util.Objects;
import java.util.concurrent.ScheduledThreadPoolExecutor;

/// Downloads HTTP response bodies with bounded retries.
///
/// Timeouts, transport failures, HTTP 408, HTTP 429 and server errors can retry
/// with a doubling wait. Other unsuccessful responses and interruption end
/// the download. [dev.goldberry.assets.prepare.AssetCache] verifies the digest
/// of the complete body before installing it.
///
/// [#standard()]'s downloader owns the HTTP client and the read timeout
/// scheduler. [#close()] releases both.
/// One built from a [Transport] owns nothing, and closing it does nothing.
public final class Downloader implements AutoCloseable {

    /// One request, and what came back.
    @FunctionalInterface
    public interface Transport {

        /// Opens a response body that the caller must close, including on an error status.
        ///
        /// @param uri the request URL
        /// @return the status and open body stream
        /// @throws IOException if the request fails
        /// @throws InterruptedException if interrupted while opening the response
        Response get(URI uri) throws IOException, InterruptedException;
    }

    /// A status code and a body stream.
    ///
    /// @param status the HTTP status
    /// @param body   the response body; closed by the downloader
    public record Response(int status, InputStream body) {

        /// Creates a response with a required body stream. Use an empty stream for a bodyless response.
        public Response {
            Objects.requireNonNull(body, "body");
        }
    }

    /// How a wait between attempts is spent — a real sleep, or nothing in a test.
    @FunctionalInterface
    public interface Sleeper {
        /// Waits before the next request attempt.
        ///
        /// @param duration the backoff delay
        /// @throws InterruptedException if interrupted while waiting
        void sleep(Duration duration) throws InterruptedException;
    }

    /// Attempts in all, including the first.
    public static final int ATTEMPTS = 4;

    /// The wait after the first failure; each one after doubles it.
    public static final Duration FIRST_WAIT = Duration.ofSeconds(2);

    private static final Duration NETWORK_TIMEOUT = Duration.ofSeconds(30);

    private final Transport transport;
    private final int attempts;
    private final Duration firstWait;
    private final Sleeper sleeper;
    private final Runnable release;

    /// Creates a downloader with caller-supplied request and wait strategies.
    ///
    /// @param transport opens each response, including retries
    /// @param attempts maximum request count, at least one
    /// @param firstWait delay before the first retry
    /// @param sleeper strategy that applies the retry delays
    public Downloader(Transport transport, int attempts, Duration firstWait, Sleeper sleeper) {
        this(transport, attempts, firstWait, sleeper, () -> {});
    }

    private Downloader(Transport transport, int attempts, Duration firstWait, Sleeper sleeper, Runnable release) {
        this.release = Objects.requireNonNull(release, "release");
        this.transport = Objects.requireNonNull(transport, "transport");
        if (attempts < 1) {
            throw new IllegalArgumentException("a download is attempted at least once, not " + attempts);
        }
        this.attempts = attempts;
        this.firstWait = Objects.requireNonNull(firstWait, "firstWait");
        this.sleeper = Objects.requireNonNull(sleeper, "sleeper");
    }

    /// The build's downloader follows redirects and makes up to [#ATTEMPTS]
    /// attempts. Response headers and each blocked body read have a timeout.
    ///
    /// @return a downloader that the caller must close
    public static Downloader standard() {
        return standard(NETWORK_TIMEOUT, NETWORK_TIMEOUT, ATTEMPTS, Thread::sleep);
    }

    @SuppressWarnings("resource")
    static Downloader standard(Duration requestTimeout, Duration bodyTimeout, int attempts, Sleeper sleeper) {
        var timers = new ScheduledThreadPoolExecutor(
                1, Thread.ofPlatform().daemon(true).name("goldberry-asset-timeout").factory());
        timers.setRemoveOnCancelPolicy(true);
        var client = HttpClient.newBuilder()
                .followRedirects(HttpClient.Redirect.NORMAL)
                .connectTimeout(requestTimeout)
                .build();
        Transport transport = uri -> {
            var response = client.send(
                    HttpRequest.newBuilder(uri).timeout(requestTimeout).GET().build(),
                    HttpResponse.BodyHandlers.ofInputStream());
            return new Response(response.statusCode(), new TimedResponseBody(response.body(), uri, bodyTimeout, timers));
        };
        return new Downloader(transport, attempts, FIRST_WAIT, sleeper, () -> {
            try {
                client.close();
            } finally {
                timers.close();
            }
        });
    }

    /// Releases the standard downloader's HTTP client and scheduler.
    @Override
    public void close() {
        release.run();
    }

    /// {@return whether the HTTP status allows a retry}
    /// @param status the returned HTTP status
    public static boolean isTransient(int status) {
        return status == 408 || status == 429 || status >= 500;
    }

    /// Writes the body at `uri` to `target`, replacing what is there.
    ///
    /// @param uri the request URL
    /// @param target the file to replace
    /// @throws IOException if the download or write fails, or the operation is interrupted
    public void copyTo(URI uri, Path target) throws IOException {
        attempt(uri, body -> {
            Files.copy(body, target, StandardCopyOption.REPLACE_EXISTING);
            return null;
        });
    }

    /// Reads a response into memory. Use [#copyTo] for archives.
    ///
    /// @param uri the request URL
    /// @return the complete body of a successful response
    /// @throws IOException if the download fails or is interrupted
    public byte[] readAll(URI uri) throws IOException {
        return attempt(uri, InputStream::readAllBytes);
    }

    @FunctionalInterface
    private interface BodyReader<T> {
        T read(InputStream body) throws IOException;
    }

    private <T> T attempt(URI uri, BodyReader<T> reader) throws IOException {
        // Never null past the first pass, since the constructor refuses fewer
        // than one attempt, and every pass that does not return or throw sets it.
        IOException last = null;
        var wait = firstWait;
        for (var attempt = 1; attempt <= attempts; attempt++) {
            if (last != null) {
                pause(uri, wait, last);
                wait = wait.multipliedBy(2);
            }
            IOException failed;
            try {
                var response = transport.get(uri);
                try (var body = response.body()) {
                    var status = response.status();
                    if (status >= 200 && status < 300) {
                        return reader.read(body);
                    }
                    failed = new IOException("HTTP " + status + " for " + uri);
                    if (!isTransient(status)) {
                        throw new PermanentFailure(failed);
                    }
                }
            } catch (PermanentFailure permanent) {
                throw permanent.getCause();
            } catch (IOException dropped) {
                if (Thread.currentThread().isInterrupted()) {
                    throw new IOException("interrupted downloading " + uri, dropped);
                }
                failed = dropped;
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                throw new IOException("interrupted downloading " + uri, interrupted);
            }
            System.err.println("download attempt " + attempt + " of " + attempts + " failed: " + failed.getMessage());
            last = failed;
        }
        var failure = Objects.requireNonNull(last, "a download is attempted at least once");
        throw new IOException(
                uri + " failed " + attempts + " times; the last failure was: " + failure.getMessage(), failure);
    }

    private void pause(URI uri, Duration wait, IOException last) throws IOException {
        try {
            sleeper.sleep(wait);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            var stopped = new IOException("interrupted waiting to retry " + uri, interrupted);
            stopped.addSuppressed(last);
            throw stopped;
        }
    }

    /// Carries a non-transient failure past the `catch` that retries dropped
    /// connections.
    private static final class PermanentFailure extends UncheckedIOException {

        PermanentFailure(IOException cause) {
            super(cause);
        }
    }
}
