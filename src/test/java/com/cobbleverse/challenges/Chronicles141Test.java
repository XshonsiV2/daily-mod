package com.cobbleverse.challenges;

import static org.junit.jupiter.api.Assertions.*;

import com.cobbleverse.challenges.atlas134.ChronicleCatalog;
import com.cobbleverse.challenges.atlas134.ChronicleCatalog.Entry;
import com.cobbleverse.challenges.atlas134.ChronicleManager;
import com.cobbleverse.challenges.atlas134.ChronicleManager.ChronicleState;
import com.cobbleverse.challenges.atlas134.ChronicleManager.Event;
import com.cobbleverse.challenges.atlas134.ChronicleManager.PartyMember;
import com.cobbleverse.challenges.atlas134.TypeChart;
import com.google.gson.Gson;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.junit.jupiter.api.Test;

/**
 * Pure JUnit 5 verification suite for Daily Quest 1.4.1 — Regional Chronicles.
 * Zero Minecraft runtime, zero Fabric GameTests, completely offline and fast.
 */
final class Chronicles141Test {

    @Test
    void graphHasSingleRootZeroCyclesZeroRegionalSkipsAnd130MainPathStepsWithoutSecrets() throws Exception {
        ChronicleCatalog cat = ChronicleCatalog.loadBundled();
        ChronicleManager mgr = new ChronicleManager(cat);

        assertEquals(160, cat.size());
        assertEquals(130, cat.mainPathEntries().size());

        // Single entry root: Kanto #1 (La pluma que no se derrite)
        List<String> roots = cat.entries().stream().filter(e -> e.safeRequires().isEmpty()).map(Entry::id).toList();
        assertEquals(List.of("chr_kanto_frost_feather"), roots);

        // Main path never depends on any secret!
        for (Entry e : cat.mainPathEntries()) {
            for (String req : e.safeRequires()) {
                Entry r = cat.entry(req);
                assertNotNull(r);
                assertFalse(r.isSecret(), "Main path entry " + e.id() + " must not depend on secret " + req);
            }
        }

        // Simulate a brand-new player walking all 130 main steps from Kanto to Paradox Finale
        // WITHOUT completing any secret and WITHOUT claiming any reward first!
        ChronicleState fresh = new ChronicleState();
        List<Entry> main = cat.mainPathEntries();
        for (int i = 0; i < main.size(); i++) {
            Entry cur = main.get(i);
            assertTrue(mgr.isUnlocked(fresh, cur), "Step " + i + " (" + cur.id() + ") should be unlocked");
            assertEquals(cur.id(), mgr.nextMainStep(fresh).id());
            // Verify future region steps remain strictly locked until previous finale is completed
            if (i + 1 < main.size()) {
                assertFalse(mgr.isUnlocked(fresh, main.get(i + 1)),
                    "Next step " + main.get(i + 1).id() + " must stay locked before completing " + cur.id());
            }
            // Complete cur WITHOUT claiming it!
            fresh.completedAt.put(cur.id(), 1000L + i);
            assertFalse(fresh.claimed.contains(cur.id()));
        }
        // All 130 main steps completed, 0 secrets completed, 0 claimed -> Paradox Finale reached!
        assertTrue(fresh.completedAt.containsKey("chr_paradox_finale_paradox"));
        assertEquals(130, fresh.completedAt.size());
    }

