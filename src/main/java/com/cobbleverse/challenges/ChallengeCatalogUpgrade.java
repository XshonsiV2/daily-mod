package com.cobbleverse.challenges;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.io.IOException;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

final class ChallengeCatalogUpgrade {
    private static final String VERSION_KEY = "catalog_version";
    private static final int VERSION = 3;

    private ChallengeCatalogUpgrade() {
    }

    static boolean needsUpgrade(JsonObject catalog) throws IOException {
        return version(catalog) < VERSION;
    }

    private static int version(JsonObject catalog) throws IOException {
        JsonElement version = catalog.get(VERSION_KEY);
        if (version == null) {
            return 1;
        }
        if (!version.isJsonPrimitive() || !version.getAsJsonPrimitive().isNumber()) {
            throw new IOException("Invalid " + VERSION_KEY);
        }
        try {
            return version.getAsBigDecimal().intValueExact();
        } catch (ArithmeticException exception) {
            throw new IOException("Invalid " + VERSION_KEY, exception);
        }
    }

    static void markCurrent(JsonObject catalog) {
        catalog.addProperty(VERSION_KEY, VERSION);
    }

    static JsonObject migrate(JsonObject configuration, JsonObject defaults, JsonObject v1, JsonObject v2)
        throws IOException {
        if (!needsUpgrade(configuration)) return configuration.deepCopy();

        JsonObject merged = configuration.deepCopy();
        boolean fromV1 = version(configuration) < 2;
        JsonArray rows = new JsonArray();
        Map<String, JsonObject> previous = byId(v2.getAsJsonArray("challenges"));
        Map<String, JsonObject> original = fromV1 ? byId(v1.getAsJsonArray("challenges")) : Map.of();
        Set<String> retained = new HashSet<>();
        for (JsonElement entry : merged.getAsJsonArray("challenges")) {
            JsonObject row = entry.getAsJsonObject();
            String id = row.get("id").getAsString();
            if (!row.equals(previous.get(id)) && !row.equals(original.get(id))) {
                rows.add(row);
                retained.add(id);
            }
        }
        for (JsonElement entry : defaults.getAsJsonArray("challenges")) {
            if (retained.add(entry.getAsJsonObject().get("id").getAsString())) {
                rows.add(entry.deepCopy());
            }
        }
        merged.add("challenges", rows);
        markCurrent(merged);
        return merged;
    }

    private static Map<String, JsonObject> byId(JsonArray rows) throws IOException {
        Map<String, JsonObject> result = new HashMap<>();
        for (JsonElement entry : rows) {
            JsonObject row = entry.getAsJsonObject();
            String id = row.get("id").getAsString();
            if (result.putIfAbsent(id, row) != null) {
                throw new IOException("Duplicate challenge ID " + id);
            }
        }
        return result;
    }

}
