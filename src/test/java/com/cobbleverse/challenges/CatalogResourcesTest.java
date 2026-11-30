package com.cobbleverse.challenges;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.Set;
import org.junit.jupiter.api.Test;

class CatalogResourcesTest {
    @Test
    void catalogKeepsAllChallengesAndBothLocales() throws Exception {
        JsonObject catalog;
        try (var stream = getClass().getClassLoader().getResourceAsStream("assets/cobbleverse_challenges/catalog.json")) {
            assertTrue(stream != null, "bundled mission catalog must exist");
            catalog = JsonParser.parseReader(new InputStreamReader(stream, StandardCharsets.UTF_8)).getAsJsonObject();
        }
        JsonArray challenges = catalog.getAsJsonArray("challenges");
        assertEquals(800, challenges.size());
        Set<String> ids = new HashSet<>();
        int daily = 0;
        int weekly = 0;
        for (var element : challenges) {
            JsonObject challenge = element.getAsJsonObject();
            assertTrue(ids.add(challenge.get("id").getAsString()), "challenge IDs must be unique");
            if (challenge.get("period").getAsString().equals("DAILY")) {
                daily++;
            } else if (challenge.get("period").getAsString().equals("WEEKLY")) {
                weekly++;
            }
        }
        assertEquals(600, daily);
        assertEquals(200, weekly);

        for (String locale : new String[] { "en_us", "es_es" }) {
            JsonObject translations;
            String path = "assets/cobbleverse_challenges/lang/" + locale + ".json";
            try (var stream = getClass().getClassLoader().getResourceAsStream(path)) {
                assertTrue(stream != null, locale + " translations must exist");
                translations = JsonParser.parseReader(new InputStreamReader(stream, StandardCharsets.UTF_8)).getAsJsonObject();
            }
            for (var element : challenges) {
                String id = element.getAsJsonObject().get("id").getAsString();
                assertTrue(translations.has("challenge." + id + ".title"), locale + " title missing for " + id);
                assertTrue(translations.has("challenge." + id + ".description"), locale + " description missing for " + id);
            }
        }
    }
}
