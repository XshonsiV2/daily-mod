package com.cobbleverse.challenges;

import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

final class VoluntaryChallengesTest {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final String WEEK_1 = "2026-12-21";
    private static final String WEEK_2 = "2026-12-28";

    @Test
    void classicHunterRequiresFiveDistinctSpeciesLv20PlusPokeBallOnly() {
        var engine = new VoluntaryChallenges();
        var state = new VoluntaryChallenges.State();
        var config = VoluntaryChallenges.Config.defaults();
        UUID player = UUID.randomUUID();

        assertEquals(VoluntaryChallenges.ActionResult.OK,
            engine.activate(player, state, config, WEEK_1, VoluntaryChallenges.CLASSIC_HUNTER, ""));

        // Wrong ball ignored
        assertFalse(engine.onCapture(state, config, WEEK_1, "cobblemon:pikachu", 25, "cobblemon:great_ball", "u1"));
        assertFalse(engine.onCapture(state, config, WEEK_1, "cobblemon:pikachu", 25, "cobblemon:ultra_ball", "u2"));
        // Below level 20 ignored
        assertFalse(engine.onCapture(state, config, WEEK_1, "cobblemon:pikachu", 19, "cobblemon:poke_ball", "u3"));
        assertEquals(0, state.progress);

        // Distinct species Lv20+ with cobblemon:poke_ball count
        assertTrue(engine.onCapture(state, config, WEEK_1, "cobblemon:pikachu", 20, "cobblemon:poke_ball", "u4"));
        // Duplicate species ignored
        assertFalse(engine.onCapture(state, config, WEEK_1, "cobblemon:pikachu", 30, "cobblemon:poke_ball", "u5"));
        assertTrue(engine.onCapture(state, config, WEEK_1, "cobblemon:eevee", 22, "cobblemon:poke_ball", "u6"));
        assertTrue(engine.onCapture(state, config, WEEK_1, "cobblemon:gastly", 24, "cobblemon:poke_ball", "u7"));
        assertTrue(engine.onCapture(state, config, WEEK_1, "cobblemon:growlithe", 28, "cobblemon:poke_ball", "u8"));
        assertFalse(state.completed);
        assertTrue(engine.onCapture(state, config, WEEK_1, "cobblemon:staryu", 35, "cobblemon:poke_ball", "u9"));
        assertEquals(5, state.progress);
        assertTrue(state.completed);

        // Claim pays 2,500 CD once per week
        Map<String, ChallengeManager.Reward> pending = new HashMap<>();
        assertEquals(VoluntaryChallenges.ActionResult.OK,
            engine.prepareClaim(state, config, WEEK_1, WEEK_1, VoluntaryChallenges.CLASSIC_HUNTER, pending));
        String key = VoluntaryChallenges.payoutKey(WEEK_1, VoluntaryChallenges.CLASSIC_HUNTER);
        assertTrue(pending.containsKey(key));
        assertEquals(2_500, pending.get(key).cobble_dollars);
        assertEquals("", state.activeId);

        // Double claim while pending returns PENDING_PAYOUT; after completion returns ALREADY_CLAIMED_WEEK
        assertEquals(VoluntaryChallenges.ActionResult.PENDING_PAYOUT,
            engine.prepareClaim(state, config, WEEK_1, WEEK_1, VoluntaryChallenges.CLASSIC_HUNTER, pending));
        pending.remove(key);
        assertEquals(VoluntaryChallenges.ActionResult.ALREADY_CLAIMED_WEEK,
            engine.prepareClaim(state, config, WEEK_1, WEEK_1, VoluntaryChallenges.CLASSIC_HUNTER, pending));
        assertEquals(VoluntaryChallenges.ActionResult.ALREADY_CLAIMED_WEEK,
            engine.activate(player, state, config, WEEK_1, VoluntaryChallenges.CLASSIC_HUNTER, ""));

        // Next weekly cycle unlocks the challenge again
        assertEquals(VoluntaryChallenges.ActionResult.OK,
            engine.activate(player, state, config, WEEK_2, VoluntaryChallenges.CLASSIC_HUNTER, ""));
    }

