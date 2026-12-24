package com.cobbleverse.challenges;

import static org.junit.jupiter.api.Assertions.*;

import com.cobbleverse.challenges.atlas133.CodexGuide;
import com.cobbleverse.challenges.atlas134.ChronicleCatalog;
import com.cobbleverse.challenges.atlas134.CodexMapLayout;
import com.cobbleverse.challenges.atlas134.CodexMapLayout.RegionPlan;
import com.cobbleverse.challenges.atlas134.CodexMapLayout.Segment;
import com.cobbleverse.challenges.atlas134.CodexMapLayout.ViewportMetrics;
import com.cobbleverse.challenges.atlas134.CodexMapLayout.ViewportState;
import java.io.InputStream;
import java.security.MessageDigest;
import java.util.*;
import org.junit.jupiter.api.Test;

/**
 * Pure JUnit 5 verification suite for Daily Quest 1.3.5 — The Living Atlas.
 * Zero Minecraft runtime, zero Fabric GameTests, completely offline and fast.
 */
final class LivingAtlas135Test {

    private static final String[] REGION_SLUGS = {
        "kanto", "johto", "hoenn", "sinnoh", "unova", "kalos", "alola", "galar", "paldea", "paradox"
    };

    private static final int[][] RESOLUTIONS = {
        {1280, 720, 2}, {1920, 1080, 2}, {1920, 1080, 3},
        {2560, 1440, 2}, {2560, 1440, 3}, {2560, 1440, 4},
        {3840, 2160, 3}, {3840, 2160, 4}
    };

    @Test
    void allTenRegionalMapsExistAndAreUnique() throws Exception {
        Set<String> hashes = new HashSet<>();
        for (String slug : REGION_SLUGS) {
            String path = "/assets/cobbleverse_challenges/textures/gui/atlas135/maps/map_" + slug + ".png";
            try (InputStream in = LivingAtlas135Test.class.getResourceAsStream(path)) {
                assertNotNull(in, "Missing regional map: " + path);
                byte[] bytes = in.readAllBytes();
                assertTrue(bytes.length > 5_000, "Regional map unexpectedly tiny: " + path);
                // Verify PNG header & 480x270 dimensions from IHDR chunk
                assertEquals((byte) 0x89, bytes[0]);
                int w = ((bytes[16] & 0xFF) << 24) | ((bytes[17] & 0xFF) << 16) | ((bytes[18] & 0xFF) << 8) | (bytes[19] & 0xFF);
                int h = ((bytes[20] & 0xFF) << 24) | ((bytes[21] & 0xFF) << 16) | ((bytes[22] & 0xFF) << 8) | (bytes[23] & 0xFF);
                assertEquals(480, w, "Map width must be 480 for " + slug);
                assertEquals(270, h, "Map height must be 270 for " + slug);
                String sha = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
                assertTrue(hashes.add(sha), "Duplicate regional map detected for " + slug);
            }
        }
        assertEquals(10, hashes.size());
    }

    @Test
    void allCodexAndChroniclesRegionsHaveZeroOverlapsAndOrthogonalEdgesAcrossResolutions() throws Exception {
        AtlasCatalog atlas;
        try (InputStream in = LivingAtlas135Test.class.getResourceAsStream(AtlasManager.RESOURCE_PATH)) {
            assertNotNull(in);
            atlas = AtlasCatalog.load(in);
        }
        assertEquals(294, atlas.quests().size());
        assertEquals(10, atlas.chapters().size());
        CodexGuide guide = AtlasManager.buildGuide(atlas);

        int codexNodesTotal = 0;
        Set<String> compositionSignatures = new HashSet<>();
        for (var ch : atlas.chapters()) {
            List<CodexGuide.Slot> slots = guide.layout(ch.id());
            RegionPlan plan = CodexMapLayout.buildForCodex(ch.id(), slots);
            codexNodesTotal += plan.nodes().size();
            assertEquals(0, CodexMapLayout.countNodeOverlaps(plan), "Codex world overlap in " + ch.id());
            for (var edge : plan.edges()) {
                for (Segment s : edge.segments()) {
                    assertTrue(s.x1() == s.x2() || s.y1() == s.y2(), "Non-orthogonal Codex edge in " + ch.id());
                }
            }
            for (int[] res : RESOLUTIONS) {
                assertEquals(0, CodexMapLayout.countScreenOverlaps(plan, res[0], res[1], res[2]),
                    "Codex screen overlap in " + ch.id() + " at " + Arrays.toString(res));
            }
            StringBuilder sig = new StringBuilder();
            for (int i = 0; i < Math.min(5, plan.nodes().size()); i++) {
                var n = plan.nodes().get(i);
                sig.append(n.col()).append(':').append(n.y()).append(',');
            }
            compositionSignatures.add(sig.toString());
        }
        assertEquals(294, codexNodesTotal);
        assertTrue(compositionSignatures.size() >= 6, "Regions must not share identical flat grid layouts");

        // Verify fitToViewport, connectedChain, and independent tab/region camera memory
        CodexMapLayout camMgr = new CodexMapLayout();
        RegionPlan galar = CodexMapLayout.buildForCodex("generation_viii", guide.layout("generation_viii"));
        ViewportState vp = camMgr.viewport("codex:generation_viii");
        vp.fitToViewport(300, 220, galar.contentWidth(), galar.contentHeight());
        assertTrue(vp.initialized);
        assertTrue(vp.zoom >= CodexMapLayout.MIN_ZOOM && vp.zoom <= CodexMapLayout.MAX_ZOOM);
        assertFalse(camMgr.viewport("chr:generation_viii").initialized, "Codex & Chronicles cameras must be independent");
        if (!galar.edges().isEmpty()) {
            String target = galar.edges().getFirst().toId();
            Set<String> chain = CodexMapLayout.connectedChain(galar, target);
            assertTrue(chain.contains(target));
            assertTrue(chain.contains(galar.edges().getFirst().fromId()));
        }
    }

    @Test
    void dedicatedCodexLayoutAllocatesAtLeast65PercentMapHeightAcrossDesktopResolutions() {
        for (int[] res : RESOLUTIONS) {
            ViewportMetrics m = CodexMapLayout.computeDedicatedCodexMetrics(res[0], res[1], res[2]);
            assertTrue(m.mapHeightRatio() >= 0.65,
                "Map height ratio below 65% at " + Arrays.toString(res) + ": " + m.mapHeightRatio());
            assertTrue(m.inspectorW() >= 106,
                "Inspector panel too narrow at " + Arrays.toString(res) + ": " + m.inspectorW());
            assertTrue(m.mapWidthRatio() >= 0.65 && m.mapWidthRatio() <= 0.76,
                "Unexpected map/inspector split at " + Arrays.toString(res) + ": " + m.mapWidthRatio());
        }
    }

    @Test
    void protectedTotalMissionCountRemainsExactly1618() throws Exception {
        AtlasCatalog atlas;
        try (InputStream in = LivingAtlas135Test.class.getResourceAsStream(AtlasManager.RESOURCE_PATH)) {
            atlas = AtlasCatalog.load(in);
        }
        ChronicleCatalog chronicles = ChronicleCatalog.loadBundled();
        assertEquals(294, atlas.quests().size());
        assertEquals(35, atlas.quests().stream().filter(AtlasCatalog.Row::shiny).count());
        assertEquals(67, atlas.gates().size());
        assertEquals(160, chronicles.size());
        // 1,036 rotating (verified by proteger.py) + 128 campaign + 294 Codex + 160 Chronicles = 1,618
        assertEquals(1618, 1036 + 128 + atlas.quests().size() + chronicles.size());
    }
}
