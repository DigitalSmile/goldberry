package dev.goldberry.gradle.application.download;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse.BodySubscriber;
import java.net.http.HttpResponse.BodySubscribers;
import java.net.http.HttpTimeoutException;
import java.nio.ByteBuffer;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Flow;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/// Streams a GitHub artifact into a staging file with a size limit and a deadline.
public final class GithubDownload {
    private static final Duration DOWNLOAD_TIMEOUT = Duration.ofMinutes(5);
    private static final long SAMPLE_NANOS = TimeUnit.MILLISECONDS.toNanos(500);

    private GithubDownload() {}

    /// Receives cumulative byte counts on the calling thread. A missing length is reported as `-1`.
    @FunctionalInterface
    public interface Progress {
        void transfer(long completed, long total) throws IOException;
    }

    /// Fetches a public or signed URL into a caller-created staging file without adding credentials.
    /// The caller supplies a safe display name for errors and discards the file on failure.
    public static void download(HttpClient client, URI uri, String name, Path destination, long limit)
            throws IOException, InterruptedException {
        download(client, uri, name, destination, limit, (completed, total) -> {});
    }

    /// Samples a running download and reports its final size before returning.
    public static void download(HttpClient client, URI uri, String name, Path destination, long limit, Progress progress)
            throws IOException, InterruptedException {
        download(client, uri, name, destination, limit, progress, DOWNLOAD_TIMEOUT);
    }

    /// Allows large toolchain downloads a longer deadline while retaining cancellation and byte limits.
    public static void download(HttpClient client, URI uri, String name, Path destination, long limit, Progress progress,
            Duration timeout) throws IOException, InterruptedException {
        HttpRequest fileRequest;
        try {
            fileRequest = HttpRequest.newBuilder(uri).timeout(timeout).GET().build();
        } catch (IllegalArgumentException invalid) {
            throw new IOException("Invalid download location for GitHub artifact " + name + ".");
        }
        var download = new LimitedDownload(destination, limit);
        var pending = client.sendAsync(fileRequest, info -> {
            if (info.statusCode() != 200) {
                return BodySubscribers.replacing(null);
            }
            download.total = info.headers().firstValueAsLong("Content-Length").orElse(-1);
            if (download.total > limit) {
                throw new UncheckedIOException(new DownloadLimitExceeded());
            }
            return download;
        });
        // Keep logging on the task thread so cancellation cannot leave callbacks writing to a closed step.
        var deadline = System.nanoTime() + timeout.toNanos();
        try {
            long remaining;
            while ((remaining = deadline - System.nanoTime()) > 0) {
                try {
                    var status = pending.get(Math.min(remaining, SAMPLE_NANOS), TimeUnit.NANOSECONDS).statusCode();
                    if (status != 200) {
                        throw new IOException("GitHub artifact " + name + " download returned HTTP " + status + ".");
                    }
                    download.report(progress, true);
                    return;
                } catch (TimeoutException waiting) {
                    download.report(progress, false);
                }
            }
            throw new IOException("Timed out downloading GitHub artifact " + name + ".");
        } catch (ExecutionException failure) {
            throw downloadFailure(name, failure, limit);
        } finally {
            if (!pending.isDone()) {
                pending.cancel(true);
            }
        }
    }

    private static IOException downloadFailure(String name, ExecutionException failure, long limit) {
        for (var cause = failure.getCause(); cause != null; cause = cause.getCause()) {
            if (cause instanceof DownloadLimitExceeded) {
                return new IOException("GitHub artifact " + name
                        + " exceeds the " + limit + " byte download limit.");
            }
            if (cause instanceof HttpTimeoutException) {
                return new IOException("Timed out downloading GitHub artifact " + name + ".");
            }
        }
        return new IOException("Could not download GitHub artifact " + name + ".");
    }

    private static final class DownloadLimitExceeded extends IOException {}

    private static final class LimitedDownload implements BodySubscriber<Path> {
        private final BodySubscriber<Path> file;
        private final long limit;
        private Flow.Subscription subscription;
        private volatile long bytes;
        private long total;
        private long reported = -1;

        private LimitedDownload(Path destination, long limit) {
            this.limit = limit;
            // A late subscription must never recreate a staging file deleted after cancellation.
            file = BodySubscribers.ofFile(destination, StandardOpenOption.WRITE, StandardOpenOption.TRUNCATE_EXISTING);
        }

        private void report(Progress progress, boolean finished) throws IOException {
            var received = bytes;
            if (received > reported && (finished || received > 0)) {
                progress.transfer(received, total);
                reported = received;
            }
        }

        @Override
        public CompletionStage<Path> getBody() {
            return file.getBody();
        }

        @Override
        public void onSubscribe(Flow.Subscription subscription) {
            this.subscription = subscription;
            file.onSubscribe(subscription);
        }

        @Override
        public void onNext(List<ByteBuffer> buffers) {
            var received = bytes + buffers.stream().mapToLong(ByteBuffer::remaining).sum();
            if (received > limit) {
                subscription.cancel();
                file.onError(new DownloadLimitExceeded());
                return;
            }
            file.onNext(buffers);
            bytes = received;
        }

        @Override
        public void onError(Throwable failure) {
            file.onError(failure);
        }

        @Override
        public void onComplete() {
            file.onComplete();
        }
    }
}
