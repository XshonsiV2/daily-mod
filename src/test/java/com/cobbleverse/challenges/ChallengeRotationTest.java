package com.cobbleverse.challenges;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.cobbleverse.challenges.ChallengeManager.Challenge;
import com.cobbleverse.challenges.ChallengeManager.ChallengePeriod;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

class ChallengeRotationTest {
    @Test
    void selectsTenDailyAndFiveWeeklyWithTheRequestedDifficultyQuotas() {
        List<Challenge> pool = pool();
        var daily = ChallengeRotation.select(pool, ChallengePeriod.DAILY, "2026-12-06");
        var weekly = ChallengeRotation.select(pool, ChallengePeriod.WEEKLY, "2026-11-30");
        assertEquals(Map.of("easy", 4L, "normal", 4L, "hard", 2L), difficulties(daily));
        assertEquals(Map.of("easy", 1L, "normal", 1L, "hard", 2L, "elite", 1L), difficulties(weekly));

        Map<String, Integer> progress = new HashMap<>();
        weekly.stream().filter(quest -> !quest.difficulty.equals("elite"))
            .forEach(quest -> progress.put(quest.id, quest.amount));
        assertTrue(ChallengeManager.boardCompleted(weekly, progress, true));
        progress.remove(weekly.getFirst().id);
        assertFalse(ChallengeManager.boardCompleted(weekly, progress, true));
    }

    @Test
    void avoidsRecentRepetitionsAndSpreadsActivitiesWithStableResults() {
        List<Challenge> pool = pool();
        LocalDate start = LocalDate.of(2026, 12, 7);
        for (ChallengePeriod period : ChallengePeriod.values()) {
            var recent = new ArrayList<List<String>>();
            for (int cycle = 0; cycle < 16; cycle++) {
                String key = start.plusDays((period == ChallengePeriod.DAILY ? 1L : 7L) * cycle).toString();
                List<Challenge> selected = ChallengeRotation.select(pool, period, key);
                List<String> ids = ChallengeManager.challengeIds(selected);
                assertEquals(ids, ChallengeManager.challengeIds(ChallengeRotation.select(pool.reversed(), period, key)));
                assertEquals(ids.size(), new HashSet<>(ids).size());
                for (List<String> previous : recent) {
                    assertTrue(Collections.disjoint(ids, previous), "recent board repeats a mission");
                }
                recent.add(ids);
                if (recent.size() > 3) recent.removeFirst();
                assertTrue(selected.stream().map(quest -> quest.action).distinct().count() >= 4);
            }
        }
    }

    @Test
    void countsAllStagesAndAvoidsEquivalentPairsInEitherOrder() {
        // All these ids share a rotation group. Three rows use the same pair of activities.
        var linked = quest("a", "catch_train");
        var samePair = quest("e", "catch_unique", "train_xp");
        var reversed = quest("i", "train", "habitat_catch");
        linked.weight = samePair.weight = reversed.weight = 100_000;
        var alternatives = List.of(quest("m", "catch", "scan"), quest("q", "catch", "evolve"),
            quest("u", "catch", "craft_ball"));
        var pool = new ArrayList<>(alternatives);
        pool.addAll(List.of(linked, samePair, reversed));
        var selected = ChallengeRotation.select(pool, ChallengePeriod.DAILY, "2026-12-07");
        assertEquals(4, selected.size());
        assertTrue(selected.containsAll(alternatives));
        assertEquals(selected, ChallengeRotation.select(pool.reversed(), ChallengePeriod.DAILY, "2026-12-07"));
    }

    @Test
    void avoidsOverusingASecondaryStageAcrossDifficultyBands() {
        var easy = quest("a", "catch", "train");
        var common = quest("e", "scan", "train_xp");
        var fresh = quest("i", "scan", "craft");
        easy.period = common.period = fresh.period = ChallengePeriod.WEEKLY;
        common.difficulty = fresh.difficulty = "normal";
        common.weight = 100_000;
        var selected = ChallengeRotation.select(List.of(easy, common, fresh), ChallengePeriod.WEEKLY, "2026-12-07");
        assertEquals(List.of(easy, fresh), selected);
    }

    @Test
    void keepsWeightsWithinTiesAndFillsSmallPoolsWithoutCompoundTrades() {
        var likely = quest("a", "catch");
        var rare = quest("e", "catch_unique");
        var trade = quest("i", "scan", "trade");
        likely.weight = 100;
        int first = 0;
        var start = LocalDate.of(2026, 12, 7);
        for (int day = 0; day < 100; day++) {
            var selected = ChallengeRotation.select(List.of(rare, trade, likely), ChallengePeriod.DAILY,
                start.plusDays(day).toString());
            assertEquals(2, selected.size());
            assertFalse(selected.contains(trade));
            if (selected.getFirst() == likely) first++;
        }
        assertTrue(first > 90);
    }

    private static Challenge quest(String id, String... actions) {
        var quest = new Challenge();
        quest.id = id;
        quest.period = ChallengePeriod.DAILY;
        quest.action = actions[0];
        quest.difficulty = "easy";
        quest.weight = 1;
        if (actions.length > 1) {
            quest.objectives = new ArrayList<>();
            for (String action : actions) {
                var stage = new Challenge();
                stage.action = action;
                quest.objectives.add(stage);
            }
        }
        return quest;
    }

    private static Map<String, Long> difficulties(List<Challenge> quests) {
        return quests.stream().collect(Collectors.groupingBy(quest -> quest.difficulty, Collectors.counting()));
    }

    private static List<Challenge> pool() {
        var challenges = new ArrayList<Challenge>();
        for (ChallengePeriod period : ChallengePeriod.values()) {
            for (String difficulty : List.of("easy", "normal", "hard", "elite")) {
                for (String action : List.of("catch", "defeat", "craft", "scan", "train", "berry")) {
                    for (int index = 0; index < 12; index++) {
                        var quest = new Challenge();
                        quest.id = (period.name() + "_" + difficulty + "_" + action + "_" + index).toLowerCase(java.util.Locale.ROOT);
                        quest.period = period;
                        quest.difficulty = difficulty;
                        quest.action = action;
                        quest.weight = 1;
                        quest.amount = 4;
                        challenges.add(quest);
                    }
                }
            }
        }
        return challenges;
    }
}
