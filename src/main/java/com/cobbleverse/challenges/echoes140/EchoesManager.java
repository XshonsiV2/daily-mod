package com.cobbleverse.challenges.echoes140;

import com.cobbleverse.challenges.echoes140.EchoesCatalog.*;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Pure-Java server-authoritative engine for Daily Quest 1.4.0 — Echoes of the Atlas.
 *
 * Manages:
 *  - World-reactive Echoes detection & investigation (zero forced spawns or chunk scans)
 *  - Multi-stage Expeditions with route selection, pause/resume/abandon without losing earned progress
 *  - Optional Multiplayer Co-op Expeditions with anti-AFK individual contribution verification
 *  - 10 Great Regional Mysteries + Global Overarching Story + Interactive Glyph Puzzles
 *  - 7 Researcher Specialties + 8 Researcher Ranks (curiosity & unique discovery weighted)
 *  - Companion Bond read-only mirror + Shared Memories (NEVER mutates Pokémon stats/data!)
 *  - 20 Historical Relics + 4 Relic Sets (stored in Atlas, zero physical inventory clutter)
 *  - Personal Adventure Journal (bounded milestone log with favorites)
 *  - Unlockable Atlas Customizations (Classic Pokédex Red always default!)
 */
public final class EchoesManager {
    public static final int MAX_JOURNAL_ENTRIES = 48;
    public static final int MAX_COMPANION_MEMORIES = 24;
    public static final int MAX_COOP_MEMBERS = 4;

    private final EchoesCatalog catalog;
    private final Map<String, CoopSession> coopByCode = new ConcurrentHashMap<>();
    private final Map<UUID, String> coopCodeByPlayer = new ConcurrentHashMap<>();

    public EchoesManager(EchoesCatalog catalog) {
        this.catalog = Objects.requireNonNull(catalog);
    }

    public EchoesCatalog catalog() { return catalog; }

    // -------------------------------------------------------------------------
    // Server Admin Config (all optional systems toggleable in echoes.json)
    // -------------------------------------------------------------------------

    public static final class Config {
        public boolean enableEchoes = true;
        public boolean enableExpeditions = true;
        public boolean enableCoopExpeditions = true;
        public boolean enablePuzzles = true;
        public boolean enableCompanionSynergy = true;
        public boolean enableAdventureHud = true;
    }

    // -------------------------------------------------------------------------
    // Pure Event Model (fed from CobblemonBridge & AtlasManager)
    // -------------------------------------------------------------------------

    public record FieldEvent(
        String kind,          // survey | capture | scan | victory | trainer_victory | evolve | fossil | hatch | structure | codex_complete
        String target,        // species id, biome path, structure id, etc.
        Set<String> types,    // elemental types
        boolean shiny,
        String dimension,     // minecraft:overworld | minecraft:the_nether | minecraft:the_end
        String biome,         // biome path (without namespace)
        String weather,       // clear | rain | thunder
        String timeOfDay,     // dawn | day | dusk | night
        int altitudeY,
        double distance,
        long timestampMs
    ) {
        public static FieldEvent ofSurvey(String dimension, String biome, String weather, String timeOfDay,
                                          int altitudeY, double distance, long now) {
            return new FieldEvent("survey", biome == null ? "" : biome, Set.of(), false,
                safe(dimension), safe(biome), safe(weather), safe(timeOfDay), altitudeY, distance, now);
        }

        public static FieldEvent ofCapture(String species, Set<String> types, boolean shiny, String dimension,
                                           String biome, String weather, String timeOfDay, long now) {
            return new FieldEvent("capture", safe(species), types == null ? Set.of() : types, shiny,
                safe(dimension), safe(biome), safe(weather), safe(timeOfDay), 64, 0, now);
        }

        public static FieldEvent ofScan(String species, Set<String> types, String biome, String weather,
                                        String timeOfDay, long now) {
            return new FieldEvent("scan", safe(species), types == null ? Set.of() : types, false,
                "minecraft:overworld", safe(biome), safe(weather), safe(timeOfDay), 64, 0, now);
        }

        public static FieldEvent ofVictory(String species, Set<String> types, boolean trainer, String weather,
                                           String timeOfDay, long now) {
            return new FieldEvent(trainer ? "trainer_victory" : "victory", safe(species),
                types == null ? Set.of() : types, false, "minecraft:overworld", "", safe(weather), safe(timeOfDay), 64, 0, now);
        }

        public static FieldEvent ofSimple(String kind, String target, Set<String> types, boolean shiny, long now) {
            return new FieldEvent(safe(kind), safe(target), types == null ? Set.of() : types, shiny,
                "minecraft:overworld", "", "clear", "day", 64, 0, now);
        }

        private static String safe(String s) { return s == null ? "" : s.toLowerCase(Locale.ROOT); }
    }

    // -------------------------------------------------------------------------
    // Read-Only Companion Snapshot (NEVER modifies real Cobblemon Pokémon!)
    // -------------------------------------------------------------------------

    public record PartySlotView(
        String uuid,
        String speciesId,
        String displayName,
        List<String> types,
        String nature,
        int level,
        int friendship,
        boolean shiny
    ) {}

    public record CompanionMemory(long timestampMs, String kind, String titleEs, String titleEn) {}

    public record JournalEntry(String id, long timestampMs, String category, String icon,
                               String titleEs, String titleEn, String detailEs, String detailEn) {}

    public record ActionResult(boolean ok, String reason, int cobbleDollars, List<RewardItem> items,
                               String unlockedRelic, String unlockedCustomization, boolean rankedUp) {
        static ActionResult fail(String reason) { return new ActionResult(false, reason, 0, List.of(), "", "", false); }
    }

    // -------------------------------------------------------------------------
    // Serializable Player Echoes State (nested inside AtlasState)
    // -------------------------------------------------------------------------

    public static final class EchoesState {
        // Researcher progression
        public int researchXp = 0;
        public int currentRank = 1;
        public Set<Integer> claimedRanks = new LinkedHashSet<>();
        public Map<String, Integer> specialtyXp = new LinkedHashMap<>();

