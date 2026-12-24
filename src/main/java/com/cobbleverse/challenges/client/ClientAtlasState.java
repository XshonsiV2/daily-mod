package com.cobbleverse.challenges.client;

import com.cobbleverse.challenges.AtlasCatalog;
import com.cobbleverse.challenges.AtlasCatalog.Chapter;
import com.cobbleverse.challenges.AtlasCatalog.Row;
import com.cobbleverse.challenges.AtlasManager;
import com.cobbleverse.challenges.AtlasRules;
import com.cobbleverse.challenges.CobbleverseChallenges;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.io.IOException;
import java.io.InputStream;
import java.util.*;
import net.minecraft.text.Text;

/**
 * Client-side view of the Legendary Codex. Static metadata is loaded once from bundled resources;
 * only compact server bitsets, pending IDs, overrides and reason codes travel over the network.
 */
final class ClientAtlasState {
    static final String CHARTER_GATE_ID = "gate52_02fd55d3061fb0de";
    static final ClientAtlasState EMPTY = new ClientAtlasState(false, false, "", Set.of(), Set.of(), Set.of(), Set.of(), Set.of(), Map.of(), Map.of());

    private static volatile AtlasCatalog cachedCatalog;

    private final boolean loaded;
    private final boolean compatible;
    private final String hash;
    private final Set<String> enabled;
    private final Set<String> completed;
    private final Set<String> claimed;
    private final Set<String> doneTasks;
    private final Set<String> pending;
    private final Map<String, String> reasons;
    private final Map<String, String> overrides;

    private ClientAtlasState(boolean loaded, boolean compatible, String hash,
                             Set<String> enabled, Set<String> completed, Set<String> claimed,
                             Set<String> doneTasks, Set<String> pending,
                             Map<String, String> reasons, Map<String, String> overrides) {
        this.loaded = loaded;
        this.compatible = compatible;
        this.hash = hash;
        this.enabled = enabled;
        this.completed = completed;
        this.claimed = claimed;
        this.doneTasks = doneTasks;
        this.pending = pending;
        this.reasons = reasons;
        this.overrides = overrides;
    }

    static AtlasCatalog catalog() {
        AtlasCatalog current = cachedCatalog;
        if (current != null) return current;
        synchronized (ClientAtlasState.class) {
            if (cachedCatalog != null) return cachedCatalog;
            try (InputStream input = ClientAtlasState.class.getResourceAsStream("/data/cobbleverse_challenges/atlas/atlas.json")) {
                if (input != null) {
                    cachedCatalog = AtlasCatalog.load(input);
                }
            } catch (IOException exception) {
                CobbleverseChallenges.LOGGER.error("Could not load local Legendary Codex metadata.", exception);
            }
            return cachedCatalog;
        }
    }

    static ClientAtlasState read(JsonElement element) {
        if (element == null || !element.isJsonObject()) return EMPTY;
        JsonObject root = element.getAsJsonObject();
        boolean serverLoaded = root.has("loaded") && root.get("loaded").getAsBoolean();
        int protocol = root.has("protocol") ? root.get("protocol").getAsInt() : 0;
        String serverHash = root.has("hash") && root.get("hash").isJsonPrimitive() ? root.get("hash").getAsString() : "";
        AtlasCatalog cat = catalog();
        if (!serverLoaded || cat == null || protocol != 1 || !serverHash.equals(cat.hash())) {
            return new ClientAtlasState(serverLoaded, false, serverHash, Set.of(), Set.of(), Set.of(), Set.of(), Set.of(), Map.of(), Map.of());
        }

        List<Row> rows = cat.orderedRows();
        List<String> taskIds = cat.orderedTaskIds();
        BitSet enabledBits = AtlasManager.decodeBits(string(root, "enabled"));
        BitSet completedBits = AtlasManager.decodeBits(string(root, "completed"));
        BitSet claimedBits = AtlasManager.decodeBits(string(root, "claimed"));
        BitSet doneTaskBits = AtlasManager.decodeBits(string(root, "doneTasks"));

        Set<String> enabled = new HashSet<>();
        Set<String> completed = new HashSet<>();
        Set<String> claimed = new HashSet<>();
        for (int i = 0; i < rows.size(); i++) {
            String id = rows.get(i).id();
            if (enabledBits.get(i)) enabled.add(id);
            if (completedBits.get(i)) completed.add(id);
            if (claimedBits.get(i)) claimed.add(id);
        }
        Set<String> doneTasks = new HashSet<>();
        for (int i = 0; i < taskIds.size(); i++) {
            if (doneTaskBits.get(i)) doneTasks.add(taskIds.get(i));
        }

        Set<String> pending = new HashSet<>();
        if (root.has("pending") && root.get("pending").isJsonArray()) {
            for (JsonElement e : root.getAsJsonArray("pending")) {
                if (e.isJsonPrimitive()) pending.add(e.getAsString());
            }
        }

        List<String> dict = new ArrayList<>();
        if (root.has("reasonDict") && root.get("reasonDict").isJsonArray()) {
            for (JsonElement e : root.getAsJsonArray("reasonDict")) {
                dict.add(e.isJsonPrimitive() ? e.getAsString() : "");
            }
        }
        Map<String, String> reasons = new HashMap<>();
        if (root.has("reasons") && root.get("reasons").isJsonObject()) {
            for (var entry : root.getAsJsonObject("reasons").entrySet()) {
                try {
                    int idx = Integer.parseInt(entry.getKey());
                    int code = entry.getValue().getAsInt();
                    if (idx >= 0 && idx < rows.size() && code >= 0 && code < dict.size()) {
                        reasons.put(rows.get(idx).id(), dict.get(code));
                    }
                } catch (RuntimeException ignored) {}
            }
        }

        Map<String, String> overrides = new HashMap<>();
        if (root.has("overrides") && root.get("overrides").isJsonObject()) {
            for (var entry : root.getAsJsonObject("overrides").entrySet()) {
                if (entry.getValue().isJsonPrimitive()) {
                    overrides.put(entry.getKey(), entry.getValue().getAsString());
                }
            }
        }

        return new ClientAtlasState(true, true, serverHash,
            Set.copyOf(enabled), Set.copyOf(completed), Set.copyOf(claimed),
            Set.copyOf(doneTasks), Set.copyOf(pending),
            Map.copyOf(reasons), Map.copyOf(overrides));
    }

