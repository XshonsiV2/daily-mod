package com.cobbleverse.challenges;

import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

final class PokemonOfTheDayTest {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    @Test
    void aggregateCandidatesExcludesLegendariesAndMythicalsAndCuratesRealHints() {
        var raw = List.of(
            new PokemonOfTheDay.RawSpawnEntry("cobblemon:mewtwo", true, Set.of("#cobblemon:is_overworld"), "any"),
            new PokemonOfTheDay.RawSpawnEntry("cobblemon:mew", true, Set.of("#cobblemon:is_jungle"), "day"),
            new PokemonOfTheDay.RawSpawnEntry("cobblemon:pikachu", false, Set.of("#cobblemon:is_overworld", "#cobblemon:is_forest"), "day"),
            new PokemonOfTheDay.RawSpawnEntry("cobblemon:gastly", false, Set.of("#cobblemon:is_spooky"), "night"),
            new PokemonOfTheDay.RawSpawnEntry("cobblemon:gastly", false, Set.of("#cobblemon:is_overworld"), "night")
        );

        var candidates = PokemonOfTheDay.aggregateCandidates(raw);
        assertEquals(2, candidates.size());
        assertEquals("cobblemon:gastly", candidates.get(0).species());
        // Specific habitat preferred over generic #cobblemon:is_overworld
        assertEquals(List.of("#cobblemon:is_spooky"), candidates.get(0).biomeHints());
        assertEquals("night", candidates.get(0).timeHint());

        assertEquals("cobblemon:pikachu", candidates.get(1).species());
        assertEquals(List.of("#cobblemon:is_forest"), candidates.get(1).biomeHints());
        assertEquals("day", candidates.get(1).timeHint());

        var day1 = PokemonOfTheDay.selectForCycle("2026-12-26", candidates, null, "WorldA");
        assertNotNull(day1);
        assertEquals("2026-12-26", day1.cycle);
        // Next day avoids repeating previous species when >=2 candidates exist
        var day2 = PokemonOfTheDay.selectForCycle("2026-12-27", candidates, day1.species, "WorldA");
        assertNotNull(day2);
        assertNotEquals(day1.species, day2.species);
    }

    @Test
    void baseRewardAndIvMedalUpgradesPayOnlyTheDifferenceWithNoDuplicates() {
        var config = PokemonOfTheDay.Config.defaults();
        var selection = new PokemonOfTheDay.DailySelection("2026-12-26", "cobblemon:eevee", List.of("#cobblemon:is_plains"), "day");
        var state = new PokemonOfTheDay.State();
        Map<String, ChallengeManager.Reward> pending = new HashMap<>();

        // Different species ignored
        var wrong = PokemonOfTheDay.onCapture(state, selection, config, "2026-12-26", "cobblemon:pikachu", 186, "p0", pending);
        assertFalse(wrong.matched());
        assertTrue(pending.isEmpty());

        // 1st catch: IV 95 (Normal) -> 500 CD base, 0 streak (day 1), 0 medal
        var c1 = PokemonOfTheDay.onCapture(state, selection, config, "2026-12-26", "cobblemon:eevee", 95, "p1", pending);
        assertTrue(c1.matched());
        assertTrue(c1.firstCatchToday());
        assertFalse(c1.medalUpgraded());
        assertEquals(500, c1.basePaid());
        assertEquals(0, c1.streakBonusPaid());
        assertEquals(0, c1.medalDiffPaid());
        assertEquals(500, c1.totalPaid());
        assertEquals(1, c1.currentStreak());
        assertEquals(500, pending.get(PokemonOfTheDay.payoutKey("2026-12-26", "base")).cobble_dollars);

        // Duplicate pokemon UUID ignored
        var dup = PokemonOfTheDay.onCapture(state, selection, config, "2026-12-26", "cobblemon:eevee", 180, "p1", pending);
        assertFalse(dup.matched());

        // 2nd catch: IV 110 (Silver) -> pays ONLY +250 CD medal difference
        var c2 = PokemonOfTheDay.onCapture(state, selection, config, "2026-12-26", "cobblemon:eevee", 110, "p2", pending);
        assertTrue(c2.matched());
        assertFalse(c2.firstCatchToday());
        assertTrue(c2.medalUpgraded());
        assertEquals(0, c2.basePaid());
        assertEquals(250, c2.medalDiffPaid());
        assertEquals(PokemonOfTheDay.MEDAL_SILVER, c2.medal());
        assertEquals(250, pending.get(PokemonOfTheDay.payoutKey("2026-12-26", "silver")).cobble_dollars);

        // 3rd catch: IV 125 (still Silver) -> pays 0 CD (no duplicate payout), updates bestIvSum
        var c3 = PokemonOfTheDay.onCapture(state, selection, config, "2026-12-26", "cobblemon:eevee", 125, "p3", pending);
        assertTrue(c3.matched());
        assertFalse(c3.medalUpgraded());
        assertEquals(0, c3.totalPaid());
        assertEquals(125, state.bestIvSum);

        // 4th catch: IV 135 (Gold) -> pays ONLY +750 CD difference (1000 - 250)
        var c4 = PokemonOfTheDay.onCapture(state, selection, config, "2026-12-26", "cobblemon:eevee", 135, "p4", pending);
        assertTrue(c4.matched());
        assertTrue(c4.medalUpgraded());
        assertEquals(750, c4.medalDiffPaid());
        assertEquals(PokemonOfTheDay.MEDAL_GOLD, c4.medal());
        assertEquals(750, pending.get(PokemonOfTheDay.payoutKey("2026-12-26", "gold")).cobble_dollars);

        // 5th catch: IV 186 (still Gold) -> pays 0 CD
        var c5 = PokemonOfTheDay.onCapture(state, selection, config, "2026-12-26", "cobblemon:eevee", 186, "p5", pending);
        assertTrue(c5.matched());
        assertEquals(0, c5.totalPaid());
        assertEquals(186, state.bestIvSum);

        // Total paid for the day across all tiers == 500 + 250 + 750 = 1500 CD
        int totalQueued = pending.values().stream().mapToInt(r -> r.cobble_dollars).sum();
        assertEquals(1_500, totalQueued);
    }