        // Curated uniqueness sets (curiosity-first progression, prevents grind inflation)
        public Set<String> seenBiomes = new LinkedHashSet<>();
        public Set<String> seenDimensions = new LinkedHashSet<>();
        public Set<String> scannedSpecies = new LinkedHashSet<>();
        public Set<String> caughtSpecies = new LinkedHashSet<>();

        // Echoes of the Atlas
        public Set<String> discoveredEchoes = new LinkedHashSet<>();
        public Set<String> completedEchoes = new LinkedHashSet<>();
        public Set<String> claimedEchoes = new LinkedHashSet<>();
        public Map<String, Integer> echoStageIndex = new LinkedHashMap<>();
        public Map<String, Integer> echoStageProgress = new LinkedHashMap<>();

        // Expeditions (supports active, paused/resumed, route selection, zero unfair progress loss)
        public String activeExpeditionId = "";
        public String activeExpeditionRoute = "field";
        public Map<String, String> expeditionRoutes = new LinkedHashMap<>();
        public Map<String, Integer> expeditionStageIndex = new LinkedHashMap<>();
        public Map<String, Integer> expeditionStageProgress = new LinkedHashMap<>();
        public Set<String> completedExpeditions = new LinkedHashSet<>();
        public Set<String> claimedExpeditions = new LinkedHashSet<>();

        // 10 Great Regional Mysteries + Interactive Puzzles
        public Set<String> solvedPuzzles = new LinkedHashSet<>();
        public Map<String, Integer> puzzleHintsUsed = new LinkedHashMap<>();
        public Set<String> completedMysteries = new LinkedHashSet<>();
        public Set<String> claimedMysteries = new LinkedHashSet<>();
        public Map<String, Integer> mysteryStageIndex = new LinkedHashMap<>();
        public Map<String, Integer> mysteryStageProgress = new LinkedHashMap<>();

        // Relics & Relic Sets
        public Set<String> relics = new LinkedHashSet<>();
        public Set<String> claimedRelicSets = new LinkedHashSet<>();

        // Companion Bond (read-only metadata + shared memories)
        public String companionUuid = "";
        public String companionSpecies = "";
        public String companionName = "";
        public List<String> companionTypes = new ArrayList<>();
        public String companionNature = "";
        public int companionLevel = 0;
        public int companionFriendship = 0;
        public boolean companionShiny = false;
        public int companionAdventures = 0;
        public Map<String, List<CompanionMemory>> companionMemories = new LinkedHashMap<>();

        // Personal Adventure Journal + Favorites
        public List<JournalEntry> journal = new ArrayList<>();
        public Set<String> favoriteJournalIds = new LinkedHashSet<>();

        // Unlockable Atlas Customizations (Classic always unlocked & default!)
        public Set<String> unlockedCustomizations = new LinkedHashSet<>(List.of("cos_frame_classic", "cos_effect_subtle"));
        public String selectedFrame = "cos_frame_classic";
        public String selectedBackdrop = "";
        public String selectedEffect = "cos_effect_subtle";
        public String selectedSeal = "";
        public boolean introDismissed = false;

        // Tracked adventure for HUD (empty = auto active expedition/echo)
        public String trackedId = "";

        public void normalize() {
            if (claimedRanks == null) claimedRanks = new LinkedHashSet<>();
            if (specialtyXp == null) specialtyXp = new LinkedHashMap<>();
            if (seenBiomes == null) seenBiomes = new LinkedHashSet<>();
            if (seenDimensions == null) seenDimensions = new LinkedHashSet<>();
            if (scannedSpecies == null) scannedSpecies = new LinkedHashSet<>();
            if (caughtSpecies == null) caughtSpecies = new LinkedHashSet<>();
            if (discoveredEchoes == null) discoveredEchoes = new LinkedHashSet<>();
            if (completedEchoes == null) completedEchoes = new LinkedHashSet<>();
            if (claimedEchoes == null) claimedEchoes = new LinkedHashSet<>();
            if (echoStageIndex == null) echoStageIndex = new LinkedHashMap<>();
            if (echoStageProgress == null) echoStageProgress = new LinkedHashMap<>();
            if (activeExpeditionId == null) activeExpeditionId = "";
            if (activeExpeditionRoute == null || activeExpeditionRoute.isBlank()) activeExpeditionRoute = "field";
            if (expeditionRoutes == null) expeditionRoutes = new LinkedHashMap<>();
            if (expeditionStageIndex == null) expeditionStageIndex = new LinkedHashMap<>();
            if (expeditionStageProgress == null) expeditionStageProgress = new LinkedHashMap<>();
            if (completedExpeditions == null) completedExpeditions = new LinkedHashSet<>();
            if (claimedExpeditions == null) claimedExpeditions = new LinkedHashSet<>();
            if (solvedPuzzles == null) solvedPuzzles = new LinkedHashSet<>();
            if (puzzleHintsUsed == null) puzzleHintsUsed = new LinkedHashMap<>();
            if (completedMysteries == null) completedMysteries = new LinkedHashSet<>();
            if (claimedMysteries == null) claimedMysteries = new LinkedHashSet<>();
            if (mysteryStageIndex == null) mysteryStageIndex = new LinkedHashMap<>();
            if (mysteryStageProgress == null) mysteryStageProgress = new LinkedHashMap<>();
            if (relics == null) relics = new LinkedHashSet<>();
            if (claimedRelicSets == null) claimedRelicSets = new LinkedHashSet<>();
            if (companionUuid == null) companionUuid = "";
            if (companionSpecies == null) companionSpecies = "";
            if (companionName == null) companionName = "";
            if (companionTypes == null) companionTypes = new ArrayList<>();
            if (companionNature == null) companionNature = "";
            if (companionMemories == null) companionMemories = new LinkedHashMap<>();
            if (journal == null) journal = new ArrayList<>();
            if (favoriteJournalIds == null) favoriteJournalIds = new LinkedHashSet<>();
            if (unlockedCustomizations == null) unlockedCustomizations = new LinkedHashSet<>();
            unlockedCustomizations.add("cos_frame_classic");
            unlockedCustomizations.add("cos_effect_subtle");
            if (selectedFrame == null || selectedFrame.isBlank()) selectedFrame = "cos_frame_classic";
            if (selectedEffect == null || selectedEffect.isBlank()) selectedEffect = "cos_effect_subtle";
            if (selectedBackdrop == null) selectedBackdrop = "";
            if (selectedSeal == null) selectedSeal = "";
            if (trackedId == null) trackedId = "";
            if (currentRank < 1) currentRank = 1;
        }
    }

