package com.cobbleverse.challenges;

import com.google.gson.Gson;
import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Server-authoritative engine for Daily Quest 1.3.0 · Circuito Maestro (Master Circuit).
 *
 * Design guarantees:
 * - Weekly 3x3 board synchronized with the existing weekly cycle (Monday 17:00 UTC).
 * - 3 hand-reviewed templates (classic, precision, expedition) + optional single-biome variant.
 * - Never repeats the same template two consecutive weeks when >= 2 templates are enabled.
 * - Every template has a viable row without scanner (Capture) and a viable row without battle (Capture & Explore).
 * - 0 CD and 0 XP in 1.3.0; completely independent from Voluntary Challenges, Daily/Weekly quests, and POTD.
 * - 4 distinct finales (Pareja de hábitat, Tras la pista, Relevo, De desconocido a campeón) with exact UUID identity.
 * - 1 permanent Postcard per won week (deduplicated by world + cycle), automatic 9-tile Gold Border (before OR after win),
 *   4 permanent Specialty Ribbons, Circuit Master title on all 4 ribbons, and Personal Best tracking per finale variant.
 */
public final class MasterCircuit {
    public static final String TEMPLATE_CLASSIC = "classic";
    public static final String TEMPLATE_PRECISION = "precision";
    public static final String TEMPLATE_EXPEDITION = "expedition";
    public static final List<String> ALL_TEMPLATES = List.of(TEMPLATE_CLASSIC, TEMPLATE_PRECISION, TEMPLATE_EXPEDITION);

    public static final String FINALE_CAPTURE = "capture";
    public static final String FINALE_EXPLORE = "explore";
    public static final String FINALE_BATTLE = "battle";
    public static final String FINALE_MIXED = "mixed";
    public static final List<String> ALL_FINALES = List.of(FINALE_CAPTURE, FINALE_EXPLORE, FINALE_BATTLE, FINALE_MIXED);

    public static final String REQUIRED_BALL = "cobblemon:poke_ball";
    public static final int LEVEL_TOLERANCE = 5;
    private static final long MAX_CONFIG_BYTES = 1024L * 1024L;
    private static final int MAX_POSTCARDS = 104;
    private static final int MAX_MIXED_SCANNED = 64;
    private static final int MAX_EXPLORE_SPECIES = 48;

    /** The 8 valid lines of the 3x3 grid: 3 rows (capture, explore, battle), 3 columns (mixed), 2 diagonals (mixed). */
    public static final int[][] LINES = {
        { 0, 1, 2 }, // 0: Row 0 -> capture
        { 3, 4, 5 }, // 1: Row 1 -> explore
        { 6, 7, 8 }, // 2: Row 2 -> battle
        { 0, 3, 6 }, // 3: Col 0 -> mixed
        { 1, 4, 7 }, // 4: Col 1 -> mixed
        { 2, 5, 8 }, // 5: Col 2 -> mixed
        { 0, 4, 8 }, // 6: Main diagonal -> mixed
        { 2, 4, 6 }  // 7: Anti-diagonal -> mixed
    };

    public static final String[] LINE_FINALES = {
        FINALE_CAPTURE, FINALE_EXPLORE, FINALE_BATTLE,
        FINALE_MIXED, FINALE_MIXED, FINALE_MIXED, FINALE_MIXED, FINALE_MIXED
    };

    public enum TileKind {
        CATCH_DISTINCT_SPECIES("catch_distinct_species", "capture"),
        CATCH_BIOMES("catch_biomes", "capture"),
        CATCH_POKEBALL("catch_pokeball", "capture"),
        CATCH_SAME_SPECIES("catch_same_species", "capture"),
        SCAN_BIOMES("scan_biomes", "explore"),
        SCAN_DISTINCT_SPECIMENS("scan_distinct_specimens", "explore"),
        SCAN_DISTINCT_SPECIES("scan_distinct_species", "explore"),
        SCAN_SAME_SPECIES("scan_same_species", "explore"),
        WIN_BATTLES("win_battles", "battle"),
        WIN_DIFFERENT_FINISHERS("win_different_finishers", "battle"),
        WIN_NO_FAINTS("win_no_faints", "battle"),
        WIN_SUPER_EFFECTIVE("win_super_effective", "battle"),
        WIN_NO_SWITCH("win_no_switch", "battle");

        public final String key;
        public final String category;

        TileKind(String key, String category) {
            this.key = key;
            this.category = category;
        }
    }

    public record TileDef(int index, TileKind kind, int target) {}

    public enum ActionResult {
        OK,
        DISABLED,
        INVALID_ARGUMENT,
        WEEK_ALREADY_WON,
        FINALE_LOCKED,
        ALREADY_ACTIVE,
        NONE_ACTIVE,
        STALE_CYCLE
    }

    public record EventOutcome(
        boolean changed,
        boolean wonWeek,
        boolean goldBorderUpgraded,
        String newRibbon,
        boolean unlockedMasterTitle,
        String feedbackKey,
        String feedbackArg
    ) {
        static final EventOutcome NONE = new EventOutcome(false, false, false, "", false, "", "");
    }

    public static final class Config {
        Boolean enabled;
        List<String> enabled_templates;
        Boolean single_biome_mode;

        public static Config defaults() {
            Config c = new Config();
            c.enabled = Boolean.TRUE;
            c.enabled_templates = new ArrayList<>(ALL_TEMPLATES);
            c.single_biome_mode = Boolean.FALSE;
            return c;
        }

        public boolean isEnabled() {
            return enabled == null || enabled;
        }

        public boolean isSingleBiomeMode() {
            return single_biome_mode != null && single_biome_mode;
        }

        public List<String> enabledTemplates() {
            if (enabled_templates == null || enabled_templates.isEmpty()) return ALL_TEMPLATES;
            return List.copyOf(enabled_templates);
        }

        void validate() throws IOException {
            if (enabled_templates == null || enabled_templates.isEmpty()) {
                throw new IOException("circuito.json enabled_templates must contain at least one template");
            }
            List<String> clean = new ArrayList<>();
            for (String raw : enabled_templates) {
                if (raw == null) throw new IOException("circuito.json contains null template id");
                String norm = raw.trim().toLowerCase(Locale.ROOT);
                if (!ALL_TEMPLATES.contains(norm)) {
                    throw new IOException("circuito.json contains unknown template: " + raw);
                }
                if (!clean.contains(norm)) clean.add(norm);
            }
            if (clean.isEmpty()) {
                throw new IOException("circuito.json enabled_templates is empty");
            }
            this.enabled_templates = clean;
        }

        static Config loadOrDefault(Path path, Gson gson) {
            Config fallback = defaults();
            if (path == null) return fallback;
            if (!Files.exists(path)) {
                try {
                    AtomicStateFile.write(path, gson, fallback, MAX_CONFIG_BYTES);
                } catch (IOException exception) {
                    CobbleverseChallenges.LOGGER.warn("Could not write default circuito.json to {}; using in-memory defaults.", path, exception);
                }
                return fallback;
            }
            try {
                if (Files.size(path) > MAX_CONFIG_BYTES) {
                    throw new IOException("circuito.json exceeds 1 MiB safety limit");
                }
                Config loaded;
                try (Reader reader = Files.newBufferedReader(path, StandardCharsets.UTF_8)) {
                    loaded = gson.fromJson(reader, Config.class);
                }
                if (loaded == null) throw new IOException("circuito.json is empty");
                loaded.validate();
                return loaded;
            } catch (Exception exception) {
                // Never overwrite an invalid user config; warn and fall back cleanly.
                CobbleverseChallenges.LOGGER.warn(
                    "Invalid circuito.json at {}; keeping original file untouched and using defaults: {}",
                    path, exception.getMessage());
                return fallback;
            }
        }
    }

    /** World-scoped weekly board persisted in state.json so template changes apply on the next weekly cycle. */
    public static final class WorldBoard {
        String weeklyCycle = "";
        String templateId = TEMPLATE_CLASSIC;
        String previousTemplateId = "";
        boolean singleBiomeMode = false;

