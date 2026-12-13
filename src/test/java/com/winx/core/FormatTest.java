package com.winx.core;

import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Sizes, durations and percents as the user sees them. */
class FormatTest {

    @Test
    void bytes() {
        assertEquals("0 B", Format.bytes(0));
        assertEquals("1023 B", Format.bytes(1023));
        assertEquals("1.0 KB", Format.bytes(1024));
        assertEquals("1.5 KB", Format.bytes(1536));
        assertEquals("1.8 GB", Format.bytes(1_932_735_283L));
        assertEquals("—", Format.bytes(-1));
    }

    @Test
    void duration() {
        assertEquals("00:00", Format.duration(Duration.ZERO));
        assertEquals("01:15", Format.duration(Duration.ofSeconds(75)));
        assertEquals("1:02:05", Format.duration(Duration.ofSeconds(3725)));
    }

    @Test
    void percentAndBar() {
        assertEquals("52%", Format.percent(0.523));
        assertEquals("100%", Format.percent(1.7));
        assertEquals("[█████░░░░░]", Format.blockBar(0.5, 10));
        assertEquals("[░░░░░░░░░░]", Format.blockBar(Double.NaN, 10));
    }
}
