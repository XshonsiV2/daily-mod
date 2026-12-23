package com.cobbleverse.challenges;

import com.cobbleverse.challenges.ChallengeManager.Challenge;
import com.cobbleverse.challenges.ChallengeManager.ChallengePeriod;
import java.io.IOException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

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
        Map<String, Integer> leadCounts = new HashMap<>();
        Map<Set<String>, Integer> combinationCounts = new HashMap<>();
        Comparator<Candidate> priority = Comparator.comparingInt(Candidate::distance)
            .thenComparingInt(item -> combinationCounts.getOrDefault(item.activities, 0))
            .thenComparingDouble(item -> item.averageFrequency(activityCounts))
            .thenComparingInt(item -> leadCounts.getOrDefault(item.lead, 0));
        for (Quota quota : quotas(period)) {
            // Build only the groups we need. A short custom pool may spill into older groups.
            List<Candidate> candidates = new ArrayList<>();
            for (int distance = 0; distance < ROTATION_GROUPS && candidates.size() < quota.count; distance++) {
                for (Challenge quest : catalog) {
                    if (quest.period != period || groupDistance(quest.id, group) != distance || !eligible(quest, period, quota)) continue;
                    candidates.add(new Candidate(quest, distance, activities(quest), activity(quest.stages().getFirst().action)));
                }
            }
            candidates.sort(Comparator.comparing(item -> item.quest.id));
            List<Candidate> varied = new ArrayList<>();
            for (int index = 0; index < quota.count && !candidates.isEmpty(); index++) {
                varied.clear();
                for (Candidate candidate : candidates) {
                    int order = varied.isEmpty() ? -1 : priority.compare(candidate, varied.getFirst());
                    if (order < 0) varied.clear();
                    if (order <= 0) varied.add(candidate);
                }
                String seed = period.name() + ":" + quota.difficulty + ":" + index;
                Candidate chosen = ChallengeRules.selectWeighted(varied, 1, cycleKey, seed, item -> item.quest.weight).getFirst();
                selected.add(chosen.quest);
                candidates.remove(chosen);
                leadCounts.merge(chosen.lead, 1, Integer::sum);
                combinationCounts.merge(chosen.activities, 1, Integer::sum);
                for (String activity : chosen.activities) activityCounts.merge(activity, 1, Integer::sum);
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
        if (quest.period != period || !quest.difficulty.equals(quota.difficulty) || quest.action.equals("trade")) return false;
        if (quest.objectives != null) {
            for (Challenge stage : quest.objectives) if (stage.action.equals("trade")) return false;
        }
        return true;
    }

    private static int groupDistance(String id, int group) {
        // Each objective gets one turn in four. Short custom pools can draw from the oldest group.
        return Math.floorMod(Math.floorMod(id.hashCode(), ROTATION_GROUPS) - group, ROTATION_GROUPS);
    }

    private static Set<String> activities(Challenge quest) {
        if (quest.objectives == null && !quest.action.equals("catch_train")) return Set.of(activity(quest.action));
        Set<String> result = new HashSet<>();
        for (Challenge stage : quest.stages()) {
            if (stage.action.equals("catch_train")) {
                result.add("catch");
                result.add("train");
            } else {
                result.add(activity(stage.action));
            }
        }
        return Set.copyOf(result);
    }

    private static String activity(String action) {
        return switch (action) {
            case "catch_unique", "habitat_catch" -> "catch";
            case "defeat_unique" -> "defeat";
            case "apricorn", "berry", "berry_yield" -> "harvest";
            case "train_xp" -> "train";
            case "scan_entity" -> "scan";
            case "craft_ball" -> "craft";
            case "wild_battle" -> "defeat";
            case "breed", "hatch" -> "breed";
            default -> action;
        };
    }

    private record Candidate(Challenge quest, int distance, Set<String> activities, String lead) {
        // Compare how often each activity appeared without penalizing missions with more stages.
        double averageFrequency(Map<String, Integer> counts) {
            int total = 0;
            for (String activity : activities) total += counts.getOrDefault(activity, 0);
            return (double) total / activities.size();
        }
    }

    private record Quota(String difficulty, int count) {
    }
}
