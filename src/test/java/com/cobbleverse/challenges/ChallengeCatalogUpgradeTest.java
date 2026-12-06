package com.cobbleverse.challenges;

import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import org.junit.jupiter.api.Test;

class ChallengeCatalogUpgradeTest {
    @Test
    void retiresExactStockRowsAndPreservesCustomDefinitionsAndSettings() throws Exception {
        JsonObject configured = parse("""
            {"catalog_version":2,"admin_setting":true,"challenges":[
              {"id":"vanilla","action":"mine","amount":20},
              {"id":"edited","action":"fish","amount":20,"rewards":{"cobble_dollars":111}},
              {"id":"custom","description":"Server quest"},
              {"id":"journey_collision","description":"Server's definition"}
            ]}
            """);
        JsonObject v2 = parse("""
            {"challenges":[
              {"id":"vanilla","action":"mine","amount":20},
              {"id":"edited","action":"fish","amount":20,"rewards":{"cobble_dollars":750}},
              {"id":"deleted","action":"fish","amount":20}
            ]}
            """);
        JsonObject defaults = parse("""
            {"challenges":[{"id":"journey_collision","action":"catch"},{"id":"journey_new","action":"craft"}]}
            """);

        assertTrue(ChallengeCatalogUpgrade.needsUpgrade(configured));
        JsonObject result = ChallengeCatalogUpgrade.migrate(configured, defaults, v2, v2, v2);
        assertFalse(ChallengeCatalogUpgrade.needsUpgrade(result));
        assertTrue(result.get("admin_setting").getAsBoolean());
        var rows = result.getAsJsonArray("challenges");
        assertEquals(4, rows.size());
        for (int index = 0; index < 3; index++) {
            assertEquals(configured.getAsJsonArray("challenges").get(index + 1), rows.get(index));
        }
        assertEquals("journey_new", rows.get(3).getAsJsonObject().get("id").getAsString());
        assertEquals(result, ChallengeCatalogUpgrade.migrate(result, defaults, v2, v2, v2));
    }

    @Test
    void comparesUnversionedWorldsToBothShippedBaselines() throws Exception {
        JsonObject v1 = parse("""
            {"challenges":[{"id":"legacy","difficulty":"normal"}]}
            """);
        JsonObject v2 = parse("""
            {"challenges":[{"id":"legacy","difficulty":"easy"}]}
            """);
        JsonObject defaults = parse("""
            {"challenges":[{"id":"journey_test","action":"catch"}]}
            """);
        assertEquals(defaults.get("challenges"), ChallengeCatalogUpgrade.migrate(v1, defaults, v1, v2, v2).get("challenges"));
    }

    @Test
    void upgradesTheStandardV3PoolAndKeepsCustomV3Pools() throws Exception {
        JsonObject old = parse("""
            {"catalog_version":3,"challenges":[{"id":"base","description":"Stock"}]}
            """);
        JsonObject revised = parse("""
            {"catalog_version":4,"rotation_mode":"difficulty","challenges":[
              {"id":"base","description":"Stock"},{"id":"next","description":"New"}
            ]}
            """);
        JsonObject edited = parse("""
            {"catalog_version":3,"challenges":[{"id":"base","description":"Administrator text"}]}
            """);
        JsonObject upgraded = ChallengeCatalogUpgrade.migrate(edited, revised, old, old, old);
        assertEquals("difficulty", upgraded.get("rotation_mode").getAsString());
        assertEquals(2, upgraded.getAsJsonArray("challenges").size());
        assertEquals(edited.getAsJsonArray("challenges").get(0), upgraded.getAsJsonArray("challenges").get(0));
        JsonObject independent = parse("""
            {"catalog_version":3,"challenges":[{"id":"custom","description":"Private pool"}]}
            """);
        JsonObject kept = ChallengeCatalogUpgrade.migrate(independent, revised, old, old, old);
        assertFalse(kept.has("rotation_mode"));
        assertEquals(independent.get("challenges"), kept.get("challenges"));
    }

    @Test
    void declinesMalformedVersionMetadata() {
        assertThrows(IOException.class, () -> ChallengeCatalogUpgrade.needsUpgrade(parse("""
            {"catalog_version":{"admin":"version"}}
            """)));
    }

    @Test
    void restoresOnlyUnmodifiedRewardsOnTheExistingCatalog() throws Exception {
        JsonObject configured = parse("""
            {"catalog_version":4,"rotation_mode":"slots","owner_setting":true,"challenges":[
              {"id":"stock","action":"catch","rewards":{"cobble_dollars":15}},
              {"id":"priced","action":"catch","rewards":{"cobble_dollars":99}},
              {"id":"edited","action":"catch","amount":5,"rewards":{"cobble_dollars":15}},
              {"id":"custom","action":"catch","rewards":{"cobble_dollars":15}}
            ]}
            """);
        JsonObject defaults = parse("""
            {"catalog_version":5,"challenges":[
              {"id":"stock","action":"catch","rewards":{"cobble_dollars":750}},
              {"id":"priced","action":"catch","rewards":{"cobble_dollars":750}},
              {"id":"edited","action":"catch","amount":1,"rewards":{"cobble_dollars":750}},
              {"id":"excluded","action":"catch","rewards":{"cobble_dollars":750}}
            ]}
            """);
        JsonObject oldRewards = parse("""
            {"stock":{"cobble_dollars":15},"priced":{"cobble_dollars":15},"edited":{"cobble_dollars":15}}
            """);
        JsonObject result = ChallengeCatalogUpgrade.updateRewards(configured, defaults, oldRewards);
        assertFalse(ChallengeCatalogUpgrade.needsUpgrade(result));
        assertEquals("slots", result.get("rotation_mode").getAsString());
        assertTrue(result.get("owner_setting").getAsBoolean());
        var rows = result.getAsJsonArray("challenges");
        var original = configured.getAsJsonArray("challenges");
        assertEquals(original.size(), rows.size());
        assertEquals(defaults.getAsJsonArray("challenges").get(0), rows.get(0));
        assertEquals(15, original.get(0).getAsJsonObject().getAsJsonObject("rewards").get("cobble_dollars").getAsInt());
        for (int index = 1; index < original.size(); index++) {
            assertEquals(original.get(index), rows.get(index));
        }
        assertEquals(result, ChallengeCatalogUpgrade.updateRewards(result, defaults, oldRewards));
    }

    private static JsonObject parse(String json) {
        return JsonParser.parseString(json).getAsJsonObject();
    }
}
