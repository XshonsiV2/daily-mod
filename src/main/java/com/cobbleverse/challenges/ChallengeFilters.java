package com.cobbleverse.challenges;

import com.google.gson.JsonObject;
import java.io.IOException;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.BiPredicate;
import net.minecraft.util.Identifier;

final class ChallengeFilters {
    private static final Set<String> POKEMON_TYPES = Set.of(
        "normal", "fire", "water", "electric", "grass", "ice", "fighting", "poison", "ground",
        "flying", "psychic", "bug", "rock", "ghost", "dragon", "dark", "steel", "fairy"
    );
    private static final Set<String> DISTINCT_SPECIES = Set.of("catch_unique", "defeat_unique", "scan");
    private static final Set<String> SPECIES_FILTERS = Set.of("pokemon_type", "species");
    private static final Set<String> HABITAT_FILTERS = Set.of("pokemon_type", "species", "biome");

    private ChallengeFilters() {
    }

    static Map<String, String> validate(String action, int amount, JsonObject filters,
                                        BiPredicate<String, Identifier> registered) throws IOException {
        if (filters == null) return Map.of();
        Set<String> keys = switch (action) {
            case "catch", "catch_unique" -> Set.of("pokemon_type", "species", "biome", "ball", "category");
            case "scan", "scan_entity" -> HABITAT_FILTERS;
            case "defeat", "defeat_unique", "habitat_catch", "train", "train_xp", "hatch" -> SPECIES_FILTERS;
            case "evolve" -> Set.of("species", "source_species", "pokemon_type");
            case "berry", "berry_yield" -> Set.of("berry");
            case "apricorn" -> Set.of("apricorn");
            case "mine" -> Set.of("block");
            case "craft", "craft_ball" -> Set.of("item");
            case "explore" -> Set.of("biome");
            default -> Set.of();
        };
        if (filters.size() == 0 || !keys.containsAll(filters.keySet())) {
            throw new IOException("Unsupported filters for " + action);
        }
        if (amount > 1 && DISTINCT_SPECIES.contains(action) && filters.has("species")) {
            throw new IOException("A fixed species satisfies only one distinct-species observation");
        }

        Map<String, String> result = new HashMap<>();
        for (var entry : filters.entrySet()) {
            String key = entry.getKey();
            var value = entry.getValue();
            if (!value.isJsonPrimitive() || !value.getAsJsonPrimitive().isString()) {
                throw new IOException("Expected a string for " + key);
            }
            String target = value.getAsString();
            if (key.equals("category")) {
                if (!target.equals("legendary")) throw new IOException("Unsupported capture category " + target);
            } else if (key.equals("pokemon_type")) {
                target = target.toLowerCase(Locale.ROOT);
                if (target.startsWith("cobblemon:")) target = target.substring("cobblemon:".length());
                if (!POKEMON_TYPES.contains(target)) throw new IOException("Unknown Pokémon type " + target);
            } else {
                Identifier id = Identifier.tryParse(target);
                if (id == null || !registered.test(key, id)) throw new IOException("Unknown " + key + " " + target);
                target = id.toString();
            }
            result.put(key, target);
        }
        return Map.copyOf(result);
    }

    static void validateDistinct(String action, String distinct, int amount, Map<String, String> filters) throws IOException {
        if (distinct == null) return;
        Set<String> keys = switch (action) {
            case "catch" -> Set.of("pokemon_type", "ball", "species");
            case "defeat", "scan_entity" -> Set.of("pokemon_type", "species");
            case "train", "train_xp", "evolve" -> Set.of("pokemon_uuid");
            case "berry" -> Set.of("berry");
            case "apricorn" -> Set.of("apricorn");
            case "craft_ball" -> Set.of("item");
            default -> Set.of();
        };
        if (!keys.contains(distinct) || (amount > 1 && filters.containsKey(distinct))) {
            throw new IOException("Unsupported distinct counter for " + action);
        }
    }
}
