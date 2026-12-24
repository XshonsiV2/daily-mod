package com.cobbleverse.challenges;

import static org.junit.jupiter.api.Assertions.*;

import com.cobbleverse.challenges.echoes140.EchoesCatalog;
import com.cobbleverse.challenges.echoes140.EchoesManager;
import com.cobbleverse.challenges.echoes140.EchoesManager.EchoesState;
import com.cobbleverse.challenges.echoes140.EchoesManager.FieldEvent;
import com.cobbleverse.challenges.echoes140.EchoesManager.PartySlotView;
import com.google.gson.Gson;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import org.junit.jupiter.api.Test;

/**
 * Pure JUnit 5 verification suite for Daily Quest 1.4.0 — Echoes of the Atlas.
 * Zero Minecraft runtime, zero Fabric GameTests, completely offline and deterministic.
 */
final class Echoes140Test {

    @Test
    void catalogContainsAll140SystemsAndUniquePixelArtAssets() throws Exception {
        EchoesCatalog cat = EchoesCatalog.loadBundled();
        assertEquals(20, cat.echoes().size());
        assertEquals(15, cat.expeditions().size());
        assertEquals(10, cat.mysteries().size());
        assertEquals(10, cat.puzzles().size());
        assertEquals(6, cat.storyChapters().size());
        assertEquals(7, cat.specialties().size());
        assertEquals(8, cat.ranks().size());
        assertEquals(20, cat.relics().size());
        assertEquals(4, cat.relicSets().size());
        assertEquals(10, cat.customizations().size());

        Set<String> iconPaths = new LinkedHashSet<>();
        cat.echoes().forEach(e -> iconPaths.add(e.icon()));
        cat.expeditions().forEach(e -> iconPaths.add(e.icon()));
        cat.mysteries().forEach(m -> iconPaths.add(m.icon()));
        cat.specialties().forEach(s -> iconPaths.add(s.icon()));
        cat.ranks().forEach(r -> iconPaths.add(r.icon()));
        cat.relics().forEach(r -> iconPaths.add(r.icon()));
        cat.customizations().forEach(c -> iconPaths.add(c.icon()));
        for (var p : cat.puzzles()) {
            for (String g : p.safeOptions()) iconPaths.add("echoes140/glyphs/" + g);
        }

        Set<String> hashes = new HashSet<>();
        for (String rel : iconPaths) {
            String cp = "/assets/cobbleverse_challenges/textures/gui/" + rel + ".png";
            try (InputStream in = Echoes140Test.class.getResourceAsStream(cp)) {
                assertNotNull(in, "Missing 1.4.0 pixel art PNG: " + cp);
                byte[] bytes = in.readAllBytes();
                assertTrue(bytes.length > 64, "Corrupt tiny PNG: " + cp);
                hashes.add(HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes)));
            }
        }
        assertEquals(43, iconPaths.size(), "Expected exactly 43 distinct 1.4.0 icons referenced");
        assertEquals(43, hashes.size(), "All 43 1.4.0 pixel-art PNGs must have unique hashes");
    }

    @Test
    void echoDetectionExpeditionPauseResumeAndCompanionSynergyWorkEndToEnd() throws Exception {
        EchoesCatalog cat = EchoesCatalog.loadBundled();
        EchoesManager mgr = new EchoesManager(cat);
        EchoesState st = new EchoesState();
        UUID player = UUID.randomUUID();
        var cfg = new EchoesManager.Config();

        // 1. Warm biome survey organically detects Frozen Feather Echo & records first field journal entry
        var out1 = mgr.applyEvent(player, st, FieldEvent.ofSurvey("minecraft:overworld", "desert", "clear", "day", 68, 60.0, 1000L), cfg);
        assertTrue(out1.changed());
        assertTrue(out1.newlyDiscoveredEchoes().contains("echo_frost_in_warm"));
        assertTrue(st.discoveredEchoes.contains("echo_frost_in_warm"));
        assertFalse(st.journal.isEmpty());

        // 2. Snowy survey completes echo_frost_in_warm and grants rel_frost_shard; claim works ONCE
        var out2 = mgr.applyEvent(player, st, FieldEvent.ofSurvey("minecraft:overworld", "snowy_plains", "clear", "day", 72, 55.0, 2000L), cfg);
        assertTrue(out2.completedIds().contains("echo_frost_in_warm"));
        assertTrue(st.relics.contains("rel_frost_shard"));
        var claim1 = mgr.claimEcho(st, "echo_frost_in_warm", 2500L);
        assertTrue(claim1.ok());
        assertEquals(350, claim1.cobbleDollars());
        var claim2 = mgr.claimEcho(st, "echo_frost_in_warm", 2600L);
        assertFalse(claim2.ok());
        assertEquals("already_claimed", claim2.reason());

        // 3. Companion selection (read-only mirror) grants affinity synergy on exp_meadow_survey
        PartySlotView bulba = new PartySlotView("uuid-bulba", "cobblemon:bulbasaur", "Bulbasaur",
            List.of("grass", "poison"), "modest", 24, 150, false);
        assertTrue(mgr.selectCompanion(st, bulba, 3000L));
        assertTrue(mgr.hasCompanionSynergy(st, cat.expedition("exp_meadow_survey")));

        // 4. Start expedition, complete stage 1, pause -> progress preserved -> resume -> finish!
        assertTrue(mgr.startOrResumeExpedition(st, "exp_meadow_survey", "field").ok());
        mgr.applyEvent(player, st, FieldEvent.ofSurvey("minecraft:overworld", "plains", "clear", "day", 64, 52.0, 3100L), cfg);
        assertEquals(1, st.expeditionStageIndex.get("exp_meadow_survey"));

        assertTrue(mgr.pauseOrAbandonExpedition(st).ok());
        assertEquals("", st.activeExpeditionId);
        assertEquals(1, st.expeditionStageIndex.get("exp_meadow_survey")); // Zero unfair progress loss!

        assertTrue(mgr.startOrResumeExpedition(st, "exp_meadow_survey", "field").ok());
        // With Grass companion synergy, 3-scan stage finishes in 2 scans (+2 + 2 >= 3)!
        mgr.applyEvent(player, st, FieldEvent.ofScan("cobblemon:pidgey", Set.of("normal", "flying"), "plains", "clear", "day", 3200L), cfg);
        mgr.applyEvent(player, st, FieldEvent.ofScan("cobblemon:wooloo", Set.of("normal"), "plains", "clear", "day", 3300L), cfg);
        assertEquals(2, st.expeditionStageIndex.get("exp_meadow_survey"));
        mgr.applyEvent(player, st, FieldEvent.ofCapture("cobblemon:eevee", Set.of("normal"), false, "minecraft:overworld", "plains", "clear", "day", 3400L), cfg);
        mgr.applyEvent(player, st, FieldEvent.ofCapture("cobblemon:buneary", Set.of("normal"), false, "minecraft:overworld", "plains", "clear", "day", 3500L), cfg);
        assertTrue(st.completedExpeditions.contains("exp_meadow_survey"));
        assertEquals(1, st.companionAdventures);
        assertTrue(mgr.claimExpedition(player, st, "exp_meadow_survey", 3600L).ok());
    }

    @Test
    void interactivePuzzlesMysteriesCoopAntiAfkAndCustomizationsWorkCleanly() throws Exception {
        EchoesCatalog cat = EchoesCatalog.loadBundled();
        EchoesManager mgr = new EchoesManager(cat);
        EchoesState st = new EchoesState();
        UUID host = UUID.randomUUID();
        UUID guest = UUID.randomUUID();
        var cfg = new EchoesManager.Config();

        // 1. Progressive hints + wrong attempt rejected + exact 3-glyph solution solves Kanto Mystery
        assertTrue(mgr.requestPuzzleHint(st, "puz_kanto").ok());
        assertEquals(1, st.puzzleHintsUsed.get("puz_kanto"));
        assertFalse(mgr.submitPuzzleSolution(st, "puz_kanto", List.of("glyph_star", "glyph_frost", "glyph_flame"), 1000L).ok());
        assertTrue(mgr.submitPuzzleSolution(st, "puz_kanto", List.of("glyph_frost", "glyph_storm", "glyph_flame"), 1100L).ok());
        assertTrue(st.solvedPuzzles.contains("puz_kanto"));

        // Finish Kanto mystery field stages (3 scans + 1 snowy survey) -> mystery completes + rel_kanto_helix awarded!
        for (int i = 0; i < 3; i++) {
            mgr.applyEvent(host, st, FieldEvent.ofScan("cobblemon:sp" + i, Set.of("ice"), "snowy_plains", "clear", "day", 1200L + i), cfg);
        }
        mgr.applyEvent(host, st, FieldEvent.ofSurvey("minecraft:overworld", "snowy_plains", "clear", "day", 70, 55.0, 1300L), cfg);
        assertTrue(st.completedMysteries.contains("mys_kanto_forgotten_project"));
        assertTrue(st.relics.contains("rel_kanto_helix"));
        assertTrue(mgr.claimMystery(st, "mys_kanto_forgotten_project", 1400L).ok());

        // 2. Co-op anti-AFK check: guest who joined without contributing cannot claim
        String code = mgr.createCoopSession(host, "exp_storm_chasers");
        assertFalse(code.isEmpty());
        assertEquals("exp_storm_chasers", mgr.joinCoopSession(guest, code));
        EchoesState guestState = new EchoesState();
        guestState.completedExpeditions.add("exp_storm_chasers");
        var blocked = mgr.claimExpedition(guest, guestState, "exp_storm_chasers", 1500L);
        assertFalse(blocked.ok());
        assertEquals("coop_contribution_required", blocked.reason());
        mgr.leaveCoopSession(guest);

        // 3. Customization classic default + lock enforcement + compact snapshot size
        st.normalize();
        assertEquals("cos_frame_classic", st.selectedFrame);
        assertFalse(mgr.equipCustomization(st, "cos_frame_gold")); // locked until rank 8
        assertTrue(mgr.equipCustomization(st, "cos_frame_classic"));

        byte[] snapBytes = new Gson().toJson(mgr.compactSnapshot(host, st, List.of())).getBytes(StandardCharsets.UTF_8);
        assertTrue(snapBytes.length < 16_384, "Echoes snapshot unexpectedly large: " + snapBytes.length);
    }
}
