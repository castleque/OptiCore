package com.winx.tools.transfer;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What the phone may open on the computer. */
class LinkTest {

    @ParameterizedTest
    @ValueSource(strings = {"https://example.com", "HTTP://example.com/a?b=c&d=%20#e", "https://пример.рф/путь", "http://192.168.1.5:8080/"})
    void webAddressesOpen(String s) {
        assertTrue(TransferTool.isLink(s));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "calc.exe", "file:///C:/Windows/System32/calc.exe", "ms-settings:", "C:\\a.bat", "https://", "https://a b",
            "see https://example.com", "https://example.com\ncalc.exe", "https://example.com\" /x", "javascript:alert(1)", "\\\\server\\share"})
    void nothingElseDoes(String s) {
        assertFalse(TransferTool.isLink(s));
    }
}
