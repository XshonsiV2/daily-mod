package com.cobbleverse.challenges;

import com.cobbleverse.challenges.ChallengeManager.Challenge;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Campaign prerequisites are ordered, independent of the UTC boards and their claims. */
final class Campaign {
    record Chapter(String id, String title, boolean optional, List<Challenge> missions) {}
    record Catalog(List<Chapter> chapters) {}

    static List<Challenge> flatten(Catalog catalog, List<Challenge> rotating) throws IOException {
        if (catalog == null || catalog.chapters == null || catalog.chapters.isEmpty()) {
            throw new IOException("Campaign needs a chapters array");
        }
        Set<String> chapters = new HashSet<>();
        Set<String> reserved = new HashSet<>(ChallengeManager.challengeIds(rotating));
        Map<String, Challenge> previous = new HashMap<>();
        List<Challenge> missions = new ArrayList<>();
        for (Chapter chapter : catalog.chapters) {
            if (chapter == null || chapter.id == null || !chapter.id.matches("[a-z0-9_-]{1,64}")
                || !chapters.add(chapter.id) || chapter.title == null || chapter.title.isBlank()
                || chapter.title.length() > 128 || chapter.missions == null || chapter.missions.isEmpty()) {
                throw new IOException("Invalid or duplicate campaign chapter");
            }
            for (Challenge quest : chapter.missions) {
                if (quest == null || quest.id == null || !reserved.add(quest.id)
                    || quest.period != null || quest.rotation_slot != null || quest.requires == null) {
                    throw new IOException("Invalid campaign mission or conflicting ID in " + chapter.id);
                }
                for (String id : quest.requires) {
                    Challenge parent = previous.get(id);
                    if (parent == null || (!chapter.optional && parent.chapter.optional)) {
                        throw new IOException("Invalid prerequisite " + id + " for " + quest.id);
                    }
                }
                quest.chapter = chapter;
                previous.put(quest.id, quest);
                missions.add(quest);
            }
        }
        return List.copyOf(missions);
    }

    static final class Progress {
        final Map<String, Integer> counts = new HashMap<>();
        final Set<String> visited = new HashSet<>();
        final Set<String> completed = new HashSet<>();
        final Set<String> claimed = new HashSet<>();

        boolean unlocked(Challenge quest) {
            return completed.contains(quest.id) || completed.containsAll(quest.requires);
        }

        List<Challenge> active(List<Challenge> missions) {
            return missions.stream().filter(q -> !completed.contains(q.id) && unlocked(q)).toList();
        }

        boolean record(List<Challenge> missions, String action, int amount,
                       Map<String, Set<String>> targets, String uniqueKey) {
            List<Challenge> active = active(missions);
            boolean changed = ChallengeManager.recordObjectives(active, counts, completed, visited,
                action, amount, targets, uniqueKey);
            // Cache only matching legendary stages while locked, never regular tasks, XP or rewards.
            if (action.equals("catch_unique") && targets.getOrDefault("category", Set.of()).contains("legendary")) {
                List<Challenge> locked = missions.stream().filter(q -> !unlocked(q)).toList();
                changed |= ChallengeManager.updateProgress(locked, counts, completed, action,
                    stage -> "legendary".equals(stage.validatedFilters.get("category"))
                        ? ChallengeManager.gain(stage, targets, amount, uniqueKey, visited) : 0);
            }
            return changed;
        }

        boolean complete(List<Challenge> missions, TrainerProgress trainer, TrainerProgress.Config config, String day) {
            boolean changed = false;
            // Topological order also unlocks earlier legendary captures in this same pass.
            for (Challenge quest : missions) {
                if (!unlocked(quest) || counts.getOrDefault(quest.id, 0) < quest.amount || !completed.add(quest.id)) continue;
                trainer.complete(config, day, quest.difficulty, false, false, false);
                String prefix = quest.id + "/";
                visited.removeIf(key -> key.startsWith(prefix));
                counts.keySet().removeIf(key -> key.startsWith(prefix) && key.contains("/partner/"));
                changed = true;
            }
            return changed;
        }
    }

    private Campaign() {}
}
