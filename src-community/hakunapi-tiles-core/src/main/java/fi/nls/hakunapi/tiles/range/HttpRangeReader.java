package fi.nls.hakunapi.tiles.range;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpResponse.BodySubscriber;
import java.net.http.HttpTimeoutException;
import java.nio.ByteBuffer;
import java.time.Duration;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Flow;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicReference;

/** A range is read in 30 seconds or it is a failure, and no more than the range is taken into memory. */
public class HttpRangeReader implements RangeReader {

    private static final Duration TIMEOUT = Duration.ofSeconds(30);

    private final HttpClient http = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(10))
            .followRedirects(HttpClient.Redirect.NORMAL)
            .build();

    private final URI uri;
    private final Duration timeout;

    public HttpRangeReader(URI uri) {
        this(uri, TIMEOUT);
    }

    protected HttpRangeReader(URI uri, Duration timeout) {
        this.uri = uri;
        this.timeout = timeout;
    }

    @Override
    public byte[] readRange(long offset, int length) throws IOException, InterruptedException {
        long end = offset + length - 1;
        HttpRequest req = HttpRequest.newBuilder(uri)
                .header("Range", "bytes=" + offset + "-" + end)
                .GET()
                .build();
        byte[] body = send(req, length);
        if (body.length != length) {
            throw new IOException("Short range read: wanted " + length + " got " + body.length);
        }
        return body;
    }

    /** The timeout of HttpRequest ends at the headers, this one is of the body too. */
    private byte[] send(HttpRequest req, int length) throws IOException, InterruptedException {
        // Over HTTP/2 a cancelled response fails with an exception of its own, which does not tell why
        AtomicReference<IOException> refused = new AtomicReference<>();
        CompletableFuture<HttpResponse<byte[]>> response = http.sendAsync(req, info -> {
            refused.set(refuse(info.statusCode()));
            return new RangeSubscriber(length, refused);
        });
        byte[] body = null;
        try {
            body = response.get(timeout.toMillis(), TimeUnit.MILLISECONDS).body();
        } catch (TimeoutException e) {
            throw new HttpTimeoutException("Range request timed out: " + uri);
        } catch (ExecutionException e) {
            if (refused.get() == null) {
                throw e.getCause() instanceof IOException io ? io : new IOException(e.getCause());
            }
        } finally {
            response.cancel(true); // does nothing to a response that is whole
        }
        if (refused.get() != null) {
            throw refused.get();
        }
        return body;
    }

    /** Null when the answer is a range */
    private IOException refuse(int status) {
        return switch (status) {
        case 206 -> null;
        case 200 -> new IOException("Server does not support range requests: " + uri);
        default -> new IOException("Range request failed: HTTP " + status + " for " + uri);
        };
    }

    @Override
    public void close() {
        http.close();
    }

    /** Gathers at most {@code length} bytes. A longer body is refused, and one already refused is not read at all. */
    private static class RangeSubscriber implements BodySubscriber<byte[]> {

        private final CompletableFuture<byte[]> body = new CompletableFuture<>();
        private final int length;
        private final AtomicReference<IOException> refused;
        private ByteBuffer buf;
        private Flow.Subscription subscription;

        private RangeSubscriber(int length, AtomicReference<IOException> refused) {
            this.length = length;
            this.refused = refused;
        }

        @Override
        public CompletionStage<byte[]> getBody() {
            return body;
        }

        @Override
        public void onSubscribe(Flow.Subscription subscription) {
            this.subscription = subscription;
            if (refused.get() != null) {
                subscription.cancel();
                body.complete(new byte[0]);
                return;
            }
            buf = ByteBuffer.allocate(length);
            subscription.request(Long.MAX_VALUE);
        }

        @Override
        public void onNext(List<ByteBuffer> item) {
            for (ByteBuffer b : item) {
                if (b.remaining() > buf.remaining()) {
                    refused.set(new IOException("Range read past its end: wanted " + length));
                    subscription.cancel();
                    body.complete(new byte[0]);
                    return;
                }
                buf.put(b);
            }
        }

        @Override
        public void onError(Throwable t) {
            body.completeExceptionally(t);
        }

        @Override
        public void onComplete() {
            if (body.isDone()) {
                return; // not read, or too long
            }
            body.complete(buf.hasRemaining() ? Arrays.copyOf(buf.array(), buf.position()) : buf.array());
        }
    }

}
