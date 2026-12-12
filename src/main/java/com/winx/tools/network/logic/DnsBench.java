package com.winx.tools.network.logic;

import com.winx.core.CancellationToken;

import java.io.IOException;
import java.net.InetAddress;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.DoubleConsumer;

import static com.winx.core.L.tr;

/**
 * Which DNS server answers fastest from here. Every server is asked about the same popular sites in
 * turns, so a slow moment of the line hits all of them alike. The first round is mostly
 * "cold" (the server may have to look the name up itself), the second shows its cache.
 */
public final class DnsBench {

    /** @param secondary second address set together with the first; null for the current server */
    public record Server(String name, String primary, String secondary, String note) {}

    public static final List<Server> PUBLIC = List.of(
            new Server("Cloudflare", "1.1.1.1", "1.0.0.1", tr("быстрый, не хранит историю")),
            new Server("Google", "8.8.8.8", "8.8.4.4", ""),
            new Server("Quad9", "9.9.9.9", "149.112.112.112", tr("блокирует опасные сайты")),
            new Server(tr("Яндекс"), "77.88.8.8", "77.88.8.1", ""),
            new Server("AdGuard", "94.140.14.14", "94.140.15.15", tr("блокирует рекламу и трекеры")));

    public static final List<String> DOMAINS = List.of("google.com", "youtube.com", "wikipedia.org", "microsoft.com",
            "github.com", "telegram.org", "vk.com", "yandex.ru", "steampowered.com", "discord.com", "amazon.com",
            "cloudflare.com");

    /**
     * @param current   the server Windows uses now (it may also be one of {@link #PUBLIC})
     * @param medianMs  null when it never answered
     */
    public record Row(Server server, boolean current, Double medianMs, Double coldMs, Double cachedMs, int failed, int asked) {
        public boolean reliable() {
            return medianMs != null && failed * 10 <= asked;
        }
    }

    /** @param best the fastest reliable server; @param advice one sentence on whether to switch */
    public record Result(List<Row> rows, Row best, Row current, String advice) {}

    private DnsBench() {}

    /**
     * @param currentServers what Windows uses now (first one is tested)
     * @param progress       0…1
     */
    public static Result run(List<String> currentServers, List<String> domains, int timeoutMs, CancellationToken t,
                             DoubleConsumer progress) throws InterruptedException {
        Map<String, Server> servers = new LinkedHashMap<>();
        String first = currentServers.isEmpty() ? null : currentServers.get(0);
        Server known = first == null ? null : PUBLIC.stream()
                .filter(s -> s.primary().equals(first) || first.equals(s.secondary())).findFirst().orElse(null);
        String cur = known != null ? known.primary() : first;
        if (cur != null) {
            servers.put(cur, known != null ? known : new Server(LocalNet.isPrivate(cur) ? tr("Роутер") : tr("Провайдер"), cur, null, ""));
        }
        for (Server s : PUBLIC) servers.putIfAbsent(s.primary(), s);

        Map<String, List<Double>> cold = new LinkedHashMap<>();
        Map<String, List<Double>> warm = new LinkedHashMap<>();
        Map<String, Integer> failed = new LinkedHashMap<>();
        for (String ip : servers.keySet()) {
            cold.put(ip, new ArrayList<>());
            warm.put(ip, new ArrayList<>());
            failed.put(ip, 0);
        }
        List<String> ips = new ArrayList<>(servers.keySet());
        int total = domains.size() * 2 * ips.size();
        int done = 0;
        for (int round = 0; round < 2; round++) {
            for (int d = 0; d < domains.size(); d++) {
                for (int k = 0; k < ips.size(); k++) {
                    t.throwIfCancelled();
                    String ip = ips.get((k + d) % ips.size()); // a different server goes first each time
                    try {
                        double ms = DnsQuery.ask(InetAddress.getByName(ip), domains.get(d), timeoutMs);
                        (round == 0 ? cold : warm).get(ip).add(ms);
                    } catch (IOException e) {
                        failed.merge(ip, 1, Integer::sum);
                    }
                    progress.accept(++done / (double) total);
                }
            }
        }
        List<Row> rows = new ArrayList<>();
        for (String ip : ips) {
            List<Double> all = new ArrayList<>(cold.get(ip));
            all.addAll(warm.get(ip));
            rows.add(new Row(servers.get(ip), ip.equals(cur), all.isEmpty() ? null : LatencyTest.median(all),
                    cold.get(ip).isEmpty() ? null : LatencyTest.median(cold.get(ip)),
                    warm.get(ip).isEmpty() ? null : LatencyTest.median(warm.get(ip)), failed.get(ip), domains.size() * 2));
        }
        return summarize(rows);
    }

    /** Sorts fastest first and picks the advice. */
    public static Result summarize(List<Row> rows) {
        List<Row> sorted = new ArrayList<>(rows);
        sorted.sort((a, b) -> {
            if (a.reliable() != b.reliable()) return a.reliable() ? -1 : 1;
            if (a.medianMs() == null || b.medianMs() == null) return a.medianMs() == null ? 1 : -1;
            return Double.compare(a.medianMs(), b.medianMs());
        });
        Row best = sorted.stream().filter(Row::reliable).findFirst().orElse(null);
        Row current = sorted.stream().filter(Row::current).findFirst().orElse(null);
        String advice;
        if (best == null) {
            advice = tr("Ни один DNS-сервер не отвечает стабильно — похоже, проблема с самим подключением.");
        } else if (current == null) {
            advice = tr("Не удалось узнать, какой DNS у вас сейчас. Быстрее всех ответил {0}.", best.server().name());
        } else if (current == best) {
            advice = tr("Ваш DNS ({0}) и так самый быстрый — менять ничего не нужно.", current.server().name());
        } else if (current.reliable() && current.medianMs() <= best.medianMs() * 1.2 + 5) {
            advice = tr("Ваш DNS ({0}) почти такой же быстрый, как лучший — менять не обязательно.", current.server().name());
        } else {
            advice = tr("{0} отвечает за {1}, ваш текущий — {2}. Новые сайты будут открываться быстрее; на скорость загрузки DNS не влияет.", best.server().name(), Diagnosis.ms(best.medianMs()), current.medianMs() == null ? tr("не отвечает") : tr("за {0}", Diagnosis.ms(current.medianMs())));
        }
        return new Result(List.copyOf(sorted), best, current, advice);
    }
}
