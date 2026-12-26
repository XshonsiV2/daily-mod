package com.cobbleverse.challenges;

import com.google.gson.Gson;
import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Server-authoritative Voluntary Challenges ("Retos Voluntarios") with strict anti-cheat rules.
 *
 * Rules:
 * - At most one active challenge per player; players can activate or abandon anytime (abandoning wipes progress).
 * - Three challenges:
 *   1. classic_hunter: 5 distinct species, level >= 20, ONLY cobblemon:poke_ball.
 *   2. clean_victory: 5 consecutive PvW/PvN victories with 0 own faints.
 *   3. monotype: 5 consecutive PvW/PvN victories with >= 3 party Pokémon and ALL sharing the chosen type.
 * - Wild (PvW) and NPC (PvN) only — NEVER PvP.
 * - Opponent max level must be >= playerMaxPartyLevel - levelTolerance (default 5); otherwise battle does not count.
 * - Defeat, flee, forfeit, disconnect, or exiting the world mid-battle breaks streak; exiting outside battle does NOT.
 * - Reward: 2,500 CD per challenge, at most once per weekly cycle (configurable in retos.json).
 */
public final class VoluntaryChallenges {
    public static final String CLASSIC_HUNTER = "classic_hunter";
    public static final String CLEAN_VICTORY = "clean_victory";
    public static final String MONOTYPE = "monotype";
    public static final String REQUIRED_BALL = "cobblemon:poke_ball";
    static final String PAYOUT_PREFIX = "VOLUNTARY/";

    public static final List<String> ALL_IDS = List.of(CLASSIC_HUNTER, CLEAN_VICTORY, MONOTYPE);
    public static final List<String> ELEMENTAL_TYPES = List.of(
        "normal", "fire", "water", "grass", "electric", "ice",
        "fighting", "poison", "ground", "flying", "psychic", "bug",
        "rock", "ghost", "dragon", "dark", "steel", "fairy"
    );
    private static final Set<String> VALID_TYPES = Set.copyOf(ELEMENTAL_TYPES);
    private static final long MAX_CONFIG_BYTES = 1024L * 1024L;
    private static final int MAX_REWARD = 1_000_000;
    private static final int MAX_TARGET = 50;

    VoluntaryChallenges() {}

    public enum ActionResult {
        OK,
        DISABLED,
        INVALID_ID,
        INVALID_TYPE,
        ALREADY_ACTIVE,
        ALREADY_CLAIMED_WEEK,
        NONE_ACTIVE,
        NOT_COMPLETE,
        STALE_CYCLE,
        PENDING_PAYOUT
    }

    public static final class RuleConfig {
        int reward_cobble_dollars;
        int target;
        int min_level;
        int min_party_size;
        int level_tolerance;

        RuleConfig() {}

        static RuleConfig classicHunterDefault() {
            RuleConfig r = new RuleConfig();
            r.reward_cobble_dollars = 2_500;
            r.target = 5;
            r.min_level = 20;
            r.min_party_size = 0;
            r.level_tolerance = 0;
            return r;
        }

        static RuleConfig cleanVictoryDefault() {
            RuleConfig r = new RuleConfig();
            r.reward_cobble_dollars = 2_500;
            r.target = 5;
            r.min_level = 0;
            r.min_party_size = 0;
            r.level_tolerance = 5;
            return r;
        }

        static RuleConfig monotypeDefault() {
            RuleConfig r = new RuleConfig();
            r.reward_cobble_dollars = 2_500;
            r.target = 5;
            r.min_level = 0;
            r.min_party_size = 3;
            r.level_tolerance = 5;
            return r;
        }
    }

    public static final class Config {
        Boolean enabled;
        RuleConfig classic_hunter;
        RuleConfig clean_victory;
        RuleConfig monotype;

        public static Config defaults() {
            Config c = new Config();
            c.enabled = Boolean.TRUE;
            c.classic_hunter = RuleConfig.classicHunterDefault();
            c.clean_victory = RuleConfig.cleanVictoryDefault();
            c.monotype = RuleConfig.monotypeDefault();
            return c;
        }

        public boolean isEnabled() {
            return enabled == null || enabled;
        }

