package com.cobbleverse.challenges;

import static org.junit.jupiter.api.Assertions.*;

import com.cobbleverse.challenges.ChallengeManager.Challenge;
import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

class CampaignTest {
    private static final String ASSETS = "/assets/cobbleverse_challenges/";
    private static final String DAY = "2026-12-07";
    private final TrainerProgress trainer = new TrainerProgress();
    private final TrainerProgress.Config config = new TrainerProgress.Config();

    private JsonObject read(String name) throws IOException {
        try (var input = getClass().getResourceAsStream(ASSETS + name + ".json")) {
            assertNotNull(input);
            return JsonParser.parseString(new String(input.readAllBytes(), StandardCharsets.UTF_8)).getAsJsonObject();
        }
    }

    private List<Challenge> missions() throws IOException {
        return new ChallengeManager().parseCampaign(read("campaign"), List.of(), false);
    }

    @Test
    void campaignIsBilingualWithAllChapterBadgesAndBudget() throws IOException {
        var quests = missions();
        var en = read("lang/en_us");
        var es = read("lang/es_es");
        assertEquals(128, quests.size());
        assertEquals(56, quests.stream().filter(q -> !q.chapter.optional()).count());
        assertEquals(24, quests.stream().map(q -> q.chapter.id()).distinct().count());
        assertEquals(564400, quests.stream().mapToInt(q -> q.rewards.cobble_dollars).sum());
        for (var q : quests) {
            var chapter = q.chapter.id();
            assertNotNull(getClass().getResource(ASSETS + "textures/gui/chapters/" + chapter + ".png"));
            assertEquals(q.chapter.title(), en.get("chapter." + chapter + ".title").getAsString());
            assertTrue(es.has("chapter." + chapter + ".title"));
            String key = "challenge." + q.id + ".";
            for (var pair : Map.of("title", q.title, "description", q.description, "story", q.story, "ending", q.ending).entrySet()) {
                assertEquals(pair.getValue(), en.get(key + pair.getKey()).getAsString());
                assertFalse(es.get(key + pair.getKey()).getAsString().isBlank());
            }
            if (q.objectives != null) for (int i = 0; i < q.objectives.size(); i++) {
                assertTrue(en.has(key + "stage." + i) && es.has(key + "stage." + i), q.id);
            }
        }
    }

    @Test
    void allMissionsCanBeCompletedWithEventsWithoutAnyClaimsOrStreakBonuses() throws IOException {
        var quests = missions();
        var state = new Campaign.Progress();
        int index = 0;
        for (Challenge q : quests) {
            assertTrue(state.unlocked(q), q.id);
            for (var stage : q.stages()) {
                for (int i = 0; i < stage.amount && state.counts.getOrDefault(stage.id,0) < stage.amount; i++) {
                    String unique = "event-" + index++;
                    Map<String,Set<String>> facts = new HashMap<>();
                    stage.validatedFilters.forEach((k,v) -> facts.put(k, Set.of(v)));
                    facts.put("pokemon_uuid", Set.of(unique));
                    if (stage.distinct != null) facts.put(stage.distinct, Set.of(unique));
                    String action = stage.action;
                    if (action.equals("catch_train")) {
                        state.record(quests, "catch", 1, facts, unique);
                        action = "train";
                    }
                    int amount = action.equals("train_xp") || action.equals("train") ? stage.amount : 1;
                    state.record(quests, action, amount, facts, unique);
                    state.complete(quests, trainer, config, DAY);
                }
            }
            assertTrue(state.completed.contains(q.id), q.id);
            if (q.id.equals("main_master_7")) {
                assertEquals(1072, quests.stream().filter(m -> !m.chapter.optional() && state.completed.contains(m.id))
                    .mapToInt(m -> config.missionXp(m.difficulty)).sum());
            }
        }
        assertEquals(128, trainer.missions);
        assertEquals(2896, trainer.xp);
        assertEquals(0, trainer.streak + trainer.dailyBoards + trainer.weeklyBoards);
        assertTrue(state.claimed.isEmpty());
        assertFalse(state.complete(quests, trainer, config, "2027-01-01"));
    }

    @Test
    void earlyLegendaryCaptureWaitsForPrerequisitesAcrossSaveAndDoesNotCountTwice() throws IOException {
        var quests = missions();
        var progress = new Campaign.Progress();
        var legendary = Map.of("category", Set.of("legendary"), "species", Set.of("cobblemon:articuno"));
        assertFalse(progress.record(quests, "catch_unique", 1, Map.of(), "ordinary"));
        assertTrue(progress.record(quests, "catch_unique", 1, legendary, "cobblemon:articuno"));
        assertFalse(progress.complete(quests, trainer, config, DAY));
        var gson = new Gson();
        var restored = gson.fromJson(gson.toJson(progress), Campaign.Progress.class);
        assertFalse(restored.record(quests, "catch_unique", 1, legendary, "cobblemon:articuno"));
        assertEquals(1, restored.counts.get("main_legends_2"));
        restored.completed.add("main_companion_7");
        restored.completed.add("main_storm_1");
        assertTrue(restored.complete(quests, trainer, config, DAY));
        assertTrue(restored.completed.containsAll(Set.of("main_legends_1", "main_storm_2")));
        assertFalse(restored.completed.contains("main_storm_3"));
        assertEquals(56, trainer.xp);
    }

