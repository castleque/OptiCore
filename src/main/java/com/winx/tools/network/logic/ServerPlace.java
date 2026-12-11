package com.winx.tools.network.logic;

import com.winx.core.AppLog;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Locale;
import java.util.Map;

/**
 * Where the test went: the Cloudflare data centre that answered ({@code colo}, an airport code).
 * Read from {@code /cdn-cgi/trace}. The user's IP address and the country guessed from it are not
 * kept: for mobile internet that guess is often the operator's country, not the user's.
 *
 * @param country always null since 5.2; older history may still have it, it is not shown
 */
public record ServerPlace(String colo, String city, String serverCountry, String country) {

    /** Airport code → "City|country code" for the data centres a user here is likely to reach. */
    private static final Map<String, String> COLOS = Map.ofEntries(
            Map.entry("DME", "Москва|RU"), Map.entry("SVO", "Москва|RU"), Map.entry("LED", "Санкт-Петербург|RU"),
            Map.entry("SVX", "Екатеринбург|RU"), Map.entry("OVB", "Новосибирск|RU"), Map.entry("KJA", "Красноярск|RU"),
            Map.entry("KHV", "Хабаровск|RU"), Map.entry("KZN", "Казань|RU"), Map.entry("ALA", "Алматы|KZ"),
            Map.entry("NQZ", "Астана|KZ"), Map.entry("FRU", "Бишкек|KG"), Map.entry("TAS", "Ташкент|UZ"),
            Map.entry("DYU", "Душанбе|TJ"), Map.entry("ASB", "Ашхабад|TM"), Map.entry("GYD", "Баку|AZ"),
            Map.entry("TBS", "Тбилиси|GE"), Map.entry("EVN", "Ереван|AM"), Map.entry("MSQ", "Минск|BY"),
            Map.entry("KBP", "Киев|UA"), Map.entry("KIV", "Кишинёв|MD"), Map.entry("RIX", "Рига|LV"),
            Map.entry("TLL", "Таллин|EE"), Map.entry("VNO", "Вильнюс|LT"), Map.entry("WAW", "Варшава|PL"),
            Map.entry("FRA", "Франкфурт|DE"), Map.entry("DUS", "Дюссельдорф|DE"), Map.entry("HAM", "Гамбург|DE"),
            Map.entry("MUC", "Мюнхен|DE"), Map.entry("BER", "Берлин|DE"), Map.entry("TXL", "Берлин|DE"),
            Map.entry("AMS", "Амстердам|NL"), Map.entry("LHR", "Лондон|GB"), Map.entry("MAN", "Манчестер|GB"),
            Map.entry("CDG", "Париж|FR"), Map.entry("MRS", "Марсель|FR"), Map.entry("BRU", "Брюссель|BE"),
            Map.entry("DUB", "Дублин|IE"), Map.entry("ARN", "Стокгольм|SE"), Map.entry("HEL", "Хельсинки|FI"),
            Map.entry("CPH", "Копенгаген|DK"), Map.entry("OSL", "Осло|NO"), Map.entry("VIE", "Вена|AT"),
            Map.entry("PRG", "Прага|CZ"), Map.entry("BUD", "Будапешт|HU"), Map.entry("OTP", "Бухарест|RO"),
            Map.entry("SOF", "София|BG"), Map.entry("BEG", "Белград|RS"), Map.entry("ZAG", "Загреб|HR"),
            Map.entry("ATH", "Афины|GR"), Map.entry("IST", "Стамбул|TR"), Map.entry("MXP", "Милан|IT"),
            Map.entry("FCO", "Рим|IT"), Map.entry("MAD", "Мадрид|ES"), Map.entry("BCN", "Барселона|ES"),
            Map.entry("LIS", "Лиссабон|PT"), Map.entry("ZRH", "Цюрих|CH"), Map.entry("GVA", "Женева|CH"),
            Map.entry("TLV", "Тель-Авив|IL"), Map.entry("DXB", "Дубай|AE"), Map.entry("DEL", "Дели|IN"),
            Map.entry("BOM", "Мумбаи|IN"), Map.entry("SIN", "Сингапур|SG"), Map.entry("HKG", "Гонконг|HK"),
            Map.entry("NRT", "Токио|JP"), Map.entry("ICN", "Сеул|KR"), Map.entry("ULN", "Улан-Батор|MN"),
            Map.entry("EWR", "Нью-Йорк|US"), Map.entry("IAD", "Вашингтон|US"), Map.entry("ORD", "Чикаго|US"),
            Map.entry("DFW", "Даллас|US"), Map.entry("LAX", "Лос-Анджелес|US"), Map.entry("SJC", "Сан-Хосе|US"),
            Map.entry("SEA", "Сиэтл|US"), Map.entry("MIA", "Майами|US"), Map.entry("ATL", "Атланта|US"),
            Map.entry("YYZ", "Торонто|CA"), Map.entry("GRU", "Сан-Паулу|BR"), Map.entry("SYD", "Сидней|AU"));

