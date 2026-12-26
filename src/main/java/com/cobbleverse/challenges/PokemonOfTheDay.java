package com.cobbleverse.challenges;

import com.google.gson.Gson;
import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Server-authoritative "Pokémon of the Day" (Pokémon del Día) feature.
 *
 * Rules:
 * - Picks one naturally spawning species per daily cycle (17:00 UTC rollover), excluding legendaries & mythicals.
 * - Exposes real biome & time-of-day hints extracted from Cobblemon's active world spawn pool.
 * - Rewards real captures only (never trades, eggs, fossils, or gained Pokémon):
 *   - Base capture: 500 CD (configurable).
 *   - IV sum medal: Silver 110+ (+250 CD), Gold 135+ (+1,000 CD). Catching a better tier later the same day pays ONLY the difference.
 *   - Daily streak: +100 CD per consecutive day after day 1, capped at +500 CD.
 * - Deterministic per-tier payout keys routed through durable MilestonePayout receipts prevent duplicate payouts.
 */
public final class PokemonOfTheDay {
    static final String PAYOUT_PREFIX = "POTD/";
    public static final String MEDAL_NONE = "none";
    public static final String MEDAL_SILVER = "silver";
    public static final String MEDAL_GOLD = "gold";
    private static final long MAX_CONFIG_BYTES = 1024L * 1024L;
    private static final int MAX_REWARD = 1_000_000;
    private static final int MAX_IV_SUM = 186;

    private PokemonOfTheDay() {}

    /** Real spawn-pool entry for a candidate species. */
    public record SpawnCandidate(
        String species,
        List<String> biomeHints,
        String timeHint
    ) {}

    /** Persisted active Pokémon of the Day selection for the current dailyCycle. */
    public static final class DailySelection {
        String cycle = "";
        String species = "";
        List<String> biomeHints = new ArrayList<>();
        String timeHint = "any";

        DailySelection() {}

        DailySelection(String cycle, String species, List<String> biomeHints, String timeHint) {
            this.cycle = cycle == null ? "" : cycle;
            this.species = species == null ? "" : species;
            this.biomeHints = biomeHints == null ? new ArrayList<>() : new ArrayList<>(biomeHints);
            this.timeHint = (timeHint == null || timeHint.isBlank()) ? "any" : timeHint;
        }

        boolean isValidFor(String expectedCycle) {
            return expectedCycle != null && !expectedCycle.isBlank()
                && expectedCycle.equals(cycle)
                && species != null && !species.isBlank();
        }
    }

    public static final class Config {
        Boolean enabled;
        int base_reward = 500;
        int silver_iv_threshold = 110;
        int silver_bonus = 250;
        int gold_iv_threshold = 135;
        int gold_bonus = 1_000;
        int streak_bonus_per_day = 100;
        int max_streak_bonus = 500;

        public static Config defaults() {
            Config c = new Config();
            c.enabled = Boolean.TRUE;
            c.base_reward = 500;
            c.silver_iv_threshold = 110;
            c.silver_bonus = 250;
            c.gold_iv_threshold = 135;
            c.gold_bonus = 1_000;
            c.streak_bonus_per_day = 100;
            c.max_streak_bonus = 500;
            return c;
        }

        public boolean isEnabled() {
            return enabled == null || enabled;
        }

        void validate() throws IOException {
            if (base_reward < 0 || base_reward > MAX_REWARD) {
                throw new IOException("pokemon_del_dia base_reward out of range: " + base_reward);
            }
            if (silver_iv_threshold < 1 || silver_iv_threshold > MAX_IV_SUM) {
                throw new IOException("pokemon_del_dia silver_iv_threshold out of range (1..186): " + silver_iv_threshold);
            }
            if (gold_iv_threshold < silver_iv_threshold || gold_iv_threshold > MAX_IV_SUM) {
                throw new IOException("pokemon_del_dia gold_iv_threshold must be >= silver_iv_threshold and <= 186: " + gold_iv_threshold);
            }
            if (silver_bonus < 0 || silver_bonus > MAX_REWARD) {
                throw new IOException("pokemon_del_dia silver_bonus out of range: " + silver_bonus);
            }
            if (gold_bonus < silver_bonus || gold_bonus > MAX_REWARD) {
                throw new IOException("pokemon_del_dia gold_bonus must be >= silver_bonus: " + gold_bonus);
            }
            if (streak_bonus_per_day < 0 || streak_bonus_per_day > MAX_REWARD) {
                throw new IOException("pokemon_del_dia streak_bonus_per_day out of range: " + streak_bonus_per_day);
            }
            if (max_streak_bonus < 0 || max_streak_bonus > MAX_REWARD) {
                throw new IOException("pokemon_del_dia max_streak_bonus out of range: " + max_streak_bonus);
            }
        }

