package com.winx.tools.network.logic;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import static com.winx.core.L.tr;

/**
 * "Where is the problem": Wi-Fi, the cable/router, or the provider. Compares the ping to the router
 * with the ping to the internet: if the router itself answers slowly, the internet cannot be faster.
 */
public final class Diagnosis {

    public enum Where {
        OK(tr("Связь в порядке")),
        WIFI(tr("Проблема в Wi-Fi")),
        LOCAL(tr("Проблема между компьютером и роутером")),
        PROVIDER(tr("Проблема у провайдера")),
        MOBILE(tr("Проблема в мобильной сети телефона")),
        NO_INTERNET(tr("Роутер работает, а интернета нет")),
        NO_NETWORK(tr("Компьютер не подключён к сети"));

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
            facts.add(tr("Wi-Fi «{0}»: сигнал {1}%{2}{3}{4}{5}.", wifi.ssid(), wifi.signalPct(), wifi.rssi() == null ? "" : " (" + wifi.rssi() + " dBm)", wifi.bandLabel() == null ? "" : ", " + wifi.bandLabel(), wifi.channel() == null ? "" : tr(", канал {0}", wifi.channel()), wifi.rxMbps() == null ? "" : tr(", связь с роутером {0} Мбит/с", num(wifi.rxMbps()))));
        }
        if (local != null && local.gateway() != null) {
            facts.add(routerAnswers
                    ? tr("Роутер {0} отвечает за {1}, разброс {2}, потери {3}.", local.gateway(), ms(local.routerMs()), ms(local.routerJitterMs()), pct(local.routerLossPct()))
                    : tr("Роутер {0} не ответил на пинг. Многие роутеры так настроены — это не обязательно ошибка.", local.gateway()));
        }
        if (hotspot) notes.add(tr("Интернет раздаётся с телефона: скорость и пинг зависят от мобильной сети."));
        if (netMs != null) {
            facts.add(tr("Интернет (сервер теста) отвечает за {0}, разброс {1}, потери {2}.", ms(netMs), ms(netJitterMs), pct(netLossPct)));
        } else {
            facts.add(tr("Сервер теста в интернете не ответил ни разу."));
        }
        if (place != null) {
            facts.add(tr("Тест шёл через {0}. Это город сервера, а не ваше местоположение.", place.fullLabel()));
        }

        boolean wifiWeak = wifi != null && wifi.weak();
        boolean routerBad = routerAnswers && (local.routerMs() > ROUTER_SLOW_MS || local.routerLossPct() >= LOSS_PCT
                || local.routerJitterMs() > ROUTER_JITTER_MS);
        boolean netBad = netMs == null || netMs > NET_SLOW_MS || netLossPct >= LOSS_PCT || netJitterMs > NET_JITTER_MS;

        Where where;
        if (local != null && local.gateway() == null && netMs == null) {
            where = Where.NO_NETWORK;
            advice.add(tr("Проверьте, что Wi-Fi включён или кабель вставлен, и подключитесь к сети."));
            advice.add(tr("Если сеть есть, но адреса нет — перезагрузите роутер."));
        } else if (netMs == null) {
            where = routerAnswers ? (hotspot ? Where.MOBILE : Where.NO_INTERNET) : (wifi != null ? Where.WIFI : Where.LOCAL);
            if (hotspot) advice.add(tr("Проверьте на телефоне мобильный интернет и остаток трафика."));
            advice.add(tr("Перезагрузите роутер: выключите на 30 секунд и включите."));
            advice.add(tr("Проверьте, оплачен ли интернет и не ведутся ли работы у провайдера."));
            advice.add(tr("Если не помогло — «Сброс сети» ниже и перезагрузка компьютера."));
        } else if (wifiWeak || (routerBad && wifi != null)) {
            where = Where.WIFI;
            advice.add(tr("Подойдите ближе к роутеру или уберите преграды: стены и зеркала сильно глушат сигнал."));
            if (wifi != null && wifi.bandGhz() != null && wifi.bandGhz() < 3) {
                advice.add(tr("Вы на 2,4 ГГц — если роутер умеет 5 ГГц, подключитесь к сети на 5 ГГц: она быстрее и меньше забита соседями."));
            }
            advice.add(tr("Перезагрузите роутер."));
            advice.add(tr("Для игр надёжнее кабель: он не зависит от помех."));
        } else if (routerBad) {
            where = Where.LOCAL;
            advice.add(tr("Проверьте кабель и разъёмы, попробуйте другой порт роутера."));
            advice.add(tr("Перезагрузите роутер."));
            advice.add(tr("Обновите драйвер сетевой карты с сайта производителя ноутбука или платы."));
        } else if (netBad) {
            where = hotspot ? Where.MOBILE : Where.PROVIDER;
            if (hotspot) {
                advice.add(tr("Положите телефон ближе к окну: от уровня мобильного сигнала зависит всё остальное."));
                advice.add(tr("Проверьте, не включён ли на телефоне режим экономии трафика."));
            } else {
                advice.add(tr("Перезагрузите роутер — иногда помогает и с этим."));
                advice.add(tr("Если повторяется в разное время, позвоните провайдеру и отправьте ему результат теста (кнопка «Скопировать результат»)."));
            }
            if (place != null && place.city() != null && netMs > NET_SLOW_MS && netLossPct < LOSS_PCT) {
                notes.add(tr("Провайдер ведёт трафик через сервер Cloudflare в городе {0}. Если вы далеко от него, часть пинга — просто расстояние.", place.city()));
            }
        } else {
            where = Where.OK;
            if (wifi != null && wifi.bandGhz() != null && wifi.bandGhz() < 3) {
                advice.add(tr("Всё работает. Если роутер умеет 5 ГГц, сеть на 5 ГГц обычно ещё быстрее."));
            }
        }
        if (wifi != null && wifi.rxMbps() != null && wifi.rxMbps() < 30 && where != Where.OK) {
            notes.add(tr("Связь компьютера с роутером всего {0} Мбит/с — быстрее этого интернет не будет.", num(wifi.rxMbps())));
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
