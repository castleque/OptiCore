package com.winx.tools.tweaks.logic;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.util.ArrayList;
import java.util.List;

/** Small helpers for the JSON that PowerShell's ConvertTo-Json prints (one object is not an array). */
final class Json {

    private Json() {}

    static List<JsonObject> objects(String json) {
        List<JsonObject> out = new ArrayList<>();
        if (json == null || json.isBlank()) return out;
        try {
            JsonElement e = JsonParser.parseString(json);
            JsonArray a = e.isJsonArray() ? e.getAsJsonArray() : new JsonArray();
            if (e.isJsonObject()) a.add(e);
            for (JsonElement x : a) if (x.isJsonObject()) out.add(x.getAsJsonObject());
        } catch (RuntimeException ignored) {
            // not JSON: nothing
        }
        return out;
    }

    static String str(JsonObject o, String k) {
        return o.has(k) && !o.get(k).isJsonNull() ? o.get(k).getAsString() : "";
    }

    static long num(JsonObject o, String k) {
        try {
            return o.has(k) && !o.get(k).isJsonNull() ? o.get(k).getAsLong() : 0;
        } catch (RuntimeException e) {
            return 0;
        }
    }

    static boolean bool(JsonObject o, String k) {
        try {
            return o.has(k) && !o.get(k).isJsonNull() && o.get(k).getAsBoolean();
        } catch (RuntimeException e) {
            return false;
        }
    }
}
