package com.winx.tools.network.logic;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Answers of the Linux programs and files about the network. */
class LinuxNetTest {

    private static final String HEAD = "Iface\tDestination\tGateway \tFlags\tRefCnt\tUse\tMetric\tMask\t\tMTU\tWindow\tIRTT\n";

    @Test
    void routeWithTheSmallestMetricWins() {
        String t = HEAD + "wlp2s0\t00000000\t0101A8C0\t0003\t0\t0\t600\t00000000\t0\t0\t0\n"
                + "enp3s0\t00000000\t0105A8C0\t0003\t0\t0\t100\t00000000\t0\t0\t0\n"
                + "enp3s0\t0005A8C0\t00000000\t0001\t0\t0\t100\t00FFFFFF\t0\t0\t0\n";
        assertEquals(new LinuxNet.Route("enp3s0", "192.168.5.1"), LinuxNet.parseRoute(t));
        assertNull(LinuxNet.parseRoute(HEAD));
        assertNull(LinuxNet.parseRoute(""));
        assertNull(LinuxNet.parseRoute(HEAD + "tun0\t00000000\t00000000\t0001\t0\t0\t50\t00000000\t0\t0\t0\n").gateway());
    }

    @Test
    void dnsServersIpv4First() {
        assertEquals(List.of("1.1.1.1", "8.8.8.8", "fe80::1"),
                LinuxNet.parseDns("# x\nnameserver fe80::1\nnameserver 1.1.1.1\nsearch lan\nnameserver 8.8.8.8\nnameserver 1.1.1.1\n"));
    }

    @Test
    void wifiOfTheConnectedNetwork() {
        WifiInfo w = LinuxNet.parseWifi(" :Other:50:1:2412 MHz\n*:My\\: home:78:36:5180 MHz\n");
        assertEquals("My: home", w.ssid());
        assertEquals(78, w.signalPct());
        assertEquals(5.0, w.bandGhz());
        assertEquals(36, w.channel());
        assertNull(LinuxNet.parseWifi(" :Other:50:1:2412 MHz\n"));
        assertNull(LinuxNet.parseWifi(""));
    }

    @Test
    void pingTime() {
        assertEquals(12.3, LinuxNet.parsePing("64 bytes from 1.1.1.1: icmp_seq=1 ttl=57 time=12.3 ms"));
        assertNull(LinuxNet.parsePing("1 packets transmitted, 0 received, 100% packet loss, time 0ms".replace("time 0ms", "")));
        assertNull(LinuxNet.parsePing("1 packets transmitted, 0 received, 100% packet loss, time 0ms"));
    }
}
