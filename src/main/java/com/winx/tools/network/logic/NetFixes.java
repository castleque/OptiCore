package com.winx.tools.network.logic;

import com.winx.core.AppLog;
import com.winx.core.Elevated;

import java.util.concurrent.TimeUnit;

import static com.winx.core.L.tr;

/** Quick repairs: DNS cache, the network stack reset and the DNS server of the adapter. */
public final class NetFixes {

    private NetFixes() {}

    /** Empties the Windows DNS cache; this needs no administrator rights. */
    public static boolean flushDns() throws InterruptedException {
        if (com.winx.core.Os.LINUX) {
            try {
                Process p = com.winx.core.Os.command("resolvectl", "flush-caches").redirectErrorStream(true)
                        .redirectOutput(ProcessBuilder.Redirect.DISCARD).start();
                return p.waitFor(15, TimeUnit.SECONDS) && p.exitValue() == 0;
            } catch (java.io.IOException e) {
                return true; // no such service: this system keeps no DNS cache
            }
        }
        try {
            Process p = new ProcessBuilder("ipconfig", "/flushdns").redirectErrorStream(true)
                    .redirectOutput(ProcessBuilder.Redirect.DISCARD).start();
            if (!p.waitFor(15, TimeUnit.SECONDS)) {
                p.destroyForcibly();
                return false;
            }
            if (p.exitValue() == 0) return true;
        } catch (java.io.IOException e) {
            AppLog.warn("ipconfig /flushdns failed: " + e.getMessage());
        }
        return Elevated.run("ipconfig /flushdns", 15_000) == 0;
    }

    /** Resets Winsock and TCP/IP settings to the Windows defaults; a restart is needed after it. */
    public static String resetCommand() {
        return "netsh winsock reset & netsh int ip reset & ipconfig /flushdns";
    }

    /** Sets the adapter's DNS servers; with {@code server == null}, back to automatic (from the router). */
    public static String dnsCommand(String alias, DnsBench.Server server) {
        String name = quoteAlias(alias);
        if (server == null) {
            return "netsh interface ipv4 set dnsservers name=" + name + " source=dhcp & ipconfig /flushdns";
        }
        if (!server.primary().matches("[0-9.]+") || (server.secondary() != null && !server.secondary().matches("[0-9.]+"))) {
            throw new IllegalArgumentException(tr("Неверный адрес DNS"));
        }
        String cmd = "netsh interface ipv4 set dnsservers name=" + name + " source=static address=" + server.primary()
                + " register=primary validate=no";
        if (server.secondary() != null) {
            cmd += " && netsh interface ipv4 add dnsservers name=" + name + " address=" + server.secondary()
                    + " index=2 validate=no";
        }
        return cmd + " && ipconfig /flushdns";
    }

    /** The adapter name in quotes; names with characters the command line treats specially are refused. */
    static String quoteAlias(String alias) {
        if (alias == null || alias.isBlank() || alias.matches(".*[\"&|<>^%!\\r\\n].*")) {
            throw new IllegalArgumentException(tr("Не удалось определить сетевой адаптер"));
        }
        return "\"" + alias + "\"";
    }
}
