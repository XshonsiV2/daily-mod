package com.cobbleverse.challenges.client;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class QuestHudConfigTest {

    @AfterEach
    void resetHudState() {
        QuestHud.loadConfig(null);
    }

    @Test
    void loadsDefaultsWhenConfigMissingOrMalformed(@TempDir Path dir) throws Exception {
        Path missing = dir.resolve("client.json");
        assertEquals(QuestHudConfig.Settings.DEFAULT, QuestHudConfig.load(missing));

        Path malformed = dir.resolve("broken.json");
        Files.writeString(malformed, "{ not valid json", StandardCharsets.UTF_8);
        assertEquals(QuestHudConfig.Settings.DEFAULT, QuestHudConfig.load(malformed));

        Path badCorner = dir.resolve("bad_corner.json");
        Files.writeString(badCorner, "{\"hudVisible\":false,\"hudPosition\":\"CENTER\"}", StandardCharsets.UTF_8);
        QuestHudConfig.Settings parsed = QuestHudConfig.load(badCorner);
        assertFalse(parsed.hudVisible());
        assertEquals(QuestHud.Corner.TOP_RIGHT, parsed.hudPosition());
    }

    @Test
    void cyclingHudPlacementPersistsVisibilityAndCornerAcrossReloads(@TempDir Path dir) {
        Path cfg = dir.resolve("cobbleverse_challenges/client.json");
        QuestHud.loadConfig(cfg);
        assertTrue(QuestHud.isHudVisible());
        assertEquals(QuestHud.Corner.TOP_RIGHT, QuestHud.corner());

        // TR -> TL -> BR -> BL -> OFF -> TR
        QuestHud.cycleHudPlacement();
        assertEquals(QuestHud.Corner.TOP_LEFT, QuestHudConfig.load(cfg).hudPosition());
        assertTrue(QuestHudConfig.load(cfg).hudVisible());

        QuestHud.cycleHudPlacement();
        assertEquals(QuestHud.Corner.BOTTOM_RIGHT, QuestHudConfig.load(cfg).hudPosition());

        QuestHud.cycleHudPlacement();
        assertEquals(QuestHud.Corner.BOTTOM_LEFT, QuestHudConfig.load(cfg).hudPosition());

        QuestHud.cycleHudPlacement();
        assertFalse(QuestHudConfig.load(cfg).hudVisible());

        // Simulate client restart into fresh memory state
        QuestHud.loadConfig(null);
        assertTrue(QuestHud.isHudVisible());
        assertEquals(QuestHud.Corner.TOP_RIGHT, QuestHud.corner());

        QuestHud.loadConfig(cfg);
        assertFalse(QuestHud.isHudVisible());
        assertEquals(QuestHud.Corner.BOTTOM_LEFT, QuestHud.corner());

        QuestHud.cycleHudPlacement();
        assertTrue(QuestHud.isHudVisible());
        assertEquals(QuestHud.Corner.TOP_RIGHT, QuestHud.corner());
        assertTrue(QuestHudConfig.load(cfg).hudVisible());
        assertEquals(QuestHud.Corner.TOP_RIGHT, QuestHudConfig.load(cfg).hudPosition());
    }
}
