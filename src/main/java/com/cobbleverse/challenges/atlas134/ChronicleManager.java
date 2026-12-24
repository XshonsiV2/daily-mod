package com.cobbleverse.challenges.atlas134;

import com.cobbleverse.challenges.atlas134.ChronicleCatalog.Entry;
import com.cobbleverse.challenges.atlas134.ChronicleCatalog.Stage;

import java.util.*;

/**
 * Pure server-side progression, secret visibility, history timestamps, badges/trophies/titles,
 * and compact sync engine for Daily Quest 1.3.4 Legendary Chronicles.
 * Zero dependency on rotating quests, campaign quests, or base 294 Codex counters.
 */
public final class ChronicleManager {
    public static final String MASTER_TITLE_ID = "title_atlas_master";
    public static final double SURVEY_BLOCKS_REQUIRED = 48.0;

    public enum Status {
        LOCKED,
        ACTIVE,
        READY,
        CLAIMED
    }

    /** Serializable per-player state embedded atomically inside player progress. */
    public static final class ChronicleState {
        public Map<String, Integer> stageIndex = new LinkedHashMap<>();
        public Map<String, Integer> stageProgress = new LinkedHashMap<>();
        public Map<String, Set<String>> stageDistinct = new LinkedHashMap<>();
        public Map<String, Long> completedAt = new LinkedHashMap<>();
        public Set<String> claimed = new LinkedHashSet<>();
        public Set<String> badges = new LinkedHashSet<>();
        public Set<String> trophies = new LinkedHashSet<>();
        public Set<String> titles = new LinkedHashSet<>();
        public String selectedTitle = "";

        public void normalize() {
            if (stageIndex == null) stageIndex = new LinkedHashMap<>();
            if (stageProgress == null) stageProgress = new LinkedHashMap<>();
            if (stageDistinct == null) stageDistinct = new LinkedHashMap<>();
            if (completedAt == null) completedAt = new LinkedHashMap<>();
            if (claimed == null) claimed = new LinkedHashSet<>();
            if (badges == null) badges = new LinkedHashSet<>();
            if (trophies == null) trophies = new LinkedHashSet<>();
            if (titles == null) titles = new LinkedHashSet<>();
            if (selectedTitle == null) selectedTitle = "";
        }
    }

    /** Server-verified event facts dispatched from Fabric/Cobblemon hooks. */
    public record Event(
        String kind,            // survey, capture, victory, evolve, hatch, fossil
        String speciesId,       // e.g. "cobblemon:articuno"
        Set<String> types,      // lowercase elemental types e.g. {"ice", "flying"}
        String biomeCategory,   // e.g. "snowy", "mountain", "forest", ...
        String weather,         // "clear", "rain", "thunder"
        String timeOfDay,       // "dawn", "day", "dusk", "night"
        double movedBlocks,     // verified grounded/swimming distance in same dimension
        Set<String> verifiedStructures, // structures present & reachable on this server
        Set<String> pokedexSpecies,     // known distinct species for player
        long timestampMs
    ) {
        public static Event ofSurvey(String biomeCategory, String weather, String timeOfDay,
                                     double movedBlocks, Set<String> verifiedStructures, long ts) {
            return new Event("survey", "", Set.of(), norm(biomeCategory), norm(weather), norm(timeOfDay),
                movedBlocks, verifiedStructures == null ? Set.of() : verifiedStructures, Set.of(), ts);
        }

        public static Event ofCapture(String speciesId, Set<String> types, String weather, String timeOfDay,
                                      Set<String> pokedex, long ts) {
            return new Event("capture", norm(speciesId), normSet(types), "", norm(weather), norm(timeOfDay),
                0.0, Set.of(), pokedex == null ? Set.of() : pokedex, ts);
        }

        public static Event ofVictory(String speciesId, Set<String> types, String weather, String timeOfDay, long ts) {
            return new Event("victory", norm(speciesId), normSet(types), "", norm(weather), norm(timeOfDay),
                0.0, Set.of(), Set.of(), ts);
        }

        public static Event ofEvolve(String speciesId, Set<String> types, long ts) {
            return new Event("evolve", norm(speciesId), normSet(types), "", "clear", "day", 0.0, Set.of(), Set.of(), ts);
        }

        public static Event ofHatch(String speciesId, Set<String> types, long ts) {
            return new Event("hatch", norm(speciesId), normSet(types), "", "clear", "day", 0.0, Set.of(), Set.of(), ts);
        }

        public static Event ofFossil(String speciesId, Set<String> types, long ts) {
            return new Event("fossil", norm(speciesId), normSet(types), "", "clear", "day", 0.0, Set.of(), Set.of(), ts);
        }

        private static String norm(String s) {
            return s == null ? "" : s.trim().toLowerCase(Locale.ROOT);
        }

        private static Set<String> normSet(Set<String> in) {
            if (in == null || in.isEmpty()) return Set.of();
            Set<String> out = new LinkedHashSet<>();
            for (String s : in) if (s != null && !s.isBlank()) out.add(s.trim().toLowerCase(Locale.ROOT));
            return out;
        }
    }

