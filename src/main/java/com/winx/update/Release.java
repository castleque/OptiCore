package com.winx.update;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;

import java.util.ArrayList;
import java.util.List;

/**
 * A published version of OptiCore, as GitHub describes it.
 *
 * @param test still being tried out; GitHub calls it a pre-release and leaves it out of "releases/latest"
 */
public record Release(String version, boolean test, List<Asset> assets) {

    /** @param sha256 in lower case */
    public record Asset(String name, String url, long size, String sha256) {}

    /**
     * Reads the answer of "releases/latest". Files that do not come from {@code downloads} or have
     * no checksum are left out: they are never installed.
     */
    static Release parse(String json, String downloads) {
        try {
            return read(JsonParser.parseString(json).getAsJsonObject(), downloads);
        } catch (JsonParseException | IllegalStateException e) {
            throw new IllegalArgumentException("not a release", e);
        }
    }

    /** Reads the answer of "releases", the list with the test versions, and takes the newest one. */
    static Release newest(String json, String downloads) {
        Release best = null;
        try {
            for (JsonElement e : JsonParser.parseString(json).getAsJsonArray()) {
                try {
                    Release r = read(e.getAsJsonObject(), downloads);
                    if (best == null || newer(r.version(), best.version())) best = r;
                } catch (IllegalArgumentException other) {
                    // something else on the page, not a version of the program
                }
            }
        } catch (JsonParseException | IllegalStateException e) {
            throw new IllegalArgumentException("not a list of releases", e);
        }
        if (best == null) throw new IllegalArgumentException("no releases");
        return best;
    }

    /** Every version in the answer of "releases", newest first. */
    static List<Release> all(String json, String downloads) {
        List<Release> out = new ArrayList<>();
        try {
            for (JsonElement e : JsonParser.parseString(json).getAsJsonArray()) {
                try {
                    out.add(read(e.getAsJsonObject(), downloads));
                } catch (IllegalArgumentException other) {
                    // something else on the page, not a version of the program
                }
            }
        } catch (JsonParseException | IllegalStateException e) {
            throw new IllegalArgumentException("not a list of releases", e);
        }
        out.sort((a, b) -> newer(a.version(), b.version()) ? -1 : newer(b.version(), a.version()) ? 1 : 0);
        return out;
    }

    private static Release read(JsonObject o, String downloads) {
        try {
            String tag = o.get("tag_name").getAsString();
            if (!tag.matches("v\\d+(\\.\\d+)+")) throw new IllegalArgumentException("tag " + tag);
            List<Asset> assets = new ArrayList<>();
            for (JsonElement e : o.getAsJsonArray("assets")) {
                JsonObject a = e.getAsJsonObject();
                String url = a.get("browser_download_url").getAsString();
                String digest = a.has("digest") && !a.get("digest").isJsonNull() ? a.get("digest").getAsString() : "";
                if (!url.startsWith(downloads) || !digest.matches("sha256:[0-9a-fA-F]{64}")) continue;
                assets.add(new Asset(a.get("name").getAsString(), url, a.get("size").getAsLong(), digest.substring(7).toLowerCase()));
            }
            return new Release(tag.substring(1), o.has("prerelease") && o.get("prerelease").getAsBoolean(), List.copyOf(assets));
        } catch (IllegalStateException | NullPointerException | UnsupportedOperationException | NumberFormatException e) {
            throw new IllegalArgumentException("not a release", e);
        }
    }

    /** The file whose name ends like this, e.g. "-windows-x64.zip"; null when there is none. */
    Asset asset(String ending) {
        return assets.stream().filter(a -> a.name().endsWith(ending)).findFirst().orElse(null);
    }

    /** By numbers, not by letters: 12.10 is newer than 12.9. */
    public static boolean newer(String a, String than) {
        String[] x = a.split("\\.");
        String[] y = than.split("\\.");
        for (int i = 0; i < Math.max(x.length, y.length); i++) {
            int d = Integer.compare(i < x.length ? Integer.parseInt(x[i]) : 0, i < y.length ? Integer.parseInt(y[i]) : 0);
            if (d != 0) return d > 0;
        }
        return false;
    }
}
