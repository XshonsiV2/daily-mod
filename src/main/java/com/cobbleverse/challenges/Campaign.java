package com.cobbleverse.challenges;

import com.cobbleverse.challenges.ChallengeManager.Challenge;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Campaign prerequisites are ordered, independent of the UTC boards and their claims. */
final class Campaign {
    static final String VERSION_KEY = "campaign_version";
    static final int VERSION = 3;

    record Chapter(String id, String title, boolean optional, List<Challenge> missions) {}
    record Catalog(List<Chapter> chapters) {}
    record UpgradeResult(JsonObject campaign, boolean changed, List<String> conflicts) {}

    static int version(JsonObject root) throws IOException {
        JsonElement value = root.get(VERSION_KEY);
        if (value == null) return 1;
        if (!value.isJsonPrimitive() || !value.getAsJsonPrimitive().isNumber()) {
            throw new IOException("Invalid " + VERSION_KEY);
        }
        try {
            return value.getAsBigDecimal().intValueExact();
        } catch (ArithmeticException exception) {
            throw new IOException("Invalid " + VERSION_KEY, exception);
        }
    }

    static UpgradeResult upgrade(JsonObject configured, JsonObject defaults, JsonObject v1, JsonObject v2) throws IOException {
        if (version(configured) >= VERSION) {
            return new UpgradeResult(configured.deepCopy(), false, List.of());
        }
        if (configured.equals(v1) || configured.equals(v2)) {
            return new UpgradeResult(defaults.deepCopy(), true, List.of());
        }
        JsonObject merged = configured.deepCopy();
        merged.addProperty(VERSION_KEY, VERSION);
        JsonArray targetChapters = merged.getAsJsonArray("chapters");
        if (targetChapters == null) throw new IOException("Campaign needs a chapters array");

        Set<String> stockIds = new HashSet<>();
        for (JsonObject baseline : List.of(v1, v2)) {
            if (baseline == null || !baseline.has("chapters")) continue;
            for (JsonElement ch : baseline.getAsJsonArray("chapters")) {
                for (JsonElement m : ch.getAsJsonObject().getAsJsonArray("missions")) {
                    stockIds.add(m.getAsJsonObject().get("id").getAsString());
                }
            }
        }

        Map<String, JsonObject> existingChapters = new HashMap<>();
        Map<String, JsonObject> existingMissions = new HashMap<>();
        for (JsonElement chElem : targetChapters) {
            JsonObject ch = chElem.getAsJsonObject();
            existingChapters.put(ch.get("id").getAsString(), ch);
            for (JsonElement mElem : ch.getAsJsonArray("missions")) {
                JsonObject m = mElem.getAsJsonObject();
                existingMissions.put(m.get("id").getAsString(), m);
            }
        }

        List<String> conflicts = new ArrayList<>();
        for (JsonElement defChElem : defaults.getAsJsonArray("chapters")) {
            JsonObject defCh = defChElem.getAsJsonObject();
            String chId = defCh.get("id").getAsString();
            JsonArray defMissions = defCh.getAsJsonArray("missions");
            boolean allNew = true;
            for (JsonElement mElem : defMissions) {
                if (stockIds.contains(mElem.getAsJsonObject().get("id").getAsString())) {
                    allNew = false;
                    break;
                }
            }
            if (!allNew) continue;

            JsonObject existingCh = existingChapters.get(chId);
            if (existingCh != null) {
                JsonArray destMissions = existingCh.getAsJsonArray("missions");
                for (JsonElement mElem : defMissions) {
                    JsonObject candidate = mElem.getAsJsonObject();
                    String mId = candidate.get("id").getAsString();
                    JsonObject existing = existingMissions.get(mId);
                    if (existing == null) {
                        destMissions.add(candidate.deepCopy());
                        existingMissions.put(mId, candidate);
                    } else if (!existing.equals(candidate)) {
                        conflicts.add(mId);
                    }
                }
            } else {
                JsonObject addedCh = defCh.deepCopy();
                JsonArray filtered = new JsonArray();
                for (JsonElement mElem : defMissions) {
                    JsonObject candidate = mElem.getAsJsonObject();
                    String mId = candidate.get("id").getAsString();
                    JsonObject existing = existingMissions.get(mId);
                    if (existing == null) {
                        filtered.add(candidate.deepCopy());
                        existingMissions.put(mId, candidate);
                    } else if (!existing.equals(candidate)) {
                        conflicts.add(mId);
                    }
                }
                if (!filtered.isEmpty()) {
                    addedCh.add("missions", filtered);
                    targetChapters.add(addedCh);
                    existingChapters.put(chId, addedCh);
                }
            }
        }
        return new UpgradeResult(merged, true, List.copyOf(conflicts));
    }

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
                if (new HashSet<>(quest.requires).size() != quest.requires.size()) {
                    throw new IOException("Repeated prerequisite for " + quest.id);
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

        // Catalog lists are immutable. Completion is monotonic and the cache is never serialized.
        private transient List<Challenge> source;
        private transient List<Challenge> available;
        private transient int completionCount;

        void invalidate() {
            source = null;
            available = null;
        }

        boolean unlocked(Challenge quest) {
            return completed.contains(quest.id) || completed.containsAll(quest.requires);
        }

        List<Challenge> active(List<Challenge> missions) {
            if (source != missions || completionCount != completed.size()) {
                source = missions;
                completionCount = completed.size();
                available = missions.stream().filter(q -> !completed.contains(q.id) && unlocked(q)).toList();
            }
            return available;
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

        // Stage IDs and actions are stable. Lower targets may already have been met on an old save.
        boolean recount(List<Challenge> missions, TrainerProgress trainer, TrainerProgress.Config config, String day) {
            if (counts.isEmpty()) return false;
            boolean changed = false;
            for (Challenge quest : missions) {
                if (quest.objectives == null || completed.contains(quest.id)) continue;
                int met = 0;
                for (Challenge stage : quest.objectives) {
                    if (counts.getOrDefault(stage.id, 0) >= stage.amount) met++;
                }
                if (met > counts.getOrDefault(quest.id, 0)) {
                    counts.put(quest.id, met);
                    changed = true;
                }
            }
            return complete(missions, trainer, config, day) || changed;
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
