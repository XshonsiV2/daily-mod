/*
 * Decompiled with CFR 0.152.
 */
package com.cobbleverse.challenges;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.io.InputStreamReader;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.ToIntFunction;
import java.util.regex.Pattern;
import net.minecraft.item.Item;
import net.minecraft.item.ItemConvertible;
import net.minecraft.item.ItemStack;
import net.minecraft.registry.Registries;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.stat.Stat;
import net.minecraft.stat.Stats;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;
import net.minecraft.util.WorldSavePath;

public final class ChallengeManager {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final int DAILY_COUNT = 10;
    private static final int WEEKLY_COUNT = 5;
    private static final int MAX_CATALOG_SIZE = 5_000;
    private static final long MAX_CATALOG_BYTES = 8L * 1024 * 1024;
    private static final int MAX_CHALLENGE_AMOUNT = 100_000;
    private static final int MAX_REWARD_CURRENCY = 1_000_000;
    private static final Pattern CHALLENGE_ID = Pattern.compile("[a-z0-9][a-z0-9_-]{0,63}");
    private static final Set<String> DIFFICULTIES = Set.of("easy", "normal", "hard", "elite");
    private static final Set<String> ACTIONS = Set.of(
        "catch", "defeat", "evolve", "breed", "trade", "fish", "mine", "craft", "explore", "heal", "battle"
    );
    private static final Set<String> POKEMON_TYPES = Set.of(
        "normal", "fire", "water", "electric", "grass", "ice", "fighting", "poison", "ground",
        "flying", "psychic", "bug", "rock", "ghost", "dragon", "dark", "steel", "fairy"
    );
    private MinecraftServer server;
    private final List<Challenge> catalog = new ArrayList<Challenge>();
    private final List<Challenge> activeDaily = new ArrayList<Challenge>();
    private final List<Challenge> activeWeekly = new ArrayList<Challenge>();
    private final Map<UUID, PlayerState> players = new HashMap<UUID, PlayerState>();
    private final Set<UUID> pendingSync = new HashSet<>();
    private String dailyCycle = "";
    private String weeklyCycle = "";
    private List<String> savedDailyIds;
    private List<String> savedWeeklyIds;
    private Set<String> activeActions = Set.of();
    private Map<String, Stat<Item>> trackedCraftItems = Map.of();
    private boolean tracksGenericCrafting;
    private Set<String> trackedBiomes = Set.of();
    private boolean dirty;
    private long nextSaveAttemptNanos;

    public void start(MinecraftServer server) {
        this.server = server;
        this.catalog.clear();
        this.activeDaily.clear();
        this.activeWeekly.clear();
        this.players.clear();
        this.pendingSync.clear();
        this.dailyCycle = "";
        this.weeklyCycle = "";
        this.savedDailyIds = null;
        this.savedWeeklyIds = null;
        this.updateTrackedObjectives();
        this.dirty = false;
        this.nextSaveAttemptNanos = 0L;
        this.loadState();
        this.reloadCatalog(false);
        if (this.refreshActiveCycles()) {
            this.dirty = true;
        }
        boolean changed = false;
        for (ServerPlayerEntity player : server.getPlayerManager().getPlayerList()) {
            changed |= this.reconcile(player);
            this.trackCrafting(player);
            this.sync(player);
        }
        if (changed || this.dirty) {
            this.saveProgress();
        }
    }

    public void stop() {
        this.saveProgress();
        this.server = null;
    }

    public void tick(MinecraftServer server) {
        if (this.refreshActiveCycles()) {
            for (ServerPlayerEntity player : server.getPlayerManager().getPlayerList()) {
                this.reconcile(player);
                this.trackCrafting(player);
                this.pendingSync.add(player.getUuid());
            }
        }
        long now = System.nanoTime();
        if (this.dirty && now >= this.nextSaveAttemptNanos) {
            if (!this.saveProgress()) {
                this.nextSaveAttemptNanos = now + 5_000_000_000L;
            }
        }
        for (UUID playerId : this.pendingSync) {
            ServerPlayerEntity player = server.getPlayerManager().getPlayer(playerId);
            if (player != null) {
                this.sync(player);
            }
        }
        this.pendingSync.clear();
    }

    public void onJoin(ServerPlayerEntity player) {
        if (this.reconcile(player)) {
            this.saveProgress();
        }
        this.trackCrafting(player);
        this.sync(player);
    }

    public boolean reloadCatalog() {
        return this.reloadCatalog(true);
    }

