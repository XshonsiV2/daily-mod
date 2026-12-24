package com.cobbleverse.challenges.atlas134;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.*;

/**
 * Immutable catalog for Daily Quest 1.4.1 Regional Chronicles (160 unique entries:
 * 100 investigations, 20 expeditions, 30 optional secrets, and 10 regional finales across 10 regions).
 * Completely separated from the 1,036 rotating quests, 128 campaign quests, 294 Codex entries,
 * and 1.4.0 Echoes systems.
 */
public final class ChronicleCatalog {
    public static final String RESOURCE_PATH = "/data/cobbleverse_challenges/atlas134/chronicles.json";
    public static final int EXPECTED_TOTAL = 160;
    public static final int EXPECTED_INVESTIGATIONS = 100;
    public static final int EXPECTED_SECRETS = 30;
    public static final int EXPECTED_EXPEDITIONS = 20;
    public static final int EXPECTED_FINALES = 10;
    public static final int EXPECTED_MAIN_PATH = 130;

    private static final Gson GSON = new GsonBuilder().disableHtmlEscaping().create();

    public record Stage(String kind, String target, int count, String filter, String fallback,
                        String labelEs, String labelEn,
                        String altKind, String altTarget, int altCount, String altFilter) {
        public Stage(String kind, String target, int count, String filter, String fallback) {
            this(kind, target, count, filter, fallback, "", "", "", "", 0, "");
        }
        public Stage(String kind, String target, int count, String filter, String fallback,
                     String labelEs, String labelEn) {
            this(kind, target, count, filter, fallback, labelEs, labelEn, "", "", 0, "");
        }
        public int safeCount() { return Math.max(1, count); }
        public String safeFilter() { return filter == null ? "" : filter; }
        public String safeFallback() { return fallback == null ? "" : fallback; }
        public boolean hasAlternative() { return altKind != null && !altKind.isBlank(); }
        public Stage asAlternativeStage() {
            return new Stage(altKind, altTarget == null ? "any" : altTarget, Math.max(1, altCount),
                altFilter == null ? "" : altFilter, "", labelEs, labelEn);
        }
        public String label(boolean spanish) {
            String primary = spanish ? labelEs : labelEn;
            if (primary != null && !primary.isBlank()) return primary;
            String other = spanish ? labelEn : labelEs;
            return other == null ? "" : other;
        }
    }

    public record RewardItem(String id, int count) {}

    public record Reward(int cobbleDollars, List<RewardItem> items, String badgeId, String trophyId, String titleId) {
        public List<RewardItem> safeItems() { return items == null ? List.of() : items; }
    }

    /** Optional 1.4.1 finale briefing, failure rule, optional challenge, and cosmetic distinction metadata. */
    public record FinaleSpec(
        String trialId,
        String themeEs,
        String themeEn,
        String rulesEs,
        String rulesEn,
        String failRuleEs,
        String failRuleEn,
        String optionalEs,
        String optionalEn,
        String distinctionId,
        String distinctionKind, // "badge", "title", "trophy"
        String distinctionIcon,
        String distinctionEs,
        String distinctionEn
    ) {
        public String theme(boolean es) { return pick(es, themeEs, themeEn); }
        public String rules(boolean es) { return pick(es, rulesEs, rulesEn); }
        public String failRule(boolean es) { return pick(es, failRuleEs, failRuleEn); }
        public String optional(boolean es) { return pick(es, optionalEs, optionalEn); }
        public String distinctionName(boolean es) { return pick(es, distinctionEs, distinctionEn); }
        private static String pick(boolean es, String a, String b) {
            String p = es ? a : b;
            return p != null && !p.isBlank() ? p : (es ? (b == null ? "" : b) : (a == null ? "" : a));
        }
    }

    public record LocaleText(String title, String story, String clue, String epilogue, String nextAction) {}

    public record Entry(
        String id,
        String region,
        String category,
        boolean secret,
        int order,
        int col,
        int row,
        List<String> requires,
        String linkedCodexId,
        String icon,
        String scene,
        int difficulty,
        List<Stage> stages,
        Reward reward,
        FinaleSpec finale,
        LocaleText es_es,
        LocaleText en_us
    ) {
        public LocaleText text(boolean spanish) {
            return spanish ? (es_es != null ? es_es : en_us) : (en_us != null ? en_us : es_es);
        }
        public List<String> safeRequires() { return requires == null ? List.of() : requires; }
        public List<Stage> safeStages() { return stages == null ? List.of() : stages; }
        public boolean isFinale() { return "finale".equals(category); }
        public boolean isExpedition() { return "expedition".equals(category); }
        public boolean isSecret() { return secret || "secret".equals(category); }
        public boolean isMainPath() { return !isSecret(); }
    }

