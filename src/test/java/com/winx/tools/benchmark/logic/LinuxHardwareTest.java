package com.winx.tools.benchmark.logic;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Disks and the power mode as Linux tells them. */
class LinuxHardwareTest {

    @Test
    void disksFromLsblk() {
        List<HardwareReport.Disk> d = HardwareReport.parseLsblk("""
                {"blockdevices": [
                  {"name":"loop0","model":null,"size":100,"rota":false,"tran":null,"type":"loop","mountpoint":"/snap/x"},
                  {"name":"sda","model":"WDC WD10 ","size":1000204886016,"rota":true,"tran":"sata","type":"disk","mountpoint":null},
                  {"name":"nvme0n1","model":"Samsung 980","size":500107862016,"rota":false,"tran":"nvme","type":"disk","mountpoint":null,
                   "children":[{"name":"nvme0n1p2","model":null,"size":5,"rota":false,"tran":"nvme","type":"part","mountpoint":null,
                     "children":[{"name":"root","size":5,"type":"crypt","mountpoint":"/"}]}]}]}""");
        assertEquals(2, d.size());
        assertEquals("WDC WD10", d.get(0).name());
        assertTrue(d.get(0).kind().contains("HDD"));
        assertFalse(d.get(0).system());
        assertTrue(d.get(1).kind().contains("SSD"));
        assertTrue(d.get(1).system());
        assertEquals(List.of(), HardwareReport.parseLsblk(""));
    }

    @Test
    void powerMode() {
        assertEquals(PowerInfo.Mode.EFFICIENCY, PowerInfo.linuxMode("power-saver\n"));
        assertEquals(PowerInfo.Mode.BALANCED, PowerInfo.linuxMode("balanced"));
        assertEquals(PowerInfo.Mode.PERFORMANCE, PowerInfo.linuxMode("performance"));
        assertNull(PowerInfo.linuxMode("?"));
    }
}
