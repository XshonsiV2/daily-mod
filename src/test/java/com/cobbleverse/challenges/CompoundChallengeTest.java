package com.cobbleverse.challenges;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

class CompoundChallengeTest {
    @Test
    void eachPartPersistsAndTheClaimRequiresAllParts() {
        var quest = node("survey", "scan", 2);
        quest.objectives = List.of(node("survey/0", "scan", 1), node("survey/1", "catch", 2));
        var progress = new HashMap<String, Integer>();
        var visited = new HashSet<String>();
        assertTrue(record(quest, progress, visited, "catch", "first"));
        assertFalse(record(quest, progress, visited, "catch", "first"));
        assertFalse(ChallengeRules.canClaim(progress.getOrDefault(quest.id, 0), quest.amount, false));

        var gson = new Gson();
        Map<String, Integer> restored = gson.fromJson(gson.toJson(progress), new TypeToken<HashMap<String, Integer>>() {});
        assertTrue(record(quest, restored, visited, "scan", "first"));
        assertEquals(1, restored.get(quest.id));
        assertTrue(record(quest, restored, visited, "catch", "second"));
        assertEquals(2, restored.get(quest.id));
        assertTrue(ChallengeRules.canClaim(restored.get(quest.id), quest.amount, false));
    }

    @Test
    void aDualTypeEventCanRegisterOnlyOneNewType() {
        var objective = node("types", "catch", 4);
        objective.distinct = "pokemon_type";
        var visited = new HashSet<String>();
        var facts = Map.of("pokemon_type", Set.of("grass", "poison"));
        assertEquals(1, ChallengeManager.gain(objective, facts, 1, "first", visited));
        assertEquals(0, ChallengeManager.gain(objective, facts, 1, "first", visited));
        assertEquals(1, ChallengeManager.gain(objective, facts, 1, "second", visited));
        assertEquals(0, ChallengeManager.gain(objective, facts, 1, "third", visited));
    }

    private static boolean record(ChallengeManager.Challenge quest, Map<String, Integer> progress,
                                  Set<String> visited, String action, String entity) {
        return ChallengeManager.updateProgress(List.of(quest), progress, Set.of(), action,
            objective -> ChallengeManager.gain(objective, Map.of(), 1, entity, visited));
    }

    private static ChallengeManager.Challenge node(String id, String action, int amount) {
        var quest = new ChallengeManager.Challenge();
        quest.id = id;
        quest.action = action;
        quest.amount = amount;
        return quest;
    }
}