    // -------------------------------------------------------------------------
    // Core Event Processing (Zero Chunk Scans, Strictly Event-Driven)
    // -------------------------------------------------------------------------

    public record EventOutcome(boolean changed, List<String> newlyDiscoveredEchoes, List<String> completedIds, boolean rankedUp) {}

    public EventOutcome applyEvent(UUID playerId, EchoesState state, FieldEvent ev, Config cfg) {
        if (state == null || ev == null) return new EventOutcome(false, List.of(), List.of(), false);
        state.normalize();
        Config config = cfg == null ? new Config() : cfg;
        boolean changed = false;
        List<String> newEchoes = new ArrayList<>();
        List<String> completedNow = new ArrayList<>();

        // 1. Natural Curiosity Discoveries -> Specialties & Journal
        changed |= recordCuriosityDiscoveries(state, ev);

        // 2. Echoes of the Atlas detection & stage progression
        if (config.enableEchoes) {
            for (EchoDef echo : catalog.echoes()) {
                if (state.completedEchoes.contains(echo.id())) continue;
                if (!state.discoveredEchoes.contains(echo.id())) {
                    if (matchesEchoTrigger(echo, ev)) {
                        state.discoveredEchoes.add(echo.id());
                        newEchoes.add(echo.id());
                        addSpecialtyXp(state, "anomaly_researcher", 20);
                        addJournal(state, "echo_" + echo.id(), ev.timestampMs(), "echo", echo.icon(),
                            "Eco detectado: " + echo.title().es(), "Echo Detected: " + echo.title().en(),
                            echo.discoveryText().es(), echo.discoveryText().en());
                        changed = true;
                    }
                } else {
                    if (advanceStages(echo.safeStages(), echo.id(), state.echoStageIndex, state.echoStageProgress, ev, false)) {
                        changed = true;
                        int idx = state.echoStageIndex.getOrDefault(echo.id(), 0);
                        if (idx >= echo.safeStages().size()) {
                            state.completedEchoes.add(echo.id());
                            completedNow.add(echo.id());
                            addSpecialtyXp(state, "anomaly_researcher", 45);
                            if (echo.reward() != null && echo.reward().relicId() != null && !echo.reward().relicId().isBlank()) {
                                grantRelic(state, echo.reward().relicId(), ev.timestampMs());
                            }
                            addJournal(state, "echo_done_" + echo.id(), ev.timestampMs(), "echo", echo.icon(),
                                "Eco descifrado: " + echo.title().es(), "Echo Decoded: " + echo.title().en(),
                                echo.lore().es(), echo.lore().en());
                            recordCompanionMilestone(state, ev.timestampMs(), "echo",
                                "Descifró " + echo.title().es(), "Decoded " + echo.title().en());
                        }
                    }
                }
            }
        }

        // 3. Active Expedition progression (with Companion Type Affinity bonus!)
        if (config.enableExpeditions && !state.activeExpeditionId.isBlank()) {
            ExpeditionDef exp = catalog.expedition(state.activeExpeditionId);
            if (exp != null && !state.completedExpeditions.contains(exp.id())) {
                boolean synergy = config.enableCompanionSynergy && hasCompanionSynergy(state, exp);
                String route = state.expeditionRoutes.getOrDefault(exp.id(), state.activeExpeditionRoute);
                List<Stage> stages = exp.stagesFor(route);
                if (advanceStages(stages, exp.id(), state.expeditionStageIndex, state.expeditionStageProgress, ev, synergy)) {
                    changed = true;
                    if (playerId != null) recordCoopContribution(playerId, exp.id());
                    int idx = state.expeditionStageIndex.getOrDefault(exp.id(), 0);
                    if (idx >= stages.size()) {
                        state.completedExpeditions.add(exp.id());
                        completedNow.add(exp.id());
                        addSpecialtyXp(state, "explorer", 55);
                        if (exp.reward() != null && exp.reward().relicId() != null && !exp.reward().relicId().isBlank()) {
                            grantRelic(state, exp.reward().relicId(), ev.timestampMs());
                        }
                        addJournal(state, "exp_" + exp.id(), ev.timestampMs(), "expedition", exp.icon(),
                            "Expedición completada: " + exp.title().es(), "Expedition Complete: " + exp.title().en(),
                            exp.epilogue().es(), exp.epilogue().en());
                        if (!state.companionUuid.isBlank()) {
                            state.companionAdventures++;
                            recordCompanionMilestone(state, ev.timestampMs(), "expedition",
                                "Completó " + exp.title().es(), "Completed " + exp.title().en());
                        }
                    }
                }
            }
        }

        // 4. 10 Great Regional Mysteries progression
        for (MysteryDef mys : catalog.mysteries()) {
            if (state.completedMysteries.contains(mys.id())) continue;
            if (advanceStages(mys.safeStages(), mys.id(), state.mysteryStageIndex, state.mysteryStageProgress, ev, false)) {
                changed = true;
                if (checkMysteryCompletion(state, mys, ev.timestampMs())) {
                    completedNow.add(mys.id());
                }
            }
        }

        // 5. Recompute Researcher Rank & automatic unlocks
        boolean rankedUp = refreshRank(state, ev.timestampMs());
        changed |= rankedUp;

        return new EventOutcome(changed, List.copyOf(newEchoes), List.copyOf(completedNow), rankedUp);
    }

