package com.winx.tools.network.logic;

import com.winx.core.AppLog;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Locale;
import java.util.Map;

import static com.winx.core.L.tr;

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
            Map.entry("DME", tr("Москва|RU")), Map.entry("SVO", tr("Москва|RU")), Map.entry("LED", tr("Санкт-Петербург|RU")),
            Map.entry("SVX", tr("Екатеринбург|RU")), Map.entry("OVB", tr("Новосибирск|RU")), Map.entry("KJA", tr("Красноярск|RU")),
            Map.entry("KHV", tr("Хабаровск|RU")), Map.entry("KZN", tr("Казань|RU")), Map.entry("ALA", tr("Алматы|KZ")),
            Map.entry("NQZ", tr("Астана|KZ")), Map.entry("FRU", tr("Бишкек|KG")), Map.entry("TAS", tr("Ташкент|UZ")),
            Map.entry("DYU", tr("Душанбе|TJ")), Map.entry("ASB", tr("Ашхабад|TM")), Map.entry("GYD", tr("Баку|AZ")),
            Map.entry("TBS", tr("Тбилиси|GE")), Map.entry("EVN", tr("Ереван|AM")), Map.entry("MSQ", tr("Минск|BY")),
            Map.entry("KBP", tr("Киев|UA")), Map.entry("KIV", tr("Кишинёв|MD")), Map.entry("RIX", tr("Рига|LV")),
            Map.entry("TLL", tr("Таллин|EE")), Map.entry("VNO", tr("Вильнюс|LT")), Map.entry("WAW", tr("Варшава|PL")),
            Map.entry("FRA", tr("Франкфурт|DE")), Map.entry("DUS", tr("Дюссельдорф|DE")), Map.entry("HAM", tr("Гамбург|DE")),
            Map.entry("MUC", tr("Мюнхен|DE")), Map.entry("BER", tr("Берлин|DE")), Map.entry("TXL", tr("Берлин|DE")),
            Map.entry("AMS", tr("Амстердам|NL")), Map.entry("LHR", tr("Лондон|GB")), Map.entry("MAN", tr("Манчестер|GB")),
            Map.entry("CDG", tr("Париж|FR")), Map.entry("MRS", tr("Марсель|FR")), Map.entry("BRU", tr("Брюссель|BE")),
            Map.entry("DUB", tr("Дублин|IE")), Map.entry("ARN", tr("Стокгольм|SE")), Map.entry("HEL", tr("Хельсинки|FI")),
            Map.entry("CPH", tr("Копенгаген|DK")), Map.entry("OSL", tr("Осло|NO")), Map.entry("VIE", tr("Вена|AT")),
            Map.entry("PRG", tr("Прага|CZ")), Map.entry("BUD", tr("Будапешт|HU")), Map.entry("OTP", tr("Бухарест|RO")),
            Map.entry("SOF", tr("София|BG")), Map.entry("BEG", tr("Белград|RS")), Map.entry("ZAG", tr("Загреб|HR")),
            Map.entry("ATH", tr("Афины|GR")), Map.entry("IST", tr("Стамбул|TR")), Map.entry("MXP", tr("Милан|IT")),
            Map.entry("FCO", tr("Рим|IT")), Map.entry("MAD", tr("Мадрид|ES")), Map.entry("BCN", tr("Барселона|ES")),
            Map.entry("LIS", tr("Лиссабон|PT")), Map.entry("ZRH", tr("Цюрих|CH")), Map.entry("GVA", tr("Женева|CH")),
            Map.entry("TLV", tr("Тель-Авив|IL")), Map.entry("DXB", tr("Дубай|AE")), Map.entry("DEL", tr("Дели|IN")),
            Map.entry("BOM", tr("Мумбаи|IN")), Map.entry("SIN", tr("Сингапур|SG")), Map.entry("HKG", tr("Гонконг|HK")),
            Map.entry("NRT", tr("Токио|JP")), Map.entry("ICN", tr("Сеул|KR")), Map.entry("ULN", tr("Улан-Батор|MN")),
            Map.entry("EWR", tr("Нью-Йорк|US")), Map.entry("IAD", tr("Вашингтон|US")), Map.entry("ORD", tr("Чикаго|US")),
            Map.entry("DFW", tr("Даллас|US")), Map.entry("LAX", tr("Лос-Анджелес|US")), Map.entry("SJC", tr("Сан-Хосе|US")),
            Map.entry("SEA", tr("Сиэтл|US")), Map.entry("MIA", tr("Майами|US")), Map.entry("ATL", tr("Атланта|US")),
            Map.entry("YYZ", tr("Торонто|CA")), Map.entry("GRU", tr("Сан-Паулу|BR")), Map.entry("SYD", tr("Сидней|AU")));

    private static final Map<String, String> COUNTRIES = Map.ofEntries(
            Map.entry("RU", tr("Россия")), Map.entry("KG", tr("Кыргызстан")), Map.entry("KZ", tr("Казахстан")),
            Map.entry("UZ", tr("Узбекистан")), Map.entry("TJ", tr("Таджикистан")), Map.entry("TM", tr("Туркменистан")),
            Map.entry("BY", tr("Беларусь")), Map.entry("UA", tr("Украина")), Map.entry("MD", tr("Молдова")),
            Map.entry("AZ", tr("Азербайджан")), Map.entry("GE", tr("Грузия")), Map.entry("AM", tr("Армения")),
            Map.entry("LV", tr("Латвия")), Map.entry("LT", tr("Литва")), Map.entry("EE", tr("Эстония")), Map.entry("PL", tr("Польша")),
            Map.entry("DE", tr("Германия")), Map.entry("NL", tr("Нидерланды")), Map.entry("GB", tr("Великобритания")),
            Map.entry("FR", tr("Франция")), Map.entry("FI", tr("Финляндия")), Map.entry("SE", tr("Швеция")), Map.entry("TR", tr("Турция")),
            Map.entry("US", tr("США")), Map.entry("AE", tr("ОАЭ")), Map.entry("IL", tr("Израиль")), Map.entry("CZ", tr("Чехия")),
            Map.entry("AT", tr("Австрия")), Map.entry("IT", tr("Италия")), Map.entry("ES", tr("Испания")), Map.entry("MN", tr("Монголия")));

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
        if (city == null) return tr("код {0}", colo);
        return city + ", " + countryName(serverCountry) + " (" + colo + ")";
    }

    /** "дата-центр Cloudflare: Варшава, Польша (WAW)" — so it is not read as the user's own location. */
    public String fullLabel() {
        return tr("дата-центр Cloudflare: {0}", label());
    }

    public static String countryName(String code) {
        if (code == null) return "—";
        return COUNTRIES.getOrDefault(code, code);
    }
}
