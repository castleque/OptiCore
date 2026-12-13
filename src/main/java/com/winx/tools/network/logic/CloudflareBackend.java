package com.winx.tools.network.logic;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.function.BooleanSupplier;
import java.util.function.LongConsumer;

import static com.winx.core.L.tr;

/**
 * Cloudflare Speed Test endpoints (SRS 6.3): {@code __down?bytes=N} and {@code POST __up}.
 * HTTP/1.1, one connection per instance. Nothing about the user is sent.
 */
public final class CloudflareBackend implements SpeedTestBackend {

    public static final String DEFAULT_SERVER = "https://speed.cloudflare.com";
    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(5);
    private static final Duration PING_TIMEOUT = Duration.ofSeconds(2);
    /** A transfer piece is sized to about 1 s; this leaves room for slow lines. */
    private static final Duration TRANSFER_TIMEOUT = Duration.ofSeconds(15);
    private static final int BUFFER = 64 * 1024;

    private final String server;
    private final HttpClient client;

    public CloudflareBackend(String server) {
        this.server = server.replaceAll("/+$", "");
        this.client = HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(CONNECT_TIMEOUT)
                .followRedirects(HttpClient.Redirect.NEVER)
                .build();
    }

    @Override
    public long ping() throws IOException, InterruptedException {
        HttpRequest req = HttpRequest.newBuilder(URI.create(server + "/__down?bytes=0"))
                .timeout(PING_TIMEOUT).header("Cache-Control", "no-store").GET().build();
        long start = System.nanoTime();
        HttpResponse<Void> r = client.send(req, HttpResponse.BodyHandlers.discarding());
        long took = System.nanoTime() - start;
        check(r.statusCode());
        return took;
    }

    /** Downloads the data without keeping it: only the number of bytes matters. Returns how many came. */
    @Override
    public long download(long bytes, LongConsumer received, BooleanSupplier stop) throws IOException, InterruptedException {
        HttpRequest req = HttpRequest.newBuilder(URI.create(server + "/__down?bytes=" + bytes))
                .timeout(TRANSFER_TIMEOUT).header("Cache-Control", "no-store").GET().build();
        HttpResponse<InputStream> r = client.send(req, HttpResponse.BodyHandlers.ofInputStream());
        long total = 0;
        try (InputStream in = r.body()) {
            check(r.statusCode());
            byte[] buf = new byte[BUFFER];
            int n;
            while (!stop.getAsBoolean() && (n = in.read(buf)) >= 0) {
                total += n;
                received.accept(n);
            }
        }
        return total;
    }

    @Override
    public long upload(long bytes, LongConsumer sent, BooleanSupplier stop) throws IOException, InterruptedException {
        long[] total = {0};
        // chunked body of zeros; ends early (EOF) when stopped
        HttpRequest req = HttpRequest.newBuilder(URI.create(server + "/__up"))
                .timeout(TRANSFER_TIMEOUT)
                .header("Content-Type", "application/octet-stream")
                .POST(HttpRequest.BodyPublishers.ofInputStream(() -> new InputStream() {
                    @Override
                    public int read() {
                        byte[] one = new byte[1];
                        return read(one, 0, 1) < 0 ? -1 : 0;
                    }

                    @Override
                    public int read(byte[] b, int off, int len) {
                        if (total[0] >= bytes || stop.getAsBoolean()) return -1;
                        int n = (int) Math.min(len, bytes - total[0]);
                        java.util.Arrays.fill(b, off, off + n, (byte) 0);
                        total[0] += n;
                        sent.accept(n);
                        return n;
                    }
                }))
                .build();
        HttpResponse<Void> r = client.send(req, HttpResponse.BodyHandlers.discarding());
        check(r.statusCode());
        return total[0];
    }

    /**
     * A small request that does not wait for the others, as in a game. Returns the time of the answer in
     * nanoseconds.
     */
    @Override
    public java.util.concurrent.CompletableFuture<Long> probe(int bytes, long timeoutMs) {
        HttpRequest req = HttpRequest.newBuilder(URI.create(server + "/__down?bytes=" + bytes))
                .timeout(Duration.ofMillis(timeoutMs)).header("Cache-Control", "no-store").GET().build();
        long start = System.nanoTime();
        return client.sendAsync(req, HttpResponse.BodyHandlers.discarding()).thenApply(r -> {
            if (r.statusCode() / 100 != 2) throw new java.util.concurrent.CompletionException(
                    new IOException(tr("Сервер теста ответил кодом {0}", r.statusCode())));
            return System.nanoTime() - start;
        });
    }

    @Override
    public SpeedTestBackend copy() {
        return new CloudflareBackend(server);
    }

    @Override
    public void close() {
        client.shutdownNow();
    }

    private static void check(int status) throws IOException {
        if (status / 100 != 2) throw new IOException(tr("Сервер теста ответил кодом {0}", status));
    }
}