    private boolean recordCuriosityDiscoveries(EchoesState state, FieldEvent ev) {
        boolean changed = false;
        switch (ev.kind()) {
            case "survey" -> {
                if (!ev.dimension().isBlank() && state.seenDimensions.add(ev.dimension())) {
                    addSpecialtyXp(state, "explorer", 35);
                    if (ev.dimension().contains("nether") || ev.dimension().contains("end")) {
                        addJournal(state, "dim_" + ev.dimension(), ev.timestampMs(), "discovery",
                            "echoes140/echoes/echo_chrono_rift",
                            "Dimensión explorada: " + ev.dimension(), "Dimension Explored: " + ev.dimension(),
                            "El Atlas calibró una nueva firma dimensional.", "The Atlas calibrated a new dimensional signature.");
                    }
                    changed = true;
                }
                if (!ev.biome().isBlank() && state.seenBiomes.add(ev.biome())) {
                    addSpecialtyXp(state, "explorer", 15);
                    addSpecialtyXp(state, "naturalist", 10);
                    if (state.seenBiomes.size() == 1) {
                        addJournal(state, "first_biome", ev.timestampMs(), "discovery",
                            "echoes140/specialties/spec_explorer",
                            "Primer hallazgo de campo: " + ev.biome(), "First Field Discovery: " + ev.biome(),
                            "Inicio oficial de tu cuaderno personal del Atlas.", "Official start of your personal Atlas field journal.");
                    }
                    changed = true;
                }
                if (ev.altitudeY() < 0 && ev.distance() >= 24.0) {
                    addSpecialtyXp(state, "archaeologist", 6);
                    changed = true;
                }
            }
            case "scan" -> {
                if (!ev.target().isBlank() && state.scannedSpecies.add(ev.target())) {
                    addSpecialtyXp(state, "naturalist", 18);
                    addSpecialtyXp(state, "species_researcher", 12);
                    changed = true;
                }
            }
            case "capture" -> {
                if (!ev.target().isBlank() && state.caughtSpecies.add(ev.target())) {
                    addSpecialtyXp(state, "species_researcher", 22);
                    changed = true;
                }
                if (ev.shiny()) {
                    addSpecialtyXp(state, "legendary_researcher", 40);
                    addJournal(state, "shiny_" + ev.target() + "_" + ev.timestampMs(), ev.timestampMs(), "shiny",
                        "echoes140/echoes/echo_star_mirror",
                        "Avistamiento variocolor: " + prettySpecies(ev.target()), "Shiny Discovery: " + prettySpecies(ev.target()),
                        "Registrado con destello dorado en tu diario personal.", "Logged with a golden glint in your personal journal.");
                    recordCompanionMilestone(state, ev.timestampMs(), "shiny",
                        "Presenció un variocolor: " + prettySpecies(ev.target()), "Witnessed a shiny: " + prettySpecies(ev.target()));
                    changed = true;
                }
            }
            case "victory", "trainer_victory" -> {
                addSpecialtyXp(state, "battle_specialist", "trainer_victory".equals(ev.kind()) ? 16 : 8);
                changed = true;
            }
            case "fossil" -> {
                addSpecialtyXp(state, "archaeologist", 35);
                changed = true;
            }
            case "evolve", "hatch" -> {
                addSpecialtyXp(state, "species_researcher", 18);
                changed = true;
            }
            case "structure" -> {
                addSpecialtyXp(state, "archaeologist", 25);
                changed = true;
            }
            case "codex_complete" -> {
                addSpecialtyXp(state, "legendary_researcher", 45);
                changed = true;
            }
            default -> {}
        }
        return changed;
    }

    private static boolean matchesEchoTrigger(EchoDef echo, FieldEvent ev) {
        String tk = echo.triggerKind() == null ? "" : echo.triggerKind();
        String tt = echo.triggerTarget() == null ? "" : echo.triggerTarget().toLowerCase(Locale.ROOT);
        return switch (tk) {
            case "biome_anomaly" -> "survey".equals(ev.kind()) && biomeMatches(ev.biome(), tt);
            case "weather" -> ("survey".equals(ev.kind()) || "capture".equals(ev.kind()) || "scan".equals(ev.kind()))
                && (tt.isEmpty() || tt.equals(ev.weather()) || ("rain".equals(tt) && "thunder".equals(ev.weather())));
            case "underground" -> "survey".equals(ev.kind()) && ev.altitudeY() <= 16;
            case "night" -> ("survey".equals(ev.kind()) || "scan".equals(ev.kind()) || "capture".equals(ev.kind()))
                && ("night".equals(ev.timeOfDay()) || "dusk".equals(ev.timeOfDay()));
            case "scan" -> "scan".equals(ev.kind()) && (tt.isEmpty() || "any".equals(tt) || ev.types().contains(tt));
            case "capture" -> "capture".equals(ev.kind()) && (tt.isEmpty() || "any".equals(tt) || ev.types().contains(tt));
            case "evolve" -> "evolve".equals(ev.kind());
            case "fossil" -> "fossil".equals(ev.kind());
            case "shiny" -> ev.shiny();
            case "dimension" -> "survey".equals(ev.kind()) && ev.dimension().contains(tt);
            case "battle" -> ("victory".equals(ev.kind()) || "trainer_victory".equals(ev.kind()))
                && (tt.isEmpty() || "any".equals(tt) || ev.types().contains(tt));
            default -> false;
        };
    }

    private static boolean advanceStages(List<Stage> stages, String id, Map<String, Integer> stageIdxMap,
                                         Map<String, Integer> stageProgMap, FieldEvent ev, boolean companionSynergy) {
        int idx = stageIdxMap.getOrDefault(id, 0);
        if (idx < 0 || idx >= stages.size()) return false;
        Stage st = stages.get(idx);
        if (!stageMatches(st, ev)) return false;
        int inc = companionSynergy && st.safeCount() >= 3 ? 2 : 1;
        int next = stageProgMap.getOrDefault(id, 0) + inc;
        if (next >= st.safeCount()) {
            stageIdxMap.put(id, idx + 1);
            stageProgMap.put(id, 0);
        } else {
            stageProgMap.put(id, next);
        }
        return true;
    }

