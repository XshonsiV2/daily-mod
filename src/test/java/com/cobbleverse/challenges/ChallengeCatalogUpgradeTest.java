package com.cobbleverse.challenges;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import org.junit.jupiter.api.Test;

class ChallengeCatalogUpgradeTest {
    @Test
    void migratesUnchangedFieldsAndPreservesCustomEntriesAndRemovals() throws Exception {
        JsonObject configured = parse("""
            {"admin_setting":true,"challenges":[
              {"id":"base","period":"DAILY","action":"mine","amount":20,"difficulty":"normal","description":"Custom description","rewards":{"cobble_dollars":111}},
              {"id":"edited","period":"DAILY","action":"mine","amount":30,"difficulty":"normal","description":"Old edited"},
              {"id":"custom","description":"Other quest"},
              {"id":"extra_collision","description":"Custom collision"}
            ]}
            """);
        JsonObject legacy = parse("""
            {"challenges":[
              {"id":"base","period":"DAILY","action":"mine","amount":20,"difficulty":"normal","description":"Old base"},
              {"id":"edited","period":"DAILY","action":"mine","amount":20,"difficulty":"normal","description":"Old edited"},
              {"id":"removed","period":"DAILY","action":"mine","amount":20,"difficulty":"normal","description":"Old removed"}
            ]}
            """);
        JsonObject defaults = parse("""
            {"challenges":[
              {"id":"base","difficulty":"easy","description":"New base","rewards":{"cobble_dollars":750}},
              {"id":"edited","difficulty":"easy","description":"New edited"},
              {"id":"removed","difficulty":"easy","description":"New removed"},
              {"id":"extra_collision","description":"Packaged collision"},
              {"id":"extra","description":"New quest"}
            ]}
            """);

        assertTrue(ChallengeCatalogUpgrade.needsUpgrade(configured));
        JsonObject updated = ChallengeCatalogUpgrade.merge(configured, defaults, legacy);
        assertFalse(ChallengeCatalogUpgrade.needsUpgrade(updated));
        assertTrue(updated.get("admin_setting").getAsBoolean());
        JsonArray rows = updated.getAsJsonArray("challenges");
        assertEquals(5, rows.size());
        JsonObject base = rows.get(0).getAsJsonObject();
        assertEquals("easy", base.get("difficulty").getAsString());
        assertEquals("Custom description", base.get("description").getAsString());
        assertEquals(111, base.getAsJsonObject("rewards").get("cobble_dollars").getAsInt());
        assertEquals(configured.getAsJsonArray("challenges").get(1), rows.get(1));
        assertEquals(configured.getAsJsonArray("challenges").get(2), rows.get(2));
        assertEquals(configured.getAsJsonArray("challenges").get(3), rows.get(3));
        assertEquals("extra", rows.get(4).getAsJsonObject().get("id").getAsString());
        assertEquals(updated, ChallengeCatalogUpgrade.merge(updated, defaults, legacy));
    }

    @Test
    void declinesMalformedVersionMetadata() {
        assertThrows(IOException.class, () -> ChallengeCatalogUpgrade.needsUpgrade(parse("""
            {"catalog_version":{"admin":"version"}}
            """)));
    }

    private static JsonObject parse(String json) {
        return JsonParser.parseString(json).getAsJsonObject();
    }
}