    /** Compact network snapshot (< 4 KB) sent to client alongside AtlasSync. */
    public record CompactSnapshot(
        String completedBits,
        String claimedBits,
        String unlockedBits,
        Map<String, Integer> activeStageIndex,
        Map<String, Integer> activeStageProgress,
        Map<String, Long> recentHistory,
        List<String> badges,
        List<String> trophies,
        List<String> titles,
        String selectedTitle
    ) {}

    public record RegionStats(int completed, int claimed, int total, int secretsFound, int secretsTotal) {}

    public record ClaimResult(boolean ok, String reason, int cobbleDollars, List<ChronicleCatalog.RewardItem> items,
                              boolean unlockedMasterTitle) {}

    private final ChronicleCatalog catalog;

    public ChronicleManager(ChronicleCatalog catalog) {
        this.catalog = Objects.requireNonNull(catalog, "catalog");
    }

    public ChronicleCatalog catalog() {
        return catalog;
    }

    public boolean isUnlocked(ChronicleState state, Entry entry) {
        if (state == null || entry == null) return false;
        state.normalize();
        // Never retroactively lock an already completed or claimed chronicle.
        if (state.completedAt.containsKey(entry.id()) || state.claimed.contains(entry.id())) {
            return true;
        }
        for (String req : entry.safeRequires()) {
            if (!state.completedAt.containsKey(req)) return false;
        }
        return true;
    }

    /** Secrets remain hidden until unlocked or completed (including search and tooltips). */
    public boolean isVisible(ChronicleState state, Entry entry) {
        if (entry == null) return false;
        return !entry.isSecret() || isUnlocked(state, entry);
    }

    public Status status(ChronicleState state, Entry entry) {
        state.normalize();
        if (state.claimed.contains(entry.id())) return Status.CLAIMED;
        if (state.completedAt.containsKey(entry.id())) return Status.READY;
        return isUnlocked(state, entry) ? Status.ACTIVE : Status.LOCKED;
    }

    public int currentStageIndex(ChronicleState state, Entry entry) {
        state.normalize();
        if (state.completedAt.containsKey(entry.id())) return entry.safeStages().size();
        return Math.min(state.stageIndex.getOrDefault(entry.id(), 0), entry.safeStages().size());
    }

    public int currentStageProgress(ChronicleState state, Entry entry) {
        state.normalize();
        int idx = currentStageIndex(state, entry);
        if (idx >= entry.safeStages().size()) return 0;
        return state.stageProgress.getOrDefault(entry.id(), 0);
    }

    /**
     * Evaluate a verified server event across all currently unlocked, incomplete Chronicles.
     * Returns list of chronicle IDs newly completed by this event.
     */
    public List<String> applyEvent(ChronicleState state, Event event) {
        if (state == null || event == null) return List.of();
        state.normalize();
        List<String> newlyCompleted = new ArrayList<>();
        // Run up to 2 passes so completing a prerequisite doesn't double-credit the same event into a child,
        // only active entries at event arrival receive credit.
        List<Entry> eligible = new ArrayList<>();
        for (Entry e : catalog.entries()) {
            if (!state.completedAt.containsKey(e.id()) && isUnlocked(state, e)) {
                eligible.add(e);
            }
        }
        for (Entry e : eligible) {
            if (advanceEntry(state, e, event)) {
                newlyCompleted.add(e.id());
            }
        }
        return newlyCompleted;
    }

    private boolean advanceEntry(ChronicleState state, Entry entry, Event event) {
        List<Stage> stages = entry.safeStages();
        int idx = state.stageIndex.getOrDefault(entry.id(), 0);
        if (idx >= stages.size()) return false;
        Stage stage = stages.get(idx);
        boolean progressed = evaluateStage(state, entry.id(), stage, event);
        if (!progressed) return false;

        int progress = state.stageProgress.getOrDefault(entry.id(), 0);
        if (progress >= stage.safeCount()) {
            idx++;
            state.stageIndex.put(entry.id(), idx);
            state.stageProgress.remove(entry.id());
            state.stageDistinct.remove(entry.id());
            if (idx >= stages.size()) {
                long ts = event.timestampMs() > 0 ? event.timestampMs() : System.currentTimeMillis();
                state.completedAt.put(entry.id(), ts);
                state.stageIndex.remove(entry.id());
                return true;
            }
        }
        return false;
    }

