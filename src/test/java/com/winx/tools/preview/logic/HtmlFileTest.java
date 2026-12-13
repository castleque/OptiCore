package com.winx.tools.preview.logic;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** The internal address of a page gives what the page needs and nothing else. */
class HtmlFileTest {

    @TempDir Path dir;

    private Path page(String text, Charset c) throws IOException {
        Files.createDirectories(dir.resolve("сайт 1"));
        return Files.write(dir.resolve("сайт 1/моя #1 страница.html"), text.getBytes(c));
    }

    private static HttpResponse<byte[]> get(String address) throws Exception {
        return HttpClient.newHttpClient().send(HttpRequest.newBuilder(URI.create(address)).build(), HttpResponse.BodyHandlers.ofByteArray());
    }

    @Test
    void thePageAndItsPicturesAreGiven() throws Exception {
        Path p = page("<p>Привет", StandardCharsets.UTF_8);
        Files.write(dir.resolve("a b.png"), new byte[]{1, 2, 3});
        Files.writeString(dir.resolve("пароли.txt"), "secret");
        Files.writeString(dir.resolve("other.json"), "{}");
        Files.writeString(dir.resolve("сайт 1/level.json"), "{}");
        try (HtmlFile f = new HtmlFile(p)) {
            assertArrayEquals(Files.readAllBytes(p), get(f.address()).body());
            assertEquals("text/html; charset=UTF-8", get(f.address()).headers().firstValue("content-type").orElse(""));
            URI here = URI.create(f.address());
            assertArrayEquals(new byte[]{1, 2, 3}, get(here.resolve("../a%20b.png").toString()).body());
            assertEquals(404, get(here.resolve("../%D0%BF%D0%B0%D1%80%D0%BE%D0%BB%D0%B8.txt").toString()).statusCode(), "not a web file");
            assertEquals(200, get(here.resolve("level.json").toString()).statusCode());
            assertEquals(404, get(here.resolve("../other.json").toString()).statusCode(), "data from another folder");
            assertEquals(404, get(here.resolve("/a%20b.png").toString()).statusCode(), "without the secret part");
        }
    }

    @Test
    void aClosedPageIsNotGiven() throws Exception {
        HtmlFile f = new HtmlFile(page("x", StandardCharsets.UTF_8));
        assertEquals(200, get(f.address()).statusCode());
        f.close();
        assertEquals(404, get(f.address()).statusCode());
    }

    @Test
    void otherComputersAndDisksAreNotReached() throws Exception {
        try (HtmlFile f = new HtmlFile(page("x", StandardCharsets.UTF_8))) {
            String start = URI.create(f.address()).getPath().replaceFirst("^(/[^/]+/).*", "$1");
            for (String s : List.of("//server/share/a.png", "\\\\server\\share\\a.png", "Z:/a.png", "Z:\\a.png", "../../a.png", "a.png:b.png", "")) {
                assertNull(HtmlFile.find(start + s), s);
            }
        }
    }

    @Test
    void theEncodingIsGuessedWhenThePageIsSilent() throws IOException {
        assertEquals("", HtmlFile.charset(page("<meta charset=utf-8><p>Привет", StandardCharsets.UTF_8)));
        assertEquals("", HtmlFile.charset(page("<META content='text/html; charset=windows-1251'><p>Привет", Charset.forName("windows-1251"))));
        assertEquals("; charset=UTF-8", HtmlFile.charset(page("<p>Привет", StandardCharsets.UTF_8)));
        assertEquals("; charset=windows-1251", HtmlFile.charset(page("<p>Привет", Charset.forName("windows-1251"))));
    }

    @Test
    void scriptsAreNoticed() {
        assertTrue(HtmlFile.hasScripts(List.of("<p>", "<SCRIPT src=a.js>")));
        assertTrue(HtmlFile.hasScripts(List.of("<img src=x onerror=alert(1)>")));
        assertFalse(HtmlFile.hasScripts(List.of("<p>The description of one thing</p>", "<a href='a.html'>")));
    }

    @Test
    void linksGoWhereTheyMay() throws IOException {
        try (HtmlFile f = new HtmlFile(page("x", StandardCharsets.UTF_8))) {
            URI here = URI.create(f.address());
            assertEquals(HtmlFile.Link.BROWSER, f.link("https://example.com"));
            assertEquals(HtmlFile.Link.INSIDE, f.link(f.address() + "#part"));
            assertEquals(HtmlFile.Link.INSIDE, f.link(here.resolve("b.htm").toString()));
            for (String s : new String[]{null, "", "javascript:alert(1)", "mailto:a@b.c", "ms-settings:", "file:///C:/Windows/System32/calc.exe",
                    "file://server/share/a.html", here.resolve("setup.exe").toString()}) {
                assertEquals(HtmlFile.Link.NOTHING, f.link(s), s);
            }
        }
    }
}
