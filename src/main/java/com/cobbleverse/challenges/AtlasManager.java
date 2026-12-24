package com.cobbleverse.challenges;

import com.cobblemon.mod.common.api.pokemon.PokemonSpecies;
import com.cobblemon.mod.common.pokemon.Species;
import com.cobbleverse.challenges.AtlasCatalog.Row;
import com.cobbleverse.challenges.AtlasRules.Evidence;
import com.cobbleverse.challenges.AtlasRules.Node;
import com.cobbleverse.challenges.AtlasRules.Progress;
import com.cobbleverse.challenges.AtlasRules.Task;
import com.cobbleverse.challenges.TrainerProgress.MilestoneItem;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.SecureRandom;
import java.util.*;
import java.util.random.RandomGenerator;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.advancement.AdvancementEntry;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.registry.Registries;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.Identifier;
import net.minecraft.util.WorldSavePath;
import net.minecraft.world.gen.structure.Structure;

/**
 * Server-authoritative adapter for the 294 Legendary Codex quests and 67 progression gates.
 * Evaluates live server capabilities (items, advancements, structures, species, forms),
 * applies documented discrepancy overrides (e.g. Moltres Tower), tracks per-player progress,
 * persists rolled loot before delivery, and serializes a compact bitset-encoded client view.
 */
public final class AtlasManager {
    static final int PROTOCOL_VERSION = 1;
    static final String RESOURCE_PATH = "/data/cobbleverse_challenges/atlas/atlas.json";
    static final String MOLTRES_TOWER_ID = "cv52_2d3bf583b8b93eda";
    static final String MOLTRES_STRUCTURE = "cobbleverse:legendary/moltres";
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final long MAX_CONFIG_BYTES = 2L * 1024 * 1024;

    private final RandomGenerator rng;
    private AtlasCatalog catalog;
    private AtlasRules.Index index;
    private Config config = new Config();
    private Map<String, String> activeOverrides = Map.of();
    private Map<String, String> disabledReasons = Map.of();
    private boolean ftbQuestsLoaded;

    AtlasManager() {
        this(new SecureRandom());
    }

    AtlasManager(RandomGenerator rng) {
        this.rng = rng;
    }

    boolean isLoaded() {
        return catalog != null && index != null;
    }

    AtlasCatalog catalog() {
        return catalog;
    }

    AtlasRules.Index index() {
        return index;
    }

    Config config() {
        return config;
    }

    Map<String, String> disabledReasons() {
        return disabledReasons;
    }

    Map<String, String> activeOverrides() {
        return activeOverrides;
    }

    /** Load catalog and resolve capabilities against the running server's registries. */
    boolean reload(MinecraftServer server) {
        try {
            AtlasCatalog loaded = loadBundledCatalog();
            Config nextConfig = loadConfig(server);
            boolean ftbPresent = isFtbQuestsLoaded();
            CapabilityCheck check = evaluateCapabilities(loaded, nextConfig, server, ftbPresent);
            this.catalog = loaded;
            this.config = nextConfig;
            this.activeOverrides = check.appliedOverrides;
            this.index = check.index;
            this.disabledReasons = check.reasons;
            this.ftbQuestsLoaded = ftbPresent;
            logSummary(loaded, check);
            return true;
        } catch (Exception exception) {
            CobbleverseChallenges.LOGGER.error("Could not load Legendary Codex catalog; keeping previous state.", exception);
            return false;
        }
    }

    /** Package-private loader for unit tests without a running MinecraftServer. */
    void loadForTest(AtlasCatalog loaded, Config testConfig, CapabilityResolver resolver, boolean ftbPresent) {
        CapabilityCheck check = evaluateCapabilities(loaded, testConfig, resolver, ftbPresent);
        this.catalog = loaded;
        this.config = testConfig;
        this.activeOverrides = check.appliedOverrides;
        this.index = check.index;
        this.disabledReasons = check.reasons;
        this.ftbQuestsLoaded = ftbPresent;
    }

    static AtlasCatalog loadBundledCatalog() throws IOException {
        try (InputStream input = AtlasManager.class.getResourceAsStream(RESOURCE_PATH)) {
            return AtlasCatalog.load(input);
        }
    }

