package com.cobbleverse.challenges;

import com.google.gson.Gson;
import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import java.util.random.RandomGenerator;
import net.minecraft.util.Identifier;

/**
 * Server-authoritative Daily Chest unlocked after claiming a configurable number of active daily
 * challenges in the current cycle (default 5, range 1..10).
 * One chest per player per daily cycle (same 17:00 UTC rollover, never accumulates).
 * Rolls once from a weighted server config, persists before delivery, and never re-rolls on retry.
 */
public final class DailyChest {
    static final String PAYOUT_PREFIX = "DAILY_CHEST/";
    static final int DEFAULT_REQUIRED_CLAIMS = 5;
    static final int MIN_REQUIRED_CLAIMS = 1;
    static final int MAX_REQUIRED_CLAIMS = 10;
    private static final long MAX_CONFIG_BYTES = 1024L * 1024L;
    private static final int MAX_ENTRIES = 64;
    private static final int MAX_WEIGHT = 100_000;
    private static final int MAX_DOLLARS = 1_000_000;
    private static final int MAX_ITEM_COUNT = 64;

    private DailyChest() {}

    public enum Status {
        LOCKED("locked"),
        AVAILABLE("available"),
        PENDING("pending"),
        OPENED("opened");

        public final String key;
        Status(String key) { this.key = key; }
    }

    enum OpenOutcome {
        ROLLED_NEW,
        RETRY_PENDING,
        ALREADY_OPENED,
        LOCKED,
        STALE_CYCLE
    }

    public static final class Entry {
        int weight;
        int cobble_dollars;
        Map<String, Integer> items = new LinkedHashMap<>();

        Entry() {}

        static Entry dollars(int weight, int amount) {
            Entry e = new Entry();
            e.weight = weight;
            e.cobble_dollars = amount;
            e.items = new LinkedHashMap<>();
            return e;
        }

        static Entry item(int weight, String itemId, int count) {
            Entry e = new Entry();
            e.weight = weight;
            e.cobble_dollars = 0;
            e.items = new LinkedHashMap<>();
            e.items.put(itemId, count);
            return e;
        }

        ChallengeManager.Reward toReward() {
            ChallengeManager.Reward reward = new ChallengeManager.Reward();
            reward.cobble_dollars = Math.max(0, cobble_dollars);
            reward.rare_candy = 0;
            reward.items = new LinkedHashMap<>();
            if (items != null) {
                for (var entry : items.entrySet()) {
                    if (entry.getKey() != null && entry.getValue() != null && entry.getValue() > 0) {
                        reward.items.put(entry.getKey(), entry.getValue());
                    }
                }
            }
            return reward;
        }
    }

    public static final class Config {
        Integer required_claims;
        List<Entry> entries = new ArrayList<>();

        static Config defaults() {
            Config c = new Config();
            c.required_claims = DEFAULT_REQUIRED_CLAIMS;
            // Modest defaults (total weight = 100); every single outcome is strictly below an easy daily (750 CD + 1 Poke Ball).
            c.entries = new ArrayList<>(List.of(
                Entry.dollars(25, 300),
                Entry.dollars(15, 500),
                Entry.dollars(8, 700),
                Entry.item(16, "cobblemon:poke_ball", 3),
                Entry.item(12, "cobblemon:great_ball", 2),
                Entry.item(10, "cobblemon:super_potion", 2),
                Entry.item(8, "cobblemon:sitrus_berry", 2),
                Entry.item(6, "cobblemon:ultra_ball", 1)
            ));
            return c;
        }

        int requiredClaims() {
            return required_claims == null ? DEFAULT_REQUIRED_CLAIMS : required_claims;
        }

        long totalWeight() {
            long sum = 0L;
            if (entries == null) return 0L;
            for (Entry e : entries) {
                if (e != null && e.weight > 0) sum += e.weight;
            }
            return sum;
        }

