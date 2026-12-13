package com.winx.tools.network.logic;

import com.winx.core.Settings;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.SocketTimeoutException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Who is to blame for a bad connection, and reading the answers of netsh in two languages. */
class NetDiagnoseTest {

    // ------------------------------------------------------------ Wi-Fi and server

    static final String NETSH_RU = """

            В системе 1 интерфейс:

                Имя                    : Беспроводная сеть
                Описание               : Intel(R) Wi-Fi 6 AX200 160MHz
                Состояние              : Подключено
                SSID                   : Redmi 9C NFC
                Диапазон               : 2,4 ГГц
                Канал                  : 13
                Тип радио              : 802.11n
                Скорость приема (Мбит/с)    : 65
                Скорость передачи (Мбит/с) : 72.2
                Сигнал                 : 90%
                Rssi                   : -44
            """;

    static final String NETSH_EN = """
            There is 2 interfaces on the system:

                Name                   : Wi-Fi 2
                State                  : disconnected

                Name                   : Wi-Fi
                State                  : connected
                SSID                   : Home_5G
                Band                   : 5 GHz
                Radio type             : 802.11ax
                Channel                : 44
                Receive rate (Mbps)    : 1201
                Transmit rate (Mbps)   : 960
                Signal                 : 38%
            """;

    @Test
    void wifiFromRussianNetsh() {
        WifiInfo w = WifiInfo.parse(NETSH_RU);
        assertNotNull(w);
        assertEquals("Redmi 9C NFC", w.ssid());
        assertEquals(90, w.signalPct());
        assertEquals(-44, w.rssi());
        assertEquals(2.4, w.bandGhz());
        assertEquals("2,4 ГГц", w.bandLabel());
        assertEquals(13, w.channel());
        assertEquals(65, w.rxMbps());
        assertEquals(72.2, w.txMbps());
        assertFalse(w.weak());
    }

    @Test
    void wifiFromEnglishNetshSkipsDisconnected() {
        WifiInfo w = WifiInfo.parse(NETSH_EN);
        assertEquals("Home_5G", w.ssid());
        assertEquals(5.0, w.bandGhz());
        assertEquals("5 ГГц", w.bandLabel());
        assertNull(w.rssi());
        assertTrue(w.weak(), "38% is weak");
    }

    @Test
    void noWifi() {
        assertNull(WifiInfo.parse("На системе нет беспроводного интерфейса."));
        assertNull(WifiInfo.parse("    Имя : Wi-Fi\n    Состояние : Отключено\n"));
    }