    private boolean reloadCatalog(boolean syncPlayers) {
        Path relative = Path.of("config/cobbleverse_challenges/catalog.json");
        Path config = this.server == null ? relative : this.server.getSavePath(WorldSavePath.ROOT).resolve(relative);
        try {
            boolean creating = !Files.exists(config);
            JsonObject configured = creating ? readBundledCatalog("catalog.json") : readCatalog(config);
            List<Challenge> previousCatalog = this.parseCatalog(configured);
            List<Challenge> nextCatalog = previousCatalog;
            List<String> dailyIds = this.previousIds(this.activeDaily, this.savedDailyIds, previousCatalog,
                ChallengePeriod.DAILY, DAILY_COUNT, this.dailyCycle);
            List<String> weeklyIds = this.previousIds(this.activeWeekly, this.savedWeeklyIds, previousCatalog,
                ChallengePeriod.WEEKLY, WEEKLY_COUNT, this.weeklyCycle);
            List<Challenge> nextDaily = restoreSelection(dailyIds, previousCatalog, previousCatalog,
                ChallengePeriod.DAILY, this.dailyCycle);
            List<Challenge> nextWeekly = restoreSelection(weeklyIds, previousCatalog, previousCatalog,
                ChallengePeriod.WEEKLY, this.weeklyCycle);
            if (creating) {
                ChallengeCatalogUpgrade.markCurrent(configured);
                AtomicStateFile.write(config, GSON, configured, MAX_CATALOG_BYTES);
            } else {
                try {
                    if (ChallengeCatalogUpgrade.needsUpgrade(configured)) {
                        JsonObject merged = ChallengeCatalogUpgrade.merge(
                            configured, readBundledCatalog("catalog.json"), readBundledCatalog("catalog-v1.json")
                        );
                        List<Challenge> validated = this.parseCatalog(merged);
                        List<String> keptDaily = challengeIds(nextDaily);
                        List<String> keptWeekly = challengeIds(nextWeekly);
                        List<Challenge> migratedDaily = restoreSelection(keptDaily, validated, previousCatalog,
                            ChallengePeriod.DAILY, this.dailyCycle);
                        List<Challenge> migratedWeekly = restoreSelection(keptWeekly, validated, previousCatalog,
                            ChallengePeriod.WEEKLY, this.weeklyCycle);
                        Path state = this.statePath();
                        if (state != null && (!this.dailyCycle.isEmpty() || !this.weeklyCycle.isEmpty())) {
                            // Save the pre-upgrade draw before changing its source pool so a restart cannot redraw it.
                            this.writeProgress(state, keptDaily, keptWeekly);
                        }
                        AtomicStateFile.write(config, GSON, merged, MAX_CATALOG_BYTES);
                        nextCatalog = validated;
                        nextDaily = migratedDaily;
                        nextWeekly = migratedWeekly;
                        CobbleverseChallenges.LOGGER.info("Updated challenge catalog at {}.", config);
                    }
                } catch (Exception exception) {
                    CobbleverseChallenges.LOGGER.error("Could not upgrade challenge catalog at {}; using the configured catalog.", config, exception);
                }
            }
            this.catalog.clear();
            this.catalog.addAll(nextCatalog);
            this.activeDaily.clear();
            this.activeDaily.addAll(nextDaily);
            this.activeWeekly.clear();
            this.activeWeekly.addAll(nextWeekly);
            this.savedDailyIds = null;
            this.savedWeeklyIds = null;
            this.updateTrackedObjectives();
            this.dirty |= !dailyIds.equals(challengeIds(nextDaily)) || !weeklyIds.equals(challengeIds(nextWeekly));
            CobbleverseChallenges.LOGGER.info("Loaded {} validated challenges.", this.catalog.size());
            if (syncPlayers && this.server != null) {
                for (ServerPlayerEntity player : this.server.getPlayerManager().getPlayerList()) {
                    this.trackCrafting(player);
                    this.sync(player);
                }
            }
            return true;
        }
        catch (Exception exception) {
            CobbleverseChallenges.LOGGER.error("Could not load challenge catalog from {}; keeping the previous catalog.", config, exception);
            return false;
        }
    }

    private static JsonObject readCatalog(Path config) throws IOException {
        if (Files.size(config) > MAX_CATALOG_BYTES) {
            throw new IOException("Catalog exceeds the 8 MiB safety limit");
        }
        try (var reader = Files.newBufferedReader(config, StandardCharsets.UTF_8)) {
            return JsonParser.parseReader(reader).getAsJsonObject();
        }
    }

    private static JsonObject readBundledCatalog(String name) throws IOException {
        try (var input = ChallengeManager.class.getResourceAsStream("/assets/cobbleverse_challenges/" + name)) {
            if (input == null) {
                throw new IOException("Bundled catalog " + name + " is missing");
            }
            return JsonParser.parseReader(new InputStreamReader(input, StandardCharsets.UTF_8)).getAsJsonObject();
        }
    }

    private List<Challenge> parseCatalog(JsonObject root) throws IOException {
        CatalogFile file = GSON.fromJson(root, CatalogFile.class);
        if (file == null || file.challenges == null) {
            throw new IOException("Catalog must contain a challenges array");
        }
        List<Challenge> challenges = java.util.Arrays.asList(file.challenges);
        this.validateCatalog(challenges);
        return challenges;
    }