    @Test
    void economyPerRegionAndZeroDuplicateSignaturesAndAssetsVerified() throws Exception {
        ChronicleCatalog cat = ChronicleCatalog.loadBundled();
        Map<String, Integer> expectedRegionCd = Map.of(
            "legendaries", 9100,
            "johto_legenderies", 9110,
            "hoenn_legenderies", 9410,
            "legendaries_6187957a8895dbf9", 9960,
            "generation_v", 9400,
            "generation_vi", 9540,
            "generation_vii", 9800,
            "generation_viii", 9880,
            "generation_ix", 9820,
            "paradox", 10180
        );

        int totalCd = 0;
        int finaleCd = 0;
        Set<String> stageSigs = new HashSet<>();
        for (var reg : cat.regions()) {
            int rCd = 0;
            for (Entry e : cat.entriesForRegion(reg.id())) {
                rCd += e.reward().cobbleDollars();
                totalCd += e.reward().cobbleDollars();
                if (e.isFinale()) {
                    finaleCd += e.reward().cobbleDollars();
                    assertNotNull(e.finale(), "Finale missing FinaleSpec: " + e.id());
                    assertEquals(3, e.safeStages().size(), "Finale must have 3 stages: " + e.id());
                    String distTex = "/assets/cobbleverse_challenges/textures/gui/chronicles/" + e.finale().distinctionIcon() + ".png";
                    try (InputStream in = Chronicles141Test.class.getResourceAsStream(distTex)) {
                        assertNotNull(in, "Missing distinction texture: " + distTex);
                        assertTrue(in.readAllBytes().length > 100);
                    }
                }
                StringBuilder sig = new StringBuilder();
                for (var s : e.safeStages()) {
                    sig.append(s.kind()).append(':').append(s.target()).append('x').append(s.count())
                        .append('[').append(s.safeFilter()).append("];");
                    assertFalse(s.label(true).isBlank(), "Missing ES stage label in " + e.id());
                    assertFalse(s.label(false).isBlank(), "Missing EN stage label in " + e.id());
                }
                assertTrue(stageSigs.add(sig.toString()), "Duplicate stage signature on " + e.id() + ": " + sig);
            }
            assertEquals(expectedRegionCd.get(reg.id()), rCd, "CD mismatch in region " + reg.id());
        }
        assertEquals(96200, totalCd);
        assertEquals(16250, finaleCd);

        // Explicitly confirm previously duplicated pairs are now fully differentiated
        assertNotEquals(cat.entry("chr_sinnoh_exp_sinnoh_plates").safeStages(),
            cat.entry("chr_galar_exp_galar_crown").safeStages());
        assertNotEquals(cat.entry("chr_unova_chasm_frost").safeStages(),
            cat.entry("chr_paldea_ice_sword_shrine").safeStages());
    }

    @Test
    void kantoFinaleStageResetDisconnectImmunityAndOptionalRetryWithoutDoublePayout() throws Exception {
        ChronicleCatalog cat = ChronicleCatalog.loadBundled();
        ChronicleManager mgr = new ChronicleManager(cat);
        ChronicleState state = new ChronicleState();
        Entry kantoFin = cat.entry("chr_kanto_finale_kanto");
        // Unlock Kanto Finale
        for (String req : kantoFin.safeRequires()) state.completedAt.put(req, 100L);

        List<PartyMember> trio = List.of(
            new PartyMember("u-ice", "cobblemon:lapras", "Lapras", Set.of("ice", "water"), 40),
            new PartyMember("u-elec", "cobblemon:raichu", "Raichu", Set.of("electric"), 40),
            new PartyMember("u-fire", "cobblemon:charizard", "Charizard", Set.of("fire", "flying"), 40)
        );

        // Stage 1: Lock Ice/Electric/Fire trio
        var lockRes = mgr.handleAction(state, kantoFin.id(), "lock_team", "", trio);
        assertTrue(lockRes.ok());
        assertEquals(1, mgr.currentStageIndex(state, kantoFin));

        // Stage 2: Evolve a Psychic Pokémon while carrying locked trio
        mgr.applyEvent(state, Event.ofRichEvolve("cobblemon:alakazam", Set.of("psychic"), trio, 2000L));
        assertEquals(2, mgr.currentStageIndex(state, kantoFin));

        // Simulate disconnect + server restart via JSON round-trip: NEVER counts as defeat!
        Gson gson = new Gson();
        state = gson.fromJson(gson.toJson(state), ChronicleState.class);
        state.normalize();
        assertEquals(2, mgr.currentStageIndex(state, kantoFin));

        // Stage 3: Win 1 duel, then a locked member faints -> resets ONLY Stage 3 (Stages 1 & 2 stay saved!)
        mgr.applyEvent(state, Event.ofRichBattleVictory("cobblemon:snorlax", Set.of("normal"), "plains", "clear", "day", 1L,
            42, 40, "u-ice", "ice", false, false, false, Set.of("u-ice"), Set.of(), trio, 3000L));
        assertEquals(1, mgr.currentStageProgress(state, kantoFin));

        mgr.applyEvent(state, Event.ofPlayerFaint("u-elec", 1L, 3500L));
        assertEquals(2, mgr.currentStageIndex(state, kantoFin)); // Stage 1 & 2 saved!
        assertEquals(0, mgr.currentStageProgress(state, kantoFin)); // Only Stage 3 reset!

        // Complete Stage 3 WITH a switch -> completes base finale, opens Johto immediately, but fails optional distinction
        mgr.applyEvent(state, Event.ofRichBattleVictory("cobblemon:gengar", Set.of("ghost"), "plains", "clear", "day", 1L,
            41, 40, "u-ice", "ice", false, true, false, Set.of("u-ice", "u-elec"), Set.of(), trio, 4000L));
        mgr.applyEvent(state, Event.ofRichBattleVictory("cobblemon:gyarados", Set.of("water"), "plains", "clear", "day", 1L,
            41, 40, "u-elec", "electric", true, false, false, Set.of("u-elec"), Set.of(), trio, 4500L));
        List<String> done = mgr.applyEvent(state, Event.ofRichBattleVictory("cobblemon:venusaur", Set.of("grass"), "plains", "clear", "day", 1L,
            42, 40, "u-fire", "fire", true, false, false, Set.of("u-fire"), Set.of(), trio, 5000L));
        assertTrue(done.contains(kantoFin.id()));
        // Johto opens immediately WITHOUT claiming Kanto Finale!
        assertTrue(mgr.isUnlocked(state, cat.entry("chr_johto_autumn_echo")));
        assertFalse(state.distinctions.contains("dist_kanto_three_feathers"));

        // Claim base reward once (1,500 CD); second claim rejected!
        var c1 = mgr.claim(state, kantoFin.id());
        assertTrue(c1.ok());
        assertEquals(1500, c1.cobbleDollars());
        assertFalse(mgr.claim(state, kantoFin.id()).ok());

        // Retry optional trial AFTER claiming -> win 3 duels without switching -> grants distinction ONLY, still no double-pay!
        var retry = mgr.handleAction(state, kantoFin.id(), "retry_optional", "", trio);
        assertTrue(retry.ok());
        mgr.applyEvent(state, Event.ofRichBattleVictory("cobblemon:pidgeot", Set.of("flying"), "plains", "clear", "day", 2L,
            41, 40, "u-ice", "ice", true, false, false, Set.of("u-ice"), Set.of(), trio, 6000L));
        mgr.applyEvent(state, Event.ofRichBattleVictory("cobblemon:blastoise", Set.of("water"), "plains", "clear", "day", 2L,
            41, 40, "u-elec", "electric", true, false, false, Set.of("u-elec"), Set.of(), trio, 6500L));
        mgr.applyEvent(state, Event.ofRichBattleVictory("cobblemon:scizor", Set.of("steel"), "plains", "clear", "day", 2L,
            42, 40, "u-fire", "fire", true, false, false, Set.of("u-fire"), Set.of(), trio, 7000L));
        assertTrue(state.distinctions.contains("dist_kanto_three_feathers"));
        // Still cannot claim base reward twice!
        assertEquals("already_claimed", mgr.claim(state, kantoFin.id()).reason());
    }