        public boolean isValidFor(String cycle) {
            return cycle != null && !cycle.isBlank()
                && cycle.equals(weeklyCycle)
                && templateId != null && ALL_TEMPLATES.contains(templateId);
        }

        public String templateId() {
            return templateId != null && ALL_TEMPLATES.contains(templateId) ? templateId : TEMPLATE_CLASSIC;
        }

        public boolean singleBiomeMode() {
            return singleBiomeMode;
        }
    }

    public static final class ScannedSpecimen {
        String uuid = "";
        String species = "";
        String form = "";
        boolean shiny;
        String biome = "";

        ScannedSpecimen() {}

        ScannedSpecimen(String uuid, String species, String form, boolean shiny, String biome) {
            this.uuid = uuid == null ? "" : uuid;
            this.species = species == null ? "" : species;
            this.form = form == null ? "" : form;
            this.shiny = shiny;
            this.biome = biome == null ? "" : biome;
        }
    }

    public record Postcard(
        String id,
        String worldKey,
        String weeklyCycle,
        String templateId,
        boolean singleBiomeMode,
        String finaleId,
        int lineIndex,
        boolean goldBorder,
        String primarySpecies,
        String primaryForm,
        boolean primaryShiny,
        String secondarySpecies,
        String secondaryForm,
        boolean secondaryShiny,
        String biome,
        String wonAt,
        int failedAttempts
    ) {
        Postcard withGoldBorder() {
            return new Postcard(id, worldKey, weeklyCycle, templateId, singleBiomeMode, finaleId, lineIndex,
                true, primarySpecies, primaryForm, primaryShiny, secondarySpecies, secondaryForm, secondaryShiny,
                biome, wonAt, failedAttempts);
        }

        boolean isValid() {
            return id != null && !id.isBlank()
                && weeklyCycle != null && !weeklyCycle.isBlank()
                && finaleId != null && ALL_FINALES.contains(finaleId);
        }
    }

    /** Per-player persisted state inside state.json. Transient weekly fields reset cleanly on weekly rollover. */
    public static final class PlayerState {
        // Weekly transient state
        String weeklyCycle = "";
        int pinnedLine = -1; // -1 = none, 0..7 = line index
        int[] tileProgress = new int[9];
        Map<String, Set<String>> tileSets = new HashMap<>(); // "t0", "t1", ...
        Map<String, Map<String, Set<String>>> tileGroupedSets = new HashMap<>(); // "t2" -> species -> set of uuids
        Set<String> seenEvents = new HashSet<>();

        String activeFinale = "";
        int activeLine = -1;
        boolean weekWon = false;
        String wonFinale = "";
        int wonLine = -1;
        int finaleFailedAttempts = 0;

        // Capture finale ("Pareja de hábitat")
        String captureBiome = "";
        String captureFirstSpecies = "";
        String captureFirstForm = "";
        boolean captureFirstShiny = false;

        // Explore finale ("Tras la pista")
        Map<String, List<ScannedSpecimen>> exploreClues = new LinkedHashMap<>();

        // Battle finale ("Relevo")
        int relayWins = 0;
        String relayFirstUuid = "";
        String relayFirstSpecies = "";
        String relayFirstForm = "";
        boolean relayFirstShiny = false;

        // Mixed finale ("De desconocido a campeón")
        Map<String, ScannedSpecimen> mixedScanned = new LinkedHashMap<>();
        String mixedCompanionUuid = "";
        String mixedCompanionSpecies = "";
        String mixedCompanionForm = "";
        boolean mixedCompanionShiny = false;
        String mixedOriginBiome = "";

        String lastFeedbackKey = "";
        String lastFeedbackArg = "";

        // Permanent across weeks (never reset on rotation!)
        Set<String> ribbons = new LinkedHashSet<>();
        boolean circuitMasterTitle = false;
        List<Postcard> postcards = new ArrayList<>();
        Set<String> wonWeeks = new HashSet<>();
        String featuredPostcardId = "";
        Map<String, Integer> personalBest = new HashMap<>(); // finaleId + ":" + mode -> min failedAttempts

        void ensureCollections() {
            if (weeklyCycle == null) weeklyCycle = "";
            if (tileProgress == null || tileProgress.length != 9) tileProgress = new int[9];
            if (tileSets == null) tileSets = new HashMap<>();
            if (tileGroupedSets == null) tileGroupedSets = new HashMap<>();
            if (seenEvents == null) seenEvents = new HashSet<>();
            if (activeFinale == null) activeFinale = "";
            if (wonFinale == null) wonFinale = "";
            if (captureBiome == null) captureBiome = "";
            if (captureFirstSpecies == null) captureFirstSpecies = "";
            if (captureFirstForm == null) captureFirstForm = "";
            if (exploreClues == null) exploreClues = new LinkedHashMap<>();
            if (relayFirstUuid == null) relayFirstUuid = "";
            if (relayFirstSpecies == null) relayFirstSpecies = "";
            if (relayFirstForm == null) relayFirstForm = "";
            if (mixedScanned == null) mixedScanned = new LinkedHashMap<>();
            if (mixedCompanionUuid == null) mixedCompanionUuid = "";
            if (mixedCompanionSpecies == null) mixedCompanionSpecies = "";
            if (mixedCompanionForm == null) mixedCompanionForm = "";
            if (mixedOriginBiome == null) mixedOriginBiome = "";
            if (lastFeedbackKey == null) lastFeedbackKey = "";
            if (lastFeedbackArg == null) lastFeedbackArg = "";
            if (ribbons == null) ribbons = new LinkedHashSet<>();
            if (postcards == null) postcards = new ArrayList<>();
            if (wonWeeks == null) wonWeeks = new HashSet<>();
            if (featuredPostcardId == null) featuredPostcardId = "";
            if (personalBest == null) personalBest = new HashMap<>();
            ribbons.removeIf(r -> r == null || !ALL_FINALES.contains(r));
            postcards.removeIf(p -> p == null || !p.isValid());
            if (ribbons.containsAll(ALL_FINALES)) {
                circuitMasterTitle = true;
            }
            if (pinnedLine < -1 || pinnedLine >= LINES.length) pinnedLine = -1;
            if (!activeFinale.isEmpty() && !ALL_FINALES.contains(activeFinale)) {
                clearActiveFinale();
            }
        }

        boolean normalize(String currentWeeklyCycle) {
            ensureCollections();
            boolean changed = false;
            if (currentWeeklyCycle != null && !currentWeeklyCycle.isBlank() && !currentWeeklyCycle.equals(weeklyCycle)) {
                weeklyCycle = currentWeeklyCycle;
                pinnedLine = -1;
                tileProgress = new int[9];
                tileSets.clear();
                tileGroupedSets.clear();
                seenEvents.clear();
                clearActiveFinale();
                weekWon = false;
                wonFinale = "";
                wonLine = -1;
                lastFeedbackKey = "";
                lastFeedbackArg = "";
                changed = true;
            }
            return changed;
        }

        void clearActiveFinale() {
            activeFinale = "";
            activeLine = -1;
            finaleFailedAttempts = 0;
            clearFinaleProgressFields();
        }

        void clearFinaleProgressFields() {
            captureBiome = "";
            captureFirstSpecies = "";
            captureFirstForm = "";
            captureFirstShiny = false;
            if (exploreClues != null) exploreClues.clear();
            relayWins = 0;
            relayFirstUuid = "";
            relayFirstSpecies = "";
            relayFirstForm = "";
            relayFirstShiny = false;
            if (mixedScanned != null) mixedScanned.clear();
            mixedCompanionUuid = "";
            mixedCompanionSpecies = "";
            mixedCompanionForm = "";
            mixedCompanionShiny = false;
            mixedOriginBiome = "";
        }

        boolean resetRelaySeries() {
            if (!FINALE_BATTLE.equals(activeFinale) || weekWon) return false;
            boolean had = relayWins > 0 || !relayFirstUuid.isEmpty();
            relayWins = 0;
            relayFirstUuid = "";
            relayFirstSpecies = "";
            relayFirstForm = "";
            relayFirstShiny = false;
            finaleFailedAttempts++;
            return had;
        }
    }

