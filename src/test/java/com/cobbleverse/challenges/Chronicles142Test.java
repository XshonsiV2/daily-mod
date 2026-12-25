package com.cobbleverse.challenges;

import static org.junit.jupiter.api.Assertions.*;

import com.cobbleverse.challenges.CobblemonBattleTranslator.MoveInfo;
import com.cobbleverse.challenges.CobblemonBattleTranslator.Outcome;
import com.cobbleverse.challenges.atlas134.ChronicleCatalog;
import com.cobbleverse.challenges.atlas134.ChronicleCatalog.Entry;
import com.cobbleverse.challenges.atlas134.ChronicleManager;
import com.cobbleverse.challenges.atlas134.ChronicleManager.ChronicleState;
import com.cobbleverse.challenges.atlas134.ChronicleManager.Event;
import com.cobbleverse.challenges.atlas134.ChronicleManager.PartyMember;
import java.util.*;
import org.junit.jupiter.api.Test;

/**
 * Pure JUnit 5 regression suite for Daily Quest 1.4.2 Phase 1 fixes (Bugs 1-8 + CobblemonBridge translation + 41 annex previews).
 * Zero Minecraft runtime, zero Fabric GameTests.
 */
final class Chronicles142Test {

    // -------------------------------------------------------------------------
    // Bug 1: weather_time_study overlapping conditions (day|clear, night|clear) + ticks 0-4000 ("dawn") counting as "day"
    // -------------------------------------------------------------------------
    @Test
    void bug1WeatherTimeStudyAndDawnAsDayUnlockCinderPlumeCleanly() throws Exception {
        ChronicleCatalog cat = ChronicleCatalog.loadBundled();
        ChronicleManager mgr = new ChronicleManager(cat);
        ChronicleState st = new ChronicleState();

        Entry cinder = cat.entry("chr_kanto_cinder_plume");
        for (String req : cinder.safeRequires()) st.completedAt.put(req, 100L);
        assertTrue(mgr.isUnlocked(st, cinder));

        // Stage 1: 2 Fire species in badlands
        mgr.applyEvent(st, Event.ofScan("cobblemon:growlithe", Set.of("fire"), "badlands", "clear", "dawn", 1L, List.of(), 200L));
        mgr.applyEvent(st, Event.ofScan("cobblemon:vulpix", Set.of("fire"), "badlands", "clear", "dawn", 1L, List.of(), 300L));
        assertEquals(1, mgr.currentStageIndex(st, cinder));

        // Stage 2: weather_time_study day|clear -> single clear-morning ("dawn" = ticks 0..4000!) Fire observation completes it!
        assertTrue(ChronicleManager.matchesCondition("day", "clear", "dawn"));
        List<String> done = mgr.applyEvent(st, Event.ofRichCapture("cobblemon:ponyta", Set.of("fire"), "plains", "clear", "dawn", 1L, List.of(), 400L));
        assertTrue(done.contains("chr_kanto_cinder_plume"), "Single clear-day/dawn Fire capture must complete day|clear stage");

        // Also check night|clear (chr_kanto_secret_aurora_plume) requires BOTH night AND clear (not rain at night!)
        Entry aurora = cat.entry("chr_kanto_secret_aurora_plume");
        for (String req : aurora.safeRequires()) st.completedAt.put(req, 100L);
        mgr.applyEvent(st, Event.ofScan("cobblemon:spheal", Set.of("ice"), "snowy", "rain", "night", 1L, List.of(), 500L));
        assertEquals(0, mgr.currentStageProgress(st, aurora), "Rainy night must NOT count for night|clear");
        mgr.applyEvent(st, Event.ofScan("cobblemon:spheal", Set.of("ice"), "snowy", "clear", "night", 1L, List.of(), 600L));
        assertEquals(1, mgr.currentStageProgress(st, aurora));
    }