    private void validateCatalog(List<Challenge> challenges) throws IOException {
        if (challenges.isEmpty() || challenges.size() > MAX_CATALOG_SIZE) {
            throw new IOException("Catalog size must be between 1 and " + MAX_CATALOG_SIZE);
        }
        Set<String> ids = new HashSet<>();
        for (Challenge challenge : challenges) {
            if (challenge == null || challenge.id == null || !CHALLENGE_ID.matcher(challenge.id).matches() || !ids.add(challenge.id)) {
                throw new IOException("Catalog contains a missing, invalid, or duplicate challenge ID");
            }
            if (challenge.period == null || challenge.action == null || !ACTIONS.contains(challenge.action.toLowerCase(Locale.ROOT))) {
                throw new IOException("Challenge " + challenge.id + " has an unsupported period or action");
            }
            challenge.action = challenge.action.toLowerCase(Locale.ROOT);
            this.validateFilter(challenge);
            if (challenge.title == null || challenge.title.isBlank() || challenge.title.length() > 128
                || challenge.description == null || challenge.description.isBlank() || challenge.description.length() > 512) {
                throw new IOException("Challenge " + challenge.id + " needs a bounded title and description");
            }
            if (challenge.difficulty == null || !DIFFICULTIES.contains(challenge.difficulty.toLowerCase(Locale.ROOT))) {
                throw new IOException("Challenge " + challenge.id + " has an unsupported difficulty");
            }
            if (challenge.amount <= 0 || challenge.amount > MAX_CHALLENGE_AMOUNT || challenge.weight <= 0 || challenge.weight > MAX_CHALLENGE_AMOUNT) {
                throw new IOException("Challenge " + challenge.id + " has an out-of-range amount or weight");
            }
            if (challenge.rewards == null || challenge.rewards.cobble_dollars < 0
                || challenge.rewards.cobble_dollars > MAX_REWARD_CURRENCY
                || challenge.rewards.rare_candy < 0 || challenge.rewards.rare_candy > 999) {
                throw new IOException("Challenge " + challenge.id + " has invalid rewards");
            }
            if (challenge.rewards.items == null) {
                challenge.rewards.items = new HashMap<>();
            }
            if (challenge.rewards.items.size() > 64) {
                throw new IOException("Challenge " + challenge.id + " has too many item rewards");
            }
            for (Map.Entry<String, Integer> reward : challenge.rewards.items.entrySet()) {
                Identifier itemId = reward.getKey() == null ? null : Identifier.tryParse(reward.getKey());
                if (itemId == null || !Registries.ITEM.containsId(itemId) || reward.getValue() == null
                    || reward.getValue() < 0 || reward.getValue() > 999) {
                    throw new IOException("Challenge " + challenge.id + " has invalid item reward " + reward.getKey());
                }
            }
            if (challenge.rewards.rare_candy > 0 && !Registries.ITEM.containsId(Identifier.of("cobblemon", "rare_candy"))) {
                throw new IOException("Cobblemon rare candy is not registered");
            }
        }
    }

    private void validateFilter(Challenge challenge) throws IOException {
        if (challenge.filters == null) {
            return;
        }
        String key = switch (challenge.action) {
            case "catch", "defeat" -> "pokemon_type";
            case "mine" -> "block";
            case "craft" -> "item";
            case "explore" -> "biome";
            default -> "";
        };
        JsonElement filter = challenge.filters.get(key);
        if (key.isEmpty() || challenge.filters.size() != 1 || filter == null
            || !filter.isJsonPrimitive() || !filter.getAsJsonPrimitive().isString()) {
            throw new IOException("Challenge " + challenge.id + " has unsupported filters for " + challenge.action);
        }
        String value = filter.getAsString();
        if (key.equals("pokemon_type")) {
            challenge.filterValue = value.toLowerCase(Locale.ROOT);
            if (!POKEMON_TYPES.contains(challenge.filterValue)) {
                throw new IOException("Challenge " + challenge.id + " has an unknown Pokémon type " + value);
            }
            return;
        }
        Identifier id = Identifier.tryParse(value);
        boolean registered = id != null && switch (key) {
            case "block" -> Registries.BLOCK.containsId(id);
            case "item" -> Registries.ITEM.containsId(id);
            case "biome" -> this.server != null && this.server.getRegistryManager().get(RegistryKeys.BIOME).containsId(id);
            default -> false;
        };
        if (!registered) {
            throw new IOException("Challenge " + challenge.id + " has an unknown " + key + " " + value);
        }
        challenge.filterValue = id.toString();
    }

    private boolean refreshActiveCycles() {
        ZonedDateTime now = ZonedDateTime.now(ZoneOffset.UTC);
        String nextDaily = ChallengeManager.dailyCycleKey(now);
        String nextWeekly = ChallengeManager.weeklyCycleKey(now);
        boolean changed = false;
        if (!nextDaily.equals(this.dailyCycle)) {
            this.dailyCycle = nextDaily;
            this.savedDailyIds = null;
            this.activeDaily.clear();
            this.activeDaily.addAll(select(this.catalog, ChallengePeriod.DAILY, DAILY_COUNT, nextDaily));
            CobbleverseChallenges.LOGGER.info("Nuevo ciclo diario {} con {} misiones.", (Object)this.dailyCycle, (Object)this.activeDaily.size());
            changed = true;
        }
        if (!nextWeekly.equals(this.weeklyCycle)) {
            this.weeklyCycle = nextWeekly;
            this.savedWeeklyIds = null;
            this.activeWeekly.clear();
            this.activeWeekly.addAll(select(this.catalog, ChallengePeriod.WEEKLY, WEEKLY_COUNT, nextWeekly));
            CobbleverseChallenges.LOGGER.info("Nuevo ciclo semanal {} con {} misiones.", (Object)this.weeklyCycle, (Object)this.activeWeekly.size());
            changed = true;
        }
        if (changed) {
            this.updateTrackedObjectives();
            this.dirty = true;
        }
        return changed;
    }

    private List<String> previousIds(List<Challenge> active, List<String> saved, List<Challenge> configured,
                                     ChallengePeriod period, int count, String cycle) {
        if (cycle.isEmpty()) {
            return List.of();
        }
        if (!this.catalog.isEmpty()) {
            return challengeIds(active);
        }
        if (saved != null) {
            return saved.stream().filter(id -> id != null && CHALLENGE_ID.matcher(id).matches())
                .distinct().limit(count).toList();
        }
        return challengeIds(select(configured, period, count, cycle));
    }

