package com.cobbleverse.challenges.client;

import static org.junit.jupiter.api.Assertions.*;

import com.cobbleverse.challenges.TrainerJournal;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Test;

class TrainerJournalViewTest {

    @Test
    void clientSnapshotParsesTrainerJournalAndKeepsLegacyCompatibility() {
        var legacy = ClientChallengeState.Snapshot.read(JsonParser.parseString("{\"dailyCycle\":\"2026-12-25\"}").getAsJsonObject());
        assertNull(legacy.journal());

        var withJournal = ClientChallengeState.Snapshot.read(JsonParser.parseString("""
            {
              "dailyCycle": "2026-12-25",
              "journal": {
                "trackingSince": "2026-12-25T15:00:00Z",
                "firstCapture": {"species": "cobblemon:pikachu", "level": 12, "recordedAt": "2026-12-25T15:10:00Z"},
                "firstShiny": null,
                "firstLegendary": {"species": "cobblemon:articuno", "level": 70, "recordedAt": "2026-12-25T15:20:00Z"},
                "totalCaptures": 5,
                "totalShinies": 0,
                "completedMissions": 12,
                "bestStreak": 4
              }
            }
            """).getAsJsonObject());
        assertNotNull(withJournal.journal());
        assertEquals("2026-12-25T15:00:00Z", withJournal.journal().trackingSince());
        assertEquals(new TrainerJournal.CaptureRecord("cobblemon:pikachu", 12, "2026-12-25T15:10:00Z"),
            withJournal.journal().firstCapture());
        assertNull(withJournal.journal().firstShiny());
        assertEquals("cobblemon:articuno", withJournal.journal().firstLegendary().species());
        assertEquals(5, withJournal.journal().totalCaptures());
        assertEquals(0, withJournal.journal().totalShinies());
        assertEquals(12, withJournal.journal().completedMissions());
        assertEquals(4, withJournal.journal().bestStreak());
    }

    @Test
    void trainerJournalLayoutFitsCleanlyAcross1080pScalesAndHasCompleteTranslations() throws Exception {
        assertEquals("2026-12-25", TrainerJournalView.formatDate("2026-12-25T20:15:30Z"));
        assertEquals("2026-12-25", TrainerJournalView.formatDate("2026-12-25"));
        assertEquals("", TrainerJournalView.formatDate(""));
        assertEquals("Mr Mime", TrainerJournalView.prettySpeciesName("mr_mime"));
        assertEquals("Articuno", TrainerJournalView.prettySpeciesName("articuno"));

        for (int scale : new int[]{2, 3, 4}) {
            var layout = ChallengeScreen.Layout.create(1920 / scale, 1080 / scale);
            int viewW = layout.list().width();
            int viewH = layout.list().height() - 22;
            var metrics = TrainerJournalView.measure(viewW, 110, 150);
            assertEquals(2, metrics.statColumns(), "Expected 2x2 stat grid at scale " + scale);
            assertFalse(metrics.bannerTwoLines(), "Expected single-line banner at 1080p scale " + scale);
            assertTrue(metrics.statCardWidth() >= 190, "Stat cards should have ample width at scale " + scale);
            if (scale <= 3) {
                assertTrue(metrics.totalHeight() <= viewH, "Entire journal should fit without scrolling at scale " + scale);
            } else {
                assertTrue(metrics.totalHeight() > viewH && metrics.totalHeight() - viewH <= 90,
                    "Scale 4 should scroll cleanly within compact bounds");
            }
        }

        List<String> keys = List.of(
            "screen.cobbleverse_challenges.trainer_progression_tab",
            "screen.cobbleverse_challenges.trainer_journal_tab",
            "screen.cobbleverse_challenges.journal_tracking_since",
            "screen.cobbleverse_challenges.journal_no_record",
            "screen.cobbleverse_challenges.journal_total_captures",
            "screen.cobbleverse_challenges.journal_total_shinies",
            "screen.cobbleverse_challenges.journal_completed_missions",
            "screen.cobbleverse_challenges.journal_best_streak",
            "screen.cobbleverse_challenges.journal_streak_days",
            "screen.cobbleverse_challenges.journal_streak_one_day",
            "screen.cobbleverse_challenges.journal_milestones_heading",
            "screen.cobbleverse_challenges.journal_first_capture",
            "screen.cobbleverse_challenges.journal_first_shiny",
            "screen.cobbleverse_challenges.journal_first_legendary",
            "screen.cobbleverse_challenges.journal_species_level",
            "screen.cobbleverse_challenges.journal_loading"
        );
        for (String lang : List.of("en_us", "es_es")) {
            try (var in = TrainerJournalViewTest.class.getResourceAsStream("/assets/cobbleverse_challenges/lang/" + lang + ".json")) {
                assertNotNull(in, "Missing lang " + lang);
                JsonObject obj = JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
                for (String key : keys) {
                    assertTrue(obj.has(key) && !obj.get(key).getAsString().isBlank(),
                        "Missing or blank translation key " + key + " in " + lang);
                }
            }
        }
    }
}
