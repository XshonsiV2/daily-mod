package com.cobbleverse.challenges;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

class CatalogResourcesTest {
    private static final String ASSETS = "assets/cobbleverse_challenges/";

    @Test
    void trainerCatalogContainsCuratedMissionsAndBothLocales() throws Exception {
        JsonObject catalog = readResource("catalog.json");
        JsonArray challenges = catalog.getAsJsonArray("challenges");
        assertTrue(challenges.size() > 20 && challenges.size() < 60);
        Map<String, JsonObject> byId = new HashMap<>();
        int daily = 0;
        int weekly = 0;
        for (var element : challenges) {
            JsonObject challenge = element.getAsJsonObject();
            assertNull(byId.put(challenge.get("id").getAsString(), challenge), "challenge IDs must be unique");
            String action = challenge.get("action").getAsString();
            assertTrue(!Set.of("mine", "fish", "trade", "explore").contains(action));
            if (action.equals("craft")) {
                assertTrue(challenge.getAsJsonObject("filters").get("item").getAsString().startsWith("cobblemon:"));
            }
            assertTrue(challenge.getAsJsonObject("rewards").get("cobble_dollars").getAsInt() <= 180);
            if (challenge.get("period").getAsString().equals("DAILY")) {
                daily++;
            } else if (challenge.get("period").getAsString().equals("WEEKLY")) {
                weekly++;
            }
        }
        assertTrue(daily >= 9);
        assertTrue(weekly >= 12);

        Map<String, JsonObject> baselineV2 = new HashMap<>();
        for (var element : readResource("catalog-v2.json").getAsJsonArray("challenges")) {
            JsonObject old = element.getAsJsonObject();
            baselineV2.put(old.get("id").getAsString(), old);
        }
        assertEquals(900, baselineV2.size());
        JsonArray baseline = readResource("catalog-v1.json").getAsJsonArray("challenges");
        assertEquals(800, baseline.size());
        Set<String> legacyIds = new HashSet<>();
        for (var element : baseline) {
            JsonObject old = element.getAsJsonObject();
            String id = old.get("id").getAsString();
            assertTrue(legacyIds.add(id), "legacy IDs must be unique");
            JsonObject current = baselineV2.get(id);
            assertNotNull(current, "missing legacy challenge " + id);
            assertNull(current.get("filters"), "legacy challenge has new filters: " + id);
            for (String field : new String[] { "period", "action", "amount" }) {
                assertEquals(old.get(field), current.get(field), id + " changed " + field);
            }
        }

        for (String locale : new String[] { "en_us", "es_es" }) {
            JsonObject translations = readResource("lang/" + locale + ".json");
            for (String id : byId.keySet()) {
                assertTrue(translations.has("challenge." + id + ".title"), locale + " title missing for " + id);
                assertTrue(translations.has("challenge." + id + ".description"), locale + " description missing for " + id);
            }
        }
    }

    @Test
    void allNewChallengesHaveDistinctSupportedObjectives() throws Exception {
        JsonArray challenges = readResource("catalog.json").getAsJsonArray("challenges");
        Map<String, String> availableFilters = Map.of(
            "catch", "pokemon_type",
            "defeat", "pokemon_type",
            "mine", "block",
            "craft", "item",
            "explore", "biome"
        );
        Set<Objective> objectives = new HashSet<>();
        Map<String, Integer> added = new HashMap<>();
        for (var element : challenges) {
            JsonObject challenge = element.getAsJsonObject();
            JsonObject filters = challenge.getAsJsonObject("filters");
            if (filters == null) continue;
            String id = challenge.get("id").getAsString();
            String action = challenge.get("action").getAsString();
            String period = challenge.get("period").getAsString();
            String filter = availableFilters.get(action);
            assertTrue(filter != null && filters.size() == 1 && filters.has(filter), "invalid filter for " + id);
            assertTrue(!filters.get(filter).getAsString().isBlank(), "blank filter in " + id);
            Objective objective = new Objective(period, action, filters);
            assertTrue(objectives.add(objective), "duplicate objective in " + id);
            added.merge(period, 1, Integer::sum);
        }
        assertTrue(added.getOrDefault("DAILY", 0) > 0);
        assertTrue(added.getOrDefault("WEEKLY", 0) > 0);
    }

    private JsonObject readResource(String path) throws Exception {
        try (var stream = getClass().getClassLoader().getResourceAsStream(ASSETS + path)) {
            assertNotNull(stream, path + " must exist");
            return JsonParser.parseReader(new InputStreamReader(stream, StandardCharsets.UTF_8)).getAsJsonObject();
        }
    }

    private record Objective(String period, String action, JsonObject filters) {}
}