    /** Transient non-PvP battle metadata tracked in memory so world-exit/disconnect mid-battle resets Relay only. */
    public static final class ActiveBattle {
        final String battleId;
        final int playerMaxLevel;
        final int opponentMaxLevel;
        boolean anyOwnFaint;

        public ActiveBattle(String battleId, int playerMaxLevel, int opponentMaxLevel) {
            this.battleId = battleId == null ? "" : battleId;
            this.playerMaxLevel = Math.max(1, playerMaxLevel);
            this.opponentMaxLevel = Math.max(1, opponentMaxLevel);
            this.anyOwnFaint = false;
        }
    }

    public record TileView(int index, String kind, String category, int progress, int target, boolean completed) {}

    public record FinaleView(
        String id,
        boolean unlocked,
        boolean active,
        boolean wonThisWeek,
        boolean ribbonEarned,
        int stage,
        int maxStages,
        String detailA,
        String detailB,
        String companionSpecies,
        String companionForm,
        boolean companionShiny,
        int personalBestFails
    ) {}

    public record View(
        boolean enabled,
        String weeklyCycle,
        String templateId,
        boolean singleBiomeMode,
        int pinnedLine,
        int completedTiles,
        boolean allNineComplete,
        boolean weekWon,
        String wonFinale,
        int wonLine,
        String activeFinale,
        int activeLine,
        int minOpponentLevel,
        String lastFeedbackKey,
        String lastFeedbackArg,
        List<TileView> tiles,
        List<Integer> completedLines,
        List<FinaleView> finales,
        List<String> ribbons,
        boolean circuitMasterTitle,
        String featuredPostcardId,
        List<Postcard> postcards
    ) {}

    private final Map<UUID, ActiveBattle> activeBattles = new HashMap<>();

    public void clearTransientBattles() {
        activeBattles.clear();
    }

    public ActiveBattle activeBattle(UUID playerId) {
        return playerId == null ? null : activeBattles.get(playerId);
    }

    public static boolean isValidTemplate(String id) {
        return id != null && ALL_TEMPLATES.contains(id);
    }

    public static boolean isValidFinale(String id) {
        return id != null && ALL_FINALES.contains(id);
    }

    /** Selects or updates the world's weekly board. Template changes apply ONLY when the weekly cycle rotates. */
    public static WorldBoard ensureWorldBoard(WorldBoard current, Config config, String weeklyCycle, String worldSalt) {
        Config cfg = config == null ? Config.defaults() : config;
        String cycle = weeklyCycle == null ? "" : weeklyCycle;
        if (cycle.isBlank()) {
            return current != null ? current : new WorldBoard();
        }
        if (current != null && current.isValidFor(cycle)) {
            // Keep active board template stable mid-week! Single-biome mode can apply only if board wasn't set or keep board consistent.
            // Spec: "Los cambios de plantilla entran el próximo ciclo."
            return current;
        }
        String previous = current == null ? "" : current.templateId();
        String chosen = selectTemplate(cycle, cfg.enabledTemplates(), previous, worldSalt);
        WorldBoard next = new WorldBoard();
        next.weeklyCycle = cycle;
        next.templateId = chosen;
        next.previousTemplateId = previous;
        next.singleBiomeMode = cfg.isSingleBiomeMode();
        return next;
    }

    /** Deterministic weekly template choice that never repeats previousTemplate when >= 2 templates are enabled. */
    public static String selectTemplate(String weeklyCycle, List<String> enabledTemplates,
                                        String previousTemplate, String worldSalt) {
        List<String> pool = (enabledTemplates == null || enabledTemplates.isEmpty())
            ? ALL_TEMPLATES
            : enabledTemplates.stream().filter(ALL_TEMPLATES::contains).distinct().toList();
        if (pool.isEmpty()) pool = ALL_TEMPLATES;
        if (pool.size() == 1) return pool.getFirst();
        List<String> candidates = pool;
        if (previousTemplate != null && !previousTemplate.isBlank()) {
            List<String> filtered = pool.stream().filter(t -> !t.equals(previousTemplate)).toList();
            if (!filtered.isEmpty()) candidates = filtered;
        }
        String seed = (worldSalt == null ? "world" : worldSalt) + "|circuit|" + (weeklyCycle == null ? "" : weeklyCycle);
        int hash = 17;
        for (int i = 0; i < seed.length(); i++) {
            hash = 31 * hash + seed.charAt(i);
        }
        int idx = Math.floorMod(hash, candidates.size());
        return candidates.get(idx);
    }

    /** Returns the exact 9 TileDefs for a given template and single-biome setting. */
    public static List<TileDef> tilesFor(String templateId, boolean singleBiomeMode) {
        String tpl = isValidTemplate(templateId) ? templateId : TEMPLATE_CLASSIC;
        TileDef t0 = new TileDef(0, TileKind.CATCH_DISTINCT_SPECIES, 2);
        TileDef t1 = singleBiomeMode
            ? new TileDef(1, TileKind.CATCH_DISTINCT_SPECIES, 3)
            : new TileDef(1, TileKind.CATCH_BIOMES, 2);
        TileDef t2 = TEMPLATE_PRECISION.equals(tpl)
            ? new TileDef(2, TileKind.CATCH_SAME_SPECIES, 2)
            : new TileDef(2, TileKind.CATCH_POKEBALL, 1);

        TileDef t3 = singleBiomeMode
            ? new TileDef(3, TileKind.SCAN_DISTINCT_SPECIMENS, 4)
            : new TileDef(3, TileKind.SCAN_BIOMES, TEMPLATE_EXPEDITION.equals(tpl) ? 3 : 2);
        TileDef t4 = new TileDef(4, TileKind.SCAN_DISTINCT_SPECIES, 3);
        TileDef t5 = new TileDef(5, TileKind.SCAN_SAME_SPECIES, 2);

        TileDef t6 = TEMPLATE_EXPEDITION.equals(tpl)
            ? new TileDef(6, TileKind.WIN_DIFFERENT_FINISHERS, 2)
            : new TileDef(6, TileKind.WIN_BATTLES, 2);
        TileDef t7 = new TileDef(7, TileKind.WIN_NO_FAINTS, 1);
        TileDef t8 = TEMPLATE_PRECISION.equals(tpl)
            ? new TileDef(8, TileKind.WIN_NO_SWITCH, 1)
            : new TileDef(8, TileKind.WIN_SUPER_EFFECTIVE, 1);

        return List.of(t0, t1, t2, t3, t4, t5, t6, t7, t8);
    }

    public static List<Integer> completedLines(PlayerState state, WorldBoard board) {
        if (state == null || board == null) return List.of();
        state.ensureCollections();
        List<TileDef> defs = tilesFor(board.templateId(), board.singleBiomeMode());
        List<Integer> out = new ArrayList<>();
        for (int lineIdx = 0; lineIdx < LINES.length; lineIdx++) {
            int[] cells = LINES[lineIdx];
            if (isTileDone(state, defs.get(cells[0]))
                && isTileDone(state, defs.get(cells[1]))
                && isTileDone(state, defs.get(cells[2]))) {
                out.add(lineIdx);
            }
        }
        return List.copyOf(out);
    }

    public static Set<String> unlockedFinales(PlayerState state, WorldBoard board) {
        Set<String> out = new LinkedHashSet<>();
        for (int lineIdx : completedLines(state, board)) {
            out.add(LINE_FINALES[lineIdx]);
        }
        return out;
    }

    public static int completedTileCount(PlayerState state, WorldBoard board) {
        if (state == null || board == null) return 0;
        state.ensureCollections();
        List<TileDef> defs = tilesFor(board.templateId(), board.singleBiomeMode());
        int count = 0;
        for (TileDef def : defs) {
            if (isTileDone(state, def)) count++;
        }
        return count;
    }

    private static boolean isTileDone(PlayerState state, TileDef def) {
        return state.tileProgress[def.index()] >= def.target();
    }

