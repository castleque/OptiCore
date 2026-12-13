package com.winx.tools.network.logic;

import com.winx.core.CancellationToken;

import java.io.IOException;
import java.net.ConnectException;
import java.net.InetAddress;
import java.net.URI;
import java.net.UnknownHostException;
import java.net.http.HttpClient;
import java.net.http.HttpConnectTimeoutException;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

import static com.winx.core.L.tr;

/**
 * Does a site open from here and how fast: the name lookup, then one HTTPS request for the
 * headers only. Any answer from the site counts — this checks reachability, not video speed.
 */
public final class ServiceCheck {

    public static final int TIMEOUT_SEC = 8;
    public static final long SLOW_MS = 3000;

    public record Service(String name, String url) {}

    public static final List<Service> LIST = List.of(
            new Service("Google", "https://www.google.com/"),
            new Service("YouTube", "https://www.youtube.com/"),
            new Service("Telegram", "https://web.telegram.org/"),
            new Service("WhatsApp", "https://web.whatsapp.com/"),
            new Service("Discord", "https://discord.com/"),
            new Service(tr("ВКонтакте"), "https://vk.com/"),
            new Service(tr("Яндекс"), "https://ya.ru/"),
            new Service("Steam", "https://store.steampowered.com/"),
            new Service("Epic Games", "https://store.epicgames.com/"),
            new Service("Twitch", "https://www.twitch.tv/"),
            new Service("GitHub", "https://github.com/"),
            new Service("Microsoft", "https://www.microsoft.com/"),
            new Service(tr("Википедия"), "https://ru.wikipedia.org/"),
            new Service("ChatGPT", "https://chatgpt.com/"));

    public enum State { OK, SLOW, FAIL }

    /** @param totalMs name lookup plus the answer; null when the site did not answer */
    public record Row(Service service, State state, Double dnsMs, Double totalMs, String detail) {}

    private ServiceCheck() {}

    /** "example.com" or "https://example.com/x" → a service; null when it is not a site address. */
    public static Service custom(String text) {
        if (text == null) return null;
        String s = text.strip();
        if (s.isEmpty()) return null;
        if (!s.matches("(?i)https?://.*")) s = "https://" + s;
        try {
            URI u = URI.create(s);
            String host = u.getHost();
            if (host == null || !host.contains(".") || !host.matches("[A-Za-z0-9.-]+")) return null;
            return new Service(host, u.getScheme().toLowerCase() + "://" + host + "/");
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    /** Checks four sites at a time; {@code onRow} gets each as it finishes (from a background thread). */
    public static List<Row> run(List<Service> services, CancellationToken t, Consumer<Row> onRow) throws InterruptedException {
        ExecutorService pool = Executors.newFixedThreadPool(4, r -> {
            Thread th = new Thread(r, "site-check");
            th.setDaemon(true);
            return th;
        });
        HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(TIMEOUT_SEC))
                .followRedirects(HttpClient.Redirect.NEVER).build(); // its own threads: the pool's are blocked in send()
        try {
            List<CompletableFuture<Row>> futures = new ArrayList<>();
            for (Service s : services) {
                futures.add(CompletableFuture.supplyAsync(() -> {
                    if (t.isCancelled()) return null;
                    Row r = check(client, s);
                    onRow.accept(r);
                    return r;
                }, pool));
            }
            List<Row> rows = new ArrayList<>();
            for (CompletableFuture<Row> f : futures) {
                while (!f.isDone()) {
                    t.throwIfCancelled();
                    Thread.sleep(50);
                }
                Row r = f.join();
                if (r != null) rows.add(r);
            }
            t.throwIfCancelled();
            return rows;
        } finally {
            client.shutdownNow();
            pool.shutdownNow();
        }
    }

    /**
     * Finds the address first, then asks the site for its headers only. This way DNS problems are told from
     * the rest.
     */
    static Row check(HttpClient client, Service s) {
        URI uri = URI.create(s.url());
        long start = System.nanoTime();
        double dns;
        try {
            InetAddress.getAllByName(uri.getHost());
            dns = (System.nanoTime() - start) / 1e6;
        } catch (UnknownHostException e) {
            return new Row(s, State.FAIL, null, null, tr("адрес не находится (DNS)"));
        }
        try {
            HttpRequest req = HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(TIMEOUT_SEC))
                    .method("HEAD", HttpRequest.BodyPublishers.noBody()).build();
            HttpResponse<Void> r = client.send(req, HttpResponse.BodyHandlers.discarding());
            double total = (System.nanoTime() - start) / 1e6;
            State st = total > SLOW_MS ? State.SLOW : State.OK;
            return new Row(s, st, dns, total, st == State.SLOW ? tr("открывается медленно") : tr("открывается"));
        } catch (HttpConnectTimeoutException e) {
            return new Row(s, State.FAIL, dns, null, tr("не отвечает"));
        } catch (HttpTimeoutException e) {
            return new Row(s, State.FAIL, dns, null, tr("не ответил за {0} с", TIMEOUT_SEC));
        } catch (ConnectException e) {
            return new Row(s, State.FAIL, dns, null, tr("соединение отклонено"));
        } catch (javax.net.ssl.SSLException e) {
            return new Row(s, State.FAIL, dns, null, tr("защищённое соединение обрывается"));
        } catch (IOException e) {
            return new Row(s, State.FAIL, dns, null, tr("соединение обрывается"));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return new Row(s, State.FAIL, dns, null, tr("остановлено"));
        }
    }
}
