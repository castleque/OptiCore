package com.winx.core;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** Giving the memory back loses nothing: the program goes on as before. */
class MemoryTrimTest {

    @Test
    void nothingIsLost() {
        byte[] kept = new byte[8 << 20];
        kept[kept.length - 1] = 42;
        MemoryTrim.now();
        assertEquals(42, kept[kept.length - 1]);
        assertTrue(MemoryTrim.HIDDEN.lessThan(MemoryTrim.AWAY));
    }
}