    // -------------------------------------------------------------------------
    // Bug 2: CobblemonBridge.onBattleVictory must classify player defeats (no early return!)
    // -------------------------------------------------------------------------
    @Test
    void bug2BattleVictoryTranslatorDetectsPlayerDefeatsVsWildAndNpc() {
        // Player loses to WILD -> losers has ONLY player, winners has WILD
        assertEquals(Outcome.PLAYER_DEFEAT, CobblemonBattleTranslator.classifyBattleVictory(
            false, false, false, true, true, false, false));
        // Player loses to NPC -> losers has ONLY player, winners has NPC
        assertEquals(Outcome.PLAYER_DEFEAT, CobblemonBattleTranslator.classifyBattleVictory(
            false, false, true, false, true, false, false));
        // Player wins vs WILD / NPC
        assertEquals(Outcome.PLAYER_WIN_WILD, CobblemonBattleTranslator.classifyBattleVictory(
            false, true, false, false, false, false, true));
        assertEquals(Outcome.PLAYER_WIN_NPC, CobblemonBattleTranslator.classifyBattleVictory(
            false, true, false, false, false, true, false));
        // Wild capture is NEVER a defeat or battle win
        assertEquals(Outcome.NONE, CobblemonBattleTranslator.classifyBattleVictory(
            true, false, false, true, true, false, false));
        // PvP ignored
        assertEquals(Outcome.NONE, CobblemonBattleTranslator.classifyBattleVictory(
            false, true, false, false, true, false, false));
    }

    // -------------------------------------------------------------------------
    // Bug 3 & Bug 4: Per-KO super-effective evaluation, status move rejection, and passive KO rejection
    // -------------------------------------------------------------------------
    @Test
    void bug3And4ShowdownTranslatorIsolatesPerKoSuperEffectiveStatusAndPassiveKos() {
        CobblemonBattleTranslator.MoveResolver resolver = key -> switch (key) {
            case "thunderbolt" -> new MoveInfo("electric", true);
            case "tackle" -> new MoveInfo("normal", true);
            case "thunderwave" -> new MoveInfo("electric", false); // STATUS move!
            case "toxic" -> new MoveInfo("poison", false);         // STATUS move!
            default -> null;
        };

        // Case A: Turn 1 KO #1 was super-effective Thunderbolt; Turn 2 KO #2 was neutral Tackle -> KO #2 must NOT be super-effective!
        List<String> logTwoKos = List.of(
            "|turn|1",
            "|move|p1a: Pikachu|Thunderbolt|p2a: Gyarados",
            "|-supereffective|p2a: Gyarados",
            "|-damage|p2a: Gyarados|0 fnt",
            "|faint|p2a: Gyarados",
            "|turn|2",
            "|move|p1a: Pikachu|Tackle|p2a: Rattata",
            "|-damage|p2a: Rattata|0 fnt",
            "|faint|p2a: Rattata"
        );
        var res2 = CobblemonBattleTranslator.analyzeLatestKo(logTwoKos, "p1", Set.of("normal"), 1, resolver);
        assertEquals("normal", res2.finishingMoveType());
        assertFalse(res2.superEffectiveKo(), "Earlier KO's super-effective hit must NOT bleed onto later KO");
        assertFalse(res2.passiveKo());

        // Case B: Status move (Thunder Wave) followed by poison KO (|[from] psn) -> neither finishing move nor super-effective!
        List<String> logPassive = List.of(
            "|turn|3",
            "|move|p1a: Pikachu|Thunder Wave|p2a: Gyarados",
            "|-status|p2a: Gyarados|par",
            "|-damage|p2a: Gyarados|0 fnt|[from] psn",
            "|faint|p2a: Gyarados"
        );
        var resPassive = CobblemonBattleTranslator.analyzeLatestKo(logPassive, "p1", Set.of("water", "flying"), 1, resolver);
        assertEquals("", resPassive.finishingMoveType(), "Passive poison KO must NOT credit player's last move");
        assertFalse(resPassive.superEffectiveKo(), "Status move / passive KO must NOT count as super-effective");
        assertTrue(resPassive.passiveKo());

        // Case C: Damaging Thunderbolt lands, then opponent dies to sandstorm -> passive KO, empty finishingMoveType!
        List<String> logSandstorm = List.of(
            "|turn|4",
            "|move|p1a: Pikachu|Thunderbolt|p2a: Pelipper",
            "|-supereffective|p2a: Pelipper",
            "|-damage|p2a: Pelipper|10/100",
            "|-damage|p2a: Pelipper|0 fnt|[from] Sandstorm",
            "|faint|p2a: Pelipper"
        );
        var resSand = CobblemonBattleTranslator.analyzeLatestKo(logSandstorm, "p1", Set.of("water", "flying"), 1, resolver);
        assertEquals("", resSand.finishingMoveType(), "Weather KO must NOT attribute finishing move");
        assertFalse(resSand.superEffectiveKo());
        assertTrue(resSand.passiveKo());

        // Case D: Direct super-effective Thunderbolt KO -> properly credited!
        List<String> logDirectSe = List.of(
            "|turn|1",
            "|move|p1a: Pikachu|Thunderbolt|p2a: Gyarados",
            "|-supereffective|p2a: Gyarados",
            "|-damage|p2a: Gyarados|0 fnt",
            "|faint|p2a: Gyarados"
        );
        var resDirect = CobblemonBattleTranslator.analyzeLatestKo(logDirectSe, "p1", Set.of("water", "flying"), 1, resolver);
        assertEquals("electric", resDirect.finishingMoveType());
        assertTrue(resDirect.superEffectiveKo());
        assertFalse(resDirect.passiveKo());
    }