    @Test
    void netshOutputInOemCodePage() throws Exception {
        byte[] oem = NETSH_RU.getBytes("IBM866");
        assertEquals(NETSH_RU, WifiInfo.decode(oem));
        assertEquals(NETSH_RU, WifiInfo.decode(NETSH_RU.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
    }

    @Test
    void serverFromTrace() {
        ServerPlace p = ServerPlace.parse("fl=1\nh=speed.cloudflare.com\nip=203.0.113.9\ncolo=WAW\nloc=KG\n");
        assertEquals("Варшава, Польша (WAW)", p.label());
        assertEquals("дата-центр Cloudflare: Варшава, Польша (WAW)", p.fullLabel());
        assertNull(p.country(), "the country guessed from the IP is not kept: for mobile internet it is often wrong");
        assertEquals("код XYZ", ServerPlace.parse("colo=XYZ\nloc=RU").label());
        assertNull(ServerPlace.parse("h=x\nloc=RU"));
    }

    // ------------------------------------------------------------ verdict

    static final WifiInfo GOOD_WIFI = new WifiInfo("home", 90, -45, 5.0, 36, "802.11ax", 866.0, 866.0);
    static final WifiInfo WEAK_WIFI = new WifiInfo("home", 30, -78, 2.4, 6, "802.11n", 24.0, 24.0);

    static LocalLink link(WifiInfo w, Double routerMs, double loss) {
        return new LocalLink(w, "192.168.1.1", routerMs, 1, loss, false);
    }

    @Test
    void allGood() {
        Diagnosis.Verdict v = Diagnosis.judge(link(GOOD_WIFI, 2.0, 0), 20.0, 3, 0, ServerPlace.parse("colo=DME\nloc=RU"));
        assertEquals(Diagnosis.Where.OK, v.where());
        assertTrue(v.advice().isEmpty(), "5 GHz already: nothing to advise");
    }

    @Test
    void weakWifiIsBlamedFirst() {
        Diagnosis.Verdict v = Diagnosis.judge(link(WEAK_WIFI, 40.0, 5), 90.0, 40, 5, null);
        assertEquals(Diagnosis.Where.WIFI, v.where());
        assertTrue(v.advice().stream().anyMatch(a -> a.contains("5 ГГц")), "2.4 GHz → suggest 5 GHz");
        assertTrue(v.notes().stream().anyMatch(n -> n.contains("24 Мбит/с")), "slow link rate is mentioned");
    }

    @Test
    void slowRouterOnCableIsLocal() {
        Diagnosis.Verdict v = Diagnosis.judge(link(null, 30.0, 0), 60.0, 5, 0, null);
        assertEquals(Diagnosis.Where.LOCAL, v.where());
    }

    @Test
    void fastRouterSlowInternetIsTheProvider() {
        Diagnosis.Verdict v = Diagnosis.judge(link(GOOD_WIFI, 2.0, 0), 180.0, 10, 0, ServerPlace.parse("colo=WAW\nloc=KG"));
        assertEquals(Diagnosis.Where.PROVIDER, v.where());
        assertTrue(v.notes().stream().anyMatch(n -> n.contains("в городе Варшава")), "distant server explains the ping");
        assertTrue(v.facts().stream().anyMatch(f -> f.contains("а не ваше местоположение")));
        assertTrue(v.facts().stream().noneMatch(f -> f.contains("Кыргызстан") || f.contains("по IP")), "no guessed user country");
    }

    @Test
    void phoneHotspot() {
        LocalLink l = new LocalLink(GOOD_WIFI, "192.168.43.1", 3.0, 1, 0, LocalNet.hotspot("192.168.43.1"));
        assertTrue(l.hotspot());
        assertEquals(Diagnosis.Where.MOBILE, Diagnosis.judge(l, 400.0, 90, 0, null).where());
    }

    @Test
    void routerWorksButNoInternet() {
        assertEquals(Diagnosis.Where.NO_INTERNET, Diagnosis.judge(link(GOOD_WIFI, 2.0, 0), null, 0, 100, null).where());
    }

    @Test
    void notConnected() {
        LocalLink none = new LocalLink(null, null, null, 0, 100, false);
        assertEquals(Diagnosis.Where.NO_NETWORK, Diagnosis.judge(none, null, 0, 100, null).where());
    }

    @Test
    void routerThatIgnoresPingIsNotAnError() {
        Diagnosis.Verdict v = Diagnosis.judge(link(GOOD_WIFI, null, 100), 25.0, 3, 0, null);
        assertEquals(Diagnosis.Where.OK, v.where());
        assertTrue(v.facts().stream().anyMatch(f -> f.contains("не обязательно ошибка")));
    }

    @Test
    void oldResultsHaveNoDiagnosisData() {
        NetResult old = new NetResult("2026-12-11T10:00:00Z", 90.0, 40.0, 18, 2, 0, 25.0, "Ethernet", "s");
        assertNull(old.place());
        assertNull(old.local());
        assertEquals(Diagnosis.Where.OK, old.diagnosis().where());
    }

    // ------------------------------------------------------------ DNS

    @Test
    void dnsPacketIsBuiltByTheRules() {
        byte[] q = DnsQuery.build(0x1234, "vk.com");
        assertEquals(0x12, q[0]);
        assertEquals(0x34, q[1]);
        assertEquals(0x01, q[2], "recursion desired");
        assertEquals(1, q[5], "one question");
        assertEquals(2, q[12]);
        assertEquals('v', q[13]);
        assertEquals(3, q[15]);
        assertEquals(0, q[19], "end of name");
        assertEquals(12 + 1 + 2 + 1 + 3 + 1 + 4, q.length);
        assertThrows(IllegalArgumentException.class, () -> DnsQuery.build(1, "bad..name"));
    }

    @Test
    void dnsAnswerMustMatchTheQuestion() {
        byte[] answer = {0x12, 0x34, (byte) 0x81, (byte) 0x80, 0, 1, 0, 1, 0, 0, 0, 0};
        assertEquals(0, DnsQuery.check(answer, 12, 0x1234));
        assertEquals(-1, DnsQuery.check(answer, 12, 0x1235), "someone else's id");
        answer[2] = 0x01;
        assertEquals(-1, DnsQuery.check(answer, 12, 0x1234), "a question, not an answer");
        assertEquals(-1, DnsQuery.check(answer, 5, 0x1234));
    }

    @Test
    void dnsAgainstALocalServer() throws Exception {
        try (DatagramSocket server = new DatagramSocket(0, InetAddress.getLoopbackAddress())) {
            Thread t = new Thread(() -> {
                try {
                    byte[] buf = new byte[512];
                    DatagramPacket p = new DatagramPacket(buf, buf.length);
                    server.receive(p);
                    byte[] stray = {9, 9, (byte) 0x81, (byte) 0x80, 0, 1, 0, 0, 0, 0, 0, 0};
                    server.send(new DatagramPacket(stray, stray.length, p.getSocketAddress())); // must be ignored
                    byte[] reply = java.util.Arrays.copyOf(buf, p.getLength());
                    reply[2] = (byte) 0x81;
                    reply[3] = (byte) 0x83; // NXDOMAIN still counts as an answer
                    server.send(new DatagramPacket(reply, reply.length, p.getSocketAddress()));
                } catch (Exception ignored) {
                }
            });
            t.start();
            double ms = DnsQuery.ask(InetAddress.getLoopbackAddress(), server.getLocalPort(), "nothing.example", 2000);
            assertTrue(ms >= 0 && ms < 2000);
        }
        try (DatagramSocket silent = new DatagramSocket(0, InetAddress.getLoopbackAddress())) {
            long start = System.nanoTime();
            assertThrows(SocketTimeoutException.class,
                    () -> DnsQuery.ask(InetAddress.getLoopbackAddress(), silent.getLocalPort(), "x.example", 300));
            assertTrue((System.nanoTime() - start) / 1_000_000 < 1500);
        }
    }

    private static DnsBench.Row row(String name, boolean current, Double ms, int failed) {
        return new DnsBench.Row(new DnsBench.Server(name, "1.2.3.4", "1.2.3.5", ""), current, ms, ms, ms, failed, 24);
    }

    @Test
    void dnsAdvice() {
        DnsBench.Result r = DnsBench.summarize(List.of(row("Провайдер", true, 120.0, 0), row("Quad9", false, 40.0, 0),
                row("Flaky", false, 10.0, 8)));
        assertEquals("Quad9", r.best().server().name(), "a server that misses a third of answers is not the best");
        assertEquals("Flaky", r.rows().get(r.rows().size() - 1).server().name());
        assertTrue(r.advice().startsWith("Quad9 отвечает за 40 ms"));
        assertTrue(DnsBench.summarize(List.of(row("Cur", true, 44.0, 0), row("Quad9", false, 40.0, 0))).advice().contains("почти такой же"));
        assertTrue(DnsBench.summarize(List.of(row("Cur", true, 30.0, 0), row("Quad9", false, 40.0, 0))).advice().contains("самый быстрый"));
        assertNull(DnsBench.summarize(List.of(row("Cur", true, null, 24))).best());
    }

    @Test
    void dnsCommandsForTheAdapter() {
        DnsBench.Server cf = DnsBench.PUBLIC.get(0);
        String set = NetFixes.dnsCommand("Беспроводная сеть", cf);
        assertTrue(set.startsWith("netsh interface ipv4 set dnsservers name=\"Беспроводная сеть\" source=static address=1.1.1.1"));
        assertTrue(set.contains("add dnsservers name=\"Беспроводная сеть\" address=1.0.0.1 index=2"));
        assertTrue(set.endsWith("ipconfig /flushdns"));
        assertTrue(NetFixes.dnsCommand("Ethernet", null).contains("source=dhcp"));
        assertThrows(IllegalArgumentException.class, () -> NetFixes.dnsCommand("x\" & del *", cf), "no command injection");
        assertThrows(IllegalArgumentException.class, () -> NetFixes.dnsCommand(null, cf));
        assertThrows(IllegalArgumentException.class,
                () -> NetFixes.dnsCommand("Ethernet", new DnsBench.Server("bad", "1.1.1.1 & calc", null, "")));
    }

    // ------------------------------------------------------------ monitor

    private static ConnectionMonitor.Sample s(double sec, Double net, Double router) {
        return new ConnectionMonitor.Sample(sec, net, router);
    }

    @Test
    void monitorFindsDropsAndWhoseFault() {
        List<ConnectionMonitor.Sample> list = new ArrayList<>();
        int sec = 0;
        for (int i = 0; i < 20; i++) list.add(s(++sec, 50.0, 2.0));
        for (int i = 0; i < 3; i++) list.add(s(++sec, null, null)); // home: router silent too
        for (int i = 0; i < 10; i++) list.add(s(++sec, 50.0, 2.0));
        list.add(s(++sec, null, 2.0)); // one lost answer: not a drop
        for (int i = 0; i < 10; i++) list.add(s(++sec, 50.0, 2.0));
        for (int i = 0; i < 4; i++) list.add(s(++sec, null, 2.0)); // provider: router fine
        list.add(s(++sec, 400.0, 2.0)); // spike
        ConnectionMonitor.Result r = ConnectionMonitor.summarize(list, true, "Wi-Fi", false);
        assertEquals(2, r.outages().size());
        assertTrue(r.outages().get(0).routerToo());
        assertFalse(r.outages().get(1).routerToo());
        assertEquals(4, r.longestOutageSec(), 1.01);
        assertEquals(8, r.lost());
        assertEquals(1, r.spikes());
        assertEquals(50, r.medianMs());
        assertEquals(400, r.maxMs());
    }

    @Test
    void spikesNeedAWarmUpAndABigJump() {
        ConnectionMonitor.Spikes sp = new ConnectionMonitor.Spikes();
        assertFalse(sp.offer(500), "no usual ping yet");
        for (int i = 0; i < 10; i++) sp.offer(100);
        assertEquals(100, sp.median());
        assertFalse(sp.offer(170), "below twice the usual");
        assertTrue(sp.offer(210));
        assertEquals(130, ConnectionMonitor.spikeLimit(50), 1e-9, "50 ms: +80 rules");
        assertEquals(1000, ConnectionMonitor.spikeLimit(500), 1e-9, "500 ms: twice rules");
    }

    @Test
    void monitorWithAFakeServerStopsWhenAsked() throws Exception {
        com.winx.core.CancellationToken t = new com.winx.core.CancellationToken();
        List<ConnectionMonitor.Sample> got = new ArrayList<>();
        SpeedTestBackend fake = new NetworkTest.FakeBackend(5, 10, false, new int[1]);
        ConnectionMonitor.Result r = ConnectionMonitor.run(fake, null, 0, "Ethernet", t, smp -> {
            got.add(smp);
            if (got.size() == 3) t.cancel();
        });
        assertEquals(3, r.sent());
        assertTrue(r.stoppedByUser());
        assertNull(r.routerLossPct(), "no router to ping");
        assertEquals(0, r.lost());
    }

    // ------------------------------------------------------------ history and stats

    @Test
    void historyStatsByDayPart() {
        List<NetResult> rs = new ArrayList<>();
        rs.add(at("2026-12-08T09:00:00Z", 100));
        rs.add(at("2026-12-09T10:00:00Z", 100));
        rs.add(at("2026-12-08T20:00:00Z", 40));
        rs.add(at("2026-12-09T21:00:00Z", 60));
        NetStats.Summary s = NetStats.summarize(rs, ZoneOffset.UTC);
        assertEquals(75, s.all().downMbps(), 1e-9);
        assertEquals(100, s.bestDown());
        assertEquals(40, s.worstDown());
        assertEquals(2, s.byDayPart().get(NetStats.DayPart.EVENING).count());
        assertEquals("Загрузка вечером в среднем на 50% ниже, чем утром: похоже, сеть провайдера в это время перегружена.", s.conclusion());
        assertNull(NetStats.summarize(rs.subList(0, 3), ZoneOffset.UTC).conclusion(), "one evening test is not enough");
        assertEquals(NetStats.DayPart.NIGHT, NetStats.DayPart.of(3));
        assertEquals(-50, NetStats.changePct(50.0, 100.0), 1e-9);
        assertNull(NetStats.changePct(null, 100.0));
    }

    @Test
    void cableVersusWifi() {
        List<NetResult> rs = List.of(conn(100, "Ethernet"), conn(100, "Ethernet"), conn(30, "Wi-Fi"), conn(30, "Wi-Fi"));
        assertTrue(NetStats.summarize(rs, ZoneId.of("UTC")).conclusion().startsWith("По кабелю загрузка в среднем в 3,3 раза выше"));
    }

    private static NetResult at(String time, double down) {
        return new NetResult(time, down, 10.0, 20, 2, 0, null, "Wi-Fi", "s");
    }

    private static NetResult conn(double down, String c) {
        return new NetResult("2026-12-08T12:00:00Z", down, 10.0, 20, 2, 0, null, c, "s");
    }

    @Test
    void historyKeepsMonitorsAndNewFields(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("history.json");
        Files.writeString(file, "{\"benchmark\":[]}");
        NetHistory h = new NetHistory(file);
        NetResult r = new NetResult("2026-12-11T10:00:00Z", 2.9, 2.8, 111, 28, 0, null, "Wi-Fi", "s", null,
                ServerPlace.parse("colo=WAW\nloc=KG"), new LocalLink(GOOD_WIFI, "192.168.43.1", 2.4, 1, 0, true));
        h.add(r);
        h.addMonitor(ConnectionMonitor.summarize(List.of(s(1, 50.0, 2.0), s(2, null, null), s(3, null, null), s(4, 50.0, 2.0)),
                true, "Wi-Fi", true));
        NetHistory again = new NetHistory(file);
        NetResult back = again.latest().orElseThrow();
        assertEquals("WAW", back.place().colo());
        assertEquals(90, back.local().wifi().signalPct());
        assertEquals(Diagnosis.Where.MOBILE, back.diagnosis().where());
        assertEquals(1, again.monitors().size());
        assertEquals(1, again.monitors().get(0).outages().size());
        assertTrue(Files.readString(file).contains("\"benchmark\""), "other tools untouched");
        assertFalse(Files.readString(file).contains("203.0.113"), "no IP address is stored");
    }

    // ------------------------------------------------------------ sites and settings

    @Test
    void ownSiteAddress() {
        assertEquals("https://example.com/", ServiceCheck.custom("example.com").url());
        assertEquals("example.com", ServiceCheck.custom(" https://example.com/page?x=1 ").name());
        assertEquals("http://test.ru/", ServiceCheck.custom("http://test.ru").url());
        assertNull(ServiceCheck.custom(""));
        assertNull(ServiceCheck.custom("not a site"));
        assertNull(ServiceCheck.custom("localhost"));
    }

    @Test
    void networkSettingsAreKeptInRange() {
        Settings s = new Settings();
        s.network.monitorMinutes = 7;
        s.network.customSite = null;
        s.normalized();
        assertEquals(5, s.network.monitorMinutes);
        assertEquals("", s.network.customSite);
        s.network.monitorMinutes = 0;
        s.normalized();
        assertEquals(0, s.network.monitorMinutes, "until stopped is allowed");
    }

    @Test
    void routerThatIgnoresPingsIsNotBlamed() {
        List<ConnectionMonitor.Sample> list = new ArrayList<>();
        for (int i = 1; i <= 40; i++) list.add(s(i, i > 20 && i < 26 ? null : 50.0, null));
        ConnectionMonitor.Result r = ConnectionMonitor.summarize(list, true, "Wi-Fi", false);
        assertEquals(1, r.outages().size());
        assertFalse(r.outages().get(0).routerToo());
        assertNull(r.routerLossPct());

        list.replaceAll(x -> s(x.sec(), null, null)); // nothing answers at all: Wi-Fi is off
        assertTrue(ConnectionMonitor.summarize(list, true, "Wi-Fi", false).outages().get(0).routerToo());
    }

    @Test
    void manualDnsAddresses() {
        assertEquals(List.of("1.1.1.1", "1.0.0.1"), LocalNet.addresses("1.1.1.1,1.0.0.1"));
        assertEquals(List.of("9.9.9.9"), LocalNet.addresses("9.9.9.9 & calc"));
        assertEquals(List.of(), LocalNet.addresses(""));
        assertEquals(List.of(), LocalNet.addresses(null));
        assertEquals(List.of(), LocalNet.manualDns("no such adapter"));
    }
}