    // ─────────────────────────────────────────────────────────────────────
    // Player-initiated actions (validated server-side)
    // ─────────────────────────────────────────────────────────────────────

    public ActionResult setPinnedLine(PlayerState state, Config config, String weeklyCycle, int lineIndex) {
        Config cfg = config == null ? Config.defaults() : config;
        if (!cfg.isEnabled()) return ActionResult.DISABLED;
        if (lineIndex < -1 || lineIndex >= LINES.length) return ActionResult.INVALID_ARGUMENT;
        state.normalize(weeklyCycle);
        state.pinnedLine = lineIndex;
        return ActionResult.OK;
    }

    public ActionResult startOrSwitchFinale(UUID playerId, PlayerState state, WorldBoard board, Config config,
                                            String weeklyCycle, String finaleId) {
        Config cfg = config == null ? Config.defaults() : config;
        if (!cfg.isEnabled()) return ActionResult.DISABLED;
        if (!isValidFinale(finaleId)) return ActionResult.INVALID_ARGUMENT;
        if (board == null || !board.isValidFor(weeklyCycle)) return ActionResult.STALE_CYCLE;
        state.normalize(weeklyCycle);
        if (state.weekWon) return ActionResult.WEEK_ALREADY_WON;
        List<Integer> lines = completedLines(state, board);
        int matchingLine = -1;
        for (int idx : lines) {
            if (LINE_FINALES[idx].equals(finaleId)) {
                matchingLine = idx;
                break;
            }
        }
        if (matchingLine < 0) return ActionResult.FINALE_LOCKED;
        if (finaleId.equals(state.activeFinale)) return ActionResult.ALREADY_ACTIVE;

        // Switching resets ONLY the active finale (never the 9 tiles!). Prior events never resolve new stages.
        state.clearActiveFinale();
        state.activeFinale = finaleId;
        state.activeLine = matchingLine;
        state.lastFeedbackKey = "";
        state.lastFeedbackArg = "";
        if (playerId != null) activeBattles.remove(playerId);
        return ActionResult.OK;
    }

    public ActionResult restartActiveFinale(UUID playerId, PlayerState state, Config config, String weeklyCycle) {
        Config cfg = config == null ? Config.defaults() : config;
        if (!cfg.isEnabled()) return ActionResult.DISABLED;
        state.normalize(weeklyCycle);
        if (state.weekWon) return ActionResult.WEEK_ALREADY_WON;
        if (state.activeFinale.isEmpty()) return ActionResult.NONE_ACTIVE;
        state.clearFinaleProgressFields();
        state.finaleFailedAttempts = 0;
        state.lastFeedbackKey = "";
        state.lastFeedbackArg = "";
        if (playerId != null) activeBattles.remove(playerId);
        return ActionResult.OK;
    }

    public ActionResult setFeaturedPostcard(PlayerState state, String postcardId) {
        if (state == null) return ActionResult.INVALID_ARGUMENT;
        state.ensureCollections();
        if (postcardId == null || postcardId.isBlank()) {
            state.featuredPostcardId = "";
            return ActionResult.OK;
        }
        for (Postcard p : state.postcards) {
            if (p.id().equals(postcardId)) {
                state.featuredPostcardId = postcardId;
                return ActionResult.OK;
            }
        }
        return ActionResult.INVALID_ARGUMENT;
    }

    // ─────────────────────────────────────────────────────────────────────
    // Game event hooks
    // ─────────────────────────────────────────────────────────────────────

    /** Records a wild Pokémon scan (only wild, unowned specimens). */
    public EventOutcome onScan(PlayerState state, WorldBoard board, Config config, String worldKey,
                               String pokemonUuid, String speciesId, String form, boolean shiny,
                               String biome, Instant now) {
        Config cfg = config == null ? Config.defaults() : config;
        if (!cfg.isEnabled() || state == null || board == null || board.weeklyCycle.isBlank()) {
            return EventOutcome.NONE;
        }
        if (pokemonUuid == null || pokemonUuid.isBlank() || speciesId == null || speciesId.isBlank()) {
            return EventOutcome.NONE;
        }
        state.normalize(board.weeklyCycle);
        String normUuid = pokemonUuid.trim();
        String normSpecies = speciesId.trim().toLowerCase(Locale.ROOT);
        String normForm = form == null ? "" : form.trim().toLowerCase(Locale.ROOT);
        String normBiome = biome == null ? "" : biome.trim().toLowerCase(Locale.ROOT);

        boolean changed = false;
        String fbKey = "";
        String fbArg = "";

        // 1. Update compatible tiles (deduplicated per specimen UUID so rescanning the same specimen gives NO extra credit)
        List<TileDef> defs = tilesFor(board.templateId(), board.singleBiomeMode());
        for (TileDef def : defs) {
            if (isTileDone(state, def)) continue;
            switch (def.kind()) {
                case SCAN_BIOMES -> {
                    if (!normBiome.isEmpty()) {
                        Set<String> set = state.tileSets.computeIfAbsent("t" + def.index(), k -> new LinkedHashSet<>());
                        if (set.add(normBiome)) {
                            state.tileProgress[def.index()] = Math.min(def.target(), set.size());
                            changed = true;
                        }
                    }
                }
                case SCAN_DISTINCT_SPECIMENS -> {
                    Set<String> set = state.tileSets.computeIfAbsent("t" + def.index(), k -> new LinkedHashSet<>());
                    if (set.add(normUuid)) {
                        state.tileProgress[def.index()] = Math.min(def.target(), set.size());
                        changed = true;
                    }
                }
                case SCAN_DISTINCT_SPECIES -> {
                    Set<String> set = state.tileSets.computeIfAbsent("t" + def.index(), k -> new LinkedHashSet<>());
                    if (set.add(normSpecies)) {
                        state.tileProgress[def.index()] = Math.min(def.target(), set.size());
                        changed = true;
                    }
                }
                case SCAN_SAME_SPECIES -> {
                    Map<String, Set<String>> grouped = state.tileGroupedSets.computeIfAbsent("t" + def.index(), k -> new HashMap<>());
                    Set<String> uuids = grouped.computeIfAbsent(normSpecies, k -> new LinkedHashSet<>());
                    if (uuids.add(normUuid)) {
                        int best = grouped.values().stream().mapToInt(Set::size).max().orElse(0);
                        int next = Math.min(def.target(), best);
                        if (next != state.tileProgress[def.index()]) {
                            state.tileProgress[def.index()] = next;
                        }
                        changed = true;
                    }
                }
                default -> {}
            }
        }

        // 2. Check active finale progress (Explore or Mixed Stage 0->1)
        boolean wonWeek = false;
        String newRibbon = "";
        boolean unlockedMaster = false;

        if (!state.weekWon && FINALE_EXPLORE.equals(state.activeFinale)) {
            List<ScannedSpecimen> clues = state.exploreClues.computeIfAbsent(normSpecies, k -> new ArrayList<>());
            boolean duplicateSpecimen = clues.stream().anyMatch(c -> normUuid.equals(c.uuid));
            if (duplicateSpecimen) {
                fbKey = "circuit_fb_explore_duplicate";
                changed |= setFeedback(state, fbKey, "");
            } else if (board.singleBiomeMode()) {
                clues.add(new ScannedSpecimen(normUuid, normSpecies, normForm, shiny, normBiome));
                trimExploreMap(state);
                changed = true;
                clearFeedback(state);
                if (clues.size() >= 3) {
                    ScannedSpecimen first = clues.get(0);
                    WinResult wr = completeWeek(state, board, worldKey, FINALE_EXPLORE,
                        normSpecies, normForm, shiny, "", "", false,
                        !normBiome.isEmpty() ? normBiome : first.biome, now);
                    wonWeek = wr.won;
                    newRibbon = wr.newRibbon;
                    unlockedMaster = wr.unlockedMaster;
                }
            } else {
                if (!normBiome.isEmpty()) {
                    boolean sameBiome = clues.stream().anyMatch(c -> normBiome.equals(c.biome));
                    if (sameBiome) {
                        fbKey = "circuit_fb_explore_same_biome";
                        changed |= setFeedback(state, fbKey, "");
                    } else {
                        clues.add(new ScannedSpecimen(normUuid, normSpecies, normForm, shiny, normBiome));
                        trimExploreMap(state);
                        changed = true;
                        clearFeedback(state);
                        if (clues.size() >= 2) {
                            ScannedSpecimen first = clues.get(0);
                            WinResult wr = completeWeek(state, board, worldKey, FINALE_EXPLORE,
                                normSpecies, normForm, shiny, "", "", false,
                                first.biome + " -> " + normBiome, now);
                            wonWeek = wr.won;
                            newRibbon = wr.newRibbon;
                            unlockedMaster = wr.unlockedMaster;
                        }
                    }
                }
            }
        } else if (!state.weekWon && FINALE_MIXED.equals(state.activeFinale) && state.mixedCompanionUuid.isEmpty()) {
            if (!state.mixedScanned.containsKey(normUuid)) {
                state.mixedScanned.put(normUuid, new ScannedSpecimen(normUuid, normSpecies, normForm, shiny, normBiome));
                while (state.mixedScanned.size() > MAX_MIXED_SCANNED) {
                    String oldest = state.mixedScanned.keySet().iterator().next();
                    state.mixedScanned.remove(oldest);
                }
                clearFeedback(state);
                changed = true;
            }
        }

        boolean goldUpgraded = checkGoldBorderUpgrade(state, board);
        changed |= goldUpgraded;
        return new EventOutcome(changed, wonWeek, goldUpgraded, newRibbon, unlockedMaster, fbKey, fbArg);
    }