    private Config loadConfig(MinecraftServer server) {
        if (server == null) return new Config();
        Path path = server.getSavePath(WorldSavePath.ROOT).resolve("config/cobbleverse_challenges/legends.json");
        try {
            if (!Files.exists(path)) {
                Config defaults = new Config();
                AtomicStateFile.write(path, GSON, defaults, MAX_CONFIG_BYTES);
                return defaults;
            }
            Config parsed = AtomicStateFile.read(path, GSON, Config.class);
            if (parsed == null) return new Config();
            parsed.normalize();
            return parsed;
        } catch (Exception exception) {
            CobbleverseChallenges.LOGGER.warn("Could not read {}; using defaults.", path, exception);
            return new Config();
        }
    }

    private static boolean isFtbQuestsLoaded() {
        try {
            return FabricLoader.getInstance().isModLoaded("ftbquests");
        } catch (RuntimeException ignored) {
            return false;
        }
    }

    interface CapabilityResolver {
        boolean hasItem(Identifier id);
        boolean hasAdvancement(Identifier id);
        boolean hasStructure(Identifier id);
        boolean hasSpecies(Identifier id, String requiredForm);
    }

    private static CapabilityCheck evaluateCapabilities(AtlasCatalog catalog, Config cfg, MinecraftServer server, boolean ftbPresent) {
        var structureRegistry = server.getRegistryManager().get(RegistryKeys.STRUCTURE);
        var advancementLoader = server.getAdvancementLoader();
        CapabilityResolver resolver = new CapabilityResolver() {
            @Override
            public boolean hasItem(Identifier id) {
                return Registries.ITEM.containsId(id);
            }

            @Override
            public boolean hasAdvancement(Identifier id) {
                return advancementLoader.get(id) != null;
            }

            @Override
            public boolean hasStructure(Identifier id) {
                return structureRegistry.containsId(id);
            }

            @Override
            public boolean hasSpecies(Identifier id, String requiredForm) {
                Species species = PokemonSpecies.getByIdentifier(id);
                if (species == null) return false;
                if (requiredForm == null || requiredForm.isBlank()) return true;
                String wanted = requiredForm.toLowerCase(Locale.ROOT);
                return species.getForms().stream().anyMatch(form ->
                    form.getName().toLowerCase(Locale.ROOT).contains(wanted)
                        || form.getAspects().stream().anyMatch(a -> a.toLowerCase(Locale.ROOT).contains(wanted)));
            }
        };
        return evaluateCapabilities(catalog, cfg, resolver, ftbPresent);
    }

    private static CapabilityCheck evaluateCapabilities(AtlasCatalog catalog, Config cfg, CapabilityResolver resolver, boolean ftbPresent) {
        Map<String, String> overrides = new LinkedHashMap<>();
        if (cfg.structureOverrides != null) {
            for (var entry : cfg.structureOverrides.entrySet()) {
                if (entry.getKey() != null && entry.getValue() != null && !entry.getValue().isBlank()) {
                    overrides.put(entry.getKey(), entry.getValue());
                }
            }
        }
        // Always enforce documented fix for moltres_uses_zapdos so Zapdos Tower never credits Moltres Tower.
        overrides.putIfAbsent(MOLTRES_TOWER_ID, MOLTRES_STRUCTURE);

        Set<String> approved = new HashSet<>();
        Map<String, String> directReasons = new LinkedHashMap<>();

        for (Row row : catalog.orderedRows()) {
            Node effective = row.nodeWithOverrides(overrides);
            String missing = checkNodeTasks(effective, resolver);
            if (missing == null) {
                approved.add(row.id());
            } else {
                directReasons.put(row.id(), missing);
            }
        }

        AtlasRules.Index idx = catalog.index(approved, overrides);
        Map<String, String> allReasons = new LinkedHashMap<>();
        for (Row row : catalog.orderedRows()) {
            if (!idx.enabled(row.id())) {
                allReasons.put(row.id(), directReasons.getOrDefault(row.id(), "blocked_prerequisite"));
            }
        }

        // Audit reward items & loot tables once at load time (warn, never generate unknown items).
        Set<String> missingRewardItems = new TreeSet<>();
        for (Row q : catalog.quests()) {
            if (q.reward() == null) continue;
            for (var stack : q.reward().items()) {
                Identifier id = Identifier.tryParse(stack.item());
                if (id == null || !resolver.hasItem(id)) missingRewardItems.add(stack.item());
            }
        }
        for (var table : catalog.tables().values()) {
            for (var entry : table.rewards()) {
                Identifier id = Identifier.tryParse(entry.item().id());
                if (id == null || !resolver.hasItem(id)) missingRewardItems.add(entry.item().id());
            }
        }
        if (!missingRewardItems.isEmpty()) {
            CobbleverseChallenges.LOGGER.info("Legendary Codex: {} optional reward item IDs not registered on this server (skipped safely on claim): {}",
                missingRewardItems.size(), missingRewardItems);
        }
        if (ftbPresent && cfg.avoidDuplicateFtbPayouts) {
            CobbleverseChallenges.LOGGER.info("Legendary Codex: FTB Quests detected; duplicate payouts can be suppressed via legends.json.");
        }

        return new CapabilityCheck(idx, Collections.unmodifiableMap(overrides), Collections.unmodifiableMap(allReasons));
    }