    static List<String> challengeIds(List<Challenge> challenges) {
        return challenges.stream().map(challenge -> challenge.id).toList();
    }

    static List<Challenge> restoreSelection(List<String> previousIds, List<Challenge> catalog,
                                            List<Challenge> fallbackPool, ChallengePeriod period, String cycle) {
        if (previousIds.isEmpty()) {
            return List.of();
        }
        Map<String, Challenge> byId = new HashMap<>();
        for (Challenge challenge : catalog) {
            byId.put(challenge.id, challenge);
        }
        ArrayList<Challenge> restored = new ArrayList<>();
        Set<String> restoredIds = new HashSet<>();
        for (String id : previousIds) {
            Challenge current = byId.get(id);
            if (current != null && current.period == period && restoredIds.add(id)) {
                restored.add(current);
            }
        }
        if (restored.size() < previousIds.size()) {
            for (Challenge candidate : select(fallbackPool, period, previousIds.size(), cycle)) {
                Challenge current = byId.get(candidate.id);
                if (current != null && current.period == period && restoredIds.add(current.id)) {
                    restored.add(current);
                }
                if (restored.size() == previousIds.size()) {
                    break;
                }
            }
        }
        return restored;
    }

    private static List<Challenge> select(List<Challenge> catalog, ChallengePeriod period, int count, String cycleKey) {
        ArrayList<Challenge> pool = new ArrayList<>();
        for (Challenge challenge : catalog) {
            if (challenge.period != period) continue;
            pool.add(challenge);
        }
        pool.sort((left, right) -> left.id.compareTo(right.id));
        return ChallengeRules.selectWeighted(pool, count, cycleKey, period.name(), challenge -> challenge.weight);
    }

    public static String dailyCycleKey(ZonedDateTime now) {
        return ChallengeRules.dailyCycleKey(now);
    }

    public static String weeklyCycleKey(ZonedDateTime now) {
        return ChallengeRules.weeklyCycleKey(now);
    }

    private boolean reconcile(ServerPlayerEntity player) {
        PlayerState state = this.players.computeIfAbsent(player.getUuid(), ignored -> new PlayerState());
        if (state.dailyProgress == null) {
            state.dailyProgress = new HashMap<String, Integer>();
        }
        if (state.weeklyProgress == null) {
            state.weeklyProgress = new HashMap<String, Integer>();
        }
        if (state.dailyClaimed == null) {
            state.dailyClaimed = new HashSet<String>();
        }
        if (state.weeklyClaimed == null) {
            state.weeklyClaimed = new HashSet<String>();
        }
        if (state.dailyVisited == null) {
            state.dailyVisited = new HashSet<String>();
        }
        if (state.weeklyVisited == null) {
            state.weeklyVisited = new HashSet<String>();
        }
        if (state.craftedByItem == null) {
            state.craftedByItem = new HashMap<>();
        }
        if (state.history == null) {
            state.history = new ArrayList<HistoryEntry>();
        }
        if (!state.normalized) {
            state.dailyProgress.entrySet().removeIf(entry -> entry.getKey() == null || entry.getValue() == null || entry.getValue() < 0);
            state.weeklyProgress.entrySet().removeIf(entry -> entry.getKey() == null || entry.getValue() == null || entry.getValue() < 0);
            state.history.removeIf(java.util.Objects::isNull);
            if (state.history.size() > 100) {
                state.history.subList(100, state.history.size()).clear();
            }
            state.normalized = true;
        }
        boolean changed = false;
        if (!this.dailyCycle.equals(state.dailyCycle)) {
            state.dailyCycle = this.dailyCycle;
            state.dailyProgress.clear();
            state.dailyClaimed.clear();
            state.dailyVisited.clear();
            changed = true;
        }
        if (!this.weeklyCycle.equals(state.weeklyCycle)) {
            state.weeklyCycle = this.weeklyCycle;
            state.weeklyProgress.clear();
            state.weeklyClaimed.clear();
            state.weeklyVisited.clear();
            changed = true;
        }
        return changed;
    }

    public void record(ServerPlayerEntity player, String action) {
        this.record(player, action, 1);
    }

    public void record(ServerPlayerEntity player, String action, int amount) {
        this.record(player, action, amount, Set.of());
    }

    public void recordPokemon(ServerPlayerEntity player, String action, Set<String> types) {
        Set<String> normalized = new HashSet<>();
        if (types != null) {
            for (String type : types) {
                if (type != null) {
                    normalized.add(type.toLowerCase(Locale.ROOT));
                }
            }
        }
        this.record(player, action, 1, normalized);
    }

    public void recordMinedBlock(ServerPlayerEntity player, String blockId) {
        this.record(player, "mine", 1, blockId == null ? Set.of() : Set.of(blockId));
    }

    private void record(ServerPlayerEntity player, String action, int amount, Set<String> targets) {
        if (player == null || amount <= 0 || action == null) {
            return;
        }
        String actionKey = action.toLowerCase(Locale.ROOT);
        MinecraftServer currentServer = this.server;
        if (currentServer == null || !ACTIONS.contains(actionKey)) {
            return;
        }
        if (!currentServer.isOnThread()) {
            currentServer.execute(() -> this.record(player, actionKey, amount, targets));
            return;
        }
        boolean stateChanged = this.reconcile(player);
        PlayerState state = this.players.get(player.getUuid());
        ToIntFunction<Challenge> gained = challenge -> challenge.matchesTarget(targets) ? amount : 0;
        boolean changed = updateProgress(this.activeDaily, state.dailyProgress, state.dailyClaimed, actionKey, gained)
            | updateProgress(this.activeWeekly, state.weeklyProgress, state.weeklyClaimed, actionKey, gained);
        this.markProgress(player, stateChanged, changed);
    }

