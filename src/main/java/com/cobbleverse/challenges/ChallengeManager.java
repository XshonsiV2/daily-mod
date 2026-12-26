/*
 * Decompiled with CFR 0.152.
 */
package com.cobbleverse.challenges;

import com.cobblemon.mod.common.api.apricorn.Apricorn;
import com.cobblemon.mod.common.api.berry.Berries;
import com.cobblemon.mod.common.api.pokemon.PokemonSpecies;
import com.cobblemon.mod.common.item.PokeBallItem;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.io.InputStreamReader;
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
    static final int STATE_SCHEMA_VERSION = 2;
    private static final int LEGACY_DAILY_COUNT = 10;
    private static final int LEGACY_WEEKLY_COUNT = 5;
    private static final int DAILY_SLOTS = 3;
    private static final int WEEKLY_SLOTS = 4;
    private static final int MAX_CATALOG_SIZE = 5_000;
    private static final long MAX_CATALOG_BYTES = 8L * 1024 * 1024;
    private static final int MAX_CHALLENGE_AMOUNT = 100_000;
    private static final int MAX_REWARD_CURRENCY = 1_000_000;
    private static final Pattern CHALLENGE_ID = Pattern.compile("[a-z0-9][a-z0-9_-]{0,63}");
    private static final Pattern ATLAS_ID = Pattern.compile("cv52_[a-f0-9]{16}");
    private static final Pattern CHRONICLE_ID = Pattern.compile("chr_[a-z0-9_]{3,64}");
    private static final Pattern TITLE_ID = Pattern.compile("(?:title|dist)_[a-z0-9_]{3,44}");
    private static final Pattern CYCLE_KEY = Pattern.compile("[0-9]{4}-[0-9]{2}-[0-9]{2}");
    private static final Set<String> DIFFICULTIES = Set.of("easy", "normal", "hard", "elite");
    private static final Set<String> ACTIONS = Set.of(
        "catch", "defeat", "evolve", "breed", "trade", "fish", "mine", "craft", "explore", "heal", "battle",
        "catch_unique", "habitat_catch", "defeat_unique", "scan", "scan_entity", "train", "train_xp", "apricorn", "berry", "berry_yield", "craft_ball", "hatch", "wild_battle", "catch_train", "own"
    );
    private static final Set<String> OPTIONAL_LEGACY_ACTIONS = Set.of("trade", "battle", "breed", "hatch", "heal");
    private final AtlasManager atlas = new AtlasManager();
    private final VoluntaryChallenges voluntary = new VoluntaryChallenges();
    private final MasterCircuit circuit = new MasterCircuit();
    private MinecraftServer server;
    private volatile boolean serverStopping;
    private TrainerProgress.Config progressionConfig = new TrainerProgress.Config();
    private DailyChest.Config dailyChestConfig = DailyChest.Config.defaults();
    private VoluntaryChallenges.Config voluntaryConfig = VoluntaryChallenges.Config.defaults();
    private PokemonOfTheDay.Config dailyPokemonConfig = PokemonOfTheDay.Config.defaults();
    private MasterCircuit.Config circuitConfig = MasterCircuit.Config.defaults();
    private PokemonOfTheDay.DailySelection dailyPokemonSelection;
    private MasterCircuit.WorldBoard circuitBoard;
    private final java.security.SecureRandom dailyChestRandom = new java.security.SecureRandom();
    private boolean stateWritable;
    private List<Challenge> campaign = List.of();
    private final List<Challenge> catalog = new ArrayList<Challenge>();
    private final List<Challenge> activeDaily = new ArrayList<Challenge>();
    private final List<Challenge> activeWeekly = new ArrayList<Challenge>();
    private final Map<UUID, PlayerState> players = new HashMap<UUID, PlayerState>();
    private final Set<UUID> pendingSync = new HashSet<>();
    private String dailyCycle = "";
    private String weeklyCycle = "";
    private boolean difficultyRotation;
    private List<Challenge> difficultyPool = List.of();
    private boolean dailyDifficultyRotation;
    private boolean weeklyDifficultyRotation;
    private List<String> savedDailyIds;
    private List<String> savedWeeklyIds;
    private List<Challenge> savedDailyDefinitions = List.of();
    private List<Challenge> savedWeeklyDefinitions = List.of();
    private Set<String> activeActions = Set.of();
    private Map<String, Stat<Item>> trackedCraftItems = Map.of();
    private Set<String> trackedBallItems = Set.of();
    private boolean tracksGenericCrafting;
    private Set<String> trackedBiomes = Set.of();
    private boolean dirty;
    private boolean needsStateBackup;
    private long nextSaveAttemptNanos;
    private long nextCycleCheckMillis;

    public void start(MinecraftServer server) {
        this.server = server;
        this.serverStopping = false;
        this.voluntary.clearTransientBattles();
        this.circuit.clearTransientBattles();
        this.nextCycleCheckMillis = 0;
        this.campaign = List.of();
        this.catalog.clear();
        this.activeDaily.clear();
        this.activeWeekly.clear();
        this.players.clear();
        this.pendingSync.clear();
        this.dailyCycle = "";
        this.weeklyCycle = "";
        this.difficultyRotation = false;
        this.difficultyPool = List.of();
        this.dailyDifficultyRotation = false;
        this.weeklyDifficultyRotation = false;
        this.savedDailyIds = null;
        this.savedWeeklyIds = null;
        this.updateTrackedObjectives();
        this.dirty = false;
        this.needsStateBackup = false;
        this.nextSaveAttemptNanos = 0L;
        this.stateWritable = true;
        this.savedDailyDefinitions = List.of();
        this.savedWeeklyDefinitions = List.of();
        this.progressionConfig = new TrainerProgress.Config();
        this.dailyChestConfig = DailyChest.Config.defaults();
        this.voluntaryConfig = VoluntaryChallenges.Config.defaults();
        this.dailyPokemonConfig = PokemonOfTheDay.Config.defaults();
        this.circuitConfig = MasterCircuit.Config.defaults();
        this.dailyPokemonSelection = null;
        this.circuitBoard = null;
        this.loadState();
        this.reloadProgression();
        this.reloadDailyChestConfig();
        this.reloadVoluntaryConfig();
        this.reloadDailyPokemonConfig();
        this.reloadCircuitConfig();
        this.reloadCatalog(false);
        this.atlas.reload(server);
        if (this.refreshActiveCycles()) {
            this.dirty = true;
        }
        if (this.ensureDailyPokemonSelection()) {
            this.dirty = true;
        }
        if (this.ensureCircuitBoard()) {
            this.dirty = true;
        }
        boolean changed = false;
        for (ServerPlayerEntity player : server.getPlayerManager().getPlayerList()) {
            changed |= this.reconcile(player);
            CobblemonBridge.checkCompanion(player);
            this.trackCrafting(player);
            PlayerState state = this.players.get(player.getUuid());
            if (state != null && this.atlas.checkDurable(player, state.atlas, true)) {
                changed = true;
            }
            this.sync(player);
        }
        if (changed || this.dirty) {
            this.saveProgress();
        }
    }

    public void beginShutdown() {
        this.serverStopping = true;
    }

    private boolean isServerStopping() {
        MinecraftServer srv = this.server;
        return this.serverStopping || srv == null || srv.isStopping() || !srv.isRunning();
    }

    public void stop() {
        this.serverStopping = true;
        // Exiting the world mid-battle breaks any active voluntary streak; exiting outside battle preserves it.
        if (this.voluntary.breakActiveBattlesOnWorldStop(
                id -> {
                    PlayerState s = this.players.get(id);
                    return s == null ? null : s.voluntary;
                }, this.voluntaryConfig, this.weeklyCycle)) {
            this.dirty = true;
        }
        if (this.circuit.breakActiveBattlesOnWorldStop(
                id -> {
                    PlayerState s = this.players.get(id);
                    return s == null ? null : s.circuit;
                }, this.circuitConfig, this.weeklyCycle)) {
            this.dirty = true;
        }
        // Persist tracking baselines even when no quest changed during the final tick.
        this.saveProgress();
        this.atlas.clearTransientTracking();
        this.voluntary.clearTransientBattles();
        this.circuit.clearTransientBattles();
        this.server = null;
        this.dailyCycle = "";
        this.weeklyCycle = "";
        this.dailyPokemonSelection = null;
        this.circuitBoard = null;
        this.activeDaily.clear();
        this.activeWeekly.clear();
        this.campaign = List.of();
        this.catalog.clear();
        this.savedDailyIds = null;
        this.savedWeeklyIds = null;
        this.savedDailyDefinitions = List.of();
        this.savedWeeklyDefinitions = List.of();
        this.dirty = false;
        this.needsStateBackup = false;
        players.clear();
        pendingSync.clear();
    }

    public void tick(MinecraftServer server) {
        if (this.refreshActiveCycles()) {
            for (ServerPlayerEntity player : server.getPlayerManager().getPlayerList()) {
                this.reconcile(player);
                this.trackCrafting(player);
                this.pendingSync.add(player.getUuid());
            }
        }
        if (this.stateWritable && server.getTicks() % 20 == 0) {
            boolean checkStructures = server.getTicks() % 40 == 0;
            for (ServerPlayerEntity player : server.getPlayerManager().getPlayerList()) {
                this.deliverMilestones(player);
                this.deliverMissionRewards(player);
                this.deliverAtlasRewards(player);
                PlayerState state = this.players.get(player.getUuid());
                if (state != null) {
                    boolean atlasChanged = this.atlas.checkDurable(player, state.atlas, checkStructures)
                        | this.atlas.checkSurvey(player, state.atlas, server.getTicks());
                    if (atlasChanged) {
                        this.dirty = true;
                        this.pendingSync.add(player.getUuid());
                    }
                }
            }
        }
        long now = System.nanoTime();
        if (this.dirty && now >= this.nextSaveAttemptNanos) {
            if (!this.saveProgress()) {
                this.nextSaveAttemptNanos = now + 5_000_000_000L;
            }
        }
        if (this.pendingSync.isEmpty()) return;
        var updates = List.copyOf(this.pendingSync);
        this.pendingSync.clear();
        for (UUID playerId : updates) {
            ServerPlayerEntity player = server.getPlayerManager().getPlayer(playerId);
            if (player != null) {
                this.sync(player);
            }
        }
    }

    public void onDisconnect(UUID playerId) {
        this.atlas.onPlayerDisconnect(playerId);
        PlayerState state = this.players.get(playerId);
        boolean changed = false;
        if (state != null && state.voluntary != null
            && this.voluntary.onPlayerDisconnect(playerId, state.voluntary, this.voluntaryConfig, this.weeklyCycle)) {
            changed = true;
        }
        if (state != null && state.circuit != null
            && this.circuit.onPlayerDisconnect(playerId, state.circuit, this.circuitConfig, this.weeklyCycle)) {
            changed = true;
        }
        if (changed) {
            this.dirty = true;
            this.saveProgress();
        }
    }

    public void onJoin(ServerPlayerEntity player) {
        boolean changed = this.reconcile(player);
        PlayerState state = this.players.get(player.getUuid());
        if (state != null && this.atlas.checkDurable(player, state.atlas, true)) {
            changed = true;
        }
        if (changed) {
            this.saveProgress();
        }
        CobblemonBridge.checkCompanion(player);
        this.trackCrafting(player);
        this.sync(player);
    }

    public boolean reloadCatalog() {
        boolean configLoaded = this.reloadProgression();
        this.reloadDailyChestConfig();
        this.reloadVoluntaryConfig();
        this.reloadDailyPokemonConfig();
        this.reloadCircuitConfig();
        if (this.ensureDailyPokemonSelection()) this.dirty = true;
        if (this.ensureCircuitBoard()) this.dirty = true;
        boolean atlasLoaded = this.server == null || this.atlas.reload(this.server);
        return this.reloadCatalog(true) && configLoaded && atlasLoaded;
    }

    private boolean reloadCatalog(boolean syncPlayers) {
        Path relative = Path.of("config/cobbleverse_challenges/catalog.json");
        Path config = this.server == null ? relative : this.server.getSavePath(WorldSavePath.ROOT).resolve(relative);
        try {
            boolean creating = !Files.exists(config);
            JsonObject configured = creating ? readBundledCatalog("catalog.json") : readCatalog(config);
            List<Challenge> previousCatalog = this.parseCatalog(configured);
            List<Challenge> nextCatalog = previousCatalog;
            boolean nextDifficultyRotation = usesDifficultyRotation(configured);
            List<Challenge> available = nextDifficultyRotation ? eligiblePool(previousCatalog) : List.of();
            List<String> dailyIds = this.previousIds(this.activeDaily, this.savedDailyIds, previousCatalog,
                ChallengePeriod.DAILY, LEGACY_DAILY_COUNT, this.dailyCycle);
            List<String> weeklyIds = this.previousIds(this.activeWeekly, this.savedWeeklyIds, previousCatalog,
                ChallengePeriod.WEEKLY, LEGACY_WEEKLY_COUNT, this.weeklyCycle);
            List<Challenge> nextDaily = restoreSelection(dailyIds, previousCatalog,
                this.catalog.isEmpty() ? this.savedDailyDefinitions : this.activeDaily, ChallengePeriod.DAILY);
            List<Challenge> nextWeekly = restoreSelection(weeklyIds, previousCatalog,
                this.catalog.isEmpty() ? this.savedWeeklyDefinitions : this.activeWeekly, ChallengePeriod.WEEKLY);
            if (creating) {
                AtomicStateFile.write(config, GSON, configured, MAX_CATALOG_BYTES);
            } else if (this.stateWritable && ChallengeCatalogUpgrade.needsUpgrade(configured)) {
                try {
                    JsonObject defaults = readBundledCatalog("catalog.json");
                    JsonObject v5 = readBundledCatalog("catalog-v5.json");
                    JsonObject v6 = readBundledCatalog("catalog-v6.json");
                    JsonObject staged = configured;
                    if (ChallengeCatalogUpgrade.needsLegacyMigration(configured)) {
                        staged = ChallengeCatalogUpgrade.needsRewardUpdate(configured)
                            ? ChallengeCatalogUpgrade.updateRewards(configured, v5, readBundledCatalog("catalog-v4-rewards.json"))
                            : ChallengeCatalogUpgrade.migrate(configured, v5, readBundledCatalog("catalog-v1.json"),
                                readBundledCatalog("catalog-v2.json"), readBundledCatalog("catalog-v3.json"));
                    }
                    if (ChallengeCatalogUpgrade.needsSixUpgrade(staged)) {
                        staged = ChallengeCatalogUpgrade.upgradeToSix(staged, v6, v5);
                    }
                    var upgrade = ChallengeCatalogUpgrade.upgradeToSeven(staged, defaults, v6);
                    JsonObject merged = upgrade.catalog();
                    if (!upgrade.conflicts().isEmpty()) {
                        CobbleverseChallenges.LOGGER.warn("Catalog upgrade kept existing custom definitions for conflicting IDs: {}",
                            upgrade.conflicts());
                    }
                    List<Challenge> validated = this.parseCatalog(merged);
                    boolean usesDifficulty = usesDifficultyRotation(merged);
                    List<Challenge> eligible = usesDifficulty ? eligiblePool(validated) : List.of();
                    Path backup = config.resolveSibling("catalog.pre-v7.json");
                    if (!Files.exists(backup)) AtomicStateFile.write(backup, GSON, configured, MAX_CATALOG_BYTES);
                    Path state = this.statePath();
                    if (state != null && (!this.dailyCycle.isEmpty() || !this.weeklyCycle.isEmpty())) {
                        // Preserve the definitions and rewards promised for the active cycles.
                        this.writeProgress(state, nextDaily, nextWeekly);
                    }
                    AtomicStateFile.write(config, GSON, merged, MAX_CATALOG_BYTES);
                    nextCatalog = validated;
                    nextDifficultyRotation = usesDifficulty;
                    available = eligible;
                    CobbleverseChallenges.LOGGER.info("Updated challenge catalog at {}.", config);
                } catch (Exception exception) {
                    CobbleverseChallenges.LOGGER.error("Could not upgrade challenge catalog at {}; using the configured catalog.", config, exception);
                }
            }
            List<Challenge> reserved = new ArrayList<>(nextCatalog);
            reserved.addAll(nextDaily);
            reserved.addAll(nextWeekly);
            boolean campaignLoaded = this.loadCampaign(config.resolveSibling("campaign.json"), reserved);
            if (!campaignLoaded && syncPlayers) return false;
            this.catalog.clear();
            this.catalog.addAll(nextCatalog);
            this.difficultyRotation = nextDifficultyRotation;
            this.difficultyPool = available;
            this.activeDaily.clear();
            this.activeDaily.addAll(nextDaily);
            this.activeWeekly.clear();
            this.activeWeekly.addAll(nextWeekly);
            this.savedDailyIds = null;
            this.savedWeeklyIds = null;
            this.savedDailyDefinitions = List.of();
            this.savedWeeklyDefinitions = List.of();
            this.updateTrackedObjectives();
            this.dirty |= !dailyIds.equals(challengeIds(nextDaily)) || !weeklyIds.equals(challengeIds(nextWeekly));
            CobbleverseChallenges.LOGGER.info("Loaded {} validated challenges.", this.catalog.size());
            if (syncPlayers && this.server != null) {
                for (ServerPlayerEntity player : this.server.getPlayerManager().getPlayerList()) {
                    CobblemonBridge.checkCompanion(player);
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

    private boolean loadCampaign(Path config, List<Challenge> reserved) {
        try {
            boolean creating = !Files.exists(config);
            JsonObject configured = creating ? readBundledCatalog("campaign.json") : readCatalog(config);
            JsonObject root = configured;
            boolean upgraded = false;
            if (!creating && this.stateWritable) {
                var result = Campaign.upgrade(configured, readBundledCatalog("campaign.json"),
                    readBundledCatalog("campaign-v1.json"), readBundledCatalog("campaign-v2.json"));
                if (result.changed()) {
                    root = result.campaign();
                    upgraded = true;
                    if (!result.conflicts().isEmpty()) {
                        CobbleverseChallenges.LOGGER.warn("Campaign upgrade kept existing custom definitions for conflicting IDs: {}",
                            result.conflicts());
                    }
                }
            }
            List<Challenge> next = parseCampaign(root, reserved, true);
            if (upgraded) {
                Path backup = config.resolveSibling("campaign.pre-v3.json");
                if (!Files.exists(backup)) AtomicStateFile.write(backup, GSON, configured, MAX_CATALOG_BYTES);
            }
            if (creating || upgraded) AtomicStateFile.write(config, GSON, root, MAX_CATALOG_BYTES);
            this.campaign = next;
            for (PlayerState player : players.values()) {
                if (player.campaign != null) player.campaign.invalidate();
            }
            CobbleverseChallenges.LOGGER.info("Loaded {} permanent quests.", next.size());
            return true;
        } catch (Exception exception) {
            CobbleverseChallenges.LOGGER.error("Cannot load campaign at {}. Keeping previous campaign.", config, exception);
            return false;
        }
    }

    List<Challenge> parseCampaign(JsonObject root, List<Challenge> reserved, boolean validateRegistries) throws IOException {
        List<Challenge> quests = Campaign.flatten(GSON.fromJson(root, Campaign.Catalog.class), reserved);
        this.validateCatalog(quests, validateRegistries);
        return quests;
    }

    private boolean reloadProgression() {
        if (this.server == null) return false;
        Path path = this.server.getSavePath(WorldSavePath.ROOT)
            .resolve("config/cobbleverse_challenges/progression.json");
        try {
            boolean creating = !Files.exists(path);
            JsonObject data = creating ? null : readCatalog(path);
            boolean migratedBalance = data != null && TrainerProgress.Config.updateStockBalance(data);
            boolean migratedMilestones = data != null && TrainerProgress.Config.updateMilestoneRewards(data, GSON);
            TrainerProgress.Config next = creating ? new TrainerProgress.Config()
                : GSON.fromJson(data, TrainerProgress.Config.class);
            next.validate();
            for (TrainerProgress.Milestone milestone : next.milestones) {
                for (TrainerProgress.MilestoneItem reward : milestone.items()) {
                    Identifier id = Identifier.tryParse(reward.item());
                    if (id == null || !Registries.ITEM.containsId(id)) {
                        throw new IOException("Unknown trainer milestone item: " + reward.item());
                    }
                }
            }
            if (creating) AtomicStateFile.write(path, GSON, next, MAX_CATALOG_BYTES);
            else if (migratedBalance || migratedMilestones) AtomicStateFile.write(path, GSON, data, MAX_CATALOG_BYTES);
            this.progressionConfig = next;
            return true;
        } catch (Exception exception) {
            CobbleverseChallenges.LOGGER.error("Could not load trainer progression configuration from {}.", path, exception);
            return false;
        }
    }

    private void reloadDailyChestConfig() {
        if (this.server == null) return;
        Path path = this.server.getSavePath(WorldSavePath.ROOT)
            .resolve("config/cobbleverse_challenges/daily_chest.json");
        this.dailyChestConfig = DailyChest.Config.loadOrDefault(path, GSON, Registries.ITEM::containsId);
    }

    private void reloadVoluntaryConfig() {
        if (this.server == null) return;
        Path path = this.server.getSavePath(WorldSavePath.ROOT)
            .resolve("config/cobbleverse_challenges/retos.json");
        this.voluntaryConfig = VoluntaryChallenges.Config.loadOrDefault(path, GSON);
    }

    private void reloadDailyPokemonConfig() {
        if (this.server == null) return;
        Path path = this.server.getSavePath(WorldSavePath.ROOT)
            .resolve("config/cobbleverse_challenges/pokemon_del_dia.json");
        this.dailyPokemonConfig = PokemonOfTheDay.Config.loadOrDefault(path, GSON);
    }

    private void reloadCircuitConfig() {
        if (this.server == null) return;
        Path path = this.server.getSavePath(WorldSavePath.ROOT)
            .resolve("config/cobbleverse_challenges/circuito.json");
        this.circuitConfig = MasterCircuit.Config.loadOrDefault(path, GSON);
    }

    private String worldKey() {
        return this.server == null || this.server.getSaveProperties() == null
            ? "world" : this.server.getSaveProperties().getLevelName();
    }

    private boolean ensureCircuitBoard() {
        if (this.weeklyCycle == null || this.weeklyCycle.isBlank()) return false;
        MasterCircuit.WorldBoard next = MasterCircuit.ensureWorldBoard(
            this.circuitBoard, this.circuitConfig, this.weeklyCycle, this.worldKey());
        if (next == this.circuitBoard) return false;
        this.circuitBoard = next;
        CobbleverseChallenges.LOGGER.info("Circuito Maestro para {}: plantilla={} (bioma único={})",
            this.weeklyCycle, next.templateId(), next.singleBiomeMode());
        return true;
    }

    private boolean ensureDailyPokemonSelection() {
        if (this.server == null || this.dailyCycle == null || this.dailyCycle.isBlank()) return false;
        if (this.dailyPokemonSelection != null && this.dailyPokemonSelection.isValidFor(this.dailyCycle)) {
            return false;
        }
        String previousSpecies = this.dailyPokemonSelection == null ? null : this.dailyPokemonSelection.species;
        List<PokemonOfTheDay.SpawnCandidate> candidates = CobblemonSpawnInspector.collectCandidates(this.server);
        if (candidates.isEmpty()) return false;
        String worldSalt = this.server.getSaveProperties() == null ? "world" : this.server.getSaveProperties().getLevelName();
        PokemonOfTheDay.DailySelection picked = PokemonOfTheDay.selectForCycle(
            this.dailyCycle, candidates, previousSpecies, worldSalt);
        if (picked == null) return false;
        this.dailyPokemonSelection = picked;
        CobbleverseChallenges.LOGGER.info("Pokémon del Día para {}: {} (biomas={}, horario={})",
            this.dailyCycle, picked.species, picked.biomeHints, picked.timeHint);
        return true;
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
        this.validateCatalog(challenges, true);
        if (usesDifficultyRotation(root)) ChallengeRotation.validate(challenges);
        return challenges;
    }

    private static boolean usesDifficultyRotation(JsonObject catalog) throws IOException {
        JsonElement mode = catalog.get("rotation_mode");
        if (mode == null) return false;
        if (mode.isJsonPrimitive() && mode.getAsJsonPrimitive().isString()) {
            return switch (mode.getAsString()) {
                case "slots" -> false;
                case "difficulty" -> true;
                default -> throw new IOException("Unknown catalog rotation_mode");
            };
        }
        throw new IOException("Invalid catalog rotation_mode");
    }

    private void validateCatalog(List<Challenge> challenges, boolean validateRegistries) throws IOException {
        if (challenges.isEmpty() || challenges.size() > MAX_CATALOG_SIZE) {
            throw new IOException("Catalog size must be between 1 and " + MAX_CATALOG_SIZE);
        }
        Set<String> ids = new HashSet<>();
        for (Challenge challenge : challenges) {
            if (challenge == null || challenge.id == null || !CHALLENGE_ID.matcher(challenge.id).matches() || !ids.add(challenge.id)) {
                throw new IOException("Catalog contains a missing, invalid, or duplicate challenge ID");
            }
            if ((challenge.period == null && challenge.chapter == null) || challenge.action == null || !ACTIONS.contains(challenge.action.toLowerCase(Locale.ROOT))) {
                throw new IOException("Challenge " + challenge.id + " has an unsupported period or action");
            }
            challenge.action = challenge.action.toLowerCase(Locale.ROOT);
            this.validateObjectives(challenge, validateRegistries);
            if (challenge.title == null || challenge.title.isBlank() || challenge.title.length() > 128
                || challenge.description == null || challenge.description.isBlank() || challenge.description.length() > 512) {
                throw new IOException("Challenge " + challenge.id + " needs a bounded title and description");
            }
            if (challenge.difficulty == null || !DIFFICULTIES.contains(challenge.difficulty.toLowerCase(Locale.ROOT))) {
                throw new IOException("Challenge " + challenge.id + " has an unsupported difficulty");
            }
            if ((challenge.story != null && challenge.story.length() > 512)
                || (challenge.ending != null && challenge.ending.length() > 512)) {
                throw new IOException("Story too long for " + challenge.id);
            }
            challenge.difficulty = challenge.difficulty.toLowerCase(Locale.ROOT);
            if (challenge.rotation_slot != null && (challenge.rotation_slot < 0
                || challenge.rotation_slot > (challenge.period == ChallengePeriod.DAILY ? DAILY_SLOTS : WEEKLY_SLOTS)
                || (challenge.rotation_slot > 0 && challenge.action.equals("trade")))) {
                throw new IOException("Challenge " + challenge.id + " has an invalid rotation slot");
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
                if (itemId == null || (validateRegistries && !Registries.ITEM.containsId(itemId)) || reward.getValue() == null
                    || reward.getValue() < 0 || reward.getValue() > 999) {
                    throw new IOException("Challenge " + challenge.id + " has invalid item reward " + reward.getKey());
                }
            }
            if (validateRegistries && challenge.rewards.rare_candy > 0 && !Registries.ITEM.containsId(Identifier.of("cobblemon", "rare_candy"))) {
                throw new IOException("Cobblemon rare candy is not registered");
            }
        }
    }

    private void validateObjectives(Challenge challenge, boolean validateRegistries) throws IOException {
        if (challenge.objectives == null) {
            this.validateFilter(challenge, validateRegistries);
            return;
        }
        if (challenge.objectives.size() < 2 || challenge.objectives.size() > 4
            || challenge.amount != challenge.objectives.size() || challenge.filters != null || challenge.distinct != null) {
            throw new IOException("Invalid compound objectives for " + challenge.id);
        }
        for (int index = 0; index < challenge.objectives.size(); index++) {
            Challenge objective = challenge.objectives.get(index);
            if (objective == null || objective.objectives != null || objective.action == null || !ACTIONS.contains(objective.action)
                || objective.amount <= 0 || objective.amount > MAX_CHALLENGE_AMOUNT) {
                throw new IOException("Invalid objective " + (index + 1) + " for " + challenge.id);
            }
            objective.id = challenge.id + "/" + index;
            objective.chapter = challenge.chapter;
            this.validateFilter(objective, validateRegistries);
        }
    }

    private void validateFilter(Challenge challenge, boolean validateRegistries) throws IOException {
        try {
            challenge.validatedFilters = ChallengeFilters.validate(challenge.action, challenge.amount, challenge.filters,
                (key, id) -> !validateRegistries || this.isRegisteredFilter(key, id));
            if (challenge.action.equals("own") && (challenge.chapter == null || challenge.amount != 1)) {
                throw new IOException("Companion possession needs a permanent objective of one");
            }
            if (challenge.validatedFilters.containsKey("category")
                && (challenge.chapter == null || !challenge.chapter.optional() || !challenge.action.equals("catch_unique"))) {
                throw new IOException("Legendary captures must be optional, distinct campaign objectives");
            }
            ChallengeFilters.validateDistinct(challenge.action, challenge.distinct, challenge.amount, challenge.validatedFilters);
            challenge.filterValue = switch (challenge.action) {
                case "craft", "craft_ball" -> challenge.validatedFilters.get("item");
                case "explore" -> challenge.validatedFilters.get("biome");
                default -> null;
            };
        } catch (IOException exception) {
            throw new IOException("Invalid filters for " + challenge.id + ": " + exception.getMessage(), exception);
        }
    }

    private boolean isRegisteredFilter(String key, Identifier id) {
        return switch (key) {
            case "species", "source_species" -> PokemonSpecies.getByIdentifier(id) != null;
            case "berry" -> Berries.getByIdentifier(id) != null;
            case "ball" -> Registries.ITEM.get(id) instanceof PokeBallItem;
            case "apricorn" -> java.util.Arrays.stream(Apricorn.values())
                .anyMatch(apricorn -> id.equals(Registries.ITEM.getId(apricorn.item())));
            case "block" -> Registries.BLOCK.containsId(id);
            case "item" -> Registries.ITEM.containsId(id);
            case "biome" -> this.server != null && this.server.getRegistryManager().get(RegistryKeys.BIOME).containsId(id);
            default -> false;
        };
    }

    private boolean refreshActiveCycles() {
        long millis = System.currentTimeMillis();
        if (millis < nextCycleCheckMillis) return false;
        ZonedDateTime now = Instant.ofEpochMilli(millis).atZone(ZoneOffset.UTC);
        // Monday's weekly rollover shares the daily 17:00 UTC boundary.
        nextCycleCheckMillis = nextDailyReset(now).toEpochMilli();
        String nextDaily = ChallengeManager.dailyCycleKey(now);
        String nextWeekly = ChallengeManager.weeklyCycleKey(now);
        boolean changed = false;
        if (nextDaily.compareTo(this.dailyCycle) > 0) {
            this.dailyCycle = nextDaily;
            this.savedDailyIds = null;
            this.activeDaily.clear();
            this.dailyDifficultyRotation = this.difficultyRotation;
            this.activeDaily.addAll(this.selectForCycle(ChallengePeriod.DAILY, nextDaily));
            this.ensureDailyPokemonSelection();
            CobbleverseChallenges.LOGGER.info("Nuevo ciclo diario {} con {} misiones.", (Object)this.dailyCycle, (Object)this.activeDaily.size());
            changed = true;
        }
        if (nextWeekly.compareTo(this.weeklyCycle) > 0) {
            this.weeklyCycle = nextWeekly;
            this.savedWeeklyIds = null;
            this.activeWeekly.clear();
            this.weeklyDifficultyRotation = this.difficultyRotation;
            this.activeWeekly.addAll(this.selectForCycle(ChallengePeriod.WEEKLY, nextWeekly));
            this.ensureCircuitBoard();
            CobbleverseChallenges.LOGGER.info("Nuevo ciclo semanal {} con {} misiones.", (Object)this.weeklyCycle, (Object)this.activeWeekly.size());
            changed = true;
        }
        if (changed) {
            this.updateTrackedObjectives();
            this.dirty = true;
        }
        return changed;
    }

    private List<Challenge> eligiblePool(List<Challenge> all) throws IOException {
        var availability = new ChallengeAvailability(this.server);
        List<Challenge> available = all.stream().filter(availability::canOffer).toList();
        ChallengeRotation.validate(available);
        CobbleverseChallenges.LOGGER.info("Difficulty rotation has {} eligible quests out of {} definitions.",
            available.size(), all.size());
        return available;
    }

    private List<Challenge> selectForCycle(ChallengePeriod period, String cycle) {
        return this.difficultyRotation ? ChallengeRotation.select(this.difficultyPool, period, cycle) : select(this.catalog, period, cycle);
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
        return challengeIds(selectWeighted(configured, period, count, cycle, period.name()));
    }

    static List<String> challengeIds(List<Challenge> challenges) {
        return challenges.stream().map(challenge -> challenge.id).toList();
    }

    static List<Challenge> restoreSelection(List<String> previousIds, List<Challenge> catalog,
                                            List<Challenge> fallbackPool, ChallengePeriod period) {
        if (previousIds.isEmpty()) {
            return List.of();
        }
        Map<String, Challenge> byId = new HashMap<>();
        for (Challenge challenge : catalog) {
            byId.put(challenge.id, challenge);
        }
        for (Challenge challenge : fallbackPool) {
            byId.put(challenge.id, challenge);
        }
        return previousIds.stream().distinct().map(byId::get)
            .filter(challenge -> challenge != null && challenge.period == period).toList();
    }

    static List<Challenge> select(List<Challenge> catalog, ChallengePeriod period, String cycleKey) {
        int slots = period == ChallengePeriod.DAILY ? DAILY_SLOTS : WEEKLY_SLOTS;
        List<Challenge> selected = new ArrayList<>();
        for (int slot = 1; slot <= slots; slot++) {
            int currentSlot = slot;
            List<Challenge> candidates = catalog.stream()
                .filter(challenge -> challenge.rotation_slot != null && challenge.rotation_slot == currentSlot).toList();
            selected.addAll(selectWeighted(candidates, period, 1, cycleKey, period.name() + slot));
        }
        List<Challenge> optional = catalog.stream()
            .filter(challenge -> challenge.rotation_slot == null || challenge.rotation_slot == 0).toList();
        int optionalCount = selected.isEmpty() ? slots : 1;
        selected.addAll(selectWeighted(optional, period, optionalCount, cycleKey, period.name() + "optional"));
        return selected;
    }

    private static List<Challenge> selectWeighted(List<Challenge> catalog, ChallengePeriod period, int count,
                                                   String cycle, String seed) {
        List<Challenge> pool = catalog.stream().filter(challenge -> challenge.period == period)
            .sorted((left, right) -> left.id.compareTo(right.id)).toList();
        return ChallengeRules.selectWeighted(pool, count, cycle, seed, challenge -> challenge.weight);
    }

    public static String dailyCycleKey(ZonedDateTime now) {
        return ChallengeRules.dailyCycleKey(now);
    }

    public static String weeklyCycleKey(ZonedDateTime now) {
        return ChallengeRules.weeklyCycleKey(now);
    }

    private boolean reconcile(ServerPlayerEntity player) {
        PlayerState state = this.players.computeIfAbsent(player.getUuid(), ignored -> new PlayerState());
        boolean changed = false;
        if (state.campaign == null) {
            state.campaign = new Campaign.Progress();
            changed = true;
        }
        if (state.atlas == null) {
            state.atlas = new AtlasManager.AtlasState();
            changed = true;
        } else {
            state.atlas.normalize();
        }
        if (this.atlas.chronicles() != null) {
            changed |= this.atlas.chronicles().migrateIfNeeded(state.atlas.chronicles);
        }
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
        if (state.pendingMissionRewards == null) state.pendingMissionRewards = new HashMap<>();
        if (state.history == null) {
            state.history = new ArrayList<HistoryEntry>();
        }
        if (state.trainer == null) {
            state.trainer = new TrainerProgress();
            changed = true;
        }
        if (state.journal == null) {
            state.journal = new TrainerJournal();
            changed = true;
        }
        changed |= state.journal.normalize(Instant.now());
        if (state.dailyChest == null) {
            state.dailyChest = new DailyChest.State();
        } else {
            state.dailyChest.normalize();
        }
        if (state.voluntary == null) {
            state.voluntary = new VoluntaryChallenges.State();
        }
        state.voluntary.normalize(this.weeklyCycle);
        if (state.dailyPokemon == null) {
            state.dailyPokemon = new PokemonOfTheDay.State();
        }
        state.dailyPokemon.normalize(this.dailyCycle);
        if (state.circuit == null) {
            state.circuit = new MasterCircuit.PlayerState();
        }
        changed |= state.circuit.normalize(this.weeklyCycle);
        if (!state.normalized) {
            changed |= state.campaign.recount(campaign, state.trainer, progressionConfig, dailyCycle);
            state.dailyProgress.entrySet().removeIf(entry -> entry.getKey() == null || entry.getValue() == null || entry.getValue() < 0);
            state.weeklyProgress.entrySet().removeIf(entry -> entry.getKey() == null || entry.getValue() == null || entry.getValue() < 0);
            state.history.removeIf(java.util.Objects::isNull);
            if (state.history.size() > 100) {
                state.history.subList(100, state.history.size()).clear();
            }
            state.normalized = true;
        }
        if (state.dailyCredited == null) {
            state.dailyCredited = completedIds(this.activeDaily, state.dailyProgress, state.dailyClaimed);
            changed = true;
        }
        if (state.weeklyCredited == null) {
            state.weeklyCredited = completedIds(this.activeWeekly, state.weeklyProgress, state.weeklyClaimed);
            changed = true;
        }
        if (!this.dailyCycle.equals(state.dailyCycle)) {
            state.dailyCycle = this.dailyCycle;
            state.dailyProgress.clear();
            state.dailyClaimed.clear();
            state.dailyVisited.clear();
            state.dailyCredited.clear();
            if (state.dailyPokemon != null) {
                state.dailyPokemon.normalize(this.dailyCycle);
            }
            changed = true;
        }
        if (!this.weeklyCycle.equals(state.weeklyCycle)) {
            state.weeklyCycle = this.weeklyCycle;
            state.weeklyProgress.clear();
            state.weeklyClaimed.clear();
            state.weeklyVisited.clear();
            state.weeklyCredited.clear();
            state.faintedInBattle.clear();
            if (state.voluntary != null) {
                state.voluntary.normalize(this.weeklyCycle);
            }
            if (state.circuit != null) {
                state.circuit.normalize(this.weeklyCycle);
            }
            changed = true;
        }
        return changed;
    }

    public void record(ServerPlayerEntity player, String action) {
        this.record(player, action, 1);
    }

    public void record(ServerPlayerEntity player, String action, int amount) {
        this.record(player, action, amount, Map.of(), null);
    }

    boolean tracksHealing() {
        return this.hasActiveAction("heal");
    }

    void noteBattleFaint(ServerPlayerEntity player, UUID pokemonId) {
        if (!this.tracksHealing()) return;
        this.dirty |= this.reconcile(player);
        Set<UUID> fainted = this.players.get(player.getUuid()).faintedInBattle;
        if (fainted.size() < 64 && fainted.add(pokemonId)) this.dirty = true;
    }

    void recordBattleHeal(ServerPlayerEntity player, UUID pokemonId) {
        if (!this.tracksHealing()) return;
        this.dirty |= this.reconcile(player);
        if (this.players.get(player.getUuid()).faintedInBattle.remove(pokemonId)) {
            this.dirty = true;
            this.recordUnique(player, "heal", pokemonId.toString());
        }
    }

    public void recordMinedBlock(ServerPlayerEntity player, String blockId) {
        this.record(player, "mine", 1, Map.of("block", Set.of(blockId)), null);
    }

    void recordUnique(ServerPlayerEntity player, String action, String uniqueKey) {
        this.record(player, action, 1, Map.of(), uniqueKey);
    }

    void record(ServerPlayerEntity player, String action, int amount, Map<String, Set<String>> targets, String uniqueKey) {
        if (player == null || amount <= 0 || action == null) {
            return;
        }
        String actionKey = action.toLowerCase(Locale.ROOT);
        MinecraftServer currentServer = this.server;
        if (currentServer == null || !ACTIONS.contains(actionKey)) {
            return;
        }
        if (!currentServer.isOnThread()) {
            currentServer.execute(() -> {
                if (this.server == currentServer && currentServer.getPlayerManager().getPlayer(player.getUuid()) == player) {
                    this.record(player, actionKey, amount, targets, uniqueKey);
                }
            });
            return;
        }
        if (!this.hasActiveAction(actionKey)) return;
        boolean stateChanged = this.reconcile(player);
        PlayerState state = this.players.get(player.getUuid());
        boolean changed = recordObjectives(this.activeDaily, state.dailyProgress, state.dailyClaimed, state.dailyVisited,
                actionKey, amount, targets, uniqueKey)
            | recordObjectives(this.activeWeekly, state.weeklyProgress, state.weeklyClaimed, state.weeklyVisited,
                actionKey, amount, targets, uniqueKey)
            | state.campaign.record(this.campaign, actionKey, amount, targets, uniqueKey);
        this.markProgress(player, stateChanged, changed);
    }

    static boolean recordObjectives(List<Challenge> quests, Map<String, Integer> progress, Set<String> completed,
                                    Set<String> visited, String action, int amount, Map<String, Set<String>> targets,
                                    String uniqueKey) {
        boolean changed = updateProgress(quests, progress, completed, action,
            stage -> gain(stage, targets, amount, uniqueKey, visited));
        if (action.equals("catch") || action.equals("train")) {
            String pokemon = targets.getOrDefault("pokemon_uuid", Set.of()).stream().findFirst().orElse(null);
            changed |= PartnerTraining.record(quests, progress, completed, visited, action, pokemon, uniqueKey, amount);
        }
        return changed;
    }

    static int gain(Challenge challenge, Map<String, Set<String>> targets, int amount, String uniqueKey,
                    Set<String> visited) {
        if (!challenge.matchesTarget(targets)) return 0;
        String event = uniqueKey == null ? null : challenge.id + "/" + uniqueKey;
        if (event != null && visited.contains(event)) return 0;
        if (challenge.distinct != null) {
            String prefix = challenge.id + "/distinct/";
            String next = targets.getOrDefault(challenge.distinct, Set.of()).stream().sorted()
                .filter(value -> !visited.contains(prefix + value)).findFirst().orElse(null);
            if (next == null) return 0;
            visited.add(prefix + next);
            amount = 1;
        }
        if (event != null) visited.add(event);
        return amount;
    }

    static boolean updateProgress(List<Challenge> challenges, Map<String, Integer> progress, Set<String> claimed,
                                  String action, ToIntFunction<Challenge> gained) {
        boolean changed = false;
        for (Challenge challenge : challenges) {
            if (claimed.contains(challenge.id) || progress.getOrDefault(challenge.id, 0) >= challenge.amount) continue;
            if (challenge.objectives == null) {
                changed |= advanceObjective(challenge, progress, action, gained);
                continue;
            }
            boolean changedStage = false;
            int completed = 0;
            for (Challenge stage : challenge.objectives) {
                changedStage |= advanceObjective(stage, progress, action, gained);
                if (progress.getOrDefault(stage.id, 0) >= stage.amount) completed++;
            }
            if (changedStage) {
                if (completed > 0) progress.put(challenge.id, completed);
                changed = true;
            }
        }
        return changed;
    }

    private static boolean advanceObjective(Challenge objective, Map<String, Integer> progress, String action,
                                            ToIntFunction<Challenge> gained) {
        if (!objective.action.equals(action)) return false;
        int before = progress.getOrDefault(objective.id, 0);
        if (before >= objective.amount) return false;
        int after = ChallengeRules.advanceProgress(before, gained.applyAsInt(objective), objective.amount);
        if (after == before) return false;
        progress.put(objective.id, after);
        return true;
    }

    private void markProgress(ServerPlayerEntity player, boolean stateChanged, boolean progressChanged) {
        if (progressChanged) {
            PlayerState state = this.players.get(player.getUuid());
            state.campaign.complete(this.campaign, state.trainer, this.progressionConfig, this.dailyCycle);
            awardCompletions(this.activeDaily, state.dailyProgress, state.dailyCredited, state.trainer, true);
            awardCompletions(this.activeWeekly, state.weeklyProgress, state.weeklyCredited, state.trainer, false);
            this.pendingSync.add(player.getUuid());
        }
        this.dirty |= stateChanged || progressChanged;
    }

    private static Set<String> completedIds(List<Challenge> challenges, Map<String, Integer> progress, Set<String> claimed) {
        Set<String> completed = new HashSet<>(claimed);
        for (Challenge challenge : challenges) {
            if (progress.getOrDefault(challenge.id, 0) >= challenge.amount) completed.add(challenge.id);
        }
        return completed;
    }

    private static boolean requiredForBonus(Challenge challenge, boolean slotted, boolean difficultyRotation) {
        if (difficultyRotation) return !ChallengeRotation.isOptional(challenge);
        if (slotted) return challenge.rotation_slot != null && challenge.rotation_slot > 0;
        return challenge.rotation_slot == null && !OPTIONAL_LEGACY_ACTIONS.contains(challenge.action);
    }

    static boolean boardCompleted(List<Challenge> challenges, Map<String, Integer> progress) {
        return boardCompleted(challenges, progress, false);
    }

    static boolean boardCompleted(List<Challenge> challenges, Map<String, Integer> progress, boolean difficultyRotation) {
        boolean slotted = challenges.stream().anyMatch(challenge -> challenge.rotation_slot != null && challenge.rotation_slot > 0);
        boolean hasRequired = false;
        for (Challenge challenge : challenges) {
            if (!requiredForBonus(challenge, slotted, difficultyRotation)) continue;
            hasRequired = true;
            if (progress.getOrDefault(challenge.id, 0) < challenge.amount) return false;
        }
        return hasRequired;
    }

    private void awardCompletions(List<Challenge> challenges, Map<String, Integer> progress, Set<String> credited,
                                  TrainerProgress trainer, boolean daily) {
        boolean boardCompleted = boardCompleted(challenges, progress,
            daily ? this.dailyDifficultyRotation : this.weeklyDifficultyRotation);
        for (Challenge challenge : challenges) {
            if (progress.getOrDefault(challenge.id, 0) >= challenge.amount && credited.add(challenge.id)) {
                boolean streakDay = daily && !challenge.action.equals("trade");
                trainer.complete(this.progressionConfig, this.dailyCycle, challenge.difficulty, streakDay,
                    daily && boardCompleted, !daily && boardCompleted);
            }
        }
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
        changed |= updateProgress(state.campaign.active(this.campaign), state.campaign.counts,
            state.campaign.completed, "explore", stage -> {
                if (stage.filterValue != null && !stage.filterValue.equals(matchingBiome)) return 0;
                return state.campaign.visited.add(stage.id + "/" + region) ? 1 : 0;
            });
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
        Map<String, Integer> itemGains = null;
        for (Map.Entry<String, Stat<Item>> tracked : this.trackedCraftItems.entrySet()) {
            String itemId = tracked.getKey();
            int total = player.getStatHandler().getStat(tracked.getValue());
            Integer previous = state.craftedByItem.get(itemId);
            if (previous != null && previous == total) continue;
            state.craftedByItem.put(itemId, total);
            stateChanged = true;
            if (previous != null && total > previous) {
                if (itemGains == null) itemGains = new HashMap<>();
                itemGains.put(itemId, total - previous);
            }
        }
        if (genericGain == 0 && itemGains == null) {
            this.markProgress(player, stateChanged, false);
            return;
        }
        int allItems = genericGain;
        Map<String, Integer> gains = itemGains == null ? Map.of() : itemGains;
        ToIntFunction<Challenge> gained = challenge -> challenge.filterValue == null
            ? allItems : gains.getOrDefault(challenge.filterValue, 0);
        boolean changed = updateProgress(this.activeDaily, state.dailyProgress, state.dailyClaimed, "craft", gained)
            | updateProgress(this.activeWeekly, state.weeklyProgress, state.weeklyClaimed, "craft", gained)
            | updateProgress(state.campaign.active(this.campaign), state.campaign.counts, state.campaign.completed, "craft", gained);
        this.markProgress(player, stateChanged, changed);
        for (var crafted : gains.entrySet()) {
            String itemId = crafted.getKey();
            if (this.trackedBallItems.contains(itemId)) {
                this.record(player, "craft_ball", crafted.getValue(), Map.of("item", Set.of(itemId)), null);
            }
        }
    }

    private void updateTrackedObjectives() {
        this.tracksGenericCrafting = false;
        Map<String, Stat<Item>> craftItems = new HashMap<>();
        Set<String> biomes = new HashSet<>();
        Set<String> actions = new HashSet<>();
        List<Challenge> active = new ArrayList<>(this.activeDaily);
        active.addAll(this.activeWeekly);
        active.addAll(this.campaign);
        List<Challenge> objectives = active.stream().flatMap(challenge -> challenge.stages().stream()).toList();
        for (Challenge challenge : objectives) {
            actions.add(challenge.action);
            if (challenge.action.equals("catch_train")) {
                actions.add("catch");
                actions.add("train");
            }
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
        Set<String> ballItems = new HashSet<>();
        if (actions.contains("craft_ball")) {
            for (Item item : Registries.ITEM) {
                if (item instanceof PokeBallItem) {
                    String id = Registries.ITEM.getId(item).toString();
                    craftItems.putIfAbsent(id, Stats.CRAFTED.getOrCreateStat(item));
                    ballItems.add(id);
                }
            }
        }
        this.activeActions = Set.copyOf(actions);
        this.trackedCraftItems = Map.copyOf(craftItems);
        this.trackedBallItems = Set.copyOf(ballItems);
        this.trackedBiomes = Set.copyOf(biomes);
    }

    private boolean hasActiveAction(String action) {
        return this.activeActions.contains(action);
    }

    AtlasManager atlas() {
        return this.atlas;
    }

    public boolean acceptAtlasCharter(ServerPlayerEntity player) {
        if (player == null || this.server == null || !this.server.isOnThread() || !this.atlas.isLoaded()) return false;
        boolean stateChanged = this.reconcile(player);
        PlayerState state = this.players.get(player.getUuid());
        boolean changed = this.atlas.acceptCharter(player, state.atlas);
        if (stateChanged || changed) {
            this.dirty = true;
            this.saveProgress();
            this.sync(player);
            if (changed) {
                player.sendMessage(Text.translatable("message.cobbleverse_challenges.atlas_accepted"), true);
            }
        }
        return changed;
    }

    void recordAtlasCatch(ServerPlayerEntity player, String species, boolean shiny, String form, Set<String> types) {
        runAtlasEvent(player, state -> this.atlas.onCatch(player, state.atlas, species, shiny, form, types));
    }

    void recordJournalCapture(ServerPlayerEntity player, String species, int level, boolean shiny,
                              boolean legendary, String uniqueKey) {
        if (player == null || species == null || species.isBlank()) return;
        MinecraftServer currentServer = this.server;
        if (currentServer == null) return;
        if (!currentServer.isOnThread()) {
            currentServer.execute(() -> {
                if (this.server == currentServer && currentServer.getPlayerManager().getPlayer(player.getUuid()) == player) {
                    this.recordJournalCapture(player, species, level, shiny, legendary, uniqueKey);
                }
            });
            return;
        }
        boolean stateChanged = this.reconcile(player);
        PlayerState state = this.players.get(player.getUuid());
        boolean changed = state.journal.recordCapture(uniqueKey, species, level, shiny, legendary, Instant.now());
        if (changed) this.pendingSync.add(player.getUuid());
        this.dirty |= stateChanged || changed;
    }

    void recordVoluntaryCapture(ServerPlayerEntity player, String species, int level, String ballId, String pokemonUuid) {
        runOnServerThread(player, () -> {
            boolean stateChanged = this.reconcile(player);
            PlayerState state = this.players.get(player.getUuid());
            boolean wasComplete = state.voluntary.completed;
            boolean changed = this.voluntary.onCapture(state.voluntary, this.voluntaryConfig, this.weeklyCycle,
                species, level, ballId, pokemonUuid);
            if (changed) {
                this.pendingSync.add(player.getUuid());
                if (!wasComplete && state.voluntary.completed) {
                    player.sendMessage(Text.translatable("message.cobbleverse_challenges.voluntary_completed",
                        Text.translatable("screen.cobbleverse_challenges.voluntary_" + state.voluntary.activeId + "_title")), true);
                }
            }
            this.dirty |= stateChanged || changed;
        });
    }

    void recordVoluntaryBattleStart(ServerPlayerEntity player, boolean isPvP, VoluntaryChallenges.ActiveBattle battle) {
        runOnServerThread(player, () -> {
            if (this.reconcile(player)) this.dirty = true;
            this.voluntary.onBattleStart(player.getUuid(), isPvP, battle);
        });
    }

    void recordVoluntaryOwnFaint(ServerPlayerEntity player, String battleId, boolean isPvP) {
        runOnServerThread(player, () -> {
            boolean stateChanged = this.reconcile(player);
            PlayerState state = this.players.get(player.getUuid());
            boolean changed = this.voluntary.onOwnFaint(player.getUuid(), state.voluntary, this.voluntaryConfig,
                this.weeklyCycle, battleId, isPvP);
            if (changed) {
                this.pendingSync.add(player.getUuid());
                player.sendMessage(Text.translatable("message.cobbleverse_challenges.voluntary_streak_broken"), false);
            }
            this.dirty |= stateChanged || changed;
        });
    }

    void recordVoluntaryBattleVictory(ServerPlayerEntity player, String battleId, boolean isPvP, boolean wasWildCapture,
                                      int playerMaxLevel, int opponentMaxLevel, int partySize,
                                      List<Set<String>> partyTypes, boolean anyFainted) {
        runOnServerThread(player, () -> {
            boolean stateChanged = this.reconcile(player);
            PlayerState state = this.players.get(player.getUuid());
            int before = state.voluntary.progress;
            boolean wasComplete = state.voluntary.completed;
            boolean changed = this.voluntary.onBattleVictory(player.getUuid(), state.voluntary, this.voluntaryConfig,
                this.weeklyCycle, battleId, isPvP, wasWildCapture, playerMaxLevel, opponentMaxLevel,
                partySize, partyTypes, anyFainted);
            if (changed) {
                this.pendingSync.add(player.getUuid());
                if (before > 0 && state.voluntary.progress == 0 && !state.voluntary.completed) {
                    player.sendMessage(Text.translatable("message.cobbleverse_challenges.voluntary_streak_broken"), false);
                } else if (!wasComplete && state.voluntary.completed) {
                    player.sendMessage(Text.translatable("message.cobbleverse_challenges.voluntary_completed",
                        Text.translatable("screen.cobbleverse_challenges.voluntary_" + state.voluntary.activeId + "_title")), true);
                }
            }
            this.dirty |= stateChanged || changed;
        });
    }

    void recordVoluntaryBattleDefeat(ServerPlayerEntity player, boolean isPvP) {
        runOnServerThread(player, () -> {
            boolean stateChanged = this.reconcile(player);
            PlayerState state = this.players.get(player.getUuid());
            boolean changed = this.voluntary.onBattleDefeat(player.getUuid(), state.voluntary, this.voluntaryConfig,
                this.weeklyCycle, isPvP);
            if (changed) {
                this.pendingSync.add(player.getUuid());
                player.sendMessage(Text.translatable("message.cobbleverse_challenges.voluntary_streak_broken"), false);
            }
            this.dirty |= stateChanged || changed;
        });
    }

    void recordVoluntaryBattleFled(ServerPlayerEntity player, boolean isPvP) {
        runOnServerThread(player, () -> {
            boolean stateChanged = this.reconcile(player);
            PlayerState state = this.players.get(player.getUuid());
            boolean changed = this.voluntary.onBattleFled(player.getUuid(), state.voluntary, this.voluntaryConfig,
                this.weeklyCycle, isPvP);
            if (changed) {
                this.pendingSync.add(player.getUuid());
                player.sendMessage(Text.translatable("message.cobbleverse_challenges.voluntary_streak_broken"), false);
            }
            this.dirty |= stateChanged || changed;
        });
    }

    void recordVoluntaryBattleEnded(ServerPlayerEntity player, boolean isPvP, boolean wasVictory, boolean wasCapture,
                                    boolean wasForfeit, boolean wasFled, boolean wasStopped) {
        runOnServerThread(player, () -> {
            boolean stateChanged = this.reconcile(player);
            PlayerState state = this.players.get(player.getUuid());
            boolean changed = this.voluntary.onBattleEnded(player.getUuid(), state.voluntary, this.voluntaryConfig,
                this.weeklyCycle, isPvP, wasVictory, wasCapture, wasForfeit, wasFled, wasStopped);
            if (changed) {
                this.pendingSync.add(player.getUuid());
                player.sendMessage(Text.translatable("message.cobbleverse_challenges.voluntary_streak_broken"), false);
            }
            this.dirty |= stateChanged || changed;
        });
    }

    void recordDailyPokemonCapture(ServerPlayerEntity player, String species, int ivSum, String pokemonUuid) {
        runOnServerThread(player, () -> {
            boolean stateChanged = this.reconcile(player);
            if (this.ensureDailyPokemonSelection()) stateChanged = true;
            PlayerState state = this.players.get(player.getUuid());
            if (state == null || this.dailyPokemonSelection == null || !this.dailyPokemonConfig.isEnabled()) {
                this.dirty |= stateChanged;
                return;
            }

            // Snapshot prior dailyPokemon state for safe rollback if saving before payout fails.
            boolean prevCaught = state.dailyPokemon.caughtToday;
            int prevBestIv = state.dailyPokemon.bestIvSum;
            String prevBestMedal = state.dailyPokemon.bestMedal;
            int prevPaidMedal = state.dailyPokemon.paidMedalBonus;
            int prevStreak = state.dailyPokemon.streak;
            int prevBestStreak = state.dailyPokemon.bestStreak;
            String prevLastCycle = state.dailyPokemon.lastCatchCycle;
            var prevSeen = new HashSet<>(state.dailyPokemon.seenPokemonUuids);

            var outcome = PokemonOfTheDay.onCapture(
                state.dailyPokemon, this.dailyPokemonSelection, this.dailyPokemonConfig,
                this.dailyCycle, species, ivSum, pokemonUuid, state.pendingMissionRewards);
            if (!outcome.matched()) {
                this.dirty |= stateChanged;
                return;
            }

            long prevJournalPotdCount = state.journal.dailyPokemonCaptures;
            int prevJournalPotdStreak = state.journal.bestDailyPokemonStreak;
            var prevJournalPotdList = state.journal.recentDailyPokemon == null
                ? new ArrayList<TrainerJournal.DailyPokemonRecord>()
                : new ArrayList<>(state.journal.recentDailyPokemon);

            state.journal.recordDailyPokemon(
                this.dailyCycle, this.dailyPokemonSelection.species, outcome.ivSum(),
                state.dailyPokemon.bestMedal, outcome.currentStreak(), Instant.now());

            this.dirty = true;
            if (!outcome.payouts().isEmpty()) {
                if (!this.saveProgress()) {
                    state.dailyPokemon.caughtToday = prevCaught;
                    state.dailyPokemon.bestIvSum = prevBestIv;
                    state.dailyPokemon.bestMedal = prevBestMedal;
                    state.dailyPokemon.paidMedalBonus = prevPaidMedal;
                    state.dailyPokemon.streak = prevStreak;
                    state.dailyPokemon.bestStreak = prevBestStreak;
                    state.dailyPokemon.lastCatchCycle = prevLastCycle;
                    state.dailyPokemon.seenPokemonUuids = prevSeen;
                    state.journal.dailyPokemonCaptures = prevJournalPotdCount;
                    state.journal.bestDailyPokemonStreak = prevJournalPotdStreak;
                    state.journal.recentDailyPokemon = prevJournalPotdList;
                    for (var chunk : outcome.payouts()) {
                        state.pendingMissionRewards.remove(chunk.key());
                    }
                    player.sendMessage(Text.translatable("message.cobbleverse_challenges.save_failed"), false);
                    return;
                }
                this.deliverMissionRewards(player);
                if (outcome.firstCatchToday()) {
                    player.sendMessage(Text.translatable("message.cobbleverse_challenges.potd_caught",
                        outcome.totalPaid(), outcome.ivSum(), outcome.currentStreak()), true);
                } else if (outcome.medalUpgraded()) {
                    player.sendMessage(Text.translatable("message.cobbleverse_challenges.potd_medal_upgrade",
                        Text.translatable("screen.cobbleverse_challenges.potd_medal_" + outcome.medal()),
                        outcome.medalDiffPaid(), outcome.ivSum()), true);
                }
            }
            this.pendingSync.add(player.getUuid());
        });
    }

    void recordCircuitScan(ServerPlayerEntity player, String pokemonUuid, String species, String form,
                           boolean shiny, String biome) {
        runOnServerThread(player, () -> {
            boolean stateChanged = this.reconcile(player);
            if (this.ensureCircuitBoard()) stateChanged = true;
            PlayerState state = this.players.get(player.getUuid());
            if (state == null || this.circuitBoard == null) {
                this.dirty |= stateChanged;
                return;
            }
            var out = this.circuit.onScan(state.circuit, this.circuitBoard, this.circuitConfig, this.worldKey(),
                pokemonUuid, species, form, shiny, biome, Instant.now());
            this.finishCircuitOutcome(player, stateChanged, out);
        });
    }

    void recordCircuitCapture(ServerPlayerEntity player, String pokemonUuid, String species, String form,
                              boolean shiny, String biome, String pokeBallId) {
        runOnServerThread(player, () -> {
            boolean stateChanged = this.reconcile(player);
            if (this.ensureCircuitBoard()) stateChanged = true;
            PlayerState state = this.players.get(player.getUuid());
            if (state == null || this.circuitBoard == null) {
                this.dirty |= stateChanged;
                return;
            }
            var out = this.circuit.onCapture(state.circuit, this.circuitBoard, this.circuitConfig, this.worldKey(),
                pokemonUuid, species, form, shiny, biome, pokeBallId, Instant.now());
            this.finishCircuitOutcome(player, stateChanged, out);
        });
    }

    void recordCircuitEvolution(ServerPlayerEntity player, String pokemonUuid, String newSpecies,
                                String newForm, boolean shiny) {
        runOnServerThread(player, () -> {
            boolean stateChanged = this.reconcile(player);
            PlayerState state = this.players.get(player.getUuid());
            if (state == null) {
                this.dirty |= stateChanged;
                return;
            }
            boolean changed = this.circuit.onEvolution(state.circuit, this.weeklyCycle, pokemonUuid, newSpecies, newForm, shiny);
            if (changed) this.pendingSync.add(player.getUuid());
            this.dirty |= stateChanged || changed;
        });
    }

    void recordCircuitBattleStart(ServerPlayerEntity player, boolean isPvP, MasterCircuit.ActiveBattle battle) {
        runOnServerThread(player, () -> this.circuit.onBattleStart(player.getUuid(), isPvP, battle));
    }

    void recordCircuitOwnFaint(ServerPlayerEntity player, String battleId, boolean isPvP) {
        runOnServerThread(player, () -> {
            boolean stateChanged = this.reconcile(player);
            PlayerState state = this.players.get(player.getUuid());
            if (state == null) {
                this.dirty |= stateChanged;
                return;
            }
            var out = this.circuit.onOwnFaint(player.getUuid(), state.circuit, this.circuitConfig, this.weeklyCycle, battleId, isPvP);
            this.finishCircuitOutcome(player, stateChanged, out);
        });
    }

    void recordCircuitBattleVictory(ServerPlayerEntity player, String battleId, boolean isPvP, boolean wasWildCapture,
                                    int playerMaxLevel, int opponentMaxLevel, boolean anyFainted,
                                    boolean superEffectiveKo, boolean switchedInBattle, boolean passiveKo,
                                    String verifiedFinisherUuid, String finisherSpecies, String finisherForm,
                                    boolean finisherShiny) {
        runOnServerThread(player, () -> {
            boolean stateChanged = this.reconcile(player);
            if (this.ensureCircuitBoard()) stateChanged = true;
            PlayerState state = this.players.get(player.getUuid());
            if (state == null || this.circuitBoard == null) {
                this.dirty |= stateChanged;
                return;
            }
            var out = this.circuit.onBattleVictory(player.getUuid(), state.circuit, this.circuitBoard, this.circuitConfig,
                this.worldKey(), battleId, isPvP, wasWildCapture, playerMaxLevel, opponentMaxLevel,
                anyFainted, superEffectiveKo, switchedInBattle, passiveKo,
                verifiedFinisherUuid, finisherSpecies, finisherForm, finisherShiny, Instant.now());
            this.finishCircuitOutcome(player, stateChanged, out);
        });
    }

    void recordCircuitBattleDefeat(ServerPlayerEntity player, boolean isPvP) {
        runOnServerThread(player, () -> {
            boolean stateChanged = this.reconcile(player);
            PlayerState state = this.players.get(player.getUuid());
            if (state == null) {
                this.dirty |= stateChanged;
                return;
            }
            var out = this.circuit.onBattleDefeat(player.getUuid(), state.circuit, this.circuitConfig, this.weeklyCycle, isPvP);
            this.finishCircuitOutcome(player, stateChanged, out);
        });
    }

    void recordCircuitBattleFled(ServerPlayerEntity player, boolean isPvP) {
        runOnServerThread(player, () -> {
            boolean stateChanged = this.reconcile(player);
            PlayerState state = this.players.get(player.getUuid());
            if (state == null) {
                this.dirty |= stateChanged;
                return;
            }
            var out = this.circuit.onBattleFled(player.getUuid(), state.circuit, this.circuitConfig, this.weeklyCycle, isPvP);
            this.finishCircuitOutcome(player, stateChanged, out);
        });
    }

    void recordCircuitBattleEnded(ServerPlayerEntity player, boolean isPvP, boolean wasVictory, boolean wasCapture,
                                  boolean wasForfeit, boolean wasFled, boolean wasStopped) {
        runOnServerThread(player, () -> {
            boolean stateChanged = this.reconcile(player);
            PlayerState state = this.players.get(player.getUuid());
            if (state == null) {
                this.dirty |= stateChanged;
                return;
            }
            var out = this.circuit.onBattleEnded(player.getUuid(), state.circuit, this.circuitConfig, this.weeklyCycle,
                isPvP, wasVictory, wasCapture, wasForfeit, wasFled, wasStopped);
            this.finishCircuitOutcome(player, stateChanged, out);
        });
    }

    private void finishCircuitOutcome(ServerPlayerEntity player, boolean stateChanged, MasterCircuit.EventOutcome out) {
        this.dirty |= stateChanged || out.changed();
        if (!out.changed()) return;
        // Persist victory + postcard + ribbon + title (or gold border upgrade) atomically immediately.
        if (out.wonWeek() || out.goldBorderUpgraded()) {
            this.saveProgress();
        }
        if (out.wonWeek()) {
            PlayerState st = this.players.get(player.getUuid());
            String fid = st == null ? "" : st.circuit.wonFinale;
            player.sendMessage(Text.translatable("message.cobbleverse_challenges.circuit_week_won",
                Text.translatable("screen.cobbleverse_challenges.circuit_finale_" + fid + "_title")), true);
        } else if (out.goldBorderUpgraded()) {
            player.sendMessage(Text.translatable("message.cobbleverse_challenges.circuit_gold_border"), true);
        }
        if (out.unlockedMasterTitle()) {
            player.sendMessage(Text.translatable("message.cobbleverse_challenges.circuit_master_unlocked"), false);
        }
        if (!out.feedbackKey().isEmpty()) {
            if (out.feedbackArg().isEmpty()) {
                player.sendMessage(Text.translatable("message.cobbleverse_challenges." + out.feedbackKey()), false);
            } else {
                player.sendMessage(Text.translatable("message.cobbleverse_challenges." + out.feedbackKey(), out.feedbackArg()), false);
            }
        }
        this.pendingSync.add(player.getUuid());
    }

    private void runOnServerThread(ServerPlayerEntity player, Runnable task) {
        if (player == null) return;
        MinecraftServer currentServer = this.server;
        if (currentServer == null) return;
        if (!currentServer.isOnThread()) {
            currentServer.execute(() -> {
                if (this.server == currentServer && currentServer.getPlayerManager().getPlayer(player.getUuid()) == player) {
                    task.run();
                }
            });
            return;
        }
        task.run();
    }

    void recordAtlasReviveFossil(ServerPlayerEntity player, String species, boolean shiny, String form, Set<String> types) {
        runAtlasEvent(player, state -> this.atlas.onReviveFossil(player, state.atlas, species, shiny, form, types));
    }

    void recordAtlasEvolve(ServerPlayerEntity player, String species, boolean shiny, String form, Set<String> types) {
        runAtlasEvent(player, state -> this.atlas.onEvolve(player, state.atlas, species, shiny, form, types));
    }

    void recordAtlasHatch(ServerPlayerEntity player, String species, boolean shiny, String form, Set<String> types) {
        runAtlasEvent(player, state -> this.atlas.onHatch(player, state.atlas, species, shiny, form, types));
    }

    void recordAtlasWildVictory(ServerPlayerEntity player, String defeatedSpecies) {
        recordAtlasWildVictory(player, defeatedSpecies, Set.of());
    }

    void recordAtlasWildVictory(ServerPlayerEntity player, String defeatedSpecies, Set<String> types) {
        runAtlasEvent(player, state -> this.atlas.onWildVictory(player, state.atlas, defeatedSpecies, types));
    }

    void recordAtlasScan(ServerPlayerEntity player, String species, Set<String> types, String biome) {
        runAtlasEvent(player, state -> this.atlas.onScan(player, state.atlas, species, types, biome));
    }

    void recordAtlasTrainerVictory(ServerPlayerEntity player) {
        runAtlasEvent(player, state -> this.atlas.onTrainerVictory(player, state.atlas));
    }

    void recordAtlasRichBattleVictory(ServerPlayerEntity player, String defeatedSpecies, Set<String> types,
                                      int opponentLevel, int playerActiveLevel, String finisherUuid,
                                      String finishingMoveType, boolean superEffective, boolean switched,
                                      boolean anyFainted, Set<String> participated, Set<String> fainted,
                                      String battleId, boolean battleWon) {
        runAtlasEvent(player, state -> this.atlas.onRichBattleVictory(player, state.atlas, defeatedSpecies, types,
            opponentLevel, playerActiveLevel, finisherUuid, finishingMoveType, superEffective, switched,
            anyFainted, participated, fainted, battleId, battleWon));
    }

    void recordAtlasPlayerFaint(ServerPlayerEntity player, String faintedUuid) {
        runAtlasEvent(player, state -> this.atlas.onPlayerFaint(player, state.atlas, faintedUuid));
    }

    void recordAtlasBattleDefeat(ServerPlayerEntity player) {
        runAtlasEvent(player, state -> this.atlas.onBattleDefeat(player, state.atlas));
    }

    public boolean handleChronicleAction(ServerPlayerEntity player, String payload) {
        if (player == null || payload == null || this.server == null || !this.server.isOnThread()
                || !this.atlas.isLoaded() || this.atlas.chronicles() == null) {
            return false;
        }
        String[] parts = payload.split(":", 3);
        if (parts.length < 2) return false;
        String cid = parts[0];
        String action = parts[1];
        String arg = parts.length >= 3 ? parts[2] : "";
        if (!cid.isEmpty() && !CHRONICLE_ID.matcher(cid).matches()) return false;
        if (!action.matches("[a-z0-9_]{2,28}")) return false;
        if (arg.length() > 64) return false;
        if (this.reconcile(player)) this.saveProgress();
        PlayerState state = this.players.get(player.getUuid());
        if (state == null) return false;
        state.atlas.normalize();
        var party = CobblemonBridge.readChronicleParty(player);
        var res = this.atlas.chronicles().handleAction(state.atlas.chronicles, cid, action, arg, party);
        if (res.changed()) {
            this.dirty = true;
            this.saveProgress();
            this.sync(player);
        }
        return res.ok();
    }

    public boolean claimChronicle(ServerPlayerEntity player, String chronicleId) {
        if (player == null || chronicleId == null || this.server == null || !this.server.isOnThread()
                || !this.atlas.isLoaded() || this.atlas.chronicles() == null) {
            return false;
        }
        if (this.reconcile(player)) this.saveProgress();
        PlayerState state = this.players.get(player.getUuid());
        state.atlas.normalize();
        var cm = this.atlas.chronicles();
        var entry = cm.catalog().entry(chronicleId);
        if (entry == null) return false;
        var res = cm.claim(state.atlas.chronicles, chronicleId);
        if (!res.ok()) {
            player.sendMessage(Text.translatable("message.cobbleverse_challenges.not_complete"), false);
            return false;
        }
        List<TrainerProgress.MilestoneItem> items = new ArrayList<>();
        for (var it : res.items()) {
            Identifier id = Identifier.tryParse(it.id());
            if (id != null && Registries.ITEM.containsId(id)) {
                items.add(new TrainerProgress.MilestoneItem(it.id(), it.count()));
            }
        }
        String worldKey = this.server.getSaveProperties() == null ? "world" : this.server.getSaveProperties().getLevelName();
        String payoutKey = AtlasManager.payoutKey(worldKey, chronicleId);
        state.atlas.pendingRewards.put(payoutKey, new AtlasManager.PendingPayout(res.cobbleDollars(), items));
        this.dirty = true;
        if (!this.saveProgress()) {
            state.atlas.chronicles.claimed.remove(chronicleId);
            state.atlas.pendingRewards.remove(payoutKey);
            player.sendMessage(Text.translatable("message.cobbleverse_challenges.save_failed"), false);
            return false;
        }
        this.deliverAtlasRewards(player);
        this.sync(player);
        return true;
    }

    public boolean selectChronicleTitle(ServerPlayerEntity player, String titleId) {
        if (player == null || titleId == null || this.server == null || !this.server.isOnThread()
                || !this.atlas.isLoaded()) {
            return false;
        }
        if (this.reconcile(player)) this.saveProgress();
        PlayerState state = this.players.get(player.getUuid());
        state.atlas.normalize();
        if (!state.atlas.chronicles.titles.contains(titleId)) return false;
        state.atlas.chronicles.selectedTitle = titleId;
        this.dirty = true;
        this.saveProgress();
        this.sync(player);
        return true;
    }

    private void runAtlasEvent(ServerPlayerEntity player, java.util.function.Predicate<PlayerState> action) {
        if (player == null || !this.atlas.isLoaded()) return;
        MinecraftServer currentServer = this.server;
        if (currentServer == null) return;
        if (!currentServer.isOnThread()) {
            currentServer.execute(() -> {
                if (this.server == currentServer && currentServer.getPlayerManager().getPlayer(player.getUuid()) == player) {
                    this.runAtlasEvent(player, action);
                }
            });
            return;
        }
        boolean stateChanged = this.reconcile(player);
        PlayerState state = this.players.get(player.getUuid());
        boolean changed = action.test(state);
        if (changed) this.pendingSync.add(player.getUuid());
        this.dirty |= stateChanged || changed;
    }

    public boolean claimAtlas(ServerPlayerEntity player, String questId) {
        if (player == null || questId == null || this.server == null || !this.server.isOnThread() || !this.atlas.isLoaded()) {
            return false;
        }
        if (this.reconcile(player)) this.saveProgress();
        PlayerState state = this.players.get(player.getUuid());
        var prep = this.atlas.prepareClaim(state.atlas, questId, false, Registries.ITEM::containsId);
        switch (prep.status()) {
            case OK -> {}
            case LINKED_TO_CAMPAIGN -> {
                player.sendMessage(Text.translatable("message.cobbleverse_challenges.atlas_linked_campaign"), false);
                return false;
            }
            case UNAVAILABLE, FTB_MANAGED -> {
                player.sendMessage(Text.translatable("message.cobbleverse_challenges.atlas_unavailable"), false);
                return false;
            }
            case NOT_FOUND -> {
                player.sendMessage(Text.translatable("message.cobbleverse_challenges.not_active"), false);
                return false;
            }
            case NOT_COMPLETE, ALREADY_CLAIMED -> {
                player.sendMessage(Text.translatable("message.cobbleverse_challenges.not_complete"), false);
                return false;
            }
        }
        String worldKey = this.server.getSaveProperties() == null ? "world" : this.server.getSaveProperties().getLevelName();
        String payoutKey = AtlasManager.payoutKey(worldKey, questId);
        state.atlas.claimed.add(questId);
        state.atlas.pendingRewards.put(payoutKey, prep.payout());
        AtlasCatalog.Row row = prep.row();
        HistoryEntry history = new HistoryEntry();
        history.id = row.id();
        history.title = row.en_us().title();
        history.objective = row.en_us().objective();
        history.description = "Atlas \u2022 " + row.chapter();
        history.difficulty = row.shiny() ? "elite" : "hard";
        history.action = row.tasks().isEmpty() ? "catch" : row.tasks().getFirst().kind();
        history.progress = history.amount = 1;
        history.claimed = true;
        state.history.add(0, history);
        HistoryEntry evicted = state.history.size() > 100 ? state.history.remove(state.history.size() - 1) : null;
        this.dirty = true;
        if (!this.saveProgress()) {
            state.atlas.claimed.remove(questId);
            state.atlas.pendingRewards.remove(payoutKey);
            state.history.remove(history);
            if (evicted != null) state.history.add(evicted);
            player.sendMessage(Text.translatable("message.cobbleverse_challenges.save_failed"), false);
            return false;
        }
        this.deliverAtlasRewards(player);
        if (!prep.missingItems().isEmpty()) {
            CobbleverseChallenges.LOGGER.warn("Codex claim {} for {} skipped unregistered optional reward items: {}",
                questId, player.getUuid(), prep.missingItems());
        }
        if (!state.atlas.pendingRewards.containsKey(payoutKey)) {
            player.sendMessage(Text.translatable("message.cobbleverse_challenges.atlas_claimed",
                localizedAtlasTitle(row, playerLanguage(player))), true);
        } else {
            player.sendMessage(Text.translatable("message.cobbleverse_challenges.mission_reward_pending"), false);
        }
        this.sync(player);
        return true;
    }

    static String localizedAtlasTitle(AtlasCatalog.Row row, String clientLanguage) {
        if (row == null) return "";
        boolean spanish = clientLanguage != null && clientLanguage.toLowerCase(Locale.ROOT).startsWith("es");
        if (row.label() != null) {
            String primary = spanish ? row.label().es_es() : row.label().en_us();
            String fallback = spanish ? row.label().en_us() : row.label().es_es();
            if (primary != null && !primary.isBlank()) return primary;
            if (fallback != null && !fallback.isBlank()) return fallback;
            return row.id() == null ? "" : row.id();
        }
        AtlasCatalog.Texts primary = spanish ? row.es_es() : row.en_us();
        AtlasCatalog.Texts fallback = spanish ? row.en_us() : row.es_es();
        if (primary != null && primary.title() != null && !primary.title().isBlank()) return primary.title();
        if (fallback != null && fallback.title() != null && !fallback.title().isBlank()) return fallback.title();
        return row.id() == null ? "" : row.id();
    }

    private static String playerLanguage(ServerPlayerEntity player) {
        if (player == null) return "en_us";
        var options = player.getClientOptions();
        return options == null || options.language() == null ? "en_us" : options.language();
    }

    private void deliverAtlasRewards(ServerPlayerEntity player) {
        PlayerState state = this.players.get(player.getUuid());
        if (!this.stateWritable || !player.isAlive() || state == null || state.atlas == null
            || player.networkHandler == null || !player.networkHandler.isConnectionOpen()
            || state.atlas.pendingRewards == null || state.atlas.pendingRewards.isEmpty()) return;
        var completed = new HashMap<String, AtlasManager.PendingPayout>();
        for (var entry : state.atlas.pendingRewards.entrySet()) {
            try {
                AtlasManager.PendingPayout payout = entry.getValue();
                if (MilestonePayout.deliver(this.server, player, entry.getKey(), payout.cobbleDollars(), payout.items())) {
                    completed.put(entry.getKey(), payout);
                }
            } catch (IOException | RuntimeException exception) {
                CobbleverseChallenges.LOGGER.error("Could not checkpoint atlas reward {} for {}.",
                    entry.getKey(), player.getUuid(), exception);
                break;
            }
        }
        if (completed.isEmpty()) return;
        state.atlas.pendingRewards.keySet().removeAll(completed.keySet());
        this.dirty = true;
        if (this.saveProgress()) {
            completed.keySet().forEach(key -> MilestonePayout.forgetReceipt(player, key));
            pendingSync.add(player.getUuid());
        } else {
            state.atlas.pendingRewards.putAll(completed);
        }
    }

    public boolean claim(ServerPlayerEntity player, String challengeId) {
        if (this.server == null || !this.server.isOnThread()) return false;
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
        boolean main = challenge.chapter != null;
        boolean daily = challenge.period == ChallengePeriod.DAILY;
        Map<String, Integer> progress = main ? state.campaign.counts : daily ? state.dailyProgress : state.weeklyProgress;
        Set<String> claimed = main ? state.campaign.claimed : daily ? state.dailyClaimed : state.weeklyClaimed;
        if ((main && !state.campaign.completed.contains(challenge.id))
            || !ChallengeRules.canClaim(progress.getOrDefault(challenge.id, 0), challenge.amount, claimed.contains(challenge.id))) {
            player.sendMessage(Text.translatable("message.cobbleverse_challenges.not_complete"), false);
            return false;
        }
        claimed.add(challenge.id);
        String payoutKey = payoutKey(challenge);
        state.pendingMissionRewards.put(payoutKey, challenge.rewards);
        HistoryEntry history = new HistoryEntry();
        history.id = challenge.id;
        history.title = challenge.title;
        history.objective = challenge.description;
        history.description = main ? "Main • " + challenge.chapter.id() : Text.translatable(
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
            state.pendingMissionRewards.remove(payoutKey);
            state.history.remove(history);
            if (evicted != null) {
                state.history.add(evicted);
            }
            player.sendMessage(Text.translatable("message.cobbleverse_challenges.save_failed"), false);
            return false;
        }
        this.deliverMissionRewards(player);
        if (!state.pendingMissionRewards.containsKey(payoutKey)) {
            player.sendMessage(Text.translatable("message.cobbleverse_challenges.claimed", challenge.title), true);
        } else {
            player.sendMessage(Text.translatable("message.cobbleverse_challenges.mission_reward_pending"), false);
        }
        this.sync(player);
        return true;
    }

    public boolean openDailyChest(ServerPlayerEntity player, String requestCycle) {
        if (player == null || requestCycle == null || this.server == null || !this.server.isOnThread()) {
            return false;
        }
        if (this.reconcile(player)) {
            this.saveProgress();
        }
        PlayerState state = this.players.get(player.getUuid());
        String prevOpened = state.dailyChest.openedCycle;
        String prevRolled = state.dailyChest.rolledCycle;
        Reward prevReward = state.dailyChest.rolledReward;
        String payoutKey = DailyChest.payoutKey(this.dailyCycle);

        DailyChest.OpenOutcome outcome = DailyChest.prepareOpen(
            state.dailyChest, this.dailyCycle, requestCycle,
            this.activeDaily, state.dailyClaimed, state.pendingMissionRewards,
            this.dailyChestConfig, this.dailyChestRandom);

        switch (outcome) {
            case STALE_CYCLE -> {
                this.sync(player);
                return false;
            }
            case LOCKED -> {
                int needed = DailyChest.requiredClaims(this.dailyChestConfig, this.activeDaily);
                player.sendMessage(Text.translatable("message.cobbleverse_challenges.daily_chest_locked", needed), false);
                this.sync(player);
                return false;
            }
            case ALREADY_OPENED -> {
                player.sendMessage(Text.translatable("message.cobbleverse_challenges.daily_chest_already_opened"), false);
                this.sync(player);
                return false;
            }
            case ROLLED_NEW -> {
                this.dirty = true;
                // Persist rolled prize BEFORE delivering so retries/restarts never re-roll or duplicate.
                if (!this.saveProgress()) {
                    state.dailyChest.openedCycle = prevOpened;
                    state.dailyChest.rolledCycle = prevRolled;
                    state.dailyChest.rolledReward = prevReward;
                    state.pendingMissionRewards.remove(payoutKey);
                    player.sendMessage(Text.translatable("message.cobbleverse_challenges.save_failed"), false);
                    return false;
                }
                this.deliverMissionRewards(player);
                if (!state.pendingMissionRewards.containsKey(payoutKey)) {
                    player.sendMessage(Text.translatable("message.cobbleverse_challenges.daily_chest_opened",
                        formatChestReward(state.dailyChest.rolledReward)), true);
                } else {
                    player.sendMessage(Text.translatable("message.cobbleverse_challenges.daily_chest_pending"), false);
                }
                this.sync(player);
                return true;
            }
            case RETRY_PENDING -> {
                this.deliverMissionRewards(player);
                if (!state.pendingMissionRewards.containsKey(payoutKey)) {
                    player.sendMessage(Text.translatable("message.cobbleverse_challenges.daily_chest_opened",
                        formatChestReward(state.dailyChest.rolledReward)), true);
                } else {
                    player.sendMessage(Text.translatable("message.cobbleverse_challenges.daily_chest_pending"), false);
                }
                this.sync(player);
                return !state.pendingMissionRewards.containsKey(payoutKey);
            }
        }
        return false;
    }

    private static Text formatChestReward(Reward reward) {
        if (reward == null) return Text.empty();
        var parts = new ArrayList<Text>();
        if (reward.cobble_dollars > 0) {
            parts.add(Text.literal(reward.cobble_dollars + " CD"));
        }
        if (reward.items != null) {
            for (var entry : reward.items.entrySet()) {
                if (entry.getValue() == null || entry.getValue() <= 0) continue;
                Identifier id = Identifier.tryParse(entry.getKey());
                Item item = id == null ? null : Registries.ITEM.getOrEmpty(id).orElse(null);
                Text itemName = item != null ? item.getName() : Text.literal(entry.getKey());
                parts.add(Text.literal(entry.getValue() + " × ").append(itemName));
            }
        }
        if (parts.isEmpty()) return Text.empty();
        var combined = parts.getFirst().copy();
        for (int i = 1; i < parts.size(); i++) {
            combined.append(Text.literal(" + ")).append(parts.get(i));
        }
        return combined;
    }

    private String payoutKey(Challenge challenge) {
        if (challenge.chapter != null) return "MAIN/" + challenge.id;
        String cycle = challenge.period == ChallengePeriod.DAILY ? dailyCycle : weeklyCycle;
        return challenge.period.name() + "/" + cycle + "/" + challenge.id;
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
        for (Challenge challenge : this.campaign) {
            if (challenge.id.equals(id)) return challenge;
        }
        return null;
    }

    private void deliverMissionRewards(ServerPlayerEntity player) {
        PlayerState state = this.players.get(player.getUuid());
        if (!this.stateWritable || !player.isAlive() || state == null || player.networkHandler == null
            || !player.networkHandler.isConnectionOpen() || state.pendingMissionRewards.isEmpty()) return;
        var completed = new HashMap<String, Reward>();
        for (var entry : state.pendingMissionRewards.entrySet()) {
            try {
                Reward reward = entry.getValue();
                if (MilestonePayout.deliver(this.server, player, entry.getKey(), reward.cobble_dollars, reward.payoutItems())) {
                    completed.put(entry.getKey(), reward);
                }
            } catch (IOException | RuntimeException exception) {
                CobbleverseChallenges.LOGGER.error("Could not checkpoint mission reward {} for {}.",
                    entry.getKey(), player.getUuid(), exception);
                break;
            }
        }
        if (completed.isEmpty()) return;
        state.pendingMissionRewards.keySet().removeAll(completed.keySet());
        this.dirty = true;
        // Discard receipts only after the completed payouts are removed from the durable queue.
        if (this.saveProgress()) {
            completed.keySet().forEach(key -> MilestonePayout.forgetReceipt(player, key));
            pendingSync.add(player.getUuid());
        } else {
            state.pendingMissionRewards.putAll(completed);
        }
    }

    public void handleClientRequest(ServerPlayerEntity player, String request) {
        if (player == null || request == null || request.length() > 128 || this.server == null || !this.server.isOnThread()) {
            return;
        }
        if (this.server.getPlayerManager().getPlayer(player.getUuid()) != player
            || player.networkHandler == null || !player.networkHandler.isConnectionOpen()) return;
        PlayerState state = this.players.computeIfAbsent(player.getUuid(), ignored -> new PlayerState());
        long now = System.nanoTime();
        if (state.lastRequestNanos != 0L && now - state.lastRequestNanos < 250_000_000L) {
            return;
        }
        state.lastRequestNanos = now;
        if (request.equals("sync")) {
            this.sync(player);
        } else if (request.startsWith("claim:")) {
            String[] parts = request.split(":", -1);
            if (parts.length != 3 || !CHALLENGE_ID.matcher(parts[2]).matches()) return;
            Challenge candidate = this.findActive(parts[2]);
            if (candidate == null) return;
            String cycle = candidate.chapter != null ? "main"
                : candidate.period == ChallengePeriod.DAILY ? this.dailyCycle : this.weeklyCycle;
            if (cycle.equals(parts[1])) this.claim(player, candidate.id);
            else this.sync(player);
        } else if (request.startsWith("milestone:")) {
            String level = request.substring("milestone:".length());
            if (level.matches("[1-9][0-9]{0,2}")) this.claimMilestone(player, Integer.parseInt(level));
        } else if (request.startsWith("daily_chest:")) {
            String cycle = request.substring("daily_chest:".length());
            if (CYCLE_KEY.matcher(cycle).matches()) this.openDailyChest(player, cycle);
        } else if (request.startsWith("voluntary:")) {
            this.handleVoluntaryRequest(player, request.substring("voluntary:".length()));
        } else if (request.startsWith("circuit:")) {
            this.handleCircuitRequest(player, request.substring("circuit:".length()));
        } else if (request.equals("atlas:accept")) {
            this.acceptAtlasCharter(player);
        } else if (request.startsWith("atlas:claim:")) {
            String questId = request.substring("atlas:claim:".length());
            if (ATLAS_ID.matcher(questId).matches()) this.claimAtlas(player, questId);
        } else if (request.startsWith("chronicle:claim:")) {
            String cid = request.substring("chronicle:claim:".length());
            if (CHRONICLE_ID.matcher(cid).matches()) this.claimChronicle(player, cid);
        } else if (request.startsWith("chronicle:title:")) {
            String tid = request.substring("chronicle:title:".length());
            if (TITLE_ID.matcher(tid).matches()) this.selectChronicleTitle(player, tid);
        } else if (request.startsWith("chronicle:action:")) {
            this.handleChronicleAction(player, request.substring("chronicle:action:".length()));
        } else if (request.startsWith("echoes:")) {
            this.handleEchoesRequest(player, request.substring("echoes:".length()));
        }
    }

    private void handleVoluntaryRequest(ServerPlayerEntity player, String cmd) {
        if (player == null || cmd == null || this.server == null || !this.server.isOnThread()) return;
        if (this.reconcile(player)) this.saveProgress();
        PlayerState state = this.players.get(player.getUuid());
        if (state == null) return;
        String[] parts = cmd.split(":", -1);
        if (parts.length == 0) return;
        switch (parts[0]) {
            case "start" -> {
                if (parts.length < 2 || parts.length > 3) return;
                String id = parts[1];
                String type = parts.length == 3 ? parts[2] : "";
                var res = this.voluntary.activate(player.getUuid(), state.voluntary, this.voluntaryConfig,
                    this.weeklyCycle, id, type);
                switch (res) {
                    case OK -> {
                        this.dirty = true;
                        this.saveProgress();
                        player.sendMessage(Text.translatable("message.cobbleverse_challenges.voluntary_started",
                            Text.translatable("screen.cobbleverse_challenges.voluntary_" + id + "_title")), true);
                    }
                    case ALREADY_ACTIVE -> player.sendMessage(Text.translatable("message.cobbleverse_challenges.voluntary_already_active"), false);
                    case ALREADY_CLAIMED_WEEK -> player.sendMessage(Text.translatable("message.cobbleverse_challenges.voluntary_already_claimed"), false);
                    case DISABLED -> player.sendMessage(Text.translatable("message.cobbleverse_challenges.voluntary_disabled"), false);
                    default -> {}
                }
                this.sync(player);
            }
            case "abandon" -> {
                if (parts.length != 1) return;
                var res = this.voluntary.abandon(player.getUuid(), state.voluntary, this.weeklyCycle);
                if (res == VoluntaryChallenges.ActionResult.OK) {
                    this.dirty = true;
                    this.saveProgress();
                    player.sendMessage(Text.translatable("message.cobbleverse_challenges.voluntary_abandoned"), true);
                }
                this.sync(player);
            }
            case "claim" -> {
                if (parts.length != 3 || !CYCLE_KEY.matcher(parts[1]).matches()) return;
                this.claimVoluntaryChallenge(player, parts[1], parts[2]);
            }
            default -> {}
        }
    }

    public boolean claimVoluntaryChallenge(ServerPlayerEntity player, String requestCycle, String challengeId) {
        if (player == null || requestCycle == null || challengeId == null || this.server == null || !this.server.isOnThread()) {
            return false;
        }
        if (this.reconcile(player)) this.saveProgress();
        PlayerState state = this.players.get(player.getUuid());
        if (state == null) return false;
        String payoutKey = VoluntaryChallenges.payoutKey(this.weeklyCycle, challengeId);
        // Snapshot prior state for rollback if atomic save fails before payout.
        String prevActive = state.voluntary.activeId;
        String prevType = state.voluntary.selectedType;
        int prevProgress = state.voluntary.progress;
        boolean prevCompleted = state.voluntary.completed;
        var prevSpecies = new java.util.LinkedHashSet<>(state.voluntary.capturedSpecies);
        var prevEvents = new HashSet<>(state.voluntary.seenEvents);
        var prevClaimed = new HashSet<>(state.voluntary.weeklyClaimed);

        var res = this.voluntary.prepareClaim(state.voluntary, this.voluntaryConfig, this.weeklyCycle,
            requestCycle, challengeId, state.pendingMissionRewards);
        switch (res) {
            case OK -> {
                this.dirty = true;
                if (!this.saveProgress()) {
                    state.voluntary.activeId = prevActive;
                    state.voluntary.selectedType = prevType;
                    state.voluntary.progress = prevProgress;
                    state.voluntary.completed = prevCompleted;
                    state.voluntary.capturedSpecies = prevSpecies;
                    state.voluntary.seenEvents = prevEvents;
                    state.voluntary.weeklyClaimed = prevClaimed;
                    state.pendingMissionRewards.remove(payoutKey);
                    player.sendMessage(Text.translatable("message.cobbleverse_challenges.save_failed"), false);
                    return false;
                }
                this.deliverMissionRewards(player);
                if (!state.pendingMissionRewards.containsKey(payoutKey)) {
                    var rule = this.voluntaryConfig.rule(challengeId);
                    int amount = rule == null ? 2_500 : rule.reward_cobble_dollars;
                    player.sendMessage(Text.translatable("message.cobbleverse_challenges.voluntary_claimed",
                        Text.translatable("screen.cobbleverse_challenges.voluntary_" + challengeId + "_title"),
                        amount), true);
                } else {
                    player.sendMessage(Text.translatable("message.cobbleverse_challenges.mission_reward_pending"), false);
                }
                this.sync(player);
                return true;
            }
            case PENDING_PAYOUT -> {
                this.deliverMissionRewards(player);
                this.sync(player);
                return !state.pendingMissionRewards.containsKey(payoutKey);
            }
            case ALREADY_CLAIMED_WEEK -> {
                player.sendMessage(Text.translatable("message.cobbleverse_challenges.voluntary_already_claimed"), false);
                this.sync(player);
                return false;
            }
            case NOT_COMPLETE -> {
                player.sendMessage(Text.translatable("message.cobbleverse_challenges.not_complete"), false);
                this.sync(player);
                return false;
            }
            default -> {
                this.sync(player);
                return false;
            }
        }
    }

    private void handleCircuitRequest(ServerPlayerEntity player, String cmd) {
        if (player == null || cmd == null || this.server == null || !this.server.isOnThread()) return;
        if (this.reconcile(player) | this.ensureCircuitBoard()) this.saveProgress();
        PlayerState state = this.players.get(player.getUuid());
        if (state == null) return;
        String[] parts = cmd.split(":", -1);
        if (parts.length == 0) return;
        boolean changed = false;
        switch (parts[0]) {
            case "pin" -> {
                if (parts.length != 2) return;
                int lineIdx;
                if ("none".equals(parts[1])) {
                    lineIdx = -1;
                } else if (parts[1].matches("[0-7]")) {
                    lineIdx = Integer.parseInt(parts[1]);
                } else {
                    return;
                }
                changed = this.circuit.setPinnedLine(state.circuit, this.circuitConfig, this.weeklyCycle, lineIdx)
                    == MasterCircuit.ActionResult.OK;
            }
            case "finale" -> {
                if (parts.length == 3 && "start".equals(parts[1])) {
                    var res = this.circuit.startOrSwitchFinale(player.getUuid(), state.circuit, this.circuitBoard,
                        this.circuitConfig, this.weeklyCycle, parts[2]);
                    if (res == MasterCircuit.ActionResult.OK) {
                        changed = true;
                        player.sendMessage(Text.translatable("message.cobbleverse_challenges.circuit_finale_started",
                            Text.translatable("screen.cobbleverse_challenges.circuit_finale_" + parts[2] + "_title")), true);
                    } else if (res == MasterCircuit.ActionResult.FINALE_LOCKED) {
                        player.sendMessage(Text.translatable("message.cobbleverse_challenges.circuit_finale_locked"), false);
                    } else if (res == MasterCircuit.ActionResult.WEEK_ALREADY_WON) {
                        player.sendMessage(Text.translatable("message.cobbleverse_challenges.circuit_week_already_won"), false);
                    }
                } else if (parts.length == 2 && "restart".equals(parts[1])) {
                    var res = this.circuit.restartActiveFinale(player.getUuid(), state.circuit, this.circuitConfig, this.weeklyCycle);
                    if (res == MasterCircuit.ActionResult.OK) {
                        changed = true;
                        player.sendMessage(Text.translatable("message.cobbleverse_challenges.circuit_finale_restarted"), true);
                    }
                }
            }
            case "feature" -> {
                if (parts.length == 2 && parts[1].length() <= 64) {
                    changed = this.circuit.setFeaturedPostcard(state.circuit, parts[1]) == MasterCircuit.ActionResult.OK;
                }
            }
            default -> {}
        }
        if (changed) {
            this.dirty = true;
            this.saveProgress();
        }
        this.sync(player);
    }

    private void handleEchoesRequest(ServerPlayerEntity player, String cmd) {
        if (player == null || cmd == null || this.server == null || !this.server.isOnThread()
                || !this.atlas.isLoaded() || this.atlas.echoes() == null) return;
        if (this.reconcile(player)) this.saveProgress();
        PlayerState state = this.players.get(player.getUuid());
        if (state == null) return;
        state.atlas.normalize();
        var em = this.atlas.echoes();
        var es = state.atlas.echoes;
        long now = System.currentTimeMillis();
        String[] parts = cmd.split(":", -1);
        if (parts.length == 0) return;

        com.cobbleverse.challenges.echoes140.EchoesManager.ActionResult res = null;
        boolean changed = false;
        String payoutTag = "";

        switch (parts[0]) {
            case "exp" -> {
                if (parts.length >= 2 && "pause".equals(parts[1])) {
                    res = em.pauseOrAbandonExpedition(es);
                    changed = res.ok();
                } else if (parts.length == 4 && "start".equals(parts[1])) {
                    res = em.startOrResumeExpedition(es, parts[2], parts[3]);
                    changed = res.ok();
                } else if (parts.length == 3 && "claim".equals(parts[1])) {
                    res = em.claimExpedition(player.getUuid(), es, parts[2], now);
                    changed = res.ok();
                    payoutTag = "exp_" + parts[2];
                }
            }
            case "echo" -> {
                if (parts.length == 3 && "claim".equals(parts[1])) {
                    res = em.claimEcho(es, parts[2], now);
                    changed = res.ok();
                    payoutTag = "echo_" + parts[2];
                }
            }
            case "mys" -> {
                if (parts.length == 3 && "claim".equals(parts[1])) {
                    res = em.claimMystery(es, parts[2], now);
                    changed = res.ok();
                    payoutTag = "mys_" + parts[2];
                }
            }
            case "puz" -> {
                if (parts.length == 3 && "hint".equals(parts[1])) {
                    res = em.requestPuzzleHint(es, parts[2]);
                    changed = res.ok();
                } else if (parts.length == 4 && "solve".equals(parts[1])) {
                    List<String> seq = java.util.Arrays.stream(parts[3].split(",")).filter(s -> !s.isBlank()).toList();
                    res = em.submitPuzzleSolution(es, parts[2], seq, now);
                    changed = res.ok();
                }
            }
            case "rank" -> {
                if (parts.length == 3 && "claim".equals(parts[1]) && parts[2].matches("[1-9][0-9]?")) {
                    int rk = Integer.parseInt(parts[2]);
                    res = em.claimRankReward(es, rk, now);
                    changed = res.ok();
                    payoutTag = "rank_" + rk;
                }
            }
            case "set" -> {
                if (parts.length == 3 && "claim".equals(parts[1])) {
                    res = em.claimRelicSet(es, parts[2]);
                    changed = res.ok();
                    payoutTag = "set_" + parts[2];
                }
            }
            case "comp" -> {
                if (parts.length == 2 && parts[1].matches("[0-5]")) {
                    int slotIdx = Integer.parseInt(parts[1]);
                    var party = CobblemonBridge.readPartySlots(player);
                    if (slotIdx < party.size()) {
                        changed = em.selectCompanion(es, party.get(slotIdx), now);
                    }
                }
            }
            case "fav" -> {
                if (parts.length == 2 && parts[1].length() <= 64) {
                    changed = em.toggleJournalFavorite(es, parts[1]);
                }
            }
            case "cos" -> {
                if (parts.length == 2 && parts[1].matches("cos_[a-z0-9_]{3,40}")) {
                    changed = em.equipCustomization(es, parts[1]);
                }
            }
            case "track" -> {
                if (parts.length == 2 && parts[1].length() <= 64) {
                    es.trackedId = parts[1].equals(es.trackedId) ? "" : parts[1];
                    changed = true;
                }
            }
            case "intro" -> {
                if (parts.length == 2 && "dismiss".equals(parts[1])) {
                    es.introDismissed = true;
                    changed = true;
                }
            }
            case "coop" -> {
                if (!this.atlas.echoesConfig().enableCoopExpeditions) return;
                if (parts.length == 3 && "create".equals(parts[1])) {
                    String code = em.createCoopSession(player.getUuid(), parts[2]);
                    if (!code.isEmpty()) {
                        em.startOrResumeExpedition(es, parts[2], "field");
                        changed = true;
                    }
                } else if (parts.length == 3 && "join".equals(parts[1])) {
                    String expId = em.joinCoopSession(player.getUuid(), parts[2]);
                    if (!expId.isEmpty()) {
                        em.startOrResumeExpedition(es, expId, "field");
                        changed = true;
                    }
                } else if (parts.length == 2 && "leave".equals(parts[1])) {
                    em.leaveCoopSession(player.getUuid());
                    changed = true;
                }
            }
            default -> {}
        }

        if (!changed) {
            this.sync(player);
            return;
        }

        // Transactional server-verified payout for Echoes currency & item rewards
        if (res != null && !payoutTag.isEmpty() && (res.cobbleDollars() > 0 || !res.items().isEmpty())) {
            List<TrainerProgress.MilestoneItem> items = new ArrayList<>();
            for (var it : res.items()) {
                Identifier id = Identifier.tryParse(it.id());
                if (id != null && Registries.ITEM.containsId(id)) {
                    items.add(new TrainerProgress.MilestoneItem(it.id(), it.count()));
                }
            }
            String worldKey = this.server.getSaveProperties() == null ? "world" : this.server.getSaveProperties().getLevelName();
            String payoutKey = AtlasManager.payoutKey(worldKey, "echoes_" + payoutTag);
            state.atlas.pendingRewards.put(payoutKey, new AtlasManager.PendingPayout(res.cobbleDollars(), items));
        }

        this.dirty = true;
        this.saveProgress();
        this.deliverAtlasRewards(player);
        this.sync(player);
    }

    private void claimMilestone(ServerPlayerEntity player, int level) {
        this.reconcile(player);
        TrainerProgress trainer = this.players.get(player.getUuid()).trainer;
        if (trainer.pendingMilestones == null) trainer.pendingMilestones = new HashMap<>();
        TrainerProgress.Milestone milestone = trainer.reserveMilestone(this.progressionConfig, level);
        if (milestone != null) {
            trainer.pendingMilestones.put(level, milestone);
            this.dirty = true;
            if (!this.saveProgress()) {
                trainer.pendingMilestones.remove(level);
                trainer.claimedMilestones.remove(level);
                player.sendMessage(Text.translatable("message.cobbleverse_challenges.save_failed"), false);
                return;
            }
        }
        this.deliverMilestones(player);
        if (trainer.pendingMilestones.containsKey(level)) {
            player.sendMessage(Text.translatable("message.cobbleverse_challenges.milestone_pending"), false);
        }
        this.sync(player);
    }

    private void deliverMilestones(ServerPlayerEntity player) {
        PlayerState state = this.players.get(player.getUuid());
        if (!this.stateWritable || !player.isAlive() || state == null || state.trainer == null
            || player.networkHandler == null || !player.networkHandler.isConnectionOpen()) return;
        var pending = state.trainer.pendingMilestones;
        if (pending == null || pending.isEmpty()) return;
        boolean changed = false;
        var iterator = pending.entrySet().iterator();
        while (iterator.hasNext()) {
            var reward = iterator.next();
            try {
                if (MilestonePayout.deliver(this.server, player, reward.getValue())) {
                    iterator.remove();
                    changed = true;
                    this.dirty = true;
                }
            } catch (IOException | RuntimeException exception) {
                CobbleverseChallenges.LOGGER.error("Could not checkpoint milestone {} for {}.",
                    reward.getKey(), player.getUuid(), exception);
                break;
            }
        }
        if (changed) this.pendingSync.add(player.getUuid());
    }

    public void sync(ServerPlayerEntity player) {
        this.pendingSync.remove(player.getUuid());
        ChallengeNetworking.send(player, "sync:" + this.snapshot(player));
    }

    public String snapshot(ServerPlayerEntity player) {
        if (this.reconcile(player)) {
            this.dirty = true;
            this.saveProgress();
        }
        PlayerState state = this.players.get(player.getUuid());
        JsonObject root = new JsonObject();
        root.addProperty("dailyCycle", this.dailyCycle);
        root.addProperty("weeklyCycle", this.weeklyCycle);
        root.add("trainer", GSON.toJsonTree(state.trainer.view(this.progressionConfig, this.dailyCycle)));
        root.addProperty("dailyReset", nextDailyReset(ZonedDateTime.now(ZoneOffset.UTC)).toEpochMilli());
        root.addProperty("weeklyReset", (Number)this.nextWeeklyReset().toEpochMilli());
        root.add("daily", (JsonElement)this.view(this.activeDaily, state.dailyProgress, state.dailyClaimed, this.dailyDifficultyRotation, state.pendingMissionRewards));
        root.add("weekly", (JsonElement)this.view(this.activeWeekly, state.weeklyProgress, state.weeklyClaimed, this.weeklyDifficultyRotation, state.pendingMissionRewards));
        JsonArray main = this.view(this.campaign, state.campaign.counts, state.campaign.claimed, false, state.pendingMissionRewards);
        for (int i = 0; i < main.size(); i++) {
            Challenge quest = this.campaign.get(i);
            JsonObject item = main.get(i).getAsJsonObject();
            item.addProperty("chapter", quest.chapter.id());
            item.addProperty("chapterTitle", quest.chapter.title());
            item.addProperty("optional", quest.chapter.optional());
            item.addProperty("locked", !state.campaign.unlocked(quest));
            item.add("requires", GSON.toJsonTree(quest.requires));
        }
        root.add("main", main);
        root.add("history", GSON.toJsonTree(state.history));
        var partySlots = CobblemonBridge.readPartySlots(player);
        root.add("atlas", this.atlas.compactView(player.getUuid(), state.atlas, partySlots));
        long completedMissions = state.trainer == null ? 0L : state.trainer.missions;
        int bestStreak = state.trainer == null ? 0 : state.trainer.bestStreak;
        root.add("journal", GSON.toJsonTree(state.journal.view(completedMissions, bestStreak)));
        root.add("dailyChest", GSON.toJsonTree(DailyChest.view(
            state.dailyChest, this.dailyCycle, this.activeDaily, state.dailyClaimed, state.pendingMissionRewards, this.dailyChestConfig)));
        root.add("voluntary", GSON.toJsonTree(VoluntaryChallenges.view(
            state.voluntary, this.voluntaryConfig, this.weeklyCycle, state.pendingMissionRewards)));
        root.add("dailyPokemon", GSON.toJsonTree(PokemonOfTheDay.view(
            state.dailyPokemon, this.dailyPokemonSelection, this.dailyPokemonConfig, this.dailyCycle, state.pendingMissionRewards)));
        int partyMaxLevel = partySlots.stream().mapToInt(com.cobbleverse.challenges.echoes140.EchoesManager.PartySlotView::level).max().orElse(1);
        root.add("circuit", GSON.toJsonTree(MasterCircuit.view(
            state.circuit, this.circuitBoard, this.circuitConfig, partyMaxLevel)));
        return root.toString();
    }

    private JsonArray view(List<Challenge> challenges, Map<String, Integer> progress, Set<String> claimed,
                           boolean difficultyRotation, Map<String, Reward> pending) {
        JsonArray result = new JsonArray();
        boolean slotted = challenges.stream().anyMatch(challenge -> challenge.rotation_slot != null && challenge.rotation_slot > 0);
        for (Challenge challenge : challenges) {
            JsonObject item = new JsonObject();
            item.addProperty("id", challenge.id);
            item.addProperty("title", challenge.title == null ? challenge.id : challenge.title);
            item.addProperty("description", challenge.description == null ? "" : challenge.description);
            if (challenge.story != null) item.addProperty("story", challenge.story);
            if (challenge.ending != null) item.addProperty("ending", challenge.ending);
            item.addProperty("difficulty", challenge.difficulty == null ? "" : challenge.difficulty);
            item.addProperty("action", challenge.action == null ? "" : challenge.action);
            item.addProperty("amount", (Number)Math.max(0, challenge.amount));
            item.addProperty("progress", (Number)Math.min(Math.max(0, challenge.amount), progress.getOrDefault(challenge.id, 0)));
            if (challenge.objectives != null) {
                JsonArray stages = new JsonArray();
                for (Challenge objective : challenge.objectives) {
                    JsonObject stage = new JsonObject();
                    stage.addProperty("amount", objective.amount);
                    stage.addProperty("progress", progress.getOrDefault(objective.id, 0));
                    stages.add(stage);
                }
                item.add("stages", stages);
            }
            item.addProperty("optional", !requiredForBonus(challenge, slotted, difficultyRotation));
            item.addProperty("trainerXp", this.progressionConfig.enabled ? this.progressionConfig.missionXp(challenge.difficulty) : 0);
            boolean collected = claimed.contains(challenge.id);
            item.addProperty("claimed", collected);
            if (collected && !pending.isEmpty() && pending.containsKey(payoutKey(challenge))) {
                item.addProperty("pending", true);
            }
            item.addProperty("cobbleDollars", (Number)(challenge.rewards == null ? 0 : Math.max(0, challenge.rewards.cobble_dollars)));
            item.addProperty("rareCandy", (Number)(challenge.rewards == null ? 0 : Math.max(0, challenge.rewards.rare_candy)));
            item.add("items", (JsonElement)(challenge.rewards == null || challenge.rewards.items == null ? new JsonObject() : GSON.toJsonTree(challenge.rewards.items).getAsJsonObject()));
            result.add((JsonElement)item);
        }
        return result;
    }

    static Instant nextDailyReset(ZonedDateTime now) {
        ZonedDateTime reset;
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
        int activeAtlas = this.atlas.isLoaded() ? (int) this.atlas.catalog().quests().stream()
            .filter(q -> this.atlas.index().enabled(q.id())).count() : 0;
        int totalAtlas = this.atlas.isLoaded() ? this.atlas.catalog().quests().size() : 0;
        return "UTC: " + String.valueOf(ZonedDateTime.now(ZoneOffset.UTC)) + " | ciclo diario: " + this.dailyCycle
            + " | ciclo semanal: " + this.weeklyCycle + " | diarias: " + this.activeDaily.size()
            + " | semanales: " + this.activeWeekly.size() + " | principales: " + this.campaign.size()
            + " | códice: " + activeAtlas + "/" + totalAtlas + " | jugadores guardados: " + this.players.size();
    }

    private void loadState() {
        Path path = this.statePath();
        if (path == null || !Files.exists(path)) {
            return;
        }
        loadStateFrom(path);
    }

    boolean loadStateFrom(Path path) {
        if (path == null || !Files.exists(path)) {
            return false;
        }
        try {
            SavedState saved = AtomicStateFile.read(path, GSON, SavedState.class);
            if (saved == null) throw new IOException("Challenge state is empty");
            this.needsStateBackup = saved.schemaVersion < STATE_SCHEMA_VERSION;
            this.dailyCycle = saved.dailyCycle == null ? "" : saved.dailyCycle;
            this.weeklyCycle = saved.weeklyCycle == null ? "" : saved.weeklyCycle;
            this.savedDailyIds = saved.activeDailyIds;
            this.savedWeeklyIds = saved.activeWeeklyIds;
            this.dailyDifficultyRotation = saved.dailyDifficultyRotation;
            this.weeklyDifficultyRotation = saved.weeklyDifficultyRotation;
            this.dailyPokemonSelection = saved.dailyPokemon;
            this.circuitBoard = saved.circuitBoard;
            if (saved.activeDailyDefinitions != null && !saved.activeDailyDefinitions.isEmpty()) {
                this.validateCatalog(saved.activeDailyDefinitions, false);
                this.savedDailyDefinitions = saved.activeDailyDefinitions;
            }
            if (saved.activeWeeklyDefinitions != null && !saved.activeWeeklyDefinitions.isEmpty()) {
                this.validateCatalog(saved.activeWeeklyDefinitions, false);
                this.savedWeeklyDefinitions = saved.activeWeeklyDefinitions;
            }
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
            return true;
        }
        catch (Exception exception) {
            this.stateWritable = false;
            CobbleverseChallenges.LOGGER.error("Could not read challenge state from {}; refusing to overwrite it.", path, exception);
            return false;
        }
    }

    static Path stateBackupPath(Path statePath) {
        return statePath.resolveSibling("state.pre-v" + STATE_SCHEMA_VERSION + ".json");
    }

    void writeStateToForTest(Path path) throws IOException {
        List<String> dailyIds = this.catalog.isEmpty() ? this.savedDailyIds : challengeIds(this.activeDaily);
        List<String> weeklyIds = this.catalog.isEmpty() ? this.savedWeeklyIds : challengeIds(this.activeWeekly);
        this.writeProgress(path, dailyIds, weeklyIds,
            this.catalog.isEmpty() ? this.savedDailyDefinitions : this.activeDaily,
            this.catalog.isEmpty() ? this.savedWeeklyDefinitions : this.activeWeekly);
    }

    TrainerJournal.View journalViewForTest(UUID playerId, Instant now) {
        PlayerState state = this.players.computeIfAbsent(playerId, ignored -> new PlayerState());
        if (state.trainer == null) state.trainer = new TrainerProgress();
        if (state.journal == null) state.journal = new TrainerJournal();
        state.journal.normalize(now);
        return state.journal.view(state.trainer.missions, state.trainer.bestStreak);
    }

    boolean recordJournalCaptureForTest(UUID playerId, String species, int level, boolean shiny,
                                        boolean legendary, Instant now, String uniqueKey) {
        PlayerState state = this.players.computeIfAbsent(playerId, ignored -> new PlayerState());
        if (state.trainer == null) state.trainer = new TrainerProgress();
        if (state.journal == null) state.journal = new TrainerJournal();
        return state.journal.recordCapture(uniqueKey, species, level, shiny, legendary, now);
    }

    TrainerProgress trainerForTest(UUID playerId) {
        PlayerState state = this.players.get(playerId);
        return state == null ? null : state.trainer;
    }

    boolean hasPlayerForTest(UUID playerId) {
        return this.players.containsKey(playerId);
    }

    int historyCountForTest(UUID playerId) {
        PlayerState state = this.players.get(playerId);
        return state == null || state.history == null ? 0 : state.history.size();
    }

    void configureDailyBoardForTest(String cycle, List<Challenge> dailies, DailyChest.Config chestConfig) {
        this.dailyCycle = cycle;
        this.activeDaily.clear();
        this.activeDaily.addAll(dailies);
        this.dailyChestConfig = chestConfig == null ? DailyChest.Config.defaults() : chestConfig;
    }

    void setDailyClaimedForTest(UUID playerId, String cycle, Set<String> claimedIds) {
        PlayerState state = this.players.computeIfAbsent(playerId, ignored -> new PlayerState());
        state.dailyCycle = cycle;
        state.dailyClaimed = new HashSet<>(claimedIds);
        if (state.dailyChest == null) state.dailyChest = new DailyChest.State();
    }

    void rolloverDailyCycleForTest(UUID playerId, String nextCycle) {
        this.dailyCycle = nextCycle;
        PlayerState state = this.players.computeIfAbsent(playerId, ignored -> new PlayerState());
        if (!nextCycle.equals(state.dailyCycle)) {
            state.dailyCycle = nextCycle;
            state.dailyProgress.clear();
            state.dailyClaimed.clear();
            state.dailyVisited.clear();
            if (state.dailyCredited != null) state.dailyCredited.clear();
        }
    }

    DailyChest.OpenOutcome openDailyChestForTest(UUID playerId, String requestCycle, java.util.random.RandomGenerator rng) {
        PlayerState state = this.players.computeIfAbsent(playerId, ignored -> new PlayerState());
        if (state.dailyChest == null) state.dailyChest = new DailyChest.State();
        if (state.pendingMissionRewards == null) state.pendingMissionRewards = new HashMap<>();
        return DailyChest.prepareOpen(state.dailyChest, this.dailyCycle, requestCycle,
            this.activeDaily, state.dailyClaimed, state.pendingMissionRewards, this.dailyChestConfig, rng);
    }

    boolean completePendingChestDeliveryForTest(UUID playerId, String cycle) {
        PlayerState state = this.players.get(playerId);
        if (state == null || state.pendingMissionRewards == null) return false;
        return state.pendingMissionRewards.remove(DailyChest.payoutKey(cycle)) != null;
    }

    Reward pendingChestRewardForTest(UUID playerId, String cycle) {
        PlayerState state = this.players.get(playerId);
        if (state == null || state.pendingMissionRewards == null) return null;
        return state.pendingMissionRewards.get(DailyChest.payoutKey(cycle));
    }

    DailyChest.View dailyChestViewForTest(UUID playerId) {
        PlayerState state = this.players.computeIfAbsent(playerId, ignored -> new PlayerState());
        return DailyChest.view(state.dailyChest, this.dailyCycle, this.activeDaily, state.dailyClaimed, state.pendingMissionRewards, this.dailyChestConfig);
    }

    private boolean saveProgress() {
        Path path = this.statePath();
        if (path == null || !this.stateWritable) {
            return false;
        }
        try {
            List<String> dailyIds = this.catalog.isEmpty() ? this.savedDailyIds : challengeIds(this.activeDaily);
            List<String> weeklyIds = this.catalog.isEmpty() ? this.savedWeeklyIds : challengeIds(this.activeWeekly);
            this.writeProgress(path, dailyIds, weeklyIds,
                this.catalog.isEmpty() ? this.savedDailyDefinitions : this.activeDaily,
                this.catalog.isEmpty() ? this.savedWeeklyDefinitions : this.activeWeekly);
            this.dirty = false;
            this.nextSaveAttemptNanos = 0L;
            return true;
        }
        catch (Exception exception) {
            CobbleverseChallenges.LOGGER.error("Could not save challenge state to {}.", path, exception);
            return false;
        }
    }

    private void writeProgress(Path path, List<Challenge> daily, List<Challenge> weekly) throws IOException {
        this.writeProgress(path, challengeIds(daily), challengeIds(weekly), daily, weekly);
    }

    private void writeProgress(Path path, List<String> dailyIds, List<String> weeklyIds,
                               List<Challenge> daily, List<Challenge> weekly) throws IOException {
        if (this.needsStateBackup && Files.exists(path)) {
            Path backup = stateBackupPath(path);
            if (!Files.exists(backup)) {
                AtomicStateFile.copyAtomic(path, backup);
                CobbleverseChallenges.LOGGER.info("Backed up legacy challenge state to {}.", backup);
            }
            this.needsStateBackup = false;
        }
        SavedState state = new SavedState();
        state.schemaVersion = STATE_SCHEMA_VERSION;
        state.dailyCycle = this.dailyCycle;
        state.weeklyCycle = this.weeklyCycle;
        state.activeDailyIds = dailyIds;
        state.activeWeeklyIds = weeklyIds;
        state.dailyDifficultyRotation = this.dailyDifficultyRotation;
        state.weeklyDifficultyRotation = this.weeklyDifficultyRotation;
        state.activeDailyDefinitions = daily;
        state.activeWeeklyDefinitions = weekly;
        state.dailyPokemon = this.dailyPokemonSelection;
        state.circuitBoard = this.circuitBoard;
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
        String story;
        String ending;
        List<String> requires;
        transient Campaign.Chapter chapter;
        String difficulty;
        ChallengePeriod period;
        String action;
        int amount;
        int weight;
        Integer rotation_slot;
        Reward rewards;
        JsonObject filters;
        List<Challenge> objectives;
        String distinct;
        transient String filterValue;
        transient Map<String, String> validatedFilters = Map.of();

        List<Challenge> stages() {
            return objectives == null ? List.of(this) : objectives;
        }

        boolean matchesTarget(Map<String, Set<String>> targets) {
            for (var filter : validatedFilters.entrySet()) {
                if (!targets.getOrDefault(filter.getKey(), Set.of()).contains(filter.getValue())) return false;
            }
            return true;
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
        Set<String> dailyCredited;
        Set<String> weeklyCredited;
        TrainerProgress trainer;
        TrainerJournal journal;
        DailyChest.State dailyChest;
        VoluntaryChallenges.State voluntary;
        PokemonOfTheDay.State dailyPokemon;
        MasterCircuit.PlayerState circuit;
        Campaign.Progress campaign = new Campaign.Progress();
        AtlasManager.AtlasState atlas = new AtlasManager.AtlasState();
        Set<UUID> faintedInBattle = new HashSet<>();
        Map<String, Reward> pendingMissionRewards = new HashMap<>();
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
        String objective;
        String difficulty;
        String action;
        int amount;
        int progress;
        boolean claimed;

        private HistoryEntry() {
        }
    }

    static final class Reward {
        int cobble_dollars;
        int rare_candy;
        Map<String, Integer> items = new HashMap<String, Integer>();

        Reward() {
        }

        List<TrainerProgress.MilestoneItem> payoutItems() {
            var contents = new java.util.TreeMap<>(items);
            if (rare_candy > 0) contents.merge("cobblemon:rare_candy", rare_candy, Integer::sum);
            return contents.entrySet().stream().filter(entry -> entry.getValue() > 0)
                .map(entry -> new TrainerProgress.MilestoneItem(entry.getKey(), entry.getValue())).toList();
        }
    }

    private static final class SavedState {
        int schemaVersion;
        String dailyCycle;
        String weeklyCycle;
        List<String> activeDailyIds;
        List<String> activeWeeklyIds;
        boolean dailyDifficultyRotation;
        boolean weeklyDifficultyRotation;
        List<Challenge> activeDailyDefinitions;
        List<Challenge> activeWeeklyDefinitions;
        PokemonOfTheDay.DailySelection dailyPokemon;
        MasterCircuit.WorldBoard circuitBoard;
        String updatedAt;
        Map<String, PlayerState> players;

        private SavedState() {
        }
    }
}