        public RuleConfig rule(String id) {
            if (CLASSIC_HUNTER.equals(id)) return classic_hunter == null ? RuleConfig.classicHunterDefault() : classic_hunter;
            if (CLEAN_VICTORY.equals(id)) return clean_victory == null ? RuleConfig.cleanVictoryDefault() : clean_victory;
            if (MONOTYPE.equals(id)) return monotype == null ? RuleConfig.monotypeDefault() : monotype;
            return null;
        }

        void validate() throws IOException {
            if (classic_hunter == null) classic_hunter = RuleConfig.classicHunterDefault();
            if (clean_victory == null) clean_victory = RuleConfig.cleanVictoryDefault();
            if (monotype == null) monotype = RuleConfig.monotypeDefault();
            validateRule(CLASSIC_HUNTER, classic_hunter, true, false, false);
            validateRule(CLEAN_VICTORY, clean_victory, false, false, true);
            validateRule(MONOTYPE, monotype, false, true, true);
        }

        private static void validateRule(String id, RuleConfig r, boolean checkMinLevel,
                                         boolean checkMinParty, boolean checkTolerance) throws IOException {
            if (r.reward_cobble_dollars < 0 || r.reward_cobble_dollars > MAX_REWARD) {
                throw new IOException("Voluntary challenge " + id + " reward_cobble_dollars out of range (0.." + MAX_REWARD + "): " + r.reward_cobble_dollars);
            }
            if (r.target < 1 || r.target > MAX_TARGET) {
                throw new IOException("Voluntary challenge " + id + " target out of range (1.." + MAX_TARGET + "): " + r.target);
            }
            if (checkMinLevel && (r.min_level < 1 || r.min_level > 100)) {
                throw new IOException("Voluntary challenge " + id + " min_level out of range (1..100): " + r.min_level);
            }
            if (checkMinParty && (r.min_party_size < 1 || r.min_party_size > 6)) {
                throw new IOException("Voluntary challenge " + id + " min_party_size out of range (1..6): " + r.min_party_size);
            }
            if (checkTolerance && (r.level_tolerance < 0 || r.level_tolerance > 100)) {
                throw new IOException("Voluntary challenge " + id + " level_tolerance out of range (0..100): " + r.level_tolerance);
            }
        }

        static Config loadOrDefault(Path path, Gson gson) {
            Config fallback = defaults();
            if (path == null) return fallback;
            if (!Files.exists(path)) {
                try {
                    AtomicStateFile.write(path, gson, fallback, MAX_CONFIG_BYTES);
                } catch (IOException exception) {
                    CobbleverseChallenges.LOGGER.warn("Could not write default retos.json config to {}; using in-memory defaults.", path, exception);
                }
                return fallback;
            }
            try {
                if (Files.size(path) > MAX_CONFIG_BYTES) {
                    throw new IOException("retos.json exceeds 1 MiB safety limit");
                }
                Config loaded;
                try (Reader reader = Files.newBufferedReader(path, StandardCharsets.UTF_8)) {
                    loaded = gson.fromJson(reader, Config.class);
                }
                if (loaded == null) throw new IOException("retos.json is empty");
                loaded.validate();
                return loaded;
            } catch (Exception exception) {
                // Never overwrite an invalid user configuration file; warn and fall back cleanly.
                CobbleverseChallenges.LOGGER.warn(
                    "Invalid retos.json configuration at {}; using defaults without overwriting the file: {}",
                    path, exception.getMessage());
                return fallback;
            }
        }
    }

    public static final class State {
        String weeklyCycle = "";
        String activeId = "";
        String selectedType = "";
        int progress = 0;
        boolean completed = false;
        Set<String> capturedSpecies = new LinkedHashSet<>();
        Set<String> seenEvents = new HashSet<>();
        Set<String> weeklyClaimed = new HashSet<>();

        void normalize(String currentWeeklyCycle) {
            if (weeklyCycle == null) weeklyCycle = "";
            if (activeId == null) activeId = "";
            if (selectedType == null) selectedType = "";
            if (capturedSpecies == null) capturedSpecies = new LinkedHashSet<>();
            if (seenEvents == null) seenEvents = new HashSet<>();
            if (weeklyClaimed == null) weeklyClaimed = new HashSet<>();
            if (progress < 0) progress = 0;
            if (!activeId.isEmpty() && !ALL_IDS.contains(activeId)) {
                clearActive();
            }
            if (MONOTYPE.equals(activeId) && !isValidType(selectedType)) {
                clearActive();
            }
            if (currentWeeklyCycle != null && !currentWeeklyCycle.isBlank() && !currentWeeklyCycle.equals(weeklyCycle)) {
                if (!activeId.isEmpty() && completed && weeklyClaimed.contains(activeId)) {
                    clearActive();
                }
                weeklyClaimed.clear();
                weeklyCycle = currentWeeklyCycle;
            }
        }

