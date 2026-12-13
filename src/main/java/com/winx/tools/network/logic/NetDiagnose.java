package com.winx.tools.network.logic;

import com.winx.core.CancellationToken;

import java.io.IOException;
import java.net.InetAddress;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import static com.winx.core.L.tr;

/** The "where is the problem" check: Wi-Fi, router, internet and DNS one after another, about 5 seconds. */
public final class NetDiagnose {

    public static final int PINGS = 12;

    /**
     * @param router    null when there is no gateway
     * @param dnsServer the server Windows asks; dnsMs null when it did not answer
     */
    public record Check(WifiInfo wifi, String gateway, LatencyTest.Result router, LatencyTest.Result net, String dnsServer,
                        Double dnsMs, ServerPlace place, Diagnosis.Verdict verdict) {

        public LocalLink local() {
            return LocalLink.of(wifi, gateway, router);
        }
    }

    public interface Listener {
        void step(String text);
    }

    private NetDiagnose() {}

    /** Measures Wi-Fi, the router and the internet, partly at the same time, and gathers it all for the verdict. */
    public static Check run(String server, CancellationToken t, Listener l) throws InterruptedException {
        CompletableFuture<ServerPlace> place = CompletableFuture.supplyAsync(() -> ServerPlace.fetch(server, Duration.ofSeconds(8)));
        l.step("Wi-Fi");
        WifiInfo wifi = WifiInfo.read();
        t.throwIfCancelled();
        String gw = LocalNet.gateway();
        l.step(tr("роутер и интернет"));
        CompletableFuture<LatencyTest.Result> router = CompletableFuture.supplyAsync(() -> {
            try {
                return LocalNet.pingRouter(gw, PINGS, 150, t);
            } catch (InterruptedException e) {
                return null;
            }
        });
        LatencyTest.Result net;
        try (CloudflareBackend b = new CloudflareBackend(server)) {
            net = LatencyTest.run(b, PINGS, t, ms -> {});
        }
        LatencyTest.Result r;
        try {
            r = router.get(10, TimeUnit.SECONDS);
        } catch (Exception e) {
            if (e instanceof InterruptedException ie) throw ie;
            r = null;
        }
        t.throwIfCancelled();
        l.step("DNS");
        List<String> dns = LocalNet.dnsServers();
        String dnsServer = dns.isEmpty() ? null : dns.get(0);
        Double dnsMs = dnsServer == null ? null : askDns(dnsServer);
        ServerPlace p;
        try {
            p = place.completeOnTimeout(null, 3, TimeUnit.SECONDS).get();
        } catch (Exception e) {
            p = null;
        }
        Diagnosis.Verdict v = Diagnosis.judge(LocalLink.of(wifi, gw, r), net.medianMs(), net.jitterMs(), net.lossPct(), p);
        if (dnsServer != null && dnsMs == null && net.medianMs() != null) {
            v = withExtra(v, tr("DNS-сервер {0} не отвечает — сайты могут не открываться, хотя интернет есть.", dnsServer),
                    tr("Поставьте другой DNS на вкладке «DNS» (например, Cloudflare или Google)."));
        } else if (dnsMs != null && dnsMs > 300) {
            v = withExtra(v, tr("DNS-сервер отвечает медленно ({0} ms) — сайты долго начинают открываться.", Math.round(dnsMs)),
                    tr("Проверьте на вкладке «DNS», какой сервер быстрее."));
        }
        return new Check(wifi, gw, r, net, dnsServer, dnsMs, p, v);
    }

    /** Median of three questions; null when none was answered. */
    static Double askDns(String server) {
        List<Double> got = new ArrayList<>();
        for (String name : List.of("cloudflare.com", "google.com", "microsoft.com")) {
            try {
                got.add(DnsQuery.ask(InetAddress.getByName(server), name, 2000));
            } catch (IOException ignored) {
                // counted as no answer
            }
        }
        return got.isEmpty() ? null : LatencyTest.median(got);
    }

    private static Diagnosis.Verdict withExtra(Diagnosis.Verdict v, String note, String advice) {
        List<String> notes = new ArrayList<>(v.notes());
        notes.add(note);
        List<String> adv = new ArrayList<>(v.advice());
        adv.add(0, advice);
        return new Diagnosis.Verdict(v.where(), v.facts(), notes, adv);
    }
}
