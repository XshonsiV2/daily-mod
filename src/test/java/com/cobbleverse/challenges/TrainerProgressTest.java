package com.cobbleverse.challenges;

import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.Gson;
import org.junit.jupiter.api.Test;

class TrainerProgressTest {
    private final TrainerProgress.Config config = new TrainerProgress.Config();

    @Test
    void fullBoardsPayOnceAndProgressSurvivesSerialization() {
        TrainerProgress progress = new TrainerProgress();
        progress.complete(config, "2026-12-05", "easy", true, true, false);
        progress.complete(config, "2026-12-05", "easy", true, true, true);
        assertEquals(2L * config.easyXp + config.dailyBonusXp + config.weeklyBonusXp, progress.xp);
        assertEquals(2, progress.missions);
        assertEquals(1, progress.dailyBoards);
        assertEquals(1, progress.weeklyBoards);

        Gson gson = new Gson();
        TrainerProgress restored = gson.fromJson(gson.toJson(progress), TrainerProgress.class);
        assertEquals(progress.view(config, "2026-12-06"), restored.view(config, "2026-12-06"));
    }

    @Test
    void soloStreakCountsOncePerDayAndExpiresAfterAMissedCycle() {
        TrainerProgress progress = new TrainerProgress();
        progress.complete(config, "2026-12-05", "easy", false, false, false);
        assertEquals(0, progress.view(config, "2026-12-05").streak());
        progress.complete(config, "2026-12-05", "easy", true, false, false);
        progress.complete(config, "2026-12-05", "normal", true, false, false);
        progress.complete(config, "2026-12-06", "easy", true, false, false);
        assertEquals(2, progress.view(config, "2026-12-07").streak());
        assertEquals(0, progress.view(config, "2026-12-08").streak());
        assertEquals(2, progress.view(config, "2026-12-08").bestStreak());
        progress.complete(config, "2026-12-08", "easy", true, false, false);
        assertEquals(1, progress.view(config, "2026-12-08").streak());
    }

    @Test
    void milestoneRequiresLevelAndCanOnlyBeReservedOnce() {
        TrainerProgress progress = new TrainerProgress();
        assertNull(progress.reserveMilestone(config, 3));
        progress.xp = 900;
        assertNotNull(progress.reserveMilestone(config, 3));
        TrainerProgress restored = new Gson().fromJson(new Gson().toJson(progress), TrainerProgress.class);
        assertNull(restored.reserveMilestone(config, 3));
        assertTrue(restored.view(config, "2026-12-06").milestones().getFirst().claimed());
    }
}
