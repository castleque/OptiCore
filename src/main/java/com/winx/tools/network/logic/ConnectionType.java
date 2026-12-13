package com.winx.tools.network.logic;

import com.winx.core.AppLog;
import oshi.SystemInfo;
import oshi.hardware.NetworkIF;

import java.util.Locale;

/** Ethernet or Wi-Fi: the busiest connected adapter (SRS FR-N07). */
public final class ConnectionType {

    private static final int IF_ETHERNET = 6;
    private static final int IF_WIFI = 71;

    private ConnectionType() {}

    /** "Ethernet", "Wi-Fi", or "" when it cannot be told. */
    public static String detect() {
        if (com.winx.core.Os.LINUX) {
            LinuxNet.Route r = LinuxNet.route();
            if (r == null) return "";
            return LinuxNet.wifi(r.adapter()) ? "Wi-Fi" : r.adapter().matches("e(n|th).*") ? "Ethernet" : "";
        }
        try {
            NetworkIF best = null;
            for (NetworkIF n : new SystemInfo().getHardware().getNetworkIFs(false)) {
                if (n.getIfOperStatus() != NetworkIF.IfOperStatus.UP || n.getIPv4addr().length == 0) continue;
                if (best == null || n.getBytesRecv() > best.getBytesRecv()) best = n;
            }
            return best == null ? "" : classify(best.getIfType(), best.getDisplayName());
        } catch (RuntimeException | LinkageError e) {
            AppLog.warn("Connection type unknown: " + e.getMessage());
            return "";
        }
    }

    static String classify(int ifType, String name) {
        String n = name == null ? "" : name.toLowerCase(Locale.ROOT);
        if (ifType == IF_WIFI || n.contains("wi-fi") || n.contains("wireless") || n.contains("802.11")) return "Wi-Fi";
        if (ifType == IF_ETHERNET) return "Ethernet";
        return "";
    }
}
