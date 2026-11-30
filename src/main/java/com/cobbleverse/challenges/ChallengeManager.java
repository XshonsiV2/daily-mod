/*
 * Decompiled with CFR 0.152.
 */
package com.cobbleverse.challenges;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Method;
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
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import net.minecraft.item.Item;
import net.minecraft.item.ItemConvertible;
import net.minecraft.item.ItemStack;
import net.minecraft.registry.Registries;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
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
    private MinecraftServer server;
    private final List<Challenge> catalog = new ArrayList<Challenge>();
    private final List<Challenge> activeDaily = new ArrayList<Challenge>();
    private final List<Challenge> activeWeekly = new ArrayList<Challenge>();
    private final Map<UUID, PlayerState> players = new HashMap<UUID, PlayerState>();
    private final Set<UUID> pendingSync = new HashSet<>();
    private String dailyCycle = "";
    private String weeklyCycle = "";
    private boolean dirty;
    private long nextSaveAttemptNanos;

    public void start(MinecraftServer server) {
        this.server = server;
        this.loadState();
        this.reloadCatalog();
        if (this.refreshActiveCycles()) {
            this.dirty = true;
        }
        boolean changed = false;
        for (ServerPlayerEntity player : server.getPlayerManager().getPlayerList()) {
            changed |= this.reconcile(player);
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
        this.sync(player);
    }

    public boolean reloadCatalog() {
        ArrayList<Challenge> oldDaily = new ArrayList<Challenge>(this.activeDaily);
        ArrayList<Challenge> oldWeekly = new ArrayList<Challenge>(this.activeWeekly);
        Path config = this.server == null ? Path.of("config/cobbleverse_challenges/catalog.json", new String[0]) : this.server.getSavePath(WorldSavePath.ROOT).resolve("config/cobbleverse_challenges/catalog.json");
        try {
            Files.createDirectories(config.getParent());
            if (!Files.exists(config)) {
                this.copyDefaultCatalog(config);
            }
            if (Files.size(config) > MAX_CATALOG_BYTES) {
                throw new IOException("Catalog exceeds the 8 MiB safety limit");
            }
            CatalogFile file;
            try (var reader = Files.newBufferedReader(config, StandardCharsets.UTF_8)) {
                file = GSON.fromJson(reader, CatalogFile.class);
            }
            if (file == null || file.challenges == null) {
                throw new IOException("Catalog must contain a challenges array");
            }
            ArrayList<Challenge> nextCatalog = new ArrayList<>(List.of(file.challenges));
            validateCatalog(nextCatalog);
            this.catalog.clear();
            this.catalog.addAll(nextCatalog);
            this.activeDaily.clear();
            this.activeDaily.addAll(this.restoreSelection(oldDaily, ChallengePeriod.DAILY, DAILY_COUNT, this.dailyCycle));
            this.activeWeekly.clear();
            this.activeWeekly.addAll(this.restoreSelection(oldWeekly, ChallengePeriod.WEEKLY, WEEKLY_COUNT, this.weeklyCycle));
            CobbleverseChallenges.LOGGER.info("Loaded {} validated challenges.", this.catalog.size());
            if (this.server != null) {
                this.server.getPlayerManager().getPlayerList().forEach(this::sync);
            }
            return true;
        }
        catch (Exception exception) {
            CobbleverseChallenges.LOGGER.error("Could not load challenge catalog from {}; keeping the previous catalog.", config, exception);
            return false;
        }
    }

    private void copyDefaultCatalog(Path config) throws IOException {
        try (InputStream input = ChallengeManager.class.getResourceAsStream("/assets/cobbleverse_challenges/catalog.json")) {
            if (input == null) {
                throw new IOException("Bundled default catalog is missing");
            }
            Files.copy(input, config);
        }
    }

    private static void validateCatalog(List<Challenge> challenges) throws IOException {
        if (challenges.isEmpty() || challenges.size() > MAX_CATALOG_SIZE) {
            throw new IOException("Catalog size must be between 1 and " + MAX_CATALOG_SIZE);
        }
        Set<String> ids = new HashSet<>();
        for (Challenge challenge : challenges) {
            if (challenge == null || challenge.id == null || !CHALLENGE_ID.matcher(challenge.id).matches() || !ids.add(challenge.id)) {
                throw new IOException("Catalog contains a missing, invalid, or duplicate challenge ID");
            }
            if (challenge.period == null || challenge.action == null || !ACTIONS.contains(challenge.action.toLowerCase(java.util.Locale.ROOT))) {
                throw new IOException("Challenge " + challenge.id + " has an unsupported period or action");
            }
            if (challenge.title == null || challenge.title.isBlank() || challenge.title.length() > 128
                || challenge.description == null || challenge.description.isBlank() || challenge.description.length() > 512) {
                throw new IOException("Challenge " + challenge.id + " needs a bounded title and description");
            }
            if (challenge.difficulty == null || !DIFFICULTIES.contains(challenge.difficulty.toLowerCase(java.util.Locale.ROOT))) {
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

    private boolean refreshActiveCycles() {
        ZonedDateTime now = ZonedDateTime.now(ZoneOffset.UTC);
        String nextDaily = ChallengeManager.dailyCycleKey(now);
        String nextWeekly = ChallengeManager.weeklyCycleKey(now);
        boolean changed = false;
        if (!nextDaily.equals(this.dailyCycle)) {
            this.dailyCycle = nextDaily;
            this.activeDaily.clear();
            this.activeDaily.addAll(this.select(ChallengePeriod.DAILY, DAILY_COUNT, nextDaily));
            CobbleverseChallenges.LOGGER.info("Nuevo ciclo diario {} con {} misiones.", (Object)this.dailyCycle, (Object)this.activeDaily.size());
            changed = true;
        }
        if (!nextWeekly.equals(this.weeklyCycle)) {
            this.weeklyCycle = nextWeekly;
            this.activeWeekly.clear();
            this.activeWeekly.addAll(this.select(ChallengePeriod.WEEKLY, WEEKLY_COUNT, nextWeekly));
            CobbleverseChallenges.LOGGER.info("Nuevo ciclo semanal {} con {} misiones.", (Object)this.weeklyCycle, (Object)this.activeWeekly.size());
            changed = true;
        }
        this.dirty |= changed;
        return changed;
    }

    private List<Challenge> restoreSelection(List<Challenge> previous, ChallengePeriod period, int count, String cycle) {
        if (previous.isEmpty() || cycle.isEmpty()) {
            return this.select(period, count, cycle.isEmpty() ? (period == ChallengePeriod.DAILY ? this.dailyCycle : this.weeklyCycle) : cycle);
        }
        HashMap<String, Challenge> byId = new HashMap<>();
        for (Challenge challenge : this.catalog) {
            byId.put(challenge.id, challenge);
        }
        ArrayList<Challenge> restored = new ArrayList<>();
        Set<String> restoredIds = new HashSet<>();
        for (Challenge challenge : previous) {
            Challenge current = (Challenge)byId.get(challenge.id);
            if (current == null || current.period != period || !restoredIds.add(current.id)) continue;
            restored.add(current);
        }
        if (restored.size() < count) {
            for (Challenge candidate : this.select(period, this.catalog.size(), cycle)) {
                if (candidate.period == period && restoredIds.add(candidate.id)) {
                    restored.add(candidate);
                    if (restored.size() == count) {
                        break;
                    }
                }
            }
        }
        return restored;
    }

    private List<Challenge> select(ChallengePeriod period, int count, String cycleKey) {
        ArrayList<Challenge> pool = new ArrayList<Challenge>();
        for (Challenge challenge : this.catalog) {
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
        if (player == null || amount <= 0 || action == null || !ACTIONS.contains(action.toLowerCase(java.util.Locale.ROOT))) {
            return;
        }
        MinecraftServer currentServer = this.server;
        if (currentServer == null) {
            return;
        }
        if (!currentServer.isOnThread()) {
            currentServer.execute(() -> this.record(player, action, amount));
            return;
        }
        boolean stateChanged = this.reconcile(player);
        PlayerState state = this.players.get(player.getUuid());
        boolean changed = this.updateProgress(this.activeDaily, state.dailyProgress, state.dailyClaimed, action, amount) | this.updateProgress(this.activeWeekly, state.weeklyProgress, state.weeklyClaimed, action, amount);
        if (changed || stateChanged) {
            if (changed) {
                this.pendingSync.add(player.getUuid());
            }
            this.dirty = true;
        }
    }

    private boolean updateProgress(List<Challenge> challenges, Map<String, Integer> progress, Set<String> claimed, String action, int amount) {
        boolean changed = false;
        for (Challenge challenge : challenges) {
            if (challenge.action == null || !challenge.action.equalsIgnoreCase(action) || claimed.contains(challenge.id)) continue;
            int before = progress.getOrDefault(challenge.id, 0);
            int after = ChallengeRules.advanceProgress(before, amount, challenge.amount);
            if (after == before) continue;
            progress.put(challenge.id, after);
            changed = true;
        }
        return changed;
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
        String region = String.valueOf(player.getWorld().getRegistryKey().getValue()) + ":" + (player.getChunkPos().x >> 2) + ":" + (player.getChunkPos().z >> 2);
        boolean changed = false;
        if (state.dailyVisited.add(region)) {
            changed |= this.updateProgress(this.activeDaily, state.dailyProgress, state.dailyClaimed, "explore", 1);
        }
        if (state.weeklyVisited.add(region)) {
            changed |= this.updateProgress(this.activeWeekly, state.weeklyProgress, state.weeklyClaimed, "explore", 1);
        }
        if (changed || stateChanged) {
            if (changed) {
                this.pendingSync.add(player.getUuid());
            }
            this.dirty = true;
        }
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
        if (!hasActiveAction("craft")) {
            state.craftedTotal = -1L;
            if (stateChanged) {
                this.saveProgress();
            }
            return;
        }
        long total = 0L;
        for (Item item : Registries.ITEM) {
            total += (long)player.getStatHandler().getStat(Stats.CRAFTED.getOrCreateStat(item));
        }
        if (state.craftedTotal < 0L) {
            state.craftedTotal = total;
            if (stateChanged) {
                this.saveProgress();
            }
            return;
        }
        long gained = Math.max(0L, total - state.craftedTotal);
        state.craftedTotal = total;
        if (gained > 0L) {
            this.record(player, "craft", (int)Math.min(Integer.MAX_VALUE, gained));
        } else if (stateChanged) {
            this.saveProgress();
        }
    }

    private boolean hasActiveAction(String action) {
        return this.activeDaily.stream().anyMatch(challenge -> challenge.action.equals(action))
            || this.activeWeekly.stream().anyMatch(challenge -> challenge.action.equals(action));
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
            String string = this.weeklyCycle = saved.weeklyCycle == null ? "" : saved.weeklyCycle;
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
            SavedState state = new SavedState();
            state.dailyCycle = this.dailyCycle;
            state.weeklyCycle = this.weeklyCycle;
            state.updatedAt = Instant.now().toString();
            state.players = new HashMap<String, PlayerState>();
            for (Map.Entry<UUID, PlayerState> entry : this.players.entrySet()) {
                state.players.put(entry.getKey().toString(), entry.getValue());
            }
            AtomicStateFile.write(path, GSON, state);
            this.dirty = false;
            this.nextSaveAttemptNanos = 0L;
            return true;
        }
        catch (Exception exception) {
            CobbleverseChallenges.LOGGER.error("Could not save challenge state to {}.", path, exception);
            return false;
        }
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
    }

    private static enum ChallengePeriod {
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
        String updatedAt;
        Map<String, PlayerState> players;

        private SavedState() {
        }
    }
}
