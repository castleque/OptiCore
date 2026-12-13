package com.winx.tools;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** The list of tools keeps its order and does not take the same id twice. */
class ToolRegistryTest {

    @Test
    void keepsOrderAndRejectsDuplicates() {
        ToolRegistry r = new ToolRegistry()
                .register(new PlaceholderTool("a", "A", "A", "a", 2))
                .register(new PlaceholderTool("b", "B", "B", "b", 3));

        assertEquals("a", r.all().get(0).id());
        assertEquals("b", r.all().get(1).id());
        assertTrue(r.find("b").isPresent());
        assertTrue(r.find("zzz").isEmpty());
        assertThrows(IllegalArgumentException.class, () -> r.register(new PlaceholderTool("a", "A", "A", "a", 2)));
    }
}