    static boolean updateProgress(List<Challenge> challenges, Map<String, Integer> progress, Set<String> claimed,
                                  String action, ToIntFunction<Challenge> gained) {
        boolean changed = false;
        for (Challenge challenge : challenges) {
            if (!challenge.action.equals(action) || claimed.contains(challenge.id)) continue;
            int before = progress.getOrDefault(challenge.id, 0);
            if (before >= challenge.amount) continue;
            int after = ChallengeRules.advanceProgress(before, gained.applyAsInt(challenge), challenge.amount);
            if (after == before) continue;
            progress.put(challenge.id, after);
            changed = true;
        }
        return changed;
    }

    private void markProgress(ServerPlayerEntity player, boolean stateChanged, boolean progressChanged) {
        if (progressChanged) {
            this.pendingSync.add(player.getUuid());
        }
        this.dirty |= stateChanged || progressChanged;
    }

    public void recordExploration(ServerPlayerEntity player) {
        boolean stateChanged = this.reconcile(player);
        PlayerState state = this.players.get(player.getUuid());
        if (!hasActiveAction("explore")) {
            if (stateChanged) {
                this.saveProgress();
            }
            return;
        }
        String region = player.getWorld().getRegistryKey().getValue() + ":" + (player.getChunkPos().x >> 2)
            + ":" + (player.getChunkPos().z >> 2);
        String biome = null;
        if (!this.trackedBiomes.isEmpty()) {
            biome = player.getWorld().getBiome(player.getBlockPos()).getKey()
                .map(key -> key.getValue().toString()).orElse(null);
        }
        String matchingBiome = biome != null && this.trackedBiomes.contains(biome) ? biome : null;
        boolean changed = updateExploration(this.activeDaily, state.dailyProgress, state.dailyClaimed,
            state.dailyVisited, region, matchingBiome)
            | updateExploration(this.activeWeekly, state.weeklyProgress, state.weeklyClaimed,
                state.weeklyVisited, region, matchingBiome);
        this.markProgress(player, stateChanged, changed);
    }

    static boolean updateExploration(List<Challenge> challenges, Map<String, Integer> progress, Set<String> claimed,
                                     Set<String> visited, String region, String biome) {
        boolean newRegion = visited.add(region);
        boolean newBiomeRegion = biome != null && visited.add(biome + "@" + region);
        if (!newRegion && !newBiomeRegion) {
            return false;
        }
        return updateProgress(challenges, progress, claimed, "explore", challenge -> {
            if (challenge.filterValue == null) {
                return newRegion ? 1 : 0;
            }
            return newBiomeRegion && challenge.filterValue.equals(biome) ? 1 : 0;
        });
    }

    public void trackFishing(ServerPlayerEntity player) {
        boolean stateChanged = this.reconcile(player);
        PlayerState state = this.players.get(player.getUuid());
        if (!hasActiveAction("fish")) {
            state.fishTotal = -1L;
            if (stateChanged) {
                this.saveProgress();
            }
            return;
        }
        long total = player.getStatHandler().getStat(Stats.CUSTOM.getOrCreateStat(Stats.FISH_CAUGHT));
        if (state.fishTotal < 0L) {
            state.fishTotal = total;
            if (stateChanged) {
                this.saveProgress();
            }
            return;
        }
        long gained = Math.max(0L, total - state.fishTotal);
        state.fishTotal = total;
        if (gained > 0L) {
            this.record(player, "fish", (int)Math.min(Integer.MAX_VALUE, gained));
        } else if (stateChanged) {
            this.saveProgress();
        }
    }

    public void trackCrafting(ServerPlayerEntity player) {
        boolean stateChanged = this.reconcile(player);
        PlayerState state = this.players.get(player.getUuid());
        int genericGain = 0;
        if (this.tracksGenericCrafting) {
            long total = 0L;
            for (Item item : Registries.ITEM) {
                total += player.getStatHandler().getStat(Stats.CRAFTED.getOrCreateStat(item));
            }
            if (state.craftedTotal >= 0L) {
                genericGain = (int) Math.clamp(total - state.craftedTotal, 0L, Integer.MAX_VALUE);
            }
            state.craftedTotal = total;
        } else {
            state.craftedTotal = -1L;
        }
        stateChanged |= state.craftedByItem.keySet().retainAll(this.trackedCraftItems.keySet());
        Map<String, Integer> itemGains = new HashMap<>();
        for (Map.Entry<String, Stat<Item>> tracked : this.trackedCraftItems.entrySet()) {
            String itemId = tracked.getKey();
            int total = player.getStatHandler().getStat(tracked.getValue());
            Integer previous = state.craftedByItem.put(itemId, total);
            if (previous == null) {
                stateChanged = true;
            } else if (total > previous) {
                itemGains.put(itemId, total - previous);
            }
        }
        if (genericGain == 0 && itemGains.isEmpty()) {
            this.markProgress(player, stateChanged, false);
            return;
        }
        int allItems = genericGain;
        ToIntFunction<Challenge> gained = challenge -> challenge.filterValue == null
            ? allItems : itemGains.getOrDefault(challenge.filterValue, 0);
        boolean changed = updateProgress(this.activeDaily, state.dailyProgress, state.dailyClaimed, "craft", gained)
            | updateProgress(this.activeWeekly, state.weeklyProgress, state.weeklyClaimed, "craft", gained);
        this.markProgress(player, stateChanged, changed);
    }

