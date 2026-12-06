package com.cobbleverse.challenges;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.google.gson.JsonParser;
import java.io.IOException;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

class ChallengeFiltersTest {
    @Test
    void matchesEveryFieldAndCreditsASpeciesOnlyOncePerObjective() throws Exception {
        var challenge = new ChallengeManager.Challenge();
        challenge.id = "forest_survey";
        challenge.action = "catch_unique";
        challenge.filters = JsonParser.parseString("""
            {"pokemon_type":"Grass","biome":"minecraft:forest"}
            """).getAsJsonObject();
        challenge.validatedFilters = ChallengeFilters.validate(challenge.action, 4, challenge.filters, (key, id) -> true);
        assertEquals(Map.of("pokemon_type", "grass", "biome", "minecraft:forest"), challenge.validatedFilters);
        var visited = new HashSet<String>();
        var forest = Map.of("pokemon_type", Set.of("grass", "poison"), "biome", Set.of("minecraft:forest"));
        var plains = Map.of("pokemon_type", Set.of("grass"), "biome", Set.of("minecraft:plains"));
        assertEquals(0, ChallengeManager.gain(challenge, plains, 1, "cobblemon:oddish", visited));
        assertEquals(1, ChallengeManager.gain(challenge, forest, 1, "cobblemon:oddish", visited));
        assertEquals(0, ChallengeManager.gain(challenge, forest, 1, "cobblemon:oddish", visited));
        assertEquals(1, ChallengeManager.gain(challenge, forest, 1, "cobblemon:bulbasaur", visited));
    }

    @Test
    void validatesEvolutionAndHarvestIdentifiersInTheCorrectRegistries() throws Exception {
        var evolution = JsonParser.parseString("""
            {"source_species":"cobblemon:eevee","species":"cobblemon:vaporeon"}
            """).getAsJsonObject();
        var valid = Set.of("source_species/cobblemon:eevee", "species/cobblemon:vaporeon", "berry/cobblemon:oran_berry");
        assertEquals(2, ChallengeFilters.validate("evolve", 2, evolution, (key, id) -> valid.contains(key + "/" + id)).size());
        assertThrows(IOException.class, () -> ChallengeFilters.validate("train", 2, evolution, (key, id) -> true));
        var berry = JsonParser.parseString("""
            {"berry":"cobblemon:oran_berry"}
            """).getAsJsonObject();
        assertEquals(Map.of("berry", "cobblemon:oran_berry"),
            ChallengeFilters.validate("berry", 2, berry, (key, id) -> valid.contains(key + "/" + id)));
        assertThrows(IOException.class, () -> ChallengeFilters.validate("berry", 2, berry, (key, id) -> false));
    }

    @Test
    void disallowsAQuotaOfSeveralDistinctSpeciesWithOneFixedSpecies() {
        var filters = JsonParser.parseString("""
            {"species":"cobblemon:eevee"}
            """).getAsJsonObject();
        for (String action : Set.of("catch_unique", "defeat_unique", "scan")) {
            assertThrows(IOException.class, () -> ChallengeFilters.validate(action, 2, filters, (key, id) -> true));
        }
    }
}
