package com.cobbleverse.challenges.client;

import static org.junit.jupiter.api.Assertions.*;

import com.cobbleverse.challenges.client.ClientChallengeState.Snapshot;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

class ClientChallengeStateTest {
    @Test
    void pendingItemsAreNotClaimableAndDoNotAffectLegacyRows() {
        Snapshot data = Snapshot.read(JsonParser.parseString("""
            {"main":[{"id":"pending","amount":1,"progress":1,"claimed":true,"pending":true},
                     {"id":"legacy","amount":1,"progress":1,"claimed":true}]}
            """).getAsJsonObject());
        assertTrue(data.main().getFirst().pending());
        assertFalse(data.main().getFirst().ready());
        assertFalse(data.main().getLast().pending());
    }

    @Test
    void lockedCaptureIsNotClaimableUntilItsChapterOpens() {
        var root = JsonParser.parseString("""
            {"main":[{"id":"main_storm_2","chapter":"storm","optional":true,"locked":true,
             "amount":1,"progress":1,"requires":["main_storm_1"],"story":"wind","ending":"still"}]}
            """).getAsJsonObject();
        Snapshot data = Snapshot.read(root);
        var quest = data.main().getFirst();
        assertFalse(quest.ready());
        assertFalse(quest.finished());
        assertEquals("main",data.cycle("main"));
        assertEquals("storm",quest.details().chapter());
        assertEquals("main_storm_1",quest.details().requires().getFirst());
        root.getAsJsonArray("main").get(0).getAsJsonObject().addProperty("locked",false);
        assertTrue(Snapshot.read(root).main().getFirst().ready());
    }

    @Test
    void legacySnapshotsAndRotatingPinsRemainIndependentOfMainQuests() {
        var root = JsonParser.parseString("""
            {"dailyCycle":"2026-12-10","daily":[{"id":"a","amount":2,"progress":1}]}
            """).getAsJsonObject();
        Snapshot today = Snapshot.read(root);
        assertTrue(today.main().isEmpty());
        var quest = today.daily().getFirst();
        QuestHud.toggle("daily",quest);
        assertTrue(QuestHud.pinned(quest));
        root.addProperty("dailyCycle","2026-12-11");
        QuestHud.update(today,Snapshot.read(root));
        assertFalse(QuestHud.pinned(quest));
    }

    @Test
    void clientAtlasStateReadsCompactBitsetsAndOverridesSafely() {
        var catalog = ClientAtlasState.catalog();
        assertNotNull(catalog);
        assertEquals(294, catalog.quests().size());
        assertEquals(35, catalog.quests().stream().filter(q -> q.shiny()).count());

        var bad = ClientAtlasState.read(JsonParser.parseString("{\"loaded\":true,\"protocol\":99,\"hash\":\"deadbeef\"}"));
        assertFalse(bad.isAvailable());

        var validJson = JsonParser.parseString(String.format(
            "{\"loaded\":true,\"protocol\":1,\"hash\":\"%s\",\"enabled\":\"AQ==\",\"completed\":\"AQ==\",\"claimed\":\"\",\"doneTasks\":\"AQ==\",\"pending\":[],\"reasonDict\":[\"missing_structure:cobbleverse:legendary/moltres\"],\"reasons\":{\"0\":0},\"overrides\":{\"cv52_2d3bf583b8b93eda\":\"cobbleverse:legendary/moltres\"}}",
            catalog.hash()));
        var state = ClientAtlasState.read(validJson);
        assertTrue(state.isAvailable());
        String firstId = catalog.orderedRows().getFirst().id();
        assertTrue(state.isEnabled(firstId));
        assertTrue(state.isCompleted(firstId));
        var moltres = catalog.row("cv52_2d3bf583b8b93eda");
        assertEquals("cobbleverse:legendary/moltres", state.effectiveTarget(moltres, moltres.tasks().getFirst()));
    }
}