        void clearActive() {
            activeId = "";
            selectedType = "";
            progress = 0;
            completed = false;
            if (capturedSpecies != null) capturedSpecies.clear();
            if (seenEvents != null) seenEvents.clear();
        }

        boolean resetStreak() {
            if (activeId == null || activeId.isEmpty() || completed) return false;
            if (!CLEAN_VICTORY.equals(activeId) && !MONOTYPE.equals(activeId)) return false;
            boolean hadProgress = progress > 0 || (seenEvents != null && !seenEvents.isEmpty());
            progress = 0;
            if (seenEvents != null) seenEvents.clear();
            return hadProgress;
        }
    }

    /** Transient battle tracker kept in server memory only (never persisted across server restarts). */
    public static final class ActiveBattle {
        final String battleId;
        final boolean npc;
        final int playerMaxLevel;
        final int opponentMaxLevel;
        final int partySize;
        final List<Set<String>> partyTypes;
        boolean anyOwnFaint;

        public ActiveBattle(String battleId, boolean npc, int playerMaxLevel, int opponentMaxLevel,
                            int partySize, List<Set<String>> partyTypes) {
            this.battleId = battleId == null ? "" : battleId;
            this.npc = npc;
            this.playerMaxLevel = Math.max(1, playerMaxLevel);
            this.opponentMaxLevel = Math.max(1, opponentMaxLevel);
            this.partySize = Math.max(0, partySize);
            this.partyTypes = partyTypes == null ? List.of() : partyTypes;
            this.anyOwnFaint = false;
        }

        boolean meetsLevelFloor(int tolerance) {
            return opponentMaxLevel >= playerMaxLevel - Math.max(0, tolerance);
        }

        boolean meetsMonotype(String chosenType, int minPartySize) {
            if (!isValidType(chosenType)) return false;
            if (partySize < Math.max(1, minPartySize) || partyTypes.size() < Math.max(1, minPartySize)) return false;
            for (Set<String> types : partyTypes) {
                if (types == null || !types.contains(chosenType)) return false;
            }
            return true;
        }
    }

    public record EntryView(
        String id,
        int target,
        int rewardDollars,
        int minLevel,
        int minPartySize,
        int levelTolerance,
        boolean active,
        boolean completed,
        boolean claimedThisWeek,
        boolean pendingPayout,
        int progress,
        String selectedType
    ) {}

    public record View(
        boolean enabled,
        String weeklyCycle,
        String activeId,
        String activeType,
        List<EntryView> entries
    ) {
        public boolean hasClaimable() {
            if (entries == null) return false;
            for (EntryView e : entries) {
                if (e != null && ((e.active() && e.completed() && !e.claimedThisWeek()) || e.pendingPayout())) {
                    return true;
                }
            }
            return false;
        }
    }

    /** Tracks active non-PvP battles per player in memory. */
    private final Map<UUID, ActiveBattle> activeBattles = new HashMap<>();

    public void clearTransientBattles() {
        activeBattles.clear();
    }

    public ActiveBattle activeBattle(UUID playerId) {
        return playerId == null ? null : activeBattles.get(playerId);
    }

    public static boolean isValidId(String id) {
        return id != null && ALL_IDS.contains(id);
    }

    public static boolean isValidType(String type) {
        return type != null && VALID_TYPES.contains(type.toLowerCase(Locale.ROOT));
    }

    public static String payoutKey(String weeklyCycle, String challengeId) {
        return PAYOUT_PREFIX + (weeklyCycle == null ? "" : weeklyCycle) + "/" + (challengeId == null ? "" : challengeId);
    }

