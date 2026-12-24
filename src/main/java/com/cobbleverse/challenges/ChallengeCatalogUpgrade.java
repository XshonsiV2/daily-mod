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
    private static final int LEGACY_TARGET = 5;
    private static final int SIX = 6;
    private static final int VERSION = 7;

    record UpgradeOutcome(JsonObject catalog, java.util.List<String> conflicts) {}

    private ChallengeCatalogUpgrade() {
    }

    static boolean needsUpgrade(JsonObject catalog) throws IOException {
        return version(catalog) < VERSION;
    }

    static boolean needsSixUpgrade(JsonObject catalog) throws IOException {
        return version(catalog) < SIX;
    }

    static boolean needsLegacyMigration(JsonObject catalog) throws IOException {
        return version(catalog) < LEGACY_TARGET;
    }

    static boolean needsRewardUpdate(JsonObject catalog) throws IOException {
        return version(catalog) == 4;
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

    static JsonObject migrate(JsonObject configuration, JsonObject defaults, JsonObject v1, JsonObject v2, JsonObject v3)
        throws IOException {
        if (!needsLegacyMigration(configuration)) return configuration.deepCopy();

        JsonObject merged = configuration.deepCopy();
        int oldVersion = version(configuration);
        boolean fromV1 = oldVersion < 2;
        JsonArray rows = new JsonArray();
        Map<String, JsonObject> previous = byId((oldVersion == 3 ? v3 : v2).getAsJsonArray("challenges"));
        Map<String, JsonObject> original = fromV1 ? byId(v1.getAsJsonArray("challenges")) : Map.of();
        Set<String> retained = new HashSet<>();
        Set<String> configuredIds = byId(merged.getAsJsonArray("challenges")).keySet();
        boolean hasStandardPool = oldVersion == 3 ? configuredIds.containsAll(previous.keySet())
            : configuredIds.stream().anyMatch(id -> previous.containsKey(id) || original.containsKey(id));
        merged.addProperty(VERSION_KEY, LEGACY_TARGET);
        if (!hasStandardPool) return merged;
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
        if (!merged.has("rotation_mode") && defaults.has("rotation_mode")) {
            merged.add("rotation_mode", defaults.get("rotation_mode").deepCopy());
        }
        return merged;
    }

    static JsonObject updateRewards(JsonObject configuration, JsonObject defaults, JsonObject previousRewards)
        throws IOException {
        JsonObject merged = configuration.deepCopy();
        if (!needsRewardUpdate(configuration)) return merged;

        Map<String, JsonObject> stock = byId(defaults.getAsJsonArray("challenges"));
        for (var entry : byId(merged.getAsJsonArray("challenges")).entrySet()) {
            String id = entry.getKey();
            JsonObject current = entry.getValue();
            JsonObject updated = stock.get(id);
            if (updated == null || !previousRewards.has(id)) continue;
            JsonObject previous = updated.deepCopy();
            previous.add("rewards", previousRewards.get(id));
            if (current.equals(previous)) current.add("rewards", updated.get("rewards").deepCopy());
        }
        merged.addProperty(VERSION_KEY, LEGACY_TARGET);
        return merged;
    }

    static JsonObject upgradeToSix(JsonObject configured, JsonObject defaults, JsonObject v5) throws IOException {
        if (needsLegacyMigration(configured)) throw new IOException("Migrate to catalog v5 before v6");
        JsonObject merged = configured.deepCopy();
        if (!needsSixUpgrade(configured)) return merged;
        merged.addProperty(VERSION_KEY, SIX);
        JsonArray rows = merged.getAsJsonArray("challenges");
        Map<String, JsonObject> current = byId(rows);
        Map<String, JsonObject> previous = byId(v5.getAsJsonArray("challenges"));
        // A curated subset is a custom pool. Do not reintroduce removed content or change its rotation.
        if (!current.keySet().containsAll(previous.keySet())) return merged;

        JsonArray bundled = defaults.getAsJsonArray("challenges");
        Map<String, JsonObject> updated = byId(bundled);
        for (int index = 0; index < rows.size(); index++) {
            JsonObject row = rows.get(index).getAsJsonObject();
            String id = row.get("id").getAsString();
            if (row.equals(previous.get(id)) && updated.containsKey(id)) {
                rows.set(index, updated.get(id).deepCopy());
            }
        }
        for (JsonElement entry : bundled) {
            String id = entry.getAsJsonObject().get("id").getAsString();
            if (!current.containsKey(id)) rows.add(entry.deepCopy());
        }
        return merged;
    }

    static UpgradeOutcome upgradeToSeven(JsonObject configured, JsonObject defaults, JsonObject v6) throws IOException {
        if (needsSixUpgrade(configured)) throw new IOException("Migrate to catalog v6 before v7");
        JsonObject merged = configured.deepCopy();
        if (!needsUpgrade(configured)) return new UpgradeOutcome(merged, java.util.List.of());
        merged.addProperty(VERSION_KEY, VERSION);
        JsonArray rows = merged.getAsJsonArray("challenges");
        Map<String, JsonObject> current = byId(rows);
        Map<String, JsonObject> previous = byId(v6.getAsJsonArray("challenges"));
        java.util.List<String> conflicts = new java.util.ArrayList<>();
        // Preserve curated custom subsets without forcing removed stock quests back in.
        if (!current.keySet().containsAll(previous.keySet())) {
            return new UpgradeOutcome(merged, java.util.List.copyOf(conflicts));
        }

        JsonArray bundled = defaults.getAsJsonArray("challenges");
        Map<String, JsonObject> updated = byId(bundled);
        for (int index = 0; index < rows.size(); index++) {
            JsonObject row = rows.get(index).getAsJsonObject();
            String id = row.get("id").getAsString();
            if (row.equals(previous.get(id)) && updated.containsKey(id)) {
                rows.set(index, updated.get(id).deepCopy());
            }
        }
        for (JsonElement entry : bundled) {
            JsonObject candidate = entry.getAsJsonObject();
            String id = candidate.get("id").getAsString();
            if (previous.containsKey(id)) continue;
            JsonObject existing = current.get(id);
            if (existing == null) {
                rows.add(candidate.deepCopy());
            } else if (!existing.equals(candidate)) {
                conflicts.add(id);
            }
        }
        return new UpgradeOutcome(merged, java.util.List.copyOf(conflicts));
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
