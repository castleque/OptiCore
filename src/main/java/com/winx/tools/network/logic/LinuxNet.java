package com.winx.tools.network.logic;

import com.winx.core.Os;

import java.io.IOException;
import java.net.InetAddress;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** The same facts about the network as on Windows, read the Linux way. */
final class LinuxNet {

    record Route(String adapter, String gateway) {}

    private static final Pattern TIME = Pattern.compile("time[=<]([0-9.]+)");

    private LinuxNet() {}

    /** The adapter and the router the internet goes through, or null. */
    static Route route() {
        return parseRoute(read("/proc/net/route"));
    }

    /** Lines of /proc/net/route: name, destination, gateway, flags, …, metric. Addresses are hex, last byte first. */
    static Route parseRoute(String table) {
        Route best = null;
        long bestMetric = Long.MAX_VALUE;
        for (String line : table.split("\n")) {
            String[] f = line.trim().split("\\s+");
            if (f.length < 8 || !f[1].equals("00000000") || !f[7].equals("00000000")) continue;
            long metric = Long.parseLong(f[6]);
            if (metric >= bestMetric) continue;
            long g = Long.parseLong(f[2], 16);
            best = new Route(f[0], g == 0 ? null : (g & 255) + "." + (g >> 8 & 255) + "." + (g >> 16 & 255) + "." + (g >> 24 & 255));
            bestMetric = metric;
        }
        return best;
    }

    static List<String> dnsServers() {
        // with systemd-resolved /etc/resolv.conf names only the computer itself
        List<String> real = parseDns(read("/run/systemd/resolve/resolv.conf"));
        return real.isEmpty() ? parseDns(read("/etc/resolv.conf")) : real;
    }

    /** "nameserver 1.1.1.1" lines, IPv4 first. */
    static List<String> parseDns(String conf) {
        List<String> v4 = new ArrayList<>();
        List<String> v6 = new ArrayList<>();
        for (String line : conf.split("\n")) {
            String[] f = line.trim().split("\\s+");
            if (f.length < 2 || !f[0].equals("nameserver")) continue;
            List<String> to = f[1].contains(":") ? v6 : v4;
            if (!to.contains(f[1])) to.add(f[1]);
        }
        v4.addAll(v6);
        return v4;
    }

    static boolean wifi(String adapter) {
        return Files.isDirectory(Path.of("/sys/class/net", adapter, "wireless"));
    }

    /** From NetworkManager; null without it, on a cable or when not connected. */
    static WifiInfo wifiInfo() {
        String s = Os.output(5, "nmcli", "-t", "-f", "IN-USE,SSID,SIGNAL,CHAN,FREQ", "device", "wifi", "list", "--rescan", "no");
        return s == null ? null : parseWifi(s);
    }

    /** "*:Home:78:36:5180 MHz"; a colon inside the name is written as "\:". */
    static WifiInfo parseWifi(String text) {
        for (String line : text.split("\n")) {
            String[] f = line.split("(?<!\\\\):");
            if (f.length < 5 || !f[0].equals("*") || !f[2].matches("\\d+")) continue;
            Matcher m = Pattern.compile("\\d+").matcher(f[4]);
            int mhz = m.find() ? Integer.parseInt(m.group()) : 0;
            return new WifiInfo(f[1].replace("\\:", ":").replace("\\\\", "\\"), Integer.parseInt(f[2]), null,
                    mhz == 0 ? null : mhz < 3000 ? 2.4 : mhz < 5925 ? 5.0 : 6.0,
                    f[3].matches("\\d+") ? Integer.valueOf(f[3]) : null, null, null, null);
        }
        return null;
    }

    /**
     * One echo through the {@code ping} program: Java itself may not send ICMP without root rights.
     * Null when there is no answer.
     */
    static Double ping(InetAddress host, int timeoutMs) throws IOException {
        int sec = Math.max(1, (timeoutMs + 999) / 1000);
        String out = Os.output(sec + 1, "ping", "-n", "-c", "1", "-W", String.valueOf(sec), host.getHostAddress());
        if (out == null) {
            long start = System.nanoTime();
            return host.isReachable(timeoutMs) ? (System.nanoTime() - start) / 1e6 : null;
        }
        return parsePing(out);
    }

    static Double parsePing(String out) {
        Matcher m = TIME.matcher(out);
        return m.find() ? Double.valueOf(m.group(1)) : null;
    }

    private static String read(String file) {
        try {
            return Files.readString(Path.of(file));
        } catch (IOException e) {
            return "";
        }
    }
}
