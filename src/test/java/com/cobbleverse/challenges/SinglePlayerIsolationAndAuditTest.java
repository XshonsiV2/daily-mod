package com.cobbleverse.challenges;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Path;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

final class SinglePlayerIsolationAndAuditTest {

    @Test
    void stopClearsAllWorldStateSoSwitchingWorldsNeverBleedsProgress(@TempDir Path tempDir) throws Exception {
        UUID player = UUID.fromString("aaaaaaaa-bbbb-cccc-dddd-eeeeeeeeeeee");
        Path worldAState = tempDir.resolve("worldA/state.json");
        Path worldBState = tempDir.resolve("worldB/state.json");

        ChallengeManager manager = new ChallengeManager();
        // Populate World A state: journal capture, daily chest claim, daily board
        ChallengeManager.Challenge daily = new ChallengeManager.Challenge();
        daily.id = "daily_001";
        daily.period = ChallengeManager.ChallengePeriod.DAILY;
        daily.action = "catch";
        daily.amount = 1;
        daily.title = "Catch";
        daily.description = "Catch 1";
        daily.difficulty = "easy";
        daily.rewards = new ChallengeManager.Reward();
        daily.rewards.cobble_dollars = 500;

        manager.configureDailyBoardForTest("2026-12-26", List.of(daily), DailyChest.Config.defaults());
        manager.setDailyClaimedForTest(player, "2026-12-26", Set.of("daily_001"));
        assertTrue(manager.recordJournalCaptureForTest(player, "cobblemon:pikachu", 15, true, false,
            Instant.parse("2026-12-26T10:00:00Z"), "cap-world-a"));
        manager.writeStateToForTest(worldAState);

        // Leave World A (stop clears all in-memory state)
        manager.stop();
        assertFalse(manager.hasPlayerForTest(player));

        // Load empty/fresh World B — NOTHING from World A may exist!
        assertFalse(manager.loadStateFrom(worldBState));
        assertFalse(manager.hasPlayerForTest(player));
        var chestB = manager.dailyChestViewForTest(player);
        assertEquals(0, chestB.claimedDaily());
        assertTrue(chestB.locked());
        var journalB = manager.journalViewForTest(player, Instant.parse("2026-12-26T11:00:00Z"));
        assertEquals(0, journalB.totalCaptures());
        assertNull(journalB.firstCapture());
        assertNull(journalB.firstShiny());

        // Reload World A — World A's progress is completely intact!
        manager.stop();
        assertTrue(manager.loadStateFrom(worldAState));
        assertTrue(manager.hasPlayerForTest(player));
        var journalA = manager.journalViewForTest(player, Instant.parse("2026-12-26T12:00:00Z"));
        assertEquals(1, journalA.totalCaptures());
        assertEquals(1, journalA.totalShinies());
        assertEquals("cobblemon:pikachu", journalA.firstCapture().species());
    }

    @Test
    void voluntaryAndPotdPayoutKeysAreDistinctAndRejectStaleOrDuplicateClaims() {
        var voluntary = new VoluntaryChallenges();
        var vState = new VoluntaryChallenges.State();
        var vConfig = VoluntaryChallenges.Config.defaults();
        UUID player = UUID.randomUUID();
        Map<String, ChallengeManager.Reward> pending = new HashMap<>();

        // Stale weekly cycle claim rejected
        assertEquals(VoluntaryChallenges.ActionResult.OK,
            voluntary.activate(player, vState, vConfig, "2026-12-21", VoluntaryChallenges.CLASSIC_HUNTER, ""));
        for (int i = 0; i < 5; i++) {
            assertTrue(voluntary.onCapture(vState, vConfig, "2026-12-21", "cobblemon:sp" + i, 25, "cobblemon:poke_ball", "u" + i));
        }
        assertEquals(VoluntaryChallenges.ActionResult.STALE_CYCLE,
            voluntary.prepareClaim(vState, vConfig, "2026-12-21", "2026-12-14", VoluntaryChallenges.CLASSIC_HUNTER, pending));
        assertTrue(pending.isEmpty());

        // Valid claim queues once; second call sees PENDING_PAYOUT without duplicating
        assertEquals(VoluntaryChallenges.ActionResult.OK,
            voluntary.prepareClaim(vState, vConfig, "2026-12-21", "2026-12-21", VoluntaryChallenges.CLASSIC_HUNTER, pending));
        assertEquals(1, pending.size());
        assertEquals(VoluntaryChallenges.ActionResult.PENDING_PAYOUT,
            voluntary.prepareClaim(vState, vConfig, "2026-12-21", "2026-12-21", VoluntaryChallenges.CLASSIC_HUNTER, pending));
        assertEquals(1, pending.size());

        // Pokémon of the Day keys never collide with Voluntary or Daily Chest keys
        var potdState = new PokemonOfTheDay.State();
        var potdCfg = PokemonOfTheDay.Config.defaults();
        var sel = new PokemonOfTheDay.DailySelection("2026-12-26", "cobblemon:eevee", List.of("#cobblemon:is_plains"), "day");
        var out = PokemonOfTheDay.onCapture(potdState, sel, potdCfg, "2026-12-26", "cobblemon:eevee", 145, "p-gold", pending);
        assertTrue(out.matched());
        assertEquals(3, pending.size()); // 1 voluntary + POTD/base + POTD/gold
        assertEquals(2_500, pending.get(VoluntaryChallenges.payoutKey("2026-12-21", VoluntaryChallenges.CLASSIC_HUNTER)).cobble_dollars);
        assertEquals(500, pending.get(PokemonOfTheDay.payoutKey("2026-12-26", "base")).cobble_dollars);
        assertEquals(1_000, pending.get(PokemonOfTheDay.payoutKey("2026-12-26", "gold")).cobble_dollars);
    }
}