    private static String checkNodeTasks(Node node, CapabilityResolver resolver) {
        for (Task task : node.tasks()) {
            if (task.optional()) continue;
            String kind = task.kind();
            String target = task.target();
            if (kind.equals("start")) continue;
            Identifier id = Identifier.tryParse(target);
            if (id == null) return "missing_" + kind + ":" + target;
            boolean ok = switch (kind) {
                case "item" -> resolver.hasItem(id);
                case "advancement" -> resolver.hasAdvancement(id);
                case "structure" -> resolver.hasStructure(id);
                case "catch", "revive_fossil", "evolve_into" -> resolver.hasSpecies(id, task.form());
                default -> false;
            };
            if (!ok) {
                String code = switch (kind) {
                    case "item" -> "missing_item";
                    case "advancement" -> "missing_advancement";
                    case "structure" -> "missing_structure";
                    default -> "missing_species";
                };
                return code + ":" + target;
            }
        }
        return null;
    }

    private static void logSummary(AtlasCatalog loaded, CapabilityCheck check) {
        int activeQuests = 0;
        StringBuilder perChapter = new StringBuilder();
        for (var chapter : loaded.chapters()) {
            int total = 0;
            int active = 0;
            for (Row q : loaded.quests()) {
                if (q.chapter().equals(chapter.id())) {
                    total++;
                    if (check.index.enabled(q.id())) {
                        active++;
                        activeQuests++;
                    }
                }
            }
            if (!perChapter.isEmpty()) perChapter.append(", ");
            perChapter.append(chapter.id()).append('=').append(active).append('/').append(total);
        }
        CobbleverseChallenges.LOGGER.info("Legendary Codex loaded: {}/{} quests active ({} total nodes). Chapters: [{}]",
            activeQuests, loaded.quests().size(), loaded.orderedRows().size(), perChapter);
    }

    // -------------------------------------------------------------------------
    // Server-side evidence evaluation
    // -------------------------------------------------------------------------

    boolean acceptCharter(ServerPlayerEntity player, AtlasState state) {
        if (!isLoaded()) return false;
        boolean changed = applyEvidence(state, new Evidence("start", "atlas:accept", 1, false, "", Set.of()));
        if (player != null) {
            changed |= checkDurable(player, state, false);
        }
        return changed;
    }

    boolean onCatch(ServerPlayerEntity player, AtlasState state, String species, boolean shiny, String form, Set<String> types) {
        if (!isLoaded() || species == null) return false;
        boolean changed = applyEvidence(state, new Evidence("catch", species, 1, shiny, normalizeForm(form), types));
        if (changed && player != null) {
            changed |= checkDurable(player, state, false);
        }
        return changed;
    }

    boolean onReviveFossil(ServerPlayerEntity player, AtlasState state, String species, boolean shiny, String form, Set<String> types) {
        if (!isLoaded() || species == null) return false;
        boolean changed = applyEvidence(state, new Evidence("revive_fossil", species, 1, shiny, normalizeForm(form), types));
        if (changed && player != null) {
            changed |= checkDurable(player, state, false);
        }
        return changed;
    }

