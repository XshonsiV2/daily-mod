package com.cobbleverse.challenges.client;

import com.cobbleverse.challenges.AtlasCatalog;
import com.cobbleverse.challenges.AtlasCatalog.Chapter;
import com.cobbleverse.challenges.AtlasCatalog.Row;
import com.cobbleverse.challenges.AtlasManager;
import com.cobbleverse.challenges.AtlasRules;
import com.cobbleverse.challenges.CobbleverseChallenges;
import com.cobbleverse.challenges.atlas133.CodexGuide;
import com.cobbleverse.challenges.atlas133.CodexGuide.State;
import com.cobbleverse.challenges.atlas133.CodexGuide.Totals;
import com.cobbleverse.challenges.atlas133.CodexRoutes.Entry;
import com.cobbleverse.challenges.atlas134.ChronicleCatalog;
import com.cobbleverse.challenges.atlas134.ChronicleManager;
import com.cobbleverse.challenges.echoes140.EchoesCatalog;
import com.cobbleverse.challenges.echoes140.EchoesManager;
import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.io.IOException;
import java.io.InputStream;
import java.util.*;
import net.minecraft.text.Text;

/**
 * Client-side view of the Legendary Codex. Static metadata (atlas.json, routes.json, CodexGuide)
 * is loaded once from bundled resources; only compact server bitsets, partial counts, overrides
 * and reason codes travel over the network.
 */
final class ClientAtlasState {
    static final String CHARTER_GATE_ID = "gate52_02fd55d3061fb0de";
    static final ClientAtlasState EMPTY = new ClientAtlasState(false, false, false, "",
        Set.of(), Set.of(), Set.of(), Set.of(), Set.of(), Set.of(), Set.of(), Map.of(), Map.of(), Map.of(),
        ChronicleClientData.EMPTY, emptyEchoes());

    private static final Gson ECHOES_GSON = new Gson();
    private static volatile AtlasCatalog cachedCatalog;
    private static volatile CodexGuide cachedGuide;
    private static volatile Map<String, Entry> cachedRoutes;
    private static volatile ChronicleCatalog cachedChronicles;
    private static volatile EchoesCatalog cachedEchoes;

    private static EchoesManager.CompactSnapshot emptyEchoes() {
        return new EchoesManager.CompactSnapshot(
            0, 1, List.of(), Map.of(), 0, 0, 0,
            List.of(), List.of(), List.of(), Map.of(), Map.of(),
            "", "field", Map.of(), Map.of(), List.of(), List.of(),
            List.of(), Map.of(), List.of(), List.of(), Map.of(), Map.of(),
            List.of(), List.of(), "", "", "", List.of(), "", 0, 0, false, 0,
            List.of(), List.of(), List.of(), List.of(),
            List.of("cos_frame_classic", "cos_effect_subtle"),
            "cos_frame_classic", "", "cos_effect_subtle", "", false, "", "", "", 0
        );
    }

    record ChronicleClientData(
        Set<String> completed,
        Set<String> claimed,
        Set<String> unlocked,
        Map<String, Integer> stageIndex,
        Map<String, Integer> stageProgress,
        Map<String, Long> history,
        Set<String> badges,
        Set<String> trophies,
        Set<String> titles,
        String selectedTitle,
        Set<String> distinctions,
        String pinnedChronicleId,
        Map<String, ChronicleManager.TrialView> activeTrials
    ) {
        static final ChronicleClientData EMPTY = new ChronicleClientData(
            Set.of(), Set.of(), Set.of(), Map.of(), Map.of(), Map.of(), Set.of(), Set.of(), Set.of(), "",
            Set.of(), "", Map.of());
    }

    private final boolean loaded;
    private final boolean compatible;
    private final boolean altEnabled;
    private final String hash;
    private final Set<String> enabled;
    private final Set<String> fieldRoutes;
    private final Set<String> unverifiedRoutes;
    private final Set<String> completed;
    private final Set<String> claimed;
    private final Set<String> doneTasks;
    private final Set<String> pending;
    private final Map<String, String> reasons;
    private final Map<String, String> overrides;
    private final Map<String, Integer> partial;
    private final Map<String, State> states;
    private final ChronicleClientData chronicles;
    private final EchoesManager.CompactSnapshot echoes;