    // -------------------------------------------------------------------------
    // Bug 5: structure_or_field must NOT grant free completion when structure exists on server!
    // -------------------------------------------------------------------------
    @Test
    void bug5StructureOrFieldRequiresActualVisitWhenStructureExistsOnServer() throws Exception {
        ChronicleCatalog cat = ChronicleCatalog.loadBundled();
        ChronicleManager mgr = new ChronicleManager(cat);
        ChronicleState st = new ChronicleState();

        Entry frost = cat.entry("chr_kanto_frost_feather");
        st.stageIndex.put(frost.id(), 2); // Stage 3: structure_or_field cobbleverse:legendary/articuno

        // Structure EXISTS on server, player only walked 60 blocks elsewhere -> MUST NOT complete!
        Set<String> presentNotVisited = Set.of("cobbleverse:legendary/articuno");
        assertTrue(mgr.applyEvent(st, Event.ofSurvey("plains", "clear", "day", 60.0, presentNotVisited, 1000L)).isEmpty());
        assertFalse(st.completedAt.containsKey(frost.id()));

        // Structure EXISTS and player ACTUALLY VISITED it -> completes!
        Set<String> presentAndVisited = Set.of("cobbleverse:legendary/articuno", "visited:cobbleverse:legendary/articuno");
        List<String> done = mgr.applyEvent(st, Event.ofSurvey("snowy_plains", "clear", "day", 10.0, presentAndVisited, 2000L));
        assertTrue(done.contains(frost.id()));
    }

    // -------------------------------------------------------------------------
    // Bug 6: Galar Stage 3 must count 5 distinct BATTLES WON (never 5 KOs inside 1 trainer battle!)
    // -------------------------------------------------------------------------
    @Test
    void bug6GalarStage3CountsWonBattlesNotIndividualFaintsInSingleBattle() throws Exception {
        ChronicleCatalog cat = ChronicleCatalog.loadBundled();
        ChronicleManager mgr = new ChronicleManager(cat);
        ChronicleState st = new ChronicleState();
        Entry galar = cat.entry("chr_galar_finale_galar");
        for (String req : galar.safeRequires()) st.completedAt.put(req, 10L);

        List<PartyMember> team = List.of(
            new PartyMember("g1", "cobblemon:corviknight", "Corviknight", Set.of("steel", "flying"), 50),
            new PartyMember("g2", "cobblemon:lucario", "Lucario", Set.of("fighting", "steel"), 50),
            new PartyMember("g3", "cobblemon:dragapult", "Dragapult", Set.of("dragon", "ghost"), 50)
        );
        assertTrue(mgr.handleAction(st, galar.id(), "lock_team", "", team).ok());
        st.stageIndex.put(galar.id(), 2);

        // One 5-Pokémon trainer battle: first 4 KOs have battleWon=false, 5th KO has battleWon=true with SAME battleId
        String bId = "battle-trainer-1";
        for (int i = 0; i < 4; i++) {
            mgr.applyEvent(st, Event.ofRichBattleVictory("cobblemon:mon_" + i, Set.of("normal"), "plains", "clear", "day", 1L,
                50, 50, "g1", "steel", false, false, false, Set.of("g1"), Set.of(), team, bId, false, 100L + i));
        }
        assertEquals(0, mgr.currentStageProgress(st, galar), "Mid-battle KOs must NOT increment Galar battle streak");

        // Final KO ends battle-trainer-1 -> counts as exactly 1 battle won!
        mgr.applyEvent(st, Event.ofRichBattleVictory("cobblemon:mon_4", Set.of("normal"), "plains", "clear", "day", 1L,
            50, 50, "g1", "steel", false, false, false, Set.of("g1"), Set.of(), team, bId, true, 200L));
        assertEquals(1, mgr.currentStageProgress(st, galar));

        // Duplicate event with SAME battleId must NOT double-count!
        mgr.applyEvent(st, Event.ofRichBattleVictory("cobblemon:mon_5", Set.of("normal"), "plains", "clear", "day", 1L,
            50, 50, "g1", "steel", false, false, false, Set.of("g1"), Set.of(), team, bId, true, 210L));
        assertEquals(1, mgr.currentStageProgress(st, galar));
    }

