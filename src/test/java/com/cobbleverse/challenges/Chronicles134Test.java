package com.cobbleverse.challenges;

import static org.junit.jupiter.api.Assertions.*;

import com.cobbleverse.challenges.atlas134.ChronicleCatalog;
import com.cobbleverse.challenges.atlas134.ChronicleCatalog.Entry;
import com.cobbleverse.challenges.atlas134.ChronicleManager;
import com.cobbleverse.challenges.atlas134.ChronicleManager.ChronicleState;
import com.cobbleverse.challenges.atlas134.ChronicleManager.Event;
import com.cobbleverse.challenges.atlas134.CodexMapLayout;
import com.cobbleverse.challenges.atlas134.CodexMapLayout.RegionPlan;
import com.cobbleverse.challenges.atlas134.CodexMapLayout.Segment;
import com.cobbleverse.challenges.atlas134.CodexMapLayout.ViewportState;
import com.google.gson.Gson;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.junit.jupiter.api.Test;

/**
 * Pure JUnit 5 verification suite for Daily Quest 1.3.4 Legendary Chronicles.
 * Runs completely offline without launching Minecraft or Fabric GameTests.
 */
final class Chronicles134Test {

    @Test
    void catalogContains160UniqueAcyclicChroniclesAndAssets() throws Exception {
        ChronicleCatalog cat = ChronicleCatalog.loadBundled();
        assertEquals(160, cat.size());
        assertEquals(10, cat.regions().size());

        int inv = 0, sec = 0, exp = 0, fin = 0;
        Set<String> esTitles = new HashSet<>();
        Set<String> enTitles = new HashSet<>();
        for (Entry e : cat.entries()) {
            assertNotNull(e.es_es());
            assertNotNull(e.en_us());
            assertFalse(e.es_es().title().isBlank());
            assertFalse(e.en_us().title().isBlank());
            assertTrue(esTitles.add(e.es_es().title()), "Duplicate ES title: " + e.es_es().title());
            assertTrue(enTitles.add(e.en_us().title()), "Duplicate EN title: " + e.en_us().title());
            assertNotNull(Chronicles134Test.class.getResource("/assets/cobbleverse_challenges/textures/gui/chronicles/" + e.icon() + ".png"),
                "Missing PNG for " + e.icon());
            switch (e.category()) {
                case "investigation" -> inv++;
                case "secret" -> sec++;
                case "expedition" -> exp++;
                case "finale" -> fin++;
                default -> fail("Unexpected category: " + e.category());
            }
        }
        assertEquals(100, inv);
        assertEquals(30, sec);
        assertEquals(20, exp);
        assertEquals(10, fin);
    }

    @Test
    void kantoFrostFeatherSceneProgressesThroughThreeStagesWithoutGrantingArticuno() throws Exception {
        ChronicleCatalog cat = ChronicleCatalog.loadBundled();
        ChronicleManager mgr = new ChronicleManager(cat);
        ChronicleState state = new ChronicleState();

        Entry frost = cat.entry("chr_kanto_frost_feather");
        assertNotNull(frost);
        assertEquals("La pluma que no se derrite", frost.es_es().title());
        assertEquals("cv52_57644f9d5d425090", frost.linkedCodexId());
        assertTrue(mgr.isUnlocked(state, frost));
        assertEquals(3, frost.safeStages().size());

        // Stage 1: snowy biome survey (>= 48 blocks)
        assertTrue(mgr.applyEvent(state, Event.ofSurvey("snowy_plains", "clear", "day", 20.0, Set.of(), 1000L)).isEmpty());
        assertEquals(0, mgr.currentStageIndex(state, frost));
        mgr.applyEvent(state, Event.ofSurvey("snowy_plains", "clear", "day", 52.0, Set.of(), 2000L));
        assertEquals(1, mgr.currentStageIndex(state, frost));

        // Stage 2: 2 distinct Ice species (duplicate species must NOT double-count)
        mgr.applyEvent(state, Event.ofCapture("cobblemon:spheal", Set.of("ice", "water"), "clear", "day", Set.of(), 3000L));
        assertEquals(1, mgr.currentStageIndex(state, frost));
        assertEquals(1, mgr.currentStageProgress(state, frost));
        mgr.applyEvent(state, Event.ofCapture("cobblemon:spheal", Set.of("ice", "water"), "clear", "day", Set.of(), 3500L));
        assertEquals(1, mgr.currentStageProgress(state, frost));
        mgr.applyEvent(state, Event.ofVictory("cobblemon:snorunt", Set.of("ice"), "clear", "day", 4000L));
        assertEquals(2, mgr.currentStageIndex(state, frost));

        // Stage 3: structure absent -> verifiable snowy field report completes chronicle ONCE
        List<String> done = mgr.applyEvent(state, Event.ofSurvey("frozen_peaks", "clear", "day", 60.0, Set.of(), 5000L));
        assertTrue(done.contains("chr_kanto_frost_feather"));
        assertEquals(ChronicleManager.Status.READY, mgr.status(state, frost));
        assertEquals(5000L, state.completedAt.get("chr_kanto_frost_feather"));

        // Claiming works ONCE; double-claim is rejected; never unlocks Master title early
        var claim1 = mgr.claim(state, "chr_kanto_frost_feather");
        assertTrue(claim1.ok());
        assertEquals(350, claim1.cobbleDollars());
        assertFalse(claim1.unlockedMasterTitle());
        assertEquals(ChronicleManager.Status.CLAIMED, mgr.status(state, frost));

        var claim2 = mgr.claim(state, "chr_kanto_frost_feather");
        assertFalse(claim2.ok());
        assertEquals("already_claimed", claim2.reason());
    }