    private boolean evaluateStage(ChronicleState state, String cid, Stage stage, Event ev) {
        String kind = stage.kind() == null ? "" : stage.kind();
        return switch (kind) {
            case "biome_survey" -> {
                if (!"survey".equals(ev.kind()) || ev.movedBlocks() < SURVEY_BLOCKS_REQUIRED) yield false;
                if (!matchesBiome(stage.target(), ev.biomeCategory())) yield false;
                increment(state, cid, 1);
                yield true;
            }
            case "structure_or_field" -> {
                if (!"survey".equals(ev.kind())) yield false;
                boolean structAvailable = ev.verifiedStructures().contains(stage.target());
                if (structAvailable) {
                    if (ev.verifiedStructures().contains("visited:" + stage.target()) || ev.movedBlocks() >= SURVEY_BLOCKS_REQUIRED) {
                        increment(state, cid, 1);
                        yield true;
                    }
                    yield false;
                }
                // Field report fallback when structure is absent on this server: never grants capture/shiny!
                String fallbackBiome = stage.safeFallback().isBlank() ? "any" : stage.safeFallback();
                if (ev.movedBlocks() >= SURVEY_BLOCKS_REQUIRED && matchesBiome(fallbackBiome, ev.biomeCategory())) {
                    increment(state, cid, 1);
                    yield true;
                }
                yield false;
            }
            case "species_type" -> {
                if (!"capture".equals(ev.kind()) && !"victory".equals(ev.kind())) yield false;
                if (ev.speciesId().isBlank() || !matchesType(stage.target(), ev.types())) yield false;
                yield recordDistinct(state, cid, ev.speciesId());
            }
            case "pokedex_distinct" -> {
                if (!"capture".equals(ev.kind()) && !"victory".equals(ev.kind()) && !"evolve".equals(ev.kind()) && !"hatch".equals(ev.kind())) {
                    yield false;
                }
                boolean changed = false;
                if (!ev.speciesId().isBlank() && matchesType(stage.target(), ev.types())) {
                    changed = recordDistinct(state, cid, ev.speciesId());
                }
                if ("any".equalsIgnoreCase(stage.target()) && !ev.pokedexSpecies().isEmpty()) {
                    for (String sp : ev.pokedexSpecies()) {
                        changed |= recordDistinct(state, cid, sp);
                    }
                }
                yield changed;
            }
            case "battle_victory" -> {
                if (!"victory".equals(ev.kind())) yield false;
                if (!matchesType(stage.target(), ev.types())) yield false;
                if (!matchesCondition(stage.safeFilter(), ev.weather(), ev.timeOfDay())) yield false;
                increment(state, cid, 1);
                yield true;
            }
            case "capture_condition" -> {
                if (!"capture".equals(ev.kind())) yield false;
                if (!matchesType(stage.target(), ev.types())) yield false;
                if (!matchesCondition(stage.safeFilter(), ev.weather(), ev.timeOfDay())) yield false;
                increment(state, cid, 1);
                yield true;
            }
            case "evolve_species" -> {
                if (!"evolve".equals(ev.kind())) yield false;
                if (!matchesType(stage.target(), ev.types())) yield false;
                increment(state, cid, 1);
                yield true;
            }
            case "hatch_egg" -> {
                if (!"hatch".equals(ev.kind())) yield false;
                if (!matchesType(stage.target(), ev.types())) yield false;
                increment(state, cid, 1);
                yield true;
            }
            case "revive_fossil" -> {
                if (!"fossil".equals(ev.kind())) yield false;
                if (!"any".equalsIgnoreCase(stage.target()) && !stage.target().equalsIgnoreCase(ev.speciesId())) yield false;
                increment(state, cid, 1);
                yield true;
            }
            case "multi_era_compare" -> {
                if (!"capture".equals(ev.kind()) && !"victory".equals(ev.kind())) yield false;
                if (ev.speciesId().isBlank()) yield false;
                String[] parts = stage.target().split("\\|");
                if (parts.length != 2) yield false;
                boolean matchesA = matchesType(parts[0], ev.types());
                boolean matchesB = matchesType(parts[1], ev.types());
                if (!matchesA && !matchesB) yield false;
                String bucket = (matchesA ? "A:" : "B:") + ev.speciesId();
                Set<String> set = state.stageDistinct.computeIfAbsent(cid, k -> new LinkedHashSet<>());
                if (!set.add(bucket)) yield false;
                int aCount = 0, bCount = 0;
                for (String s : set) {
                    if (s.startsWith("A:")) aCount++;
                    else if (s.startsWith("B:")) bCount++;
                }
                // Count paired comparisons (min of both eras) so player must log BOTH past and future types!
                state.stageProgress.put(cid, Math.min(aCount, bCount));
                yield true;
            }
            default -> false;
        };
    }

