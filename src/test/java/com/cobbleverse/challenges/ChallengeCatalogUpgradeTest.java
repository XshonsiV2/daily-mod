package com.cobbleverse.challenges;

import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.List;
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
        assertFalse(ChallengeCatalogUpgrade.needsLegacyMigration(result));
        assertTrue(ChallengeCatalogUpgrade.needsUpgrade(result));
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
        assertFalse(ChallengeCatalogUpgrade.needsLegacyMigration(result));
        assertTrue(ChallengeCatalogUpgrade.needsUpgrade(result));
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

    @Test
    void upgradesShippedPoolsFromEveryVersionThroughSixExactlyOnce() throws Exception {
        JsonObject v1 = resource("catalog-v1");
        JsonObject v2 = resource("catalog-v2");
        v2.addProperty("catalog_version", 2);
        JsonObject v3 = resource("catalog-v3");
        JsonObject v5 = resource("catalog-v5");
        JsonObject v6 = resource("catalog-v6");
        JsonObject v7 = resource("catalog");
        JsonObject rewards = resource("catalog-v4-rewards");
        JsonObject v4 = v5.deepCopy();
        v4.addProperty("catalog_version", 4);
        for (var entry : v4.getAsJsonArray("challenges")) {
            var row = entry.getAsJsonObject();
            row.add("rewards", rewards.get(row.get("id").getAsString()));
        }
        assertEquals(800, v5.getAsJsonArray("challenges").size());
        assertEquals(1000, v6.getAsJsonArray("challenges").size());
        assertEquals(1036, v7.getAsJsonArray("challenges").size());
        for (var original : List.of(v1, v2, v3, v4, v5, v6)) {
            JsonObject staged = original;
            if (ChallengeCatalogUpgrade.needsLegacyMigration(staged)) {
                staged = ChallengeCatalogUpgrade.needsRewardUpdate(staged)
                    ? ChallengeCatalogUpgrade.updateRewards(staged, v5, rewards)
                    : ChallengeCatalogUpgrade.migrate(staged, v5, v1, v2, v3);
                assertEquals(v5, staged);
            }
            if (ChallengeCatalogUpgrade.needsSixUpgrade(staged)) {
                staged = ChallengeCatalogUpgrade.upgradeToSix(staged, v6, v5);
                assertEquals(v6, staged);
            }
            var outcome = ChallengeCatalogUpgrade.upgradeToSeven(staged, v7, v6);
            assertTrue(outcome.conflicts().isEmpty());
            assertFalse(ChallengeCatalogUpgrade.needsUpgrade(outcome.catalog()));
            assertEquals(v7, outcome.catalog());
            assertEquals(outcome.catalog(), ChallengeCatalogUpgrade.upgradeToSeven(outcome.catalog(), v7, v6).catalog());
        }

        // Conflict handling: if a world already defines field_d_01 with custom values, preserve it and report conflict.
        JsonObject customV6 = v6.deepCopy();
        customV6.getAsJsonArray("challenges").add(parse("""
            {"id":"field_d_01","period":"DAILY","difficulty":"easy","action":"catch","amount":99,"weight":1,
             "title":"Custom","description":"Custom","rewards":{"cobble_dollars":1234,"rare_candy":0,"items":{}}}
            """));
        var withConflict = ChallengeCatalogUpgrade.upgradeToSeven(customV6, v7, v6);
        assertEquals(List.of("field_d_01"), withConflict.conflicts());
        assertEquals(1036, withConflict.catalog().getAsJsonArray("challenges").size());
    }

    @Test
    void onlyRefreshesExactV5RowsAndKeepsSettingsAndCollidingCustomIds() throws Exception {
        var v5 = parse("""
            {"catalog_version":5,"challenges":[{"id":"first","amount":1},{"id":"later","amount":2}]}
            """);
        var v6 = parse("""
            {"catalog_version":6,"rotation_mode":"difficulty","challenges":[
              {"id":"first","amount":1,"story":"Beginning"},
              {"id":"later","amount":3,"story":"Next"},
              {"id":"collision","amount":3},{"id":"new","amount":4}]}
            """);
        var world = parse("""
            {"catalog_version":5,"rotation_mode":"slots","admin_setting":31,"challenges":[
              {"id":"collision","amount":24},{"id":"later","amount":30},
              {"id":"first","amount":1},{"id":"private","amount":1}]}
            """);
        JsonObject before = world.deepCopy();
        JsonObject result = ChallengeCatalogUpgrade.upgradeToSix(world, v6, v5);
        assertEquals(before, world);
        assertEquals("slots", result.get("rotation_mode").getAsString());
        assertEquals(31, result.get("admin_setting").getAsInt());
        var rows = result.getAsJsonArray("challenges");
        assertEquals(5, rows.size());
        for (int index : List.of(0, 1, 3)) assertEquals(before.getAsJsonArray("challenges").get(index), rows.get(index));
        assertEquals(v6.getAsJsonArray("challenges").get(0), rows.get(2));
        assertEquals(v6.getAsJsonArray("challenges").get(3), rows.get(4));

        world.getAsJsonArray("challenges").remove(1);
        var subset = ChallengeCatalogUpgrade.upgradeToSix(world, v6, v5);
        assertEquals(world.get("challenges"), subset.get("challenges"));
        assertFalse(ChallengeCatalogUpgrade.needsSixUpgrade(subset));
        assertTrue(ChallengeCatalogUpgrade.needsUpgrade(subset));
    }

    @Test
    void leavesIndependentUnversionedPoolsIntactAndRejectsSkippingTheLegacyUpgrade() throws Exception {
        JsonObject world = parse("""
            {"challenges":[{"id":"private","action":"fish"}]}
            """);
        JsonObject base = parse("""
            {"challenges":[{"id":"original","action":"catch"}]}
            """);
        assertThrows(IOException.class, () -> ChallengeCatalogUpgrade.upgradeToSix(world, base, base));
        var staged = ChallengeCatalogUpgrade.migrate(world, base, base, base, base);
        assertEquals(world.get("challenges"), ChallengeCatalogUpgrade.upgradeToSix(staged, base, base).get("challenges"));
    }

    private static JsonObject resource(String name) throws IOException {
        String path = "/assets/cobbleverse_challenges/" + name + ".json";
        try (var input = ChallengeCatalogUpgradeTest.class.getResourceAsStream(path)) {
            assertNotNull(input, path);
            return JsonParser.parseReader(new InputStreamReader(input, StandardCharsets.UTF_8)).getAsJsonObject();
        }
    }

    private static JsonObject parse(String json) {
        return JsonParser.parseString(json).getAsJsonObject();
    }
}
