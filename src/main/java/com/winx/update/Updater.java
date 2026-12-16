package com.winx.update;

import com.winx.core.AppLog;
import com.winx.core.L;
import com.winx.ui.News;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalTime;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

import static com.winx.core.L.tr;

/**
 * Asks GitHub for the newest version and remembers the answer. Nothing about the user or the
 * computer is sent: it is the same request a browser makes when the Releases page is opened.
 */
public final class Updater implements AutoCloseable {

    public enum State { UNKNOWN, CHECKING, LATEST, AVAILABLE, FAILED }

    private static final long CHECK_EVERY_MS = TimeUnit.HOURS.toMillis(6);

    private final String api;
    private final String raw;
    private final String downloads;
    private final String current;
    private final ScheduledExecutorService worker = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "update-check");
        t.setDaemon(true);
        return t;
    });
    private final List<Runnable> listeners = new CopyOnWriteArrayList<>();

    private volatile BooleanSupplier tests = () -> false;
    private volatile State state = State.UNKNOWN;
    private volatile Release release;
    private volatile List<News.Entry> news = List.of();
    private volatile String problem;
    private volatile LocalTime checkedAt;
    private volatile long lastAnswer;

    public Updater() {
        this("https://api.github.com/repos/castleque/OptiCore", "https://raw.githubusercontent.com/castleque/OptiCore",
                "https://github.com/castleque/OptiCore/releases/download/", News.version());
    }

    /** For tests: other addresses. */
    Updater(String api, String raw, String downloads, String current) {
        this.api = api;
        this.raw = raw;
        this.downloads = downloads;
        this.current = current;
    }

    /** Versions that are still being tried out are offered too while {@code wanted}. */
    public void testVersions(BooleanSupplier wanted) {
        tests = wanted;
    }

    /** Checks soon after the start and then every few hours while {@code allowed}. */
    public void begin(BooleanSupplier allowed) {
        worker.scheduleWithFixedDelay(() -> {
            boolean time = lastAnswer == 0 || System.currentTimeMillis() - lastAnswer > CHECK_EVERY_MS;
            if (time && allowed.getAsBoolean()) ask();
        }, 5, 30 * 60, TimeUnit.SECONDS);
    }

    /** Checks now; after a check that is already running, because the settings may have changed since it began. */
    public void check() {
        worker.execute(this::ask);
    }

    /** The first version that can update itself: an older one would leave nothing to come back with. */
    public static final String FIRST_SELF_UPDATING = "12.0";

    /**
     * The versions one can go to from here, newest first, test versions only while they are wanted.
     * Runs off the window and fails like a check does.
     */
    public java.util.concurrent.CompletableFuture<List<Release>> versions() {
        return java.util.concurrent.CompletableFuture.supplyAsync(() -> {
            try (HttpClient client = client()) {
                return choosable(Release.all(get(client, api + "/releases?per_page=40"), downloads), tests.getAsBoolean());
            } catch (Busy e) {
                throw new ListProblem(tr("GitHub просит подождать: сегодня было слишком много запросов. Попробуйте через час."), e);
            } catch (IOException | IllegalArgumentException e) {
                AppLog.warn("List of versions: " + e);
                throw new ListProblem(tr("Не удалось получить список версий с GitHub. Проверьте интернет и попробуйте ещё раз."), e);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new ListProblem(tr("Не удалось получить список версий с GitHub. Проверьте интернет и попробуйте ещё раз."), e);
            }
        }, worker);
    }

    /** Why the list of versions could not be had, in plain words. */
    public static final class ListProblem extends RuntimeException {
        ListProblem(String text, Throwable cause) {
            super(text, cause);
        }
    }

    static List<Release> choosable(List<Release> all, boolean tests) {
        return all.stream().filter(r -> !Release.newer(FIRST_SELF_UPDATING, r.version()) && (tests || !r.test())).toList();
    }

    /** The installed version. */
    public String current() {
        return current;
    }

    public void onChange(Runnable listener) {
        listeners.add(listener);
    }

    public State state()           { return state; }
    /** The newer version; null when there is none. */
    public Release release()       { return release; }
    /** What changed since the installed version, newest first. */
    public List<News.Entry> news() { return news; }
    public String problem()        { return problem; }
    public LocalTime checkedAt()   { return checkedAt; }

    @Override
    public void close() {
        worker.shutdownNow();
    }

    void ask() {
        set(State.CHECKING);
        try (HttpClient client = client()) {
            Release found = tests.getAsBoolean() ? Release.newest(get(client, api + "/releases?per_page=10"), downloads)
                    : Release.parse(get(client, api + "/releases/latest"), downloads);
            boolean newer = Release.newer(found.version(), current);
            List<News.Entry> changes = newer ? changes(client, found.version()) : List.of();
            if (!changes.isEmpty()) { // empty when the news could not be read: then the version is offered as it is
                changes = News.here(changes);
                if (changes.isEmpty()) {
                    AppLog.info("Version " + found.version() + " changes nothing on this system");
                    newer = false;
                }
            }
            news = changes;
            release = newer ? found : null;
            lastAnswer = System.currentTimeMillis();
            checkedAt = LocalTime.now();
            set(newer ? State.AVAILABLE : State.LATEST);
        } catch (Busy e) {
            fail(tr("GitHub просит подождать: сегодня было слишком много запросов. Попробуйте через час."), e);
        } catch (IOException e) {
            fail(tr("Не удалось связаться с GitHub. Проверьте интернет и попробуйте ещё раз."), e);
        } catch (IllegalArgumentException e) {
            fail(tr("GitHub ответил не так, как ожидалось. Попробуйте позже."), e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private void fail(String text, Exception e) {
        AppLog.warn("Update check: " + e);
        problem = text;
        set(State.FAILED);
    }

    private void set(State s) {
        state = s;
        listeners.forEach(Runnable::run);
    }

    /** The news of the versions between the installed one and the new one; they are only for reading, so no error. */
    private List<News.Entry> changes(HttpClient client, String version) throws InterruptedException {
        String base = raw + "/v" + version + "/src/main/resources/com/winx/";
        try {
            String file = L.RU.equals(L.language()) ? "news.txt" : "lang/news-" + L.language() + ".txt";
            return News.parse(get(client, base + file).lines().toList()).stream()
                    .filter(e -> e.version().matches("\\d+(\\.\\d+)+") && Release.newer(e.version(), current)).toList();
        } catch (IOException e) {
            AppLog.warn("News of the new version: " + e);
            return List.of();
        }
    }

    static HttpClient client() {
        return HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(15)).followRedirects(HttpClient.Redirect.NORMAL).build();
    }

    private static final class Busy extends IOException {
        Busy(int code) {
            super("HTTP " + code);
        }
    }

    private static String get(HttpClient client, String url) throws IOException, InterruptedException {
        HttpRequest q = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(30)).header("User-Agent", "OptiCore").build();
        HttpResponse<byte[]> a = client.send(q, HttpResponse.BodyHandlers.ofByteArray());
        if (a.statusCode() == 403 || a.statusCode() == 429) throw new Busy(a.statusCode());
        if (a.statusCode() != 200) throw new IOException("HTTP " + a.statusCode());
        return new String(a.body(), StandardCharsets.UTF_8);
    }
}