    @Test
    void secretsStayHiddenUntilUnlockedAndMasterTitleReservedForFull160() throws Exception {
        ChronicleCatalog cat = ChronicleCatalog.loadBundled();
        ChronicleManager mgr = new ChronicleManager(cat);
        ChronicleState state = new ChronicleState();

        Entry secret = cat.entry("chr_kanto_secret_mew_echo");
        assertNotNull(secret);
        assertTrue(secret.isSecret());
        assertFalse(mgr.isUnlocked(state, secret));
        assertFalse(mgr.isVisible(state, secret));

        // Complete prerequisite chr_kanto_seafoam_current -> unlocks secret
        state.completedAt.put("chr_kanto_seafoam_current", 10_000L);
        assertTrue(mgr.isUnlocked(state, secret));
        assertTrue(mgr.isVisible(state, secret));

        // Already-completed chronicle stays unlocked even if prerequisite is missing (zero retroactive lock)
        ChronicleState prior = new ChronicleState();
        prior.completedAt.put("chr_kanto_finale_kanto", 20_000L);
        assertTrue(mgr.isUnlocked(prior, cat.entry("chr_kanto_finale_kanto")));

        // Paradox multi_era_compare requires BOTH past & future types
        ChronicleState px = new ChronicleState();
        px.completedAt.put("chr_paradox_scarlet_strata", 100L);
        Entry cmp = cat.entry("chr_paradox_ancient_fang_vs_tread");
        mgr.applyEvent(px, Event.ofCapture("cobblemon:phanpy", Set.of("ground"), "clear", "day", Set.of(), 200L));
        assertEquals(0, mgr.currentStageProgress(px, cmp)); // Needs paired Steel species too!
        mgr.applyEvent(px, Event.ofCapture("cobblemon:magnemite", Set.of("steel", "electric"), "clear", "day", Set.of(), 300L));
        assertEquals(1, mgr.currentStageProgress(px, cmp));

        // Master of the Atlas unlocks ONLY when all 160 are claimed
        ChronicleState full = new ChronicleState();
        List<Entry> all = cat.entries();
        for (int i = 0; i < all.size() - 1; i++) {
            full.completedAt.put(all.get(i).id(), 1000L + i);
            var r = mgr.claim(full, all.get(i).id());
            assertTrue(r.ok());
            assertFalse(r.unlockedMasterTitle());
        }
        assertFalse(full.titles.contains(ChronicleManager.MASTER_TITLE_ID));
        Entry last = all.get(all.size() - 1);
        full.completedAt.put(last.id(), 99999L);
        var lastClaim = mgr.claim(full, last.id());
        assertTrue(lastClaim.ok());
        assertTrue(lastClaim.unlockedMasterTitle());
        assertTrue(full.titles.contains(ChronicleManager.MASTER_TITLE_ID));
        assertTrue(full.trophies.contains("trophy_atlas_master"));

        // Compact snapshot stays well below 4 KB even at 160/160
        byte[] json = new Gson().toJson(mgr.compactSnapshot(full)).getBytes(StandardCharsets.UTF_8);
        assertTrue(json.length < 4096, "Chronicles snapshot too large: " + json.length);
    }

    @Test
    void spatialMapHasZeroOverlapsAcrossResolutionsAndOrthogonalEdges() throws Exception {
        ChronicleCatalog cat = ChronicleCatalog.loadBundled();
        int[][] resolutions = {{1280, 720, 2}, {1920, 1080, 2}, {1920, 1080, 3}, {2560, 1440, 2}, {2560, 1440, 3}, {2560, 1440, 4}, {3840, 2160, 3}, {3840, 2160, 4}};
        for (var reg : cat.regions()) {
            RegionPlan plan = CodexMapLayout.buildForChronicles(reg.id(), cat.entriesForRegion(reg.id()));
            assertEquals(16, plan.nodes().size());
            assertEquals(0, CodexMapLayout.countNodeOverlaps(plan), "World overlap in " + reg.id());
            for (var edge : plan.edges()) {
                for (Segment s : edge.segments()) {
                    assertTrue(s.x1() == s.x2() || s.y1() == s.y2(), "Non-orthogonal edge segment in " + reg.id());
                }
            }
            for (int[] res : resolutions) {
                assertEquals(0, CodexMapLayout.countScreenOverlaps(plan, res[0], res[1], res[2]),
                    "Screen overlap in " + reg.id() + " at " + Arrays.toString(res));
            }
        }

        // Verify cursor-anchored zoom, per-region viewport memory, and culling
        CodexMapLayout layout = new CodexMapLayout();
        RegionPlan kanto = CodexMapLayout.buildForChronicles("legendaries", cat.entriesForRegion("legendaries"));
        ViewportState vp = layout.viewport("legendaries");
        vp.zoomAt(1.5f, 120, 80, 0, 0, 240, 160, kanto.contentWidth(), kanto.contentHeight());
        assertEquals(1.5f, vp.zoom, 0.001f);
        assertEquals(1.0f, layout.viewport("johto_legenderies").zoom, 0.001f); // Separate memory per region!
        assertTrue(CodexMapLayout.visibleNodes(kanto, vp, 240, 160).size() < kanto.nodes().size());
    }
}
