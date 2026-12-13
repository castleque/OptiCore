package com.winx.tools.sorter.logic;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Locale;

import static com.winx.core.L.folder;

/**
 * Where a file was downloaded from. Browsers on Windows attach a small hidden stream
 * {@code file:Zone.Identifier} ("mark of the web") with the page and the file address.
 * Reading it changes nothing.
 */
public final class DownloadSource {

    /** Folder name for files with no known site. */
    public static final String UNKNOWN = folder("Без сайта");

    private static final int MAX_BYTES = 8192;

    private DownloadSource() {}

    /** Site of a downloaded file, e.g. "github.com", or null. */
    public static String site(Path file) {
        if (com.winx.core.Os.LINUX) return linuxSite(file);
        // java.nio rejects ':' in paths; java.io opens the alternate data stream fine
        File stream = new File(file.toString() + ":Zone.Identifier");
        try (InputStream in = new FileInputStream(stream)) {
            byte[] bytes = in.readNBytes(MAX_BYTES);
            return siteFrom(decode(bytes));
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    /** Browsers on Linux write the same into extended attributes of the file. */
    private static String linuxSite(Path file) {
        for (String name : new String[]{"xdg.referrer.url", "xdg.origin.url"}) {
            try {
                var view = java.nio.file.Files.getFileAttributeView(file, java.nio.file.attribute.UserDefinedFileAttributeView.class);
                if (view == null || !view.list().contains(name)) continue;
                java.nio.ByteBuffer b = java.nio.ByteBuffer.allocate(Math.min(MAX_BYTES, view.size(name)));
                view.read(name, b);
                String site = hostOf(new String(b.array(), 0, b.position(), StandardCharsets.UTF_8).strip());
                if (site != null) return site;
            } catch (IOException | RuntimeException e) {
                return null; // the disk has no such attributes
            }
        }
        return null;
    }

    /**
     * Picks the site from Zone.Identifier text. The page the link was on (ReferrerUrl) is
     * more telling than the file server (HostUrl): "github.com", not "objects.githubusercontent.com".
     */
    static String siteFrom(String zoneIdentifier) {
        String referrer = null;
        String host = null;
        for (String line : zoneIdentifier.split("\\R")) {
            int eq = line.indexOf('=');
            if (eq < 0) continue;
            String key = line.substring(0, eq).trim();
            String value = line.substring(eq + 1).trim();
            if (key.equalsIgnoreCase("ReferrerUrl")) referrer = hostOf(value);
            else if (key.equalsIgnoreCase("HostUrl")) host = hostOf(value);
        }
        return referrer != null ? referrer : host;
    }

    /** "https://www.Example.com/a?b" → "example.com"; null for about:, blob: and junk. */
    static String hostOf(String url) {
        try {
            URI uri = new URI(url);
            String scheme = uri.getScheme();
            if (scheme == null || !(scheme.equalsIgnoreCase("http") || scheme.equalsIgnoreCase("https"))) return null;
            String h = uri.getHost();
            if (h == null || h.isBlank()) return null;
            h = h.toLowerCase(Locale.ROOT);
            if (h.startsWith("www.")) h = h.substring(4);
            return h.matches("[a-z0-9.-]+") ? h : null;
        } catch (Exception e) {
            return null;
        }
    }

    /** The stream is usually ANSI/UTF-8; some tools write UTF-16 with a BOM. */
    private static String decode(byte[] b) {
        if (b.length >= 2 && (b[0] & 0xFF) == 0xFF && (b[1] & 0xFF) == 0xFE) {
            return new String(b, 2, b.length - 2, StandardCharsets.UTF_16LE);
        }
        return new String(b, StandardCharsets.UTF_8);
    }
}