    /** Records a wild Pokémon capture (only wild captures, never trades or eggs). */
    public EventOutcome onCapture(PlayerState state, WorldBoard board, Config config, String worldKey,
                                  String pokemonUuid, String speciesId, String form, boolean shiny,
                                  String biome, String pokeBallId, Instant now) {
        Config cfg = config == null ? Config.defaults() : config;
        if (!cfg.isEnabled() || state == null || board == null || board.weeklyCycle.isBlank()) {
            return EventOutcome.NONE;
        }
        if (pokemonUuid == null || pokemonUuid.isBlank() || speciesId == null || speciesId.isBlank()) {
            return EventOutcome.NONE;
        }
        state.normalize(board.weeklyCycle);
        String normUuid = pokemonUuid.trim();
        String normSpecies = speciesId.trim().toLowerCase(Locale.ROOT);
        String normForm = form == null ? "" : form.trim().toLowerCase(Locale.ROOT);
        String normBiome = biome == null ? "" : biome.trim().toLowerCase(Locale.ROOT);
        String normBall = pokeBallId == null ? "" : pokeBallId.trim().toLowerCase(Locale.ROOT);

        String eventKey = "cap:" + normUuid;
        if (!state.seenEvents.add(eventKey)) {
            return EventOutcome.NONE;
        }

        boolean changed = false;
        String fbKey = "";
        String fbArg = "";

        // 1. Update compatible Capture tiles
        List<TileDef> defs = tilesFor(board.templateId(), board.singleBiomeMode());
        for (TileDef def : defs) {
            if (isTileDone(state, def)) continue;
            switch (def.kind()) {
                case CATCH_DISTINCT_SPECIES -> {
                    Set<String> set = state.tileSets.computeIfAbsent("t" + def.index(), k -> new LinkedHashSet<>());
                    if (set.add(normSpecies)) {
                        state.tileProgress[def.index()] = Math.min(def.target(), set.size());
                        changed = true;
                    }
                }
                case CATCH_BIOMES -> {
                    if (!normBiome.isEmpty()) {
                        Set<String> set = state.tileSets.computeIfAbsent("t" + def.index(), k -> new LinkedHashSet<>());
                        if (set.add(normBiome)) {
                            state.tileProgress[def.index()] = Math.min(def.target(), set.size());
                            changed = true;
                        }
                    }
                }
                case CATCH_POKEBALL -> {
                    if (REQUIRED_BALL.equals(normBall)) {
                        state.tileProgress[def.index()] = def.target();
                        changed = true;
                    }
                }
                case CATCH_SAME_SPECIES -> {
                    Map<String, Set<String>> grouped = state.tileGroupedSets.computeIfAbsent("t" + def.index(), k -> new HashMap<>());
                    Set<String> uuids = grouped.computeIfAbsent(normSpecies, k -> new LinkedHashSet<>());
                    if (uuids.add(normUuid)) {
                        int best = grouped.values().stream().mapToInt(Set::size).max().orElse(0);
                        int next = Math.min(def.target(), best);
                        if (next != state.tileProgress[def.index()]) {
                            state.tileProgress[def.index()] = next;
                        }
                        changed = true;
                    }
                }
                default -> {}
            }
        }

        // 2. Active finale: Capture ("Pareja de hábitat") or Mixed Stage 1->2 ("De desconocido a campeón")
        boolean wonWeek = false;
        String newRibbon = "";
        boolean unlockedMaster = false;

        if (!state.weekWon && FINALE_CAPTURE.equals(state.activeFinale)) {
            if (!REQUIRED_BALL.equals(normBall)) {
                fbKey = "circuit_fb_capture_ball";
                changed |= setFeedback(state, fbKey, "");
            } else if (normBiome.isEmpty()) {
                fbKey = "circuit_fb_capture_biome";
                changed |= setFeedback(state, fbKey, "");
            } else if (state.captureBiome.isEmpty()) {
                state.captureBiome = normBiome;
                state.captureFirstSpecies = normSpecies;
                state.captureFirstForm = normForm;
                state.captureFirstShiny = shiny;
                clearFeedback(state);
                changed = true;
            } else if (!state.captureBiome.equals(normBiome)) {
                // Outside locked biome: ignored without resetting progress.
                fbKey = "circuit_fb_capture_wrong_biome";
                fbArg = state.captureBiome;
                changed |= setFeedback(state, fbKey, fbArg);
            } else if (state.captureFirstSpecies.equals(normSpecies)) {
                fbKey = "circuit_fb_capture_same_species";
                changed |= setFeedback(state, fbKey, "");
            } else {
                clearFeedback(state);
                WinResult wr = completeWeek(state, board, worldKey, FINALE_CAPTURE,
                    state.captureFirstSpecies, state.captureFirstForm, state.captureFirstShiny,
                    normSpecies, normForm, shiny, state.captureBiome, now);
                wonWeek = wr.won;
                newRibbon = wr.newRibbon;
                unlockedMaster = wr.unlockedMaster;
                changed = true;
            }
        } else if (!state.weekWon && FINALE_MIXED.equals(state.activeFinale) && state.mixedCompanionUuid.isEmpty()) {
            ScannedSpecimen scanned = state.mixedScanned.get(normUuid);
            if (scanned != null) {
                state.mixedCompanionUuid = normUuid;
                state.mixedCompanionSpecies = normSpecies;
                state.mixedCompanionForm = normForm;
                state.mixedCompanionShiny = shiny;
                state.mixedOriginBiome = !scanned.biome.isEmpty() ? scanned.biome : normBiome;
                state.mixedScanned.clear();
                clearFeedback(state);
                changed = true;
            } else if (!state.mixedScanned.isEmpty()) {
                // Distinguish another individual even of the same species!
                fbKey = "circuit_fb_mixed_wrong_specimen";
                changed |= setFeedback(state, fbKey, "");
            }
        }

        boolean goldUpgraded = checkGoldBorderUpgrade(state, board);
        changed |= goldUpgraded;
        return new EventOutcome(changed, wonWeek, goldUpgraded, newRibbon, unlockedMaster, fbKey, fbArg);
    }