    private static boolean stageMatches(Stage st, FieldEvent ev) {
        String kind = st.kind() == null ? "" : st.kind();
        String target = st.target() == null ? "" : st.target().toLowerCase(Locale.ROOT);
        if (!st.safeWeather().isEmpty() && !st.safeWeather().equals(ev.weather())
            && !("rain".equals(st.safeWeather()) && "thunder".equals(ev.weather()))) {
            return false;
        }
        if (!st.safeTime().isEmpty() && !st.safeTime().equals(ev.timeOfDay())) {
            return false;
        }
        return switch (kind) {
            case "biome_survey" -> "survey".equals(ev.kind()) && biomeMatches(ev.biome(), target);
            case "dimension_survey" -> "survey".equals(ev.kind()) && ev.dimension().contains(target);
            case "underground_survey" -> "survey".equals(ev.kind()) && ev.altitudeY() <= 16;
            case "scan_any" -> "scan".equals(ev.kind());
            case "scan_type" -> "scan".equals(ev.kind()) && (target.isEmpty() || "any".equals(target) || ev.types().contains(target));
            case "capture_any" -> "capture".equals(ev.kind());
            case "capture_type" -> "capture".equals(ev.kind()) && (target.isEmpty() || "any".equals(target) || ev.types().contains(target));
            case "victory_any" -> "victory".equals(ev.kind()) || "trainer_victory".equals(ev.kind());
            case "victory_type" -> ("victory".equals(ev.kind()) || "trainer_victory".equals(ev.kind()))
                && (target.isEmpty() || "any".equals(target) || ev.types().contains(target));
            case "evolve_any" -> "evolve".equals(ev.kind());
            case "fossil_any" -> "fossil".equals(ev.kind());
            case "hatch_any" -> "hatch".equals(ev.kind());
            case "structure_or_survey" -> "structure".equals(ev.kind()) || ("survey".equals(ev.kind()) && biomeMatches(ev.biome(), target));
            default -> false;
        };
    }

    static boolean biomeMatches(String biome, String tag) {
        if (tag == null || tag.isBlank() || "any".equals(tag)) return biome != null && !biome.isBlank();
        if (biome == null || biome.isBlank()) return false;
        String b = biome.toLowerCase(Locale.ROOT);
        return switch (tag) {
            case "snowy" -> b.contains("snow") || b.contains("ice") || b.contains("frozen") || b.contains("grove") || b.contains("peaks");
            case "warm" -> b.contains("desert") || b.contains("badlands") || b.contains("savanna") || b.contains("jungle") || b.contains("beach");
            case "ocean" -> b.contains("ocean") || b.contains("beach") || b.contains("river") || b.contains("coast");
            case "forest" -> b.contains("forest") || b.contains("taiga") || b.contains("jungle") || b.contains("grove") || b.contains("cherry");
            case "mountain" -> b.contains("peak") || b.contains("mountain") || b.contains("hills") || b.contains("slopes") || b.contains("meadow");
            case "cave" -> b.contains("cave") || b.contains("deep_dark") || b.contains("dripstone") || b.contains("lush");
            case "swamp" -> b.contains("swamp") || b.contains("mangrove") || b.contains("marsh");
            case "plains" -> b.contains("plains") || b.contains("meadow") || b.contains("sunflower") || b.contains("savanna");
            default -> b.contains(tag);
        };
    }

    // -------------------------------------------------------------------------
    // Expeditions Lifecycle (Start / Pause / Resume / Abandon without progress loss)
    // -------------------------------------------------------------------------

    public ActionResult startOrResumeExpedition(EchoesState state, String expId, String route) {
        state.normalize();
        ExpeditionDef exp = catalog.expedition(expId);
        if (exp == null) return ActionResult.fail("unknown_expedition");
        if (state.currentRank < exp.minRank()) return ActionResult.fail("rank_too_low");
        String safeRoute = "deep".equals(route) ? "deep" : "field";
        if (!state.expeditionRoutes.containsKey(expId)) {
            state.expeditionRoutes.put(expId, safeRoute);
        }
        state.activeExpeditionId = expId;
        state.activeExpeditionRoute = state.expeditionRoutes.get(expId);
        state.trackedId = expId;
        return new ActionResult(true, "started", 0, List.of(), "", "", false);
    }

    public ActionResult pauseOrAbandonExpedition(EchoesState state) {
        state.normalize();
        if (state.activeExpeditionId.isBlank()) return ActionResult.fail("no_active_expedition");
        // Earned stage progress stays safely preserved in expeditionStageIndex/expeditionStageProgress!
        state.activeExpeditionId = "";
        return new ActionResult(true, "paused", 0, List.of(), "", "", false);
    }

    public ActionResult claimExpedition(UUID playerId, EchoesState state, String expId, long now) {
        state.normalize();
        ExpeditionDef exp = catalog.expedition(expId);
        if (exp == null) return ActionResult.fail("unknown_expedition");
        if (!state.completedExpeditions.contains(expId)) return ActionResult.fail("not_complete");
        if (state.claimedExpeditions.contains(expId)) return ActionResult.fail("already_claimed");
        // Anti-AFK check for co-op expeditions
        if (playerId != null && isInCoopFor(playerId, expId) && !hasContributedInCoop(playerId, expId)) {
            return ActionResult.fail("coop_contribution_required");
        }
        state.claimedExpeditions.add(expId);
        if (expId.equals(state.activeExpeditionId)) state.activeExpeditionId = "";
        return applyReward(state, exp.reward(), now);
    }

    public ActionResult claimEcho(EchoesState state, String echoId, long now) {
        state.normalize();
        EchoDef echo = catalog.echo(echoId);
        if (echo == null) return ActionResult.fail("unknown_echo");
        if (!state.completedEchoes.contains(echoId)) return ActionResult.fail("not_complete");
        if (state.claimedEchoes.contains(echoId)) return ActionResult.fail("already_claimed");
        state.claimedEchoes.add(echoId);
        return applyReward(state, echo.reward(), now);
    }

    // -------------------------------------------------------------------------
    // Interactive Puzzles & 10 Great Regional Mysteries
    // -------------------------------------------------------------------------