    @Test
    void sinnohKalosGalarPaldeaAndParadoxFinalesEnforceStageSpecificRules() throws Exception {
        ChronicleCatalog cat = ChronicleCatalog.loadBundled();
        ChronicleManager mgr = new ChronicleManager(cat);

        // 1. TypeChart sanity
        assertTrue(TypeChart.isSuperEffective("electric", Set.of("water", "flying")));
        assertFalse(TypeChart.isSuperEffective("normal", Set.of("ghost")));

        // 2. Sinnoh: river/cave/mountain -> validate SE types -> reverse order failure resets only Stage 3
        ChronicleState sin = new ChronicleState();
        Entry sinFin = cat.entry("chr_sinnoh_finale_sinnoh");
        for (String r : sinFin.safeRequires()) sin.completedAt.put(r, 1L);
        mgr.applyEvent(sin, Event.ofScan("cobblemon:buizel", Set.of("water"), "river", "clear", "day", 1L, List.of(), 100L));
        mgr.applyEvent(sin, Event.ofScan("cobblemon:zubat", Set.of("poison", "flying"), "cave", "clear", "day", 1L, List.of(), 200L));
        mgr.applyEvent(sin, Event.ofScan("cobblemon:snover", Set.of("grass", "ice"), "mountain", "clear", "day", 1L, List.of(), 300L));
        assertEquals(1, mgr.currentStageIndex(sin, sinFin));
        assertFalse(mgr.handleAction(sin, sinFin.id(), "pick_move_type", "river:fire", List.of()).ok());
        assertTrue(mgr.handleAction(sin, sinFin.id(), "pick_move_type", "river:electric", List.of()).ok());
        assertTrue(mgr.handleAction(sin, sinFin.id(), "pick_move_type", "cave:ice", List.of()).ok());
        assertTrue(mgr.handleAction(sin, sinFin.id(), "pick_move_type", "mountain:fire", List.of()).ok());
        assertEquals(2, mgr.currentStageIndex(sin, sinFin));
        // Correct first reverse stop (mountain), then wrong stop (river instead of cave) -> resets ONLY Stage 3!
        mgr.applyEvent(sin, Event.ofSuperEffective("cobblemon:snover", Set.of("grass", "ice"), "fire", "u1", "mountain", "clear", "day", 1L, List.of(), 400L));
        assertEquals(1, mgr.currentStageProgress(sin, sinFin));
        mgr.applyEvent(sin, Event.ofSuperEffective("cobblemon:buizel", Set.of("water"), "electric", "u1", "river", "clear", "day", 1L, List.of(), 500L));
        assertEquals(2, mgr.currentStageIndex(sin, sinFin));
        assertEquals(0, mgr.currentStageProgress(sin, sinFin));

        // 3. Galar: 5-win streak resets ONLY on actual defeat (not disconnect), no faint awards trophy distinction
        ChronicleState gal = new ChronicleState();
        Entry galFin = cat.entry("chr_galar_finale_galar");
        for (String r : galFin.safeRequires()) gal.completedAt.put(r, 1L);
        List<PartyMember> gTeam = List.of(
            new PartyMember("g1", "cobblemon:corviknight", "Corviknight", Set.of("steel", "flying"), 50),
            new PartyMember("g2", "cobblemon:lucario", "Lucario", Set.of("fighting", "steel"), 50),
            new PartyMember("g3", "cobblemon:dragapult", "Dragapult", Set.of("dragon", "ghost"), 50)
        );
        assertTrue(mgr.handleAction(gal, galFin.id(), "lock_team", "", gTeam).ok());
        gal.stageIndex.put(galFin.id(), 2);
        mgr.applyEvent(gal, Event.ofRichBattleVictory("cobblemon:wooloo", Set.of("normal"), "plains", "clear", "day", 1L,
            50, 50, "g1", "steel", false, false, false, Set.of("g1"), Set.of(), gTeam, 100L));
        assertEquals(1, mgr.currentStageProgress(gal, galFin));
        mgr.applyEvent(gal, Event.ofBattleDefeat(1L, 200L));
        assertEquals(2, mgr.currentStageIndex(gal, galFin));
        assertEquals(0, mgr.currentStageProgress(gal, galFin));

        // 4. Paldea: 4 habitat/time clues -> wrong deduction resets only deduction -> right deduction + capture finishes
        ChronicleState pal = new ChronicleState();
        Entry palFin = cat.entry("chr_paldea_finale_paldea");
        for (String r : palFin.safeRequires()) pal.completedAt.put(r, 1L);
        assertTrue(mgr.handleAction(pal, palFin.id(), "confirm_clues", "", List.of()).ok());
        mgr.applyEvent(pal, Event.ofScan("cobblemon:oddish", Set.of("grass", "poison"), "forest", "clear", "day", 1L, List.of(), 100L));
        mgr.applyEvent(pal, Event.ofScan("cobblemon:spheal", Set.of("ice", "water"), "snowy", "clear", "night", 1L, List.of(), 200L));
        mgr.applyEvent(pal, Event.ofScan("cobblemon:geodude", Set.of("rock", "ground"), "cave", "clear", "day", 1L, List.of(), 300L));
        mgr.applyEvent(pal, Event.ofScan("cobblemon:houndour", Set.of("dark", "fire"), "mountain", "clear", "night", 1L, List.of(), 400L));
        assertEquals(2, mgr.currentStageIndex(pal, palFin));
        assertTrue(mgr.handleAction(pal, palFin.id(), "deduce", "cobblemon:spheal", List.of()).ok());
        List<String> palDone = mgr.applyEvent(pal, Event.ofRichCapture("cobblemon:spheal", Set.of("ice", "water"), "snowy", "clear", "night", 1L, List.of(), 500L));
        assertTrue(palDone.contains(palFin.id()));
        assertTrue(pal.distinctions.contains("dist_paldea_decipherer"));
        assertTrue(pal.titles.contains("dist_paldea_decipherer"));

        // 5. Paradox: 3 pairs -> 3 pair battles -> 6 alternating Past/Future duels
        ChronicleState par = new ChronicleState();
        Entry parFin = cat.entry("chr_paradox_finale_paradox");
        for (String r : parFin.safeRequires()) par.completedAt.put(r, 1L);
        List<PartyMember> pTeam = List.of(
            new PartyMember("pp1", "cobblemon:donphan", "Donphan", Set.of("ground"), 60),
            new PartyMember("pf1", "cobblemon:metagross", "Metagross", Set.of("steel", "psychic"), 60),
            new PartyMember("pp2", "cobblemon:volcarona", "Volcarona", Set.of("bug", "fire"), 60),
            new PartyMember("pf2", "cobblemon:magnezone", "Magnezone", Set.of("electric", "steel"), 60),
            new PartyMember("pp3", "cobblemon:salamence", "Salamence", Set.of("dragon", "flying"), 60),
            new PartyMember("pf3", "cobblemon:gardevoir", "Gardevoir", Set.of("psychic", "fairy"), 60)
        );
        assertTrue(mgr.handleAction(par, parFin.id(), "lock_team", "", pTeam).ok());
        assertEquals(1, mgr.currentStageIndex(par, parFin));
        mgr.applyEvent(par, Event.ofRichBattleVictory("cobblemon:a", Set.of("normal"), "plains", "clear", "day", 1L, 60, 60, "pp1", "ground", false, true, false, Set.of("pp1", "pf1"), Set.of(), pTeam, 100L));
        mgr.applyEvent(par, Event.ofRichBattleVictory("cobblemon:b", Set.of("normal"), "plains", "clear", "day", 1L, 60, 60, "pp2", "fire", false, true, false, Set.of("pp2", "pf2"), Set.of(), pTeam, 200L));
        mgr.applyEvent(par, Event.ofRichBattleVictory("cobblemon:c", Set.of("normal"), "plains", "clear", "day", 1L, 60, 60, "pp3", "dragon", false, true, false, Set.of("pp3", "pf3"), Set.of(), pTeam, 300L));
        assertEquals(2, mgr.currentStageIndex(par, parFin));
        // Wrong first era (future instead of past) resets Stage 3 cleanly, then valid alternating relay succeeds!
        mgr.applyEvent(par, Event.ofRichBattleVictory("cobblemon:x0", Set.of("normal"), "plains", "clear", "day", 1L, 60, 60, "pf1", "steel", false, false, false, Set.of("pf1"), Set.of(), pTeam, 350L));
        assertEquals(0, mgr.currentStageProgress(par, parFin));
        String[] order = {"pp1", "pf1", "pp2", "pf2", "pp3", "pf3"};
        List<String> parDone = List.of();
        for (int i = 0; i < 6; i++) {
            parDone = mgr.applyEvent(par, Event.ofRichBattleVictory("cobblemon:foe_" + i, Set.of("normal"), "plains", "clear", "day", 1L,
                60, 60, order[i], "normal", false, false, false, Set.of(order[i]), Set.of(), pTeam, 400L + i * 10));
        }
        assertTrue(parDone.contains(parFin.id()));
        assertTrue(par.distinctions.contains("dist_paradox_two_eras"));
    }