    private void updateTrackedObjectives() {
        this.tracksGenericCrafting = false;
        Map<String, Stat<Item>> craftItems = new HashMap<>();
        Set<String> biomes = new HashSet<>();
        Set<String> actions = new HashSet<>();
        List<Challenge> active = new ArrayList<>(this.activeDaily);
        active.addAll(this.activeWeekly);
        for (Challenge challenge : active) {
            actions.add(challenge.action);
            if (challenge.action.equals("craft")) {
                if (challenge.filterValue == null) {
                    this.tracksGenericCrafting = true;
                } else {
                    craftItems.computeIfAbsent(challenge.filterValue, id ->
                        Stats.CRAFTED.getOrCreateStat(Registries.ITEM.get(Identifier.of(id)))
                    );
                }
            } else if (challenge.action.equals("explore") && challenge.filterValue != null) {
                biomes.add(challenge.filterValue);
            }
        }
        this.activeActions = Set.copyOf(actions);
        this.trackedCraftItems = Map.copyOf(craftItems);
        this.trackedBiomes = Set.copyOf(biomes);
    }

    private boolean hasActiveAction(String action) {
        return this.activeActions.contains(action);
    }

    public boolean claim(ServerPlayerEntity player, String challengeId) {
        boolean cycleChanged = this.reconcile(player);
        if (cycleChanged) {
            this.saveProgress();
        }
        Challenge challenge = this.findActive(challengeId);
        if (challenge == null) {
            player.sendMessage(Text.translatable("message.cobbleverse_challenges.not_active"), false);
            return false;
        }
        PlayerState state = this.players.get(player.getUuid());
        boolean daily = challenge.period == ChallengePeriod.DAILY;
        Map<String, Integer> progress = daily ? state.dailyProgress : state.weeklyProgress;
        Set<String> claimed = daily ? state.dailyClaimed : state.weeklyClaimed;
        if (!ChallengeRules.canClaim(progress.getOrDefault(challenge.id, 0), challenge.amount, claimed.contains(challenge.id))) {
            player.sendMessage(Text.translatable("message.cobbleverse_challenges.not_complete"), false);
            return false;
        }
        claimed.add(challenge.id);
        HistoryEntry history = new HistoryEntry();
        history.id = challenge.id;
        history.title = challenge.title;
        history.description = Text.translatable(
            daily ? "screen.cobbleverse_challenges.daily" : "screen.cobbleverse_challenges.weekly"
        ).getString() + " \u2022 " + (daily ? this.dailyCycle : this.weeklyCycle);
        history.difficulty = challenge.difficulty;
        history.action = challenge.action;
        history.progress = history.amount = Math.max(0, challenge.amount);
        history.claimed = true;
        state.history.add(0, history);
        HistoryEntry evicted = state.history.size() > 100 ? state.history.remove(state.history.size() - 1) : null;
        this.dirty = true;
        if (!this.saveProgress()) {
            claimed.remove(challenge.id);
            state.history.remove(history);
            if (evicted != null) {
                state.history.add(evicted);
            }
            player.sendMessage(Text.translatable("message.cobbleverse_challenges.save_failed"), false);
            return false;
        }
        boolean rewardsDelivered = this.giveRewards(player, challenge);
        if (rewardsDelivered) {
            player.sendMessage(Text.translatable("message.cobbleverse_challenges.claimed", challenge.title), true);
        } else {
            player.sendMessage(Text.translatable("message.cobbleverse_challenges.reward_error"), false);
        }
        this.sync(player);
        return true;
    }

    private Challenge findActive(String id) {
        for (Challenge challenge : this.activeDaily) {
            if (!challenge.id.equals(id)) continue;
            return challenge;
        }
        for (Challenge challenge : this.activeWeekly) {
            if (!challenge.id.equals(id)) continue;
            return challenge;
        }
        return null;
    }

    private boolean giveRewards(ServerPlayerEntity player, Challenge challenge) {
        boolean success = true;
        int cobbleDollars = challenge.rewards == null ? 0 : Math.max(0, challenge.rewards.cobble_dollars);
        if (cobbleDollars > 0 && !this.addCobbleDollars(player, cobbleDollars)) {
            CobbleverseChallenges.LOGGER.error("Could not deliver {} CobbleDollars to player {} for challenge {}.", cobbleDollars, player.getUuid(), challenge.id);
            success = false;
        }
        if (challenge.rewards != null && challenge.rewards.rare_candy > 0) {
            success &= this.giveItem(player, "cobblemon:rare_candy", challenge.rewards.rare_candy);
        }
        if (challenge.rewards != null && challenge.rewards.items != null) {
            for (Map.Entry<String, Integer> entry : challenge.rewards.items.entrySet()) {
                success &= this.giveItem(player, entry.getKey(), Math.max(0, entry.getValue()));
            }
        }
        return success;
    }