    public ActionResult requestPuzzleHint(EchoesState state, String puzzleId) {
        state.normalize();
        PuzzleDef puz = catalog.puzzle(puzzleId);
        if (puz == null) return ActionResult.fail("unknown_puzzle");
        int cur = state.puzzleHintsUsed.getOrDefault(puzzleId, 0);
        if (cur >= puz.safeHints().size()) return ActionResult.fail("all_hints_revealed");
        state.puzzleHintsUsed.put(puzzleId, cur + 1);
        return new ActionResult(true, "hint_revealed", 0, List.of(), "", "", false);
    }

    public ActionResult submitPuzzleSolution(EchoesState state, String puzzleId, List<String> attempt, long now) {
        state.normalize();
        PuzzleDef puz = catalog.puzzle(puzzleId);
        if (puz == null) return ActionResult.fail("unknown_puzzle");
        if (state.solvedPuzzles.contains(puzzleId)) return ActionResult.fail("already_solved");
        if (attempt == null || !attempt.equals(puz.safeSolution())) {
            return ActionResult.fail("wrong_sequence");
        }
        state.solvedPuzzles.add(puzzleId);
        addSpecialtyXp(state, "anomaly_researcher", 40);
        MysteryDef mys = catalog.mystery(puz.mysteryId());
        if (mys != null) {
            checkMysteryCompletion(state, mys, now);
        }
        boolean rankedUp = refreshRank(state, now);
        return new ActionResult(true, "solved", 0, List.of(), "", "", rankedUp);
    }

    private boolean checkMysteryCompletion(EchoesState state, MysteryDef mys, long now) {
        if (state.completedMysteries.contains(mys.id())) return false;
        int stageDone = state.mysteryStageIndex.getOrDefault(mys.id(), 0);
        boolean stagesComplete = stageDone >= mys.safeStages().size();
        boolean puzzleSolved = mys.puzzleId() == null || mys.puzzleId().isBlank() || state.solvedPuzzles.contains(mys.puzzleId());
        if (stagesComplete && puzzleSolved) {
            state.completedMysteries.add(mys.id());
            addSpecialtyXp(state, "legendary_researcher", 60);
            if (mys.relicId() != null && !mys.relicId().isBlank()) {
                grantRelic(state, mys.relicId(), now);
            }
            addJournal(state, "mys_" + mys.id(), now, "mystery", mys.icon(),
                "Misterio resuelto: " + mys.title().es(), "Mystery Solved: " + mys.title().en(),
                mys.revelation().es(), mys.revelation().en());
            recordCompanionMilestone(state, now, "mystery",
                "Resolvió " + mys.title().es(), "Solved " + mys.title().en());
            return true;
        }
        return false;
    }

    public ActionResult claimMystery(EchoesState state, String mysteryId, long now) {
        state.normalize();
        MysteryDef mys = catalog.mystery(mysteryId);
        if (mys == null) return ActionResult.fail("unknown_mystery");
        if (!state.completedMysteries.contains(mysteryId)) return ActionResult.fail("not_complete");
        if (state.claimedMysteries.contains(mysteryId)) return ActionResult.fail("already_claimed");
        state.claimedMysteries.add(mysteryId);
        return applyReward(state, mys.reward(), now);
    }

    public ActionResult claimRankReward(EchoesState state, int rank, long now) {
        state.normalize();
        if (rank < 2 || rank > state.currentRank || state.claimedRanks.contains(rank)) {
            return ActionResult.fail("rank_not_claimable");
        }
        RankDef def = catalog.ranks().stream().filter(r -> r.rank() == rank).findFirst().orElse(null);
        if (def == null) return ActionResult.fail("unknown_rank");
        state.claimedRanks.add(rank);
        String unlockedCos = "";
        if (def.unlockCustomizationId() != null && !def.unlockCustomizationId().isBlank()) {
            state.unlockedCustomizations.add(def.unlockCustomizationId());
            unlockedCos = def.unlockCustomizationId();
        }
        return new ActionResult(true, "rank_claimed", def.cobbleDollars(), List.of(), "", unlockedCos, false);
    }

    public ActionResult claimRelicSet(EchoesState state, String setId) {
        state.normalize();
        RelicSetDef set = catalog.relicSets().stream().filter(s -> s.id().equals(setId)).findFirst().orElse(null);
        if (set == null) return ActionResult.fail("unknown_set");
        if (state.claimedRelicSets.contains(setId)) return ActionResult.fail("already_claimed");
        if (!state.relics.containsAll(set.safeRelicIds())) return ActionResult.fail("set_incomplete");
        state.claimedRelicSets.add(setId);
        String cos = "";
        if (set.rewardCustomizationId() != null && !set.rewardCustomizationId().isBlank()) {
            state.unlockedCustomizations.add(set.rewardCustomizationId());
            cos = set.rewardCustomizationId();
        }
        return new ActionResult(true, "set_claimed", 600, List.of(), "", cos, false);
    }

    // -------------------------------------------------------------------------
    // Companion Bond, Journal Favorites & Atlas Customization
    // -------------------------------------------------------------------------

    public boolean selectCompanion(EchoesState state, PartySlotView slot, long now) {
        state.normalize();
        if (slot == null || slot.uuid() == null || slot.uuid().isBlank()) return false;
        boolean changedCompanion = !slot.uuid().equals(state.companionUuid);
        state.companionUuid = slot.uuid();
        state.companionSpecies = slot.speciesId();
        state.companionName = slot.displayName();
        state.companionTypes = new ArrayList<>(slot.types());
        state.companionNature = slot.nature();
        state.companionLevel = slot.level();
        state.companionFriendship = slot.friendship();
        state.companionShiny = slot.shiny();
        if (changedCompanion) {
            recordCompanionMilestone(state, now, "bond",
                slot.displayName() + " se unió como compañero del Atlas",
                slot.displayName() + " joined as your Atlas companion");
        }
        return true;
    }

    public boolean hasCompanionSynergy(EchoesState state, ExpeditionDef exp) {
        if (state == null || exp == null || state.companionUuid.isBlank()) return false;
        if (state.companionFriendship >= 180) return true;
        for (String t : state.companionTypes) {
            if (exp.safeAffinityTypes().contains(t.toLowerCase(Locale.ROOT))) return true;
        }
        return false;
    }

