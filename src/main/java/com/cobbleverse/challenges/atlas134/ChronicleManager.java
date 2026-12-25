package com.cobbleverse.challenges.atlas134;

import com.cobbleverse.challenges.atlas134.ChronicleCatalog.Entry;
import com.cobbleverse.challenges.atlas134.ChronicleCatalog.Stage;
import com.cobbleverse.challenges.atlas134.ChronicleFinaleEngine.ActionResult;
import com.cobbleverse.challenges.atlas134.ChronicleFinaleEngine.TrialState;

import java.util.*;

/**
 * Pure server-side progression, secret visibility, 1.4.1 regional-finale trial state,
 * legacy save migration, history timestamps, badges/trophies/titles/distinctions,
 * and compact sync engine for Daily Quest 1.4.1 Regional Chronicles.
 * Zero dependency on rotating quests, campaign quests, base 294 Codex counters, or 1.4.0 Echoes.
 */
public final class ChronicleManager {
    public static final String MASTER_TITLE_ID = "title_atlas_master";
    public static final double SURVEY_BLOCKS_REQUIRED = 48.0;
    public static final int CURRENT_SCHEMA_VERSION = 2; // 0/1 = 1.3.4..1.4.0, 2 = 1.4.1 Regional Chronicles

    public enum Status {
        LOCKED,
        ACTIVE,
        READY,
        CLAIMED
    }

    /** Read-only party member snapshot passed from server CobblemonBridge (never mutates Pokémon). */
    public record PartyMember(String uuid, String speciesId, String displayName, Set<String> types, int level) {}

    /** One-time legacy compatibility descriptor for an in-progress pre-1.4.1 stage. */
    public static final class LegacyGrace {
        public String kind = "";
        public String target = "";
        public int count = 1;
        public String filter = "";
        public String fallback = "";
    }

    /** Serializable per-player state embedded atomically inside player progress. */
    public static final class ChronicleState {
        public int schemaVersion = 0;
        public Map<String, Integer> stageIndex = new LinkedHashMap<>();
        public Map<String, Integer> stageProgress = new LinkedHashMap<>();
        public Map<String, Set<String>> stageDistinct = new LinkedHashMap<>();
        public Map<String, Long> completedAt = new LinkedHashMap<>();
        public Set<String> claimed = new LinkedHashSet<>();
        public Set<String> badges = new LinkedHashSet<>();
        public Set<String> trophies = new LinkedHashSet<>();
        public Set<String> titles = new LinkedHashSet<>();
        public String selectedTitle = "";