    @Test
    void cleanVictoryEnforcesLevelFloorNoPvpNoFaintsAndStreakBreaks() {
        var engine = new VoluntaryChallenges();
        var state = new VoluntaryChallenges.State();
        var config = VoluntaryChallenges.Config.defaults();
        UUID player = UUID.randomUUID();
        var partyTypes = List.of(Set.of("fire"), Set.of("water"), Set.of("grass"));

        assertEquals(VoluntaryChallenges.ActionResult.OK,
            engine.activate(player, state, config, WEEK_1, VoluntaryChallenges.CLEAN_VICTORY, ""));

        // Cannot activate a second challenge while one is active
        assertEquals(VoluntaryChallenges.ActionResult.ALREADY_ACTIVE,
            engine.activate(player, state, config, WEEK_1, VoluntaryChallenges.CLASSIC_HUNTER, ""));

        // PvP never counts
        assertFalse(engine.onBattleVictory(player, state, config, WEEK_1, "b-pvp", true, false, 30, 30, 3, partyTypes, false));
        assertEquals(0, state.progress);

        // Opponent below playerMax - 5 does not count (30 - 5 = 25, opponent is 24)
        engine.onBattleStart(player, false, new VoluntaryChallenges.ActiveBattle("b-low", false, 30, 24, 3, partyTypes));
        assertFalse(engine.onBattleVictory(player, state, config, WEEK_1, "b-low", false, false, 30, 24, 3, partyTypes, false));
        assertEquals(0, state.progress);

        // Qualifying wild & NPC wins advance streak (opponent 25 >= 30 - 5)
        engine.onBattleStart(player, false, new VoluntaryChallenges.ActiveBattle("b1", false, 30, 25, 3, partyTypes));
        assertTrue(engine.onBattleVictory(player, state, config, WEEK_1, "b1", false, false, 30, 25, 3, partyTypes, false));
        // Duplicate battleId cannot increment twice
        assertFalse(engine.onBattleVictory(player, state, config, WEEK_1, "b1", false, false, 30, 25, 3, partyTypes, false));
        assertEquals(1, state.progress);

        engine.onBattleStart(player, false, new VoluntaryChallenges.ActiveBattle("b2", true, 30, 32, 3, partyTypes));
        assertTrue(engine.onBattleVictory(player, state, config, WEEK_1, "b2", false, false, 30, 32, 3, partyTypes, false));
        assertEquals(2, state.progress);

        // Own faint breaks streak immediately (even if player later revives & wins)
        engine.onBattleStart(player, false, new VoluntaryChallenges.ActiveBattle("b3", false, 30, 30, 3, partyTypes));
        assertTrue(engine.onOwnFaint(player, state, config, WEEK_1, "b3", false));
        assertEquals(0, state.progress);
        assertFalse(engine.onBattleVictory(player, state, config, WEEK_1, "b3", false, false, 30, 30, 3, partyTypes, false));
        assertEquals(0, state.progress);

        // Build streak to 2 again, then test flee breaks streak
        for (int i = 10; i < 12; i++) {
            engine.onBattleStart(player, false, new VoluntaryChallenges.ActiveBattle("bf" + i, false, 30, 30, 3, partyTypes));
            assertTrue(engine.onBattleVictory(player, state, config, WEEK_1, "bf" + i, false, false, 30, 30, 3, partyTypes, false));
        }
        assertEquals(2, state.progress);
        engine.onBattleStart(player, false, new VoluntaryChallenges.ActiveBattle("bf-run", false, 30, 30, 3, partyTypes));
        assertTrue(engine.onBattleFled(player, state, config, WEEK_1, false));
        assertEquals(0, state.progress);

        // Forfeit breaks streak
        engine.onBattleStart(player, false, new VoluntaryChallenges.ActiveBattle("bw1", false, 30, 30, 3, partyTypes));
        assertTrue(engine.onBattleVictory(player, state, config, WEEK_1, "bw1", false, false, 30, 30, 3, partyTypes, false));
        engine.onBattleStart(player, false, new VoluntaryChallenges.ActiveBattle("bw-forfeit", true, 30, 30, 3, partyTypes));
        assertTrue(engine.onBattleEnded(player, state, config, WEEK_1, false, false, false, true, false, false));
        assertEquals(0, state.progress);

        // Defeat breaks streak
        engine.onBattleStart(player, false, new VoluntaryChallenges.ActiveBattle("bd1", false, 30, 30, 3, partyTypes));
        assertTrue(engine.onBattleVictory(player, state, config, WEEK_1, "bd1", false, false, 30, 30, 3, partyTypes, false));
        engine.onBattleStart(player, false, new VoluntaryChallenges.ActiveBattle("bd-loss", true, 30, 35, 3, partyTypes));
        assertTrue(engine.onBattleDefeat(player, state, config, WEEK_1, false));
        assertEquals(0, state.progress);

        // 5 clean wins complete the challenge
        for (int i = 20; i < 25; i++) {
            engine.onBattleStart(player, false, new VoluntaryChallenges.ActiveBattle("ok" + i, i % 2 == 0, 40, 35, 3, partyTypes));
            assertTrue(engine.onBattleVictory(player, state, config, WEEK_1, "ok" + i, false, false, 40, 35, 3, partyTypes, false));
        }
        assertEquals(5, state.progress);
        assertTrue(state.completed);
    }

