package com.cobbleverse.challenges;

import com.cobblemon.mod.common.api.pokemon.PokemonSpecies;
import com.cobblemon.mod.common.api.spawning.CobblemonSpawnPools;
import com.cobblemon.mod.common.api.spawning.condition.SpawningCondition;
import com.cobblemon.mod.common.api.spawning.detail.PokemonSpawnDetail;
import com.cobblemon.mod.common.item.PokeBallItem;
import com.cobbleverse.challenges.ChallengeManager.Challenge;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import net.minecraft.recipe.RecipeType;
import net.minecraft.registry.Registries;
import net.minecraft.registry.entry.RegistryEntry;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.Identifier;
import net.minecraft.world.biome.Biome;

final class ChallengeAvailability {
    private static final Set<String> WILD_ACTIONS = Set.of("catch", "catch_unique", "habitat_catch",
        "catch_train", "defeat", "defeat_unique", "wild_battle", "scan", "scan_entity");
    private static final Set<String> UNIQUE_SPECIES = Set.of("catch_unique", "defeat_unique", "scan");
    private static final Set<String> OPTIONAL_CAPABILITIES = Set.of("battle", "hatch", "heal", "breed");

    private final List<Spawn> spawns = new ArrayList<>();
    private final Set<String> craftable = new HashSet<>();
    private final Set<String> craftableBalls = new HashSet<>();
    private final Set<String> biomes = new HashSet<>();

    ChallengeAvailability(MinecraftServer server) {
        List<ServerWorld> worlds = new ArrayList<>();
        for (ServerWorld world : server.getWorlds()) {
            worlds.add(world);
            world.getChunkManager().getChunkGenerator().getBiomeSource().getBiomes().forEach(biome ->
                biome.getKey().ifPresent(key -> biomes.add(key.getValue().toString())));
        }

        for (var detail : CobblemonSpawnPools.INSTANCE.getWORLD_SPAWN_POOL().getDetails()) {
            if (!(detail instanceof PokemonSpawnDetail pokemon) || detail.getWeight() <= 0 || !detail.isValid()) continue;
            var properties = pokemon.getPokemon();
            String speciesName = properties.getSpecies();
            Identifier id = speciesName == null ? null : Identifier.tryParse(speciesName.contains(":") ? speciesName : "cobblemon:" + speciesName);
            var species = id == null ? null : PokemonSpecies.getByIdentifier(id);
            if (species == null || !species.getImplemented()) continue;
            Set<String> habitats = new HashSet<>();
            var conditions = detail.getConditions();
            for (ServerWorld world : worlds) {
                for (var biome : world.getChunkManager().getChunkGenerator().getBiomeSource().getBiomes()) {
                    var key = biome.getKey().orElse(null);
                    if (key == null) continue;
                    // Cobblemon's server-load biome cache includes composite conditions when populated.
                    if (!detail.getValidBiomes().isEmpty() && !detail.getValidBiomes().contains(key.getValue())) continue;
                    if (conditions == null || conditions.isEmpty()
                        || conditions.stream().anyMatch(condition -> availableIn(condition, world, biome))) {
                        habitats.add(key.getValue().toString());
                    }
                }
            }
            if (habitats.isEmpty()) continue;
            var form = properties.getForm() == null ? species.getForm(properties.getAspects())
                : species.getFormByName(properties.getForm());
            Set<String> types = new HashSet<>();
            form.getTypes().forEach(type -> types.add(type.getName().toLowerCase(Locale.ROOT)));
            spawns.add(new Spawn(species.getResourceIdentifier().toString(), types, habitats));
        }
        for (var entry : server.getRecipeManager().values()) {
            var recipe = entry.value();
            if (recipe.getType() != RecipeType.CRAFTING) continue;
            var result = recipe.getResult(server.getRegistryManager());
            if (!result.isEmpty()) {
                String item = Registries.ITEM.getId(result.getItem()).toString();
                craftable.add(item);
                if (result.getItem() instanceof PokeBallItem) craftableBalls.add(item);
            }
        }
    }

    private static boolean availableIn(SpawningCondition<?> condition, ServerWorld world, RegistryEntry<Biome> biome) {
        var dimensions = condition.getDimensions();
        if (dimensions != null && !dimensions.isEmpty() && !dimensions.contains(world.getRegistryKey().getValue())) return false;
        var conditions = condition.getBiomes();
        return conditions == null || conditions.isEmpty() || conditions.stream().anyMatch(filter -> filter.fits(biome));
    }

    boolean canOffer(Challenge challenge) {
        return challenge.stages().stream().allMatch(this::canDo);
    }

    private boolean canDo(Challenge stage) {
        if (OPTIONAL_CAPABILITIES.contains(stage.action)) return false;
        String biome = stage.validatedFilters.get("biome");
        String item = stage.validatedFilters.get("item");
        String ball = stage.validatedFilters.get("ball");
        String source = stage.validatedFilters.get("source_species");
        if (source != null && spawns.stream().noneMatch(spawn -> source.equals(spawn.species))) return false;
        if (biome != null && !biomes.contains(biome)) return false;
        if (ball != null && !craftableBalls.contains(ball)) return false;
        if ("ball".equals(stage.distinct) && craftableBalls.size() < stage.amount) return false;
        if (WILD_ACTIONS.contains(stage.action)) return supportsWild(stage, spawns);
        if (stage.action.equals("craft_ball")) {
            if ("item".equals(stage.distinct) && craftableBalls.size() < stage.amount) return false;
            return item != null ? craftableBalls.contains(item) : !craftableBalls.isEmpty();
        }
        if (stage.action.equals("craft") && item != null) return craftable.contains(item);
        return true;
    }

    // Match every predicate against the same spawn. A species can have multiple forms and habitats.
    static boolean supportsWild(Challenge stage, List<Spawn> spawns) {
        String species = stage.validatedFilters.get("species");
        String type = stage.validatedFilters.get("pokemon_type");
        String biome = stage.validatedFilters.get("biome");
        boolean countSpecies = UNIQUE_SPECIES.contains(stage.action) || "species".equals(stage.distinct);
        Set<String> seen = new HashSet<>();
        for (Spawn spawn : spawns) {
            if (species != null && !species.equals(spawn.species)) continue;
            if (type != null && !spawn.types.contains(type)) continue;
            if (biome != null && !spawn.habitats.contains(biome)) continue;
            if (countSpecies) seen.add(spawn.species);
            else if ("pokemon_type".equals(stage.distinct)) seen.addAll(spawn.types);
            else if (stage.action.equals("habitat_catch")) seen.addAll(spawn.habitats);
            else return true;
            if (seen.size() >= stage.amount) return true;
        }
        return false;
    }

    record Spawn(String species, Set<String> types, Set<String> habitats) {}
}