    private ClientAtlasState(boolean loaded, boolean compatible, boolean altEnabled, String hash,
                             Set<String> enabled, Set<String> fieldRoutes, Set<String> unverifiedRoutes,
                             Set<String> completed, Set<String> claimed, Set<String> doneTasks, Set<String> pending,
                             Map<String, String> reasons, Map<String, String> overrides, Map<String, Integer> partial,
                             ChronicleClientData chronicles, EchoesManager.CompactSnapshot echoes) {
        this.loaded = loaded;
        this.compatible = compatible;
        this.altEnabled = altEnabled;
        this.hash = hash;
        this.enabled = enabled;
        this.fieldRoutes = fieldRoutes;
        this.unverifiedRoutes = unverifiedRoutes;
        this.completed = completed;
        this.claimed = claimed;
        this.doneTasks = doneTasks;
        this.pending = pending;
        this.reasons = reasons;
        this.overrides = overrides;
        this.partial = partial;
        this.chronicles = chronicles == null ? ChronicleClientData.EMPTY : chronicles;
        this.echoes = echoes == null ? emptyEchoes() : echoes;
        CodexGuide g = guide();
        this.states = (loaded && compatible && g != null) ? g.states(enabled, completed) : Map.of();
    }

    static AtlasCatalog catalog() {
        AtlasCatalog current = cachedCatalog;
        if (current != null) return current;
        synchronized (ClientAtlasState.class) {
            if (cachedCatalog != null) return cachedCatalog;
            try (InputStream input = ClientAtlasState.class.getResourceAsStream("/data/cobbleverse_challenges/atlas/atlas.json")) {
                if (input != null) {
                    cachedCatalog = AtlasCatalog.load(input);
                    cachedGuide = AtlasManager.buildGuide(cachedCatalog);
                }
            } catch (IOException exception) {
                CobbleverseChallenges.LOGGER.error("Could not load local Legendary Codex metadata.", exception);
            }
            return cachedCatalog;
        }
    }

    static CodexGuide guide() {
        if (cachedGuide != null) return cachedGuide;
        catalog();
        return cachedGuide;
    }

    static Map<String, Entry> routes() {
        Map<String, Entry> current = cachedRoutes;
        if (current != null) return current;
        synchronized (ClientAtlasState.class) {
            if (cachedRoutes != null) return cachedRoutes;
            try {
                cachedRoutes = AtlasManager.loadBundledRoutes();
            } catch (IOException exception) {
                CobbleverseChallenges.LOGGER.error("Could not load local Codex alternative routes.", exception);
                cachedRoutes = Map.of();
            }
            return cachedRoutes;
        }
    }

    static ChronicleCatalog chroniclesCatalog() {
        ChronicleCatalog current = cachedChronicles;
        if (current != null) return current;
        synchronized (ClientAtlasState.class) {
            if (cachedChronicles != null) return cachedChronicles;
            try {
                cachedChronicles = ChronicleCatalog.loadBundled();
            } catch (IOException exception) {
                CobbleverseChallenges.LOGGER.error("Could not load local Legendary Chronicles catalog.", exception);
            }
            return cachedChronicles;
        }
    }

    static EchoesCatalog echoesCatalog() {
        EchoesCatalog current = cachedEchoes;
        if (current != null) return current;
        synchronized (ClientAtlasState.class) {
            if (cachedEchoes != null) return cachedEchoes;
            try {
                cachedEchoes = EchoesCatalog.loadBundled();
            } catch (IOException exception) {
                CobbleverseChallenges.LOGGER.error("Could not load local Echoes 1.4.0 catalog.", exception);
            }
            return cachedEchoes;
        }
    }