    public ActionResult activate(UUID playerId, State state, Config config, String weeklyCycle,
                                 String challengeId, String chosenType) {
        Config cfg = config == null ? Config.defaults() : config;
        if (!cfg.isEnabled()) return ActionResult.DISABLED;
        if (!isValidId(challengeId)) return ActionResult.INVALID_ID;
        state.normalize(weeklyCycle);
        if (!state.activeId.isEmpty()) return ActionResult.ALREADY_ACTIVE;
        if (state.weeklyClaimed.contains(challengeId)) return ActionResult.ALREADY_CLAIMED_WEEK;
        String normalizedType = "";
        if (MONOTYPE.equals(challengeId)) {
            if (chosenType == null || !isValidType(chosenType)) return ActionResult.INVALID_TYPE;
            normalizedType = chosenType.toLowerCase(Locale.ROOT);
        }
        state.activeId = challengeId;
        state.selectedType = normalizedType;
        state.progress = 0;
        state.completed = false;
        state.capturedSpecies.clear();
        state.seenEvents.clear();
        if (playerId != null) activeBattles.remove(playerId);
        return ActionResult.OK;
    }

    public ActionResult abandon(UUID playerId, State state, String weeklyCycle) {
        state.normalize(weeklyCycle);
        if (state.activeId.isEmpty()) return ActionResult.NONE_ACTIVE;
        state.clearActive();
        if (playerId != null) activeBattles.remove(playerId);
        return ActionResult.OK;
    }

    public ActionResult prepareClaim(State state, Config config, String currentWeeklyCycle, String requestCycle,
                                     String challengeId, Map<String, ChallengeManager.Reward> pendingRewards) {
        Config cfg = config == null ? Config.defaults() : config;
        if (!cfg.isEnabled()) return ActionResult.DISABLED;
        if (!isValidId(challengeId)) return ActionResult.INVALID_ID;
        if (currentWeeklyCycle == null || currentWeeklyCycle.isBlank() || !currentWeeklyCycle.equals(requestCycle)) {
            return ActionResult.STALE_CYCLE;
        }
        state.normalize(currentWeeklyCycle);
        String key = payoutKey(currentWeeklyCycle, challengeId);
        if (pendingRewards != null && pendingRewards.containsKey(key)) {
            return ActionResult.PENDING_PAYOUT;
        }
        if (state.weeklyClaimed.contains(challengeId)) {
            return ActionResult.ALREADY_CLAIMED_WEEK;
        }
        if (!challengeId.equals(state.activeId) || !state.completed) {
            return ActionResult.NOT_COMPLETE;
        }
        RuleConfig rule = cfg.rule(challengeId);
        ChallengeManager.Reward reward = new ChallengeManager.Reward();
        reward.cobble_dollars = rule == null ? 2_500 : Math.max(0, rule.reward_cobble_dollars);
        reward.rare_candy = 0;
        reward.items = new HashMap<>();
        state.weeklyClaimed.add(challengeId);
        state.clearActive();
        if (pendingRewards != null && reward.cobble_dollars > 0) {
            pendingRewards.put(key, reward);
        }
        return ActionResult.OK;
    }

    /** Records a real capture (never trades or gained Pokémon). */
    public boolean onCapture(State state, Config config, String weeklyCycle,
                             String speciesId, int level, String pokeBallId, String pokemonUuid) {
        Config cfg = config == null ? Config.defaults() : config;
        if (!cfg.isEnabled()) return false;
        state.normalize(weeklyCycle);
        if (!CLASSIC_HUNTER.equals(state.activeId) || state.completed) return false;
        if (speciesId == null || speciesId.isBlank() || pokeBallId == null) return false;
        if (!REQUIRED_BALL.equalsIgnoreCase(pokeBallId.trim())) return false;
        RuleConfig rule = cfg.rule(CLASSIC_HUNTER);
        if (level < rule.min_level) return false;
        String normSpecies = speciesId.toLowerCase(Locale.ROOT);
        if (pokemonUuid != null && !pokemonUuid.isBlank() && !state.seenEvents.add("cap:" + pokemonUuid)) {
            return false;
        }
        if (!state.capturedSpecies.add(normSpecies)) {
            return false;
        }
        state.progress = Math.min(rule.target, state.capturedSpecies.size());
        if (state.progress >= rule.target) {
            state.completed = true;
        }
        return true;
    }

    /** Records start of a non-PvP battle (wild or NPC). PvP battles are completely ignored. */
    public void onBattleStart(UUID playerId, boolean isPvP, ActiveBattle battle) {
        if (playerId == null || isPvP || battle == null) return;
        activeBattles.put(playerId, battle);
    }