    public boolean toggleJournalFavorite(EchoesState state, String entryId) {
        state.normalize();
        if (entryId == null || entryId.isBlank()) return false;
        if (state.favoriteJournalIds.contains(entryId)) state.favoriteJournalIds.remove(entryId);
        else state.favoriteJournalIds.add(entryId);
        return true;
    }

    public boolean equipCustomization(EchoesState state, String cosId) {
        state.normalize();
        CustomizationDef def = catalog.customization(cosId);
        if (def == null) return false;
        if (!def.defaultUnlocked() && !state.unlockedCustomizations.contains(cosId)) return false;
        switch (def.category()) {
            case "frame" -> state.selectedFrame = cosId;
            case "backdrop" -> state.selectedBackdrop = cosId;
            case "effect" -> state.selectedEffect = cosId;
            case "seal" -> state.selectedSeal = cosId;
            default -> { return false; }
        }
        return true;
    }

    // -------------------------------------------------------------------------
    // Optional Multiplayer Co-op Expeditions (Anti-AFK, Disconnect-Safe)
    // -------------------------------------------------------------------------

    public static final class CoopSession {
        public final String code;
        public final String expeditionId;
        public final UUID hostId;
        public final Set<UUID> members = new LinkedHashSet<>();
        public final Map<UUID, Integer> contributions = new LinkedHashMap<>();

        CoopSession(String code, String expeditionId, UUID hostId) {
            this.code = code;
            this.expeditionId = expeditionId;
            this.hostId = hostId;
            this.members.add(hostId);
            this.contributions.put(hostId, 0);
        }
    }

    public String createCoopSession(UUID hostId, String expeditionId) {
        if (hostId == null || catalog.expedition(expeditionId) == null) return "";
        leaveCoopSession(hostId);
        String code = ("ATL" + Integer.toHexString(Math.abs(Objects.hash(hostId, expeditionId, System.nanoTime()))).toUpperCase(Locale.ROOT));
        if (code.length() > 8) code = code.substring(0, 8);
        CoopSession session = new CoopSession(code, expeditionId, hostId);
        coopByCode.put(code, session);
        coopCodeByPlayer.put(hostId, code);
        return code;
    }

    public String joinCoopSession(UUID playerId, String code) {
        if (playerId == null || code == null) return "";
        CoopSession session = coopByCode.get(code.toUpperCase(Locale.ROOT));
        if (session == null || session.members.size() >= MAX_COOP_MEMBERS) return "";
        leaveCoopSession(playerId);
        session.members.add(playerId);
        session.contributions.putIfAbsent(playerId, 0);
        coopCodeByPlayer.put(playerId, session.code);
        return session.expeditionId;
    }

    public void leaveCoopSession(UUID playerId) {
        if (playerId == null) return;
        String code = coopCodeByPlayer.remove(playerId);
        if (code == null) return;
        CoopSession session = coopByCode.get(code);
        if (session != null) {
            session.members.remove(playerId);
            if (session.members.isEmpty()) coopByCode.remove(code);
        }
    }

    public CoopSession coopSessionFor(UUID playerId) {
        if (playerId == null) return null;
        String code = coopCodeByPlayer.get(playerId);
        return code == null ? null : coopByCode.get(code);
    }

    private void recordCoopContribution(UUID playerId, String expId) {
        CoopSession s = coopSessionFor(playerId);
        if (s != null && s.expeditionId.equals(expId)) {
            s.contributions.merge(playerId, 1, Integer::sum);
        }
    }

    private boolean isInCoopFor(UUID playerId, String expId) {
        CoopSession s = coopSessionFor(playerId);
        return s != null && s.expeditionId.equals(expId) && s.members.size() > 1;
    }

    private boolean hasContributedInCoop(UUID playerId, String expId) {
        CoopSession s = coopSessionFor(playerId);
        return s == null || !s.expeditionId.equals(expId) || s.contributions.getOrDefault(playerId, 0) > 0;
    }

    // -------------------------------------------------------------------------
    // Helpers: Rewards, Rank Up, Relics, Journal, Compact Snapshot
    // -------------------------------------------------------------------------

    private ActionResult applyReward(EchoesState state, Reward r, long now) {
        if (r == null) return new ActionResult(true, "claimed", 0, List.of(), "", "", false);
        if (r.researchXp() > 0) {
            addSpecialtyXp(state, r.specialty() == null || r.specialty().isBlank() ? "explorer" : r.specialty(), r.researchXp());
        }
        String relic = "";
        if (r.relicId() != null && !r.relicId().isBlank()) {
            grantRelic(state, r.relicId(), now);
            relic = r.relicId();
        }
        String cos = "";
        if (r.customizationId() != null && !r.customizationId().isBlank()) {
            state.unlockedCustomizations.add(r.customizationId());
            cos = r.customizationId();
        }
        boolean rankedUp = refreshRank(state, now);
        return new ActionResult(true, "claimed", r.cobbleDollars(), r.safeItems(), relic, cos, rankedUp);
    }

    private void addSpecialtyXp(EchoesState state, String specialtyId, int amount) {
        if (amount <= 0) return;
        state.specialtyXp.merge(specialtyId, amount, Integer::sum);
        state.researchXp += amount;
    }

    private boolean refreshRank(EchoesState state, long now) {
        RankDef computed = catalog.rankForXp(state.researchXp);
        if (computed.rank() > state.currentRank) {
            state.currentRank = computed.rank();
            if (computed.unlockCustomizationId() != null && !computed.unlockCustomizationId().isBlank()) {
                state.unlockedCustomizations.add(computed.unlockCustomizationId());
            }
            addJournal(state, "rank_" + computed.rank(), now, "rank", computed.icon(),
                "Ascenso de rango: " + computed.name().es(), "Rank Achieved: " + computed.name().en(),
                computed.perk().es(), computed.perk().en());
            return true;
        }
        return false;
    }

    private void grantRelic(EchoesState state, String relicId, long now) {
        if (state.relics.add(relicId)) {
            RelicDef def = catalog.relic(relicId);
            if (def != null) {
                addJournal(state, "relic_" + relicId, now, "relic", def.icon(),
                    "Reliquia hallada: " + def.name().es(), "Relic Recovered: " + def.name().en(),
                    def.provenance().es(), def.provenance().en());
            }
        }
    }

