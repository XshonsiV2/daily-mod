package com.cobbleverse.challenges;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.io.IOException;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;

final class ChallengeCatalogUpgrade {
    private static final String VERSION_KEY = "catalog_version";
    private static final int VERSION = 2;

    private ChallengeCatalogUpgrade() {
    }

    static boolean needsUpgrade(JsonObject catalog) throws IOException {
        JsonElement version = catalog.get(VERSION_KEY);
        if (version == null) {
            return true;
        }
        if (!version.isJsonPrimitive() || !version.getAsJsonPrimitive().isNumber()) {
            throw new IOException("Invalid " + VERSION_KEY);
        }
        try {
            return version.getAsBigDecimal().intValueExact() < VERSION;
        } catch (ArithmeticException exception) {
            throw new IOException("Invalid " + VERSION_KEY, exception);
        }
    }

    static void markCurrent(JsonObject catalog) {
        catalog.addProperty(VERSION_KEY, VERSION);
    }

    static JsonObject merge(JsonObject configuration, JsonObject defaults, JsonObject legacy) throws IOException {
        JsonObject merged = configuration.deepCopy();
        JsonArray rows = merged.getAsJsonArray("challenges");
        Map<String, JsonObject> configuredById = byId(rows);
        Map<String, JsonObject> legacyById = byId(legacy.getAsJsonArray("challenges"));

        for (JsonElement entry : defaults.getAsJsonArray("challenges")) {
            JsonObject next = entry.getAsJsonObject();
            String id = next.get("id").getAsString();
            JsonObject configured = configuredById.get(id);
            JsonObject old = legacyById.get(id);
            if (old == null) {
                if (configured == null) {
                    rows.add(next.deepCopy());
                }
            } else if (configured != null && sameObjective(configured, old)) {
                updateIfUnchanged(configured, old, next, "difficulty");
                updateIfUnchanged(configured, old, next, "description");
            }
        }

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

    private static boolean sameObjective(JsonObject configured, JsonObject old) {
        return !configured.has("filters")
            && Objects.equals(configured.get("period"), old.get("period"))
            && Objects.equals(configured.get("action"), old.get("action"))
            && Objects.equals(configured.get("amount"), old.get("amount"));
    }

    private static void updateIfUnchanged(JsonObject configured, JsonObject old, JsonObject next, String key) {
        if (Objects.equals(configured.get(key), old.get(key))) {
            configured.add(key, next.get(key).deepCopy());
        }
    }
}
