package com.cobbleverse.challenges;

import com.google.gson.Gson;
import com.google.gson.JsonParser;
import java.lang.management.ManagementFactory;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.function.IntUnaryOperator;

/** Local diagnostic only. Run on the mapped test runtime classpath, never in a server tick. */
public final class QuestBench {
    private static final com.sun.management.ThreadMXBean BEAN =
        (com.sun.management.ThreadMXBean) ManagementFactory.getThreadMXBean();
    private static volatile int sink;

    public static void main(String[] args) throws Exception {
        var assets = Path.of("src/main/resources/assets/cobbleverse_challenges");
        var campaign = new ChallengeManager().parseCampaign(
            JsonParser.parseString(Files.readString(assets.resolve("campaign.json"))).getAsJsonObject(), List.of(), false);
        var catalog = Arrays.asList(new Gson().fromJson(JsonParser.parseString(
            Files.readString(assets.resolve("catalog.json"))).getAsJsonObject().get("challenges"),
            ChallengeManager.Challenge[].class));
        var progress = new Campaign.Progress();
        var facts = Map.of("block", Set.of("minecraft:stone"));
        measure("event", 50000, i -> progress.record(campaign, "mine", 1, facts, null) ? 1 : 0);
        String[] keys = java.time.LocalDate.of(2026, 12, 1).datesUntil(java.time.LocalDate.of(2027, 3, 1))
            .map(Object::toString).toArray(String[]::new);
        measure("rotation", 300, i -> ChallengeRotation.select(catalog,
            ChallengeManager.ChallengePeriod.DAILY, keys[i % keys.length]).getFirst().id.hashCode());
    }

    private static void measure(String label, int count, IntUnaryOperator task) {
        long[] times = new long[9], bytes = new long[9];
        for (int round = -5; round < times.length; round++) {
            long before = BEAN.getCurrentThreadAllocatedBytes();
            long start = System.nanoTime();
            int sum = 0;
            for (int i = 0; i < count; i++) sum += task.applyAsInt(i);
            sink = sum;
            if (round >= 0) {
                times[round] = (System.nanoTime() - start) / count;
                bytes[round] = (BEAN.getCurrentThreadAllocatedBytes() - before) / count;
            }
        }
        Arrays.sort(times);
        Arrays.sort(bytes);
        System.out.printf("%s %d ns/op, %d B/op%n", label, times[4], bytes[4]);
    }
}
