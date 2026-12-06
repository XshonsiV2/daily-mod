package com.cobbleverse.challenges;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.cobbleverse.challenges.ChallengeManager.Challenge;
import com.cobbleverse.challenges.ChallengeManager.ChallengePeriod;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

class ChallengeManagerTest {
    @Test
    void restoresPersistedObjectivesInOrderBeforeNextRotation() {
        Challenge first = objective("daily_001", "mine", null);
        Challenge second = objective("daily_002", "mine", "minecraft:stone");
        Challenge added = objective("daily_003", "mine", "minecraft:cobblestone");

        List<Challenge> restored = ChallengeManager.restoreSelection(List.of(second.id, first.id),
            List.of(first, second, added), List.of(first, second), ChallengePeriod.DAILY);

        assertEquals(List.of(second.id, first.id), ChallengeManager.challengeIds(restored));
        assertTrue(ChallengeManager.restoreSelection(List.of(), List.of(added), List.of(),
            ChallengePeriod.DAILY).isEmpty());
    }

    @Test
    void appliesEachEventOnceToGenericAndMatchingFilteredObjectives() {
        Challenge generic = objective("any", "catch", null);
        Challenge grass = objective("grass", "catch", "grass");
        Challenge fire = objective("fire", "catch", "fire");
        List<Challenge> board = List.of(generic, grass, fire);
        Map<String, Integer> progress = new HashMap<>();

        Set<String> dualType = Set.of("grass", "poison");
        assertTrue(ChallengeManager.updateProgress(board, progress, Set.of(), "catch",
            challenge -> challenge.matchesTarget(Map.of("pokemon_type", dualType)) ? 1 : 0));
        assertEquals(Map.of("any", 1, "grass", 1), progress);
        assertTrue(ChallengeManager.updateProgress(board, progress, Set.of(), "catch",
            challenge -> challenge.matchesTarget(Map.of()) ? 1 : 0));
        assertEquals(Map.of("any", 2, "grass", 1), progress);
    }

    @Test
    void countsOneVisitPerRegionAndOnePerMatchingBiomeWithinIt() {
        Challenge generic = objective("any", "explore", null);
        Challenge forest = objective("forest", "explore", "minecraft:forest");
        Challenge plains = objective("plains", "explore", "minecraft:plains");
        List<Challenge> board = List.of(generic, forest, plains);
        Map<String, Integer> progress = new HashMap<>();
        Set<String> visited = new HashSet<>();
        String region = "minecraft:overworld:0:0";

        assertTrue(ChallengeManager.updateExploration(board, progress, Set.of(), visited, region, "minecraft:forest"));
        assertFalse(ChallengeManager.updateExploration(board, progress, Set.of(), visited, region, "minecraft:forest"));
        assertTrue(ChallengeManager.updateExploration(board, progress, Set.of(), visited, region, "minecraft:plains"));
        assertEquals(Map.of("any", 1, "forest", 1, "plains", 1), progress);
    }

    @Test
    void rotationKeepsTradingOptionalAndBonusRequiresOnlyCoreSlots() {
        Challenge catchPokemon = objective("catch", "catch", null);
        catchPokemon.rotation_slot = 1;
        Challenge defeat = objective("defeat", "defeat", null);
        defeat.rotation_slot = 2;
        Challenge trade = objective("trade", "trade", null);
        var selected = ChallengeManager.select(List.of(defeat, trade, catchPokemon), ChallengePeriod.DAILY, "2026-12-05");

        assertEquals(List.of("catch", "defeat", "trade"), ChallengeManager.challengeIds(selected));
        assertFalse(ChallengeManager.boardCompleted(selected, Map.of("catch", 3, "trade", 3)));
        assertTrue(ChallengeManager.boardCompleted(selected, Map.of("catch", 3, "defeat", 3)));
        assertFalse(ChallengeManager.boardCompleted(List.of(trade), Map.of("trade", 3)));
    }

    @Test
    void restoresRetiredDefinitionsWithoutPickingReplacementIds() {
        Challenge retired = objective("legacy", "mine", null);
        Challenge current = objective("journey", "catch", null);
        assertEquals(List.of(retired), ChallengeManager.restoreSelection(List.of("legacy", "missing"),
            List.of(current), List.of(retired), ChallengePeriod.DAILY));
    }

    private static Challenge objective(String id, String action, String filterValue) {
        Challenge objective = new Challenge();
        objective.id = id;
        objective.period = ChallengePeriod.DAILY;
        objective.action = action;
        objective.amount = 3;
        objective.weight = 1;
        objective.filterValue = filterValue;
        if (filterValue != null && action.equals("catch")) {
            objective.validatedFilters = Map.of("pokemon_type", filterValue);
        }
        return objective;
    }
}
