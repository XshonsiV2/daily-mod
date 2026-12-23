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
}