    @Test
    void partnerLevelsNeverPoolAndOneBattleOnlyCountsOnce() throws IOException {
        var challenge = missions().stream().filter(q -> q.id.equals("main_evolution_1")).findFirst().orElseThrow();
        var state = new Campaign.Progress();
        state.completed.addAll(challenge.requires);
        var quests = List.of(challenge);
        var a = Map.of("pokemon_uuid", Set.of("a"));
        var b = Map.of("pokemon_uuid", Set.of("b"));
        assertFalse(state.record(quests, "train", 8, a, "before"));
        assertTrue(state.record(quests,"catch",1,a,"a"));
        assertTrue(state.record(quests,"catch",1,b,"b"));
        assertTrue(state.record(quests,"train",2,a,"a/1"));
        assertFalse(state.record(quests,"train",2,a,"a/1"));
        assertTrue(state.record(quests,"train",2,b,"b/1"));
        assertEquals(2, state.counts.get(challenge.id));
        assertTrue(state.record(quests,"train",2,b,"b/2"));
        assertTrue(state.complete(quests,trainer,config,DAY));
        assertEquals(Map.of(challenge.id,4),state.counts);
    }

    @Test
    void oldStagesKeepTheirMeaningAndCreditLowerTargetsOnlyOnce() throws IOException {
        var old = new ChallengeManager().parseCampaign(read("campaign-v1"), List.of(), false);
        var next = missions();
        assertEquals(80, old.size());
        assertEquals(128, next.size());
        int reduced = 0;
        for (int i = 0; i < old.size(); i++) {
            var a = old.get(i);
            var b = next.get(i);
            assertEquals(a.id, b.id);
            assertEquals(a.requires, b.requires);
            assertEquals(a.difficulty, b.difficulty);
            assertEquals(a.rewards.cobble_dollars, b.rewards.cobble_dollars);
            assertEquals(a.stages().size(), b.stages().size());
            for (int j = 0; j < a.stages().size(); j++) {
                var first = a.stages().get(j);
                var second = b.stages().get(j);
                assertEquals(first.id, second.id);
                assertEquals(first.action, second.action);
                assertEquals(first.validatedFilters, second.validatedFilters);
                assertEquals(first.distinct, second.distinct);
                assertTrue(second.amount <= first.amount);
                if (second.amount < first.amount) reduced++;
            }
        }
        assertEquals(9, reduced);
        var quest = next.stream().filter(q -> q.id.equals("main_master_7")).findFirst().orElseThrow();
        var progress = new Campaign.Progress();
        progress.completed.addAll(quest.requires);
        for (var stage : quest.stages()) progress.counts.put(stage.id, stage.amount);
        assertTrue(progress.recount(next, trainer, config, DAY));
        assertTrue(progress.completed.contains(quest.id));
        assertFalse(progress.recount(next, trainer, config, DAY));
        assertEquals(1, trainer.missions);
        assertTrue(progress.claimed.isEmpty());
    }

    @Test
    void activeCacheFollowsCompletionReloadAndSerialization() throws IOException {
        var quests = missions();
        var progress = new Campaign.Progress();
        var first = progress.active(quests);
        assertSame(first, progress.active(quests));
        progress.completed.add("main_companion_1");
        assertNotSame(first, progress.active(quests));
        assertTrue(progress.active(quests).stream().anyMatch(q -> q.id.equals("main_companion_2")));
        var fresh = missions();
        assertSame(fresh.get(1), progress.active(fresh).getFirst());
        var gson = new Gson();
        assertFalse(gson.toJson(progress).contains("available"));
        assertEquals(progress.active(fresh), gson.fromJson(gson.toJson(progress), Campaign.Progress.class).active(fresh));
    }

    @Test
    void campaignUpgradeHandlesStockV1V2CustomEditsAndIdConflictsAtomically() throws IOException {
        var v1 = read("campaign-v1");
        var v2 = read("campaign-v2");
        var current = read("campaign");

        var fromV1 = Campaign.upgrade(v1, current, v1, v2);
        assertTrue(fromV1.changed());
        assertTrue(fromV1.conflicts().isEmpty());
        assertEquals(current, fromV1.campaign());
        assertFalse(Campaign.upgrade(fromV1.campaign(), current, v1, v2).changed());

        var fromV2 = Campaign.upgrade(v2, current, v1, v2);
        assertTrue(fromV2.changed());
        assertEquals(current, fromV2.campaign());

        // Custom world: edited reward amount on stock mission + colliding custom field_ink_01
        var custom = v2.deepCopy();
        custom.getAsJsonArray("chapters").get(0).getAsJsonObject()
            .getAsJsonArray("missions").get(0).getAsJsonObject()
            .getAsJsonObject("rewards").addProperty("cobble_dollars", 9999);
        var collision = JsonParser.parseString("""
            {"id":"custom_ch","title":"Custom","optional":true,"missions":[
              {"id":"field_ink_01","difficulty":"easy","weight":1,"requires":[],"action":"catch","amount":2,
               "title":"Custom Collision","description":"Custom","rewards":{"cobble_dollars":500,"rare_candy":0,"items":{}}}
            ]}""").getAsJsonObject();
        custom.getAsJsonArray("chapters").add(collision);

        var upgraded = Campaign.upgrade(custom, current, v1, v2);
        assertTrue(upgraded.changed());
        assertEquals(List.of("field_ink_01"), upgraded.conflicts());
        assertEquals(9999, upgraded.campaign().getAsJsonArray("chapters").get(0).getAsJsonObject()
            .getAsJsonArray("missions").get(0).getAsJsonObject()
            .getAsJsonObject("rewards").get("cobble_dollars").getAsInt());
        assertFalse(Campaign.upgrade(upgraded.campaign(), current, v1, v2).changed());
    }

    @Test
    void rejectsUnknownAndCircularDependencies() throws IOException {
        var root = read("campaign");
        var first = root.getAsJsonArray("chapters").get(0).getAsJsonObject().getAsJsonArray("missions").get(0).getAsJsonObject();
        first.getAsJsonArray("requires").add("main_companion_1");
        assertThrows(IOException.class, () -> new ChallengeManager().parseCampaign(root, List.of(), false));
    }
}