        void validate(Predicate<Identifier> itemExists) throws IOException {
            if (required_claims != null
                && (required_claims < MIN_REQUIRED_CLAIMS || required_claims > MAX_REQUIRED_CLAIMS)) {
                throw new IOException("Daily chest required_claims out of range ("
                    + MIN_REQUIRED_CLAIMS + ".." + MAX_REQUIRED_CLAIMS + "): " + required_claims);
            }
            if (entries == null || entries.isEmpty() || entries.size() > MAX_ENTRIES) {
                throw new IOException("Daily chest must define between 1 and " + MAX_ENTRIES + " reward entries");
            }
            long total = 0L;
            for (int i = 0; i < entries.size(); i++) {
                Entry e = entries.get(i);
                if (e == null) throw new IOException("Null entry at index " + i);
                if (e.weight < 1 || e.weight > MAX_WEIGHT) {
                    throw new IOException("Entry " + i + " weight out of range (1.." + MAX_WEIGHT + "): " + e.weight);
                }
                if (e.cobble_dollars < 0 || e.cobble_dollars > MAX_DOLLARS) {
                    throw new IOException("Entry " + i + " cobble_dollars out of range: " + e.cobble_dollars);
                }
                boolean hasItem = false;
                if (e.items != null) {
                    for (var itemEntry : e.items.entrySet()) {
                        String rawId = itemEntry.getKey();
                        Integer count = itemEntry.getValue();
                        Identifier id = rawId == null ? null : Identifier.tryParse(rawId);
                        if (id == null || count == null || count < 1 || count > MAX_ITEM_COUNT) {
                            throw new IOException("Entry " + i + " has invalid item reward: " + rawId + " x " + count);
                        }
                        if (itemExists != null && !itemExists.test(id)) {
                            throw new IOException("Entry " + i + " references unknown item: " + rawId);
                        }
                        hasItem = true;
                    }
                }
                if (e.cobble_dollars == 0 && !hasItem) {
                    throw new IOException("Entry " + i + " must grant CobbleDollars or at least one item");
                }
                total += e.weight;
            }
            if (total <= 0L) throw new IOException("Total weight must be positive");
        }

        ChallengeManager.Reward roll(RandomGenerator rng) {
            long total = totalWeight();
            if (total <= 0L || entries == null || entries.isEmpty()) {
                return defaults().entries.getFirst().toReward();
            }
            long pick = rng.nextLong(total);
            long cursor = 0L;
            for (Entry e : entries) {
                cursor += e.weight;
                if (pick < cursor) return e.toReward();
            }
            return entries.getLast().toReward();
        }

        static Config loadOrDefault(Path path, Gson gson, Predicate<Identifier> itemExists) {
            Config fallback = defaults();
            if (path == null) return fallback;
            if (!Files.exists(path)) {
                try {
                    AtomicStateFile.write(path, gson, fallback, MAX_CONFIG_BYTES);
                } catch (IOException exception) {
                    CobbleverseChallenges.LOGGER.warn("Could not write default daily chest config to {}; using in-memory defaults.", path, exception);
                }
                return fallback;
            }
            try {
                if (Files.size(path) > MAX_CONFIG_BYTES) {
                    throw new IOException("Daily chest config exceeds 1 MiB safety limit");
                }
                Config loaded;
                try (Reader reader = Files.newBufferedReader(path, StandardCharsets.UTF_8)) {
                    loaded = gson.fromJson(reader, Config.class);
                }
                if (loaded == null) throw new IOException("Daily chest config is empty");
                loaded.validate(itemExists);
                return loaded;
            } catch (Exception exception) {
                // Never overwrite an invalid user configuration file; warn and fall back cleanly.
                CobbleverseChallenges.LOGGER.warn(
                    "Invalid daily chest configuration at {}; using default rewards without overwriting the file: {}",
                    path, exception.getMessage());
                return fallback;
            }
        }
    }

    public static final class State {
        String openedCycle = "";
        String rolledCycle = "";
        ChallengeManager.Reward rolledReward;

        void normalize() {
            if (openedCycle == null) openedCycle = "";
            if (rolledCycle == null) rolledCycle = "";
        }
    }

    public record View(
        String cycle,
        String status,
        int claimedDaily,
        int requiredDaily,
        int totalDaily,
        int rewardDollars,
        Map<String, Integer> rewardItems
    ) {
        public boolean locked() { return Status.LOCKED.key.equals(status); }
        public boolean available() { return Status.AVAILABLE.key.equals(status); }
        public boolean pending() { return Status.PENDING.key.equals(status); }
        public boolean opened() { return Status.OPENED.key.equals(status); }
        public int effectiveRequired() { return requiredDaily > 0 ? requiredDaily : totalDaily; }
        public int cappedClaimed() {
            int req = effectiveRequired();
            return req > 0 ? Math.min(Math.max(0, claimedDaily), req) : Math.max(0, claimedDaily);
        }
    }

    static String payoutKey(String cycle) {
        return PAYOUT_PREFIX + (cycle == null ? "" : cycle);
    }