    private static void increment(ChronicleState state, String cid, int delta) {
        state.stageProgress.put(cid, state.stageProgress.getOrDefault(cid, 0) + delta);
    }

    private static boolean recordDistinct(ChronicleState state, String cid, String key) {
        Set<String> set = state.stageDistinct.computeIfAbsent(cid, k -> new LinkedHashSet<>());
        if (!set.add(key)) return false;
        state.stageProgress.put(cid, set.size());
        return true;
    }

    public static boolean matchesBiome(String expected, String actual) {
        if (expected == null || expected.isBlank() || "any".equalsIgnoreCase(expected)) return true;
        if (actual == null || actual.isBlank()) return false;
        String e = expected.toLowerCase(Locale.ROOT);
        String a = actual.toLowerCase(Locale.ROOT);
        if (a.equals(e) || a.contains(e)) return true;
        return switch (e) {
            case "snowy" -> a.contains("snow") || a.contains("ice") || a.contains("frozen") || a.contains("grove") || a.contains("peaks");
            case "mountain" -> a.contains("peak") || a.contains("slope") || a.contains("hill") || a.contains("windswept") || a.contains("stony");
            case "forest" -> a.contains("forest") || a.contains("wood") || a.contains("taiga") || a.contains("birch") || a.contains("cherry");
            case "birch" -> a.contains("birch") || a.contains("forest") || a.contains("wood");
            case "meadow" -> a.contains("meadow") || a.contains("flower") || a.contains("plains") || a.contains("cherry");
            case "cherry" -> a.contains("cherry") || a.contains("flower") || a.contains("meadow");
            case "cave" -> a.contains("cave") || a.contains("deep_dark") || a.contains("dripstone") || a.contains("lush");
            case "deep_dark" -> a.contains("deep_dark") || a.contains("cave") || a.contains("dripstone");
            case "ocean" -> a.contains("ocean") || a.contains("beach") || a.contains("sea");
            case "beach" -> a.contains("beach") || a.contains("shore") || a.contains("coast") || a.contains("ocean");
            case "river" -> a.contains("river") || a.contains("lake") || a.contains("swamp");
            case "badlands" -> a.contains("badlands") || a.contains("mesa") || a.contains("savanna") || a.contains("desert");
            case "nether" -> a.contains("nether") || a.contains("basalt") || a.contains("crimson") || a.contains("warped") || a.contains("soul");
            case "end" -> a.contains("end");
            default -> false;
        };
    }

    public static boolean matchesType(String expected, Set<String> types) {
        if (expected == null || expected.isBlank() || "any".equalsIgnoreCase(expected)) return true;
        return types != null && types.contains(expected.toLowerCase(Locale.ROOT));
    }

    public static boolean matchesCondition(String filter, String weather, String timeOfDay) {
        if (filter == null || filter.isBlank() || "any".equalsIgnoreCase(filter)) return true;
        return switch (filter.toLowerCase(Locale.ROOT)) {
            case "rain" -> "rain".equals(weather) || "thunder".equals(weather);
            case "thunder" -> "thunder".equals(weather) || "rain".equals(weather);
            case "clear" -> "clear".equals(weather);
            case "night" -> "night".equals(timeOfDay);
            case "day" -> "day".equals(timeOfDay);
            case "dawn" -> "dawn".equals(timeOfDay) || "day".equals(timeOfDay);
            case "dusk" -> "dusk".equals(timeOfDay) || "night".equals(timeOfDay);
            default -> true;
        };
    }

