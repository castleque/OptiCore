package com.winx.core;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** A laptop or a desktop, and the name of the model without the placeholders of makers. */
class DeviceTypeTest {

    @Test
    void chassisCodes() {
        assertEquals(DeviceType.LAPTOP, DeviceType.ofChassis(10));  // notebook — this Firebat
        assertEquals(DeviceType.LAPTOP, DeviceType.ofChassis(9));
        assertEquals(DeviceType.LAPTOP, DeviceType.ofChassis(31)); // convertible
        assertEquals(DeviceType.DESKTOP, DeviceType.ofChassis(3));
        assertEquals(DeviceType.DESKTOP, DeviceType.ofChassis(7));  // tower
        assertEquals(DeviceType.ALL_IN_ONE, DeviceType.ofChassis(13));
        assertEquals(DeviceType.MINI_PC, DeviceType.ofChassis(35));
        assertEquals(DeviceType.TABLET, DeviceType.ofChassis(30));
        assertEquals(DeviceType.UNKNOWN, DeviceType.ofChassis(1));  // "Other"
        assertEquals(DeviceType.UNKNOWN, DeviceType.ofChassis(2));  // "Unknown"
    }

    @Test
    void chassisFirstThenRoleThenBattery() {
        assertEquals(DeviceType.DESKTOP, DeviceType.decide(new int[]{3}, 2, true));       // case wins over role and UPS
        assertEquals(DeviceType.LAPTOP, DeviceType.decide(new int[]{1, 10}, 1, false));   // first meaningful code
        assertEquals(DeviceType.LAPTOP, DeviceType.decide(new int[]{2}, 2, false));       // role when the case says nothing
        assertEquals(DeviceType.DESKTOP, DeviceType.decide(new int[0], 3, false));        // workstation
        assertEquals(DeviceType.LAPTOP, DeviceType.decide(null, 0, true));                // only a battery
        assertEquals(DeviceType.UNKNOWN, DeviceType.decide(new int[0], 0, false));
    }

    @Test
    void modelSkipsPlaceholdersAndRepeatedMaker() {
        assertEquals("Firebat Computer Huan 16B Air", DeviceType.model("Firebat Computer", "Huan 16B Air"));
        assertEquals("LENOVO 82JW", DeviceType.model("LENOVO", "82JW"));
        assertEquals("ASUS TUF Gaming", DeviceType.model("ASUS", "ASUS TUF Gaming"));
        assertEquals("", DeviceType.model("System manufacturer", "System Product Name"));
        assertEquals("", DeviceType.model("To Be Filled By O.E.M.", "To Be Filled By O.E.M."));
        assertEquals("Настольный ПК", DeviceType.describe(DeviceType.DESKTOP, null, "Default string"));
        assertEquals("Ноутбук · HP 15s", DeviceType.describe(DeviceType.LAPTOP, "HP", "15s"));
    }

    @Test
    void portable() {
        assertTrue(DeviceType.LAPTOP.portable());
        assertTrue(DeviceType.TABLET.portable());
        assertFalse(DeviceType.DESKTOP.portable());
        assertFalse(DeviceType.MINI_PC.portable());
    }
}
