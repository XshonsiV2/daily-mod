package com.cobbleverse.challenges;

import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

class CatalogResourcesTest {
    private static final String ASSETS = "assets/cobbleverse_challenges/";
    private static final Map<String, Integer> COUNTS = Map.of(
        "DAILY/easy", 220, "DAILY/normal", 260, "DAILY/hard", 120, "WEEKLY/easy", 20,
        "WEEKLY/normal", 60, "WEEKLY/hard", 80, "WEEKLY/elite", 40
    );
    private static final Map<String, Integer> CASH_CAPS = Map.of(
        "DAILY/easy", 15, "DAILY/normal", 22, "DAILY/hard", 32, "WEEKLY/easy", 35,
        "WEEKLY/normal", 55, "WEEKLY/hard", 75, "WEEKLY/elite", 110
    );

    @Test
    void shipsEightHundredUniquePlayableDefinitionsWithBothLocales() throws Exception {
        JsonObject catalog = readResource("catalog.json");
        JsonArray quests = catalog.getAsJsonArray("challenges");
        assertEquals(800, quests.size());
        assertEquals("difficulty", catalog.get("rotation_mode").getAsString());
        var original = readResource("catalog-v3.json").getAsJsonArray("challenges");
        assertEquals(28, original.size());
        var english = readResource("lang/en_us.json");
        var spanish = readResource("lang/es_es.json");
        Set<String> ids = new HashSet<>();
        Set<Objective> signatures = new HashSet<>();
        Map<String, Integer> counts = new HashMap<>();

        for (int index = 0; index < quests.size(); index++) {
            JsonObject quest = quests.get(index).getAsJsonObject();
            String id = quest.get("id").getAsString();
            assertTrue(ids.add(id), id);
            String period = quest.get("period").getAsString();
            String band = period + "/" + quest.get("difficulty").getAsString();
            counts.merge(band, 1, Integer::sum);
            if (index < original.size()) assertEquals(original.get(index), quest, id);
            JsonObject rewards = quest.getAsJsonObject("rewards");
            if (index >= original.size()) assertTrue(rewards.get("cobble_dollars").getAsInt() <= CASH_CAPS.get(band), id);
            boolean composite = quest.has("objectives");
            var parts = composite ? quest.getAsJsonArray("objectives").asList() : List.of(quest);
            if (composite) assertEquals(parts.size(), quest.get("amount").getAsInt(), id);
            List<String> predicates = new ArrayList<>();
            boolean craftsBalls = false;
            for (var entry : parts) {
                JsonObject part = entry.getAsJsonObject();
                String action = part.get("action").getAsString();
                assertFalse(Set.of("mine", "fish", "trade", "explore").contains(action), id);
                var filters = ChallengeFilters.validate(action, part.get("amount").getAsInt(),
                    part.getAsJsonObject("filters"), (key, target) -> true);
                String distinct = part.has("distinct") ? part.get("distinct").getAsString() : null;
                ChallengeFilters.validateDistinct(action, distinct, part.get("amount").getAsInt(), filters);
                if (action.equals("craft")) assertTrue(filters.getOrDefault("item", "").startsWith("cobblemon:"), id);
                if (action.equals("craft_ball")) craftsBalls = true;
                predicates.add(action + "/" + distinct + "/" + new java.util.TreeMap<>(filters));
            }
            if (craftsBalls) {
                assertEquals(0, rewards.get("cobble_dollars").getAsInt(), id);
                assertEquals(0, rewards.get("rare_candy").getAsInt(), id);
                assertEquals(0, rewards.getAsJsonObject("items").size(), id);
            }
            predicates.sort(String::compareTo);
            assertTrue(signatures.add(new Objective(period, List.copyOf(predicates))), id);
            for (String field : List.of("title", "description")) {
                String key = "challenge." + id + "." + field;
                assertEquals(quest.get(field), english.get(key), key);
                assertTrue(spanish.has(key) && !spanish.get(key).getAsString().isBlank(), key);
            }
        }
        assertEquals(COUNTS, counts);
    }

    private JsonObject readResource(String path) throws Exception {
        try (var stream = getClass().getClassLoader().getResourceAsStream(ASSETS + path)) {
            assertNotNull(stream, path + " must exist");
            return JsonParser.parseReader(new InputStreamReader(stream, StandardCharsets.UTF_8)).getAsJsonObject();
        }
    }

    private record Objective(String period, List<String> predicates) {}
}