    /** Records an own Pokémon fainting during a non-PvP battle. */
    public boolean onOwnFaint(UUID playerId, State state, Config config, String weeklyCycle,
                              String battleId, boolean isPvP) {
        if (playerId == null || isPvP) return false;
        Config cfg = config == null ? Config.defaults() : config;
        if (!cfg.isEnabled()) return false;
        state.normalize(weeklyCycle);
        ActiveBattle current = activeBattles.get(playerId);
        if (current != null && (battleId == null || battleId.isBlank() || current.battleId.equals(battleId))) {
            current.anyOwnFaint = true;
        }
        if (CLEAN_VICTORY.equals(state.activeId) && !state.completed) {
            return state.resetStreak();
        }
        return false;
    }

    /**
     * Records a non-PvP battle victory (excluding wild captures).
     * Evaluates level floor (>= playerMaxLevel - tolerance), clean victory (0 own faints),
     * and monotype (>= minPartySize and all Pokémon share selectedType).
     */
    public boolean onBattleVictory(UUID playerId, State state, Config config, String weeklyCycle,
                                   String battleId, boolean isPvP, boolean wasWildCapture,
                                   int fallbackPlayerMaxLevel, int fallbackOpponentMaxLevel,
                                   int fallbackPartySize, List<Set<String>> fallbackPartyTypes,
                                   boolean anyPartyMemberCurrentlyFainted) {
        ActiveBattle tracked = playerId == null ? null : activeBattles.remove(playerId);
        if (isPvP || wasWildCapture) return false;
        Config cfg = config == null ? Config.defaults() : config;
        if (!cfg.isEnabled()) return false;
        state.normalize(weeklyCycle);
        if (state.completed) return false;
        if (!CLEAN_VICTORY.equals(state.activeId) && !MONOTYPE.equals(state.activeId)) return false;

        String dedupeKey = battleId == null || battleId.isBlank() ? null : "win:" + battleId;
        if (dedupeKey != null && state.seenEvents.contains(dedupeKey)) return false;

        int playerMax = tracked != null ? Math.max(tracked.playerMaxLevel, fallbackPlayerMaxLevel) : fallbackPlayerMaxLevel;
        int oppMax = tracked != null ? Math.max(tracked.opponentMaxLevel, fallbackOpponentMaxLevel) : fallbackOpponentMaxLevel;
        int partySize = fallbackPartySize > 0 ? fallbackPartySize : (tracked != null ? tracked.partySize : 0);
        List<Set<String>> partyTypes = (fallbackPartyTypes != null && !fallbackPartyTypes.isEmpty())
            ? fallbackPartyTypes : (tracked != null ? tracked.partyTypes : List.of());

        RuleConfig rule = cfg.rule(state.activeId);
        if (oppMax < playerMax - Math.max(0, rule.level_tolerance)) {
            // Opponent too low-level: battle simply does not count.
            return false;
        }

        if (CLEAN_VICTORY.equals(state.activeId)) {
            boolean fainted = (tracked != null && tracked.anyOwnFaint) || anyPartyMemberCurrentlyFainted;
            if (fainted) {
                return state.resetStreak();
            }
            if (dedupeKey != null) state.seenEvents.add(dedupeKey);
            state.progress = Math.min(rule.target, state.progress + 1);
            if (state.progress >= rule.target) state.completed = true;
            return true;
        }

        if (MONOTYPE.equals(state.activeId)) {
            // Validate party BOTH at battle start (if tracked) and at battle end to prevent any mid-battle trickery.
            boolean startValid = tracked == null || tracked.meetsMonotype(state.selectedType, rule.min_party_size);
            boolean endValid = partySize >= rule.min_party_size && partyTypes.size() >= rule.min_party_size
                && partyTypes.stream().allMatch(ts -> ts != null && ts.contains(state.selectedType));
            if (!startValid || !endValid) {
                return false;
            }
            if (dedupeKey != null) state.seenEvents.add(dedupeKey);
            state.progress = Math.min(rule.target, state.progress + 1);
            if (state.progress >= rule.target) state.completed = true;
            return true;
        }
        return false;
    }

    /** Records a player battle defeat in non-PvP battle — breaks streak. */
    public boolean onBattleDefeat(UUID playerId, State state, Config config, String weeklyCycle, boolean isPvP) {
        if (playerId != null) activeBattles.remove(playerId);
        if (isPvP) return false;
        Config cfg = config == null ? Config.defaults() : config;
        if (!cfg.isEnabled()) return false;
        state.normalize(weeklyCycle);
        return state.resetStreak();
    }

