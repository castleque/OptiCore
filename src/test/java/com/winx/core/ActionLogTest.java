package com.winx.core;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** The log of actions: lines are added to the end and read from there. */
class ActionLogTest {

    @TempDir
    Path dir;

    @Test
    void appendsAndReadsLastLines() {
        ActionLog log = new ActionLog(dir.resolve("actions.log"));
        assertTrue(log.readLast(10).isEmpty());

        List<String> seen = new ArrayList<>();
        log.addListener(seen::add);
        for (int i = 1; i <= 5; i++) log.append("sorter", "line " + i);

        List<String> last = log.readLast(2);
        assertEquals(2, last.size());
        assertTrue(last.get(0).endsWith("line 4"));
        assertTrue(last.get(1).contains("SORTER"));
        assertEquals(5, seen.size());
    }
}