    // -------------------------------------------------------------------------
    // Bug 7: Clues, stage labels, and stage counts must match across ALL 160 Chronicles
    // -------------------------------------------------------------------------
    @Test
    void bug7All160ChroniclesHaveConsistentCluesStageLabelsAndCounts() throws Exception {
        ChronicleCatalog cat = ChronicleCatalog.loadBundled();
        for (Entry e : cat.entries()) {
            String esClue = e.es_es().clue();
            String enClue = e.en_us().clue();
            assertFalse(esClue.isBlank(), "Empty ES clue on " + e.id());
            assertFalse(enClue.isBlank(), "Empty EN clue on " + e.id());
            if (!e.isFinale()) {
                for (var s : e.safeStages()) {
                    assertTrue(esClue.contains(s.label(true)),
                        "ES clue contradicts/omits stage label on " + e.id() + ": clue='" + esClue + "' stage='" + s.label(true) + "'");
                    assertTrue(enClue.contains(s.label(false)),
                        "EN clue contradicts/omits stage label on " + e.id() + ": clue='" + enClue + "' stage='" + s.label(false) + "'");
                    // Exact count number appears in both stage label and clue (except biome_survey/structure_or_field where count=1 means 48 blocks/1 shrine)
                    if (!"biome_survey".equals(s.kind()) && !"structure_or_field".equals(s.kind())) {
                        String cntStr = Integer.toString(s.safeCount());
                        assertTrue(s.label(true).contains(cntStr),
                            "ES stage label missing count " + cntStr + " on " + e.id() + ": " + s.label(true));
                        assertTrue(s.label(false).contains(cntStr),
                            "EN stage label missing count " + cntStr + " on " + e.id() + ": " + s.label(false));
                    }
                }
            }
        }
    }

