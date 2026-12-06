package com.cobbleverse.challenges;

import com.cobbleverse.challenges.ChallengeManager.Challenge;
import com.cobbleverse.challenges.ChallengeManager.ChallengePeriod;
import java.io.IOException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

final class ChallengeRotation {
    private static final int ROTATION_GROUPS = 4;
    private static final List<Quota> DAILY = List.of(new Quota("easy", 4), new Quota("normal", 4), new Quota("hard", 2));
    private static final List<Quota> WEEKLY = List.of(new Quota("easy", 1), new Quota("normal", 1),
        new Quota("hard", 2), new Quota("elite", 1));

    private ChallengeRotation() {
    }

    static void validate(List<Challenge> catalog) throws IOException {
        for (ChallengePeriod period : ChallengePeriod.values()) {
            for (Quota quota : quotas(period)) {
                long available = catalog.stream().filter(quest -> eligible(quest, period, quota)).count();
                if (available < quota.count) {
                    throw new IOException("Difficulty rotation needs " + quota.count + " eligible "
                        + period + " quests at " + quota.difficulty);
                }
            }
        }
    }

    static List<Challenge> select(List<Challenge> catalog, ChallengePeriod period, String cycleKey) {
        long day = LocalDate.parse(cycleKey).toEpochDay();
        long cycle = period == ChallengePeriod.DAILY ? day : Math.floorDiv(day, 7);
        int group = Math.floorMod(cycle, ROTATION_GROUPS);
        List<Challenge> selected = new ArrayList<>();
        Map<String, Integer> activityCounts = new HashMap<>();
        for (Quota quota : quotas(period)) {
            List<Challenge> candidates = new ArrayList<>(catalog.stream()
                .filter(quest -> eligible(quest, period, quota))
                .sorted(Comparator.comparing(quest -> quest.id)).toList());

            for (int index = 0; index < quota.count && !candidates.isEmpty(); index++) {
                int nearestGroup = candidates.stream().mapToInt(quest -> groupDistance(quest.id, group)).min().orElseThrow();
                List<Challenge> due = candidates.stream()
                    .filter(quest -> groupDistance(quest.id, group) == nearestGroup).toList();
                int fewest = due.stream().mapToInt(quest -> activityCounts.getOrDefault(activity(quest), 0))
                    .min().orElseThrow();
                List<Challenge> varied = due.stream()
                    .filter(quest -> activityCounts.getOrDefault(activity(quest), 0) == fewest).toList();
                String seed = period.name() + ":" + quota.difficulty + ":" + index;
                Challenge quest = ChallengeRules.selectWeighted(varied, 1, cycleKey, seed, item -> item.weight).getFirst();
                selected.add(quest);
                candidates.remove(quest);
                activityCounts.merge(activity(quest), 1, Integer::sum);
            }
        }
        return selected;
    }

    static boolean isOptional(Challenge challenge) {
        return challenge.period == ChallengePeriod.WEEKLY && challenge.difficulty.equals("elite");
    }

    private static List<Quota> quotas(ChallengePeriod period) {
        return period == ChallengePeriod.DAILY ? DAILY : WEEKLY;
    }

    private static boolean eligible(Challenge quest, ChallengePeriod period, Quota quota) {
        return quest.period == period && quest.difficulty.equals(quota.difficulty) && !quest.action.equals("trade");
    }

    private static int groupDistance(String id, int group) {
        // Each objective gets one turn in four. Short custom pools can draw from the oldest group.
        return Math.floorMod(Math.floorMod(id.hashCode(), ROTATION_GROUPS) - group, ROTATION_GROUPS);
    }

    private static String activity(Challenge quest) {
        return switch (quest.action) {
            case "catch_unique", "habitat_catch" -> "catch";
            case "defeat_unique" -> "defeat";
            case "apricorn", "berry", "berry_yield" -> "harvest";
            case "train_xp" -> "train";
            case "scan_entity" -> "scan";
            case "craft_ball" -> "craft";
            case "wild_battle" -> "defeat";
            case "breed", "hatch" -> "breed";
            default -> quest.action;
        };
    }

    private record Quota(String difficulty, int count) {
    }
}
