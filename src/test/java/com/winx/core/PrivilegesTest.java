package com.winx.core;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class PrivilegesTest {

    @Test
    void quotesWindowsArguments() {
        assertEquals("-Xmx512m", Privileges.quote("-Xmx512m"));
        assertEquals("\"C:\\Program Files\\x\"", Privileges.quote("C:\\Program Files\\x"));
        assertEquals("\"a\\\"b\"", Privileges.quote("a\"b"));
        assertEquals("\"C:\\dir with space\\\\\"", Privileges.quote("C:\\dir with space\\"));
        assertEquals("\"\"", Privileges.quote(""));
    }
}