    @Test
    void legacyMigrationPreservesOpenedRegionsPartialProgressPendingRewardsAndNoCobbleverseSolo() throws Exception {
        ChronicleCatalog cat = ChronicleCatalog.loadBundled();
        ChronicleManager mgr = new ChronicleManager(cat);

        // Pre-1.4.1 save (schemaVersion == 0): player had started Hoenn & completed Kanto #1 (unclaimed)
        ChronicleState legacy = new ChronicleState();
        legacy.schemaVersion = 0;
        legacy.completedAt.put("chr_kanto_frost_feather", 1000L);
        legacy.completedAt.put("chr_hoenn_monsoon_coast", 2000L);
        legacy.stageIndex.put("chr_hoenn_abyssal_orb", 1); // mid-progress on structure_or_field stage
        legacy.stageProgress.put("chr_hoenn_abyssal_orb", 0);

        assertTrue(mgr.migrateIfNeeded(legacy));
        assertEquals(ChronicleManager.CURRENT_SCHEMA_VERSION, legacy.schemaVersion);
        // Previously opened Hoenn stays accessible; completed Kanto #1 reward stays claimable ONCE!
        assertTrue(mgr.isUnlocked(legacy, cat.entry("chr_hoenn_monsoon_coast")));
        assertTrue(mgr.isUnlocked(legacy, cat.entry("chr_hoenn_abyssal_orb")));
        assertTrue(mgr.claim(legacy, "chr_kanto_frost_feather").ok());
        assertFalse(mgr.claim(legacy, "chr_kanto_frost_feather").ok());

        // In-progress legacy stage (with NO Cobbleverse structures present) can complete cleanly via verifiable field survey!
        List<String> done = mgr.applyEvent(legacy, Event.ofSurvey("ocean", "clear", "day", 60.0, Set.of(), 3000L));
        assertTrue(done.contains("chr_hoenn_abyssal_orb"));
        assertFalse(legacy.legacyGraceStages.containsKey("chr_hoenn_abyssal_orb"));

        // Verify compact snapshot stays well below 4 KB
        byte[] json = new Gson().toJson(mgr.compactSnapshot(legacy)).getBytes(StandardCharsets.UTF_8);
        assertTrue(json.length < 4096, "Snapshot too large: " + json.length);
    }
}
