package com.winx.tools.cleaner.logic;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class BitLockerTest {

    @Test
    void statesFromExplorer() {
        assertEquals(BitLocker.State.ON, BitLocker.parse("1\r\n"));
        assertEquals(BitLocker.State.OFF, BitLocker.parse("2"));
        assertEquals(BitLocker.State.DECRYPTING, BitLocker.parse("4"));
        assertEquals(BitLocker.State.WAITING, BitLocker.parse("8"));
        assertEquals(BitLocker.State.NONE, BitLocker.parse(""));
        assertNull(BitLocker.parse(null));
        assertNull(BitLocker.parse("error"));
        assertTrue(BitLocker.State.WAITING.canTurnOff());
        assertFalse(BitLocker.State.DECRYPTING.canTurnOff());
        assertFalse(BitLocker.State.OFF.canTurnOff());
    }

    @Test
    void turningOffDecryptsTheSystemDriveOnly() {
        var c = BitLocker.offCommands();
        assertTrue(c.get(0).matches("manage-bde -off [A-Z]:"), c.get(0));
        assertTrue(c.get(1).contains("PreventDeviceEncryption"));
    }
}
