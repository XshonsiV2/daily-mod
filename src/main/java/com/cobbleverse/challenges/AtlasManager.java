package com.cobbleverse.challenges;

import com.cobblemon.mod.common.api.fossil.Fossil;
import com.cobblemon.mod.common.api.fossil.Fossils;
import com.cobblemon.mod.common.api.pokemon.PokemonSpecies;
import com.cobblemon.mod.common.api.spawning.CobblemonSpawnPools;
import com.cobblemon.mod.common.api.spawning.detail.PokemonSpawnDetail;
import com.cobblemon.mod.common.pokemon.Species;
import com.cobbleverse.challenges.AtlasCatalog.Row;
import com.cobbleverse.challenges.AtlasRules.Evidence;
import com.cobbleverse.challenges.AtlasRules.Node;
import com.cobbleverse.challenges.AtlasRules.Progress;
import com.cobbleverse.challenges.AtlasRules.Task;
import com.cobbleverse.challenges.TrainerProgress.MilestoneItem;
import com.cobbleverse.challenges.atlas133.CodexGuide;
import com.cobbleverse.challenges.atlas133.CodexRoutes;
import com.cobbleverse.challenges.atlas133.CodexRoutes.Capability;
import com.cobbleverse.challenges.atlas133.CodexRoutes.Entry;
import com.cobbleverse.challenges.atlas133.CodexRoutes.Partial;
import com.cobbleverse.challenges.atlas133.CodexRoutes.Point;
import com.cobbleverse.challenges.atlas133.CodexRoutes.Route;
import com.cobbleverse.challenges.atlas134.ChronicleCatalog;
import com.cobbleverse.challenges.atlas134.ChronicleManager;
import com.cobbleverse.challenges.atlas134.ChronicleManager.ChronicleState;
import com.cobbleverse.challenges.echoes140.EchoesCatalog;
import com.cobbleverse.challenges.echoes140.EchoesManager;
import com.cobbleverse.challenges.echoes140.EchoesManager.EchoesState;
import com.cobbleverse.challenges.echoes140.EchoesManager.FieldEvent;
import com.cobbleverse.challenges.echoes140.EchoesManager.PartySlotView;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.SecureRandom;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.random.RandomGenerator;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.advancement.AdvancementEntry;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.item.ItemStack;
import net.minecraft.registry.Registries;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.Identifier;
import net.minecraft.util.WorldSavePath;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.gen.structure.Structure;

/**
 * Server-authoritative adapter for the 294 Legendary Codex quests and 67 progression gates.
 * Supports original routes by default and optional server-verified alternative expeditions
 * (CodexRoutes) when explicitly enabled in legends.json. Never modifies rotating boards,
 * never fakes modpack advancements/structures, and persists rolled loot before delivery.
 */
public final class AtlasManager {
    static final int PROTOCOL_VERSION = 1;
    static final int ROUTE_REVISION = 1;
    static final String RESOURCE_PATH = "/data/cobbleverse_challenges/atlas/atlas.json";
    static final String ROUTES_RESOURCE_PATH = "/data/cobbleverse_challenges/atlas133/routes.json";
    static final String MOLTRES_TOWER_ID = "cv52_2d3bf583b8b93eda";
    static final String MOLTRES_STRUCTURE = "cobbleverse:legendary/moltres";
    private static final Set<String> KANTO_BIRDS = Set.of("cobblemon:articuno", "cobblemon:zapdos", "cobblemon:moltres");
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final long MAX_CONFIG_BYTES = 2L * 1024 * 1024;

    private final RandomGenerator rng;
    private final Map<UUID, SurveyAnchor> surveyAnchors = new ConcurrentHashMap<>();
    private final Map<UUID, SurveyAnchor> chronicleAnchors = new ConcurrentHashMap<>();
    private AtlasCatalog catalog;
    private Map<String, Entry> routeEntries = Map.of();
    private CodexGuide guide;
    private ChronicleManager chronicleManager;
    private EchoesManager echoesManager;
    private EchoesManager.Config echoesConfig = new EchoesManager.Config();
    private Set<String> verifiedStructures = Set.of();
    private AtlasRules.Index index;
    private Config config = new Config();
    private Map<String, String> activeOverrides = Map.of();
    private Map<String, Route> routesByNode = Map.of();
    private Map<String, String> disabledReasons = Map.of();
    private boolean ftbQuestsLoaded;

    AtlasManager() {
        this(new SecureRandom());
    }

    AtlasManager(RandomGenerator rng) {
        this.rng = rng;
    }

    boolean isLoaded() {
        return catalog != null && index != null && guide != null;
    }

    AtlasCatalog catalog() { return catalog; }
    CodexGuide guide() { return guide; }
    ChronicleManager chronicles() { return chronicleManager; }
    EchoesManager echoes() { return echoesManager; }
    EchoesManager.Config echoesConfig() { return echoesConfig; }
    AtlasRules.Index index() { return index; }

    void onPlayerDisconnect(UUID playerId) {
        if (echoesManager != null && playerId != null) echoesManager.leaveCoopSession(playerId);
    }
    Config config() { return config; }
    Map<String, Entry> routeEntries() { return routeEntries; }
    Map<String, Route> routesByNode() { return routesByNode; }
    Map<String, String> disabledReasons() { return disabledReasons; }
    Map<String, String> activeOverrides() { return activeOverrides; }

    void clearTransientTracking() {
        surveyAnchors.clear();
        chronicleAnchors.clear();
    }

    /** Load catalog + alternative route definitions + 1.3.4 Chronicles and resolve live server capabilities. */
    boolean reload(MinecraftServer server) {
        try {
            AtlasCatalog loaded = loadBundledCatalog();
            Map<String, Entry> loadedRoutes = loadBundledRoutes();
            ChronicleCatalog loadedChronicles = ChronicleCatalog.loadBundled();
            EchoesCatalog loadedEchoes = EchoesCatalog.loadBundled();
            Config nextConfig = loadConfig(server);
            EchoesManager.Config nextEchoesCfg = loadEchoesConfig(server);
            boolean ftbPresent = isFtbQuestsLoaded();
            CapabilityCheck check = evaluateCapabilities(loaded, loadedRoutes, nextConfig, server, ftbPresent);
            Set<String> placed = collectPlacedStructures(server);
            this.catalog = loaded;
            this.routeEntries = loadedRoutes;
            this.guide = buildGuide(loaded);
            this.chronicleManager = new ChronicleManager(loadedChronicles);
            this.echoesManager = new EchoesManager(loadedEchoes);
            this.echoesConfig = nextEchoesCfg;
            this.verifiedStructures = placed;
            this.config = nextConfig;
            this.activeOverrides = check.appliedOverrides;
            this.index = check.index;
            this.routesByNode = check.routes;
            this.disabledReasons = check.reasons;
            this.ftbQuestsLoaded = ftbPresent;
            logSummary(loaded, check, nextConfig.enableAlternativeExpeditions);
            return true;
        } catch (Exception exception) {
            CobbleverseChallenges.LOGGER.error("Could not load Legendary Codex catalog; keeping previous state.", exception);
            return false;
        }
    }

