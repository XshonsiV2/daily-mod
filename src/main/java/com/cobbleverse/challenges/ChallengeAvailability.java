package com.cobbleverse.challenges;

import com.cobblemon.mod.common.api.pokemon.PokemonSpecies;
import com.cobblemon.mod.common.api.spawning.CobblemonSpawnPools;
import com.cobblemon.mod.common.api.spawning.condition.SpawningCondition;
import com.cobblemon.mod.common.api.spawning.detail.PokemonSpawnDetail;
import com.cobblemon.mod.common.item.PokeBallItem;
import com.cobbleverse.challenges.ChallengeManager.Challenge;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import net.minecraft.recipe.RecipeType;
import net.minecraft.registry.Registries;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.Identifier;

final class ChallengeAvailability {
    private static final Set<String> WILD_ACTIONS = Set.of("catch", "catch_unique", "habitat_catch",
        "defeat", "defeat_unique", "scan", "scan_entity");
    private static final Set<String> OPTIONAL_CAPABILITIES = Set.of("battle", "hatch", "heal", "breed");

    private final Set<String> wildSpecies = new HashSet<>();
    private final Set<String> wildTypes = new HashSet<>();
    private final Set<String> craftable = new HashSet<>();
    private final Set<String> biomes = new HashSet<>();
    private boolean hasCraftableBall;

    ChallengeAvailability(MinecraftServer server) {
        List<ServerWorld> worlds = new java.util.ArrayList<>();
        for (ServerWorld world : server.getWorlds()) {
            worlds.add(world);
            world.getChunkManager().getChunkGenerator().getBiomeSource().getBiomes().forEach(biome ->
                biome.getKey().ifPresent(key -> biomes.add(key.getValue().toString())));
        }

        for (var detail : CobblemonSpawnPools.INSTANCE.getWORLD_SPAWN_POOL().getDetails()) {
            if (!(detail instanceof PokemonSpawnDetail pokemon) || detail.getWeight() <= 0 || !detail.isValid()) continue;
            var conditions = detail.getConditions();
            boolean reachable = conditions == null || conditions.isEmpty()
                || conditions.stream().anyMatch(condition -> worlds.stream().anyMatch(world -> availableIn(condition, world)));
            if (!reachable) continue;
            String speciesName = pokemon.getPokemon().getSpecies();
            Identifier id = speciesName == null ? null : Identifier.tryParse(speciesName.contains(":") ? speciesName : "cobblemon:" + speciesName);
            var species = id == null ? null : PokemonSpecies.getByIdentifier(id);
            if (species == null || !species.getImplemented()) continue;
            wildSpecies.add(species.getResourceIdentifier().toString());
            species.getTypes().forEach(type -> wildTypes.add(type.getName().toLowerCase(Locale.ROOT)));
            species.getForms().forEach(form ->
                form.getTypes().forEach(type -> wildTypes.add(type.getName().toLowerCase(Locale.ROOT))));
        }
        for (var entry : server.getRecipeManager().values()) {
            var recipe = entry.value();
            if (recipe.getType() != RecipeType.CRAFTING) continue;
            var result = recipe.getResult(server.getRegistryManager());
            if (!result.isEmpty()) {
                craftable.add(Registries.ITEM.getId(result.getItem()).toString());
                hasCraftableBall |= result.getItem() instanceof PokeBallItem;
            }
        }
    }

    private static boolean availableIn(SpawningCondition<?> condition, ServerWorld world) {
        var dimensions = condition.getDimensions();
        if (dimensions != null && !dimensions.isEmpty() && !dimensions.contains(world.getRegistryKey().getValue())) return false;
        var conditions = condition.getBiomes();
        return conditions == null || conditions.isEmpty() || world.getChunkManager().getChunkGenerator().getBiomeSource()
            .getBiomes().stream().anyMatch(biome -> conditions.stream().anyMatch(filter -> filter.fits(biome)));
    }

    boolean canOffer(Challenge challenge) {
        return challenge.stages().stream().allMatch(this::canDo);
    }

    private boolean canDo(Challenge stage) {
        if (OPTIONAL_CAPABILITIES.contains(stage.action)) return false;
        String species = stage.validatedFilters.get("species");
        String type = stage.validatedFilters.get("pokemon_type");
        String biome = stage.validatedFilters.get("biome");
        String item = stage.validatedFilters.get("item");
        String ball = stage.validatedFilters.get("ball");
        String source = stage.validatedFilters.get("source_species");
        if (source != null && !wildSpecies.contains(source)) return false;
        if (biome != null && !biomes.contains(biome)) return false;
        if (WILD_ACTIONS.contains(stage.action)
            && ((species != null && !wildSpecies.contains(species)) || (type != null && !wildTypes.contains(type)))) return false;
        if (ball != null && !craftable.contains(ball)) return false;
        if (stage.action.equals("craft_ball")) return item != null ? craftable.contains(item) : hasCraftableBall;
        if (stage.action.equals("craft") && item != null) return craftable.contains(item);
        return true;
    }
}