    /** Records player fleeing a non-PvP battle — breaks streak. */
    public boolean onBattleFled(UUID playerId, State state, Config config, String weeklyCycle, boolean isPvP) {
        if (playerId != null) activeBattles.remove(playerId);
        if (isPvP) return false;
        Config cfg = config == null ? Config.defaults() : config;
        if (!cfg.isEnabled()) return false;
        state.normalize(weeklyCycle);
        return state.resetStreak();
    }

    /**
     * Records BattleEndedEvent for non-PvP battles.
     * - VICTORY and CAPTURE do not break streak here (VICTORY handled by onBattleVictory).
     * - FORFEIT, FLED, and STOPPED (including exiting the world mid-battle) break streak.
     */
    public boolean onBattleEnded(UUID playerId, State state, Config config, String weeklyCycle,
                                 boolean isPvP, boolean wasVictory, boolean wasCapture,
                                 boolean wasForfeit, boolean wasFled, boolean wasStopped) {
        ActiveBattle tracked = playerId == null ? null : activeBattles.remove(playerId);
        if (isPvP) return false;
        if (wasVictory || wasCapture) return false;
        if (!wasForfeit && !wasFled && !wasStopped) return false;
        // If victory/flee/defeat already removed tracked battle, avoid double work on STOPPED.
        if (tracked == null && wasStopped) return false;
        Config cfg = config == null ? Config.defaults() : config;
        if (!cfg.isEnabled()) return false;
        state.normalize(weeklyCycle);
        return state.resetStreak();
    }

    /**
     * Records player disconnect or world exit.
     * If disconnecting or exiting the world while a non-PvP battle is active -> breaks streak!
     * If NOT in a battle -> streak is preserved cleanly.
     */
    public boolean onPlayerDisconnect(UUID playerId, State state, Config config, String weeklyCycle) {
        ActiveBattle tracked = playerId == null ? null : activeBattles.remove(playerId);
        if (tracked == null || state == null) return false;
        Config cfg = config == null ? Config.defaults() : config;
        if (!cfg.isEnabled()) return false;
        state.normalize(weeklyCycle);
        return state.resetStreak();
    }

    /**
     * Breaks streaks for any players still in an active non-PvP battle when the local world shuts down
     * (e.g. Save & Quit mid-battle before DISCONNECT or BATTLE_ENDED completes).
     * Players outside battle are completely unaffected.
     */
    public boolean breakActiveBattlesOnWorldStop(java.util.function.Function<UUID, State> stateLookup,
                                                 Config config, String weeklyCycle) {
        if (activeBattles.isEmpty()) return false;
        Config cfg = config == null ? Config.defaults() : config;
        boolean changed = false;
        var ids = List.copyOf(activeBattles.keySet());
        activeBattles.clear();
        if (!cfg.isEnabled()) return false;
        for (UUID playerId : ids) {
            State state = stateLookup.apply(playerId);
            if (state != null) {
                state.normalize(weeklyCycle);
                changed |= state.resetStreak();
            }
        }
        return changed;
    }

    public static View view(State state, Config config, String weeklyCycle,
                            Map<String, ChallengeManager.Reward> pendingRewards) {
        Config cfg = config == null ? Config.defaults() : config;
        String cycle = weeklyCycle == null ? "" : weeklyCycle;
        String activeId = state == null || state.activeId == null ? "" : state.activeId;
        String activeType = state == null || state.selectedType == null ? "" : state.selectedType;
        List<EntryView> entries = new ArrayList<>(ALL_IDS.size());
        for (String id : ALL_IDS) {
            RuleConfig rule = cfg.rule(id);
            boolean active = id.equals(activeId);
            boolean completed = active && state != null && state.completed;
            boolean claimed = state != null && state.weeklyClaimed != null && state.weeklyClaimed.contains(id);
            boolean pending = pendingRewards != null && pendingRewards.containsKey(payoutKey(cycle, id));
            int progress = active && state != null ? Math.min(rule.target, Math.max(0, state.progress)) : 0;
            String selType = active && MONOTYPE.equals(id) ? activeType : "";
            entries.add(new EntryView(
                id,
                rule.target,
                rule.reward_cobble_dollars,
                rule.min_level,
                rule.min_party_size,
                rule.level_tolerance,
                active,
                completed,
                claimed,
                pending,
                progress,
                selType
            ));
        }
        return new View(cfg.isEnabled(), cycle, activeId, activeType, List.copyOf(entries));
    }
}
