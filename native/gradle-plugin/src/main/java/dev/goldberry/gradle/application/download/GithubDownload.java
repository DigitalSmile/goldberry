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

    private GithubDownload() {}

    /// Fetches a public or signed URL into a caller-created staging file without adding credentials.
    /// The caller supplies a safe display name for errors and discards the file on failure.
    public static void download(HttpClient client, URI uri, String name, Path destination, long limit)
            throws IOException, InterruptedException {
        HttpRequest fileRequest;
        try {
            fileRequest = HttpRequest.newBuilder(uri).timeout(DOWNLOAD_TIMEOUT).GET().build();
        } catch (IllegalArgumentException invalid) {
            throw new IOException("Invalid download location for GitHub artifact " + name + ".");
        }
        var pending = client.sendAsync(fileRequest, info -> {
            if (info.statusCode() != 200) {
                return BodySubscribers.replacing(null);
            }
            if (info.headers().firstValueAsLong("Content-Length").orElse(0) > limit) {
                throw new UncheckedIOException(new DownloadLimitExceeded());
            }
            return new LimitedDownload(destination, limit);
        });
        int status;
        try {
            status = pending.get(DOWNLOAD_TIMEOUT.toMillis(), TimeUnit.MILLISECONDS).statusCode();
        } catch (TimeoutException timedOut) {
            pending.cancel(true);
            throw new IOException("Timed out downloading GitHub artifact " + name + ".");
        } catch (InterruptedException interrupted) {
            pending.cancel(true);
            throw interrupted;
        } catch (ExecutionException failure) {
            throw downloadFailure(name, failure, limit);
        }
        if (status != 200) {
            throw new IOException("GitHub artifact " + name + " download returned HTTP " + status + ".");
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
        private long bytes;

        private LimitedDownload(Path destination, long limit) {
            this.limit = limit;
            // A late subscription must never recreate a staging file deleted after cancellation.
            file = BodySubscribers.ofFile(destination, StandardOpenOption.WRITE, StandardOpenOption.TRUNCATE_EXISTING);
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
            bytes += buffers.stream().mapToLong(ByteBuffer::remaining).sum();
            if (bytes > limit) {
                subscription.cancel();
                file.onError(new DownloadLimitExceeded());
                return;
            }
            file.onNext(buffers);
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