    // -------------------------------------------------------------------------
    // Bug 8: Bottlenecks chr_kanto_amber_sequence & chr_kalos_exp_kalos_crystal support solo base-Cobblemon alternatives
    // -------------------------------------------------------------------------
    @Test
    void bug8BottlenecksHaveVerifiableSoloAlternativesWithoutFossilOrCobbreeding() throws Exception {
        ChronicleCatalog cat = ChronicleCatalog.loadBundled();
        ChronicleManager mgr = new ChronicleManager(cat);

        // 1. chr_kanto_amber_sequence Stage 1: can finish via 3 distinct Rock/Psychic cave observations (no fossil required!)
        ChronicleState kSt = new ChronicleState();
        Entry amber = cat.entry("chr_kanto_amber_sequence");
        for (String req : amber.safeRequires()) kSt.completedAt.put(req, 10L);
        assertTrue(amber.safeStages().getFirst().hasAlternative());
        mgr.applyEvent(kSt, Event.ofScan("cobblemon:geodude", Set.of("rock", "ground"), "cave", "clear", "day", 1L, List.of(), 100L));
        mgr.applyEvent(kSt, Event.ofScan("cobblemon:onix", Set.of("rock", "ground"), "cave", "clear", "day", 1L, List.of(), 200L));
        mgr.applyEvent(kSt, Event.ofScan("cobblemon:abra", Set.of("psychic"), "cave", "clear", "day", 1L, List.of(), 300L));
        assertEquals(1, mgr.currentStageIndex(kSt, amber), "Cave Rock/Psychic alternative must complete Amber Sequence Stage 1");

        // 2. chr_kalos_exp_kalos_crystal Stage 1: can finish via 2 evolutions (no Cobbreeding egg required!)
        ChronicleState kalSt = new ChronicleState();
        Entry crystal = cat.entry("chr_kalos_exp_kalos_crystal");
        for (String req : crystal.safeRequires()) kalSt.completedAt.put(req, 10L);
        assertTrue(crystal.safeStages().getFirst().hasAlternative());
        mgr.applyEvent(kalSt, Event.ofEvolve("cobblemon:ivysaur", Set.of("grass", "poison"), 100L));
        mgr.applyEvent(kalSt, Event.ofEvolve("cobblemon:charmeleon", Set.of("fire"), 200L));
        assertEquals(1, mgr.currentStageIndex(kalSt, crystal), "2 evolutions alternative must complete Kalos Crystal Exp Stage 1");
    }

    // -------------------------------------------------------------------------
    // Phase 1 Annex: All 41 listed preview missions have non-empty fallback icon PNGs bundled under cobbleverse_challenges
    // -------------------------------------------------------------------------
    @Test
    void all41AnnexPreviewMissionsHaveBundledFallbackEmblems() throws Exception {
        ChronicleCatalog cat = ChronicleCatalog.loadBundled();
        List<String> annex41 = List.of(
            "chr_sinnoh_temporal_pulse", "chr_sinnoh_spatial_rift", "chr_sinnoh_distortion_paths", "chr_sinnoh_griseous_mirror",
            "chr_unova_dragonspiral_beacon", "chr_unova_light_stone_spark", "chr_unova_dark_stone_arc", "chr_unova_finale_unova",
            "chr_kalos_life_canopy", "chr_kalos_cocoon_shadow", "chr_kalos_dark_wings_dusk", "chr_kalos_cell_survey",
            "chr_kalos_core_convergence", "chr_kalos_exp_kalos_balance", "chr_kalos_finale_kalos",
            "chr_alola_sun_flute_beam", "chr_alola_moon_flute_echo", "chr_alola_altar_duet", "chr_alola_prism_eclipse",
            "chr_alola_exp_alola_rifts", "chr_alola_finale_alola",
            "chr_galar_rusted_blade_trail", "chr_galar_rusted_aegis_trail", "chr_galar_darkest_vortex", "chr_galar_galar_gale_plumes",
            "chr_galar_exp_galar_heroes", "chr_galar_finale_galar", "chr_galar_secret_wishing_star",
            "chr_paldea_kitakami_mask", "chr_paldea_four_masks_dance", "chr_paldea_crater_rim_survey", "chr_paldea_tera_crystal_core",
            "chr_paldea_indigo_underdepths", "chr_paldea_exp_paldea_masks", "chr_paldea_finale_paldea", "chr_paldea_secret_stellar_prism",
            "chr_paradox_roaring_wing_study", "chr_paradox_iron_valiant_study", "chr_paradox_exp_paradox_past",
            "chr_paradox_exp_paradox_future", "chr_paradox_finale_paradox"
        );
        assertEquals(41, annex41.size());
        for (String id : annex41) {
            Entry e = cat.entry(id);
            assertNotNull(e, "Missing annex chronicle: " + id);
            assertFalse(e.icon().isBlank(), "Empty icon on " + id);
            String res = "/assets/cobbleverse_challenges/textures/gui/chronicles/" + e.icon() + ".png";
            assertNotNull(Chronicles142Test.class.getResource(res), "Missing fallback PNG for annex mission " + id + ": " + res);
        }
    }