    /** Updates tracked Mixed Finale companion species/form on evolution while preserving exact UUID identity. */
    public boolean onEvolution(PlayerState state, String weeklyCycle, String pokemonUuid,
                               String newSpeciesId, String newForm, boolean shiny) {
        if (state == null || pokemonUuid == null || pokemonUuid.isBlank()) return false;
        state.normalize(weeklyCycle);
        if (!FINALE_MIXED.equals(state.activeFinale) || state.weekWon) return false;
        if (!pokemonUuid.trim().equals(state.mixedCompanionUuid)) return false;
        if (newSpeciesId != null && !newSpeciesId.isBlank()) {
            state.mixedCompanionSpecies = newSpeciesId.trim().toLowerCase(Locale.ROOT);
        }
        state.mixedCompanionForm = newForm == null ? "" : newForm.trim().toLowerCase(Locale.ROOT);
        state.mixedCompanionShiny = shiny;
        return true;
    }

    public void onBattleStart(UUID playerId, boolean isPvP, ActiveBattle battle) {
        if (playerId == null || isPvP || battle == null) return;
        activeBattles.put(playerId, battle);
    }

    public EventOutcome onOwnFaint(UUID playerId, PlayerState state, Config config, String weeklyCycle,
                                   String battleId, boolean isPvP) {
        if (playerId == null || isPvP) return EventOutcome.NONE;
        Config cfg = config == null ? Config.defaults() : config;
        if (!cfg.isEnabled() || state == null) return EventOutcome.NONE;
        state.normalize(weeklyCycle);
        ActiveBattle current = activeBattles.get(playerId);
        if (current != null && (battleId == null || battleId.isBlank() || current.battleId.equals(battleId))) {
            current.anyOwnFaint = true;
        }
        if (FINALE_BATTLE.equals(state.activeFinale) && !state.weekWon) {
            boolean had = state.resetRelaySeries();
            boolean fb = setFeedback(state, "circuit_fb_relay_faint", "");
            if (had || fb) {
                return new EventOutcome(true, false, false, "", false, "circuit_fb_relay_faint", "");
            }
        }
        return EventOutcome.NONE;
    }

    /**
     * Evaluates a valid wild or NPC victory (never PvP, never wild capture).
     * Verifies level floor (oppMax >= playerMax - 5), exact finisher UUID, and rejects ambiguous/passive KOs
     * without wiping player progress.
     */
    public EventOutcome onBattleVictory(UUID playerId, PlayerState state, WorldBoard board, Config config,
                                        String worldKey, String battleId, boolean isPvP, boolean wasWildCapture,
                                        int fallbackPlayerMaxLevel, int fallbackOpponentMaxLevel,
                                        boolean anyPartyMemberCurrentlyFainted, boolean superEffectiveKo,
                                        boolean switchedInBattle, boolean passiveKo,
                                        String verifiedFinisherUuid, String finisherSpecies,
                                        String finisherForm, boolean finisherShiny, Instant now) {
        ActiveBattle tracked = playerId == null ? null : activeBattles.remove(playerId);
        if (isPvP || wasWildCapture) return EventOutcome.NONE;
        Config cfg = config == null ? Config.defaults() : config;
        if (!cfg.isEnabled() || state == null || board == null || board.weeklyCycle.isBlank()) {
            return EventOutcome.NONE;
        }
        state.normalize(board.weeklyCycle);

        String dedupeKey = (battleId == null || battleId.isBlank()) ? null : "win:" + battleId;
        if (dedupeKey != null && !state.seenEvents.add(dedupeKey)) {
            return EventOutcome.NONE;
        }

        int playerMax = tracked != null ? Math.max(tracked.playerMaxLevel, fallbackPlayerMaxLevel) : Math.max(1, fallbackPlayerMaxLevel);
        int oppMax = tracked != null ? Math.max(tracked.opponentMaxLevel, fallbackOpponentMaxLevel) : Math.max(1, fallbackOpponentMaxLevel);
        int minRequired = Math.max(1, playerMax - LEVEL_TOLERANCE);
        boolean anyOwnFaint = (tracked != null && tracked.anyOwnFaint) || anyPartyMemberCurrentlyFainted;
        String cleanFinisherUuid = verifiedFinisherUuid == null ? "" : verifiedFinisherUuid.trim();
        String cleanFinisherSpecies = finisherSpecies == null ? "" : finisherSpecies.trim().toLowerCase(Locale.ROOT);
        String cleanFinisherForm = finisherForm == null ? "" : finisherForm.trim().toLowerCase(Locale.ROOT);
        boolean finisherIdentified = !passiveKo && !cleanFinisherUuid.isEmpty();

        if (oppMax < minRequired) {
            String fbArg = Integer.toString(minRequired);
            boolean fb = setFeedback(state, "circuit_fb_low_level", fbArg);
            return new EventOutcome(fb, false, false, "", false, "circuit_fb_low_level", fbArg);
        }

        boolean changed = false;
        String fbKey = "";
        String fbArg = "";

        // 1. Update compatible Battle tiles (6..8)
        List<TileDef> defs = tilesFor(board.templateId(), board.singleBiomeMode());
        for (TileDef def : defs) {
            if (isTileDone(state, def)) continue;
            switch (def.kind()) {
                case WIN_BATTLES -> {
                    String key = dedupeKey != null ? dedupeKey : "b:" + System.nanoTime();
                    Set<String> set = state.tileSets.computeIfAbsent("t" + def.index(), k -> new LinkedHashSet<>());
                    if (set.add(key)) {
                        state.tileProgress[def.index()] = Math.min(def.target(), set.size());
                        changed = true;
                    }
                }
                case WIN_DIFFERENT_FINISHERS -> {
                    if (finisherIdentified) {
                        Set<String> set = state.tileSets.computeIfAbsent("t" + def.index(), k -> new LinkedHashSet<>());
                        if (set.add(cleanFinisherUuid)) {
                            state.tileProgress[def.index()] = Math.min(def.target(), set.size());
                            changed = true;
                        }
                    }
                }
                case WIN_NO_FAINTS -> {
                    if (!anyOwnFaint) {
                        state.tileProgress[def.index()] = def.target();
                        changed = true;
                    }
                }
                case WIN_SUPER_EFFECTIVE -> {
                    if (finisherIdentified && superEffectiveKo) {
                        state.tileProgress[def.index()] = def.target();
                        changed = true;
                    }
                }
                case WIN_NO_SWITCH -> {
                    if (!switchedInBattle) {
                        state.tileProgress[def.index()] = def.target();
                        changed = true;
                    }
                }
                default -> {}
            }
        }

        // 2. Active battle-based finale (Relevo or De desconocido a campeón)
        boolean wonWeek = false;
        String newRibbon = "";
        boolean unlockedMaster = false;

        if (!state.weekWon && FINALE_BATTLE.equals(state.activeFinale)) {
            if (anyOwnFaint) {
                state.resetRelaySeries();
                fbKey = "circuit_fb_relay_faint";
                changed |= setFeedback(state, fbKey, "");
                changed = true;
            } else if (!finisherIdentified) {
                // Ambiguous or passive KO: preserve progress and explain why!
                fbKey = "circuit_fb_ambiguous_ko";
                changed |= setFeedback(state, fbKey, "");
            } else if (state.relayWins <= 0 || state.relayFirstUuid.isEmpty()) {
                state.relayWins = 1;
                state.relayFirstUuid = cleanFinisherUuid;
                state.relayFirstSpecies = cleanFinisherSpecies;
                state.relayFirstForm = cleanFinisherForm;
                state.relayFirstShiny = finisherShiny;
                clearFeedback(state);
                changed = true;
            } else if (state.relayFirstUuid.equals(cleanFinisherUuid)) {
                // Same finisher repeated: does NOT advance, does NOT wipe first win.
                fbKey = "circuit_fb_relay_same_finisher";
                changed |= setFeedback(state, fbKey, "");
            } else {
                clearFeedback(state);
                WinResult wr = completeWeek(state, board, worldKey, FINALE_BATTLE,
                    state.relayFirstSpecies, state.relayFirstForm, state.relayFirstShiny,
                    cleanFinisherSpecies, cleanFinisherForm, finisherShiny, "", now);
                wonWeek = wr.won;
                newRibbon = wr.newRibbon;
                unlockedMaster = wr.unlockedMaster;
                changed = true;
            }
        } else if (!state.weekWon && FINALE_MIXED.equals(state.activeFinale) && !state.mixedCompanionUuid.isEmpty()) {
            if (!finisherIdentified) {
                // Ambiguous/passive KO: preserve captured companion and explain why!
                fbKey = "circuit_fb_ambiguous_ko";
                changed |= setFeedback(state, fbKey, "");
            } else if (!state.mixedCompanionUuid.equals(cleanFinisherUuid)) {
                fbKey = "circuit_fb_mixed_wrong_finisher";
                changed |= setFeedback(state, fbKey, "");
            } else {
                // Evolution allowed: update final species/form/shiny at victory time so postcard shows current form.
                String finalSpecies = !cleanFinisherSpecies.isEmpty() ? cleanFinisherSpecies : state.mixedCompanionSpecies;
                String finalForm = !cleanFinisherForm.isEmpty() ? cleanFinisherForm : state.mixedCompanionForm;
                boolean finalShiny = finisherShiny || state.mixedCompanionShiny;
                clearFeedback(state);
                WinResult wr = completeWeek(state, board, worldKey, FINALE_MIXED,
                    finalSpecies, finalForm, finalShiny, "", "", false, state.mixedOriginBiome, now);
                wonWeek = wr.won;
                newRibbon = wr.newRibbon;
                unlockedMaster = wr.unlockedMaster;
                changed = true;
            }
        }

        boolean goldUpgraded = checkGoldBorderUpgrade(state, board);
        changed |= goldUpgraded;
        return new EventOutcome(changed, wonWeek, goldUpgraded, newRibbon, unlockedMaster, fbKey, fbArg);
    }

