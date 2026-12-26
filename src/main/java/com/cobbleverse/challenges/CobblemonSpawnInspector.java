package com.cobbleverse.challenges;

import com.cobblemon.mod.common.api.conditional.RegistryLikeCondition;
import com.cobblemon.mod.common.api.conditional.RegistryLikeIdentifierCondition;
import com.cobblemon.mod.common.api.conditional.RegistryLikeTagCondition;
import com.cobblemon.mod.common.api.pokemon.PokemonSpecies;
import com.cobblemon.mod.common.api.spawning.CobblemonSpawnPools;
import com.cobblemon.mod.common.api.spawning.TimeRange;
import com.cobblemon.mod.common.api.spawning.condition.SpawningCondition;
import com.cobblemon.mod.common.api.spawning.detail.PokemonSpawnDetail;
import com.cobblemon.mod.common.api.spawning.detail.SpawnDetail;
import com.cobblemon.mod.common.pokemon.Species;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import net.minecraft.registry.Registry;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.Identifier;
import net.minecraft.world.biome.Biome;

/**
 * Inspects Cobblemon 1.8.4's live WORLD_SPAWN_POOL and active server biome registry to collect
 * naturally spawning, non-legendary, non-mythical Pokémon with real biome & time-of-day hints.
 */
final class CobblemonSpawnInspector {
    private CobblemonSpawnInspector() {}

    static List<PokemonOfTheDay.SpawnCandidate> collectCandidates(MinecraftServer server) {
        if (server == null) return List.of();
        try {
            var pool = CobblemonSpawnPools.WORLD_SPAWN_POOL;
            if (pool == null) return List.of();
            Registry<Biome> biomeRegistry = server.getRegistryManager().get(RegistryKeys.BIOME);
            List<PokemonOfTheDay.RawSpawnEntry> raw = new ArrayList<>();
            Map<String, TimeRange> namedRanges = TimeRange.Companion.getTimeRanges();

            for (SpawnDetail detail : pool.getDetails()) {
                if (!(detail instanceof PokemonSpawnDetail pokemonDetail)) continue;
                if (detail.getWeight() <= 0f) continue;
                if (!detail.isModDependencySatisfied()) continue;

                String speciesRaw = pokemonDetail.getPokemon() == null ? null : pokemonDetail.getPokemon().getSpecies();
                if (speciesRaw == null || speciesRaw.isBlank()) continue;
                Species species = resolveSpecies(speciesRaw);
                if (species == null || !species.getImplemented()) continue;
                if (isLegendaryOrMythical(species)) continue;

                String speciesId = species.getResourceIdentifier().toString();
                List<SpawningCondition<?>> conditions = detail.getConditions();
                if (conditions == null || conditions.isEmpty()) {
                    raw.add(new PokemonOfTheDay.RawSpawnEntry(speciesId, false, Set.of("#cobblemon:is_overworld"), "any"));
                    continue;
                }
                for (SpawningCondition<?> cond : conditions) {
                    if (cond == null) continue;
                    Set<String> validBiomes = extractValidBiomes(cond.getBiomes(), biomeRegistry);
                    if (cond.getBiomes() != null && !cond.getBiomes().isEmpty() && validBiomes.isEmpty()) {
                        // Biomes in this condition belong to uninstalled mods (e.g. Aether / Bumblezone); skip!
                        continue;
                    }
                    String timeKey = classifyTimeRange(cond.getTimeRange(), namedRanges);
                    raw.add(new PokemonOfTheDay.RawSpawnEntry(speciesId, false, validBiomes, timeKey));
                }
            }
            return PokemonOfTheDay.aggregateCandidates(raw);
        } catch (Throwable exception) {
            CobbleverseChallenges.LOGGER.warn("Could not inspect Cobblemon WORLD_SPAWN_POOL for Pokémon of the Day.", exception);
            return List.of();
        }
    }

    private static Species resolveSpecies(String raw) {
        String cleaned = raw.trim().toLowerCase(Locale.ROOT);
        Identifier id = cleaned.contains(":") ? Identifier.tryParse(cleaned) : null;
        if (id != null) {
            Species byId = PokemonSpecies.getByIdentifier(id);
            if (byId != null) return byId;
        }
        return PokemonSpecies.getByName(cleaned.contains(":") ? cleaned.substring(cleaned.indexOf(':') + 1) : cleaned);
    }

    private static boolean isLegendaryOrMythical(Species species) {
        if (species == null || species.getLabels() == null) return false;
        for (String label : species.getLabels()) {
            if (label == null) continue;
            String norm = label.toLowerCase(Locale.ROOT);
            if (norm.equals("legendary") || norm.equals("mythical")) return true;
        }
        return false;
    }

    private static Set<String> extractValidBiomes(Set<RegistryLikeCondition<Biome>> conditions,
                                                  Registry<Biome> biomeRegistry) {
        Set<String> valid = new LinkedHashSet<>();
        if (conditions == null || conditions.isEmpty()) return valid;
        for (RegistryLikeCondition<Biome> cond : conditions) {
            if (cond instanceof RegistryLikeTagCondition<Biome> tagCond) {
                var tag = tagCond.getTag();
                if (tag != null && biomeRegistry != null && biomeRegistry.getEntryList(tag).map(l -> l.size() > 0).orElse(false)) {
                    valid.add("#" + tag.id());
                }
            } else if (cond instanceof RegistryLikeIdentifierCondition<Biome> idCond) {
                Identifier id = idCond.getIdentifier();
                if (id != null && biomeRegistry != null && biomeRegistry.containsId(id)) {
                    valid.add(id.toString());
                }
            }
        }
        return valid;
    }

    private static String classifyTimeRange(TimeRange range, Map<String, TimeRange> namedRanges) {
        if (range == null || range.getRanges() == null || range.getRanges().isEmpty()) return "any";
        if (namedRanges != null) {
            for (var entry : namedRanges.entrySet()) {
                if (entry.getValue() != null && range.getRanges().equals(entry.getValue().getRanges())) {
                    return entry.getKey().toLowerCase(Locale.ROOT);
                }
            }
        }
        // Fallback tick-window classification if a custom datapack defines raw tick intervals
        boolean hasDay = false;
        boolean hasNight = false;
        boolean hasDawn = false;
        boolean hasDusk = false;
        for (var r : range.getRanges()) {
            int first = r.getFirst();
            int last = r.getLast();
            if (overlaps(first, last, 0, 12_000)) hasDay = true;
            if (overlaps(first, last, 13_000, 22_500)) hasNight = true;
            if (overlaps(first, last, 22_500, 24_000)) hasDawn = true;
            if (overlaps(first, last, 12_000, 13_000)) hasDusk = true;
        }
        if (hasDay && hasNight) return "any";
        if (hasDay) return "day";
        if (hasNight) return "night";
        if (hasDawn && hasDusk) return "twilight";
        if (hasDawn) return "dawn";
        if (hasDusk) return "dusk";
        return "any";
    }

    private static boolean overlaps(int a1, int a2, int b1, int b2) {
        return a1 <= b2 && b1 <= a2;
    }
}
