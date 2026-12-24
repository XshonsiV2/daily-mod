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
        "DAILY/easy", 278, "DAILY/normal", 328, "DAILY/hard", 168, "WEEKLY/easy", 27,
        "WEEKLY/normal", 78, "WEEKLY/hard", 104, "WEEKLY/elite", 53
    );
    @Test
    void shipsOneThousandUniquePlayableDefinitionsWithBothLocales() throws Exception {
        JsonObject catalog = readResource("catalog.json");
        JsonArray quests = catalog.getAsJsonArray("challenges");
        assertEquals(1036, quests.size());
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
            if (index < original.size()) {
                JsonObject historic = original.get(index).getAsJsonObject().deepCopy();
                historic.add("rewards", quest.get("rewards"));
                assertEquals(historic, quest, id);
            }
            boolean composite = quest.has("objectives");
            var parts = composite ? quest.getAsJsonArray("objectives").asList() : List.of(quest);
            if (composite) assertEquals(parts.size(), quest.get("amount").getAsInt(), id);
            List<String> predicates = new ArrayList<>();
            for (var entry : parts) {
                JsonObject part = entry.getAsJsonObject();
                String action = part.get("action").getAsString();
                boolean fieldAddition = id.startsWith("field_");
                assertFalse(Set.of("mine", "trade", "explore").contains(action), id);
                if (!fieldAddition) assertFalse(action.equals("fish"), id);
                var filters = ChallengeFilters.validate(action, part.get("amount").getAsInt(),
                    part.getAsJsonObject("filters"), (key, target) -> true);
                String distinct = part.has("distinct") ? part.get("distinct").getAsString() : null;
                ChallengeFilters.validateDistinct(action, distinct, part.get("amount").getAsInt(), filters);
                if (action.equals("craft")) assertTrue(filters.getOrDefault("item", "").startsWith("cobblemon:"), id);
                predicates.add(action + "/" + distinct + "/" + new java.util.TreeMap<>(filters));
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

    @Test
    void keepsEveryOriginalAndPaysTheCorrectBandForAllRotatingQuests() throws Exception {
        var old = readResource("catalog-v5.json").getAsJsonArray("challenges");
        var next = readResource("catalog.json").getAsJsonArray("challenges");
        var english = readResource("lang/en_us.json");
        var spanish = readResource("lang/es_es.json");
        Map<String,Integer> rates = Map.of("DAILY/easy",750, "DAILY/normal",1750, "DAILY/hard",3500,
            "WEEKLY/easy",3000, "WEEKLY/normal",7000, "WEEKLY/hard",14000, "WEEKLY/elite",26000);
        int enriched = 0;
        for (int i = 0; i < next.size(); i++) {
            var row = next.get(i).getAsJsonObject();
            String id = row.get("id").getAsString();
            assertEquals(rates.get(rewardBand(row)), row.getAsJsonObject("rewards").get("cobble_dollars").getAsInt(), id);
            if (i < old.size()) {
                var copy = row.deepCopy();
                if (copy.remove("story") != null) enriched++;
                copy.remove("ending");
                if (id.equals("journey_next_stage")) copy.add("rewards", old.get(i).getAsJsonObject().get("rewards"));
                assertEquals(old.get(i), copy, id);
            }
            String prefix = "challenge." + id + ".";
            if (!id.startsWith("field_") && (i >= old.size() || row.has("story"))) for (String field : List.of("story", "ending")) {
                assertEquals(row.get(field), english.get(prefix + field), id);
                assertFalse(spanish.get(prefix + field).getAsString().isBlank(), id);
            }
            if (row.has("objectives")) for (int j = 0; j < row.getAsJsonArray("objectives").size(); j++) {
                assertTrue(english.has(prefix+"stage."+j) && spanish.has(prefix+"stage."+j), id);
            }
        }
        assertTrue(enriched >= 60);
    }

    @Test
    void restoresAnEntireElevenRewardPackageForEveryQuest() throws Exception {
        var historical = readResource("catalog-v2.json").getAsJsonArray("challenges");
        Map<String, Set<JsonObject>> packages = new HashMap<>();
        for (var entry : historical) {
            JsonObject quest = entry.getAsJsonObject();
            packages.computeIfAbsent(rewardBand(quest), key -> new HashSet<>()).add(quest.getAsJsonObject("rewards"));
        }

        var catalog = readResource("catalog-v5.json");
        var quests = catalog.getAsJsonArray("challenges");
        var previousRewards = readResource("catalog-v4-rewards.json");
        assertEquals(800, previousRewards.size());
        Set<String> awardedItems = new HashSet<>();
        for (var entry : quests) {
            JsonObject quest = entry.getAsJsonObject();
            String id = quest.get("id").getAsString();
            JsonObject reward = quest.getAsJsonObject("rewards");
            JsonObject items = reward.getAsJsonObject("items");
            assertTrue(packages.get(rewardBand(quest)).contains(reward), id);
            assertTrue(reward.get("cobble_dollars").getAsInt()
                > previousRewards.getAsJsonObject(id).get("cobble_dollars").getAsInt(), id);
            assertFalse(items.isEmpty(), id);
            awardedItems.addAll(items.keySet());
            for (var item : items.entrySet()) assertTrue(item.getValue().getAsInt() > 0, id + ": " + item.getKey());
            if (id.equals("journey_sparring")) assertEquals(historical.get(1).getAsJsonObject().get("rewards"), reward);
        }
        assertTrue(awardedItems.containsAll(Set.of("cobblemon:poke_ball", "cobblemon:great_ball", "cobblemon:ultra_ball",
            "cobblemon:potion", "cobblemon:oran_berry", "cobblemon:revive", "cobblemon:rare_candy",
            "cobblemon:exp_candy_xs", "cobblemon:exp_candy_m", "cobblemon:exp_candy_xl")));

        JsonObject oldCatalog = catalog.deepCopy();
        oldCatalog.addProperty("catalog_version", 4);
        for (var entry : oldCatalog.getAsJsonArray("challenges")) {
            JsonObject quest = entry.getAsJsonObject();
            quest.add("rewards", previousRewards.get(quest.get("id").getAsString()));
        }
        assertEquals(catalog, ChallengeCatalogUpgrade.updateRewards(oldCatalog, catalog, previousRewards));
    }

    private static String rewardBand(JsonObject quest) {
        return quest.get("period").getAsString() + "/" + quest.get("difficulty").getAsString();
    }

    private JsonObject readResource(String path) throws Exception {
        try (var stream = getClass().getClassLoader().getResourceAsStream(ASSETS + path)) {
            assertNotNull(stream, path + " must exist");
            return JsonParser.parseReader(new InputStreamReader(stream, StandardCharsets.UTF_8)).getAsJsonObject();
        }
    }

    private record Objective(String period, List<String> predicates) {}
}
