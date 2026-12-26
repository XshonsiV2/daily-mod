package com.cobbleverse.challenges.client;

import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class DailyChestClientTest {
    @Test
    void snapshotReadsDailyChestAndKeepsBackwardCompatibility() {
        var legacy = ClientChallengeState.Snapshot.read(JsonParser.parseString("{\"dailyCycle\":\"2026-12-25\"}").getAsJsonObject());
        assertNull(legacy.dailyChest());

        var withChest = ClientChallengeState.Snapshot.read(JsonParser.parseString("""
            {
              "dailyCycle": "2026-12-25",
              "dailyChest": {
                "cycle": "2026-12-25",
                "status": "locked",
                "claimedDaily": 2,
                "requiredDaily": 5,
                "totalDaily": 10,
                "rewardDollars": 0,
                "rewardItems": {}
              }
            }
            """).getAsJsonObject());
        assertNotNull(withChest.dailyChest());
        assertTrue(withChest.dailyChest().locked());
        assertEquals(2, withChest.dailyChest().cappedClaimed());
        assertEquals(5, withChest.dailyChest().effectiveRequired());
        assertEquals(10, withChest.dailyChest().totalDaily());

        var openedChest = ClientChallengeState.Snapshot.read(JsonParser.parseString("""
            {
              "dailyCycle": "2026-12-25",
              "dailyChest": {
                "cycle": "2026-12-25",
                "status": "opened",
                "claimedDaily": 7,
                "requiredDaily": 5,
                "totalDaily": 10,
                "rewardDollars": 0,
                "rewardItems": {"cobblemon:great_ball": 2}
              }
            }
            """).getAsJsonObject());
        assertTrue(openedChest.dailyChest().opened());
        assertEquals(5, openedChest.dailyChest().cappedClaimed());
        assertEquals(Map.of("cobblemon:great_ball", 2), openedChest.dailyChest().rewardItems());
    }

    @Test
    void dailyChestTranslationsExistInEnglishAndSpanish() throws Exception {
        List<String> keys = List.of(
            "screen.cobbleverse_challenges.daily_chest_title",
            "screen.cobbleverse_challenges.daily_chest_locked",
            "screen.cobbleverse_challenges.daily_chest_locked_progress",
            "screen.cobbleverse_challenges.daily_chest_open",
            "screen.cobbleverse_challenges.daily_chest_retry",
            "screen.cobbleverse_challenges.daily_chest_opened",
            "screen.cobbleverse_challenges.daily_chest_need_tag",
            "screen.cobbleverse_challenges.daily_chest_need_one_tag",
            "screen.cobbleverse_challenges.daily_chest_ready_tag",
            "screen.cobbleverse_challenges.daily_chest_pending_tag",
            "screen.cobbleverse_challenges.daily_chest_tip_locked",
            "screen.cobbleverse_challenges.daily_chest_tip_available",
            "screen.cobbleverse_challenges.daily_chest_tip_pending",
            "screen.cobbleverse_challenges.daily_chest_tip_opened",
            "message.cobbleverse_challenges.daily_chest_locked",
            "message.cobbleverse_challenges.daily_chest_already_opened",
            "message.cobbleverse_challenges.daily_chest_opened",
            "message.cobbleverse_challenges.daily_chest_pending"
        );
        for (String lang : List.of("en_us", "es_es")) {
            try (var in = DailyChestClientTest.class.getResourceAsStream("/assets/cobbleverse_challenges/lang/" + lang + ".json")) {
                assertNotNull(in, "Missing lang " + lang);
                JsonObject obj = JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
                for (String key : keys) {
                    assertTrue(obj.has(key) && !obj.get(key).getAsString().isBlank(),
                        "Missing or blank key " + key + " in " + lang);
                }
            }
        }
    }
}
