package com.cobbleverse.challenges;

import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class DailyChestTest {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    private static List<ChallengeManager.Challenge> sampleDailies(int count) {
        var list = new java.util.ArrayList<ChallengeManager.Challenge>(count);
        for (int i = 1; i <= count; i++) {
            var c = new ChallengeManager.Challenge();
            c.id = "d" + i;
            c.period = ChallengeManager.ChallengePeriod.DAILY;
            c.action = "catch";
            c.amount = 1;
            list.add(c);
        }
        return List.copyOf(list);
    }

    @Test
    void defaultConfigIsModestValidAndDeterministicByWeight() throws Exception {
        DailyChest.Config defaults = DailyChest.Config.defaults();
        defaults.validate(id -> id.getNamespace().equals("cobblemon"));
        assertEquals(5, defaults.requiredClaims());
        assertEquals(8, defaults.entries.size());
        assertEquals(100L, defaults.totalWeight());
        // Every default currency prize must be strictly less than an easy daily (750 CD + item).
        for (DailyChest.Entry e : defaults.entries) {
            assertTrue(e.cobble_dollars < 750, "Default chest CD must stay below an easy daily: " + e.cobble_dollars);
            assertTrue(e.weight > 0);
            if (e.items != null) {
                for (int count : e.items.values()) {
                    assertTrue(count >= 1 && count <= 3, "Default item stack should remain modest: " + count);
                }
            }
        }
        // Exhaustively verify every slot [0..99] maps cleanly to an entry
        int hits = 0;
        for (long pick = 0; pick < 100; pick++) {
            final long fixed = pick;
            var reward = defaults.roll(new java.util.random.RandomGenerator() {
                @Override public long nextLong() { return fixed; }
                @Override public long nextLong(long bound) { return fixed; }
            });
            assertTrue(reward.cobble_dollars > 0 || !reward.items.isEmpty());
            hits++;
        }
        assertEquals(100, hits);
    }

    @Test
    void configCreatesDefaultsAndNeverOverwritesInvalidFiles(@TempDir Path dir) throws Exception {
        Path cfgPath = dir.resolve("daily_chest.json");
        DailyChest.Config created = DailyChest.Config.loadOrDefault(cfgPath, GSON, id -> true);
        assertTrue(Files.exists(cfgPath));
        assertEquals(100L, created.totalWeight());

        // Malformed JSON -> fallback to defaults WITHOUT overwriting
        Path broken = dir.resolve("broken_chest.json");
        String badRaw = "{ invalid json !!!";
        Files.writeString(broken, badRaw, StandardCharsets.UTF_8);
        DailyChest.Config fromBroken = DailyChest.Config.loadOrDefault(broken, GSON, id -> true);
        assertEquals(100L, fromBroken.totalWeight());
        assertEquals(badRaw, Files.readString(broken, StandardCharsets.UTF_8));

        // Unknown item ID -> fallback to defaults WITHOUT overwriting
        Path unknownItem = dir.resolve("unknown_item.json");
        String unknownRaw = "{\"entries\":[{\"weight\":10,\"items\":{\"fake:item\":1}}]}";
        Files.writeString(unknownItem, unknownRaw, StandardCharsets.UTF_8);
        DailyChest.Config fromUnknown = DailyChest.Config.loadOrDefault(unknownItem, GSON, id -> !id.getNamespace().equals("fake"));
        assertEquals(100L, fromUnknown.totalWeight());
        assertEquals(unknownRaw, Files.readString(unknownItem, StandardCharsets.UTF_8));

        // Zero weight -> fallback without overwriting
        Path zeroWeight = dir.resolve("zero_weight.json");
        String zeroRaw = "{\"entries\":[{\"weight\":0,\"cobble_dollars\":100}]}";
        Files.writeString(zeroWeight, zeroRaw, StandardCharsets.UTF_8);
        DailyChest.Config fromZero = DailyChest.Config.loadOrDefault(zeroWeight, GSON, id -> true);
        assertEquals(100L, fromZero.totalWeight());
        assertEquals(zeroRaw, Files.readString(zeroWeight, StandardCharsets.UTF_8));

        // Valid custom config WITHOUT required_claims -> valid, defaults to 5, NOT overwritten!
        Path legacyCustom = dir.resolve("legacy_custom_chest.json");
        String legacyRaw = "{\"entries\":[{\"weight\":7,\"cobble_dollars\":250}]}";
        Files.writeString(legacyCustom, legacyRaw, StandardCharsets.UTF_8);
        DailyChest.Config fromLegacyCustom = DailyChest.Config.loadOrDefault(legacyCustom, GSON, id -> true);
        assertEquals(1, fromLegacyCustom.entries.size());
        assertEquals(250, fromLegacyCustom.entries.getFirst().cobble_dollars);
        assertEquals(5, fromLegacyCustom.requiredClaims());
        assertEquals(legacyRaw, Files.readString(legacyCustom, StandardCharsets.UTF_8));

        // Valid custom config WITH required_claims in 1..10
        Path customReq = dir.resolve("custom_req_chest.json");
        Files.writeString(customReq, "{\"required_claims\":3,\"entries\":[{\"weight\":7,\"cobble_dollars\":250}]}", StandardCharsets.UTF_8);
        DailyChest.Config fromCustomReq = DailyChest.Config.loadOrDefault(customReq, GSON, id -> true);
        assertEquals(3, fromCustomReq.requiredClaims());
        assertEquals(250, fromCustomReq.entries.getFirst().cobble_dollars);

        // Invalid required_claims (0 or 11) -> falls back to defaults WITHOUT overwriting!
        for (int bad : new int[]{0, -2, 11}) {
            Path badReq = dir.resolve("bad_req_" + bad + ".json");
            String badReqRaw = "{\"required_claims\":" + bad + ",\"entries\":[{\"weight\":7,\"cobble_dollars\":250}]}";
            Files.writeString(badReq, badReqRaw, StandardCharsets.UTF_8);
            DailyChest.Config fallback = DailyChest.Config.loadOrDefault(badReq, GSON, id -> true);
            assertEquals(5, fallback.requiredClaims());
            assertEquals(8, fallback.entries.size());
            assertEquals(badReqRaw, Files.readString(badReq, StandardCharsets.UTF_8));
        }
    }

    @Test
    void unlocksAtFiveOfTenDailiesAndStaysOneChestPerCycle(@TempDir Path dir) throws Exception {
        UUID playerId = UUID.fromString("aaaaaaaa-bbbb-cccc-dddd-eeeeeeeeeeee");
        Path statePath = dir.resolve("state.json");
        List<ChallengeManager.Challenge> dailies = sampleDailies(10);
        DailyChest.Config twoOptionConfig = new DailyChest.Config();
        twoOptionConfig.required_claims = 5;
        twoOptionConfig.entries = List.of(
            DailyChest.Entry.item(50, "cobblemon:great_ball", 2),
            DailyChest.Entry.dollars(50, 400)
        );

        ChallengeManager server1 = new ChallengeManager();
        server1.configureDailyBoardForTest("2026-12-25", dailies, twoOptionConfig);

        // 1. Locked at 4/5 claimed on a 10-daily board
        server1.setDailyClaimedForTest(playerId, "2026-12-25", Set.of("d1", "d2", "d3", "d4"));
        var lockedView = server1.dailyChestViewForTest(playerId);
        assertEquals(DailyChest.Status.LOCKED.key, lockedView.status());
        assertEquals(4, lockedView.claimedDaily());
        assertEquals(5, lockedView.requiredDaily());
        assertEquals(10, lockedView.totalDaily());
        assertEquals(DailyChest.OpenOutcome.LOCKED, server1.openDailyChestForTest(playerId, "2026-12-25", new Random(1)));

        // 2. Claiming 5 of 10 dailies unlocks the chest!
        server1.setDailyClaimedForTest(playerId, "2026-12-25", Set.of("d1", "d2", "d3", "d4", "d5"));
        assertEquals(DailyChest.Status.AVAILABLE.key, server1.dailyChestViewForTest(playerId).status());

        // 3. First open rolls item prize (fixed pick=0 -> 2x great_ball) and queues pending payout
        var pickFirst = new java.util.random.RandomGenerator() {
            @Override public long nextLong() { return 0L; }
            @Override public long nextLong(long bound) { return 0L; }
        };
        var pickSecond = new java.util.random.RandomGenerator() {
            @Override public long nextLong() { return 99L; }
            @Override public long nextLong(long bound) { return bound - 1; }
        };
        assertEquals(DailyChest.OpenOutcome.ROLLED_NEW, server1.openDailyChestForTest(playerId, "2026-12-25", pickFirst));
        assertEquals(DailyChest.Status.PENDING.key, server1.dailyChestViewForTest(playerId).status());
        assertEquals(Map.of("cobblemon:great_ball", 2), server1.pendingChestRewardForTest(playerId, "2026-12-25").items);

        // 4. Full inventory retry / double-click MUST NOT re-roll even with a different RNG
        assertEquals(DailyChest.OpenOutcome.RETRY_PENDING, server1.openDailyChestForTest(playerId, "2026-12-25", pickSecond));
        assertEquals(Map.of("cobblemon:great_ball", 2), server1.pendingChestRewardForTest(playerId, "2026-12-25").items);
        assertEquals(0, server1.pendingChestRewardForTest(playerId, "2026-12-25").cobble_dollars);

        // 5. Persist before delivery -> simulate full server restart + player reconnect
        server1.writeStateToForTest(statePath);
        ChallengeManager server2 = new ChallengeManager();
        assertTrue(server2.loadStateFrom(statePath));
        server2.configureDailyBoardForTest("2026-12-25", dailies, twoOptionConfig);

        DailyChest.View afterRestart = server2.dailyChestViewForTest(playerId);
        assertEquals(DailyChest.Status.PENDING.key, afterRestart.status());
        assertEquals(Map.of("cobblemon:great_ball", 2), afterRestart.rewardItems());
        assertEquals(0, afterRestart.rewardDollars());

        // Retry after reconnect STILL does not re-roll
        assertEquals(DailyChest.OpenOutcome.RETRY_PENDING, server2.openDailyChestForTest(playerId, "2026-12-25", pickSecond));
        assertEquals(Map.of("cobblemon:great_ball", 2), server2.pendingChestRewardForTest(playerId, "2026-12-25").items);

        // 6. Player frees inventory -> delivery completes -> status becomes OPENED
        assertTrue(server2.completePendingChestDeliveryForTest(playerId, "2026-12-25"));
        assertEquals(DailyChest.Status.OPENED.key, server2.dailyChestViewForTest(playerId).status());
        // Claiming all 10 dailies STILL does not unlock a second chest in the same cycle!
        server2.setDailyClaimedForTest(playerId, "2026-12-25", Set.of("d1", "d2", "d3", "d4", "d5", "d6", "d7", "d8", "d9", "d10"));
        assertEquals(DailyChest.Status.OPENED.key, server2.dailyChestViewForTest(playerId).status());
        assertEquals(DailyChest.OpenOutcome.ALREADY_OPENED, server2.openDailyChestForTest(playerId, "2026-12-25", pickSecond));
        assertNull(server2.pendingChestRewardForTest(playerId, "2026-12-25"));

        // 7. Cycle rollover resets daily chest cleanly for next day (stale request rejected)
        server2.rolloverDailyCycleForTest(playerId, "2026-12-26");
        assertEquals(DailyChest.Status.LOCKED.key, server2.dailyChestViewForTest(playerId).status());
        assertEquals(0, server2.dailyChestViewForTest(playerId).claimedDaily());
        assertEquals(5, server2.dailyChestViewForTest(playerId).requiredDaily());
        assertEquals(DailyChest.OpenOutcome.STALE_CYCLE, server2.openDailyChestForTest(playerId, "2026-12-25", pickSecond));

        // Claiming 5 dailies on Day 2 unlocks Day 2's chest
        server2.setDailyClaimedForTest(playerId, "2026-12-26", Set.of("d1", "d2", "d3", "d4", "d5"));
        assertEquals(DailyChest.Status.AVAILABLE.key, server2.dailyChestViewForTest(playerId).status());
        assertEquals(DailyChest.OpenOutcome.ROLLED_NEW, server2.openDailyChestForTest(playerId, "2026-12-26", pickSecond));
        assertEquals(400, server2.pendingChestRewardForTest(playerId, "2026-12-26").cobble_dollars);
    }

    @Test
    void unopenedChestDoesNotAccumulateAcrossCycleRolloverAndLegacySaveLoadsCleanly(@TempDir Path dir) throws Exception {
        UUID playerId = UUID.fromString("12345678-1234-1234-1234-1234567890ab");
        Path statePath = dir.resolve("legacy_v2.json");
        // Saved state from before Daily Chest existed (schemaVersion 2, no dailyChest field)
        String beforeChestJson = """
            {
              "schemaVersion": 2,
              "dailyCycle": "2026-12-25",
              "weeklyCycle": "2026-12-21",
              "players": {
                "12345678-1234-1234-1234-1234567890ab": {
                  "dailyCycle": "2026-12-25",
                  "dailyClaimed": ["d1", "d2", "d3", "d4", "d5"],
                  "trainer": { "xp": 120, "missions": 5, "bestStreak": 2 }
                }
              }
            }
            """;
        Files.writeString(statePath, beforeChestJson, StandardCharsets.UTF_8);

        ChallengeManager manager = new ChallengeManager();
        assertTrue(manager.loadStateFrom(statePath));
        manager.configureDailyBoardForTest("2026-12-25", sampleDailies(10), DailyChest.Config.defaults());
        // Existing player data preserved and chest unlocks at 5/5 for current cycle
        assertEquals(5, manager.trainerForTest(playerId).missions);
        assertEquals(DailyChest.Status.AVAILABLE.key, manager.dailyChestViewForTest(playerId).status());

        // Player does NOT open Day 1 chest -> Day 2 rollover clears it (no accumulation!)
        manager.rolloverDailyCycleForTest(playerId, "2026-12-26");
        assertEquals(DailyChest.Status.LOCKED.key, manager.dailyChestViewForTest(playerId).status());
        assertEquals(DailyChest.OpenOutcome.LOCKED, manager.openDailyChestForTest(playerId, "2026-12-26", new Random(7)));
    }
}