    /** Single-claim atomic reward preparation. Prevents double-claims and grants Master of the Atlas ONLY at 160/160. */
    public ClaimResult claim(ChronicleState state, String chronicleId) {
        if (state == null || chronicleId == null) return new ClaimResult(false, "invalid", 0, List.of(), false);
        state.normalize();
        Entry entry = catalog.entry(chronicleId);
        if (entry == null) return new ClaimResult(false, "unknown", 0, List.of(), false);
        if (state.claimed.contains(chronicleId)) return new ClaimResult(false, "already_claimed", 0, List.of(), false);
        if (!state.completedAt.containsKey(chronicleId)) return new ClaimResult(false, "not_completed", 0, List.of(), false);

        state.claimed.add(chronicleId);
        ChronicleCatalog.Reward r = entry.reward();
        if (r != null) {
            if (r.badgeId() != null && !r.badgeId().isBlank()) state.badges.add(r.badgeId());
            if (r.trophyId() != null && !r.trophyId().isBlank()) state.trophies.add(r.trophyId());
            if (r.titleId() != null && !r.titleId().isBlank()) {
                state.titles.add(r.titleId());
                if (state.selectedTitle.isBlank()) state.selectedTitle = r.titleId();
            }
        }
        boolean unlockedMaster = false;
        if (isAtlasMasterEligible(state) && state.titles.add(MASTER_TITLE_ID)) {
            state.trophies.add("trophy_atlas_master");
            state.selectedTitle = MASTER_TITLE_ID;
            unlockedMaster = true;
        }
        return new ClaimResult(true, "ok", r == null ? 0 : Math.max(0, r.cobbleDollars()),
            r == null ? List.of() : r.safeItems(), unlockedMaster);
    }

    /** "Maestro del Atlas" is strictly reserved for completing and claiming all 160 chronicles (including all 10 finales). */
    public boolean isAtlasMasterEligible(ChronicleState state) {
        if (state == null) return false;
        state.normalize();
        if (state.claimed.size() < catalog.size()) return false;
        for (Entry e : catalog.entries()) {
            if (!state.claimed.contains(e.id())) return false;
        }
        return true;
    }

    public RegionStats statsForRegion(ChronicleState state, String regionId) {
        state.normalize();
        int comp = 0, clm = 0, secFound = 0, secTot = 0;
        List<Entry> list = catalog.entriesForRegion(regionId);
        for (Entry e : list) {
            if (state.completedAt.containsKey(e.id())) comp++;
            if (state.claimed.contains(e.id())) clm++;
            if (e.isSecret()) {
                secTot++;
                if (state.completedAt.containsKey(e.id())) secFound++;
            }
        }
        return new RegionStats(comp, clm, list.size(), secFound, secTot);
    }

    public CompactSnapshot compactSnapshot(ChronicleState state) {
        state.normalize();
        int n = catalog.size();
        byte[] compBytes = new byte[(n + 7) / 8];
        byte[] claimBytes = new byte[(n + 7) / 8];
        byte[] unlkBytes = new byte[(n + 7) / 8];
        Map<String, Integer> activeIdx = new LinkedHashMap<>();
        Map<String, Integer> activeProg = new LinkedHashMap<>();

        for (int i = 0; i < n; i++) {
            Entry e = catalog.entries().get(i);
            boolean comp = state.completedAt.containsKey(e.id());
            boolean clm = state.claimed.contains(e.id());
            boolean unlk = isUnlocked(state, e);
            if (comp) compBytes[i >> 3] |= (1 << (i & 7));
            if (clm) claimBytes[i >> 3] |= (1 << (i & 7));
            if (unlk) unlkBytes[i >> 3] |= (1 << (i & 7));
            if (unlk && !comp) {
                int sIdx = state.stageIndex.getOrDefault(e.id(), 0);
                int sProg = state.stageProgress.getOrDefault(e.id(), 0);
                if (sIdx > 0) activeIdx.put(e.id(), sIdx);
                if (sProg > 0) activeProg.put(e.id(), sProg);
            }
        }
        // Keep last 40 completion timestamps for history display without bloating packets
        Map<String, Long> history = new LinkedHashMap<>();
        state.completedAt.entrySet().stream()
            .sorted(Map.Entry.<String, Long>comparingByValue().reversed())
            .limit(40)
            .forEach(en -> history.put(en.getKey(), en.getValue()));

        Base64.Encoder b64 = Base64.getEncoder();
        return new CompactSnapshot(
            b64.encodeToString(compBytes),
            b64.encodeToString(claimBytes),
            b64.encodeToString(unlkBytes),
            activeIdx,
            activeProg,
            history,
            List.copyOf(state.badges),
            List.copyOf(state.trophies),
            List.copyOf(state.titles),
            state.selectedTitle
        );
    }

    public static boolean bitSet(byte[] bytes, int index) {
        if (bytes == null || index < 0 || (index >> 3) >= bytes.length) return false;
        return (bytes[index >> 3] & (1 << (index & 7))) != 0;
    }
}