    private static String string(JsonObject obj, String key) {
        JsonElement e = obj.get(key);
        return e != null && e.isJsonPrimitive() ? e.getAsString() : "";
    }

    boolean isAvailable() { return loaded && compatible && catalog() != null; }
    boolean charterAccepted() { return completed.contains(CHARTER_GATE_ID); }
    boolean isEnabled(String id) { return enabled.contains(id); }
    boolean isCompleted(String id) { return completed.contains(id); }
    boolean isClaimed(String id) { return claimed.contains(id); }
    boolean isPending(String id) { return pending.contains(id); }
    boolean isTaskDone(String sourceTask) { return doneTasks.contains(sourceTask); }
    String rawReason(String id) { return reasons.getOrDefault(id, ""); }
    String effectiveTarget(Row row, AtlasRules.Task task) {
        if (task.kind().equals("structure") && overrides.containsKey(row.id())) {
            return overrides.get(row.id());
        }
        return task.target();
    }

    boolean isUnlocked(Row row) {
        if (row.requires().isEmpty()) return true;
        return "any".equals(row.mode())
            ? row.requires().stream().anyMatch(completed::contains)
            : completed.containsAll(row.requires());
    }

    boolean isReady(Row row) {
        return row.reward() != null && isEnabled(row.id()) && isCompleted(row.id())
            && !isClaimed(row.id()) && row.node().separatePayout();
    }

    boolean hasAnyReady() {
        AtlasCatalog cat = catalog();
        if (!isAvailable() || cat == null) return false;
        return cat.quests().stream().anyMatch(this::isReady);
    }

    int totalQuests() {
        AtlasCatalog cat = catalog();
        return cat == null ? 0 : cat.quests().size();
    }

    int activeQuests() {
        AtlasCatalog cat = catalog();
        if (!isAvailable() || cat == null) return 0;
        return (int) cat.quests().stream().filter(q -> enabled.contains(q.id())).count();
    }

    int completedQuests() {
        AtlasCatalog cat = catalog();
        if (!isAvailable() || cat == null) return 0;
        return (int) cat.quests().stream().filter(q -> completed.contains(q.id())).count();
    }

    int totalShinyQuests() {
        AtlasCatalog cat = catalog();
        return cat == null ? 0 : (int) cat.quests().stream().filter(Row::shiny).count();
    }

    int completedShinyQuests() {
        AtlasCatalog cat = catalog();
        if (!isAvailable() || cat == null) return 0;
        return (int) cat.quests().stream().filter(q -> q.shiny() && completed.contains(q.id())).count();
    }

    String localizedReason(String id) {
        String raw = rawReason(id);
        if (raw.isEmpty()) return "";
        int colon = raw.indexOf(':');
        String code = colon < 0 ? raw : raw.substring(0, colon);
        String detail = colon < 0 ? inferDetail(id, code) : raw.substring(colon + 1);
        String key = QuestText.UI + "legends_reason." + code;
        return detail.isEmpty()
            ? Text.translatableWithFallback(key, raw).getString()
            : Text.translatableWithFallback(key, raw, detail).getString();
    }

    private String inferDetail(String id, String code) {
        AtlasCatalog cat = catalog();
        Row row = cat == null ? null : cat.row(id);
        if (row == null) return "";
        String wantedKind = switch (code) {
            case "missing_item" -> "item";
            case "missing_advancement" -> "advancement";
            case "missing_structure" -> "structure";
            case "missing_species" -> "catch";
            default -> "";
        };
        if (wantedKind.isEmpty()) return "";
        for (AtlasRules.Task t : row.tasks()) {
            if (t.optional()) continue;
            if (t.kind().equals(wantedKind)
                || (wantedKind.equals("catch") && (t.kind().equals("revive_fossil") || t.kind().equals("evolve_into")))) {
                return effectiveTarget(row, t);
            }
        }
        return "";
    }

    static String localizedChapter(Chapter chapter, boolean spanish) {
        return spanish ? chapter.es_es() : chapter.en_us();
    }

    static String localizedTitle(Row row, boolean spanish) {
        if (row.label() != null) return spanish ? row.label().es_es() : row.label().en_us();
        return spanish ? row.es_es().title() : row.en_us().title();
    }

    static String localizedObjective(Row row, boolean spanish) {
        if (row.label() != null) return spanish ? row.label().es_es() : row.label().en_us();
        return spanish ? row.es_es().objective() : row.en_us().objective();
    }

    static String localizedHint(Row row, boolean spanish) {
        if (row.label() != null) return "";
        return spanish ? row.es_es().hint() : row.en_us().hint();
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof ClientAtlasState that)) return false;
        return loaded == that.loaded && compatible == that.compatible && hash.equals(that.hash)
            && enabled.equals(that.enabled) && completed.equals(that.completed)
            && claimed.equals(that.claimed) && doneTasks.equals(that.doneTasks)
            && pending.equals(that.pending) && reasons.equals(that.reasons)
            && overrides.equals(that.overrides);
    }

    @Override
    public int hashCode() {
        return Objects.hash(loaded, compatible, hash, enabled, completed, claimed, doneTasks, pending, reasons, overrides);
    }
}