    private static Set<String> collectPlacedStructures(MinecraftServer server) {
        if (server == null) return Set.of();
        var setRegistry = server.getRegistryManager().get(RegistryKeys.STRUCTURE_SET);
        Set<String> out = new HashSet<>();
        for (var set : setRegistry) {
            for (var entry : set.structures()) {
                entry.structure().getKey().ifPresent(k -> out.add(k.getValue().toString()));
            }
        }
        return Set.copyOf(out);
    }

    private static EchoesManager.Config loadEchoesConfig(MinecraftServer server) {
        if (server == null) return new EchoesManager.Config();
        Path path = server.getSavePath(WorldSavePath.ROOT).resolve("config/cobbleverse_challenges/echoes.json");
        try {
            if (!Files.exists(path)) {
                EchoesManager.Config def = new EchoesManager.Config();
                AtomicStateFile.write(path, GSON, def, MAX_CONFIG_BYTES);
                return def;
            }
            if (Files.size(path) > MAX_CONFIG_BYTES) return new EchoesManager.Config();
            EchoesManager.Config loaded = GSON.fromJson(Files.readString(path, StandardCharsets.UTF_8), EchoesManager.Config.class);
            return loaded == null ? new EchoesManager.Config() : loaded;
        } catch (Exception ignored) {
            return new EchoesManager.Config();
        }
    }

    /** Package-private loader for unit tests without a running MinecraftServer. */
    void loadForTest(AtlasCatalog loaded, Config testConfig, CapabilityResolver resolver, boolean ftbPresent) throws IOException {
        Map<String, Entry> loadedRoutes = loadBundledRoutes();
        ChronicleCatalog loadedChronicles = ChronicleCatalog.loadBundled();
        EchoesCatalog loadedEchoes = EchoesCatalog.loadBundled();
        CapabilityCheck check = evaluateCapabilities(loaded, loadedRoutes, testConfig, resolver, ftbPresent);
        this.catalog = loaded;
        this.routeEntries = loadedRoutes;
        this.guide = buildGuide(loaded);
        this.chronicleManager = new ChronicleManager(loadedChronicles);
        this.echoesManager = new EchoesManager(loadedEchoes);
        this.echoesConfig = new EchoesManager.Config();
        this.verifiedStructures = Set.of();
        this.config = testConfig;
        this.activeOverrides = check.appliedOverrides;
        this.index = check.index;
        this.routesByNode = check.routes;
        this.disabledReasons = check.reasons;
        this.ftbQuestsLoaded = ftbPresent;
    }

    static AtlasCatalog loadBundledCatalog() throws IOException {
        try (InputStream input = AtlasManager.class.getResourceAsStream(RESOURCE_PATH)) {
            return AtlasCatalog.load(input);
        }
    }

    public static Map<String, Entry> loadBundledRoutes() throws IOException {
        try (InputStream input = AtlasManager.class.getResourceAsStream(ROUTES_RESOURCE_PATH)) {
            if (input == null) throw new IOException("Missing bundled Codex routes " + ROUTES_RESOURCE_PATH);
            try (var reader = new InputStreamReader(input, StandardCharsets.UTF_8)) {
                CodexRoutes.Catalog parsed = GSON.fromJson(reader, CodexRoutes.Catalog.class);
                if (parsed == null) throw new IOException("Empty Codex routes");
                return parsed.index();
            }
        } catch (RuntimeException exception) {
            throw new IOException("Invalid Codex routes", exception);
        }
    }

    public static CodexGuide buildGuide(AtlasCatalog catalog) {
        List<CodexGuide.Node> nodes = new ArrayList<>(catalog.orderedRows().size());
        for (Row row : catalog.orderedRows()) {
            nodes.add(new CodexGuide.Node(
                row.id(),
                row.chapter() == null ? "" : row.chapter(),
                "any".equals(row.mode()),
                row.requires(),
                row.shiny(),
                row.relatedCampaign() != null && !row.relatedCampaign().isBlank()
            ));
        }
        return new CodexGuide(nodes);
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

        default Capability structureReachability(Identifier id) {
            return hasStructure(id) ? Capability.VERIFIED : Capability.MISSING;
        }

        default Capability biomeAvailability(Identifier id) {
            return Capability.MISSING;
        }

        default Capability wildSpeciesAvailability(int requiredDistinct) {
            return Capability.MISSING;
        }

        default Capability naturalSpawnAvailability(Identifier speciesId, String requiredForm) {
            return hasSpecies(speciesId, requiredForm) ? Capability.UNKNOWN : Capability.MISSING;
        }

        default Capability fossilAvailability(Identifier speciesId, boolean shiny) {
            return Capability.MISSING;
        }
    }

