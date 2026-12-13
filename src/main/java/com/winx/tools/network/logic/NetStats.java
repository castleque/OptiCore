package com.winx.tools.network.logic;

import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

import static com.winx.core.L.tr;

/** What the history of tests says: averages, best and worst, by connection and by time of day. */
public final class NetStats {

    public enum DayPart {
        NIGHT(tr("ночью"), 0), MORNING(tr("утром"), 6), DAY(tr("днём"), 12), EVENING(tr("вечером"), 18);

        private final String label;
        private final int fromHour;

        DayPart(String label, int fromHour) {
            this.label = label;
            this.fromHour = fromHour;
        }

        public String label() {
            return label;
        }

        public String hours() {
            return String.format("%02d–%02d", fromHour, fromHour + 6);
        }

        public static DayPart of(int hour) {
            return values()[Math.max(0, Math.min(23, hour)) / 6];
        }
    }

    /** @param count tests in the group; averages are null when nothing was measured */
    public record Group(int count, Double downMbps, Double upMbps, Double pingMs) {}

    public record Summary(Group all, Double bestDown, Double worstDown, Map<String, Group> byConnection,
                          Map<DayPart, Group> byDayPart, String conclusion) {}

    private NetStats() {}

    /** Groups the tests by the kind of connection and by the part of the day, and averages each group. */
    public static Summary summarize(List<NetResult> results, ZoneId zone) {
        Map<String, List<NetResult>> conn = new LinkedHashMap<>();
        Map<DayPart, List<NetResult>> parts = new LinkedHashMap<>();
        for (DayPart p : DayPart.values()) parts.put(p, new ArrayList<>());
        for (NetResult r : results) {
            conn.computeIfAbsent(r.connection().isEmpty() ? tr("Неизвестно") : r.connection(), k -> new ArrayList<>()).add(r);
            parts.get(DayPart.of(Instant.parse(r.time()).atZone(zone).getHour())).add(r);
        }
        Map<String, Group> byConn = new LinkedHashMap<>();
        conn.forEach((k, v) -> byConn.put(k, group(v)));
        Map<DayPart, Group> byPart = new LinkedHashMap<>();
        parts.forEach((k, v) -> byPart.put(k, group(v)));
        List<Double> downs = results.stream().map(NetResult::downMbps).filter(java.util.Objects::nonNull).toList();
        return new Summary(group(results), downs.stream().max(Double::compare).orElse(null),
                downs.stream().min(Double::compare).orElse(null), byConn, byPart, conclusion(byPart, byConn));
    }

    public static Group group(List<NetResult> rs) {
        return new Group(rs.size(), avg(rs, NetResult::downMbps), avg(rs, NetResult::upMbps), avg(rs, r -> r.pingMs()));
    }

    private static Double avg(List<NetResult> rs, Function<NetResult, Double> f) {
        return rs.stream().map(f).filter(java.util.Objects::nonNull).mapToDouble(Double::doubleValue).average().stream()
                .boxed().findFirst().orElse(null);
    }

    /** One sentence when a difference is big enough and backed by at least two tests on each side. */
    static String conclusion(Map<DayPart, Group> parts, Map<String, Group> conn) {
        Group wifi = conn.get("Wi-Fi");
        Group cable = conn.get("Ethernet");
        if (wifi != null && cable != null && wifi.count() >= 2 && cable.count() >= 2 && wifi.downMbps() != null
                && cable.downMbps() != null && cable.downMbps() > wifi.downMbps() * 1.3) {
            return tr("По кабелю загрузка в среднем в {0} выше, чем по Wi-Fi: узкое место — Wi-Fi.", times(cable.downMbps() / wifi.downMbps()));
        }
        DayPart best = null;
        DayPart worst = null;
        for (var e : parts.entrySet()) {
            Group g = e.getValue();
            if (g.count() < 2 || g.downMbps() == null) continue;
            if (best == null || g.downMbps() > parts.get(best).downMbps()) best = e.getKey();
            if (worst == null || g.downMbps() < parts.get(worst).downMbps()) worst = e.getKey();
        }
        if (best != null && worst != null && best != worst) {
            double b = parts.get(best).downMbps();
            double w = parts.get(worst).downMbps();
            if (w < b * 0.8) {
                return tr("Загрузка {0} в среднем на {1}% ниже, чем {2}: похоже, сеть провайдера в это время перегружена.", worst.label(), Math.round(100 * (1 - w / b)), best.label());
            }
        }
        return null;
    }

    /** Relative change, e.g. +12.5 for 12.5% more; null when either side is missing. */
    public static Double changePct(Double now, Double before) {
        if (now == null || before == null || before == 0) return null;
        return 100 * (now - before) / before;
    }

    private static String times(double x) {
        return x >= 10 ? tr("{0} раз", Math.round(x)) : tr("{0} раза", String.format(java.util.Locale.ROOT, "%.1f", x).replace('.', com.winx.core.L.decimalPoint()));
    }
}
