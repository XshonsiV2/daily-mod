package com.cobbleverse.challenges;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.List;
import org.junit.jupiter.api.Test;

class ChallengeRulesTest {
    private record Weighted(String id, int weight) {
    }

    @Test
    void weightedSelectionIsDeterministicUniqueAndUsesWeights() {
        List<Weighted> challenges = List.of(
            new Weighted("common", 9),
            new Weighted("rare", 1),
            new Weighted("other", 2)
        );

        assertEquals(
            ChallengeRules.selectWeighted(challenges, 3, "2025-01-01", "DAILY", Weighted::weight),
            ChallengeRules.selectWeighted(challenges, 3, "2025-01-01", "DAILY", Weighted::weight)
        );
        assertEquals(3, ChallengeRules.selectWeighted(challenges, 3, "cycle", "WEEKLY", Weighted::weight).size());
        assertTrue(ChallengeRules.selectWeighted(List.of(new Weighted("zero", 0)), 1, "cycle", "DAILY", Weighted::weight).isEmpty());

        int commonFirst = 0;
        for (int seed = 0; seed < 1_000; seed++) {
            if (ChallengeRules.selectWeighted(challenges, 1, Integer.toString(seed), "DAILY", Weighted::weight)
                .getFirst().id().equals("common")) {
                commonFirst++;
            }
        }
        assertTrue(commonFirst > 650 && commonFirst < 950, "selection should reflect configured weights");
    }

    @Test
    void progressIsCappedAndClaimsAreSingleUse() {
        assertEquals(0, ChallengeRules.advanceProgress(0, 0, 3));
        assertEquals(2, ChallengeRules.advanceProgress(1, 1, 3));
        assertEquals(3, ChallengeRules.advanceProgress(2, 20, 3));
        assertTrue(ChallengeRules.canClaim(3, 3, false));
        assertFalse(ChallengeRules.canClaim(2, 3, false));
        assertFalse(ChallengeRules.canClaim(3, 3, true));
    }

    @Test
    void dailyCheckSurvivesYearEndAndTheMondayBoundary() {
        var edge = ZonedDateTime.parse("2029-01-01T17:00:00Z");
        var before = edge.minusNanos(1);
        assertEquals(edge.toInstant(), ChallengeManager.nextDailyReset(before));
        assertEquals(edge.plusDays(1).toInstant(), ChallengeManager.nextDailyReset(edge));
        assertEquals("2028-12-31", ChallengeRules.dailyCycleKey(before));
        assertEquals("2028-12-25", ChallengeRules.weeklyCycleKey(before));
        assertEquals("2029-01-01", ChallengeRules.weeklyCycleKey(edge));
    }

    @Test
    void cyclesChangeAtTheConfiguredUtcResets() {
        ZonedDateTime beforeDaily = ZonedDateTime.of(2025, 1, 2, 16, 59, 0, 0, ZoneOffset.UTC);
        ZonedDateTime atDaily = beforeDaily.plusMinutes(1);
        assertEquals("2025-01-01", ChallengeRules.dailyCycleKey(beforeDaily));
        assertEquals("2025-01-02", ChallengeRules.dailyCycleKey(atDaily));

        ZonedDateTime beforeWeekly = ZonedDateTime.of(2025, 1, 6, 16, 59, 0, 0, ZoneOffset.UTC);
        ZonedDateTime atWeekly = beforeWeekly.plusMinutes(1);
        assertEquals("2024-12-30", ChallengeRules.weeklyCycleKey(beforeWeekly));
        assertEquals("2025-01-06", ChallengeRules.weeklyCycleKey(atWeekly));
    }
}