    boolean onEvolve(ServerPlayerEntity player, AtlasState state, String species, boolean shiny, String form, Set<String> types) {
        if (!isLoaded() || species == null) return false;
        String normalizedForm = normalizeForm(form);
        boolean changed = applyEvidence(state, new Evidence("evolve_into", species, 1, shiny, normalizedForm, types));
        if (config.allowMelmetalEvolution && "cobblemon:melmetal".equals(species)) {
            changed |= applyEvidence(state, new Evidence("catch", species, 1, shiny, normalizedForm, types));
        }
        if (changed && player != null) {
            changed |= checkDurable(player, state, false);
        }
        return changed;
    }

    boolean onHatch(ServerPlayerEntity player, AtlasState state, String species, boolean shiny, String form, Set<String> types) {
        if (!isLoaded() || !config.allowManaphyPhioneHatch || species == null) return false;
        if (!"cobblemon:manaphy".equals(species) && !"cobblemon:phione".equals(species)) return false;
        boolean changed = applyEvidence(state, new Evidence("catch", species, 1, shiny, normalizeForm(form), types));
        if (changed && player != null) {
            changed |= checkDurable(player, state, false);
        }
        return changed;
    }

    /**
     * Checks durable server evidence (inventory counts, advancements, and optionally current structure)
     * for currently unlocked, enabled, incomplete nodes. Never consumes items and never uses biomes
     * as a substitute for structures. Loops when newly completed nodes unlock downstream nodes.
     */
    boolean checkDurable(ServerPlayerEntity player, AtlasState state, boolean checkStructures) {
        if (!isLoaded() || player == null || state == null) return false;
        MinecraftServer server = player.getServer();
        if (server == null) return false;
        boolean totalChanged = false;
        Map<String, Integer> inventoryCounts = null;
        ServerWorld world = player.getServerWorld();
        var structureRegistry = checkStructures ? server.getRegistryManager().get(RegistryKeys.STRUCTURE) : null;

        int safety = 0;
        boolean passChanged;
        do {
            passChanged = false;
            for (Node node : index.nodes()) {
                if (!index.enabled(node.id()) || state.completed.contains(node.id()) || !node.unlocked(state.completed)) {
                    continue;
                }
                for (Task task : node.tasks()) {
                    if (state.doneTasks.contains(task.sourceTask())) continue;
                    switch (task.kind()) {
                        case "item" -> {
                            if (inventoryCounts == null) inventoryCounts = countInventoryItems(player.getInventory());
                            int total = inventoryCounts.getOrDefault(task.target(), 0);
                            if (total >= task.amount()) {
                                passChanged |= applyEvidence(state, new Evidence("item", task.target(), total, false, "", Set.of()));
                            }
                        }
                        case "advancement" -> {
                            Identifier advId = Identifier.tryParse(task.target());
                            if (advId != null) {
                                AdvancementEntry entry = server.getAdvancementLoader().get(advId);
                                if (entry != null && player.getAdvancementTracker().getProgress(entry).isDone()) {
                                    passChanged |= applyEvidence(state, new Evidence("advancement", task.target(), 1, false, "", Set.of()));
                                }
                            }
                        }
                        case "structure" -> {
                            if (checkStructures && structureRegistry != null) {
                                Identifier structId = Identifier.tryParse(task.target());
                                Structure structure = structId == null ? null : structureRegistry.get(structId);
                                if (structure != null
                                    && world.getStructureAccessor().getStructureAt(player.getBlockPos(), structure).hasChildren()) {
                                    passChanged |= applyEvidence(state, new Evidence("structure", task.target(), 1, false, "", Set.of()));
                                }
                            }
                        }
                        default -> {}
                    }
                }
            }
            totalChanged |= passChanged;
        } while (passChanged && ++safety < 16);

        return totalChanged;
    }

    boolean applyEvidence(AtlasState state, Evidence evidence) {
        if (!isLoaded() || state == null || evidence == null) return false;
        Progress before = state.toProgress();
        Progress after = index.apply(before, evidence);
        if (after == before) return false;
        state.applyFrom(after);
        return true;
    }

    static Map<String, Integer> countInventoryItems(PlayerInventory inventory) {
        Map<String, Integer> counts = new HashMap<>();
        for (int i = 0; i < inventory.size(); i++) {
            ItemStack stack = inventory.getStack(i);
            if (stack.isEmpty()) continue;
            String id = Registries.ITEM.getId(stack.getItem()).toString();
            counts.merge(id, stack.getCount(), Integer::sum);
        }
        return counts;
    }

