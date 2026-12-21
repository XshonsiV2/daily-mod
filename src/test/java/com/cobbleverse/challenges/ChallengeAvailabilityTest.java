package com.cobbleverse.challenges;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.cobbleverse.challenges.ChallengeAvailability.Spawn;
import com.cobbleverse.challenges.ChallengeManager.Challenge;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

class ChallengeAvailabilityTest {
    private static final List<Spawn> SPAWNS = List.of(
        new Spawn("fox", Set.of("fire"), Set.of("plains", "forest")),
        new Spawn("fox", Set.of("fire"), Set.of("plains")),
        new Spawn("fox", Set.of("ice"), Set.of("mountain")),
        new Spawn("bird", Set.of("fire", "flying"), Set.of("mountain"))
    );

    @Test
    void requiresTheSameSpawnToMatchSpeciesTypeAndHabitat() {
        var stage = objective("catch", 3);
        stage.validatedFilters = Map.of("species", "fox", "pokemon_type", "fire", "biome", "mountain");
        assertFalse(ChallengeAvailability.supportsWild(stage, SPAWNS));
        stage.validatedFilters = Map.of("species", "fox", "pokemon_type", "ice", "biome", "mountain");
        assertTrue(ChallengeAvailability.supportsWild(stage, SPAWNS));
        stage.validatedFilters = Map.of("pokemon_type", "flying", "biome", "forest");
        assertFalse(ChallengeAvailability.supportsWild(stage, SPAWNS));
    }

    @Test
    void countsSpeciesOnceAcrossFormsAndRepeatedSpawnEntries() {
        for (String action : List.of("scan", "catch_unique", "defeat_unique", "catch", "defeat", "scan_entity")) {
            var stage = objective(action, 2);
            if (Set.of("catch", "defeat", "scan_entity").contains(action)) stage.distinct = "species";
            stage.validatedFilters = Map.of("pokemon_type", "fire");
            assertTrue(ChallengeAvailability.supportsWild(stage, SPAWNS));
            stage.validatedFilters = Map.of("pokemon_type", "ice");
            assertFalse(ChallengeAvailability.supportsWild(stage, SPAWNS));
            stage.validatedFilters = Map.of();
            stage.amount = 3;
            assertFalse(ChallengeAvailability.supportsWild(stage, SPAWNS));
        }
    }

    @Test
    void checksReachableTypesAndHabitatsAndAllowsRepeatableCaptureTraining() {
        var stage = objective("habitat_catch", 2);
        stage.validatedFilters = Map.of("pokemon_type", "fire");
        assertTrue(ChallengeAvailability.supportsWild(stage, SPAWNS));
        stage.validatedFilters = Map.of("pokemon_type", "ice");
        assertFalse(ChallengeAvailability.supportsWild(stage, SPAWNS));

        stage = objective("scan_entity", 3);
        stage.distinct = "pokemon_type";
        assertTrue(ChallengeAvailability.supportsWild(stage, SPAWNS));
        stage.validatedFilters = Map.of("biome", "forest");
        assertFalse(ChallengeAvailability.supportsWild(stage, SPAWNS));

        stage = objective("catch_train", 5);
        assertTrue(ChallengeAvailability.supportsWild(stage, SPAWNS.subList(0, 1)));
        assertFalse(ChallengeAvailability.supportsWild(stage, List.of()));
    }

    private static Challenge objective(String action, int amount) {
        var stage = new Challenge();
        stage.action = action;
        stage.amount = amount;
        return stage;
    }
}