        static Config loadOrDefault(Path path, Gson gson) {
            Config fallback = defaults();
            if (path == null) return fallback;
            if (!Files.exists(path)) {
                try {
                    AtomicStateFile.write(path, gson, fallback, MAX_CONFIG_BYTES);
                } catch (IOException exception) {
                    CobbleverseChallenges.LOGGER.warn("Could not write default pokemon_del_dia.json to {}; using in-memory defaults.", path, exception);
                }
                return fallback;
            }
            try {
                if (Files.size(path) > MAX_CONFIG_BYTES) {
                    throw new IOException("pokemon_del_dia.json exceeds 1 MiB safety limit");
                }
                Config loaded;
                try (Reader reader = Files.newBufferedReader(path, StandardCharsets.UTF_8)) {
                    loaded = gson.fromJson(reader, Config.class);
                }
                if (loaded == null) throw new IOException("pokemon_del_dia.json is empty");
                loaded.validate();
                return loaded;
            } catch (Exception exception) {
                // Never overwrite an invalid user config file; warn and fall back cleanly.
                CobbleverseChallenges.LOGGER.warn(
                    "Invalid pokemon_del_dia.json at {}; using defaults without overwriting the file: {}",
                    path, exception.getMessage());
                return fallback;
            }
        }
    }

    /** Per-player persisted state inside PlayerState. */
    public static final class State {
        String cycle = "";
        boolean caughtToday = false;
        int bestIvSum = 0;
        String bestMedal = MEDAL_NONE;
        int paidMedalBonus = 0;
        int streak = 0;
        int bestStreak = 0;
        String lastCatchCycle = "";
        Set<String> seenPokemonUuids = new HashSet<>();

        void normalize(String currentDailyCycle) {
            if (cycle == null) cycle = "";
            if (bestMedal == null || bestMedal.isBlank()) bestMedal = MEDAL_NONE;
            if (lastCatchCycle == null) lastCatchCycle = "";
            if (seenPokemonUuids == null) seenPokemonUuids = new HashSet<>();
            if (bestIvSum < 0) bestIvSum = 0;
            if (paidMedalBonus < 0) paidMedalBonus = 0;
            if (streak < 0) streak = 0;
            if (bestStreak < streak) bestStreak = streak;
            if (currentDailyCycle != null && !currentDailyCycle.isBlank() && !currentDailyCycle.equals(cycle)) {
                cycle = currentDailyCycle;
                caughtToday = false;
                bestIvSum = 0;
                bestMedal = MEDAL_NONE;
                paidMedalBonus = 0;
                seenPokemonUuids.clear();
            }
        }
    }

    public record CaptureOutcome(
        boolean matched,
        boolean firstCatchToday,
        boolean medalUpgraded,
        int ivSum,
        String medal,
        int basePaid,
        int streakBonusPaid,
        int medalDiffPaid,
        int currentStreak,
        List<PayoutChunk> payouts
    ) {
        public int totalPaid() {
            return basePaid + streakBonusPaid + medalDiffPaid;
        }
    }

    public record PayoutChunk(String key, int dollars) {}

    public record View(
        boolean enabled,
        String cycle,
        String species,
        List<String> biomeHints,
        String timeHint,
        boolean caughtToday,
        int bestIvSum,
        String bestMedal,
        int streak,
        int bestStreak,
        int baseReward,
        int silverThreshold,
        int silverBonus,
        int goldThreshold,
        int goldBonus,
        int streakBonusPerDay,
        int maxStreakBonus,
        boolean pendingPayout
    ) {}

    public static String payoutKey(String cycle, String tier) {
        return PAYOUT_PREFIX + (cycle == null ? "" : cycle) + "/" + tier;
    }

    public static String medalForIvSum(int ivSum, Config config) {
        Config cfg = config == null ? Config.defaults() : config;
        if (ivSum >= cfg.gold_iv_threshold) return MEDAL_GOLD;
        if (ivSum >= cfg.silver_iv_threshold) return MEDAL_SILVER;
        return MEDAL_NONE;
    }