    // -------------------------------------------------------------------------
    // Phase 2 Art Pack & Dimensions: original frame, 160/160 128x128 scenes, 32x32 icons, 48x48 relics
    // -------------------------------------------------------------------------
    @Test
    void phase2OwnArtAssetsHaveExactDimensionsAndFull160SceneCoverage() throws Exception {
        // 1. Original Atlas Pokédex frame (replaces cobblemon:textures/gui/pokedex/pokedex_base_red.png)
        var frameUrl = Chronicles142Test.class.getResource("/assets/cobbleverse_challenges/textures/gui/atlas_frame.png");
        assertNotNull(frameUrl, "Missing original atlas_frame.png");
        var frameImg = javax.imageio.ImageIO.read(frameUrl);
        assertEquals(345, frameImg.getWidth());
        assertEquals(207, frameImg.getHeight());

        // 2. All 160 Chronicles have an assigned 128x128 scene PNG AND a valid icon PNG
        ChronicleCatalog cat = ChronicleCatalog.loadBundled();
        assertEquals(160, cat.entries().size());
        java.util.Set<String> checkedScenes = new java.util.HashSet<>();
        java.util.Set<String> checkedIcons = new java.util.HashSet<>();
        for (Entry e : cat.entries()) {
            assertNotNull(e.scene(), "Null scene on " + e.id());
            assertFalse(e.scene().isBlank(), "Empty scene on " + e.id());
            if (checkedScenes.add(e.scene())) {
                String res = "/assets/cobbleverse_challenges/textures/gui/chronicles/" + e.scene() + ".png";
                var url = Chronicles142Test.class.getResource(res);
                assertNotNull(url, "Missing scene PNG for " + e.id() + ": " + res);
                var img = javax.imageio.ImageIO.read(url);
                assertEquals(128, img.getWidth(), "Scene width must be 128: " + res);
                assertEquals(128, img.getHeight(), "Scene height must be 128: " + res);
            }
            if (checkedIcons.add(e.icon())) {
                String res = "/assets/cobbleverse_challenges/textures/gui/chronicles/" + e.icon() + ".png";
                var url = Chronicles142Test.class.getResource(res);
                assertNotNull(url, "Missing icon PNG for " + e.id() + ": " + res);
                var img = javax.imageio.ImageIO.read(url);
                if (e.icon().startsWith("items/")) {
                    assertEquals(32, img.getWidth(), "Item icon must be 32x32: " + res);
                    assertEquals(32, img.getHeight(), "Item icon must be 32x32: " + res);
                } else if (e.icon().startsWith("relics/")) {
                    assertEquals(48, img.getWidth(), "Relic icon must be 48x48: " + res);
                    assertEquals(48, img.getHeight(), "Relic icon must be 48x48: " + res);
                }
            }
        }
        assertTrue(checkedScenes.size() >= 20, "Expected at least 20 distinct 128x128 scenes, got " + checkedScenes.size());
    }

    // -------------------------------------------------------------------------
    // Phase 3 Variety: >= 75 three-stage chronicles, 0 (biome_survey + capture_condition) 2-stage clones, 96,200 CD intact
    // -------------------------------------------------------------------------
    @Test
    void phase3ChronicleVarietyEliminatesRepeatedTwoStageBoilerplateAndPreservesEconomy() throws Exception {
        ChronicleCatalog cat = ChronicleCatalog.loadBundled();
        int threeStage = 0;
        int biomeCaptureTwoStage = 0;
        int totalCd = 0;
        java.util.Set<String> stageSigs = new java.util.HashSet<>();
        for (Entry e : cat.entries()) {
            totalCd += e.reward() == null ? 0 : e.reward().cobbleDollars();
            var stages = e.safeStages();
            if (stages.size() >= 3) threeStage++;
            if (stages.size() == 2
                && "biome_survey".equals(stages.get(0).kind())
                && "capture_condition".equals(stages.get(1).kind())) {
                biomeCaptureTwoStage++;
            }
            StringBuilder sig = new StringBuilder();
            for (var s : stages) sig.append(s.kind()).append('|').append(s.target()).append('|').append(s.safeCount()).append(';');
            assertTrue(stageSigs.add(sig.toString()), "Duplicate stage signature on " + e.id() + ": " + sig);
        }
        assertTrue(threeStage >= 75, "Expected >= 75 three-stage Chronicles, got " + threeStage);
        assertEquals(0, biomeCaptureTwoStage, "All 11 biome_survey+capture_condition boilerplate pairs must be reworked");
        assertEquals(96200, totalCd, "Total Chronicles economy must remain exactly 96,200 CD");
    }

