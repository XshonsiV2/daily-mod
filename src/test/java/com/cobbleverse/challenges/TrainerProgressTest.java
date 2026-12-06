package com.cobbleverse.challenges;

import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.Gson;
import com.google.gson.JsonParser;
import java.util.List;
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

    @Test
    void stockMilestonesUpgradeWithoutChangingTheTrainerOrReopeningPaidLevels() throws Exception {
        Gson gson = new Gson();
        var settings = JsonParser.parseString("""
            {"balanceRevision":2,"easyXp":44,"milestones":[
              {"level":3,"item":"cobblemon:great_ball","count":5},
              {"level":5,"item":"cobblemon:ultra_ball","count":5},
              {"level":10,"item":"cobblemon:rare_candy","count":2},
              {"level":16,"item":"cobblemon:rare_candy","count":3},
              {"level":24,"item":"cobblemon:rare_candy","count":4},
              {"level":30,"item":"cobblemon:rare_candy","count":5}]}
            """).getAsJsonObject();
        assertTrue(TrainerProgress.Config.updateMilestoneRewards(settings, gson));
        assertFalse(TrainerProgress.Config.updateMilestoneRewards(settings, gson));
        var upgraded = gson.fromJson(settings, TrainerProgress.Config.class);
        upgraded.validate();
        assertEquals(44, upgraded.easyXp);
        assertEquals(List.of(3, 5, 8, 10, 13, 16, 20, 24, 27, 30),
            upgraded.milestones.stream().map(TrainerProgress.Milestone::level).toList());
        assertEquals(List.of(5000, 10000, 15000, 25000, 35000, 50000, 75000, 100000, 150000, 250000),
            upgraded.milestones.stream().map(TrainerProgress.Milestone::cobbleDollars).toList());
        var trainer = gson.fromJson("""
            {"xp":40000,"streak":6,"bestStreak":10,"claimedMilestones":[3,5,10,16,24,30]}
            """, TrainerProgress.class);
        assertNull(trainer.reserveMilestone(upgraded, 30));
        var retroactive = trainer.reserveMilestone(upgraded, 8);
        assertNotNull(retroactive);
        assertEquals(List.of(new TrainerProgress.MilestoneItem("cobblemon:dusk_ball", 5),
            new TrainerProgress.MilestoneItem("cobblemon:rare_candy", 5)), retroactive.items());
        var restored = gson.fromJson(gson.toJson(trainer), TrainerProgress.class);
        assertNull(restored.reserveMilestone(upgraded, 8));
        assertNotNull(restored.reserveMilestone(upgraded, 27));
        assertEquals(40000, restored.xp);
        assertEquals(6, restored.streak);
        assertEquals(10, restored.bestStreak);
        var finalReward = restored.view(upgraded, "2026-12-06").milestones().getLast();
        assertTrue(finalReward.claimed());
        assertEquals(250000, finalReward.cobbleDollars());
        assertEquals(List.of(new TrainerProgress.MilestoneItem("cobblemon:master_ball", 1),
            new TrainerProgress.MilestoneItem("cobblemon:rare_candy", 30),
            new TrainerProgress.MilestoneItem("cobblemon:exp_candy_xl", 20)), finalReward.items());
    }

    @Test
    void retainsCustomMilestonesAndRejectsDuplicateItemIds() throws Exception {
        Gson gson = new Gson();
        var settings = JsonParser.parseString("""
            {"milestones":[{"level":4,"item":"cobblemon:great_ball","count":7},
            {"level":9,"cobbleDollars":4500,"items":[]}]}
            """).getAsJsonObject();
        assertTrue(TrainerProgress.Config.updateMilestoneRewards(settings, gson));
        var custom = gson.fromJson(settings, TrainerProgress.Config.class);
        custom.validate();
        assertEquals(List.of(new TrainerProgress.MilestoneItem("cobblemon:great_ball", 7)),
            custom.milestones.getFirst().items());
        assertEquals(4500, custom.milestones.getLast().cobbleDollars());
        var item = new TrainerProgress.MilestoneItem("cobblemon:rare_candy", 1);
        custom.milestones = List.of(new TrainerProgress.Milestone(8, 5000, item, item));
        assertThrows(java.io.IOException.class, custom::validate);
    }
}