    public static int medalBonus(String medal, Config config) {
        Config cfg = config == null ? Config.defaults() : config;
        if (MEDAL_GOLD.equals(medal)) return cfg.gold_bonus;
        if (MEDAL_SILVER.equals(medal)) return cfg.silver_bonus;
        return 0;
    }

    public static int streakBonusForStreak(int streak, Config config) {
        Config cfg = config == null ? Config.defaults() : config;
        int extraDays = Math.max(0, streak - 1);
        long raw = (long) extraDays * cfg.streak_bonus_per_day;
        return (int) Math.min(cfg.max_streak_bonus, raw);
    }

    public static int visibleStreak(State state, String currentDailyCycle) {
        if (state == null || state.lastCatchCycle == null || state.lastCatchCycle.isBlank()
            || currentDailyCycle == null || currentDailyCycle.isBlank()) {
            return 0;
        }
        try {
            String yesterday = LocalDate.parse(currentDailyCycle).minusDays(1).toString();
            return state.lastCatchCycle.compareTo(yesterday) >= 0 ? Math.max(0, state.streak) : 0;
        } catch (RuntimeException ignored) {
            return currentDailyCycle.equals(state.lastCatchCycle) ? Math.max(0, state.streak) : 0;
        }
    }

    /**
     * Deterministically selects one naturally spawning candidate for the given dailyCycle,
     * avoiding repeating previousSpecies when possible.
     */
    public static DailySelection selectForCycle(String dailyCycle, List<SpawnCandidate> candidates,
                                                String previousSpecies, String worldSalt) {
        if (dailyCycle == null || dailyCycle.isBlank() || candidates == null || candidates.isEmpty()) {
            return null;
        }
        List<SpawnCandidate> sorted = candidates.stream()
            .filter(c -> c != null && c.species() != null && !c.species().isBlank())
            .sorted(Comparator.comparing(SpawnCandidate::species))
            .toList();
        if (sorted.isEmpty()) return null;

        List<SpawnCandidate> pool = sorted;
        if (previousSpecies != null && !previousSpecies.isBlank() && sorted.size() > 1) {
            List<SpawnCandidate> withoutPrev = sorted.stream()
                .filter(c -> !c.species().equalsIgnoreCase(previousSpecies))
                .toList();
            if (!withoutPrev.isEmpty()) pool = withoutPrev;
        }

        int idx = deterministicIndex(dailyCycle + "|" + (worldSalt == null ? "" : worldSalt), pool.size());
        SpawnCandidate chosen = pool.get(idx);
        return new DailySelection(dailyCycle, chosen.species(), chosen.biomeHints(), chosen.timeHint());
    }