    @Test
    void leavingWorldMidBattleBreaksStreakButLeavingOutsideBattlePreservesIt() {
        var engine = new VoluntaryChallenges();
        var state = new VoluntaryChallenges.State();
        var config = VoluntaryChallenges.Config.defaults();
        UUID player = UUID.randomUUID();
        var partyTypes = List.of(Set.of("water"), Set.of("water"), Set.of("water", "ground"));

        assertEquals(VoluntaryChallenges.ActionResult.OK,
            engine.activate(player, state, config, WEEK_1, VoluntaryChallenges.MONOTYPE, "water"));

        // Win 2 battles
        engine.onBattleStart(player, false, new VoluntaryChallenges.ActiveBattle("m1", false, 25, 25, 3, partyTypes));
        assertTrue(engine.onBattleVictory(player, state, config, WEEK_1, "m1", false, false, 25, 25, 3, partyTypes, false));
        engine.onBattleStart(player, false, new VoluntaryChallenges.ActiveBattle("m2", true, 25, 22, 3, partyTypes));
        assertTrue(engine.onBattleVictory(player, state, config, WEEK_1, "m2", false, false, 25, 22, 3, partyTypes, false));
        assertEquals(2, state.progress);

        // Exiting the world OUTSIDE battle must NOT break streak
        assertFalse(engine.onPlayerDisconnect(player, state, config, WEEK_1));
        assertFalse(engine.breakActiveBattlesOnWorldStop(id -> state, config, WEEK_1));
        assertEquals(2, state.progress);

        // Starting a battle and disconnecting / closing the world MID-BATTLE MUST break streak
        engine.onBattleStart(player, false, new VoluntaryChallenges.ActiveBattle("m3-quit", false, 25, 25, 3, partyTypes));
        assertTrue(engine.onPlayerDisconnect(player, state, config, WEEK_1));
        assertEquals(0, state.progress);

        // Also test world stop breaking an active battle even if DISCONNECT didn't fire first
        engine.onBattleStart(player, false, new VoluntaryChallenges.ActiveBattle("m4", false, 25, 25, 3, partyTypes));
        assertTrue(engine.onBattleVictory(player, state, config, WEEK_1, "m4", false, false, 25, 25, 3, partyTypes, false));
        assertEquals(1, state.progress);
        engine.onBattleStart(player, false, new VoluntaryChallenges.ActiveBattle("m5-stop", true, 25, 25, 3, partyTypes));
        assertTrue(engine.breakActiveBattlesOnWorldStop(id -> state, config, WEEK_1));
        assertEquals(0, state.progress);
    }

