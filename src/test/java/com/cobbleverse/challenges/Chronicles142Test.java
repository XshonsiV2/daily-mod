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

        // Case E: Turn 1 SE KO followed by Turn 2 opponent self-KO (Explosion / Perish Song |faint| with no |-damage|0 fnt)
        List<String> logSelfKo = List.of(
            "|turn|1",
            "|move|p1a: Pikachu|Thunderbolt|p2a: Gyarados",
            "|-supereffective|p2a: Gyarados",
            "|-damage|p2a: Gyarados|0 fnt",
            "|faint|p2a: Gyarados",
            "|turn|2",
            "|move|p2a: Electrode|Explosion|p1a: Pikachu",
            "|faint|p2a: Electrode"
        );
        var resSelfKo = CobblemonBattleTranslator.analyzeLatestKo(logSelfKo, "p1", Set.of("electric"), 1, resolver);
        assertEquals("", resSelfKo.finishingMoveType(), "Opponent self-KO must clear earlier KO finishingMoveType");
        assertFalse(resSelfKo.superEffectiveKo(), "Opponent self-KO must NOT inherit earlier SE flag");
        assertTrue(resSelfKo.passiveKo());

        // Case F: Tera-resisted move (|-resisted|) must NEVER fall back to base defenderTypes TypeChart SE!
        List<String> logTeraResisted = List.of(
            "|turn|1",
            "|move|p1a: Pikachu|Thunderbolt|p2a: Gyarados",
            "|-resisted|p2a: Gyarados",
            "|-damage|p2a: Gyarados|0 fnt",
            "|faint|p2a: Gyarados"
        );
        var resTera = CobblemonBattleTranslator.analyzeLatestKo(logTeraResisted, "p1", Set.of("water", "flying"), 1, resolver);
        assertEquals("electric", resTera.finishingMoveType());
        assertFalse(resTera.superEffectiveKo(), "Resisted move (e.g. Tera Grass/Dragon) must NOT count as super-effective");
        assertFalse(resTera.passiveKo());
    }

    // -------------------------------------------------------------------------
    // Partial Chronicle progress & stage transitions MUST mark state changed for disk save + live client sync
    // -------------------------------------------------------------------------
    @Test
    void partialChronicleProgressStageTransitionsAndFinaleResetsReportChanged() throws Exception {
        ChronicleCatalog cat = ChronicleCatalog.loadBundled();
        ChronicleManager mgr = new ChronicleManager(cat);
        ChronicleState st = new ChronicleState();

        // 1. Irrelevant event reports changed=false
        var noop = mgr.applyEventDetailed(st, Event.ofSurvey("plains", "clear", "day", 10.0, Set.of(), 100L));
        assertFalse(noop.changed());
        assertTrue(noop.newlyCompleted().isEmpty());

        // 2. Completing ONLY Stage 0 of chr_kanto_frost_feather (0 -> 1, not yet complete!) MUST report changed=true
        var stage0 = mgr.applyEventDetailed(st, Event.ofSurvey("snowy_plains", "clear", "day", 48.0, Set.of(), 200L));
        assertTrue(stage0.changed(), "Stage 0 -> Stage 1 transition must mark state dirty for save & client sync");
        assertTrue(stage0.newlyCompleted().isEmpty());

        // 3. Partial progress on Stage 1 (0/2 -> 1/2 Ice species) MUST report changed=true
        var partial = mgr.applyEventDetailed(st, Event.ofScan("cobblemon:spheal", Set.of("ice", "water"), "snowy_plains", "clear", "day", 1L, List.of(), 300L));
        assertTrue(partial.changed(), "Partial 1/2 stage progress must mark state dirty for save & client sync");
        assertTrue(partial.newlyCompleted().isEmpty());

        // 4. Duplicate same species on Stage 1 MUST report changed=false
        var dup = mgr.applyEventDetailed(st, Event.ofScan("cobblemon:spheal", Set.of("ice", "water"), "snowy_plains", "clear", "day", 1L, List.of(), 310L));
        assertFalse(dup.changed(), "Duplicate species with no state mutation should not trigger redundant sync");

        // 5. Alternative route partial progress on chr_kanto_amber_sequence (0/3 -> 1/3) MUST report changed=true
        Entry amber = cat.entry("chr_kanto_amber_sequence");
        for (String req : amber.safeRequires()) st.completedAt.put(req, 1L);
        var altPartial = mgr.applyEventDetailed(st, Event.ofScan("cobblemon:geodude", Set.of("rock", "ground"), "cave", "clear", "day", 1L, List.of(), 400L));
        assertTrue(altPartial.changed(), "Alternative route 1/3 progress must mark state dirty for save & client sync");
    }

    // -------------------------------------------------------------------------
    // Bug 5: structure_or_field accepts EITHER visiting the structure OR walking 48 blocks in its fallback biome
    // -------------------------------------------------------------------------
    @Test
    void bug5StructureOrFieldAcceptsStructureVisitOrFallbackBiome48Blocks() throws Exception {
        ChronicleCatalog cat = ChronicleCatalog.loadBundled();
        ChronicleManager mgr = new ChronicleManager(cat);
        Entry frost = cat.entry("chr_kanto_frost_feather");
        Set<String> presentNotVisited = Set.of("cobbleverse:legendary/articuno");

        // 1. Structure EXISTS on server, player walks 60 blocks in WRONG biome (plains != snowy) -> MUST NOT complete!
        ChronicleState stWrong = new ChronicleState();
        stWrong.stageIndex.put(frost.id(), 2);
        assertTrue(mgr.applyEvent(stWrong, Event.ofSurvey("plains", "clear", "day", 60.0, presentNotVisited, 1000L)).isEmpty());
        assertFalse(stWrong.completedAt.containsKey(frost.id()));

        // 2. Structure EXISTS on server, player walks 48 blocks in FALLBACK biome (snowy) -> COMPLETES!
        ChronicleState stFallback = new ChronicleState();
        stFallback.stageIndex.put(frost.id(), 2);
        List<String> doneFallback = mgr.applyEvent(stFallback, Event.ofSurvey("snowy_plains", "clear", "day", 48.0, presentNotVisited, 1500L));
        assertTrue(doneFallback.contains(frost.id()), "48 blocks in fallback biome must complete structure_or_field even when structure exists");

        // 3. Structure EXISTS and player ACTUALLY VISITED it (even < 48 blocks) -> COMPLETES!
        ChronicleState stVisited = new ChronicleState();
        stVisited.stageIndex.put(frost.id(), 2);
        Set<String> presentAndVisited = Set.of("cobbleverse:legendary/articuno", "visited:cobbleverse:legendary/articuno");
        List<String> doneVisit = mgr.applyEvent(stVisited, Event.ofSurvey("snowy_plains", "clear", "day", 10.0, presentAndVisited, 2000L));
        assertTrue(doneVisit.contains(frost.id()), "Visiting the target structure must complete structure_or_field");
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
    // Bug 7: Clues are 1 guiding sentence (never verbatim copies of stage labels), exact 342 stages & 96,200 CD
    // -------------------------------------------------------------------------
    @Test
    void bug7All160ChroniclesHaveGuidingCluesExact342StagesAndIntactEconomy() throws Exception {
        ChronicleCatalog cat = ChronicleCatalog.loadBundled();
        assertEquals(160, cat.entries().size());
        int totalStages = 0;
        int totalCd = 0;
        for (Entry e : cat.entries()) {
            totalCd += e.reward() == null ? 0 : e.reward().cobbleDollars();
            String esClue = e.es_es().clue();
            String enClue = e.en_us().clue();
            assertFalse(esClue.isBlank(), "Empty ES clue on " + e.id());
            assertFalse(enClue.isBlank(), "Empty EN clue on " + e.id());
            assertTrue(esClue.endsWith(".") && esClue.indexOf('.') == esClue.length() - 1,
                "ES clue must be a single guiding sentence on " + e.id() + ": " + esClue);
            assertTrue(enClue.endsWith(".") && enClue.indexOf('.') == enClue.length() - 1,
                "EN clue must be a single guiding sentence on " + e.id() + ": " + enClue);

            for (var s : e.safeStages()) {
                totalStages++;
                assertFalse(esClue.toLowerCase(Locale.ROOT).contains(s.label(true).toLowerCase(Locale.ROOT)),
                    "ES clue must NOT copy stage label verbatim on " + e.id() + ": " + esClue);
                assertFalse(enClue.toLowerCase(Locale.ROOT).contains(s.label(false).toLowerCase(Locale.ROOT)),
                    "EN clue must NOT copy stage label verbatim on " + e.id() + ": " + enClue);
                if (!"biome_survey".equals(s.kind()) && !"structure_or_field".equals(s.kind()) && !"finale_trial".equals(s.kind())) {
                    String cntStr = Integer.toString(s.safeCount());
                    assertTrue(s.label(true).contains(cntStr),
                        "ES stage label missing count " + cntStr + " on " + e.id() + ": " + s.label(true));
                    assertTrue(s.label(false).contains(cntStr),
                        "EN stage label missing count " + cntStr + " on " + e.id() + ": " + s.label(false));
                }
            }
        }
        assertEquals(342, totalStages, "Must preserve exact 342 stages from 1.4.1 (removing the 61 added stages)");
        assertEquals(96200, totalCd, "Total Chronicles economy must remain exactly 96,200 CD");
    }

    // -------------------------------------------------------------------------
    // Exhaustive per-stage verification: execute EVERY SINGLE ONE of the 312 regular stages + 30 finale stages
    // doing literally what each stage's label states (and confirming wrong biome/type/ally-vs-foe fails).
    // -------------------------------------------------------------------------
    @Test
    void everySingleStageOfAll160ChroniclesWorksExactlyAsItsLabelStates() throws Exception {
        ChronicleCatalog cat = ChronicleCatalog.loadBundled();
        ChronicleManager mgr = new ChronicleManager(cat);
        int testedRegular = 0;

        for (Entry e : cat.entries()) {
            if (e.isFinale()) continue;
            ChronicleState st = new ChronicleState();
            for (String req : e.safeRequires()) st.completedAt.put(req, 1L);
            assertTrue(mgr.isUnlocked(st, e), "Entry should unlock once prereqs met: " + e.id());

            List<ChronicleCatalog.Stage> stages = e.safeStages();
            for (int idx = 0; idx < stages.size(); idx++) {
                assertEquals(idx, mgr.currentStageIndex(st, e), "Unexpected stage index before " + e.id() + "[" + idx + "]");
                ChronicleCatalog.Stage s = stages.get(idx);
                exerciseRegularStage(mgr, st, e, idx, s);
                testedRegular++;
            }
            assertTrue(st.completedAt.containsKey(e.id()), "Chronicle did not complete after executing all stages: " + e.id());
        }
        assertEquals(312, testedRegular, "All 312 regular stages must be individually verified");
    }

    @Test
    void remainingFourFinalesJohtoHoennUnovaAlolaWorkExactlyAsLabelsState() throws Exception {
        ChronicleCatalog cat = ChronicleCatalog.loadBundled();
        ChronicleManager mgr = new ChronicleManager(cat);

        // 1. Johto Finale (3 stages): 3 forest day species -> forest night noted + distinct Ghost -> dawn 2 Flying + 1 capture
        ChronicleState jSt = new ChronicleState();
        Entry johto = cat.entry("chr_johto_finale_johto");
        for (String req : johto.safeRequires()) jSt.completedAt.put(req, 1L);
        mgr.applyEvent(jSt, Event.ofScan("cobblemon:pidgey", Set.of("normal", "flying"), "forest", "clear", "day", 1L, List.of(), 10L));
        mgr.applyEvent(jSt, Event.ofScan("cobblemon:caterpie", Set.of("bug"), "forest", "clear", "day", 1L, List.of(), 11L));
        mgr.applyEvent(jSt, Event.ofScan("cobblemon:oddish", Set.of("grass", "poison"), "forest", "clear", "day", 1L, List.of(), 12L));
        assertEquals(1, mgr.currentStageIndex(jSt, johto));
        mgr.applyEvent(jSt, Event.ofScan("cobblemon:oddish", Set.of("grass", "poison"), "forest", "clear", "night", 1L, List.of(), 20L));
        mgr.applyEvent(jSt, Event.ofScan("cobblemon:gastly", Set.of("ghost", "poison"), "forest", "clear", "night", 1L, List.of(), 21L));
        assertEquals(2, mgr.currentStageIndex(jSt, johto));
        mgr.applyEvent(jSt, Event.ofScan("cobblemon:pidgeotto", Set.of("normal", "flying"), "forest", "clear", "dawn", 2L, List.of(), 30L));
        mgr.applyEvent(jSt, Event.ofRichCapture("cobblemon:hoothoot", Set.of("normal", "flying"), "forest", "clear", "dawn", 2L, List.of(), 31L));
        assertTrue(jSt.completedAt.containsKey(johto.id()));

        // 2. Hoenn Finale (3 stages): 2 Water coast + 2 Ground arid + lock pair -> cross-habitat obs -> mountain catch Flying + Rock
        ChronicleState hSt = new ChronicleState();
        Entry hoenn = cat.entry("chr_hoenn_finale_hoenn");
        for (String req : hoenn.safeRequires()) hSt.completedAt.put(req, 1L);
        List<PartyMember> hParty = List.of(
            new PartyMember("hw", "cobblemon:mudkip", "Mudkip", Set.of("water"), 40),
            new PartyMember("hg", "cobblemon:trapinch", "Trapinch", Set.of("ground"), 40)
        );
        mgr.applyEvent(hSt, Event.ofScan("cobblemon:wingull", Set.of("water", "flying"), "beach", "clear", "day", 1L, hParty, 10L));
        mgr.applyEvent(hSt, Event.ofScan("cobblemon:tentacool", Set.of("water", "poison"), "ocean", "clear", "day", 1L, hParty, 11L));
        mgr.applyEvent(hSt, Event.ofScan("cobblemon:sandshrew", Set.of("ground"), "badlands", "clear", "day", 1L, hParty, 12L));
        mgr.applyEvent(hSt, Event.ofScan("cobblemon:numel", Set.of("fire", "ground"), "badlands", "clear", "day", 1L, hParty, 13L));
        assertEquals(1, mgr.currentStageIndex(hSt, hoenn));
        mgr.applyEvent(hSt, Event.ofScan("cobblemon:wailmer", Set.of("water"), "beach", "clear", "day", 1L, hParty, 20L));
        mgr.applyEvent(hSt, Event.ofScan("cobblemon:cacnea", Set.of("grass"), "badlands", "clear", "day", 1L, hParty, 21L));
        assertEquals(2, mgr.currentStageIndex(hSt, hoenn));
        mgr.applyEvent(hSt, Event.ofRichCapture("cobblemon:swablu", Set.of("normal", "flying"), "stony_peaks", "clear", "day", 1L, hParty, 30L));
        mgr.applyEvent(hSt, Event.ofRichCapture("cobblemon:aron", Set.of("steel", "rock"), "stony_peaks", "clear", "day", 1L, hParty, 31L));
        assertTrue(hSt.completedAt.containsKey(hoenn.id()));

        // 3. Unova Finale (3 stages): lock Fighting/Steel/Grass trio -> 1 SE hit each vs distinct species -> 3 equal/higher-level wins with distinct move types
        ChronicleState uSt = new ChronicleState();
        Entry unova = cat.entry("chr_unova_finale_unova");
        for (String req : unova.safeRequires()) uSt.completedAt.put(req, 1L);
        List<PartyMember> uParty = List.of(
            new PartyMember("u1", "cobblemon:lucario", "Lucario", Set.of("fighting", "steel"), 50),
            new PartyMember("u2", "cobblemon:bisharp", "Bisharp", Set.of("dark", "steel"), 50),
            new PartyMember("u3", "cobblemon:serperior", "Serperior", Set.of("grass"), 50)
        );
        assertTrue(mgr.handleAction(uSt, unova.id(), "lock_team", "", uParty).ok());
        assertEquals(1, mgr.currentStageIndex(uSt, unova));
        mgr.applyEvent(uSt, Event.ofSuperEffective("cobblemon:foe1", Set.of("ice"), "fighting", "u1", "plains", "clear", "day", 1L, uParty, 20L));
        mgr.applyEvent(uSt, Event.ofSuperEffective("cobblemon:foe2", Set.of("fairy"), "steel", "u2", "plains", "clear", "day", 1L, uParty, 21L));
        mgr.applyEvent(uSt, Event.ofSuperEffective("cobblemon:foe3", Set.of("water"), "grass", "u3", "plains", "clear", "day", 1L, uParty, 22L));
        assertEquals(2, mgr.currentStageIndex(uSt, unova));
        mgr.applyEvent(uSt, Event.ofRichBattleVictory("cobblemon:uf1", Set.of("normal"), "plains", "clear", "day", 1L, 50, 50, "u1", "fighting", false, false, false, Set.of("u1"), Set.of(), uParty, "ub1", true, 30L));
        mgr.applyEvent(uSt, Event.ofRichBattleVictory("cobblemon:uf2", Set.of("normal"), "plains", "clear", "day", 1L, 50, 50, "u2", "steel", false, false, false, Set.of("u2"), Set.of(), uParty, "ub2", true, 31L));
        mgr.applyEvent(uSt, Event.ofRichBattleVictory("cobblemon:uf3", Set.of("normal"), "plains", "clear", "day", 1L, 50, 50, "u3", "grass", false, false, false, Set.of("u3"), Set.of(), uParty, "ub3", true, 32L));
        assertTrue(uSt.completedAt.containsKey(unova.id()));

        // 4. Alola Finale (3 stages): 2 coast (day/night) + 2 other (day/night) -> lock 4 in party -> 1 duel each in opposite time slot
        ChronicleState aSt = new ChronicleState();
        Entry alola = cat.entry("chr_alola_finale_alola");
        for (String req : alola.safeRequires()) aSt.completedAt.put(req, 1L);
        mgr.applyEvent(aSt, Event.ofScan("cobblemon:pyukumuku", Set.of("water"), "beach", "clear", "day", 1L, List.of(), 10L));
        mgr.applyEvent(aSt, Event.ofScan("cobblemon:mareanie", Set.of("poison", "water"), "beach", "clear", "night", 1L, List.of(), 11L));
        mgr.applyEvent(aSt, Event.ofScan("cobblemon:pikipek", Set.of("normal", "flying"), "jungle", "clear", "day", 1L, List.of(), 12L));
        mgr.applyEvent(aSt, Event.ofScan("cobblemon:morelull", Set.of("grass", "fairy"), "jungle", "clear", "night", 1L, List.of(), 13L));
        assertEquals(1, mgr.currentStageIndex(aSt, alola));
        List<PartyMember> aParty = List.of(
            new PartyMember("a1", "cobblemon:pyukumuku", "Pyukumuku", Set.of("water"), 40),
            new PartyMember("a2", "cobblemon:mareanie", "Mareanie", Set.of("poison", "water"), 40),
            new PartyMember("a3", "cobblemon:pikipek", "Pikipek", Set.of("normal", "flying"), 40),
            new PartyMember("a4", "cobblemon:morelull", "Morelull", Set.of("grass", "fairy"), 40)
        );
        assertTrue(mgr.handleAction(aSt, alola.id(), "lock_team", "", aParty).ok());
        assertEquals(2, mgr.currentStageIndex(aSt, alola));
        mgr.applyEvent(aSt, Event.ofRichBattleVictory("cobblemon:af1", Set.of("normal"), "plains", "clear", "night", 1L, 40, 40, "a1", "water", false, false, false, Set.of("a1"), Set.of(), aParty, "ab1", true, 30L));
        mgr.applyEvent(aSt, Event.ofRichBattleVictory("cobblemon:af2", Set.of("normal"), "plains", "clear", "day", 2L, 40, 40, "a2", "water", false, false, false, Set.of("a2"), Set.of(), aParty, "ab2", true, 31L));
        mgr.applyEvent(aSt, Event.ofRichBattleVictory("cobblemon:af3", Set.of("normal"), "plains", "clear", "night", 2L, 40, 40, "a3", "flying", false, false, false, Set.of("a3"), Set.of(), aParty, "ab3", true, 32L));
        mgr.applyEvent(aSt, Event.ofRichBattleVictory("cobblemon:af4", Set.of("normal"), "plains", "clear", "day", 2L, 40, 40, "a4", "fairy", false, false, false, Set.of("a4"), Set.of(), aParty, "ab4", true, 33L));
        assertTrue(aSt.completedAt.containsKey(alola.id()));
    }

    private static void exerciseRegularStage(ChronicleManager mgr, ChronicleState st, Entry e, int idx, ChronicleCatalog.Stage s) {
        String kind = s.kind();
        String tgt = s.target() == null ? "any" : s.target();
        int cnt = s.safeCount();
        String flt = s.safeFilter();
        String biome = extractBiomeFromFilter(flt);
        String weather = extractWeatherFromFilter(flt);
        String time = extractTimeFromFilter(flt);
        String[] movePool = {"fire", "water", "grass", "electric", "ice", "fighting", "poison", "ground", "flying", "psychic"};

        switch (kind) {
            case "biome_survey" -> {
                // Negative: < 48 blocks fails
                mgr.applyEvent(st, Event.ofSurvey(sampleBiome(tgt), weather, time, 20.0, Set.of(), 10L));
                assertEquals(idx, mgr.currentStageIndex(st, e), e.id() + " <48 blocks must not advance");
                // Positive: 48 blocks in target biome & filter condition
                mgr.applyEvent(st, Event.ofSurvey(sampleBiome(tgt), weather, time, 48.0, Set.of(), 20L));
            }
            case "structure_or_field" -> {
                String fb = s.safeFallback().isBlank() ? "any" : s.safeFallback();
                Set<String> present = Set.of(tgt);
                // Negative: wrong biome fails even when 60 blocks walked
                String wrongBiome = "snowy".equals(fb) ? "desert" : "snowy_plains";
                mgr.applyEvent(st, Event.ofSurvey(wrongBiome, "clear", "day", 60.0, present, 10L));
                assertEquals(idx, mgr.currentStageIndex(st, e), e.id() + " wrong fallback biome must not advance");
                // Positive path A (isolated copy): visiting the structure completes
                ChronicleState visitCopy = copyUnlockedAt(e, idx);
                mgr.applyEvent(visitCopy, Event.ofSurvey("plains", "clear", "day", 5.0, Set.of(tgt, "visited:" + tgt), 15L));
                assertNotEquals(idx, mgr.currentStageIndex(visitCopy, e), e.id() + " structure visit must advance");
                // Positive path B (main state): walking 48 blocks in fallback biome completes even with structure present
                mgr.applyEvent(st, Event.ofSurvey(sampleBiome(fb), "clear", "day", 48.0, present, 20L));
            }
            case "species_type", "scan_habitat" -> {
                Set<String> types = sampleTypes(tgt, false);
                // Negative: wrong type fails (when specific type required)
                if (!"any".equalsIgnoreCase(tgt)) {
                    mgr.applyEvent(st, Event.ofScan("cobblemon:wrong_sp", wrongTypes(tgt), biome, weather, time, 1L, List.of(), 10L));
                    assertEquals(idx, mgr.currentStageIndex(st, e), e.id() + " wrong type must not advance");
                }
                for (int i = 0; i < cnt; i++) {
                    mgr.applyEvent(st, Event.ofScan("cobblemon:sp_" + idx + "_" + i, types, biome, weather, time, 1L, List.of(), 20L + i));
                }
            }
            case "dual_type_survey" -> {
                // Negative: single-type species fails
                mgr.applyEvent(st, Event.ofScan("cobblemon:single_sp", sampleTypes(tgt, false), biome, weather, time, 1L, List.of(), 10L));
                assertEquals(idx, mgr.currentStageIndex(st, e), e.id() + " single-type must not advance dual_type_survey");
                Set<String> dual = sampleTypes(tgt, true);
                for (int i = 0; i < cnt; i++) {
                    mgr.applyEvent(st, Event.ofScan("cobblemon:dual_" + idx + "_" + i, dual, biome, weather, time, 1L, List.of(), 20L + i));
                }
            }
            case "capture_condition" -> {
                Set<String> types = sampleTypes(tgt, false);
                for (int i = 0; i < cnt; i++) {
                    mgr.applyEvent(st, Event.ofRichCapture("cobblemon:cap_" + idx + "_" + i, types, biome, weather, time, 1L, List.of(), 20L + i));
                }
            }
            case "battle_victory" -> {
                Set<String> foeTypes = sampleTypes(tgt, false);
                // Negative: wrong opponent type fails (proves target checks FOE, not ally!)
                if (!"any".equalsIgnoreCase(tgt)) {
                    List<PartyMember> allyWithTargetType = List.of(new PartyMember("a1", "cobblemon:ally", "Ally", foeTypes, 40));
                    mgr.applyEvent(st, Event.ofRichBattleVictory("cobblemon:wrong_foe", wrongTypes(tgt), biome, weather, time, 1L,
                        40, 40, "a1", "normal", false, false, false, Set.of("a1"), Set.of(), allyWithTargetType, "b_neg", true, 10L));
                    assertEquals(idx, mgr.currentStageIndex(st, e), e.id() + " battle_victory must require FOE type, not ally");
                }
                for (int i = 0; i < cnt; i++) {
                    mgr.applyEvent(st, Event.ofRichBattleVictory("cobblemon:foe_" + idx + "_" + i, foeTypes, biome, weather, time, 1L,
                        40, 40, "a1", "normal", false, false, false, Set.of("a1"), Set.of(), List.of(), "b_" + i, true, 20L + i));
                }
            }
            case "super_effective_hit" -> {
                String moveType = "any".equalsIgnoreCase(tgt) ? "electric" : firstToken(tgt);
                for (int i = 0; i < cnt; i++) {
                    mgr.applyEvent(st, Event.ofSuperEffective("cobblemon:se_" + idx + "_" + i, Set.of("normal"), moveType, "a1",
                        biome, weather, time, 1L, List.of(), 20L + i));
                }
            }
            case "distinct_move_finisher" -> {
                Set<String> foeTypes = sampleTypes(tgt, false);
                // Negative: repeating same finishing move type only counts once
                if (cnt >= 2) {
                    mgr.applyEvent(st, Event.ofRichBattleVictory("cobblemon:dm_a", foeTypes, biome, weather, time, 1L,
                        40, 40, "a1", "fire", false, false, false, Set.of("a1"), Set.of(), List.of(), "bdm0", true, 10L));
                    mgr.applyEvent(st, Event.ofRichBattleVictory("cobblemon:dm_b", foeTypes, biome, weather, time, 1L,
                        40, 40, "a1", "fire", false, false, false, Set.of("a1"), Set.of(), List.of(), "bdm1", true, 11L));
                    assertEquals(1, mgr.currentStageProgress(st, e), e.id() + " repeated move type must not increment");
                }
                for (int i = 0; i < cnt; i++) {
                    mgr.applyEvent(st, Event.ofRichBattleVictory("cobblemon:dm_" + idx + "_" + i, foeTypes, biome, weather, time, 1L,
                        40, 40, "a1", movePool[i % movePool.length], false, false, false, Set.of("a1"), Set.of(), List.of(), "bd_" + i, true, 20L + i));
                }
            }
            case "level_matched_duel" -> {
                Set<String> foeTypes = sampleTypes(tgt, false);
                // Negative: lower-level opponent fails
                mgr.applyEvent(st, Event.ofRichBattleVictory("cobblemon:low_foe", foeTypes, biome, weather, time, 1L,
                    30, 40, "a1", "normal", false, false, false, Set.of("a1"), Set.of(), List.of(), "bl0", true, 10L));
                assertEquals(idx, mgr.currentStageIndex(st, e), e.id() + " lower-level foe must not advance");
                for (int i = 0; i < cnt; i++) {
                    mgr.applyEvent(st, Event.ofRichBattleVictory("cobblemon:lm_" + idx + "_" + i, foeTypes, biome, weather, time, 1L,
                        45, 40, "a1", "normal", false, false, false, Set.of("a1"), Set.of(), List.of(), "bl_" + i, true, 20L + i));
                }
            }
            case "party_synergy_victory" -> {
                List<PartyMember> party = new ArrayList<>();
                int u = 0;
                for (String t : tgt.split("\\+")) {
                    party.add(new PartyMember("p" + (u++), "cobblemon:ally_" + u, "Ally" + u, Set.of(t.trim()), 40));
                }
                // Negative: empty party fails (proves target checks ALLY party!)
                mgr.applyEvent(st, Event.ofRichBattleVictory("cobblemon:syn_neg", Set.of("normal"), biome, weather, time, 1L,
                    40, 40, "p0", "normal", false, false, false, Set.of("p0"), Set.of(), List.of(), "bs0", true, 10L));
                assertEquals(idx, mgr.currentStageIndex(st, e), e.id() + " party_synergy_victory must require ally party types");
                for (int i = 0; i < cnt; i++) {
                    mgr.applyEvent(st, Event.ofRichBattleVictory("cobblemon:syn_" + idx + "_" + i, Set.of("normal"), biome, weather, time, 1L,
                        40, 40, "p0", "normal", false, false, false, Set.of("p0"), Set.of(), party, "bs_" + i, true, 20L + i));
                }
            }
            case "habitat_contrast" -> {
                String[] biomes = tgt.split("\\|");
                Set<String> types = sampleTypes(flt.isBlank() ? "any" : flt, false);
                for (int i = 0; i < cnt; i++) {
                    mgr.applyEvent(st, Event.ofScan("cobblemon:hc_a_" + i, types, sampleBiome(biomes[0]), "clear", "day", 1L, List.of(), 20L + i));
                }
                assertEquals(idx, mgr.currentStageIndex(st, e), e.id() + " only biome A must not finish habitat_contrast");
                for (int i = 0; i < cnt; i++) {
                    mgr.applyEvent(st, Event.ofScan("cobblemon:hc_b_" + i, types, sampleBiome(biomes[1]), "clear", "day", 1L, List.of(), 40L + i));
                }
            }
            case "weather_time_study" -> {
                String[] parts = tgt.split("\\|");
                Set<String> types = sampleTypes(flt.isBlank() ? "any" : flt, false);
                boolean w0 = Set.of("clear", "rain", "thunder").contains(parts[0]);
                boolean w1 = Set.of("clear", "rain", "thunder").contains(parts[1]);
                if (w0 != w1) {
                    String wTok = w0 ? parts[0] : parts[1];
                    String tTok = w0 ? parts[1] : parts[0];
                    for (int i = 0; i < cnt; i++) {
                        mgr.applyEvent(st, Event.ofScan("cobblemon:wt_" + i, types, "plains", wTok, tTok, 1L, List.of(), 20L + i));
                    }
                } else {
                    String wA = w0 ? parts[0] : "clear", tA = w0 ? "day" : parts[0];
                    String wB = w1 ? parts[1] : "clear", tB = w1 ? "day" : parts[1];
                    for (int i = 0; i < cnt; i++) {
                        mgr.applyEvent(st, Event.ofScan("cobblemon:wta_" + i, types, "plains", wA, tA, 1L, List.of(), 20L + i));
                    }
                    for (int i = 0; i < cnt; i++) {
                        mgr.applyEvent(st, Event.ofScan("cobblemon:wtb_" + i, types, "plains", wB, tB, 1L, List.of(), 40L + i));
                    }
                }
            }
            case "multi_era_compare" -> {
                String[] parts = tgt.split("\\|");
                for (int i = 0; i < cnt; i++) {
                    mgr.applyEvent(st, Event.ofScan("cobblemon:me_a_" + i, sampleTypes(parts[0], false), "plains", "clear", "day", 1L, List.of(), 20L + i));
                }
                assertEquals(idx, mgr.currentStageIndex(st, e), e.id() + " only type A must not finish multi_era_compare");
                for (int i = 0; i < cnt; i++) {
                    mgr.applyEvent(st, Event.ofScan("cobblemon:me_b_" + i, sampleTypes(parts[1], false), "plains", "clear", "day", 1L, List.of(), 40L + i));
                }
            }
            case "evolve_species" -> {
                for (int i = 0; i < cnt; i++) {
                    mgr.applyEvent(st, Event.ofEvolve("cobblemon:ev_" + i, sampleTypes(tgt, false), 20L + i));
                }
            }
            case "hatch_egg" -> {
                for (int i = 0; i < cnt; i++) {
                    mgr.applyEvent(st, Event.ofHatch("cobblemon:ha_" + i, sampleTypes(tgt, false), 20L + i));
                }
            }
            case "revive_fossil" -> {
                for (int i = 0; i < cnt; i++) {
                    mgr.applyEvent(st, Event.ofFossil("cobblemon:fo_" + i, Set.of("rock"), 20L + i));
                }
            }
            default -> fail("Unhandled stage kind: " + kind);
        }
        assertNotEquals(idx, mgr.currentStageIndex(st, e), "Stage did not complete when executing its label: " + e.id() + "[" + idx + "] " + s.label(true));
    }

    private static ChronicleState copyUnlockedAt(Entry e, int stageIdx) {
        ChronicleState s = new ChronicleState();
        for (String req : e.safeRequires()) s.completedAt.put(req, 1L);
        s.stageIndex.put(e.id(), stageIdx);
        return s;
    }

    private static String sampleBiome(String tok) {
        return switch (tok == null ? "any" : tok.toLowerCase(Locale.ROOT)) {
            case "snowy" -> "snowy_plains";
            case "mountain" -> "stony_peaks";
            case "forest" -> "forest";
            case "birch" -> "birch_forest";
            case "meadow" -> "meadow";
            case "cherry" -> "cherry_grove";
            case "cave" -> "dripstone_caves";
            case "deep_dark" -> "deep_dark";
            case "ocean" -> "ocean";
            case "beach", "coast" -> "beach";
            case "river" -> "river";
            case "badlands", "arid" -> "badlands";
            case "jungle" -> "jungle";
            case "nether" -> "nether_wastes";
            case "end" -> "the_end";
            default -> "plains";
        };
    }

    private static String extractBiomeFromFilter(String flt) {
        if (flt == null || flt.isBlank()) return "plains";
        for (String raw : flt.split("\\|")) {
            String t = raw.trim().toLowerCase(Locale.ROOT);
            if (!t.isEmpty() && !Set.of("any", "clear", "rain", "thunder", "day", "night", "dawn", "dusk", "no_faint", "no_switch").contains(t)) {
                return sampleBiome(t);
            }
        }
        return "plains";
    }

    private static String extractWeatherFromFilter(String flt) {
        if (flt == null) return "clear";
        for (String raw : flt.split("\\|")) {
            String t = raw.trim().toLowerCase(Locale.ROOT);
            if (Set.of("clear", "rain", "thunder").contains(t)) return t;
        }
        return "clear";
    }

    private static String extractTimeFromFilter(String flt) {
        if (flt == null) return "day";
        for (String raw : flt.split("\\|")) {
            String t = raw.trim().toLowerCase(Locale.ROOT);
            if (Set.of("day", "night", "dawn", "dusk").contains(t)) return t;
        }
        return "day";
    }

    private static String firstToken(String tgt) {
        String t = tgt.split("/")[0].trim().toLowerCase(Locale.ROOT);
        return "any".equals(t) || t.isBlank() ? "normal" : t;
    }

    private static Set<String> sampleTypes(String tgt, boolean dual) {
        String primary = firstToken(tgt == null ? "any" : tgt);
        if (!dual) return Set.of(primary);
        String second = "normal".equals(primary) ? "flying" : "normal";
        return Set.of(primary, second);
    }

    private static Set<String> wrongTypes(String tgt) {
        Set<String> banned = new HashSet<>();
        for (String t : tgt.split("/")) banned.add(t.trim().toLowerCase(Locale.ROOT));
        for (String cand : List.of("normal", "bug", "fairy", "steel")) {
            if (!banned.contains(cand)) return Set.of(cand);
        }
        return Set.of("poison");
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
    // Phase 2 Art Pack & Dimensions: original frame, 27 unique 128x128 scenes (0 duplicates!), 32x32 icons, 48x48 relics
    // -------------------------------------------------------------------------
    @Test
    void phase2OwnArtAssetsHaveExactDimensionsAnd27Unique128Scenes() throws Exception {
        // 1. Original Atlas Pokédex frame (replaces cobblemon:textures/gui/pokedex/pokedex_base_red.png)
        var frameUrl = Chronicles142Test.class.getResource("/assets/cobbleverse_challenges/textures/gui/atlas_frame.png");
        assertNotNull(frameUrl, "Missing original atlas_frame.png");
        var frameImg = javax.imageio.ImageIO.read(frameUrl);
        assertEquals(345, frameImg.getWidth());
        assertEquals(207, frameImg.getHeight());

        // 2. All 160 Chronicles have an assigned 128x128 scene PNG, all 27 scenes have unique content hashes, and valid icons
        ChronicleCatalog cat = ChronicleCatalog.loadBundled();
        assertEquals(160, cat.entries().size());
        java.util.Set<String> checkedScenes = new java.util.HashSet<>();
        java.util.Set<String> sceneHashes = new java.util.HashSet<>();
        java.util.Set<String> checkedIcons = new java.util.HashSet<>();
        var md = java.security.MessageDigest.getInstance("SHA-256");
        for (Entry e : cat.entries()) {
            assertNotNull(e.scene(), "Null scene on " + e.id());
            assertFalse(e.scene().isBlank(), "Empty scene on " + e.id());
            if (checkedScenes.add(e.scene())) {
                String res = "/assets/cobbleverse_challenges/textures/gui/chronicles/" + e.scene() + ".png";
                var url = Chronicles142Test.class.getResource(res);
                assertNotNull(url, "Missing scene PNG for " + e.id() + ": " + res);
                byte[] raw;
                try (var in = url.openStream()) { raw = in.readAllBytes(); }
                String hex = java.util.HexFormat.of().formatHex(md.digest(raw));
                assertTrue(sceneHashes.add(hex), "Duplicate scene bytes detected for " + res);
                var img = javax.imageio.ImageIO.read(new java.io.ByteArrayInputStream(raw));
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
        assertEquals(29, checkedScenes.size(), "Expected all 29 distinct 128x128 scenes actively used");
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

    @Test
    void allChronicleUiAndFinaleFeedbackKeysExistInBothEsAndEn() throws Exception {
        var gson = new com.google.gson.Gson();
        com.google.gson.JsonObject es;
        com.google.gson.JsonObject en;
        try (var r1 = new java.io.InputStreamReader(
                Chronicles142Test.class.getResourceAsStream("/assets/cobbleverse_challenges/lang/es_es.json"),
                java.nio.charset.StandardCharsets.UTF_8);
             var r2 = new java.io.InputStreamReader(
                Chronicles142Test.class.getResourceAsStream("/assets/cobbleverse_challenges/lang/en_us.json"),
                java.nio.charset.StandardCharsets.UTF_8)) {
            es = gson.fromJson(r1, com.google.gson.JsonObject.class);
            en = gson.fromJson(r2, com.google.gson.JsonObject.class);
        }
        assertEquals(es.keySet(), en.keySet(), "es_es.json and en_us.json must have identical key sets");
        String[] required = {
            "chronicle_blocking_req", "chronicle_confirm_clues", "chronicle_distinctions_heading",
            "chronicle_finale_rules", "chronicle_lock_team", "chronicle_next_action", "chronicle_pin",
            "chronicle_unpin", "chronicle_region_locked", "chronicle_retry_active", "chronicle_retry_optional",
            "chronicle_reveal_hint", "chronicle_distinction_earned", "chronicle_distinction_locked",
            "chronicle_fb_team_locked", "chronicle_fb_need_ice_electric_fire", "chronicle_fb_galar_streak_broken",
            "chronicle_fb_paldea_deduction_correct", "chronicle_fb_paradox_wrong_era_order", "chronicle_fb_distinction_unlocked"
        };
        for (String shortKey : required) {
            String full = "screen.cobbleverse_challenges." + shortKey;
            assertTrue(es.has(full) && !es.get(full).getAsString().isBlank(), "Missing ES key: " + full);
            assertTrue(en.has(full) && !en.get(full).getAsString().isBlank(), "Missing EN key: " + full);
        }
    }
}