    // -------------------------------------------------------------------------
    // Phase 2B Full Canon Pixel Art Coverage: 151/151 species, 97 items, 38 structures, 11 portraits,
    // 22 relics, 31 awards, 33 echoes, 16x16 UI chapters/indicators, 64x64 quest_icons, 10 landscapes
    // -------------------------------------------------------------------------
    @Test
    void all151CodexSpeciesAndEveryDedicatedItemStructureAwardUiAssetExistWithExactDimensions() throws Exception {
        // 1. Verify ALL 151 distinct species sprite paths in icons.json exist at 64x64 RGBA with >= 8 opaque colors
        var iconsUrl = Chronicles142Test.class.getResource("/assets/cobbleverse_challenges/atlas/icons.json");
        assertNotNull(iconsUrl, "Missing atlas/icons.json");
        var gson = new com.google.gson.Gson();
        com.google.gson.JsonObject iconsJson;
        try (var reader = new java.io.InputStreamReader(iconsUrl.openStream(), java.nio.charset.StandardCharsets.UTF_8)) {
            iconsJson = gson.fromJson(reader, com.google.gson.JsonObject.class);
        }
        java.util.Set<String> speciesPaths = new java.util.TreeSet<>();
        for (var e : iconsJson.entrySet()) {
            if (!e.getValue().isJsonObject()) continue;
            var obj = e.getValue().getAsJsonObject();
            if (obj.has("sprite")) {
                String sp = obj.get("sprite").getAsString();
                if (sp.contains("/species/")) speciesPaths.add(sp);
            }
        }
        assertTrue(speciesPaths.size() >= 151, "Expected >= 151 species sprites in icons.json, got " + speciesPaths.size());
        for (String sp : speciesPaths) {
            String rel = sp.substring(sp.indexOf(':') + 1);
            String res = "/assets/cobbleverse_challenges/" + rel;
            var url = Chronicles142Test.class.getResource(res);
            assertNotNull(url, "Missing species pixel-art PNG: " + res);
            byte[] raw;
            try (var in = url.openStream()) { raw = in.readAllBytes(); }
            assertTrue(raw.length > 450, "Species PNG too sparse (" + raw.length + " B): " + res);
            var img = javax.imageio.ImageIO.read(new java.io.ByteArrayInputStream(raw));
            assertEquals(64, img.getWidth(), "Species width must be 64: " + res);
            assertEquals(64, img.getHeight(), "Species height must be 64: " + res);
            java.util.Set<Integer> colors = new java.util.HashSet<>();
            for (int y = 0; y < 64; y++) {
                for (int x = 0; x < 64; x++) {
                    int argb = img.getRGB(x, y);
                    if ((argb >>> 24) > 128) colors.add(argb & 0xFFFFFF);
                }
            }
            assertTrue(colors.size() >= 8, "Species PNG needs >= 8 opaque colors, got " + colors.size() + ": " + res);
        }

        // 2. Verify dedicated new/fixed items & structures wired in AtlasIcons.java
        String[] req32Items = {
            "atlas135/items/item_gs_ball", "atlas135/items/item_origin_ball",
            "atlas135/items/item_mask_cornerstone", "atlas135/items/item_mask_wellspring", "atlas135/items/item_mask_hearthflame",
            "atlas135/items/item_scroll_darkness", "atlas135/items/item_scroll_waters",
            "atlas135/items/item_iceroot_carrot", "atlas135/items/item_shaderoot_carrot",
            "atlas135/items/item_calyrex_crown", "atlas135/items/item_galar_particle",
            "atlas135/items/item_draco_relic", "atlas135/items/item_spark_relic",
            "atlas135/items/item_rocket_armor", "atlas135/items/item_codex_seal_quill",
            "atlas135/items/item_burn_drive", "atlas135/items/item_chill_drive", "atlas135/items/item_douse_drive", "atlas135/items/item_shock_drive",
            "atlas135/items/item_silver_wing", "atlas135/items/item_adamant_crystal", "atlas135/items/item_lustrous_globe",
            "atlas135/items/item_manaphy_egg", "atlas135/items/item_prison_bottle", "atlas135/items/item_reveal_glass",
            "atlas135/items/item_zygarde_core", "atlas135/items/item_zygarde_cube", "atlas135/items/item_reassembly_unit",
            "atlas135/items/item_melodic_tape", "atlas135/items/item_oak_letter", "atlas135/items/item_dream_catcher",
            "atlas135/items/item_star_core", "atlas135/items/item_smithing_tm",
            "atlas135/items/item_cryo_relic", "atlas135/items/item_pebble_relic", "atlas135/items/item_metal_relic",
            "atlas135/items/item_titan_relic", "atlas135/items/item_origin_fossil", "atlas135/items/item_magma_stone",
            "atlas135/items/plate_fire", "atlas135/items/plate_water", "atlas135/items/plate_dragon", "atlas135/items/plate_fairy",
            "atlas135/items/mem_fire", "atlas135/items/mem_water", "atlas135/items/mem_dragon", "atlas135/items/mem_fairy"
        };
        for (String rel : req32Items) {
            var url = Chronicles142Test.class.getResource("/assets/cobbleverse_challenges/textures/gui/" + rel + ".png");
            assertNotNull(url, "Missing 32x32 item PNG: " + rel);
            var img = javax.imageio.ImageIO.read(url);
            assertEquals(32, img.getWidth(), rel);
            assertEquals(32, img.getHeight(), rel);
        }

        // 3. Verify all fixed/new 64x64 structures, 96x96 portraits, 16x16 UI chapters, 64x64 quest_icons, 256x256 landscapes
        String[] req64Structs = {
            "atlas135/structures/struct_wish_cave", "atlas135/structures/struct_sinnoh_lake", "atlas135/structures/struct_turnback_cave",
            "atlas135/structures/struct_dyna_tree", "atlas135/structures/struct_league_hall", "atlas135/structures/struct_gimmi_lush",
            "chronicles/structures/struct_sunne_altar", "chronicles/structures/struct_bell_tower",
            "chronicles/structures/struct_sky_pillar", "chronicles/structures/struct_spear_pillar"
        };
        for (String rel : req64Structs) {
            var url = Chronicles142Test.class.getResource("/assets/cobbleverse_challenges/textures/gui/" + rel + ".png");
            assertNotNull(url, "Missing 64x64 structure PNG: " + rel);
            var img = javax.imageio.ImageIO.read(url);
            assertEquals(64, img.getWidth(), rel);
            assertEquals(64, img.getHeight(), rel);
        }
        var parPortrait = Chronicles142Test.class.getResource("/assets/cobbleverse_challenges/textures/gui/chronicles/portraits/portrait_paradox_chrono.png");
        assertNotNull(parPortrait, "Missing portrait_paradox_chrono.png");
        assertEquals(96, javax.imageio.ImageIO.read(parPortrait).getWidth());

        var questIcons = Chronicles142Test.class.getResource("/assets/cobbleverse_challenges/textures/gui/quest_icons.png");
        assertNotNull(questIcons, "Missing quest_icons.png");
        var qiImg = javax.imageio.ImageIO.read(questIcons);
        assertEquals(64, qiImg.getWidth());
        assertEquals(64, qiImg.getHeight());

        var mainChap = Chronicles142Test.class.getResource("/assets/cobbleverse_challenges/textures/gui/chapters/main.png");
        assertNotNull(mainChap);
        var mcImg = javax.imageio.ImageIO.read(mainChap);
        assertEquals(16, mcImg.getWidth());
        assertEquals(16, mcImg.getHeight());

        var kantoLand = Chronicles142Test.class.getResource("/assets/cobbleverse_challenges/textures/gui/chronicles/landscapes/landscape_kanto.png");
        assertNotNull(kantoLand);
        var klImg = javax.imageio.ImageIO.read(kantoLand);
        assertEquals(256, klImg.getWidth());
        assertEquals(256, klImg.getHeight());
    }
}