    static String normalizeForm(String raw) {
        if (raw == null || raw.isBlank()) return "";
        String lower = raw.toLowerCase(Locale.ROOT);
        if (lower.contains("galar")) return "galarian";
        if (lower.contains("alola")) return "alolan";
        if (lower.contains("hisui")) return "hisuian";
        if (lower.contains("paldea")) return "paldean";
        return lower;
    }

    // -------------------------------------------------------------------------
    // Transactional reward preparation (roll once, persist before delivery)
    // -------------------------------------------------------------------------

    enum ClaimStatus {
        OK,
        NOT_FOUND,
        UNAVAILABLE,
        NOT_COMPLETE,
        ALREADY_CLAIMED,
        LINKED_TO_CAMPAIGN,
        FTB_MANAGED
    }

    record ClaimPreparation(ClaimStatus status, Row row, PendingPayout payout) {}

    ClaimPreparation prepareClaim(AtlasState state, String questId, boolean claimAllMode, java.util.function.Predicate<Identifier> itemRegistered) {
        if (!isLoaded() || state == null || questId == null) return new ClaimPreparation(ClaimStatus.NOT_FOUND, null, null);
        Row row = catalog.row(questId);
        if (row == null || row.reward() == null) return new ClaimPreparation(ClaimStatus.NOT_FOUND, null, null);
        if (!index.enabled(questId)) return new ClaimPreparation(ClaimStatus.UNAVAILABLE, row, null);
        Node node = index.node(questId);
        if (!node.separatePayout()) return new ClaimPreparation(ClaimStatus.LINKED_TO_CAMPAIGN, row, null);
        if (ftbQuestsLoaded && config.avoidDuplicateFtbPayouts && config.ftbManagedIds.contains(questId)) {
            return new ClaimPreparation(ClaimStatus.FTB_MANAGED, row, null);
        }
        if (state.claimed.contains(questId)) return new ClaimPreparation(ClaimStatus.ALREADY_CLAIMED, row, null);
        if (!state.completed.contains(questId)) return new ClaimPreparation(ClaimStatus.NOT_COMPLETE, row, null);

        Map<String, Integer> mergedItems = new TreeMap<>();
        for (var stack : row.reward().items()) {
            Identifier id = Identifier.tryParse(stack.item());
            if (id != null && itemRegistered.test(id)) {
                mergedItems.merge(stack.item(), stack.count(), Integer::sum);
            }
        }
        for (var draw : row.reward().draws()) {
            if (claimAllMode && draw.excludeFromClaimAll()) continue;
            AtlasCatalog.Stack rolled = catalog.roll(draw, rng);
            Identifier id = Identifier.tryParse(rolled.item());
            if (id != null && itemRegistered.test(id)) {
                mergedItems.merge(rolled.item(), rolled.count(), Integer::sum);
            }
        }
        List<MilestoneItem> payoutItems = mergedItems.entrySet().stream()
            .filter(e -> e.getValue() > 0)
            .map(e -> new MilestoneItem(e.getKey(), e.getValue()))
            .toList();
        return new ClaimPreparation(ClaimStatus.OK, row, new PendingPayout(row.reward().cobbleDollars(), payoutItems));
    }

    static String payoutKey(String worldName, String questId) {
        String safeWorld = worldName == null ? "world" : worldName.replaceAll("[^a-zA-Z0-9._-]", "_");
        return "ATLAS/" + safeWorld + "/" + questId;
    }

    // -------------------------------------------------------------------------
    // Compact network view (Base64 bitsets + deduplicated reasons -> ~1 KB)
    // -------------------------------------------------------------------------