    public record RegionInfo(
        String id,
        String slug,
        String es_name,
        String en_name,
        String badgeIcon,
        String trophyIcon,
        String portraitIcon,
        String landscapeIcon,
        String titleId,
        String titleEs,
        String titleEn
    ) {
        public String displayName(boolean spanish) { return spanish ? es_name : en_name; }
        public String titleName(boolean spanish) { return spanish ? titleEs : titleEn; }
    }

    public record MasterTitle(String id, String es_es, String en_us, String trophyIcon, String sealIcon) {
        public String displayName(boolean spanish) { return spanish ? es_es : en_us; }
    }

    private static final class RawPayload {
        int version;
        MasterTitle masterTitle;
        List<RegionInfo> regions;
        List<Entry> chronicles;
    }

    private final MasterTitle masterTitle;
    private final List<RegionInfo> regions;
    private final Map<String, RegionInfo> regionById;
    private final List<Entry> entries;
    private final List<Entry> mainPathEntries;
    private final Map<String, Entry> entryById;
    private final Map<String, Integer> indexById;
    private final Map<String, List<Entry>> entriesByRegion;
    private final Map<String, List<String>> childrenById;
    private final Map<String, Entry> finaleByRegion;

    private ChronicleCatalog(MasterTitle masterTitle, List<RegionInfo> regions, List<Entry> entries) {
        this.masterTitle = masterTitle;
        this.regions = List.copyOf(regions);
        Map<String, RegionInfo> rMap = new LinkedHashMap<>();
        for (RegionInfo r : regions) rMap.put(r.id(), r);
        this.regionById = Collections.unmodifiableMap(rMap);

        this.entries = List.copyOf(entries);
        List<Entry> mainList = new ArrayList<>(EXPECTED_MAIN_PATH);
        Map<String, Entry> eMap = new LinkedHashMap<>();
        Map<String, Integer> iMap = new LinkedHashMap<>();
        Map<String, List<Entry>> byReg = new LinkedHashMap<>();
        Map<String, List<String>> kids = new LinkedHashMap<>();
        Map<String, Entry> finReg = new LinkedHashMap<>();
        for (RegionInfo r : regions) byReg.put(r.id(), new ArrayList<>());

        for (int i = 0; i < entries.size(); i++) {
            Entry e = entries.get(i);
            eMap.put(e.id(), e);
            iMap.put(e.id(), i);
            byReg.computeIfAbsent(e.region(), k -> new ArrayList<>()).add(e);
            kids.putIfAbsent(e.id(), new ArrayList<>());
            if (e.isMainPath()) mainList.add(e);
            if (e.isFinale()) finReg.put(e.region(), e);
        }
        for (Entry e : entries) {
            for (String req : e.safeRequires()) {
                kids.computeIfAbsent(req, k -> new ArrayList<>()).add(e.id());
            }
        }
        Map<String, List<Entry>> frozenReg = new LinkedHashMap<>();
        byReg.forEach((k, v) -> frozenReg.put(k, List.copyOf(v)));
        Map<String, List<String>> frozenKids = new LinkedHashMap<>();
        kids.forEach((k, v) -> frozenKids.put(k, List.copyOf(v)));

        this.mainPathEntries = List.copyOf(mainList);
        this.entryById = Collections.unmodifiableMap(eMap);
        this.indexById = Collections.unmodifiableMap(iMap);
        this.entriesByRegion = Collections.unmodifiableMap(frozenReg);
        this.childrenById = Collections.unmodifiableMap(frozenKids);
        this.finaleByRegion = Collections.unmodifiableMap(finReg);
    }

    public static ChronicleCatalog loadBundled() throws IOException {
        try (InputStream in = ChronicleCatalog.class.getResourceAsStream(RESOURCE_PATH)) {
            if (in == null) throw new IOException("Missing bundled Chronicles catalog: " + RESOURCE_PATH);
            return load(in);
        }
    }