    private static final Map<String, String> COUNTRIES = Map.ofEntries(
            Map.entry("RU", "Россия"), Map.entry("KG", "Кыргызстан"), Map.entry("KZ", "Казахстан"),
            Map.entry("UZ", "Узбекистан"), Map.entry("TJ", "Таджикистан"), Map.entry("TM", "Туркменистан"),
            Map.entry("BY", "Беларусь"), Map.entry("UA", "Украина"), Map.entry("MD", "Молдова"),
            Map.entry("AZ", "Азербайджан"), Map.entry("GE", "Грузия"), Map.entry("AM", "Армения"),
            Map.entry("LV", "Латвия"), Map.entry("LT", "Литва"), Map.entry("EE", "Эстония"), Map.entry("PL", "Польша"),
            Map.entry("DE", "Германия"), Map.entry("NL", "Нидерланды"), Map.entry("GB", "Великобритания"),
            Map.entry("FR", "Франция"), Map.entry("FI", "Финляндия"), Map.entry("SE", "Швеция"), Map.entry("TR", "Турция"),
            Map.entry("US", "США"), Map.entry("AE", "ОАЭ"), Map.entry("IL", "Израиль"), Map.entry("CZ", "Чехия"),
            Map.entry("AT", "Австрия"), Map.entry("IT", "Италия"), Map.entry("ES", "Испания"), Map.entry("MN", "Монголия"));

    /** Asks the test server; null when it does not answer in time. */
    public static ServerPlace fetch(String server, Duration timeout) {
        try (HttpClient c = HttpClient.newBuilder().connectTimeout(timeout).build()) {
            HttpRequest req = HttpRequest.newBuilder(URI.create(server.replaceAll("/+$", "") + "/cdn-cgi/trace"))
                    .timeout(timeout).GET().build();
            HttpResponse<String> r = c.send(req, HttpResponse.BodyHandlers.ofString());
            return r.statusCode() == 200 ? parse(r.body()) : null;
        } catch (Exception e) {
            if (e instanceof InterruptedException) Thread.currentThread().interrupt();
            AppLog.warn("Server place unknown: " + e);
            return null;
        }
    }

    /** From the {@code key=value} lines of the trace; null without a data centre code. */
    public static ServerPlace parse(String trace) {
        String colo = null;
        for (String line : trace.split("\\R")) {
            if (line.startsWith("colo=")) colo = line.substring(5).trim().toUpperCase(Locale.ROOT);
        }
        if (colo == null || colo.isEmpty()) return null;
        String known = COLOS.get(colo);
        return new ServerPlace(colo, known == null ? null : known.split("\\|")[0],
                known == null ? null : known.split("\\|")[1], null);
    }

    /** "Варшава, Польша (WAW)" or just the code for a data centre not in the table. */
    public String label() {
        if (city == null) return "код " + colo;
        return city + ", " + countryName(serverCountry) + " (" + colo + ")";
    }

    /** "дата-центр Cloudflare: Варшава, Польша (WAW)" — so it is not read as the user's own location. */
    public String fullLabel() {
        return "дата-центр Cloudflare: " + label();
    }

    public static String countryName(String code) {
        if (code == null) return "—";
        return COUNTRIES.getOrDefault(code, code);
    }
}
