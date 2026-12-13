package com.winx.tools.network.logic;

import com.winx.core.AppLog;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.concurrent.TimeUnit;

import static com.winx.core.L.tr;

/**
 * The Wi-Fi connection as {@code netsh wlan show interfaces} reports it, in Russian or English.
 *
 * @param signalPct  0–100, as Windows shows it
 * @param rssi       dBm, null when not reported
 * @param bandGhz    2.4, 5 or 6; null on older Windows that does not say
 * @param rxMbps     link rate to the router (not the internet speed)
 */
public record WifiInfo(String ssid, int signalPct, Integer rssi, Double bandGhz, Integer channel, String radio,
                       Double rxMbps, Double txMbps) {

    /** Weak enough to slow the connection down. */
    public boolean weak() {
        return signalPct < 50 || (rssi != null && rssi <= -70);
    }

    public String bandLabel() {
        if (bandGhz == null) return null;
        return tr("{0} ГГц", bandGhz == Math.rint(bandGhz) ? String.valueOf(bandGhz.intValue()) : String.valueOf(bandGhz).replace('.', com.winx.core.L.decimalPoint()));
    }

    /** Null when there is no Wi-Fi, it is not connected, or Windows does not tell. */
    public static WifiInfo read() {
        if (com.winx.core.Os.LINUX) return LinuxNet.wifiInfo();
        try {
            Process p = new ProcessBuilder("netsh", "wlan", "show", "interfaces").redirectErrorStream(true).start();
            byte[] out;
            try (InputStream in = p.getInputStream()) {
                ByteArrayOutputStream buf = new ByteArrayOutputStream();
                in.transferTo(buf);
                out = buf.toByteArray();
            }
            if (!p.waitFor(5, TimeUnit.SECONDS)) {
                p.destroyForcibly();
                return null;
            }
            return parse(decode(out));
        } catch (Exception e) {
            if (e instanceof InterruptedException) Thread.currentThread().interrupt();
            AppLog.warn("Wi-Fi info unknown: " + e.getMessage());
            return null;
        }
    }

    /** netsh writes UTF-8 or the OEM code page depending on the console. */
    static String decode(byte[] b) {
        try {
            return StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(b)).toString();
        } catch (CharacterCodingException e) {
            return new String(b, Charset.forName("IBM866"));
        }
    }

    /** The first connected interface in the output, or null. */
    public static WifiInfo parse(String text) {
        Builder cur = null;
        for (String raw : text.split("\\R")) {
            int colon = raw.indexOf(':');
            if (colon < 0) continue;
            String key = raw.substring(0, colon).trim().toLowerCase(Locale.ROOT).replace('ё', 'е');
            String value = raw.substring(colon + 1).trim();
            if (key.equals("имя") || key.equals("name")) {
                if (cur != null && cur.ok()) return cur.build();
                cur = new Builder();
                continue;
            }
            if (cur == null) cur = new Builder();
            String v = value.toLowerCase(Locale.ROOT);
            if (key.equals("состояние") || key.equals("state")) {
                cur.connected = (v.startsWith("подключ") || v.equals("connected"));
            } else if (key.equals("ssid")) {
                cur.ssid = value;
            } else if (key.startsWith("сигнал") || key.equals("signal")) {
                cur.signal = firstInt(v);
            } else if (key.equals("rssi")) {
                cur.rssi = firstInt(v);
            } else if (key.startsWith("диапазон") || key.equals("band")) {
                cur.band = firstNumber(v);
            } else if (key.equals("канал") || key.equals("channel")) {
                cur.channel = firstInt(v);
            } else if (key.startsWith("тип радио") || key.equals("radio type")) {
                cur.radio = value;
            } else if (key.startsWith("скорость приема") || key.startsWith("receive rate")) {
                cur.rx = firstNumber(v);
            } else if (key.startsWith("скорость передачи") || key.startsWith("transmit rate")) {
                cur.tx = firstNumber(v);
            }
        }
        return cur != null && cur.ok() ? cur.build() : null;
    }

    private static Integer firstInt(String s) {
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("-?\\d+").matcher(s);
        return m.find() ? Integer.valueOf(m.group()) : null;
    }

    private static Double firstNumber(String s) {
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("\\d+(?:[.,]\\d+)?").matcher(s);
        return m.find() ? Double.valueOf(m.group().replace(',', '.')) : null;
    }

    private static final class Builder {
        boolean connected;
        String ssid;
        Integer signal;
        Integer rssi;
        Double band;
        Integer channel;
        String radio;
        Double rx;
        Double tx;

        boolean ok() {
            return connected && signal != null;
        }

        WifiInfo build() {
            return new WifiInfo(ssid == null ? "" : ssid, signal, rssi, band, channel, radio, rx, tx);
        }
    }
}