        // 1.4.1 / 1.4.2 additive fields (100% backwards-compatible with pre-1.4.1 saves)
        public Set<String> distinctions = new LinkedHashSet<>();
        public Set<String> legacyOpenedRegions = new LinkedHashSet<>();
        public Map<String, LegacyGrace> legacyGraceStages = new LinkedHashMap<>();
        public Map<String, TrialState> finaleTrials = new LinkedHashMap<>();
        public String pinnedChronicleId = "";
        public Map<String, Integer> stageAltProgress = new LinkedHashMap<>();
        public Map<String, Set<String>> stageAltDistinct = new LinkedHashMap<>();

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
            if (distinctions == null) distinctions = new LinkedHashSet<>();
            if (legacyOpenedRegions == null) legacyOpenedRegions = new LinkedHashSet<>();
            if (legacyGraceStages == null) legacyGraceStages = new LinkedHashMap<>();
            if (finaleTrials == null) finaleTrials = new LinkedHashMap<>();
            if (pinnedChronicleId == null) pinnedChronicleId = "";
            if (stageAltProgress == null) stageAltProgress = new LinkedHashMap<>();
            if (stageAltDistinct == null) stageAltDistinct = new LinkedHashMap<>();
        }
    }

    /** Server-verified event facts dispatched from Fabric/Cobblemon hooks. */
    public record Event(
        String kind,                    // survey, scan, capture, victory, super_effective, player_faint, defeat, evolve, hatch, fossil
        String speciesId,               // e.g. "cobblemon:articuno"
        Set<String> types,              // lowercase elemental types e.g. {"ice", "flying"}
        String biomeCategory,           // e.g. "snowy", "mountain", "forest", ...
        String weather,                 // "clear", "rain", "thunder"
        String timeOfDay,               // "dawn", "day", "dusk", "night"
        double movedBlocks,             // verified grounded/swimming distance in same dimension
        Set<String> verifiedStructures, // structures present & reachable on this server
        Set<String> pokedexSpecies,     // known distinct species for player
        long timestampMs,
        // 1.4.1 rich solo-verifiable battle & world facts
        long worldDay,
        int opponentLevel,
        int playerActiveLevel,
        String actorUuid,               // player Pokémon UUID performing hit/faint
        String finisherUuid,            // player Pokémon UUID dealing finishing blow
        String finishingMoveType,       // elemental type of finishing move
        boolean superEffectiveHit,
        boolean switchedInBattle,
        boolean anyPlayerFainted,
        Set<String> participatedUuids,
        Set<String> faintedPlayerUuids,
        List<PartyMember> party,
        String battleId,
        boolean battleWon
    ) {
        // Legacy 1.3.4 compact constructor preserved for backwards compatibility
        public Event(String kind, String speciesId, Set<String> types, String biomeCategory,
                     String weather, String timeOfDay, double movedBlocks,
                     Set<String> verifiedStructures, Set<String> pokedexSpecies, long timestampMs) {
            this(kind, speciesId, types, biomeCategory, weather, timeOfDay, movedBlocks,
                verifiedStructures, pokedexSpecies, timestampMs,
                0L, 0, 0, "", "", "", false, false, false, Set.of(), Set.of(), List.of(), "", true);
        }

        // Legacy 1.4.1 constructor preserved for backwards compatibility
        public Event(String kind, String speciesId, Set<String> types, String biomeCategory,
                     String weather, String timeOfDay, double movedBlocks,
                     Set<String> verifiedStructures, Set<String> pokedexSpecies, long timestampMs,
                     long worldDay, int opponentLevel, int playerActiveLevel,
                     String actorUuid, String finisherUuid, String finishingMoveType,
                     boolean superEffectiveHit, boolean switchedInBattle, boolean anyPlayerFainted,
                     Set<String> participatedUuids, Set<String> faintedPlayerUuids, List<PartyMember> party) {
            this(kind, speciesId, types, biomeCategory, weather, timeOfDay, movedBlocks,
                verifiedStructures, pokedexSpecies, timestampMs, worldDay, opponentLevel, playerActiveLevel,
                actorUuid, finisherUuid, finishingMoveType, superEffectiveHit, switchedInBattle,
                anyPlayerFainted, participatedUuids, faintedPlayerUuids, party, "", true);
        }

        public static Event ofSurvey(String biomeCategory, String weather, String timeOfDay,
                                     double movedBlocks, Set<String> verifiedStructures, long ts) {
            return new Event("survey", "", Set.of(), norm(biomeCategory), norm(weather), norm(timeOfDay),
                movedBlocks, verifiedStructures == null ? Set.of() : verifiedStructures, Set.of(), ts);
        }

        public static Event ofSurvey(String biomeCategory, String weather, String timeOfDay,
                                     double movedBlocks, Set<String> verifiedStructures, long worldDay,
                                     List<PartyMember> party, long ts) {
            return new Event("survey", "", Set.of(), norm(biomeCategory), norm(weather), norm(timeOfDay),
                movedBlocks, verifiedStructures == null ? Set.of() : verifiedStructures, Set.of(), ts,
                worldDay, 0, 0, "", "", "", false, false, false, Set.of(), Set.of(),
                party == null ? List.of() : party);
        }

        public static Event ofScan(String speciesId, Set<String> types, String biomeCategory,
                                   String weather, String timeOfDay, long worldDay,
                                   List<PartyMember> party, long ts) {
            return new Event("scan", norm(speciesId), normSet(types), norm(biomeCategory), norm(weather), norm(timeOfDay),
                0.0, Set.of(), Set.of(), ts, worldDay, 0, 0, "", "", "", false, false, false,
                Set.of(), Set.of(), party == null ? List.of() : party);
        }

        public static Event ofCapture(String speciesId, Set<String> types, String weather, String timeOfDay,
                                      Set<String> pokedex, long ts) {
            return new Event("capture", norm(speciesId), normSet(types), "", norm(weather), norm(timeOfDay),
                0.0, Set.of(), pokedex == null ? Set.of() : pokedex, ts);
        }

        public static Event ofRichCapture(String speciesId, Set<String> types, String biomeCategory,
                                          String weather, String timeOfDay, long worldDay,
                                          List<PartyMember> party, long ts) {
            return new Event("capture", norm(speciesId), normSet(types), norm(biomeCategory), norm(weather), norm(timeOfDay),
                0.0, Set.of(), Set.of(), ts, worldDay, 0, 0, "", "", "", false, false, false,
                Set.of(), Set.of(), party == null ? List.of() : party);
        }

        public static Event ofVictory(String speciesId, Set<String> types, String weather, String timeOfDay, long ts) {
            return new Event("victory", norm(speciesId), normSet(types), "", norm(weather), norm(timeOfDay),
                0.0, Set.of(), Set.of(), ts);
        }

        public static Event ofRichBattleVictory(String speciesId, Set<String> types, String biomeCategory,
                                                String weather, String timeOfDay, long worldDay,
                                                int opponentLevel, int playerActiveLevel,
                                                String finisherUuid, String finishingMoveType,
                                                boolean superEffectiveHit, boolean switchedInBattle,
                                                boolean anyPlayerFainted, Set<String> participatedUuids,
                                                Set<String> faintedPlayerUuids, List<PartyMember> party, long ts) {
            return ofRichBattleVictory(speciesId, types, biomeCategory, weather, timeOfDay, worldDay,
                opponentLevel, playerActiveLevel, finisherUuid, finishingMoveType, superEffectiveHit,
                switchedInBattle, anyPlayerFainted, participatedUuids, faintedPlayerUuids, party, "", true, ts);
        }

        public static Event ofRichBattleVictory(String speciesId, Set<String> types, String biomeCategory,
                                                String weather, String timeOfDay, long worldDay,
                                                int opponentLevel, int playerActiveLevel,
                                                String finisherUuid, String finishingMoveType,
                                                boolean superEffectiveHit, boolean switchedInBattle,
                                                boolean anyPlayerFainted, Set<String> participatedUuids,
                                                Set<String> faintedPlayerUuids, List<PartyMember> party,
                                                String battleId, boolean battleWon, long ts) {
            return new Event("victory", norm(speciesId), normSet(types), norm(biomeCategory), norm(weather), norm(timeOfDay),
                0.0, Set.of(), Set.of(), ts, worldDay, opponentLevel, playerActiveLevel,
                finisherUuid == null ? "" : finisherUuid,
                finisherUuid == null ? "" : finisherUuid,
                norm(finishingMoveType), superEffectiveHit, switchedInBattle, anyPlayerFainted,
                participatedUuids == null ? Set.of() : participatedUuids,
                faintedPlayerUuids == null ? Set.of() : faintedPlayerUuids,
                party == null ? List.of() : party,
                battleId == null ? "" : battleId,
                battleWon);
        }

        public static Event ofSuperEffective(String speciesId, Set<String> defenderTypes, String moveType,
                                             String actorUuid, String biomeCategory, String weather,
                                             String timeOfDay, long worldDay, List<PartyMember> party, long ts) {
            return new Event("super_effective", norm(speciesId), normSet(defenderTypes), norm(biomeCategory),
                norm(weather), norm(timeOfDay), 0.0, Set.of(), Set.of(), ts, worldDay, 0, 0,
                actorUuid == null ? "" : actorUuid, "", norm(moveType), true, false, false,
                actorUuid == null || actorUuid.isBlank() ? Set.of() : Set.of(actorUuid),
                Set.of(), party == null ? List.of() : party);
        }

        public static Event ofPlayerFaint(String faintedUuid, long worldDay, long ts) {
            return new Event("player_faint", "", Set.of(), "", "clear", "day", 0.0, Set.of(), Set.of(), ts,
                worldDay, 0, 0, faintedUuid == null ? "" : faintedUuid, "", "", false, false, true,
                Set.of(), faintedUuid == null || faintedUuid.isBlank() ? Set.of() : Set.of(faintedUuid), List.of());
        }

        public static Event ofBattleDefeat(long worldDay, long ts) {
            return new Event("defeat", "", Set.of(), "", "clear", "day", 0.0, Set.of(), Set.of(), ts,
                worldDay, 0, 0, "", "", "", false, false, true, Set.of(), Set.of(), List.of());
        }

        public static Event ofEvolve(String speciesId, Set<String> types, long ts) {
            return new Event("evolve", norm(speciesId), normSet(types), "", "clear", "day", 0.0, Set.of(), Set.of(), ts);
        }

        public static Event ofRichEvolve(String speciesId, Set<String> types, List<PartyMember> party, long ts) {
            return new Event("evolve", norm(speciesId), normSet(types), "", "clear", "day", 0.0, Set.of(), Set.of(), ts,
                0L, 0, 0, "", "", "", false, false, false, Set.of(), Set.of(), party == null ? List.of() : party);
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

    /** Lightweight active finale summary sent to client (only for incomplete or optional-retry finales). */
    public record TrialView(
        int lockedCount,
        Map<String, String> slotRecords,
        Map<String, List<String>> recordedTypes,
        Map<String, String> selections,
        boolean optionalFailed,
        boolean usedExtraHint,
        boolean optionalRetryMode,
        String feedbackCode,
        String deductionTargetHint
    ) {}

    /** Compact network snapshot (< 4 KB even at 160/160) sent to client alongside AtlasSync. */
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
        String selectedTitle,
        List<String> distinctions,
        String pinnedChronicleId,
        Map<String, TrialView> activeTrials
    ) {}

    public record RegionStats(int completed, int claimed, int total, int mainCompleted, int mainTotal,
                              int secretsFound, int secretsTotal) {}

    public record ClaimResult(boolean ok, String reason, int cobbleDollars, List<ChronicleCatalog.RewardItem> items,
                              boolean unlockedMasterTitle) {}

    private final ChronicleCatalog catalog;

    public ChronicleManager(ChronicleCatalog catalog) {
        this.catalog = Objects.requireNonNull(catalog, "catalog");
    }

    public ChronicleCatalog catalog() {
        return catalog;
    }

    /**
     * Safely migrates a pre-1.4.1 ChronicleState without locking prior regions, revoking rewards,
     * or wiping partial progress on in-progress stages.
     */
    public boolean migrateIfNeeded(ChronicleState state) {
        if (state == null) return false;
        state.normalize();
        if (state.schemaVersion >= CURRENT_SCHEMA_VERSION) return false;

        boolean hadPriorData = !state.completedAt.isEmpty() || !state.claimed.isEmpty()
            || !state.stageIndex.isEmpty() || !state.stageProgress.isEmpty();

        if (hadPriorData) {
            // Preserve every region where the player already had completed, claimed, or active progress!
            Set<String> touchedIds = new LinkedHashSet<>();
            touchedIds.addAll(state.completedAt.keySet());
            touchedIds.addAll(state.claimed);
            touchedIds.addAll(state.stageIndex.keySet());
            touchedIds.addAll(state.stageProgress.keySet());
            for (String id : touchedIds) {
                Entry e = catalog.entry(id);
                if (e != null) state.legacyOpenedRegions.add(e.region());
            }

            // Preserve one-time completion grace for any currently in-progress incomplete chronicle
            for (Entry e : catalog.entries()) {
                if (state.completedAt.containsKey(e.id())) continue;
                int sIdx = state.stageIndex.getOrDefault(e.id(), 0);
                int sProg = state.stageProgress.getOrDefault(e.id(), 0);
                if (sIdx > 0 || sProg > 0) {
                    int clamped = Math.min(sIdx, Math.max(0, e.safeStages().size() - 1));
                    state.stageIndex.put(e.id(), clamped);
                    LegacyGrace grace = new LegacyGrace();
                    grace.kind = "legacy_any_progress";
                    grace.target = "any";
                    grace.count = Math.max(1, Math.min(sProg + 1, e.safeStages().get(clamped).safeCount()));
                    grace.fallback = "any";
                    state.legacyGraceStages.putIfAbsent(e.id(), grace);
                }
            }
        }
        state.schemaVersion = CURRENT_SCHEMA_VERSION;
        return true;
    }

    public boolean isUnlocked(ChronicleState state, Entry entry) {
        if (state == null || entry == null) return false;
        state.normalize();
        // Never retroactively lock an already completed, claimed, or actively in-progress chronicle.
        if (state.completedAt.containsKey(entry.id()) || state.claimed.contains(entry.id())
                || state.legacyGraceStages.containsKey(entry.id())) {
            return true;
        }
        // If this is the first main step of a region already opened in a pre-1.4.1 save, keep it open!
        Entry firstInReg = catalog.firstMainEntry(entry.region());
        if (firstInReg != null && firstInReg.id().equals(entry.id())
                && state.legacyOpenedRegions.contains(entry.region())) {
            return true;
        }
        for (String req : entry.safeRequires()) {
            // Note: checks completedAt (NOT claimed!) so finishing a finale opens the next region immediately!
            if (!state.completedAt.containsKey(req)) return false;
        }
        return true;
    }

    /** Returns the first incomplete prerequisite ID blocking this entry, or empty string if unlocked. */
    public String blockingRequirement(ChronicleState state, Entry entry) {
        if (state == null || entry == null || isUnlocked(state, entry)) return "";
        for (String req : entry.safeRequires()) {
            if (!state.completedAt.containsKey(req)) return req;
        }
        return "";
    }

    /** Returns the next incomplete, unlocked main-path step (for clear player resume & HUD guidance). */
    public Entry nextMainStep(ChronicleState state) {
        if (state == null) return catalog.mainPathEntries().isEmpty() ? null : catalog.mainPathEntries().getFirst();
        state.normalize();
        for (Entry e : catalog.mainPathEntries()) {
            if (!state.completedAt.containsKey(e.id()) && isUnlocked(state, e)) return e;
        }
        for (Entry e : catalog.mainPathEntries()) {
            if (!state.completedAt.containsKey(e.id())) return e;
        }
        return null;
    }

    /** Secrets remain strictly hidden until unlocked or completed (including search and tooltips). */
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
        if (state.completedAt.containsKey(entry.id())) {
            TrialState ts = state.finaleTrials.get(entry.id());
            if (ts != null && ts.optionalRetryMode) {
                return Math.min(state.stageIndex.getOrDefault(entry.id(), 2), Math.max(0, entry.safeStages().size() - 1));
            }
            return entry.safeStages().size();
        }
        return Math.min(state.stageIndex.getOrDefault(entry.id(), 0), entry.safeStages().size());
    }

    public int currentStageProgress(ChronicleState state, Entry entry) {
        state.normalize();
        int idx = currentStageIndex(state, entry);
        if (idx >= entry.safeStages().size()) return 0;
        return state.stageProgress.getOrDefault(entry.id(), 0);
    }

    /** Handle explicit player UI actions (finale team lock, Sinnoh move validation, Kalos dual picker, Paldea deduction, optional retry, pinning). */
    public ActionResult handleAction(ChronicleState state, String chronicleId, String action, String arg,
                                     List<PartyMember> party) {
        if (state == null || action == null) return new ActionResult(false, false, "invalid");
        state.normalize();
        if ("pin".equals(action)) {
            if (chronicleId == null || chronicleId.isBlank() || chronicleId.equals(state.pinnedChronicleId)) {
                state.pinnedChronicleId = "";
            } else {
                Entry e = catalog.entry(chronicleId);
                if (e == null || !isVisible(state, e)) return new ActionResult(false, false, "hidden");
                state.pinnedChronicleId = chronicleId;
            }
            return new ActionResult(true, true, "pinned");
        }
        Entry entry = catalog.entry(chronicleId);
        if (entry == null) return new ActionResult(false, false, "unknown");
        if (!isUnlocked(state, entry)) return new ActionResult(false, false, "locked");
        if (entry.isFinale()) {
            return ChronicleFinaleEngine.handleAction(state, entry, action, arg, party);
        }
        return new ActionResult(false, false, "unsupported");
    }

    public record EventOutcome(boolean changed, List<String> newlyCompleted) {}

    /**
     * Evaluate a verified server event across all currently unlocked, incomplete Chronicles
     * (plus any completed Finale currently in optional-only retry mode).
     * Returns list of chronicle IDs newly completed by this event.
     */
    public List<String> applyEvent(ChronicleState state, Event event) {
        return applyEventDetailed(state, event).newlyCompleted();
    }

    /**
     * Same evaluation as {@link #applyEvent}, additionally reporting whether ANY partial stage progress,
     * alternative-route progress, stage transition, Finale observation, or Finale reset mutated state.
     * Callers MUST use {@code changed()} (not {@code !newlyCompleted().isEmpty()}) to mark state dirty and sync clients!
     */
    public EventOutcome applyEventDetailed(ChronicleState state, Event event) {
        if (state == null || event == null) return new EventOutcome(false, List.of());
        state.normalize();
        List<String> newlyCompleted = new ArrayList<>();
        boolean anyChanged = false;
        // Snapshot eligible entries before updating so one event never cascades into a newly unlocked child.
        List<Entry> eligible = new ArrayList<>();
        for (Entry e : catalog.entries()) {
            boolean incomplete = !state.completedAt.containsKey(e.id());
            boolean optionalRetry = !incomplete && e.isFinale()
                && state.finaleTrials.containsKey(e.id())
                && state.finaleTrials.get(e.id()).optionalRetryMode;
            if ((incomplete && isUnlocked(state, e)) || optionalRetry) {
                eligible.add(e);
            }
        }
        for (Entry e : eligible) {
            if (e.isFinale() && e.finale() != null) {
                long before = finaleStateDigest(state, e.id());
                boolean done = ChronicleFinaleEngine.evaluateEvent(state, e, event);
                if (done) newlyCompleted.add(e.id());
                if (done || finaleStateDigest(state, e.id()) != before) anyChanged = true;
            } else {
                long before = regularStateDigest(state, e.id());
                boolean done = advanceEntry(state, e, event);
                if (done) newlyCompleted.add(e.id());
                if (done || regularStateDigest(state, e.id()) != before) anyChanged = true;
            }
        }
        return new EventOutcome(anyChanged, newlyCompleted);
    }

    private static long regularStateDigest(ChronicleState st, String id) {
        long h = 17L;
        h = 31L * h + st.stageIndex.getOrDefault(id, -1);
        h = 31L * h + st.stageProgress.getOrDefault(id, -1);
        h = 31L * h + st.stageAltProgress.getOrDefault(id, -1);
        var d1 = st.stageDistinct.get(id);
        h = 31L * h + (d1 == null ? 0 : d1.size());
        var d2 = st.stageAltDistinct.get(id);
        h = 31L * h + (d2 == null ? 0 : d2.size());
        h = 31L * h + (st.completedAt.containsKey(id) ? 1 : 0);
        return h;
    }

    private static long finaleStateDigest(ChronicleState st, String id) {
        long h = regularStateDigest(st, id);
        h = 31L * h + st.distinctions.size();
        TrialState ts = st.finaleTrials.get(id);
        if (ts != null) {
            h = 31L * h + ts.stageHits.size();
            h = 31L * h + ts.sequence.size();
            h = 31L * h + ts.slotRecords.size();
            h = 31L * h + ts.recordedSpeciesTypes.size();
            h = 31L * h + ts.optionalMarks.size();
            h = 31L * h + (ts.optionalFailed ? 1 : 0);
            h = 31L * h + (ts.optionalRetryMode ? 1 : 0);
            h = 31L * h + (ts.lastFeedbackCode == null ? 0 : ts.lastFeedbackCode.hashCode());
        }
        return h;
    }

    private boolean advanceEntry(ChronicleState state, Entry entry, Event event) {
        List<Stage> stages = entry.safeStages();
        int idx = state.stageIndex.getOrDefault(entry.id(), 0);
        if (idx >= stages.size()) return false;
        Stage stage = stages.get(idx);

        boolean progressed = evaluateStage(state.stageProgress, state.stageDistinct, entry.id(), stage, event);
        boolean altCompleted = false;
        if (stage.hasAlternative()) {
            Stage alt = stage.asAlternativeStage();
            if (evaluateStage(state.stageAltProgress, state.stageAltDistinct, entry.id(), alt, event)) {
                progressed = true;
                if (state.stageAltProgress.getOrDefault(entry.id(), 0) >= alt.safeCount()) {
                    altCompleted = true;
                }
            }
        }
        // One-time legacy grace for in-progress pre-1.4.1 stages (allows verifiable field progress to finish that single stage!)
        LegacyGrace grace = state.legacyGraceStages.get(entry.id());
        if (!progressed && grace != null) {
            if (evaluateLegacyGrace(state, entry.id(), grace, event)) {
                progressed = true;
            }
        }
        if (!progressed) return false;

        int required = grace != null ? Math.min(stage.safeCount(), grace.count) : stage.safeCount();
        int progress = state.stageProgress.getOrDefault(entry.id(), 0);
        if (progress >= required || altCompleted) {
            state.legacyGraceStages.remove(entry.id());
            idx++;
            state.stageIndex.put(entry.id(), idx);
            state.stageProgress.remove(entry.id());
            state.stageDistinct.remove(entry.id());
            state.stageAltProgress.remove(entry.id());
            state.stageAltDistinct.remove(entry.id());
            if (idx >= stages.size()) {
                long ts = event.timestampMs() > 0 ? event.timestampMs() : System.currentTimeMillis();
                state.completedAt.put(entry.id(), ts);
                state.stageIndex.remove(entry.id());
                return true;
            }
        }
        return false;
    }

    private boolean evaluateLegacyGrace(ChronicleState state, String cid, LegacyGrace grace, Event ev) {
        if ("survey".equals(ev.kind()) && ev.movedBlocks() >= SURVEY_BLOCKS_REQUIRED) {
            increment(state, cid, 1);
            return true;
        }
        if ("capture".equals(ev.kind()) || "victory".equals(ev.kind()) || "scan".equals(ev.kind())
                || "evolve".equals(ev.kind()) || "hatch".equals(ev.kind()) || "fossil".equals(ev.kind())) {
            increment(state, cid, 1);
            return true;
        }
        return false;
    }

    private boolean evaluateStage(Map<String, Integer> progMap, Map<String, Set<String>> distinctMap,
                                  String cid, Stage stage, Event ev) {
        String kind = stage.kind() == null ? "" : stage.kind();
        return switch (kind) {
            case "biome_survey" -> {
                if (!"survey".equals(ev.kind()) || ev.movedBlocks() < SURVEY_BLOCKS_REQUIRED) yield false;
                if (!matchesBiome(stage.target(), ev.biomeCategory())) yield false;
                if (!matchesCondition(stage.safeFilter(), ev.weather(), ev.timeOfDay())) yield false;
                increment(progMap, cid, 1);
                yield true;
            }
            case "structure_or_field" -> {
                if (!"survey".equals(ev.kind())) yield false;
                if (ev.verifiedStructures().contains("visited:" + stage.target())) {
                    increment(progMap, cid, 1);
                    yield true;
                }
                String fallbackBiome = stage.safeFallback().isBlank() ? "any" : stage.safeFallback();
                if (ev.movedBlocks() >= SURVEY_BLOCKS_REQUIRED && matchesBiome(fallbackBiome, ev.biomeCategory())) {
                    increment(progMap, cid, 1);
                    yield true;
                }
                yield false;
            }
            case "species_type" -> {
                if (!"capture".equals(ev.kind()) && !"victory".equals(ev.kind()) && !"scan".equals(ev.kind())) yield false;
                if (ev.speciesId().isBlank() || !matchesType(stage.target(), ev.types())) yield false;
                if (!matchesFilterCombo(stage.safeFilter(), ev.biomeCategory(), ev.weather(), ev.timeOfDay())) yield false;
                yield recordDistinct(progMap, distinctMap, cid, ev.speciesId());
            }
            case "scan_habitat" -> {
                if (!"scan".equals(ev.kind()) && !"capture".equals(ev.kind())) yield false;
                if (ev.speciesId().isBlank() || !matchesType(stage.target(), ev.types())) yield false;
                if (!matchesFilterCombo(stage.safeFilter(), ev.biomeCategory(), ev.weather(), ev.timeOfDay())) yield false;
                yield recordDistinct(progMap, distinctMap, cid, ev.speciesId());
            }
            case "dual_type_survey" -> {
                if (!"scan".equals(ev.kind()) && !"capture".equals(ev.kind()) && !"victory".equals(ev.kind())) yield false;
                if (ev.speciesId().isBlank() || ev.types().size() < 2) yield false;
                if (!matchesType(stage.target(), ev.types())) yield false;
                if (!matchesFilterCombo(stage.safeFilter(), ev.biomeCategory(), ev.weather(), ev.timeOfDay())) yield false;
                yield recordDistinct(progMap, distinctMap, cid, ev.speciesId());
            }
            case "super_effective_hit" -> {
                boolean se = ev.superEffectiveHit() || "super_effective".equals(ev.kind());
                if (!se || ev.speciesId().isBlank()) yield false;
                if (!"any".equalsIgnoreCase(stage.target()) && !stage.target().isBlank()) {
                    boolean matchesMove = stage.target().equalsIgnoreCase(ev.finishingMoveType());
                    boolean matchesDef = matchesType(stage.target(), ev.types());
                    if (!matchesMove && !matchesDef) yield false;
                }
                if (!matchesFilterCombo(stage.safeFilter(), ev.biomeCategory(), ev.weather(), ev.timeOfDay())) yield false;
                yield recordDistinct(progMap, distinctMap, cid, ev.speciesId());
            }
            case "level_matched_duel" -> {
                if (!"victory".equals(ev.kind()) || ev.speciesId().isBlank()) yield false;
                if (ev.opponentLevel() < ev.playerActiveLevel()) yield false;
                if (!matchesType(stage.target(), ev.types())) yield false;
                String f = stage.safeFilter().toLowerCase(Locale.ROOT);
                if (f.contains("no_faint") && ev.anyPlayerFainted()) yield false;
                if (f.contains("no_switch") && ev.switchedInBattle()) yield false;
                yield recordDistinct(progMap, distinctMap, cid, ev.speciesId());
            }
            case "party_synergy_victory" -> {
                if (!"victory".equals(ev.kind()) || ev.speciesId().isBlank()) yield false;
                String[] reqTypes = stage.target().split("\\+");
                if (!partyHasAllTypes(ev.party(), reqTypes)) yield false;
                if (!matchesFilterCombo(stage.safeFilter(), ev.biomeCategory(), ev.weather(), ev.timeOfDay())) yield false;
                yield recordDistinct(progMap, distinctMap, cid, ev.speciesId());
            }
            case "habitat_contrast" -> {
                if (!"scan".equals(ev.kind()) && !"capture".equals(ev.kind()) && !"victory".equals(ev.kind())) yield false;
                if (ev.speciesId().isBlank()) yield false;
                String[] biomes = stage.target().split("\\|");
                if (biomes.length != 2) yield false;
                boolean inA = matchesBiome(biomes[0], ev.biomeCategory());
                boolean inB = matchesBiome(biomes[1], ev.biomeCategory());
                if (!inA && !inB) yield false;
                if (!matchesType(stage.safeFilter(), ev.types())) yield false;
                Set<String> set = distinctMap.computeIfAbsent(cid, k -> new LinkedHashSet<>());
                String bucket = pickBalancedBucket(set, inA, inB, ev.speciesId());
                if (bucket == null || !set.add(bucket)) yield false;
                progMap.put(cid, pairedMinCount(set));
                yield true;
            }
            case "weather_time_study" -> {
                if (!"scan".equals(ev.kind()) && !"capture".equals(ev.kind()) && !"victory".equals(ev.kind())) yield false;
                if (ev.speciesId().isBlank()) yield false;
                String[] conds = stage.target().split("\\|");
                if (conds.length != 2) yield false;
                if (!matchesType(stage.safeFilter(), ev.types())) yield false;
                boolean inA = matchesCondition(conds[0], ev.weather(), ev.timeOfDay());
                boolean inB = matchesCondition(conds[1], ev.weather(), ev.timeOfDay());
                // 1.4.2 fix: cross-axis pairs (e.g. day|clear, night|clear) require BOTH conditions simultaneously!
                if (isWeatherToken(conds[0]) != isWeatherToken(conds[1])) {
                    if (!inA || !inB) yield false;
                    yield recordDistinct(progMap, distinctMap, cid, ev.speciesId());
                }
                // Same-axis contrast pairs (e.g. day|night, rain|clear, dawn|dusk, dawn|day): balanced buckets A & B!
                if (!inA && !inB) yield false;
                Set<String> set = distinctMap.computeIfAbsent(cid, k -> new LinkedHashSet<>());
                String bucket = pickBalancedBucket(set, inA, inB, ev.speciesId());
                if (bucket == null || !set.add(bucket)) yield false;
                progMap.put(cid, pairedMinCount(set));
                yield true;
            }
            case "distinct_move_finisher" -> {
                if (!"victory".equals(ev.kind()) || ev.finishingMoveType().isBlank()) yield false;
                if (!matchesType(stage.target(), ev.types())) yield false;
                yield recordDistinct(progMap, distinctMap, cid, ev.finishingMoveType());
            }
            case "pokedex_distinct" -> {
                if (!"capture".equals(ev.kind()) && !"victory".equals(ev.kind()) && !"evolve".equals(ev.kind())
                        && !"hatch".equals(ev.kind()) && !"scan".equals(ev.kind())) {
                    yield false;
                }
                boolean changed = false;
                if (!ev.speciesId().isBlank() && matchesType(stage.target(), ev.types())) {
                    changed = recordDistinct(progMap, distinctMap, cid, ev.speciesId());
                }
                if ("any".equalsIgnoreCase(stage.target()) && !ev.pokedexSpecies().isEmpty()) {
                    for (String sp : ev.pokedexSpecies()) {
                        changed |= recordDistinct(progMap, distinctMap, cid, sp);
                    }
                }
                yield changed;
            }
            case "battle_victory" -> {
                if (!"victory".equals(ev.kind())) yield false;
                if (!matchesType(stage.target(), ev.types())) yield false;
                if (!matchesFilterCombo(stage.safeFilter(), ev.biomeCategory(), ev.weather(), ev.timeOfDay())) yield false;
                increment(progMap, cid, 1);
                yield true;
            }
            case "capture_condition" -> {
                if (!"capture".equals(ev.kind())) yield false;
                if (!matchesType(stage.target(), ev.types())) yield false;
                if (!matchesFilterCombo(stage.safeFilter(), ev.biomeCategory(), ev.weather(), ev.timeOfDay())) yield false;
                increment(progMap, cid, 1);
                yield true;
            }
            case "evolve_species" -> {
                if (!"evolve".equals(ev.kind())) yield false;
                if (!matchesType(stage.target(), ev.types())) yield false;
                increment(progMap, cid, 1);
                yield true;
            }
            case "hatch_egg" -> {
                if (!"hatch".equals(ev.kind())) yield false;
                if (!matchesType(stage.target(), ev.types())) yield false;
                increment(progMap, cid, 1);
                yield true;
            }
            case "revive_fossil" -> {
                if (!"fossil".equals(ev.kind())) yield false;
                if (!"any".equalsIgnoreCase(stage.target()) && !stage.target().equalsIgnoreCase(ev.speciesId())) yield false;
                increment(progMap, cid, 1);
                yield true;
            }
            case "multi_era_compare" -> {
                if (!"capture".equals(ev.kind()) && !"victory".equals(ev.kind()) && !"scan".equals(ev.kind())) yield false;
                if (ev.speciesId().isBlank()) yield false;
                String[] parts = stage.target().split("\\|");
                if (parts.length != 2) yield false;
                boolean matchesA = matchesType(parts[0], ev.types());
                boolean matchesB = matchesType(parts[1], ev.types());
                if (!matchesA && !matchesB) yield false;
                Set<String> set = distinctMap.computeIfAbsent(cid, k -> new LinkedHashSet<>());
                String bucket = pickBalancedBucket(set, matchesA, matchesB, ev.speciesId());
                if (bucket == null || !set.add(bucket)) yield false;
                progMap.put(cid, pairedMinCount(set));
                yield true;
            }
            default -> false;
        };
    }

    private static boolean isWeatherToken(String tok) {
        if (tok == null) return false;
        String t = tok.trim().toLowerCase(Locale.ROOT);
        return "clear".equals(t) || "rain".equals(t) || "thunder".equals(t);
    }

    private static String pickBalancedBucket(Set<String> set, boolean inA, boolean inB, String speciesId) {
        if (inA && inB) {
            int aCount = 0, bCount = 0;
            for (String s : set) {
                if (s.startsWith("A:")) aCount++;
                else if (s.startsWith("B:")) bCount++;
            }
            if (aCount <= bCount && !set.contains("A:" + speciesId)) return "A:" + speciesId;
            if (!set.contains("B:" + speciesId)) return "B:" + speciesId;
            if (!set.contains("A:" + speciesId)) return "A:" + speciesId;
            return null;
        }
        return (inA ? "A:" : "B:") + speciesId;
    }

    private static int pairedMinCount(Set<String> set) {
        int aCount = 0, bCount = 0;
        for (String s : set) {
            if (s.startsWith("A:")) aCount++;
            else if (s.startsWith("B:")) bCount++;
        }
        return Math.min(aCount, bCount);
    }

    private static boolean partyHasAllTypes(List<PartyMember> party, String[] reqTypes) {
        if (party == null || party.isEmpty() || reqTypes == null || reqTypes.length == 0) return false;
        for (String t : reqTypes) {
            String wanted = t.trim().toLowerCase(Locale.ROOT);
            if (wanted.isBlank() || "any".equals(wanted)) continue;
            boolean found = false;
            for (PartyMember m : party) {
                if (m.types().contains(wanted)) { found = true; break; }
            }
            if (!found) return false;
        }
        return true;
    }

    /** Matches optional compound filter tokens separated by '|', e.g. "forest|night", "rain", "mountain|clear". */
    private static boolean matchesFilterCombo(String filter, String biome, String weather, String timeOfDay) {
        if (filter == null || filter.isBlank() || "any".equalsIgnoreCase(filter)) return true;
        for (String raw : filter.split("\\|")) {
            String tok = raw.trim().toLowerCase(Locale.ROOT);
            if (tok.isEmpty() || "any".equals(tok) || "no_faint".equals(tok) || "no_switch".equals(tok)) continue;
            if (isConditionToken(tok)) {
                if (!matchesCondition(tok, weather, timeOfDay)) return false;
            } else {
                if (!matchesBiome(tok, biome)) return false;
            }
        }
        return true;
    }

    private static boolean isConditionToken(String tok) {
        return switch (tok) {
            case "rain", "thunder", "clear", "night", "day", "dawn", "dusk" -> true;
            default -> false;
        };
    }

    private static void increment(ChronicleState state, String cid, int delta) {
        increment(state.stageProgress, cid, delta);
    }

    private static void increment(Map<String, Integer> progMap, String cid, int delta) {
        progMap.put(cid, progMap.getOrDefault(cid, 0) + delta);
    }

    private static boolean recordDistinct(Map<String, Integer> progMap, Map<String, Set<String>> distinctMap,
                                          String cid, String key) {
        Set<String> set = distinctMap.computeIfAbsent(cid, k -> new LinkedHashSet<>());
        if (!set.add(key)) return false;
        progMap.put(cid, set.size());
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
            case "beach", "coast" -> a.contains("beach") || a.contains("shore") || a.contains("coast") || a.contains("ocean");
            case "river" -> a.contains("river") || a.contains("lake") || a.contains("swamp");
            case "badlands", "arid" -> a.contains("badlands") || a.contains("mesa") || a.contains("savanna") || a.contains("desert");
            case "jungle" -> a.contains("jungle") || a.contains("bamboo");
            case "nether" -> a.contains("nether") || a.contains("basalt") || a.contains("crimson") || a.contains("warped") || a.contains("soul");
            case "end" -> a.contains("end");
            default -> false;
        };
    }

    public static boolean matchesType(String expected, Set<String> types) {
        if (expected == null || expected.isBlank() || "any".equalsIgnoreCase(expected)) return true;
        if (types == null || types.isEmpty()) return false;
        for (String opt : expected.split("/")) {
            if (types.contains(opt.trim().toLowerCase(Locale.ROOT))) return true;
        }
        return false;
    }

    public static boolean matchesCondition(String filter, String weather, String timeOfDay) {
        if (filter == null || filter.isBlank() || "any".equalsIgnoreCase(filter)) return true;
        return switch (filter.toLowerCase(Locale.ROOT)) {
            case "rain" -> "rain".equals(weather) || "thunder".equals(weather);
            case "thunder" -> "thunder".equals(weather) || "rain".equals(weather);
            case "clear" -> "clear".equals(weather);
            case "night" -> "night".equals(timeOfDay);
            case "day" -> "day".equals(timeOfDay) || "dawn".equals(timeOfDay); // ticks 0..12000 count as daytime!
            case "dawn" -> "dawn".equals(timeOfDay);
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
        int comp = 0, clm = 0, mainComp = 0, mainTot = 0, secFound = 0, secTot = 0;
        List<Entry> list = catalog.entriesForRegion(regionId);
        for (Entry e : list) {
            boolean done = state.completedAt.containsKey(e.id());
            if (done) comp++;
            if (state.claimed.contains(e.id())) clm++;
            if (e.isSecret()) {
                secTot++;
                if (done) secFound++;
            } else {
                mainTot++;
                if (done) mainComp++;
            }
        }
        return new RegionStats(comp, clm, list.size(), mainComp, mainTot, secFound, secTot);
    }

    public CompactSnapshot compactSnapshot(ChronicleState state) {
        state.normalize();
        int n = catalog.size();
        byte[] compBytes = new byte[(n + 7) / 8];
        byte[] claimBytes = new byte[(n + 7) / 8];
        byte[] unlkBytes = new byte[(n + 7) / 8];
        Map<String, Integer> activeIdx = new LinkedHashMap<>();
        Map<String, Integer> activeProg = new LinkedHashMap<>();
        Map<String, TrialView> activeTrials = new LinkedHashMap<>();

        for (int i = 0; i < n; i++) {
            Entry e = catalog.entries().get(i);
            boolean comp = state.completedAt.containsKey(e.id());
            boolean clm = state.claimed.contains(e.id());
            boolean unlk = isUnlocked(state, e);
            if (comp) compBytes[i >> 3] |= (1 << (i & 7));
            if (clm) claimBytes[i >> 3] |= (1 << (i & 7));
            if (unlk) unlkBytes[i >> 3] |= (1 << (i & 7));
            TrialState ts = state.finaleTrials.get(e.id());
            boolean retrying = comp && ts != null && ts.optionalRetryMode;
            if ((unlk && !comp) || retrying) {
                int sIdx = state.stageIndex.getOrDefault(e.id(), 0);
                int sProg = state.stageProgress.getOrDefault(e.id(), 0);
                if (sIdx > 0) activeIdx.put(e.id(), sIdx);
                if (sProg > 0) activeProg.put(e.id(), sProg);
                if (e.isFinale() && ts != null) {
                    ts.normalize();
                    String paldeaHint = "paldea".equals(e.finale() == null ? "" : e.finale().trialId()) && ts.slotRecords.size() >= 4
                        ? buildPaldeaHint(ts) : "";
                    activeTrials.put(e.id(), new TrialView(
                        ts.lockedUuids.size(),
                        Map.copyOf(ts.slotRecords),
                        copyMapLists(ts.recordedSpeciesTypes),
                        Map.copyOf(ts.selections),
                        ts.optionalFailed,
                        ts.usedExtraHint,
                        ts.optionalRetryMode,
                        ts.lastFeedbackCode,
                        paldeaHint
                    ));
                }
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
            state.selectedTitle,
            List.copyOf(state.distinctions),
            state.pinnedChronicleId,
            activeTrials
        );
    }

    private static String buildPaldeaHint(TrialState ts) {
        String target = ChronicleFinaleEngine.paldeaDeductionTarget(ts);
        List<String> types = ts.recordedSpeciesTypes.getOrDefault(target, List.of());
        if (types.size() >= 2) {
            return "dual:" + String.join("/", types);
        }
        return "slot:clue_b";
    }

    private static Map<String, List<String>> copyMapLists(Map<String, List<String>> src) {
        Map<String, List<String>> out = new LinkedHashMap<>();
        src.forEach((k, v) -> out.put(k, v == null ? List.of() : List.copyOf(v)));
        return out;
    }

    public static boolean bitSet(byte[] bytes, int index) {
        if (bytes == null || index < 0 || (index >> 3) >= bytes.length) return false;
        return (bytes[index >> 3] & (1 << (index & 7))) != 0;
    }
}
