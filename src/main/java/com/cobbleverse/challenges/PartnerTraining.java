package com.cobbleverse.challenges;

import com.cobbleverse.challenges.ChallengeManager.Challenge;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Keep each eligible catch's own battle levels in the same lifetime as its objective.
 * The displayed count is the best individual result, never a sum across partners. */
final class PartnerTraining {
    private PartnerTraining() {}

    static boolean record(List<Challenge> quests, Map<String, Integer> counts, Set<String> completed,
                          Set<String> visited, String action, String uuid, String event, int levels) {
        if (uuid == null || event == null || !(action.equals("catch") || action.equals("train"))) return false;
        boolean[] changed = {false};
        ChallengeManager.updateProgress(quests, counts, completed, "catch_train", stage -> {
            String key = stage.id + "/partner/" + uuid;
            if (action.equals("catch")) {
                changed[0] |= counts.putIfAbsent(key, 0) == null;
                return 0;
            }
            Integer previous = counts.get(key);
            if (previous == null || !visited.add(stage.id + "/battle/" + event)) return 0;
            int next = ChallengeRules.advanceProgress(previous, levels, stage.amount);
            counts.put(key, next);
            changed[0] = true;
            return Math.max(0, next - counts.getOrDefault(stage.id, 0));
        });
        return changed[0];
    }
}
