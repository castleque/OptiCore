package com.winx.tools.preview.logic;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Pattern;

/**
 * A web page on the disk and the files around it, given to the preview over an address that works only
 * inside this computer. Opened directly, a page could read any file here and could reach folders of other
 * computers; this way it gets only pictures, styles and the like from its own disk.
 */
public final class HtmlFile implements AutoCloseable {

    private static final Pattern CHARSET = Pattern.compile("(?i)<meta[^>]+charset|<\\?xml[^>]+encoding");
    private static final Pattern SCRIPT = Pattern.compile("(?i)<script\\b|\\bon[a-z]+\\s*=|javascript:");
    private static final Map<String, String> TYPES = Map.ofEntries(
            Map.entry("html", "text/html"), Map.entry("htm", "text/html"), Map.entry("xhtml", "application/xhtml+xml"),
            Map.entry("css", "text/css"), Map.entry("js", "text/javascript"), Map.entry("mjs", "text/javascript"),
            Map.entry("png", "image/png"), Map.entry("jpg", "image/jpeg"), Map.entry("jpeg", "image/jpeg"), Map.entry("jfif", "image/jpeg"),
            Map.entry("gif", "image/gif"), Map.entry("webp", "image/webp"), Map.entry("svg", "image/svg+xml"), Map.entry("ico", "image/x-icon"),
            Map.entry("bmp", "image/bmp"), Map.entry("avif", "image/avif"), Map.entry("woff", "font/woff"), Map.entry("woff2", "font/woff2"),
            Map.entry("ttf", "font/ttf"), Map.entry("otf", "font/otf"), Map.entry("mp3", "audio/mpeg"), Map.entry("ogg", "audio/ogg"),
            Map.entry("wav", "audio/wav"), Map.entry("mp4", "video/mp4"), Map.entry("webm", "video/webm"));

    /** Data that scripts of a page read: models, shaders, levels. Given only from the folder of the page. */
    private static final Map<String, String> DATA = Map.ofEntries(
            Map.entry("json", "application/json"), Map.entry("wasm", "application/wasm"), Map.entry("glb", "model/gltf-binary"),
            Map.entry("gltf", "model/gltf+json"), Map.entry("bin", "application/octet-stream"), Map.entry("obj", "text/plain"),
            Map.entry("mtl", "text/plain"), Map.entry("hdr", "application/octet-stream"), Map.entry("ktx2", "image/ktx2"),
            Map.entry("glsl", "text/plain"), Map.entry("vert", "text/plain"), Map.entry("frag", "text/plain"));

    /** What to do with a click on a link. */
    public enum Link { INSIDE, BROWSER, NOTHING }

    private record Place(Path disk, Path folder) {}

    /** Secret part of the address → where the page lies. */
    private static final Map<String, Place> OPEN = new ConcurrentHashMap<>();
    private static HttpServer server;

    private final String key = UUID.randomUUID().toString();
    private final String address;

    public HtmlFile(Path page) throws IOException {
        Path p = page.toAbsolutePath().normalize();
        Path root = p.getRoot();
        address = "http://127.0.0.1:" + port() + "/" + key + "/" + encoded(root.relativize(p).toString().replace('\\', '/'));
        OPEN.put(key, new Place(root, p.getParent()));
    }

    /** Where the preview finds the page. */
    public String address() {
        return address;
    }

    @Override
    public void close() {
        OPEN.remove(key);
    }

    private static String encoded(String path) {
        try {
            return new URI(null, null, "/" + path, null).toASCIIString().substring(1);
        } catch (URISyntaxException e) {
            throw new IllegalArgumentException(e);
        }
    }

    public boolean own(String target) {
        return target != null && target.startsWith(address.substring(0, address.indexOf(key) + key.length() + 1));
    }

    /** @param target full address of the link */
    public Link link(String target) {
        if (target == null) return Link.NOTHING;
        if (own(target)) {
            String file = target.replaceFirst("[?#].*", "").toLowerCase(Locale.ROOT);
            return file.matches(".*\\.(html?|xhtml)") ? Link.INSIDE : Link.NOTHING;
        }
        return target.matches("(?i)https?://[^/].*") ? Link.BROWSER : Link.NOTHING;
    }

    public static boolean hasScripts(Iterable<String> lines) {
        for (String l : lines) if (SCRIPT.matcher(l).find()) return true;
        return false;
    }

    // ---------- the address inside this computer ----------

    private static synchronized int port() throws IOException {
        if (server == null) {
            HttpServer s = HttpServer.create(new InetSocketAddress(InetAddress.getByName("127.0.0.1"), 0), 0);
            ExecutorService work = Executors.newFixedThreadPool(4, r -> {
                Thread t = new Thread(r, "preview-page");
                t.setDaemon(true);
                return t;
            });
            s.setExecutor(work);
            s.createContext("/", HtmlFile::answer);
            Thread t = new Thread(s::start, "preview-server"); // its own thread takes "daemon" from this one
            t.setDaemon(true);
            t.start();
            server = s;
        }
        return server.getAddress().getPort();
    }

    private static void answer(HttpExchange x) throws IOException {
        try (x) {
            Path p = x.getRequestMethod().equals("GET") ? find(x.getRequestURI().getPath()) : null;
            if (p == null) {
                x.sendResponseHeaders(404, -1);
                return;
            }
            String type = TYPES.getOrDefault(FileKind.extension(p), DATA.get(FileKind.extension(p)));
            x.getResponseHeaders().set("Content-Type", type.contains("html") ? type + charset(p) : type);
            x.getResponseHeaders().set("Referrer-Policy", "no-referrer"); // sites do not learn where the page lies
            x.getResponseHeaders().set("X-Content-Type-Options", "nosniff");
            x.getResponseHeaders().set("Cache-Control", "no-store");
            long size = Files.size(p);
            x.sendResponseHeaders(200, size == 0 ? -1 : size);
            if (size > 0) try (InputStream in = Files.newInputStream(p)) {
                in.transferTo(x.getResponseBody());
            }
        }
    }

    /** @return null when there is no such file, or it is not for a web page */
    static Path find(String path) {
        if (path == null || path.length() < 2) return null;
        int end = path.indexOf('/', 1);
        Place place = end < 0 ? null : OPEN.get(path.substring(1, end));
        if (place == null) return null;
        Path root = place.disk();
        try {
            Path p = root.resolve(path.substring(end + 1)).normalize();
            // checked before the disk is touched: the name may lead to another computer
            String kind = FileKind.extension(p);
            boolean given = p.startsWith(root) && (TYPES.containsKey(kind) || DATA.containsKey(kind) && p.startsWith(place.folder()));
            return given && Files.isRegularFile(p) ? p : null;
        } catch (InvalidPathException e) {
            return null;
        }
    }

    /** A page that does not name its encoding would come out unreadable in Russian. */
    static String charset(Path p) throws IOException {
        byte[] b;
        try (InputStream in = Files.newInputStream(p)) {
            b = in.readNBytes(TextFile.MAX_BYTES);
        }
        boolean marked = b.length >= 3 && (b[0] & 255) == 0xEF && (b[1] & 255) == 0xBB && (b[2] & 255) == 0xBF;
        if (marked || CHARSET.matcher(new String(b, 0, Math.min(b.length, 2048), StandardCharsets.ISO_8859_1)).find()) return "";
        return "; charset=" + TextFile.charset(b, b.length == TextFile.MAX_BYTES).name();
    }
}
