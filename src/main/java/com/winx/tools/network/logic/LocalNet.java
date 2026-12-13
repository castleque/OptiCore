package com.winx.tools.network.logic;

import com.winx.core.AppLog;
import com.winx.core.CancellationToken;
import com.winx.core.Os;
import com.sun.jna.platform.win32.Advapi32Util;
import com.sun.jna.platform.win32.WinReg;
import oshi.SystemInfo;
import oshi.hardware.NetworkIF;

import java.io.IOException;
import java.net.InetAddress;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

/** The home network part: the router (default gateway), the adapter and its DNS servers. */
public final class LocalNet {

    /** Gateways of phone hotspots: Android and iPhone. */
    private static final Set<String> HOTSPOTS = Set.of("192.168.43.1", "172.20.10.1");

    private LocalNet() {}

    /** IPv4 address of the router, or null. */
    public static String gateway() {
        if (Os.LINUX) {
            LinuxNet.Route r = LinuxNet.route();
            return r == null ? null : r.gateway();
        }
        try {
            String g = new SystemInfo().getOperatingSystem().getNetworkParams().getIpv4DefaultGateway();
            return g == null || g.isBlank() || g.equals("0.0.0.0") ? null : g.trim();
        } catch (RuntimeException | LinkageError e) {
            AppLog.warn("Gateway unknown: " + e.getMessage());
            return null;
        }
    }

    /** DNS servers (IPv4) set for the adapter by hand; empty when they come from the router. */
    public static List<String> manualDns(String alias) {
        if (alias == null || Os.LINUX) return List.of();
        String connections = "SYSTEM\\CurrentControlSet\\Control\\Network\\{4D36E972-E325-11CE-BFC1-08002BE10318}";
        try {
            for (String id : Advapi32Util.registryGetKeys(WinReg.HKEY_LOCAL_MACHINE, connections)) {
                String key = connections + "\\" + id + "\\Connection";
                if (!Advapi32Util.registryKeyExists(WinReg.HKEY_LOCAL_MACHINE, key)
                        || !Advapi32Util.registryValueExists(WinReg.HKEY_LOCAL_MACHINE, key, "Name")
                        || !alias.equals(Advapi32Util.registryGetStringValue(WinReg.HKEY_LOCAL_MACHINE, key, "Name"))) continue;
                String ip = "SYSTEM\\CurrentControlSet\\Services\\Tcpip\\Parameters\\Interfaces\\" + id;
                if (!Advapi32Util.registryValueExists(WinReg.HKEY_LOCAL_MACHINE, ip, "NameServer")) return List.of();
                return addresses(Advapi32Util.registryGetStringValue(WinReg.HKEY_LOCAL_MACHINE, ip, "NameServer"));
            }
        } catch (RuntimeException | LinkageError e) {
            AppLog.warn("Manual DNS unknown: " + e.getMessage());
        }
        return List.of();
    }

    /** "1.1.1.1,1.0.0.1" → the addresses; anything that is not IPv4 is left out. */
    static List<String> addresses(String s) {
        return s == null ? List.of() : Stream.of(s.split("[,\\s]+")).filter(a -> a.matches("\\d{1,3}(\\.\\d{1,3}){3}")).toList();
    }

    /** DNS servers Windows uses now, IPv4 first. */
    public static List<String> dnsServers() {
        if (Os.LINUX) return LinuxNet.dnsServers();
        try {
            List<String> v4 = new ArrayList<>();
            List<String> v6 = new ArrayList<>();
            for (String s : new SystemInfo().getOperatingSystem().getNetworkParams().getDnsServers()) {
                if (s == null || s.isBlank()) continue;
                (s.contains(":") ? v6 : v4).add(s.trim());
            }
            v4.addAll(v6);
            return v4;
        } catch (RuntimeException | LinkageError e) {
            AppLog.warn("DNS servers unknown: " + e.getMessage());
            return List.of();
        }
    }

    /** Windows name of the busiest connected adapter ("Беспроводная сеть", "Ethernet"), or null. */
    public static String adapterAlias() {
        if (Os.LINUX) {
            LinuxNet.Route r = LinuxNet.route();
            return r == null ? null : r.adapter();
        }
        try {
            NetworkIF best = null;
            for (NetworkIF n : new SystemInfo().getHardware().getNetworkIFs(false)) {
                if (n.getIfOperStatus() != NetworkIF.IfOperStatus.UP || n.getIPv4addr().length == 0) continue;
                if (best == null || n.getBytesRecv() > best.getBytesRecv()) best = n;
            }
            if (best == null) return null;
            String alias = best.getIfAlias();
            return alias == null || alias.isBlank() ? null : alias;
        } catch (RuntimeException | LinkageError e) {
            AppLog.warn("Adapter unknown: " + e.getMessage());
            return null;
        }
    }

    /** Home-network address (router, 192.168.x.x and the like). */
    public static boolean isPrivate(String ip) {
        try {
            InetAddress a = InetAddress.getByName(ip);
            return a.isSiteLocalAddress() || a.isLinkLocalAddress() || a.isLoopbackAddress()
                    || (ip.contains(":") && ip.toLowerCase(java.util.Locale.ROOT).startsWith("fd"));
        } catch (IOException e) {
            return false;
        }
    }

    public static boolean hotspot(String gateway) {
        return gateway != null && HOTSPOTS.contains(gateway);
    }

    /** One ICMP echo; the round trip in ms, or null when there is no answer in {@code timeoutMs}. */
    public static Double ping(InetAddress host, int timeoutMs) {
        long start = System.nanoTime();
        try {
            if (Os.LINUX) return LinuxNet.ping(host, timeoutMs);
            return host.isReachable(timeoutMs) ? (System.nanoTime() - start) / 1_000_000.0 : null;
        } catch (IOException e) {
            return null;
        }
    }

    /** {@code count} pings {@code everyMs} apart. Null when there is no router to ping. */
    public static LatencyTest.Result pingRouter(String gateway, int count, long everyMs, CancellationToken t)
            throws InterruptedException {
        if (gateway == null) return null;
        InetAddress host;
        try {
            host = InetAddress.getByName(gateway);
        } catch (IOException e) {
            return null;
        }
        List<Double> answers = new ArrayList<>();
        int lost = 0;
        for (int i = 0; i < count; i++) {
            t.throwIfCancelled();
            long start = System.nanoTime();
            Double ms = ping(host, 1000);
            if (ms == null) lost++;
            else answers.add(ms);
            long left = everyMs - (System.nanoTime() - start) / 1_000_000;
            if (left > 0 && i < count - 1) Thread.sleep(left);
        }
        return LatencyTest.compute(answers, lost);
    }
}