    private static void addJournal(EchoesState state, String id, long now, String category, String icon,
                                   String titleEs, String titleEn, String detailEs, String detailEn) {
        for (JournalEntry existing : state.journal) {
            if (existing.id().equals(id)) return;
        }
        state.journal.add(0, new JournalEntry(id, now, category, icon, titleEs, titleEn, detailEs, detailEn));
        while (state.journal.size() > MAX_JOURNAL_ENTRIES) {
            // Preserve favorited memories when trimming oldest un-favorited entries!
            int dropIdx = -1;
            for (int i = state.journal.size() - 1; i >= 0; i--) {
                if (!state.favoriteJournalIds.contains(state.journal.get(i).id())) {
                    dropIdx = i;
                    break;
                }
            }
            if (dropIdx < 0) break;
            state.journal.remove(dropIdx);
        }
    }

    private static void recordCompanionMilestone(EchoesState state, long now, String kind, String titleEs, String titleEn) {
        if (state.companionUuid.isBlank()) return;
        List<CompanionMemory> list = state.companionMemories.computeIfAbsent(state.companionUuid, k -> new ArrayList<>());
        list.add(0, new CompanionMemory(now, kind, titleEs, titleEn));
        while (list.size() > MAX_COMPANION_MEMORIES) list.remove(list.size() - 1);
    }

    private static String prettySpecies(String raw) {
        if (raw == null || raw.isBlank()) return "Pokémon";
        String s = raw.contains(":") ? raw.substring(raw.indexOf(':') + 1) : raw;
        return Character.toUpperCase(s.charAt(0)) + s.substring(1).replace('_', ' ');
    }

    public int unlockedStoryChapters(EchoesState state) {
        if (state == null) return 1;
        int unlocked = 0;
        for (StoryChapterDef ch : catalog.storyChapters()) {
            if (state.completedMysteries.size() >= ch.mysteriesRequired()
                && state.completedEchoes.size() >= ch.echoesRequired()) {
                unlocked++;
            }
        }
        return Math.max(1, unlocked);
    }

    // Compact network view DTO
    public record CompactSnapshot(
        int researchXp,
        int currentRank,
        List<Integer> claimedRanks,
        Map<String, Integer> specialtyXp,
        int uniqueBiomes,
        int uniqueScanned,
        int uniqueCaught,
        List<String> discoveredEchoes,
        List<String> completedEchoes,
        List<String> claimedEchoes,
        Map<String, Integer> echoStageIndex,
        Map<String, Integer> echoStageProgress,
        String activeExpeditionId,
        String activeExpeditionRoute,
        Map<String, Integer> expeditionStageIndex,
        Map<String, Integer> expeditionStageProgress,
        List<String> completedExpeditions,
        List<String> claimedExpeditions,
        List<String> solvedPuzzles,
        Map<String, Integer> puzzleHintsUsed,
        List<String> completedMysteries,
        List<String> claimedMysteries,
        Map<String, Integer> mysteryStageIndex,
        Map<String, Integer> mysteryStageProgress,
        List<String> relics,
        List<String> claimedRelicSets,
        String companionUuid,
        String companionSpecies,
        String companionName,
        List<String> companionTypes,
        String companionNature,
        int companionLevel,
        int companionFriendship,
        boolean companionShiny,
        int companionAdventures,
        List<CompanionMemory> activeCompanionMemories,
        List<PartySlotView> partySlots,
        List<JournalEntry> journal,
        List<String> favoriteJournalIds,
        List<String> unlockedCustomizations,
        String selectedFrame,
        String selectedBackdrop,
        String selectedEffect,
        String selectedSeal,
        boolean introDismissed,
        String trackedId,
        String coopCode,
        String coopExpeditionId,
        int coopMembers
    ) {}

    public CompactSnapshot compactSnapshot(UUID playerId, EchoesState state, List<PartySlotView> liveParty) {
        EchoesState s = state == null ? new EchoesState() : state;
        s.normalize();
        CoopSession coop = coopSessionFor(playerId);
        List<CompanionMemory> mems = s.companionUuid.isBlank() ? List.of()
            : List.copyOf(s.companionMemories.getOrDefault(s.companionUuid, List.of()));
        return new CompactSnapshot(
            s.researchXp, s.currentRank, List.copyOf(s.claimedRanks), Map.copyOf(s.specialtyXp),
            s.seenBiomes.size(), s.scannedSpecies.size(), s.caughtSpecies.size(),
            List.copyOf(s.discoveredEchoes), List.copyOf(s.completedEchoes), List.copyOf(s.claimedEchoes),
            Map.copyOf(s.echoStageIndex), Map.copyOf(s.echoStageProgress),
            s.activeExpeditionId, s.activeExpeditionRoute,
            Map.copyOf(s.expeditionStageIndex), Map.copyOf(s.expeditionStageProgress),
            List.copyOf(s.completedExpeditions), List.copyOf(s.claimedExpeditions),
            List.copyOf(s.solvedPuzzles), Map.copyOf(s.puzzleHintsUsed),
            List.copyOf(s.completedMysteries), List.copyOf(s.claimedMysteries),
            Map.copyOf(s.mysteryStageIndex), Map.copyOf(s.mysteryStageProgress),
            List.copyOf(s.relics), List.copyOf(s.claimedRelicSets),
            s.companionUuid, s.companionSpecies, s.companionName, List.copyOf(s.companionTypes),
            s.companionNature, s.companionLevel, s.companionFriendship, s.companionShiny, s.companionAdventures,
            mems, liveParty == null ? List.of() : List.copyOf(liveParty),
            List.copyOf(s.journal), List.copyOf(s.favoriteJournalIds),
            List.copyOf(s.unlockedCustomizations), s.selectedFrame, s.selectedBackdrop, s.selectedEffect, s.selectedSeal,
            s.introDismissed, s.trackedId,
            coop == null ? "" : coop.code, coop == null ? "" : coop.expeditionId, coop == null ? 0 : coop.members.size()
        );
    }
}