    public static ChronicleCatalog load(InputStream input) throws IOException {
        try (var reader = new InputStreamReader(input, StandardCharsets.UTF_8)) {
            RawPayload raw = GSON.fromJson(reader, RawPayload.class);
            if (raw == null || raw.chronicles == null || raw.regions == null) {
                throw new IOException("Invalid Chronicles JSON payload");
            }
            validate(raw);
            return new ChronicleCatalog(raw.masterTitle, raw.regions, raw.chronicles);
        } catch (RuntimeException ex) {
            throw new IOException("Failed to parse Chronicles catalog", ex);
        }
    }

    private static void validate(RawPayload raw) throws IOException {
        Set<String> ids = new HashSet<>();
        Map<String, Entry> map = new HashMap<>();
        int inv = 0, sec = 0, exp = 0, fin = 0;
        for (Entry e : raw.chronicles) {
            if (e.id() == null || e.id().isBlank() || !ids.add(e.id())) {
                throw new IOException("Duplicate or empty chronicle ID: " + e.id());
            }
            if (e.safeStages().isEmpty()) {
                throw new IOException("Chronicle has no stages: " + e.id());
            }
            map.put(e.id(), e);
            switch (e.category() == null ? "" : e.category()) {
                case "investigation" -> inv++;
                case "secret" -> sec++;
                case "expedition" -> exp++;
                case "finale" -> fin++;
                default -> throw new IOException("Unknown chronicle category: " + e.category());
            }
        }
        if (raw.chronicles.size() != EXPECTED_TOTAL || inv != EXPECTED_INVESTIGATIONS
                || sec != EXPECTED_SECRETS || exp != EXPECTED_EXPEDITIONS || fin != EXPECTED_FINALES) {
            throw new IOException("Unexpected chronicle counts: total=" + raw.chronicles.size()
                + " inv=" + inv + " sec=" + sec + " exp=" + exp + " fin=" + fin);
        }
        // Acyclic check (Kahn's algorithm)
        Map<String, Integer> indeg = new HashMap<>();
        Map<String, List<String>> adj = new HashMap<>();
        for (Entry e : raw.chronicles) {
            indeg.put(e.id(), e.safeRequires().size());
            adj.putIfAbsent(e.id(), new ArrayList<>());
            for (String req : e.safeRequires()) {
                if (!map.containsKey(req)) throw new IOException("Unknown chronicle prerequisite " + req + " in " + e.id());
                adj.computeIfAbsent(req, k -> new ArrayList<>()).add(e.id());
            }
        }
        ArrayDeque<String> q = new ArrayDeque<>();
        indeg.forEach((k, v) -> { if (v == 0) q.add(k); });
        int visited = 0;
        while (!q.isEmpty()) {
            String cur = q.poll();
            visited++;
            for (String nxt : adj.getOrDefault(cur, List.of())) {
                int d = indeg.get(nxt) - 1;
                indeg.put(nxt, d);
                if (d == 0) q.add(nxt);
            }
        }
        if (visited != raw.chronicles.size()) {
            throw new IOException("Cycle detected in Chronicles prerequisite graph");
        }
    }

    public MasterTitle masterTitle() { return masterTitle; }
    public List<RegionInfo> regions() { return regions; }
    public RegionInfo region(String id) { return regionById.get(id); }
    public List<Entry> entries() { return entries; }
    public List<Entry> mainPathEntries() { return mainPathEntries; }
    public Entry entry(String id) { return entryById.get(id); }
    public Entry finaleForRegion(String regionId) { return finaleByRegion.get(regionId); }
    public int indexOf(String id) { return indexById.getOrDefault(id, -1); }
    public List<Entry> entriesForRegion(String regionId) { return entriesByRegion.getOrDefault(regionId, List.of()); }
    public List<String> childrenOf(String id) { return childrenById.getOrDefault(id, List.of()); }
    public int size() { return entries.size(); }

    public int mainStepNumber(String id) {
        int idx = 0;
        for (Entry e : mainPathEntries) {
            idx++;
            if (e.id().equals(id)) return idx;
        }
        return -1;
    }

    public Entry firstMainEntry(String regionId) {
        for (Entry e : entriesForRegion(regionId)) {
            if (e.isMainPath()) return e;
        }
        return null;
    }
}
