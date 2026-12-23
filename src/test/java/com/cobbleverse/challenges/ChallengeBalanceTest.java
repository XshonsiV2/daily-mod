package com.cobbleverse.challenges;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.cobbleverse.challenges.ChallengeManager.Challenge;
import com.cobbleverse.challenges.ChallengeManager.ChallengePeriod;
import com.google.gson.Gson;
import com.google.gson.JsonParser;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class ChallengeBalanceTest {
    private static final Set<String> CONDITIONAL = Set.of("battle", "hatch", "heal", "breed");
    private final TrainerProgress.Config config = new TrainerProgress.Config();

    @Test
    void simulatesActualRewardAmountsAndLevelCurveForThreeActivityPatterns() throws Exception {
        List<Challenge> catalog = catalog();
        ChallengeRotation.validate(catalog);
        for (int duration : List.of(7, 30, 90)) {
            long previous = 0;
            long previousCash = 0;
            for (Activity activity : Activity.values()) {
                Result result = simulate(catalog, duration, activity);
                assertTrue(result.xp > previous);
                assertTrue(result.level <= 22);
                assertTrue(result.cash > previousCash);
                previous = result.xp;
                previousCash = result.cash;
                System.out.printf("%s %d days: %d XP, level %d, %d CD%n",
                    activity, duration, result.xp, result.level, result.cash);
            }
        }
        assertEquals(198, 4 * config.easyXp + 4 * config.normalXp + 2 * config.hardXp + config.dailyBonusXp);
        assertEquals(191, config.easyXp + config.normalXp + 2 * config.hardXp
            + config.eliteXp + config.weeklyBonusXp);
    }

    @Test
    void fullCatalogAvoidsTheThreePreviousBoardsAndKeepsBudgetsStable() throws Exception {
        var catalog = catalog();
        for (var period : ChallengePeriod.values()) {
            var recent = new ArrayList<Set<String>>();
            int step = period == ChallengePeriod.DAILY ? 1 : 7;
            int budget = -1;
            for (int cycle = 0; cycle < 90; cycle++) {
                var day = LocalDate.of(2026, 12, 7).plusDays((long) cycle * step);
                var board = ChallengeRotation.select(catalog, period, day.toString());
                var ids = Set.copyOf(ChallengeManager.challengeIds(board));
                assertEquals(step == 1 ? 10 : 5, ids.size());
                for (var previous : recent) assertTrue(java.util.Collections.disjoint(previous, ids));
                recent.add(ids);
                if (recent.size() > 3) recent.removeFirst();
                int cash = board.stream().mapToInt(q -> q.rewards.cobble_dollars).sum();
                if (budget == -1) budget = cash;
                assertEquals(budget, cash);
            }
        }
    }

    @Test
    void updatesStockXpRatesAndPreservesAdministratorRatesAndCurve() {
        var original = JsonParser.parseString("""
            {"easyXp":45,"normalXp":80,"hardXp":115,"eliteXp":150,"dailyBonusXp":65,"weeklyBonusXp":180,
             "levelBaseXp":250,"maxLevel":40,"custom_setting":true}
            """).getAsJsonObject();
        var custom = original.deepCopy();
        custom.addProperty("easyXp", 51);
        assertFalse(TrainerProgress.Config.updateStockBalance(custom));
        assertEquals(51, custom.get("easyXp").getAsInt());
        assertEquals(180, custom.get("weeklyBonusXp").getAsInt());
        assertTrue(TrainerProgress.Config.updateStockBalance(original));
        assertEquals(10, original.get("easyXp").getAsInt());
        assertEquals(250, original.get("levelBaseXp").getAsInt());
        assertEquals(40, original.get("maxLevel").getAsInt());
        assertTrue(original.get("custom_setting").getAsBoolean());
        assertFalse(TrainerProgress.Config.updateStockBalance(original));
    }

    private Result simulate(List<Challenge> catalog, int duration, Activity activity) {
        var trainer = new TrainerProgress();
        LocalDate first = LocalDate.of(2026, 12, 7);
        int cash = 0;
        for (int day = 0; day < duration; day++) {
            String key = first.plusDays(day).toString();
            int weekday = day % 7;
            var daily = ChallengeRotation.select(catalog, ChallengePeriod.DAILY, key);
            assertEquals(10, daily.size());
            int[] slots = switch (activity) {
                case CASUAL -> weekday == 0 || weekday == 2 || weekday == 5 ? new int[] {0, 1, 4} : new int[0];
                case REGULAR -> weekday == 5 ? new int[] {0, 1, 2, 3, 4, 5, 6, 7, 8, 9}
                    : weekday < 2 || weekday == 3 || weekday == 4 ? new int[] {0, 1, 2, 3, 4, 5, 6, 8} : new int[0];
                case FULL -> new int[] {0, 1, 2, 3, 4, 5, 6, 7, 8, 9};
            };
            for (int slot : slots) {
                Challenge challenge = daily.get(slot);
                trainer.complete(config, key, challenge.difficulty, true, slots.length == 10, false);
                cash += challenge.rewards.cobble_dollars;
            }
            if (weekday == 6) {
                var weekly = ChallengeRotation.select(catalog, ChallengePeriod.WEEKLY, first.plusDays(day - 6).toString());
                assertEquals(5, weekly.size());
                int complete = switch (activity) { case CASUAL -> 1; case REGULAR -> 3; case FULL -> 5; };
                for (int slot = 0; slot < complete; slot++) {
                    Challenge challenge = weekly.get(slot);
                    trainer.complete(config, key, challenge.difficulty, false, false, slot == 3);
                    cash += challenge.rewards.cobble_dollars;
                }
            }
        }
        return new Result(trainer.xp, trainer.view(config, first.plusDays(duration - 1).toString()).level(), cash);
    }

    private static List<Challenge> catalog() throws Exception {
        String path = "/assets/cobbleverse_challenges/catalog.json";
        try (var input = ChallengeBalanceTest.class.getResourceAsStream(path)) {
            var rows = JsonParser.parseReader(new InputStreamReader(input, StandardCharsets.UTF_8)).getAsJsonObject()
                .getAsJsonArray("challenges");
            var gson = new Gson();
            List<Challenge> result = new ArrayList<>();
            for (var row : rows) {
                Challenge challenge = gson.fromJson(row, Challenge.class);
                if (challenge.stages().stream().noneMatch(stage -> CONDITIONAL.contains(stage.action))) result.add(challenge);
            }
            return result;
        }
    }

    private enum Activity { CASUAL, REGULAR, FULL }
    private record Result(long xp, int level, int cash) {}
}