    private boolean addCobbleDollars(ServerPlayerEntity player, int amount) {
        try {
            Class<?> api = Class.forName("fr.harmex.cobbledollars.common.utils.CobbleDollarsPlayer", false, player.getClass().getClassLoader());
            if (!api.isInstance(player)) {
                return false;
            }
            BigInteger balance = (BigInteger)api.getMethod("cobbleDollars$getCobbleDollars", new Class[0]).invoke((Object)player, new Object[0]);
            api.getMethod("cobbleDollars$setCobbleDollars", BigInteger.class).invoke((Object)player, balance.add(BigInteger.valueOf(amount)));
            return true;
        }
        catch (LinkageError | ReflectiveOperationException | RuntimeException exception) {
            CobbleverseChallenges.LOGGER.error("No se pudo acceder a la API de CobbleDollars.", exception);
            return false;
        }
    }

    private boolean giveItem(ServerPlayerEntity player, String itemId, int count) {
        int stackSize;
        if (count <= 0) {
            return true;
        }
        if (itemId == null) {
            return false;
        }
        Identifier id = Identifier.tryParse((String)itemId);
        if (id == null || !Registries.ITEM.containsId(id)) {
            CobbleverseChallenges.LOGGER.error("Skipping invalid reward item ID: {}", itemId);
            return false;
        }
        Item item = (Item)Registries.ITEM.get(id);
        for (int remaining = count; remaining > 0; remaining -= stackSize) {
            stackSize = Math.min(remaining, item.getMaxCount());
            ItemStack stack = new ItemStack((ItemConvertible)item, stackSize);
            if (!player.getInventory().insertStack(stack) && player.dropItem(stack, false) == null) {
                CobbleverseChallenges.LOGGER.error("Could not deliver item {} to player {} for challenge.", itemId, player.getUuid());
                return false;
            }
        }
        return true;
    }

    public void handleClientRequest(ServerPlayerEntity player, String request) {
        if (player == null || request == null || request.length() > 128 || this.server == null || !this.server.isOnThread()) {
            return;
        }
        PlayerState state = this.players.computeIfAbsent(player.getUuid(), ignored -> new PlayerState());
        long now = System.nanoTime();
        if (state.lastRequestNanos != 0L && now - state.lastRequestNanos < 250_000_000L) {
            return;
        }
        state.lastRequestNanos = now;
        if (request.equals("sync")) {
            this.sync(player);
        } else if (request.startsWith("claim:")) {
            String id = request.substring("claim:".length());
            if (CHALLENGE_ID.matcher(id).matches()) {
                this.claim(player, id);
            }
        }
    }

    public void sync(ServerPlayerEntity player) {
        ChallengeNetworking.send(player, "sync:" + this.snapshot(player));
    }

    public String snapshot(ServerPlayerEntity player) {
        if (this.reconcile(player)) {
            this.dirty = true;
            this.saveProgress();
        }
        PlayerState state = this.players.get(player.getUuid());
        JsonObject root = new JsonObject();
        root.addProperty("dailyReset", (Number)this.nextDailyReset().toEpochMilli());
        root.addProperty("weeklyReset", (Number)this.nextWeeklyReset().toEpochMilli());
        root.add("daily", (JsonElement)this.view(this.activeDaily, state.dailyProgress, state.dailyClaimed));
        root.add("weekly", (JsonElement)this.view(this.activeWeekly, state.weeklyProgress, state.weeklyClaimed));
        root.add("history", (JsonElement)GSON.toJsonTree(state.history).getAsJsonArray());
        return GSON.toJson((JsonElement)root);
    }

    private JsonArray view(List<Challenge> challenges, Map<String, Integer> progress, Set<String> claimed) {
        JsonArray result = new JsonArray();
        for (Challenge challenge : challenges) {
            JsonObject item = new JsonObject();
            item.addProperty("id", challenge.id);
            item.addProperty("title", challenge.title == null ? challenge.id : challenge.title);
            item.addProperty("description", challenge.description == null ? "" : challenge.description);
            item.addProperty("difficulty", challenge.difficulty == null ? "" : challenge.difficulty);
            item.addProperty("action", challenge.action == null ? "" : challenge.action);
            item.addProperty("amount", (Number)Math.max(0, challenge.amount));
            item.addProperty("progress", (Number)Math.min(Math.max(0, challenge.amount), progress.getOrDefault(challenge.id, 0)));
            item.addProperty("claimed", Boolean.valueOf(claimed.contains(challenge.id)));
            item.addProperty("cobbleDollars", (Number)(challenge.rewards == null ? 0 : Math.max(0, challenge.rewards.cobble_dollars)));
            item.addProperty("rareCandy", (Number)(challenge.rewards == null ? 0 : Math.max(0, challenge.rewards.rare_candy)));
            item.add("items", (JsonElement)(challenge.rewards == null || challenge.rewards.items == null ? new JsonObject() : GSON.toJsonTree(challenge.rewards.items).getAsJsonObject()));
            result.add((JsonElement)item);
        }
        return result;
    }

    private Instant nextDailyReset() {
        ZonedDateTime reset;
        ZonedDateTime now = ZonedDateTime.now(ZoneOffset.UTC);
        reset = now.withHour(17).withMinute(0).withSecond(0).withNano(0);
        return (now.isBefore(reset) ? reset : reset.plusDays(1L)).toInstant();
    }

    private Instant nextWeeklyReset() {
        ZonedDateTime reset;
        ZonedDateTime now = ZonedDateTime.now(ZoneOffset.UTC);
        if (now.isBefore(reset = now.with(java.time.temporal.ChronoField.DAY_OF_WEEK, 1L).withHour(17).withMinute(0).withSecond(0).withNano(0))) {
            return reset.toInstant();
        }
        return reset.plusWeeks(1L).toInstant();
    }