    /** Defeat resets Relay series ONLY; preserves Mixed Finale companion and ALL 9 tiles! */
    public EventOutcome onBattleDefeat(UUID playerId, PlayerState state, Config config, String weeklyCycle, boolean isPvP) {
        if (playerId != null) activeBattles.remove(playerId);
        if (isPvP) return EventOutcome.NONE;
        Config cfg = config == null ? Config.defaults() : config;
        if (!cfg.isEnabled() || state == null) return EventOutcome.NONE;
        state.normalize(weeklyCycle);
        if (state.weekWon) return EventOutcome.NONE;
        if (FINALE_BATTLE.equals(state.activeFinale)) {
            boolean had = state.resetRelaySeries();
            boolean fb = setFeedback(state, "circuit_fb_relay_reset", "");
            return new EventOutcome(had || fb, false, false, "", false, "circuit_fb_relay_reset", "");
        }
        if (FINALE_MIXED.equals(state.activeFinale) && !state.mixedCompanionUuid.isEmpty()) {
            state.finaleFailedAttempts++;
            boolean fb = setFeedback(state, "circuit_fb_mixed_defeat_kept", "");
            return new EventOutcome(true, false, false, "", false, "circuit_fb_mixed_defeat_kept", "");
        }
        return EventOutcome.NONE;
    }

    public EventOutcome onBattleFled(UUID playerId, PlayerState state, Config config, String weeklyCycle, boolean isPvP) {
        if (playerId != null) activeBattles.remove(playerId);
        if (isPvP) return EventOutcome.NONE;
        Config cfg = config == null ? Config.defaults() : config;
        if (!cfg.isEnabled() || state == null) return EventOutcome.NONE;
        state.normalize(weeklyCycle);
        if (state.weekWon) return EventOutcome.NONE;
        if (FINALE_BATTLE.equals(state.activeFinale)) {
            boolean had = state.resetRelaySeries();
            boolean fb = setFeedback(state, "circuit_fb_relay_reset", "");
            return new EventOutcome(had || fb, false, false, "", false, "circuit_fb_relay_reset", "");
        }
        return EventOutcome.NONE;
    }

    public EventOutcome onBattleEnded(UUID playerId, PlayerState state, Config config, String weeklyCycle,
                                      boolean isPvP, boolean wasVictory, boolean wasCapture,
                                      boolean wasForfeit, boolean wasFled, boolean wasStopped) {
        ActiveBattle tracked = playerId == null ? null : activeBattles.remove(playerId);
        if (isPvP || wasVictory || wasCapture) return EventOutcome.NONE;
        if (!wasForfeit && !wasFled && !wasStopped) return EventOutcome.NONE;
        if (tracked == null && wasStopped) return EventOutcome.NONE;
        Config cfg = config == null ? Config.defaults() : config;
        if (!cfg.isEnabled() || state == null) return EventOutcome.NONE;
        state.normalize(weeklyCycle);
        if (state.weekWon) return EventOutcome.NONE;
        if (FINALE_BATTLE.equals(state.activeFinale)) {
            boolean had = state.resetRelaySeries();
            boolean fb = setFeedback(state, "circuit_fb_relay_reset", "");
            return new EventOutcome(had || fb, false, false, "", false, "circuit_fb_relay_reset", "");
        }
        return EventOutcome.NONE;
    }

    /** Disconnecting/exiting mid-battle resets Relay series ONLY; outside battle preserves everything! */
    public boolean onPlayerDisconnect(UUID playerId, PlayerState state, Config config, String weeklyCycle) {
        ActiveBattle tracked = playerId == null ? null : activeBattles.remove(playerId);
        if (tracked == null || state == null) return false;
        Config cfg = config == null ? Config.defaults() : config;
        if (!cfg.isEnabled()) return false;
        state.normalize(weeklyCycle);
        if (FINALE_BATTLE.equals(state.activeFinale) && !state.weekWon) {
            boolean had = state.resetRelaySeries();
            setFeedback(state, "circuit_fb_relay_reset", "");
            return had || true;
        }
        return false;
    }

    public boolean breakActiveBattlesOnWorldStop(java.util.function.Function<UUID, PlayerState> stateLookup,
                                                 Config config, String weeklyCycle) {
        if (activeBattles.isEmpty()) return false;
        Config cfg = config == null ? Config.defaults() : config;
        var ids = List.copyOf(activeBattles.keySet());
        activeBattles.clear();
        if (!cfg.isEnabled()) return false;
        boolean changed = false;
        for (UUID id : ids) {
            PlayerState st = stateLookup.apply(id);
            if (st != null) {
                st.normalize(weeklyCycle);
                if (FINALE_BATTLE.equals(st.activeFinale) && !st.weekWon) {
                    st.resetRelaySeries();
                    setFeedback(st, "circuit_fb_relay_reset", "");
                    changed = true;
                }
            }
        }
        return changed;
    }

    // ─────────────────────────────────────────────────────────────────────
    // Internal victory, gold border & view helpers
    // ─────────────────────────────────────────────────────────────────────

    private record WinResult(boolean won, String newRibbon, boolean unlockedMaster) {}

