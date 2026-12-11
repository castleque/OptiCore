package com.winx.tools.network.logic;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * "Where is the problem": Wi-Fi, the cable/router, or the provider. Compares the ping to the router
 * with the ping to the internet: if the router itself answers slowly, the internet cannot be faster.
 */
public final class Diagnosis {

    public enum Where {
        OK("Связь в порядке"),
        WIFI("Проблема в Wi-Fi"),
        LOCAL("Проблема между компьютером и роутером"),
        PROVIDER("Проблема у провайдера"),
        MOBILE("Проблема в мобильной сети телефона"),
        NO_INTERNET("Роутер работает, а интернета нет"),
        NO_NETWORK("Компьютер не подключён к сети");

        private final String title;

        Where(String title) {
            this.title = title;
        }

        public String title() {
            return title;
        }
    }

    /**
     * @param facts   what was measured, in plain words
     * @param notes   what follows from it (hotspot, distant server, slow Wi-Fi link)
     * @param advice  what to do, most useful first
     */
    public record Verdict(Where where, List<String> facts, List<String> notes, List<String> advice) {}

    /** Limits: above them the part is called slow. */
    static final double ROUTER_SLOW_MS = 15;
    static final double ROUTER_JITTER_MS = 10;
    static final double LOSS_PCT = 2;
    static final double NET_SLOW_MS = 100;
    static final double NET_JITTER_MS = 30;

    private Diagnosis() {}

    /**
     * @param local    may be null: then only the internet part is judged
     * @param netMs    median ping to the test server; null when it never answered
     * @param place    may be null
     */
    public static Verdict judge(LocalLink local, Double netMs, double netJitterMs, double netLossPct, ServerPlace place) {
        List<String> facts = new ArrayList<>();
        List<String> advice = new ArrayList<>();
        List<String> notes = new ArrayList<>();
        WifiInfo wifi = local == null ? null : local.wifi();
        boolean routerAnswers = local != null && local.routerMs() != null;
        boolean hotspot = local != null && local.hotspot();

        if (wifi != null) {
            facts.add("Wi-Fi «" + wifi.ssid() + "»: сигнал " + wifi.signalPct() + "%"
                    + (wifi.rssi() == null ? "" : " (" + wifi.rssi() + " dBm)")
                    + (wifi.bandLabel() == null ? "" : ", " + wifi.bandLabel())
                    + (wifi.channel() == null ? "" : ", канал " + wifi.channel())
                    + (wifi.rxMbps() == null ? "" : ", связь с роутером " + num(wifi.rxMbps()) + " Мбит/с") + ".");
        }
        if (local != null && local.gateway() != null) {
            facts.add(routerAnswers
                    ? "Роутер " + local.gateway() + " отвечает за " + ms(local.routerMs()) + ", разброс " + ms(local.routerJitterMs())
                            + ", потери " + pct(local.routerLossPct()) + "."
                    : "Роутер " + local.gateway() + " не ответил на пинг. Многие роутеры так настроены — это не обязательно ошибка.");
        }
        if (hotspot) notes.add("Интернет раздаётся с телефона: скорость и пинг зависят от мобильной сети.");
        if (netMs != null) {
            facts.add("Интернет (сервер теста) отвечает за " + ms(netMs) + ", разброс " + ms(netJitterMs)
                    + ", потери " + pct(netLossPct) + ".");
        } else {
            facts.add("Сервер теста в интернете не ответил ни разу.");
        }
        if (place != null) {
            facts.add("Тест шёл через " + place.fullLabel() + ". Это город сервера, а не ваше местоположение.");
        }

        boolean wifiWeak = wifi != null && wifi.weak();
        boolean routerBad = routerAnswers && (local.routerMs() > ROUTER_SLOW_MS || local.routerLossPct() >= LOSS_PCT
                || local.routerJitterMs() > ROUTER_JITTER_MS);
        boolean netBad = netMs == null || netMs > NET_SLOW_MS || netLossPct >= LOSS_PCT || netJitterMs > NET_JITTER_MS;

        Where where;
        if (local != null && local.gateway() == null && netMs == null) {
            where = Where.NO_NETWORK;
            advice.add("Проверьте, что Wi-Fi включён или кабель вставлен, и подключитесь к сети.");
            advice.add("Если сеть есть, но адреса нет — перезагрузите роутер.");
        } else if (netMs == null) {
            where = routerAnswers ? (hotspot ? Where.MOBILE : Where.NO_INTERNET) : (wifi != null ? Where.WIFI : Where.LOCAL);
            if (hotspot) advice.add("Проверьте на телефоне мобильный интернет и остаток трафика.");
            advice.add("Перезагрузите роутер: выключите на 30 секунд и включите.");
            advice.add("Проверьте, оплачен ли интернет и не ведутся ли работы у провайдера.");
            advice.add("Если не помогло — «Сброс сети» ниже и перезагрузка компьютера.");
        } else if (wifiWeak || (routerBad && wifi != null)) {
            where = Where.WIFI;
            advice.add("Подойдите ближе к роутеру или уберите преграды: стены и зеркала сильно глушат сигнал.");
            if (wifi != null && wifi.bandGhz() != null && wifi.bandGhz() < 3) {
                advice.add("Вы на 2,4 ГГц — если роутер умеет 5 ГГц, подключитесь к сети на 5 ГГц: она быстрее и меньше забита соседями.");
            }
            advice.add("Перезагрузите роутер.");
            advice.add("Для игр надёжнее кабель: он не зависит от помех.");
        } else if (routerBad) {
            where = Where.LOCAL;
            advice.add("Проверьте кабель и разъёмы, попробуйте другой порт роутера.");
            advice.add("Перезагрузите роутер.");
            advice.add("Обновите драйвер сетевой карты с сайта производителя ноутбука или платы.");
        } else if (netBad) {
            where = hotspot ? Where.MOBILE : Where.PROVIDER;
            if (hotspot) {
                advice.add("Положите телефон ближе к окну: от уровня мобильного сигнала зависит всё остальное.");
                advice.add("Проверьте, не включён ли на телефоне режим экономии трафика.");
            } else {
                advice.add("Перезагрузите роутер — иногда помогает и с этим.");
                advice.add("Если повторяется в разное время, позвоните провайдеру и отправьте ему результат теста (кнопка «Скопировать результат»).");
            }
            if (place != null && place.city() != null && netMs > NET_SLOW_MS && netLossPct < LOSS_PCT) {
                notes.add("Провайдер ведёт трафик через сервер Cloudflare в городе " + place.city()
                        + ". Если вы далеко от него, часть пинга — просто расстояние.");
            }
        } else {
            where = Where.OK;
            if (wifi != null && wifi.bandGhz() != null && wifi.bandGhz() < 3) {
                advice.add("Всё работает. Если роутер умеет 5 ГГц, сеть на 5 ГГц обычно ещё быстрее.");
            }
        }
        if (wifi != null && wifi.rxMbps() != null && wifi.rxMbps() < 30 && where != Where.OK) {
            notes.add("Связь компьютера с роутером всего " + num(wifi.rxMbps()) + " Мбит/с — быстрее этого интернет не будет.");
        }
        return new Verdict(where, List.copyOf(facts), List.copyOf(notes), List.copyOf(advice));
    }

    static String ms(double v) {
        return Math.round(v) + " ms";
    }

    static String pct(double v) {
        return (v == Math.rint(v) ? String.valueOf((long) v) : String.format(Locale.ROOT, "%.1f", v)) + "%";
    }

    static String num(double v) {
        return v == Math.rint(v) ? String.valueOf((long) v) : String.format(Locale.ROOT, "%.1f", v);
    }
}