    public MinecraftServer server() {
        return this.server;
    }

    public String status() {
        return "UTC: " + String.valueOf(ZonedDateTime.now(ZoneOffset.UTC)) + " | ciclo diario: " + this.dailyCycle + " | ciclo semanal: " + this.weeklyCycle + " | diarias: " + this.activeDaily.size() + " | semanales: " + this.activeWeekly.size() + " | jugadores guardados: " + this.players.size();
    }

    private void loadState() {
        Path path = this.statePath();
        if (path == null || !Files.exists(path)) {
            return;
        }
        try {
            SavedState saved = AtomicStateFile.read(path, GSON, SavedState.class);
            if (saved == null) {
                return;
            }
            this.dailyCycle = saved.dailyCycle == null ? "" : saved.dailyCycle;
            this.weeklyCycle = saved.weeklyCycle == null ? "" : saved.weeklyCycle;
            this.savedDailyIds = saved.activeDailyIds;
            this.savedWeeklyIds = saved.activeWeeklyIds;
            if (saved.players != null) {
                for (Map.Entry<String, PlayerState> entry : saved.players.entrySet()) {
                    try {
                        if (entry.getKey() == null || entry.getValue() == null) {
                            throw new IllegalArgumentException("Missing UUID or player state");
                        }
                        this.players.put(UUID.fromString(entry.getKey()), entry.getValue());
                    }
                    catch (IllegalArgumentException exception) {
                        CobbleverseChallenges.LOGGER.warn("Ignoring challenge state with invalid player UUID {}.", entry.getKey(), exception);
                    }
                }
            }
        }
        catch (Exception exception) {
            CobbleverseChallenges.LOGGER.error("Could not read challenge state from {}; preserving the file and starting with empty in-memory state.", path, exception);
        }
    }

    private boolean saveProgress() {
        Path path = this.statePath();
        if (path == null) {
            return false;
        }
        try {
            List<String> dailyIds = this.catalog.isEmpty() ? this.savedDailyIds : challengeIds(this.activeDaily);
            List<String> weeklyIds = this.catalog.isEmpty() ? this.savedWeeklyIds : challengeIds(this.activeWeekly);
            this.writeProgress(path, dailyIds, weeklyIds);
            this.dirty = false;
            this.nextSaveAttemptNanos = 0L;
            return true;
        }
        catch (Exception exception) {
            CobbleverseChallenges.LOGGER.error("Could not save challenge state to {}.", path, exception);
            return false;
        }
    }

    private void writeProgress(Path path, List<String> dailyIds, List<String> weeklyIds) throws IOException {
        SavedState state = new SavedState();
        state.dailyCycle = this.dailyCycle;
        state.weeklyCycle = this.weeklyCycle;
        state.activeDailyIds = dailyIds;
        state.activeWeeklyIds = weeklyIds;
        state.updatedAt = Instant.now().toString();
        state.players = new HashMap<>();
        for (Map.Entry<UUID, PlayerState> entry : this.players.entrySet()) {
            state.players.put(entry.getKey().toString(), entry.getValue());
        }
        AtomicStateFile.write(path, GSON, state);
    }

    private Path statePath() {
        return this.server == null ? null : this.server.getSavePath(WorldSavePath.ROOT).resolve("data/cobbleverse_challenges/state.json");
    }

    private static final class CatalogFile {
        Challenge[] challenges;

        private CatalogFile() {
        }
    }

    public static final class Challenge {
        String id;
        String title;
        String description;
        String difficulty;
        ChallengePeriod period;
        String action;
        int amount;
        int weight;
        Reward rewards;
        JsonObject filters;
        transient String filterValue;

        boolean matchesTarget(Set<String> targets) {
            return this.filterValue == null || targets.contains(this.filterValue);
        }
    }

    enum ChallengePeriod {
        DAILY,
        WEEKLY;

    }

    private static final class PlayerState {
        String dailyCycle = "";
        String weeklyCycle = "";
        Map<String, Integer> dailyProgress = new HashMap<String, Integer>();
        Map<String, Integer> weeklyProgress = new HashMap<String, Integer>();
        Set<String> dailyClaimed = new HashSet<String>();
        Set<String> weeklyClaimed = new HashSet<String>();
        Set<String> dailyVisited = new HashSet<String>();
        Set<String> weeklyVisited = new HashSet<String>();
        long craftedTotal = -1L;
        Map<String, Integer> craftedByItem = new HashMap<>();
        long fishTotal = -1L;
        transient boolean normalized;
        transient long lastRequestNanos;
        List<HistoryEntry> history = new ArrayList<HistoryEntry>();

        private PlayerState() {
        }
    }

    private static final class HistoryEntry {
        String id;
        String title;
        String description;
        String difficulty;
        String action;
        int amount;
        int progress;
        boolean claimed;

        private HistoryEntry() {
        }
    }

    private static final class Reward {
        int cobble_dollars;
        int rare_candy;
        Map<String, Integer> items = new HashMap<String, Integer>();

        private Reward() {
        }
    }

    private static final class SavedState {
        String dailyCycle;
        String weeklyCycle;
        List<String> activeDailyIds;
        List<String> activeWeeklyIds;
        String updatedAt;
        Map<String, PlayerState> players;

        private SavedState() {
        }
    }
}