    private static WinResult completeWeek(PlayerState state, WorldBoard board, String worldKey, String finaleId,
                                          String primarySpecies, String primaryForm, boolean primaryShiny,
                                          String secondarySpecies, String secondaryForm, boolean secondaryShiny,
                                          String biome, Instant now) {
        String safeWorld = (worldKey == null || worldKey.isBlank()) ? "world" : worldKey.trim();
        String weekKey = safeWorld + "/" + board.weeklyCycle;
        if (state.weekWon || state.wonWeeks.contains(weekKey)) {
            state.weekWon = true;
            state.clearActiveFinale();
            return new WinResult(false, "", false);
        }

        Instant safeNow = now == null ? Instant.now() : now;
        int line = state.activeLine;
        int fails = Math.max(0, state.finaleFailedAttempts);
        boolean allNine = completedTileCount(state, board) >= 9;
        String postcardId = board.weeklyCycle + "_" + finaleId;

        Postcard card = new Postcard(
            postcardId,
            safeWorld,
            board.weeklyCycle,
            board.templateId(),
            board.singleBiomeMode(),
            finaleId,
            line,
            allNine,
            primarySpecies == null ? "" : primarySpecies,
            primaryForm == null ? "" : primaryForm,
            primaryShiny,
            secondarySpecies == null ? "" : secondarySpecies,
            secondaryForm == null ? "" : secondaryForm,
            secondaryShiny,
            biome == null ? "" : biome,
            safeNow.truncatedTo(ChronoUnit.SECONDS).toString(),
            fails
        );

        state.wonWeeks.add(weekKey);
        state.postcards.removeIf(p -> p.weeklyCycle().equals(board.weeklyCycle) && p.worldKey().equals(safeWorld));
        state.postcards.add(0, card);
        if (state.postcards.size() > MAX_POSTCARDS) {
            state.postcards.subList(MAX_POSTCARDS, state.postcards.size()).clear();
        }
        if (state.featuredPostcardId.isEmpty()) {
            state.featuredPostcardId = postcardId;
        }

        String newRibbon = state.ribbons.add(finaleId) ? finaleId : "";
        boolean unlockedMaster = false;
        if (!state.circuitMasterTitle && state.ribbons.containsAll(ALL_FINALES)) {
            state.circuitMasterTitle = true;
            unlockedMaster = true;
        }

        String bestKey = personalBestKey(finaleId, board.singleBiomeMode());
        Integer prevBest = state.personalBest.get(bestKey);
        if (prevBest == null || fails < prevBest) {
            state.personalBest.put(bestKey, fails);
        }

        state.weekWon = true;
        state.wonFinale = finaleId;
        state.wonLine = line;
        state.clearActiveFinale();
        return new WinResult(true, newRibbon, unlockedMaster);
    }

    private static boolean checkGoldBorderUpgrade(PlayerState state, WorldBoard board) {
        if (!state.weekWon || completedTileCount(state, board) < 9) return false;
        for (int i = 0; i < state.postcards.size(); i++) {
            Postcard p = state.postcards.get(i);
            if (board.weeklyCycle.equals(p.weeklyCycle()) && !p.goldBorder()) {
                state.postcards.set(i, p.withGoldBorder());
                return true;
            }
        }
        return false;
    }

    private static void trimExploreMap(PlayerState state) {
        while (state.exploreClues.size() > MAX_EXPLORE_SPECIES) {
            String oldest = state.exploreClues.keySet().iterator().next();
            state.exploreClues.remove(oldest);
        }
    }

    private static boolean setFeedback(PlayerState state, String key, String arg) {
        String k = key == null ? "" : key;
        String a = arg == null ? "" : arg;
        if (k.equals(state.lastFeedbackKey) && a.equals(state.lastFeedbackArg)) return false;
        state.lastFeedbackKey = k;
        state.lastFeedbackArg = a;
        return true;
    }

    private static void clearFeedback(PlayerState state) {
        state.lastFeedbackKey = "";
        state.lastFeedbackArg = "";
    }

    public static String personalBestKey(String finaleId, boolean singleBiomeMode) {
        return finaleId + (singleBiomeMode ? ":single" : ":normal");
    }

    public static View view(PlayerState state, WorldBoard board, Config config, int playerPartyMaxLevel) {
        Config cfg = config == null ? Config.defaults() : config;
        WorldBoard safeBoard = board == null ? new WorldBoard() : board;
        String cycle = safeBoard.weeklyCycle == null ? "" : safeBoard.weeklyCycle;
        String tpl = safeBoard.templateId();
        boolean singleBiome = safeBoard.singleBiomeMode();

        PlayerState st = state == null ? new PlayerState() : state;
        st.ensureCollections();

        List<TileDef> defs = tilesFor(tpl, singleBiome);
        List<TileView> tileViews = new ArrayList<>(9);
        int doneCount = 0;
        for (TileDef def : defs) {
            int prog = Math.min(def.target(), Math.max(0, st.tileProgress[def.index()]));
            boolean done = prog >= def.target();
            if (done) doneCount++;
            tileViews.add(new TileView(def.index(), def.kind().key, def.kind().category, prog, def.target(), done));
        }

        List<Integer> compLines = completedLines(st, safeBoard);
        Set<String> unlocked = unlockedFinales(st, safeBoard);

        List<FinaleView> finaleViews = new ArrayList<>(4);
        for (String fid : ALL_FINALES) {
            boolean isUnlocked = unlocked.contains(fid);
            boolean isActive = !st.weekWon && fid.equals(st.activeFinale);
            boolean isWon = st.weekWon && fid.equals(st.wonFinale);
            boolean hasRibbon = st.ribbons.contains(fid);
            int stage = 0;
            int maxStages = FINALE_MIXED.equals(fid) ? 3 : (FINALE_EXPLORE.equals(fid) && singleBiome ? 3 : 2);
            String detailA = "";
            String detailB = "";
            String compSp = "";
            String compForm = "";
            boolean compShiny = false;

            if (isActive) {
                switch (fid) {
                    case FINALE_CAPTURE -> {
                        stage = st.captureBiome.isEmpty() ? 0 : 1;
                        detailA = st.captureBiome;
                        detailB = st.captureFirstSpecies;
                        compSp = st.captureFirstSpecies;
                        compForm = st.captureFirstForm;
                        compShiny = st.captureFirstShiny;
                    }
                    case FINALE_EXPLORE -> {
                        int bestClues = 0;
                        String bestSpecies = "";
                        String bestBiome = "";
                        for (var entry : st.exploreClues.entrySet()) {
                            int sz = entry.getValue() == null ? 0 : entry.getValue().size();
                            if (sz > bestClues) {
                                bestClues = sz;
                                bestSpecies = entry.getKey();
                                if (sz > 0) bestBiome = entry.getValue().get(sz - 1).biome;
                            }
                        }
                        stage = Math.min(maxStages - 1, bestClues);
                        detailA = bestSpecies;
                        detailB = bestBiome;
                        compSp = bestSpecies;
                    }
                    case FINALE_BATTLE -> {
                        stage = Math.min(1, Math.max(0, st.relayWins));
                        detailA = st.relayFirstSpecies;
                        compSp = st.relayFirstSpecies;
                        compForm = st.relayFirstForm;
                        compShiny = st.relayFirstShiny;
                    }
                    case FINALE_MIXED -> {
                        if (!st.mixedCompanionUuid.isEmpty()) {
                            stage = 2;
                            detailA = st.mixedCompanionSpecies;
                            detailB = st.mixedOriginBiome;
                            compSp = st.mixedCompanionSpecies;
                            compForm = st.mixedCompanionForm;
                            compShiny = st.mixedCompanionShiny;
                        } else if (!st.mixedScanned.isEmpty()) {
                            stage = 1;
                            ScannedSpecimen last = null;
                            for (ScannedSpecimen s : st.mixedScanned.values()) last = s;
                            if (last != null) {
                                detailA = last.species;
                                detailB = last.biome;
                                compSp = last.species;
                                compForm = last.form;
                                compShiny = last.shiny;
                            }
                        }
                    }
                    default -> {}
                }
            } else if (isWon) {
                stage = maxStages;
            }
            int bestFails = st.personalBest.getOrDefault(personalBestKey(fid, singleBiome), -1);
            finaleViews.add(new FinaleView(fid, isUnlocked, isActive, isWon, hasRibbon, stage, maxStages,
                detailA, detailB, compSp, compForm, compShiny, bestFails));
        }

        int minOppLevel = Math.max(1, Math.max(1, playerPartyMaxLevel) - LEVEL_TOLERANCE);
        return new View(
            cfg.isEnabled(),
            cycle,
            tpl,
            singleBiome,
            st.pinnedLine,
            doneCount,
            doneCount >= 9,
            st.weekWon,
            st.wonFinale,
            st.wonLine,
            st.activeFinale,
            st.activeLine,
            minOppLevel,
            st.lastFeedbackKey,
            st.lastFeedbackArg,
            List.copyOf(tileViews),
            compLines,
            List.copyOf(finaleViews),
            List.copyOf(st.ribbons),
            st.circuitMasterTitle,
            st.featuredPostcardId,
            List.copyOf(st.postcards)
        );
    }
}