    private static CapabilityCheck evaluateCapabilities(AtlasCatalog catalog, Map<String, Entry> routes,
                                                        Config cfg, MinecraftServer server, boolean ftbPresent) {
        var structureRegistry = server.getRegistryManager().get(RegistryKeys.STRUCTURE);
        var structureSetRegistry = server.getRegistryManager().get(RegistryKeys.STRUCTURE_SET);
        var advancementLoader = server.getAdvancementLoader();

        // Collect structures referenced by any loaded StructureSet (distinguishes registered vs reachable).
        Set<Identifier> placedStructures = new HashSet<>();
        for (var set : structureSetRegistry) {
            for (var entry : set.structures()) {
                entry.structure().getKey().ifPresent(k -> placedStructures.add(k.getValue()));
            }
        }

        // Collect all biomes actually generated by loaded ServerWorlds.
        Set<Identifier> loadedBiomes = new HashSet<>();
        for (ServerWorld world : server.getWorlds()) {
            world.getChunkManager().getChunkGenerator().getBiomeSource().getBiomes().forEach(b ->
                b.getKey().ifPresent(k -> loadedBiomes.add(k.getValue())));
        }

        // Collect real natural spawnable species and forms from Cobblemon's world spawn pool.
        Set<String> spawnableSpecies = new HashSet<>();
        Set<String> spawnableForms = new HashSet<>();
        for (var detail : CobblemonSpawnPools.INSTANCE.getWORLD_SPAWN_POOL().getDetails()) {
            if (!(detail instanceof PokemonSpawnDetail pokemon) || detail.getWeight() <= 0 || !detail.isValid()) continue;
            var props = pokemon.getPokemon();
            String spName = props.getSpecies();
            if (spName == null || spName.isBlank()) continue;
            Identifier spId = Identifier.tryParse(spName.contains(":") ? spName : "cobblemon:" + spName);
            if (spId == null) continue;
            Species species = PokemonSpecies.getByIdentifier(spId);
            if (species == null) continue;
            String canonical = species.getResourceIdentifier().toString();
            spawnableSpecies.add(canonical);
            String formTag = resolveSpawnFormTag(canonical, props.getForm(), props.getAspects());
            spawnableForms.add(canonical + "|" + formTag);
        }

        // Collect real registered fossil recipes from Cobblemon's Fossils registry.
        Set<String> fossilSpecies = new HashSet<>();
        for (Fossil fossil : Fossils.all()) {
            String spName = fossil.getResult().getSpecies();
            if (spName == null || spName.isBlank()) continue;
            Identifier spId = Identifier.tryParse(spName.contains(":") ? spName : "cobblemon:" + spName);
            if (spId != null) fossilSpecies.add(spId.toString());
        }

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
            public Capability structureReachability(Identifier id) {
                if (!structureRegistry.containsId(id)) return Capability.MISSING;
                return placedStructures.isEmpty() || placedStructures.contains(id)
                    ? Capability.VERIFIED : Capability.UNKNOWN;
            }

            @Override
            public boolean hasSpecies(Identifier id, String requiredForm) {
                Species species = PokemonSpecies.getByIdentifier(id);
                if (species == null) return false;
                if (requiredForm == null || requiredForm.isBlank()) return true;
                String wanted = requiredForm.toLowerCase(Locale.ROOT);
                if (wanted.equals("kanto") && KANTO_BIRDS.contains(id.toString())) return true;
                return species.getForms().stream().anyMatch(form ->
                    form.getName().toLowerCase(Locale.ROOT).contains(wanted)
                        || form.getAspects().stream().anyMatch(a -> a.toLowerCase(Locale.ROOT).contains(wanted)));
            }

            @Override
            public Capability biomeAvailability(Identifier id) {
                return loadedBiomes.contains(id) ? Capability.VERIFIED : Capability.MISSING;
            }

            @Override
            public Capability wildSpeciesAvailability(int requiredDistinct) {
                return spawnableSpecies.size() >= requiredDistinct ? Capability.VERIFIED : Capability.MISSING;
            }

            @Override
            public Capability naturalSpawnAvailability(Identifier speciesId, String requiredForm) {
                if (!hasSpecies(speciesId, requiredForm)) return Capability.MISSING;
                String key = speciesId.toString();
                if (!spawnableSpecies.contains(key)) return Capability.UNKNOWN;
                if (requiredForm == null || requiredForm.isBlank()) return Capability.VERIFIED;
                return spawnableForms.contains(key + "|" + requiredForm.toLowerCase(Locale.ROOT))
                    ? Capability.VERIFIED : Capability.UNKNOWN;
            }

            @Override
            public Capability fossilAvailability(Identifier speciesId, boolean shiny) {
                return fossilSpecies.contains(speciesId.toString()) ? Capability.VERIFIED : Capability.MISSING;
            }
        };
        return evaluateCapabilities(catalog, routes, cfg, resolver, ftbPresent);
    }

    private static String resolveSpawnFormTag(String speciesId, String rawForm, Set<String> aspects) {
        if (aspects != null) {
            for (String a : aspects) {
                String norm = normalizeForm(a);
                if (norm.equals("galarian") || norm.equals("alolan") || norm.equals("hisuian") || norm.equals("paldean")) {
                    return norm;
                }
            }
        }
        String norm = normalizeForm(rawForm);
        if (KANTO_BIRDS.contains(speciesId) && (norm.isEmpty() || norm.equals("normal") || norm.equals("kanto"))) {
            return "kanto";
        }
        return "normal".equals(norm) ? "" : norm;
    }

    private static CapabilityCheck evaluateCapabilities(AtlasCatalog catalog, Map<String, Entry> routeEntries,
                                                        Config cfg, CapabilityResolver resolver, boolean ftbPresent) {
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
        Map<String, Route> directRoutes = new LinkedHashMap<>();
        Map<String, String> directReasons = new LinkedHashMap<>();

        for (Row row : catalog.orderedRows()) {
            Node effective = row.nodeWithOverrides(overrides);
            List<Task> required = effective.tasks().stream().filter(t -> !t.optional()).toList();
            TaskCheck originalCheck = checkNodeTasks(effective, resolver);
            Entry candidate = required.size() == 1 ? routeEntries.get(row.id()) : null;

            Route chosen;
            String reason = originalCheck.reason;
            if (candidate != null) {
                Task only = required.getFirst();
                AltCheck altCheck = checkAlternative(candidate, resolver);
                chosen = CodexRoutes.choose(row.id(), only.kind(), only.target(), candidate,
                    originalCheck.capability, altCheck.capability, cfg.enableAlternativeExpeditions);
                if (chosen == Route.UNVERIFIED && originalCheck.capability == Capability.MISSING) {
                    reason = altCheck.reason;
                } else if (chosen == Route.UNAVAILABLE && originalCheck.capability == Capability.MISSING
                    && cfg.enableAlternativeExpeditions && altCheck.reason != null) {
                    reason = altCheck.reason;
                }
            } else {
                chosen = switch (originalCheck.capability) {
                    case VERIFIED -> Route.ORIGINAL;
                    case UNKNOWN -> Route.UNVERIFIED;
                    case MISSING -> Route.UNAVAILABLE;
                };
            }

            directRoutes.put(row.id(), chosen);
            if (chosen == Route.ORIGINAL || chosen == Route.FIELD) {
                approved.add(row.id());
            } else if (reason != null) {
                directReasons.put(row.id(), reason);
            }
        }

        AtlasRules.Index idx = catalog.index(approved, overrides);
        Map<String, Route> finalRoutes = new LinkedHashMap<>();
        Map<String, String> allReasons = new LinkedHashMap<>();
        for (Row row : catalog.orderedRows()) {
            String id = row.id();
            if (idx.enabled(id)) {
                finalRoutes.put(id, directRoutes.get(id));
            } else {
                Route raw = directRoutes.get(id);
                finalRoutes.put(id, raw == Route.UNVERIFIED ? Route.UNVERIFIED : Route.UNAVAILABLE);
                allReasons.put(id, directReasons.getOrDefault(id, "blocked_prerequisite"));
            }
        }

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
            CobbleverseChallenges.LOGGER.info("Legendary Codex: {} optional reward item IDs not registered on this server (reported without silent substitution): {}",
                missingRewardItems.size(), missingRewardItems);
        }
        if (ftbPresent && cfg.avoidDuplicateFtbPayouts) {
            CobbleverseChallenges.LOGGER.info("Legendary Codex: FTB Quests detected; duplicate payouts can be suppressed via legends.json.");
        }

        return new CapabilityCheck(idx, Collections.unmodifiableMap(overrides),
            Collections.unmodifiableMap(finalRoutes), Collections.unmodifiableMap(allReasons));
    }

    private static TaskCheck checkNodeTasks(Node node, CapabilityResolver resolver) {
        for (Task task : node.tasks()) {
            if (task.optional()) continue;
            String kind = task.kind();
            String target = task.target();
            if (kind.equals("start")) continue;
            Identifier id = Identifier.tryParse(target);
            if (id == null) return new TaskCheck(Capability.MISSING, "missing_" + kind + ":" + target);
            Capability cap = switch (kind) {
                case "item" -> resolver.hasItem(id) ? Capability.VERIFIED : Capability.MISSING;
                case "advancement" -> resolver.hasAdvancement(id) ? Capability.VERIFIED : Capability.MISSING;
                case "structure" -> resolver.structureReachability(id);
                case "catch", "revive_fossil", "evolve_into" -> resolver.hasSpecies(id, task.form()) ? Capability.VERIFIED : Capability.MISSING;
                default -> Capability.MISSING;
            };
            if (cap != Capability.VERIFIED) {
                String code = switch (kind) {
                    case "item" -> "missing_item";
                    case "advancement" -> "missing_advancement";
                    case "structure" -> cap == Capability.UNKNOWN ? "unverified_structure" : "missing_structure";
                    default -> "missing_species";
                };
                return new TaskCheck(cap, code + ":" + target);
            }
        }
        return new TaskCheck(Capability.VERIFIED, null);
    }

    private static AltCheck checkAlternative(Entry entry, CapabilityResolver resolver) {
        return switch (entry.kind()) {
            case "survey" -> {
                Identifier id = Identifier.tryParse(entry.target());
                Capability cap = id == null ? Capability.MISSING : resolver.biomeAvailability(id);
                yield new AltCheck(cap, cap == Capability.VERIFIED ? null : "missing_biome:" + entry.target());
            }
            case "species" -> {
                Capability cap = resolver.wildSpeciesAvailability(entry.count());
                yield new AltCheck(cap, cap == Capability.VERIFIED ? null : "unverified_spawn:wild_victory");
            }
            case "catch" -> {
                Identifier id = Identifier.tryParse(entry.target());
                Capability cap = id == null ? Capability.MISSING : resolver.naturalSpawnAvailability(id, entry.form());
                String reason = switch (cap) {
                    case VERIFIED -> null;
                    case UNKNOWN -> "unverified_spawn:" + entry.target();
                    case MISSING -> "missing_species:" + entry.target();
                };
                yield new AltCheck(cap, reason);
            }
            case "revive_fossil" -> {
                Identifier id = Identifier.tryParse(entry.target());
                Capability cap = id == null ? Capability.MISSING : resolver.fossilAvailability(id, entry.shiny());
                yield new AltCheck(cap, cap == Capability.VERIFIED ? null : "missing_fossil:" + entry.target());
            }
            default -> new AltCheck(Capability.MISSING, "missing_species:" + entry.target());
        };
    }

    private static void logSummary(AtlasCatalog loaded, CapabilityCheck check, boolean altEnabled) {
        int origTotal = 0, fieldTotal = 0, unverifiedTotal = 0, unavailTotal = 0;
        StringBuilder perChapter = new StringBuilder();
        for (var chapter : loaded.chapters()) {
            int orig = 0, field = 0, unv = 0, unav = 0;
            for (Row q : loaded.quests()) {
                if (!q.chapter().equals(chapter.id())) continue;
                Route r = check.routes.getOrDefault(q.id(), Route.UNAVAILABLE);
                switch (r) {
                    case ORIGINAL -> { orig++; origTotal++; }
                    case FIELD -> { field++; fieldTotal++; }
                    case UNVERIFIED -> { unv++; unverifiedTotal++; }
                    case UNAVAILABLE -> { unav++; unavailTotal++; }
                }
            }
            if (!perChapter.isEmpty()) perChapter.append(", ");
            perChapter.append(chapter.id()).append('=').append(orig).append("orig/").append(field).append("alt/").append(unv + unav).append("pend");
        }
        CobbleverseChallenges.LOGGER.info(
            "Legendary Codex 1.4.1 — Regional Chronicles loaded (+ 160 Chronicles [130 main + 30 secrets], 20 Echoes, 15 Expeditions, 10 Mysteries, alternatives={}): {}/294 accessible [original={}, field={}, unverified={}, unavailable={}]. Regions: [{}]",
            altEnabled, origTotal + fieldTotal, origTotal, fieldTotal, unverifiedTotal, unavailTotal, perChapter);
    }

    // -------------------------------------------------------------------------
    // Server-side evidence evaluation (ORIGINAL via AtlasRules, FIELD via CodexRoutes)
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
        String normalizedForm = normalizeForm(form);
        // 1. Original AtlasRules evaluation (uses "" for Kanto birds, "galarian" for Galarian birds)
        String originalForm = "kanto".equals(normalizedForm) ? "" : normalizedForm;
        boolean changed = applyEvidence(state, new Evidence("catch", species, 1, shiny, originalForm, types));

        // 2. Alternative FIELD catch routes (strict Kanto form check; Galarian NEVER substitutes Kanto!)
        String fieldForm = normalizeFieldBirdForm(species, normalizedForm);
        changed |= applyFieldEvent(state, new CodexRoutes.Event("catch", species, shiny, fieldForm, null, null, false));

        // 3. 1.4.1 Regional Chronicles (isolated state & counters; never grants Codex captures)
        if (chronicleManager != null && state != null && player != null) {
            state.normalize();
            var outcome = chronicleManager.applyEventDetailed(state.chronicles, ChronicleManager.Event.ofRichCapture(
                species, types, worldBiomePath(player), worldWeather(player), worldTimeOfDay(player),
                worldDay(player), CobblemonBridge.readChronicleParty(player), System.currentTimeMillis()));
            changed |= outcome.changed();
        }
        // 4. 1.4.0 Echoes of the Atlas
        changed |= applyEchoesEvent(player, state, FieldEvent.ofCapture(
            species, types, shiny, worldDim(player), worldBiomePath(player), worldWeather(player), worldTimeOfDay(player), System.currentTimeMillis()));

        if (changed && player != null) {
            changed |= checkDurable(player, state, false);
        }
        return changed;
    }

    boolean onScan(ServerPlayerEntity player, AtlasState state, String species, Set<String> types, String biome) {
        if (!isLoaded() || state == null || species == null) return false;
        String biomePath = biome != null && biome.contains(":") ? biome.substring(biome.indexOf(':') + 1) : (biome == null ? "" : biome);
        boolean changed = false;
        if (chronicleManager != null && player != null) {
            state.normalize();
            changed |= chronicleManager.applyEventDetailed(state.chronicles, ChronicleManager.Event.ofScan(
                species, types, biomePath.isEmpty() ? worldBiomePath(player) : biomePath,
                worldWeather(player), worldTimeOfDay(player), worldDay(player),
                CobblemonBridge.readChronicleParty(player), System.currentTimeMillis())).changed();
        }
        changed |= applyEchoesEvent(player, state, FieldEvent.ofScan(
            species, types, biomePath, worldWeather(player), worldTimeOfDay(player), System.currentTimeMillis()));
        return changed;
    }

    boolean onTrainerVictory(ServerPlayerEntity player, AtlasState state) {
        if (!isLoaded() || state == null) return false;
        return applyEchoesEvent(player, state, FieldEvent.ofVictory(
            "", Set.of(), true, worldWeather(player), worldTimeOfDay(player), System.currentTimeMillis()));
    }

    boolean onPlayerFaint(ServerPlayerEntity player, AtlasState state, String faintedUuid) {
        if (!isLoaded() || player == null || state == null || chronicleManager == null) return false;
        state.normalize();
        return chronicleManager.applyEventDetailed(state.chronicles, ChronicleManager.Event.ofPlayerFaint(
            faintedUuid, worldDay(player), System.currentTimeMillis())).changed();
    }

    boolean onBattleDefeat(ServerPlayerEntity player, AtlasState state) {
        if (!isLoaded() || player == null || state == null || chronicleManager == null) return false;
        state.normalize();
        return chronicleManager.applyEventDetailed(state.chronicles, ChronicleManager.Event.ofBattleDefeat(
            worldDay(player), System.currentTimeMillis())).changed();
    }

    boolean onRichBattleVictory(ServerPlayerEntity player, AtlasState state, String defeatedSpecies, Set<String> types,
                                int opponentLevel, int playerActiveLevel, String finisherUuid, String finishingMoveType,
                                boolean superEffective, boolean switched, boolean anyFainted,
                                Set<String> participated, Set<String> fainted, String battleId, boolean battleWon) {
        if (!isLoaded() || state == null || defeatedSpecies == null || defeatedSpecies.isBlank()) return false;
        boolean changed = applyFieldEvent(state, new CodexRoutes.Event("species", "wild_victory", false, "", defeatedSpecies, null, true));
        if (chronicleManager != null && player != null) {
            state.normalize();
            var outcome = chronicleManager.applyEventDetailed(state.chronicles, ChronicleManager.Event.ofRichBattleVictory(
                defeatedSpecies, types, worldBiomePath(player), worldWeather(player), worldTimeOfDay(player),
                worldDay(player), opponentLevel, playerActiveLevel, finisherUuid, finishingMoveType,
                superEffective, switched, anyFainted, participated, fainted,
                CobblemonBridge.readChronicleParty(player), battleId, battleWon, System.currentTimeMillis()));
            changed |= outcome.changed();
        }
        changed |= applyEchoesEvent(player, state, FieldEvent.ofVictory(
            defeatedSpecies, types, false, worldWeather(player), worldTimeOfDay(player), System.currentTimeMillis()));
        if (changed && player != null) {
            changed |= checkDurable(player, state, false);
        }
        return changed;
    }

    private boolean applyEchoesEvent(ServerPlayerEntity player, AtlasState state, FieldEvent ev) {
        if (echoesManager == null || player == null || state == null || ev == null) return false;
        state.normalize();
        var outcome = echoesManager.applyEvent(player.getUuid(), state.echoes, ev, echoesConfig);
        if (player != null) {
            if (!outcome.newlyDiscoveredEchoes().isEmpty()) {
                var def = echoesManager.catalog().echo(outcome.newlyDiscoveredEchoes().getFirst());
                if (def != null) {
                    player.sendMessage(net.minecraft.text.Text.translatable(
                        "message.cobbleverse_challenges.echo_detected", def.title().es()), true);
                }
            } else if (outcome.rankedUp()) {
                var rk = echoesManager.catalog().rankForXp(state.echoes.researchXp);
                player.sendMessage(net.minecraft.text.Text.translatable(
                    "message.cobbleverse_challenges.rank_up", rk.rank(), rk.name().es()), true);
            }
        }
        return outcome.changed();
    }

    private static String worldDim(ServerPlayerEntity player) {
        return player == null ? "minecraft:overworld" : player.getServerWorld().getRegistryKey().getValue().toString();
    }

    private static String worldBiomePath(ServerPlayerEntity player) {
        if (player == null) return "";
        String b = player.getServerWorld().getBiome(player.getBlockPos()).getKey().map(k -> k.getValue().toString()).orElse("");
        return b.contains(":") ? b.substring(b.indexOf(':') + 1) : b;
    }

    boolean onReviveFossil(ServerPlayerEntity player, AtlasState state, String species, boolean shiny, String form, Set<String> types) {
        if (!isLoaded() || species == null) return false;
        String normalizedForm = normalizeForm(form);
        boolean changed = applyEvidence(state, new Evidence("revive_fossil", species, 1, shiny, normalizedForm, types));
        changed |= applyFieldEvent(state, new CodexRoutes.Event("revive_fossil", species, shiny, "", null, null, false));
        if (chronicleManager != null && state != null) {
            state.normalize();
            changed |= chronicleManager.applyEventDetailed(state.chronicles,
                ChronicleManager.Event.ofFossil(species, types, System.currentTimeMillis())).changed();
        }
        changed |= applyEchoesEvent(player, state, FieldEvent.ofSimple("fossil", species, types, shiny, System.currentTimeMillis()));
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
        if (chronicleManager != null && state != null) {
            state.normalize();
            var ev = player == null
                ? ChronicleManager.Event.ofEvolve(species, types, System.currentTimeMillis())
                : ChronicleManager.Event.ofRichEvolve(species, types, CobblemonBridge.readChronicleParty(player), System.currentTimeMillis());
            changed |= chronicleManager.applyEventDetailed(state.chronicles, ev).changed();
        }
        changed |= applyEchoesEvent(player, state, FieldEvent.ofSimple("evolve", species, types, shiny, System.currentTimeMillis()));
        if (changed && player != null) {
            changed |= checkDurable(player, state, false);
        }
        return changed;
    }

    boolean onHatch(ServerPlayerEntity player, AtlasState state, String species, boolean shiny, String form, Set<String> types) {
        if (!isLoaded() || species == null) return false;
        boolean changed = false;
        if (config.allowManaphyPhioneHatch && ("cobblemon:manaphy".equals(species) || "cobblemon:phione".equals(species))) {
            changed |= applyEvidence(state, new Evidence("catch", species, 1, shiny, normalizeForm(form), types));
        }
        if (chronicleManager != null && state != null) {
            state.normalize();
            changed |= chronicleManager.applyEventDetailed(state.chronicles,
                ChronicleManager.Event.ofHatch(species, types, System.currentTimeMillis())).changed();
        }
        changed |= applyEchoesEvent(player, state, FieldEvent.ofSimple("hatch", species, types, shiny, System.currentTimeMillis()));
        if (changed && player != null) {
            changed |= checkDurable(player, state, false);
        }
        return changed;
    }

    /** Verified server-side wild Pokémon defeat for the 8 regional FIELD training gates & 1.3.4 Chronicles. */
    boolean onWildVictory(ServerPlayerEntity player, AtlasState state, String defeatedSpecies) {
        return onWildVictory(player, state, defeatedSpecies, Set.of());
    }

    boolean onWildVictory(ServerPlayerEntity player, AtlasState state, String defeatedSpecies, Set<String> types) {
        if (!isLoaded() || state == null || defeatedSpecies == null || defeatedSpecies.isBlank()) return false;
        boolean changed = applyFieldEvent(state, new CodexRoutes.Event("species", "wild_victory", false, "", defeatedSpecies, null, true));
        if (chronicleManager != null && player != null) {
            state.normalize();
            changed |= chronicleManager.applyEventDetailed(state.chronicles, ChronicleManager.Event.ofVictory(
                defeatedSpecies, types, worldWeather(player), worldTimeOfDay(player), System.currentTimeMillis())).changed();
        }
        changed |= applyEchoesEvent(player, state, FieldEvent.ofVictory(
            defeatedSpecies, types, false, worldWeather(player), worldTimeOfDay(player), System.currentTimeMillis()));
        if (changed && player != null) {
            changed |= checkDurable(player, state, false);
        }
        return changed;
    }

    /**
     * Verified server-side biome survey point check (grounded or swimming, no flight/spectator/teleport,
     * >= 64 blocks for 1.3.3 FIELD routes and >= 48 blocks for 1.3.4 Chronicles).
     */
    boolean checkSurvey(ServerPlayerEntity player, AtlasState state, long serverTick) {
        if (!isLoaded() || player == null || state == null) return false;
        boolean runField = config.enableAlternativeExpeditions && hasUnlockedFieldKind(state, "survey");
        boolean runChronicle = chronicleManager != null;
        if (!runField && !runChronicle) return false;

        ServerWorld world = player.getServerWorld();
        String dim = world.getRegistryKey().getValue().toString();
        BlockPos pos = player.getBlockPos();
        SurveyAnchor previous = surveyAnchors.put(player.getUuid(), new SurveyAnchor(dim, pos.getX(), pos.getZ(), serverTick));

        if (!player.isAlive() || player.isSpectator() || player.getAbilities().flying || player.isFallFlying()) {
            return false;
        }
        boolean groundedOrSwimming = player.isOnGround() || player.isTouchingWater();
        if (!groundedOrSwimming) return false;

        // Guard against teleports: require prior anchor in same dimension within realistic travel speed.
        if (previous != null) {
            if (!previous.dimension.equals(dim)) return false;
            long dt = Math.max(1L, serverTick - previous.tick);
            double dx = (double) pos.getX() - previous.x;
            double dz = (double) pos.getZ() - previous.z;
            double maxAllowed = Math.max(48.0, dt * 3.0);
            if (dx * dx + dz * dz > maxAllowed * maxAllowed) return false;
        }

        String biome = world.getBiome(pos).getKey().map(k -> k.getValue().toString()).orElse(null);
        if (biome == null) return false;

        boolean changed = false;
        if (runField) {
            changed |= applyFieldEvent(state, new CodexRoutes.Event(
                "survey", biome, false, "", null, new Point(dim, pos.getX(), pos.getZ()), true));
        }
        if (runChronicle) {
            SurveyAnchor chrAnchor = chronicleAnchors.get(player.getUuid());
            // Check real structure occupancy for any active structure_or_field stage (never grant free shrine!)
            Set<String> structFacts = collectChronicleStructureFacts(player, world, pos, state.chronicles);
            boolean visitedNewStruct = structFacts.stream().anyMatch(s -> s.startsWith("visited:"));
            if (chrAnchor == null || !chrAnchor.dimension.equals(dim)) {
                chronicleAnchors.put(player.getUuid(), new SurveyAnchor(dim, pos.getX(), pos.getZ(), serverTick));
                if (visitedNewStruct) {
                    state.normalize();
                    String biomePath = biome.contains(":") ? biome.substring(biome.indexOf(':') + 1) : biome;
                    changed |= chronicleManager.applyEventDetailed(state.chronicles, ChronicleManager.Event.ofSurvey(
                        biomePath, worldWeather(player), worldTimeOfDay(player), 0.0, structFacts,
                        worldDay(player), CobblemonBridge.readChronicleParty(player), System.currentTimeMillis())).changed();
                }
            } else {
                double dist = Math.hypot((double) pos.getX() - chrAnchor.x, (double) pos.getZ() - chrAnchor.z);
                if (dist >= ChronicleManager.SURVEY_BLOCKS_REQUIRED || visitedNewStruct) {
                    if (dist >= ChronicleManager.SURVEY_BLOCKS_REQUIRED) {
                        chronicleAnchors.put(player.getUuid(), new SurveyAnchor(dim, pos.getX(), pos.getZ(), serverTick));
                    }
                    state.normalize();
                    String biomePath = biome.contains(":") ? biome.substring(biome.indexOf(':') + 1) : biome;
                    changed |= chronicleManager.applyEventDetailed(state.chronicles, ChronicleManager.Event.ofSurvey(
                        biomePath, worldWeather(player), worldTimeOfDay(player), dist, structFacts,
                        worldDay(player), CobblemonBridge.readChronicleParty(player), System.currentTimeMillis())).changed();
                    if (dist >= ChronicleManager.SURVEY_BLOCKS_REQUIRED) {
                        changed |= applyEchoesEvent(player, state, FieldEvent.ofSurvey(
                            dim, biomePath, worldWeather(player), worldTimeOfDay(player), pos.getY(), dist, System.currentTimeMillis()));
                    }
                }
            }
        }
        if (changed) {
            changed |= checkDurable(player, state, false);
        }
        return changed;
    }

    private static String worldWeather(ServerPlayerEntity player) {
        if (player == null) return "clear";
        ServerWorld w = player.getServerWorld();
        if (w.isThundering()) return "thunder";
        if (w.isRaining()) return "rain";
        return "clear";
    }

    private Set<String> collectChronicleStructureFacts(ServerPlayerEntity player, ServerWorld world, BlockPos pos,
                                                       ChronicleState cs) {
        if (verifiedStructures.isEmpty() || chronicleManager == null || cs == null) return verifiedStructures;
        MinecraftServer server = player.getServer();
        if (server == null) return verifiedStructures;
        var reg = server.getRegistryManager().get(RegistryKeys.STRUCTURE);
        Set<String> facts = null;
        for (var e : chronicleManager.catalog().entries()) {
            if (cs.completedAt.containsKey(e.id()) || !chronicleManager.isUnlocked(cs, e)) continue;
            int idx = chronicleManager.currentStageIndex(cs, e);
            if (idx >= e.safeStages().size()) continue;
            var st = e.safeStages().get(idx);
            if (!"structure_or_field".equals(st.kind()) || !verifiedStructures.contains(st.target())) continue;
            Identifier sid = Identifier.tryParse(st.target());
            Structure s = sid == null ? null : reg.get(sid);
            if (s != null && world.getStructureAccessor().getStructureAt(pos, s).hasChildren()) {
                if (facts == null) facts = new HashSet<>(verifiedStructures);
                facts.add("visited:" + st.target());
            }
        }
        return facts == null ? verifiedStructures : facts;
    }

    private static long worldDay(ServerPlayerEntity player) {
        return player == null ? 0L : Math.max(0L, player.getServerWorld().getTimeOfDay() / 24000L);
    }

    private static String worldTimeOfDay(ServerPlayerEntity player) {
        if (player == null) return "day";
        long t = Math.floorMod(player.getServerWorld().getTimeOfDay(), 24000L);
        if (t < 4000L || t >= 23000L) return "dawn"; // generous morning window (~5 min) for Johto Finale
        if (t < 12000L) return "day";
        if (t < 13500L) return "dusk";
        return "night";
    }

    private boolean hasUnlockedFieldKind(AtlasState state, String kind) {
        for (var pair : routeEntries.entrySet()) {
            String id = pair.getKey();
            if (!pair.getValue().kind().equals(kind)) continue;
            if (routesByNode.get(id) != Route.FIELD) continue;
            if (state.completed.contains(id)) continue;
            Node node = index.node(id);
            if (node != null && node.unlocked(state.completed)) return true;
        }
        return false;
    }

    /** Applies a verified server event to all matching unlocked FIELD routes via CodexRoutes.apply. */
    boolean applyFieldEvent(AtlasState state, CodexRoutes.Event event) {
        if (!isLoaded() || state == null || event == null || !config.enableAlternativeExpeditions) return false;
        state.normalize();
        boolean changed = false;
        for (var pair : routeEntries.entrySet()) {
            String id = pair.getKey();
            Entry entry = pair.getValue();
            Route mode = routesByNode.getOrDefault(id, Route.UNAVAILABLE);
            if (mode != Route.FIELD || !entry.kind().equals(event.kind()) || !entry.target().equals(event.target())) {
                continue;
            }
            Node node = index.node(id);
            boolean unlocked = node != null && node.unlocked(state.completed);
            boolean completed = state.completed.contains(id);
            String partialKey = fieldProgressKey(id);
            Partial before = state.partialFor(partialKey, entry);
            Partial after = CodexRoutes.apply(entry, mode, unlocked, completed, before, event);
            if (after == before) continue;
            changed = true;
            if (after.done(entry)) {
                state.completed.add(id);
                state.fieldProgress.remove(partialKey);
            } else {
                state.putPartial(partialKey, entry, after);
            }
        }
        return changed;
    }

    static String fieldProgressKey(String nodeId) {
        return nodeId + "@r" + ROUTE_REVISION;
    }

    /**
     * Checks durable server evidence (inventory counts, advancements, and optionally current structure)
     * for currently unlocked, enabled ORIGINAL nodes. Never consumes items and never uses biomes
     * as a substitute for original structures.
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
                if (routesByNode.get(node.id()) != Route.ORIGINAL
                    || state.completed.contains(node.id()) || !node.unlocked(state.completed)) {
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
        if (lower.equals("kanto") || lower.equals("kantonian")) return "kanto";
        return lower;
    }

    /**
     * Normalizes Articuno, Zapdos and Moltres to "kanto" ONLY after confirming they are in their
     * original (non-regional) form. Galarian birds NEVER normalize to "kanto".
     */
    static String normalizeFieldBirdForm(String species, String normalizedForm) {
        if (!KANTO_BIRDS.contains(species)) return normalizedForm;
        if (normalizedForm == null || normalizedForm.isEmpty() || normalizedForm.equals("normal") || normalizedForm.equals("kanto")) {
            return "kanto";
        }
        return normalizedForm;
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

    record ClaimPreparation(ClaimStatus status, Row row, PendingPayout payout, List<String> missingItems) {}

    ClaimPreparation prepareClaim(AtlasState state, String questId, boolean claimAllMode,
                                  java.util.function.Predicate<Identifier> itemRegistered) {
        if (!isLoaded() || state == null || questId == null) return new ClaimPreparation(ClaimStatus.NOT_FOUND, null, null, List.of());
        Row row = catalog.row(questId);
        if (row == null || row.reward() == null) return new ClaimPreparation(ClaimStatus.NOT_FOUND, null, null, List.of());
        Node node = index.node(questId);
        if (!node.separatePayout()) return new ClaimPreparation(ClaimStatus.LINKED_TO_CAMPAIGN, row, null, List.of());
        if (ftbQuestsLoaded && config.avoidDuplicateFtbPayouts && config.ftbManagedIds.contains(questId)) {
            return new ClaimPreparation(ClaimStatus.FTB_MANAGED, row, null, List.of());
        }
        if (state.claimed.contains(questId)) return new ClaimPreparation(ClaimStatus.ALREADY_CLAIMED, row, null, List.of());
        // Preserve already-earned completions even if the server later changed mode or removed an optional addon.
        if (!state.completed.contains(questId)) {
            return new ClaimPreparation(index.enabled(questId) ? ClaimStatus.NOT_COMPLETE : ClaimStatus.UNAVAILABLE, row, null, List.of());
        }

        Map<String, Integer> mergedItems = new TreeMap<>();
        List<String> missing = new ArrayList<>();
        for (var stack : row.reward().items()) {
            Identifier id = Identifier.tryParse(stack.item());
            if (id != null && itemRegistered.test(id)) {
                mergedItems.merge(stack.item(), stack.count(), Integer::sum);
            } else {
                missing.add(stack.item());
            }
        }
        for (var draw : row.reward().draws()) {
            if (claimAllMode && draw.excludeFromClaimAll()) continue;
            AtlasCatalog.Stack rolled = catalog.roll(draw, rng);
            Identifier id = Identifier.tryParse(rolled.item());
            if (id != null && itemRegistered.test(id)) {
                mergedItems.merge(rolled.item(), rolled.count(), Integer::sum);
            } else {
                missing.add(rolled.item());
            }
        }
        List<MilestoneItem> payoutItems = mergedItems.entrySet().stream()
            .filter(e -> e.getValue() > 0)
            .map(e -> new MilestoneItem(e.getKey(), e.getValue()))
            .toList();
        return new ClaimPreparation(ClaimStatus.OK, row, new PendingPayout(row.reward().cobbleDollars(), payoutItems), List.copyOf(missing));
    }

    static String payoutKey(String worldName, String questId) {
        String safeWorld = worldName == null ? "world" : worldName.replaceAll("[^a-zA-Z0-9._-]", "_");
        return "ATLAS/" + safeWorld + "/" + questId;
    }

    // -------------------------------------------------------------------------
    // Compact network view (preserves original catalog indices; Base64 bitsets)
    // -------------------------------------------------------------------------

    JsonObject compactView(AtlasState state) {
        return compactView(null, state, List.of());
    }

    JsonObject compactView(UUID playerId, AtlasState state, List<PartySlotView> liveParty) {
        JsonObject root = new JsonObject();
        root.addProperty("protocol", PROTOCOL_VERSION);
        if (!isLoaded()) {
            root.addProperty("loaded", false);
            return root;
        }
        root.addProperty("loaded", true);
        root.addProperty("hash", catalog.hash());
        root.addProperty("altEnabled", config.enableAlternativeExpeditions);

        List<Row> rows = catalog.orderedRows();
        List<String> tasks = catalog.orderedTaskIds();
        BitSet enabledBits = new BitSet(rows.size());
        BitSet fieldBits = new BitSet(rows.size());
        BitSet unverifiedBits = new BitSet(rows.size());
        BitSet completedBits = new BitSet(rows.size());
        BitSet claimedBits = new BitSet(rows.size());
        BitSet doneTaskBits = new BitSet(tasks.size());

        List<String> reasonDict = new ArrayList<>();
        Map<String, Integer> reasonIndex = new HashMap<>();
        JsonObject reasonMap = new JsonObject();
        JsonObject partialMap = new JsonObject();

        for (int i = 0; i < rows.size(); i++) {
            String id = rows.get(i).id();
            Route route = routesByNode.getOrDefault(id, Route.UNAVAILABLE);
            if (route == Route.ORIGINAL || route == Route.FIELD) {
                enabledBits.set(i);
                if (route == Route.FIELD) fieldBits.set(i);
            } else {
                if (route == Route.UNVERIFIED) unverifiedBits.set(i);
                String rawReason = disabledReasons.getOrDefault(id, "blocked_prerequisite");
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
                if (route == Route.FIELD && !state.completed.contains(id)) {
                    Entry entry = routeEntries.get(id);
                    if (entry != null) {
                        int amount = state.partialFor(fieldProgressKey(id), entry).amount(entry);
                        if (amount > 0) partialMap.addProperty(id, amount);
                    }
                }
            }
        }
        if (state != null) {
            for (int i = 0; i < tasks.size(); i++) {
                if (state.doneTasks.contains(tasks.get(i))) doneTaskBits.set(i);
            }
        }

        root.addProperty("enabled", encodeBits(enabledBits));
        root.addProperty("fieldRoutes", encodeBits(fieldBits));
        root.addProperty("unverifiedRoutes", encodeBits(unverifiedBits));
        root.addProperty("completed", encodeBits(completedBits));
        root.addProperty("claimed", encodeBits(claimedBits));
        root.addProperty("doneTasks", encodeBits(doneTaskBits));
        if (!partialMap.isEmpty()) root.add("partial", partialMap);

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

        if (chronicleManager != null) {
            ChronicleState cs = state == null ? new ChronicleState() : state.chronicles;
            if (cs == null) cs = new ChronicleState();
            root.add("chronicles", GSON.toJsonTree(chronicleManager.compactSnapshot(cs)));
        }
        if (echoesManager != null) {
            EchoesState es = state == null ? new EchoesState() : state.echoes;
            if (es == null) es = new EchoesState();
            root.add("echoes", GSON.toJsonTree(echoesManager.compactSnapshot(playerId, es, liveParty)));
        }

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

    static final class PartialRecord {
        int revision;
        String kind;
        String target;
        Set<String> species = new HashSet<>();
        List<Point> locations = new ArrayList<>();
        boolean encounter;

        Partial toPartial() {
            return new Partial(
                species == null ? Set.of() : species,
                locations == null ? List.of() : locations,
                encounter
            );
        }

        static PartialRecord from(int revision, Entry entry, Partial partial) {
            PartialRecord rec = new PartialRecord();
            rec.revision = revision;
            rec.kind = entry.kind();
            rec.target = entry.target();
            rec.species = new HashSet<>(partial.species());
            rec.locations = new ArrayList<>(partial.locations());
            rec.encounter = partial.encounter();
            return rec;
        }
    }

    static final class AtlasState {
        Set<String> completed = new HashSet<>();
        Set<String> doneTasks = new HashSet<>();
        Set<String> claimed = new HashSet<>();
        Map<String, PendingPayout> pendingRewards = new HashMap<>();
        Map<String, PartialRecord> fieldProgress = new HashMap<>();
        ChronicleState chronicles = new ChronicleState();
        EchoesState echoes = new EchoesState();

        void normalize() {
            if (completed == null) completed = new HashSet<>();
            if (doneTasks == null) doneTasks = new HashSet<>();
            if (claimed == null) claimed = new HashSet<>();
            if (pendingRewards == null) pendingRewards = new HashMap<>();
            if (fieldProgress == null) fieldProgress = new HashMap<>();
            if (chronicles == null) chronicles = new ChronicleState();
            chronicles.normalize();
            if (echoes == null) echoes = new EchoesState();
            echoes.normalize();
        }

        Partial partialFor(String key, Entry entry) {
            normalize();
            PartialRecord rec = fieldProgress.get(key);
            if (rec == null || rec.revision != ROUTE_REVISION
                || !entry.kind().equals(rec.kind) || !entry.target().equals(rec.target)) {
                return Partial.empty();
            }
            return rec.toPartial();
        }

        void putPartial(String key, Entry entry, Partial partial) {
            normalize();
            fieldProgress.put(key, PartialRecord.from(ROUTE_REVISION, entry, partial));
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
        boolean enableAlternativeExpeditions = false;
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

    private record SurveyAnchor(String dimension, int x, int z, long tick) {}
    private record TaskCheck(Capability capability, String reason) {}
    private record AltCheck(Capability capability, String reason) {}
    private record CapabilityCheck(AtlasRules.Index index, Map<String, String> appliedOverrides,
                                   Map<String, Route> routes, Map<String, String> reasons) {}
}