    static int countClaimedDaily(List<ChallengeManager.Challenge> activeDaily, Set<String> dailyClaimed) {
        if (activeDaily == null || activeDaily.isEmpty() || dailyClaimed == null || dailyClaimed.isEmpty()) return 0;
        int count = 0;
        for (var challenge : activeDaily) {
            if (challenge != null && challenge.id != null && dailyClaimed.contains(challenge.id)) count++;
        }
        return count;
    }

    static int requiredClaims(Config config, List<ChallengeManager.Challenge> activeDaily) {
        if (activeDaily == null || activeDaily.isEmpty()) return 0;
        int configured = config == null ? DEFAULT_REQUIRED_CLAIMS : config.requiredClaims();
        return Math.min(Math.max(MIN_REQUIRED_CLAIMS, configured), activeDaily.size());
    }

    static boolean hasRequiredDailiesClaimed(Config config, List<ChallengeManager.Challenge> activeDaily, Set<String> dailyClaimed) {
        int needed = requiredClaims(config, activeDaily);
        return needed > 0 && countClaimedDaily(activeDaily, dailyClaimed) >= needed;
    }

    static Status status(State state, String dailyCycle, List<ChallengeManager.Challenge> activeDaily,
                         Set<String> dailyClaimed, Map<String, ChallengeManager.Reward> pendingRewards, Config config) {
        if (dailyCycle == null || dailyCycle.isBlank()) return Status.LOCKED;
        String key = payoutKey(dailyCycle);
        boolean isPending = pendingRewards != null && pendingRewards.containsKey(key);
        if (state != null && dailyCycle.equals(state.openedCycle)) {
            return isPending ? Status.PENDING : Status.OPENED;
        }
        if (isPending) return Status.PENDING;
        return hasRequiredDailiesClaimed(config, activeDaily, dailyClaimed) ? Status.AVAILABLE : Status.LOCKED;
    }

    static View view(State state, String dailyCycle, List<ChallengeManager.Challenge> activeDaily,
                     Set<String> dailyClaimed, Map<String, ChallengeManager.Reward> pendingRewards, Config config) {
        int total = activeDaily == null ? 0 : activeDaily.size();
        int required = requiredClaims(config, activeDaily);
        int claimed = countClaimedDaily(activeDaily, dailyClaimed);
        Status st = status(state, dailyCycle, activeDaily, dailyClaimed, pendingRewards, config);
        int dollars = 0;
        Map<String, Integer> items = Map.of();
        if ((st == Status.OPENED || st == Status.PENDING) && state != null
            && dailyCycle != null && dailyCycle.equals(state.rolledCycle) && state.rolledReward != null) {
            dollars = Math.max(0, state.rolledReward.cobble_dollars);
            if (state.rolledReward.items != null && !state.rolledReward.items.isEmpty()) {
                items = Collections.unmodifiableMap(new LinkedHashMap<>(state.rolledReward.items));
            }
        }
        return new View(dailyCycle == null ? "" : dailyCycle, st.key, claimed, required, total, dollars, items);
    }

    static OpenOutcome prepareOpen(State state, String dailyCycle, String requestCycle,
                                   List<ChallengeManager.Challenge> activeDaily, Set<String> dailyClaimed,
                                   Map<String, ChallengeManager.Reward> pendingRewards,
                                   Config config, RandomGenerator rng) {
        if (dailyCycle == null || dailyCycle.isBlank() || !dailyCycle.equals(requestCycle)) {
            return OpenOutcome.STALE_CYCLE;
        }
        state.normalize();
        String key = payoutKey(dailyCycle);
        if (dailyCycle.equals(state.openedCycle)) {
            return pendingRewards.containsKey(key) ? OpenOutcome.RETRY_PENDING : OpenOutcome.ALREADY_OPENED;
        }
        if (pendingRewards.containsKey(key)) {
            state.openedCycle = dailyCycle;
            return OpenOutcome.RETRY_PENDING;
        }
        if (!hasRequiredDailiesClaimed(config, activeDaily, dailyClaimed)) {
            return OpenOutcome.LOCKED;
        }
        Config activeConfig = config == null ? Config.defaults() : config;
        ChallengeManager.Reward rolled = activeConfig.roll(rng);
        state.openedCycle = dailyCycle;
        state.rolledCycle = dailyCycle;
        state.rolledReward = rolled;
        pendingRewards.put(key, rolled);
        return OpenOutcome.ROLLED_NEW;
    }
}