    private static int deterministicIndex(String seed, int bound) {
        if (bound <= 1) return 0;
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(seed.getBytes(StandardCharsets.UTF_8));
            long hash = 0L;
            for (int i = 0; i < 8; i++) {
                hash = (hash << 8) | (digest[i] & 0xFFL);
            }
            return (int) Math.floorMod(hash, bound);
        } catch (NoSuchAlgorithmException e) {
            return Math.floorMod(seed.hashCode(), bound);
        }
    }

    /**
     * Processes a real Pokémon capture (from POKEMON_CAPTURED only).
     * Computes base reward, consecutive daily streak bonus, and IV medal upgrade difference,
     * queuing durable payout chunks into pendingRewards with unique per-tier keys.
     */
    public static CaptureOutcome onCapture(State state, DailySelection selection, Config config,
                                           String dailyCycle, String speciesId, int ivSum, String pokemonUuid,
                                           Map<String, ChallengeManager.Reward> pendingRewards) {
        Config cfg = config == null ? Config.defaults() : config;
        if (!cfg.isEnabled() || state == null || selection == null || !selection.isValidFor(dailyCycle)
            || speciesId == null || speciesId.isBlank()) {
            return new CaptureOutcome(false, false, false, 0, MEDAL_NONE, 0, 0, 0, 0, List.of());
        }
        state.normalize(dailyCycle);
        if (!selection.species.equalsIgnoreCase(speciesId.trim())) {
            return new CaptureOutcome(false, false, false, 0, MEDAL_NONE, 0, 0, 0, state.streak, List.of());
        }
        if (pokemonUuid != null && !pokemonUuid.isBlank() && !state.seenPokemonUuids.add(pokemonUuid)) {
            return new CaptureOutcome(false, false, false, 0, state.bestMedal, 0, 0, 0, state.streak, List.of());
        }

        int safeIv = Math.clamp(ivSum, 0, MAX_IV_SUM);
        String newMedal = medalForIvSum(safeIv, cfg);
        int targetMedalBonus = medalBonus(newMedal, cfg);

        boolean firstCatch = !state.caughtToday;
        int basePaid = 0;
        int streakPaid = 0;
        int medalDiff = 0;
        boolean medalUpgraded = false;
        List<PayoutChunk> payouts = new ArrayList<>();

        if (firstCatch) {
            state.caughtToday = true;
            state.bestIvSum = safeIv;
            state.bestMedal = newMedal;
            // Advance consecutive streak once per daily cycle
            if (dailyCycle.compareTo(state.lastCatchCycle) > 0) {
                boolean consecutive = isYesterday(state.lastCatchCycle, dailyCycle);
                state.streak = consecutive ? state.streak + 1 : 1;
                state.bestStreak = Math.max(state.bestStreak, state.streak);
                state.lastCatchCycle = dailyCycle;
            }
            basePaid = Math.max(0, cfg.base_reward);
            streakPaid = streakBonusForStreak(state.streak, cfg);
            int baseAndStreak = basePaid + streakPaid;
            if (baseAndStreak > 0) {
                String baseKey = payoutKey(dailyCycle, "base");
                queuePayout(pendingRewards, payouts, baseKey, baseAndStreak);
            }
        } else {
            if (safeIv > state.bestIvSum) {
                state.bestIvSum = safeIv;
            }
            if (medalRank(newMedal) > medalRank(state.bestMedal)) {
                state.bestMedal = newMedal;
            }
        }

        if (targetMedalBonus > state.paidMedalBonus) {
            medalDiff = targetMedalBonus - state.paidMedalBonus;
            state.paidMedalBonus = targetMedalBonus;
            medalUpgraded = true;
            String medalKey = payoutKey(dailyCycle, newMedal);
            queuePayout(pendingRewards, payouts, medalKey, medalDiff);
        }

        return new CaptureOutcome(
            true,
            firstCatch,
            medalUpgraded,
            safeIv,
            newMedal,
            basePaid,
            streakPaid,
            medalDiff,
            state.streak,
            List.copyOf(payouts)
        );
    }

    private static void queuePayout(Map<String, ChallengeManager.Reward> pendingRewards,
                                    List<PayoutChunk> payouts, String key, int dollars) {
        if (dollars <= 0) return;
        if (pendingRewards != null && pendingRewards.containsKey(key)) return;
        ChallengeManager.Reward reward = new ChallengeManager.Reward();
        reward.cobble_dollars = dollars;
        reward.rare_candy = 0;
        reward.items = new HashMap<>();
        if (pendingRewards != null) {
            pendingRewards.put(key, reward);
        }
        payouts.add(new PayoutChunk(key, dollars));
    }

    private static int medalRank(String medal) {
        if (MEDAL_GOLD.equals(medal)) return 2;
        if (MEDAL_SILVER.equals(medal)) return 1;
        return 0;
    }

    private static boolean isYesterday(String previousCycle, String currentCycle) {
        if (previousCycle == null || previousCycle.isBlank() || currentCycle == null || currentCycle.isBlank()) {
            return false;
        }
        try {
            return LocalDate.parse(currentCycle).minusDays(1).toString().equals(previousCycle);
        } catch (RuntimeException ignored) {
            return false;
        }
    }

    public static View view(State state, DailySelection selection, Config config, String dailyCycle,
                            Map<String, ChallengeManager.Reward> pendingRewards) {
        Config cfg = config == null ? Config.defaults() : config;
        String cycle = dailyCycle == null ? "" : dailyCycle;
        String species = selection != null && selection.isValidFor(cycle) ? selection.species : "";
        List<String> biomes = selection != null && selection.isValidFor(cycle) && selection.biomeHints != null
            ? List.copyOf(selection.biomeHints) : List.of();
        String timeHint = selection != null && selection.isValidFor(cycle) && selection.timeHint != null
            ? selection.timeHint : "any";
        boolean caught = state != null && cycle.equals(state.cycle) && state.caughtToday;
        int bestIv = caught ? state.bestIvSum : 0;
        String bestMedal = caught && state.bestMedal != null ? state.bestMedal : MEDAL_NONE;
        int curStreak = visibleStreak(state, cycle);
        int bestSt = state == null ? 0 : Math.max(curStreak, state.bestStreak);
        boolean pending = false;
        if (pendingRewards != null && !cycle.isEmpty()) {
            String prefix = PAYOUT_PREFIX + cycle + "/";
            for (String k : pendingRewards.keySet()) {
                if (k != null && k.startsWith(prefix)) {
                    pending = true;
                    break;
                }
            }
        }
        return new View(
            cfg.isEnabled(),
            cycle,
            species,
            biomes,
            timeHint,
            caught,
            bestIv,
            bestMedal,
            curStreak,
            bestSt,
            cfg.base_reward,
            cfg.silver_iv_threshold,
            cfg.silver_bonus,
            cfg.gold_iv_threshold,
            cfg.gold_bonus,
            cfg.streak_bonus_per_day,
            cfg.max_streak_bonus,
            pending
        );
    }

    /** Curates up to 3 biome hints preferring specific habitats over generic overworld tags. */
    public static List<String> curateBiomeHints(Set<String> rawBiomes) {
        if (rawBiomes == null || rawBiomes.isEmpty()) return List.of("#cobblemon:is_overworld");
        List<String> specific = new ArrayList<>();
        List<String> generic = new ArrayList<>();
        for (String raw : rawBiomes) {
            if (raw == null || raw.isBlank()) continue;
            String norm = raw.trim().toLowerCase(Locale.ROOT);
            if (norm.equals("#cobblemon:is_overworld") || norm.equals("#minecraft:is_overworld")) {
                generic.add(norm);
            } else {
                specific.add(norm);
            }
        }
        specific.sort(String::compareTo);
        generic.sort(String::compareTo);
        List<String> chosen = !specific.isEmpty() ? specific : generic;
        return List.copyOf(chosen.subList(0, Math.min(3, chosen.size())));
    }

    /** Summarizes observed Cobblemon spawn time windows into a clean localized key. */
    public static String summarizeTimeHints(Set<String> rawTimes) {
        if (rawTimes == null || rawTimes.isEmpty()) return "any";
        Set<String> norm = new LinkedHashSet<>();
        for (String t : rawTimes) {
            if (t == null || t.isBlank()) continue;
            norm.add(t.trim().toLowerCase(Locale.ROOT));
        }
        if (norm.isEmpty() || norm.contains("any")) return "any";
        if (norm.contains("day") && norm.contains("night")) return "any";
        if (norm.size() == 1) return norm.iterator().next();
        if (norm.contains("dawn") && norm.contains("dusk") && norm.size() == 2) return "twilight";
        if (norm.contains("day")) return "day";
        if (norm.contains("night")) return "night";
        return norm.iterator().next();
    }

    /** Aggregates raw spawn entries by species ID (filtering out legendaries/mythicals). */
    public static List<SpawnCandidate> aggregateCandidates(List<RawSpawnEntry> rawEntries) {
        if (rawEntries == null || rawEntries.isEmpty()) return List.of();
        Map<String, Set<String>> biomesBySpecies = new LinkedHashMap<>();
        Map<String, Set<String>> timesBySpecies = new LinkedHashMap<>();
        for (RawSpawnEntry entry : rawEntries) {
            if (entry == null || entry.species() == null || entry.species().isBlank()) continue;
            if (entry.legendaryOrMythical()) continue;
            String sp = entry.species().toLowerCase(Locale.ROOT);
            biomesBySpecies.computeIfAbsent(sp, ignored -> new LinkedHashSet<>()).addAll(entry.biomes());
            timesBySpecies.computeIfAbsent(sp, ignored -> new LinkedHashSet<>()).add(entry.timeWindow());
        }
        List<SpawnCandidate> out = new ArrayList<>(biomesBySpecies.size());
        for (var entry : biomesBySpecies.entrySet()) {
            String sp = entry.getKey();
            out.add(new SpawnCandidate(
                sp,
                curateBiomeHints(entry.getValue()),
                summarizeTimeHints(timesBySpecies.get(sp))
            ));
        }
        out.sort(Comparator.comparing(SpawnCandidate::species));
        return List.copyOf(out);
    }

    public record RawSpawnEntry(String species, boolean legendaryOrMythical, Set<String> biomes, String timeWindow) {}
}
