package com.cobbleverse.challenges;

import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.JsonParser;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class TrainerJournalTest {

    @Test
    void trainerJournalRecordsFirstsOnceAndIncrementsTotals() {
        TrainerJournal journal = new TrainerJournal();
        Instant t0 = Instant.parse("2026-12-25T10:00:00Z");
        Instant t1 = Instant.parse("2026-12-25T10:05:00Z");
        Instant t2 = Instant.parse("2026-12-25T10:10:00Z");
        Instant t3 = Instant.parse("2026-12-25T10:15:00Z");

        assertTrue(journal.normalize(t0));
        TrainerJournal.View empty = journal.view(4, 2);
        assertEquals("2026-12-25T10:00:00Z", empty.trackingSince());
        assertNull(empty.firstCapture());
        assertNull(empty.firstShiny());
        assertNull(empty.firstLegendary());
        assertEquals(0, empty.totalCaptures());
        assertEquals(0, empty.totalShinies());
        assertEquals(4, empty.completedMissions());
        assertEquals(2, empty.bestStreak());

        // First normal capture
        assertTrue(journal.recordCapture("u1", "cobblemon:pikachu", 12, false, false, t1));
        // Duplicate receipt ignored
        assertFalse(journal.recordCapture("u1", "cobblemon:pikachu", 12, false, false, t1));
        // First shiny (also normal non-legendary) -> firstCapture stays Pikachu
        assertTrue(journal.recordCapture("u2", "cobblemon:eevee", 15, true, false, t2));
        // First legendary (also shiny) -> firstShiny stays Eevee, firstLegendary becomes Articuno
        assertTrue(journal.recordCapture("u3", "cobblemon:articuno", 70, true, true, t3));
        // Subsequent legendary does not overwrite firstLegendary
        assertTrue(journal.recordCapture("u4", "cobblemon:mewtwo", 70, false, true, t3.plusSeconds(30)));

        TrainerJournal.View view = journal.view(9, 5);
        assertEquals(4, view.totalCaptures());
        assertEquals(2, view.totalShinies());
        assertEquals(9, view.completedMissions());
        assertEquals(5, view.bestStreak());
        assertEquals(new TrainerJournal.CaptureRecord("cobblemon:pikachu", 12, "2026-12-25T10:05:00Z"), view.firstCapture());
        assertEquals(new TrainerJournal.CaptureRecord("cobblemon:eevee", 15, "2026-12-25T10:10:00Z"), view.firstShiny());
        assertEquals(new TrainerJournal.CaptureRecord("cobblemon:articuno", 70, "2026-12-25T10:15:00Z"), view.firstLegendary());
    }

    @Test
    void legacyStateLoadsWithoutDataLossCreatesBackupAndSurvivesRestart(@TempDir Path dir) throws Exception {
        UUID playerId = UUID.fromString("11111111-2222-3333-4444-555555555555");
        Path statePath = dir.resolve("state.json");
        String legacyJson = """
            {
              "dailyCycle": "2026-12-24",
              "weeklyCycle": "2026-12-21",
              "activeDailyIds": ["daily_001"],
              "activeWeeklyIds": ["weekly_001"],
              "updatedAt": "2026-12-24T12:00:00Z",
              "players": {
                "11111111-2222-3333-4444-555555555555": {
                  "dailyCycle": "2026-12-24",
                  "weeklyCycle": "2026-12-21",
                  "dailyProgress": { "daily_001": 2 },
                  "trainer": {
                    "xp": 540,
                    "missions": 14,
                    "dailyBoards": 2,
                    "weeklyBoards": 1,
                    "streak": 3,
                    "bestStreak": 6,
                    "lastStreakDay": "2026-12-24"
                  },
                  "history": [
                    {
                      "id": "daily_001",
                      "title": "Catch Pokemon",
                      "description": "Daily • 2026-12-23",
                      "difficulty": "easy",
                      "action": "catch",
                      "amount": 3,
                      "progress": 3,
                      "claimed": true
                    }
                  ]
                }
              }
            }
            """;
        Files.writeString(statePath, legacyJson, StandardCharsets.UTF_8);

        ChallengeManager manager = new ChallengeManager();
        assertTrue(manager.loadStateFrom(statePath));
        assertTrue(manager.hasPlayerForTest(playerId));
        assertEquals(14, manager.trainerForTest(playerId).missions);
        assertEquals(6, manager.trainerForTest(playerId).bestStreak);
        assertEquals(1, manager.historyCountForTest(playerId));

        Instant migrationInstant = Instant.parse("2026-12-25T15:00:00Z");
        TrainerJournal.View beforeCatch = manager.journalViewForTest(playerId, migrationInstant);
        // Never invent past capture dates or counts on legacy worlds
        assertEquals("2026-12-25T15:00:00Z", beforeCatch.trackingSince());
        assertNull(beforeCatch.firstCapture());
        assertNull(beforeCatch.firstShiny());
        assertNull(beforeCatch.firstLegendary());
        assertEquals(0, beforeCatch.totalCaptures());
        assertEquals(0, beforeCatch.totalShinies());
        assertEquals(14, beforeCatch.completedMissions());
        assertEquals(6, beforeCatch.bestStreak());

        // First write must create an untouched byte-identical backup of the legacy file
        manager.writeStateToForTest(statePath);
        Path backupPath = ChallengeManager.stateBackupPath(statePath);
        assertTrue(Files.exists(backupPath));
        assertEquals(legacyJson, Files.readString(backupPath, StandardCharsets.UTF_8));
        var upgradedJson = JsonParser.parseString(Files.readString(statePath, StandardCharsets.UTF_8)).getAsJsonObject();
        assertEquals(ChallengeManager.STATE_SCHEMA_VERSION, upgradedJson.get("schemaVersion").getAsInt());

        // Record captures, save, then simulate a full server restart with a new manager instance
        Instant catchInstant = Instant.parse("2026-12-25T15:10:00Z");
        assertTrue(manager.recordJournalCaptureForTest(playerId, "cobblemon:charmander", 8, false, false, catchInstant, "c1"));
        assertTrue(manager.recordJournalCaptureForTest(playerId, "cobblemon:zapdos", 70, true, true, catchInstant.plusSeconds(60), "c2"));
        manager.writeStateToForTest(statePath);
        // Existing backup must remain untouched after subsequent saves
        assertEquals(legacyJson, Files.readString(backupPath, StandardCharsets.UTF_8));

        ChallengeManager restarted = new ChallengeManager();
        assertTrue(restarted.loadStateFrom(statePath));
        assertEquals(14, restarted.trainerForTest(playerId).missions);
        assertEquals(6, restarted.trainerForTest(playerId).bestStreak);
        assertEquals(1, restarted.historyCountForTest(playerId));

        TrainerJournal.View afterRestart = restarted.journalViewForTest(playerId, catchInstant.plusSeconds(3600));
        assertEquals("2026-12-25T15:00:00Z", afterRestart.trackingSince());
        assertEquals(2, afterRestart.totalCaptures());
        assertEquals(1, afterRestart.totalShinies());
        assertEquals(14, afterRestart.completedMissions());
        assertEquals(6, afterRestart.bestStreak());
        assertEquals(new TrainerJournal.CaptureRecord("cobblemon:charmander", 8, "2026-12-25T15:10:00Z"), afterRestart.firstCapture());
        assertEquals(new TrainerJournal.CaptureRecord("cobblemon:zapdos", 70, "2026-12-25T15:11:00Z"), afterRestart.firstShiny());
        assertEquals(new TrainerJournal.CaptureRecord("cobblemon:zapdos", 70, "2026-12-25T15:11:00Z"), afterRestart.firstLegendary());
    }
}