    @Test
    void monotypeValidatesTypeMinThreePartyAndAbandonClearsProgress() {
        var engine = new VoluntaryChallenges();
        var state = new VoluntaryChallenges.State();
        var config = VoluntaryChallenges.Config.defaults();
        UUID player = UUID.randomUUID();

        // Invalid type rejected
        assertEquals(VoluntaryChallenges.ActionResult.INVALID_TYPE,
            engine.activate(player, state, config, WEEK_1, VoluntaryChallenges.MONOTYPE, "cosmic"));
        assertEquals(VoluntaryChallenges.ActionResult.OK,
            engine.activate(player, state, config, WEEK_1, VoluntaryChallenges.MONOTYPE, "fire"));

        // Fewer than 3 Pokémon rejected
        var twoFire = List.of(Set.of("fire"), Set.of("fire", "flying"));
        engine.onBattleStart(player, false, new VoluntaryChallenges.ActiveBattle("t1", false, 30, 30, 2, twoFire));
        assertFalse(engine.onBattleVictory(player, state, config, WEEK_1, "t1", false, false, 30, 30, 2, twoFire, false));

        // Mixed team (1 non-fire) rejected
        var mixed = List.of(Set.of("fire"), Set.of("fire"), Set.of("water"));
        engine.onBattleStart(player, false, new VoluntaryChallenges.ActiveBattle("t2", false, 30, 30, 3, mixed));
        assertFalse(engine.onBattleVictory(player, state, config, WEEK_1, "t2", false, false, 30, 30, 3, mixed, false));

        // Dual-type Pokémon that ALL contain "fire" (>=3) count
        var validMono = List.of(Set.of("fire"), Set.of("fire", "flying"), Set.of("fire", "fighting"));
        engine.onBattleStart(player, false, new VoluntaryChallenges.ActiveBattle("t3", false, 30, 30, 3, validMono));
        assertTrue(engine.onBattleVictory(player, state, config, WEEK_1, "t3", false, false, 30, 30, 3, validMono, false));
        assertEquals(1, state.progress);

        // Abandon wipes all progress and frees slot
        assertEquals(VoluntaryChallenges.ActionResult.OK, engine.abandon(player, state, WEEK_1));
        assertEquals("", state.activeId);
        assertEquals("", state.selectedType);
        assertEquals(0, state.progress);
        assertTrue(state.seenEvents.isEmpty());
    }

    @Test
    void invalidRetosConfigFallsBackToDefaultsWithoutOverwriting(@TempDir Path tempDir) throws Exception {
        Path cfgPath = tempDir.resolve("retos.json");
        String broken = "{ \"enabled\": true, \"classic_hunter\": { \"reward_cobble_dollars\": -999, \"target\": 0 } }";
        Files.writeString(cfgPath, broken, StandardCharsets.UTF_8);

        VoluntaryChallenges.Config loaded = VoluntaryChallenges.Config.loadOrDefault(cfgPath, GSON);
        assertTrue(loaded.isEnabled());
        assertEquals(2_500, loaded.rule(VoluntaryChallenges.CLASSIC_HUNTER).reward_cobble_dollars);
        assertEquals(5, loaded.rule(VoluntaryChallenges.CLASSIC_HUNTER).target);
        assertEquals(20, loaded.rule(VoluntaryChallenges.CLASSIC_HUNTER).min_level);
        // Must NOT overwrite the broken user file
        assertEquals(broken, Files.readString(cfgPath, StandardCharsets.UTF_8));
    }

    @Test
    void defaultRetosConfigIsCreatedWhenMissingAndLegacyStateLoadsCleanly(@TempDir Path tempDir) throws Exception {
        Path cfgPath = tempDir.resolve("retos.json");
        VoluntaryChallenges.Config loaded = VoluntaryChallenges.Config.loadOrDefault(cfgPath, GSON);
        assertTrue(Files.exists(cfgPath));
        assertEquals(2_500, loaded.rule(VoluntaryChallenges.MONOTYPE).reward_cobble_dollars);
        assertEquals(3, loaded.rule(VoluntaryChallenges.MONOTYPE).min_party_size);

        // Legacy 1.2.0 / 1.4.2 state without "voluntary" field must load with zero loss
        Path legacyState = tempDir.resolve("state.json");
        UUID player = UUID.randomUUID();
        Files.writeString(legacyState, """
            {
              "dailyCycle": "2026-12-25",
              "weeklyCycle": "2026-12-21",
              "players": {
                "%s": {
                  "dailyCycle": "2026-12-25",
                  "weeklyCycle": "2026-12-21",
                  "trainer": { "xp": 350, "missions": 4, "bestStreak": 2 },
                  "history": []
                }
              }
            }
            """.formatted(player), StandardCharsets.UTF_8);

        ChallengeManager manager = new ChallengeManager();
        assertTrue(manager.loadStateFrom(legacyState));
        assertTrue(manager.hasPlayerForTest(player));
        assertEquals(350, manager.trainerForTest(player).xp);
    }
}