    @Test
    void directGoldCatchPaysBasePlusFullGoldAndStreakCapsAt500() {
        var config = PokemonOfTheDay.Config.defaults();
        var state = new PokemonOfTheDay.State();
        int[] expectedStreakBonuses = { 0, 100, 200, 300, 400, 500, 500 };

        for (int day = 0; day < expectedStreakBonuses.length; day++) {
            String cycle = "2026-12-" + (20 + day);
            var sel = new PokemonOfTheDay.DailySelection(cycle, "cobblemon:vulpix", List.of("#cobblemon:is_forest"), "any");
            Map<String, ChallengeManager.Reward> pending = new HashMap<>();
            int iv = day == 0 ? 150 : 80;
            var out = PokemonOfTheDay.onCapture(state, sel, config, cycle, "cobblemon:vulpix", iv, "u" + day, pending);
            assertTrue(out.matched());
            assertEquals(day + 1, out.currentStreak());
            assertEquals(expectedStreakBonuses[day], out.streakBonusPaid());
            if (day == 0) {
                assertEquals(500, out.basePaid());
                assertEquals(1_000, out.medalDiffPaid());
                assertEquals(1_500, out.totalPaid());
            } else {
                assertEquals(500 + expectedStreakBonuses[day], out.totalPaid());
            }
        }

        // Skipping a day resets streak back to 1 (+0 streak bonus)
        var skipSel = new PokemonOfTheDay.DailySelection("2026-12-29", "cobblemon:vulpix", List.of("#cobblemon:is_forest"), "any");
        var resetOut = PokemonOfTheDay.onCapture(state, skipSel, config, "2026-12-29", "cobblemon:vulpix", 70, "u-skip", new HashMap<>());
        assertEquals(1, resetOut.currentStreak());
        assertEquals(0, resetOut.streakBonusPaid());
        assertEquals(7, state.bestStreak);
    }

    @Test
    void journalRecordsDailyPokemonAndUpdatesSameDayMedalInPlace() {
        TrainerJournal journal = new TrainerJournal();
        Instant t1 = Instant.parse("2026-12-26T12:00:00Z");
        assertTrue(journal.recordDailyPokemon("2026-12-26", "cobblemon:eevee", 90, PokemonOfTheDay.MEDAL_NONE, 1, t1));
        assertTrue(journal.recordDailyPokemon("2026-12-26", "cobblemon:eevee", 140, PokemonOfTheDay.MEDAL_GOLD, 1, t1.plusSeconds(60)));

        var view = journal.view(0, 0);
        assertEquals(1, view.dailyPokemonCaptures());
        assertEquals(1, view.bestDailyPokemonStreak());
        assertEquals(1, view.recentDailyPokemon().size());
        assertEquals(140, view.recentDailyPokemon().getFirst().ivSum());
        assertEquals(PokemonOfTheDay.MEDAL_GOLD, view.recentDailyPokemon().getFirst().medal());
    }

    @Test
    void invalidPokemonDelDiaConfigFallsBackWithoutOverwriting(@TempDir Path tempDir) throws Exception {
        Path cfgPath = tempDir.resolve("pokemon_del_dia.json");
        String invalid = "{ \"enabled\": true, \"silver_iv_threshold\": 150, \"gold_iv_threshold\": 110 }";
        Files.writeString(cfgPath, invalid, StandardCharsets.UTF_8);

        var loaded = PokemonOfTheDay.Config.loadOrDefault(cfgPath, GSON);
        assertTrue(loaded.isEnabled());
        assertEquals(500, loaded.base_reward);
        assertEquals(110, loaded.silver_iv_threshold);
        assertEquals(135, loaded.gold_iv_threshold);
        assertEquals(250, loaded.silver_bonus);
        assertEquals(1_000, loaded.gold_bonus);
        assertEquals(100, loaded.streak_bonus_per_day);
        assertEquals(500, loaded.max_streak_bonus);
        assertEquals(invalid, Files.readString(cfgPath, StandardCharsets.UTF_8));
    }

    @Test
    void legacySaveLoadsWithZeroLossWhenDailyPokemonMissing(@TempDir Path tempDir) throws Exception {
        Path statePath = tempDir.resolve("state.json");
        UUID player = UUID.randomUUID();
        Files.writeString(statePath, """
            {
              "dailyCycle": "2026-12-25",
              "weeklyCycle": "2026-12-21",
              "players": {
                "%s": {
                  "dailyCycle": "2026-12-25",
                  "weeklyCycle": "2026-12-21",
                  "trainer": { "xp": 200, "missions": 3, "bestStreak": 1 },
                  "history": []
                }
              }
            }
            """.formatted(player), StandardCharsets.UTF_8);

        ChallengeManager manager = new ChallengeManager();
        assertTrue(manager.loadStateFrom(statePath));
        assertTrue(manager.hasPlayerForTest(player));
        var journal = manager.journalViewForTest(player, Instant.parse("2026-12-26T10:00:00Z"));
        assertEquals(0, journal.dailyPokemonCaptures());
        assertTrue(journal.recentDailyPokemon().isEmpty());
    }
}