    static ClientAtlasState read(JsonElement element) {
        if (element == null || !element.isJsonObject()) return EMPTY;
        JsonObject root = element.getAsJsonObject();
        boolean serverLoaded = root.has("loaded") && root.get("loaded").getAsBoolean();
        int protocol = root.has("protocol") ? root.get("protocol").getAsInt() : 0;
        String serverHash = root.has("hash") && root.get("hash").isJsonPrimitive() ? root.get("hash").getAsString() : "";
        boolean altOn = root.has("altEnabled") && root.get("altEnabled").getAsBoolean();
        AtlasCatalog cat = catalog();
        if (!serverLoaded || cat == null || protocol != 1 || !serverHash.equals(cat.hash())) {
            return new ClientAtlasState(serverLoaded, false, altOn, serverHash,
                Set.of(), Set.of(), Set.of(), Set.of(), Set.of(), Set.of(), Set.of(), Map.of(), Map.of(), Map.of(),
                ChronicleClientData.EMPTY, emptyEchoes());
        }

        List<Row> rows = cat.orderedRows();
        List<String> taskIds = cat.orderedTaskIds();
        BitSet enabledBits = AtlasManager.decodeBits(string(root, "enabled"));
        BitSet fieldBits = AtlasManager.decodeBits(string(root, "fieldRoutes"));
        BitSet unverifiedBits = AtlasManager.decodeBits(string(root, "unverifiedRoutes"));
        BitSet completedBits = AtlasManager.decodeBits(string(root, "completed"));
        BitSet claimedBits = AtlasManager.decodeBits(string(root, "claimed"));
        BitSet doneTaskBits = AtlasManager.decodeBits(string(root, "doneTasks"));

        Set<String> enabled = new HashSet<>();
        Set<String> fieldRoutes = new HashSet<>();
        Set<String> unverifiedRoutes = new HashSet<>();
        Set<String> completed = new HashSet<>();
        Set<String> claimed = new HashSet<>();
        for (int i = 0; i < rows.size(); i++) {
            String id = rows.get(i).id();
            if (enabledBits.get(i)) enabled.add(id);
            if (fieldBits.get(i)) fieldRoutes.add(id);
            if (unverifiedBits.get(i)) unverifiedRoutes.add(id);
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

        Map<String, Integer> partial = new HashMap<>();
        if (root.has("partial") && root.get("partial").isJsonObject()) {
            for (var entry : root.getAsJsonObject("partial").entrySet()) {
                try {
                    int val = entry.getValue().getAsInt();
                    if (val > 0) partial.put(entry.getKey(), val);
                } catch (RuntimeException ignored) {}
            }
        }

        ChronicleClientData chrData = readChronicles(root.has("chronicles") ? root.get("chronicles") : null);
        EchoesManager.CompactSnapshot echoesData = readEchoes(root.has("echoes") ? root.get("echoes") : null);

        return new ClientAtlasState(true, true, altOn, serverHash,
            Set.copyOf(enabled), Set.copyOf(fieldRoutes), Set.copyOf(unverifiedRoutes),
            Set.copyOf(completed), Set.copyOf(claimed), Set.copyOf(doneTasks), Set.copyOf(pending),
            Map.copyOf(reasons), Map.copyOf(overrides), Map.copyOf(partial), chrData, echoesData);
    }

    private static EchoesManager.CompactSnapshot readEchoes(JsonElement el) {
        if (el == null || !el.isJsonObject()) return emptyEchoes();
        try {
            EchoesManager.CompactSnapshot parsed = ECHOES_GSON.fromJson(el, EchoesManager.CompactSnapshot.class);
            return parsed == null ? emptyEchoes() : parsed;
        } catch (RuntimeException ignored) {
            return emptyEchoes();
        }
    }

    private static ChronicleClientData readChronicles(JsonElement el) {
        ChronicleCatalog ccat = chroniclesCatalog();
        if (el == null || !el.isJsonObject() || ccat == null) return ChronicleClientData.EMPTY;
        JsonObject obj = el.getAsJsonObject();
        byte[] compBytes = decodeRaw(string(obj, "completedBits"));
        byte[] claimBytes = decodeRaw(string(obj, "claimedBits"));
        byte[] unlkBytes = decodeRaw(string(obj, "unlockedBits"));
        Set<String> comp = new LinkedHashSet<>();
        Set<String> claim = new LinkedHashSet<>();
        Set<String> unlk = new LinkedHashSet<>();
        List<ChronicleCatalog.Entry> entries = ccat.entries();
        for (int i = 0; i < entries.size(); i++) {
            String id = entries.get(i).id();
            if (ChronicleManager.bitSet(compBytes, i)) comp.add(id);
            if (ChronicleManager.bitSet(claimBytes, i)) claim.add(id);
            if (ChronicleManager.bitSet(unlkBytes, i)) unlk.add(id);
        }
        Map<String, Integer> sIdx = new HashMap<>();
        if (obj.has("activeStageIndex") && obj.get("activeStageIndex").isJsonObject()) {
            for (var e : obj.getAsJsonObject("activeStageIndex").entrySet()) {
                try { sIdx.put(e.getKey(), e.getValue().getAsInt()); } catch (RuntimeException ignored) {}
            }
        }
        Map<String, Integer> sProg = new HashMap<>();
        if (obj.has("activeStageProgress") && obj.get("activeStageProgress").isJsonObject()) {
            for (var e : obj.getAsJsonObject("activeStageProgress").entrySet()) {
                try { sProg.put(e.getKey(), e.getValue().getAsInt()); } catch (RuntimeException ignored) {}
            }
        }
        Map<String, Long> hist = new LinkedHashMap<>();
        if (obj.has("recentHistory") && obj.get("recentHistory").isJsonObject()) {
            for (var e : obj.getAsJsonObject("recentHistory").entrySet()) {
                try { hist.put(e.getKey(), e.getValue().getAsLong()); } catch (RuntimeException ignored) {}
            }
        }
        Set<String> badges = readStringSet(obj, "badges");
        Set<String> trophies = readStringSet(obj, "trophies");
        Set<String> titles = readStringSet(obj, "titles");
        String selTitle = string(obj, "selectedTitle");
        Set<String> distinctions = readStringSet(obj, "distinctions");
        String pinnedId = string(obj, "pinnedChronicleId");
        Map<String, ChronicleManager.TrialView> trials = new LinkedHashMap<>();
        if (obj.has("activeTrials") && obj.get("activeTrials").isJsonObject()) {
            for (var e : obj.getAsJsonObject("activeTrials").entrySet()) {
                try {
                    ChronicleManager.TrialView tv = ECHOES_GSON.fromJson(e.getValue(), ChronicleManager.TrialView.class);
                    if (tv != null) trials.put(e.getKey(), tv);
                } catch (RuntimeException ignored) {}
            }
        }
        return new ChronicleClientData(Set.copyOf(comp), Set.copyOf(claim), Set.copyOf(unlk),
            Map.copyOf(sIdx), Map.copyOf(sProg), Collections.unmodifiableMap(hist),
            Set.copyOf(badges), Set.copyOf(trophies), Set.copyOf(titles), selTitle,
            Set.copyOf(distinctions), pinnedId, Map.copyOf(trials));
    }

    private static byte[] decodeRaw(String s) {
        if (s == null || s.isEmpty()) return new byte[0];
        try { return Base64.getDecoder().decode(s); } catch (IllegalArgumentException bad) { return new byte[0]; }
    }

    private static Set<String> readStringSet(JsonObject obj, String key) {
        Set<String> out = new LinkedHashSet<>();
        if (obj.has(key) && obj.get(key).isJsonArray()) {
            for (JsonElement e : obj.getAsJsonArray(key)) {
                if (e.isJsonPrimitive()) out.add(e.getAsString());
            }
        }
        return out;
    }

    ChronicleClientData chronicles() { return chronicles; }
    EchoesManager.CompactSnapshot echoes() { return echoes; }
    boolean isChronicleCompleted(String id) { return chronicles.completed().contains(id); }
    boolean isChronicleClaimed(String id) { return chronicles.claimed().contains(id); }
    boolean isChronicleUnlocked(String id) { return chronicles.unlocked().contains(id) || isChronicleCompleted(id); }
    boolean isChronicleVisible(ChronicleCatalog.Entry e) { return e != null && (!e.isSecret() || isChronicleUnlocked(e.id())); }
    boolean isChronicleReady(String id) { return isChronicleCompleted(id) && !isChronicleClaimed(id); }
    int chronicleStageIndex(String id) { return chronicles.stageIndex().getOrDefault(id, 0); }
    int chronicleStageProgress(String id) { return chronicles.stageProgress().getOrDefault(id, 0); }
    boolean hasChronicleDistinction(String id) { return id != null && chronicles.distinctions().contains(id); }
    String pinnedChronicleId() { return chronicles.pinnedChronicleId(); }
    ChronicleManager.TrialView chronicleTrial(String id) { return chronicles.activeTrials().get(id); }

    int chronicleMainCompletedCount() {
        ChronicleCatalog ccat = chroniclesCatalog();
        if (ccat == null) return 0;
        int n = 0;
        for (ChronicleCatalog.Entry e : ccat.mainPathEntries()) {
            if (isChronicleCompleted(e.id())) n++;
        }
        return n;
    }

    String chronicleBlockingRequirement(ChronicleCatalog.Entry e) {
        if (e == null || isChronicleUnlocked(e.id())) return "";
        for (String req : e.safeRequires()) {
            if (!isChronicleCompleted(req)) return req;
        }
        return "";
    }

    private static String string(JsonObject obj, String key) {
        JsonElement e = obj.get(key);
        return e != null && e.isJsonPrimitive() ? e.getAsString() : "";
    }

    boolean isAvailable() { return loaded && compatible && catalog() != null; }
    boolean altEnabled() { return altEnabled; }
    boolean charterAccepted() { return completed.contains(CHARTER_GATE_ID); }
    boolean isEnabled(String id) { return enabled.contains(id); }
    boolean isFieldRoute(String id) { return fieldRoutes.contains(id); }
    boolean isUnverified(String id) { return unverifiedRoutes.contains(id); }
    boolean isCompleted(String id) { return completed.contains(id); }
    boolean isClaimed(String id) { return claimed.contains(id); }
    boolean isPending(String id) { return pending.contains(id); }
    boolean isTaskDone(String sourceTask) { return doneTasks.contains(sourceTask); }
    int partialAmount(String id) { return partial.getOrDefault(id, 0); }
    Entry routeEntry(String id) { return routes().get(id); }
    Map<String, State> guideStates() { return states; }
    State state(String id) { return states.getOrDefault(id, State.UNAVAILABLE); }
    String rawReason(String id) { return reasons.getOrDefault(id, ""); }

    Totals totals(String region) {
        CodexGuide g = guide();
        if (g == null) return new Totals(0, 0, 0, 0, 0, 0);
        return g.totals(region == null ? "" : region, states);
    }

    String visualTier(Row row) {
        CodexGuide g = guide();
        if (g == null || row == null) return "normal";
        int required = (int) row.tasks().stream().filter(t -> !t.optional()).count();
        return g.tier(row.id(), Math.max(1, required));
    }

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
        return row.reward() != null && isCompleted(row.id())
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
        return totals("").accessible();
    }