    JsonObject compactView(AtlasState state) {
        JsonObject root = new JsonObject();
        root.addProperty("protocol", PROTOCOL_VERSION);
        if (!isLoaded()) {
            root.addProperty("loaded", false);
            return root;
        }
        root.addProperty("loaded", true);
        root.addProperty("hash", catalog.hash());

        List<Row> rows = catalog.orderedRows();
        List<String> tasks = catalog.orderedTaskIds();
        BitSet enabledBits = new BitSet(rows.size());
        BitSet completedBits = new BitSet(rows.size());
        BitSet claimedBits = new BitSet(rows.size());
        BitSet doneTaskBits = new BitSet(tasks.size());

        List<String> reasonDict = new ArrayList<>();
        Map<String, Integer> reasonIndex = new HashMap<>();
        JsonObject reasonMap = new JsonObject();

        for (int i = 0; i < rows.size(); i++) {
            String id = rows.get(i).id();
            if (index.enabled(id)) {
                enabledBits.set(i);
            } else {
                String rawReason = disabledReasons.getOrDefault(id, "blocked_prerequisite");
                // Send compact reason category only; client derives specific target from local atlas.json.
                int colon = rawReason.indexOf(':');
                String reason = colon < 0 ? rawReason : rawReason.substring(0, colon);
                int code = reasonIndex.computeIfAbsent(reason, r -> {
                    reasonDict.add(r);
                    return reasonDict.size() - 1;
                });
                reasonMap.addProperty(Integer.toString(i), code);
            }
            if (state != null) {
                if (state.completed.contains(id)) completedBits.set(i);
                if (state.claimed.contains(id)) claimedBits.set(i);
            }
        }
        if (state != null) {
            for (int i = 0; i < tasks.size(); i++) {
                if (state.doneTasks.contains(tasks.get(i))) doneTaskBits.set(i);
            }
        }

        root.addProperty("enabled", encodeBits(enabledBits));
        root.addProperty("completed", encodeBits(completedBits));
        root.addProperty("claimed", encodeBits(claimedBits));
        root.addProperty("doneTasks", encodeBits(doneTaskBits));

        JsonArray pending = new JsonArray();
        if (state != null && state.pendingRewards != null) {
            for (String key : state.pendingRewards.keySet()) {
                int slash = key.lastIndexOf('/');
                pending.add(slash >= 0 ? key.substring(slash + 1) : key);
            }
        }
        root.add("pending", pending);

        JsonArray dict = new JsonArray();
        for (String r : reasonDict) dict.add(r);
        root.add("reasonDict", dict);
        root.add("reasons", reasonMap);

        JsonObject overridesJson = new JsonObject();
        activeOverrides.forEach(overridesJson::addProperty);
        root.add("overrides", overridesJson);

        return root;
    }

    static String encodeBits(BitSet bits) {
        return Base64.getEncoder().encodeToString(bits.toByteArray());
    }

    public static BitSet decodeBits(String encoded) {
        if (encoded == null || encoded.isEmpty()) return new BitSet();
        try {
            return BitSet.valueOf(Base64.getDecoder().decode(encoded));
        } catch (IllegalArgumentException bad) {
            return new BitSet();
        }
    }

    // -------------------------------------------------------------------------
    // Serializable state & config records
    // -------------------------------------------------------------------------

    static final class AtlasState {
        Set<String> completed = new HashSet<>();
        Set<String> doneTasks = new HashSet<>();
        Set<String> claimed = new HashSet<>();
        Map<String, PendingPayout> pendingRewards = new HashMap<>();

        void normalize() {
            if (completed == null) completed = new HashSet<>();
            if (doneTasks == null) doneTasks = new HashSet<>();
            if (claimed == null) claimed = new HashSet<>();
            if (pendingRewards == null) pendingRewards = new HashMap<>();
        }

        Progress toProgress() {
            normalize();
            return new Progress(completed, doneTasks);
        }

        void applyFrom(Progress progress) {
            completed = new HashSet<>(progress.completed());
            doneTasks = new HashSet<>(progress.doneTasks());
        }
    }

    record PendingPayout(int cobbleDollars, List<MilestoneItem> items) {}

    static final class Config {
        boolean allowManaphyPhioneHatch = false;
        boolean allowMelmetalEvolution = false;
        boolean avoidDuplicateFtbPayouts = true;
        Set<String> ftbManagedIds = new HashSet<>();
        Map<String, String> structureOverrides = new LinkedHashMap<>(Map.of(MOLTRES_TOWER_ID, MOLTRES_STRUCTURE));

        void normalize() {
            if (ftbManagedIds == null) ftbManagedIds = new HashSet<>();
            if (structureOverrides == null) structureOverrides = new LinkedHashMap<>();
            structureOverrides.putIfAbsent(MOLTRES_TOWER_ID, MOLTRES_STRUCTURE);
        }
    }

    private record CapabilityCheck(AtlasRules.Index index, Map<String, String> appliedOverrides, Map<String, String> reasons) {}
}
