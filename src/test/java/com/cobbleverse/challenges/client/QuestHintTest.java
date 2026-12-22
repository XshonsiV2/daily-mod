package com.cobbleverse.challenges.client;

import static org.junit.jupiter.api.Assertions.*;

import com.cobbleverse.challenges.client.ClientChallengeState.Snapshot;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import org.junit.jupiter.api.Test;

class QuestHintTest {
    private static JsonObject read(String file) throws IOException {
        try (var input = QuestHintTest.class.getResourceAsStream("/assets/cobbleverse_challenges/" + file + ".json")) {
            assertNotNull(input);
            return JsonParser.parseString(new String(input.readAllBytes(), StandardCharsets.UTF_8)).getAsJsonObject();
        }
    }

    @Test
    void everyLegendaryClueUsesItsOwnRadarAndBothLocales() throws IOException {
        var en = read("lang/en_us");
        var es = read("lang/es_es");
        var shared = Map.of("raikou", "burned", "entei", "burned", "suicune", "burned",
            "dialga", "space_time", "palkia", "space_time");
        int clues = 0;
        for (var entry : read("campaign").getAsJsonArray("chapters")) {
            var chapter = entry.getAsJsonObject();
            for (var mission : chapter.getAsJsonArray("missions")) {
                var row = mission.getAsJsonObject();
                row.add("chapter", chapter.get("id"));
                row.add("optional", chapter.get("optional"));
                var data = new JsonObject();
                var main = new JsonArray();
                data.add("main", main);
                main.add(row);
                var details = Snapshot.read(data).main().getFirst().details();
                String radar = QuestText.radar(details);
                if (radar.isEmpty()) continue;
                clues++;
                String species = row.getAsJsonObject("filters").get("species").getAsString().substring("cobblemon:".length());
                assertEquals(shared.getOrDefault(species, species) + "_radar", radar);
                String key = "challenge." + details.id() + ".hint";
                for (var lang : new JsonObject[]{en, es}) {
                    assertTrue(lang.get(key).getAsString().formatted("RADAR").contains("RADAR"), key);
                }
                row.addProperty("description", "Custom objective");
                assertTrue(QuestText.radar(Snapshot.read(data).main().getFirst().details()).isEmpty());
            }
        }
        assertEquals(12, clues);
    }
}
