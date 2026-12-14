package com.winx.update;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;

import java.util.ArrayList;
import java.util.List;

/** A published version of OptiCore, as GitHub describes it. */
public record Release(String version, List<Asset> assets) {

    /** @param sha256 in lower case */
    public record Asset(String name, String url, long size, String sha256) {}

    /**
     * Reads the answer of "releases/latest". Files that do not come from {@code downloads} or have
     * no checksum are left out: they are never installed.
     */
    static Release parse(String json, String downloads) {
        try {
            JsonObject o = JsonParser.parseString(json).getAsJsonObject();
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
            return new Release(tag.substring(1), List.copyOf(assets));
        } catch (JsonParseException | IllegalStateException | NullPointerException | UnsupportedOperationException | NumberFormatException e) {
            throw new IllegalArgumentException("not a release", e);
        }
    }

    /** The file whose name ends like this, e.g. "-windows-x64.zip"; null when there is none. */
    Asset asset(String ending) {
        return assets.stream().filter(a -> a.name().endsWith(ending)).findFirst().orElse(null);
    }

    /** By numbers, not by letters: 12.10 is newer than 12.9. */
    static boolean newer(String a, String than) {
        String[] x = a.split("\\.");
        String[] y = than.split("\\.");
        for (int i = 0; i < Math.max(x.length, y.length); i++) {
            int d = Integer.compare(i < x.length ? Integer.parseInt(x[i]) : 0, i < y.length ? Integer.parseInt(y[i]) : 0);
            if (d != 0) return d > 0;
        }
        return false;
    }
}