    int completedQuests() {
        return totals("").completed();
    }

    int totalShinyQuests() {
        return totals("").shiny();
    }

    int completedShinyQuests() {
        return totals("").shinyCompleted();
    }

    String localizedRouteObjective(Row row, boolean spanish) {
        if (isFieldRoute(row.id())) {
            Entry entry = routeEntry(row.id());
            if (entry != null) return spanish ? entry.es() : entry.en();
        }
        return localizedObjective(row, spanish);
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
        if (code.equals("unverified_spawn") || code.equals("missing_fossil") || code.equals("missing_biome")) {
            Entry entry = routeEntry(id);
            if (entry != null) return entry.target();
        }
        AtlasCatalog cat = catalog();
        Row row = cat == null ? null : cat.row(id);
        if (row == null) return "";
        String wantedKind = switch (code) {
            case "missing_item" -> "item";
            case "missing_advancement" -> "advancement";
            case "missing_structure", "unverified_structure" -> "structure";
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
        return loaded == that.loaded && compatible == that.compatible && altEnabled == that.altEnabled
            && hash.equals(that.hash) && enabled.equals(that.enabled)
            && fieldRoutes.equals(that.fieldRoutes) && unverifiedRoutes.equals(that.unverifiedRoutes)
            && completed.equals(that.completed) && claimed.equals(that.claimed)
            && doneTasks.equals(that.doneTasks) && pending.equals(that.pending)
            && reasons.equals(that.reasons) && overrides.equals(that.overrides)
            && partial.equals(that.partial) && chronicles.equals(that.chronicles)
            && echoes.equals(that.echoes);
    }

    @Override
    public int hashCode() {
        return Objects.hash(loaded, compatible, altEnabled, hash, enabled, fieldRoutes, unverifiedRoutes,
            completed, claimed, doneTasks, pending, reasons, overrides, partial, chronicles, echoes);
    }
}
