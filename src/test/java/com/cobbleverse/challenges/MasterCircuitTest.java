package com.cobbleverse.challenges;

import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

final class MasterCircuitTest {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Instant T0 = Instant.parse("2026-12-27T18:00:00Z");

    @Test
    void finisherPnxIdentifiedInSinglesDoublesSwitchAndRejectedOnPassiveKo() {
        CobblemonBattleTranslator.MoveResolver resolver = move -> switch (move) {
            case "thunderbolt" -> new CobblemonBattleTranslator.MoveInfo("electric", true);
            case "tackle" -> new CobblemonBattleTranslator.MoveInfo("normal", true);
            case "toxic" -> new CobblemonBattleTranslator.MoveInfo("poison", false);
            default -> null;
        };

        // 1. Singles direct KO
        var singles = CobblemonBattleTranslator.analyzeLatestKo(List.of(
            "|switch|p1a: Pikachu|Pikachu, L25|100/100",
            "|turn|1",
            "|move|p1a: Pikachu|Thunderbolt|p2a: Magikarp",
            "|-supereffective|p2a: Magikarp",
            "|-damage|p2a: Magikarp|0 fnt",
            "|faint|p2a: Magikarp"
        ), "p1", Set.of("water"), 1, resolver);
        assertFalse(singles.passiveKo());
        assertEquals("p1a", singles.finisherPnx());
        assertTrue(singles.superEffectiveKo());
        assertFalse(singles.switchedInBattle());

        // 2. Doubles partner p1b delivers finisher
        var doubles = CobblemonBattleTranslator.analyzeLatestKo(List.of(
            "|turn|1",
            "|move|p1a: Bulbasaur|Tackle|p2a: Caterpie",
            "|-damage|p2a: Caterpie|50/100",
            "|move|p1b: Pikachu|Thunderbolt|p2a: Caterpie",
            "|-damage|p2a: Caterpie|0 fnt",
            "|faint|p2a: Caterpie"
        ), "p1", Set.of("bug"), 2, resolver);
        assertFalse(doubles.passiveKo());
        assertEquals("p1b", doubles.finisherPnx());

        // 3. Switch-in finisher
        var switched = CobblemonBattleTranslator.analyzeLatestKo(List.of(
            "|switch|p1a: Starter|Bulbasaur, L20|100/100",
            "|turn|1",
            "|switch|p1a: Raichu|Raichu, L26|100/100",
            "|turn|2",
            "|move|p1a: Raichu|Thunderbolt|p2a: Pidgey",
            "|-supereffective|p2a: Pidgey",
            "|-damage|p2a: Pidgey|0 fnt",
            "|faint|p2a: Pidgey"
        ), "p1", Set.of("flying"), 2, resolver);
        assertFalse(switched.passiveKo());
        assertEquals("p1a", switched.finisherPnx());
        assertTrue(switched.switchedInBattle());

        // 4. Passive poison KO MUST clear finisherPnx and mark passiveKo
        var poisonKo = CobblemonBattleTranslator.analyzeLatestKo(List.of(
            "|turn|1",
            "|move|p1a: Pikachu|Thunderbolt|p2a: Oddish",
            "|-damage|p2a: Oddish|5/100",
            "|-damage|p2a: Oddish|0 fnt|[from] psn",
            "|faint|p2a: Oddish"
        ), "p1", Set.of("grass"), 1, resolver);
        assertTrue(poisonKo.passiveKo());
        assertEquals("", poisonKo.finisherPnx());
        assertFalse(poisonKo.superEffectiveKo());

        // 5. Opponent self-KO (Explosion / Perish Song -> |faint| without |-damage|0 fnt)
        var selfKo = CobblemonBattleTranslator.analyzeLatestKo(List.of(
            "|turn|1",
            "|move|p1a: Pikachu|Thunderbolt|p2a: Voltorb",
            "|-damage|p2a: Voltorb|10/100",
            "|move|p2a: Voltorb|Explosion|p1a: Pikachu",
            "|faint|p2a: Voltorb"
        ), "p1", Set.of("electric"), 1, resolver);
        assertTrue(selfKo.passiveKo());
        assertEquals("", selfKo.finisherPnx());
    }

    @Test
    void allThreeTemplatesAreViableWithoutScannerOrBattleAndNeverRepeatConsecutively() {
        for (String tpl : MasterCircuit.ALL_TEMPLATES) {
            for (boolean singleBiome : new boolean[]{ false, true }) {
                var tiles = MasterCircuit.tilesFor(tpl, singleBiome);
                assertEquals(9, tiles.size());
                // Row 0 = capture only (viable without scanner & without battle)
                for (int i = 0; i < 3; i++) assertEquals("capture", tiles.get(i).kind().category);
                // Row 1 = explore only (viable without battle)
                for (int i = 3; i < 6; i++) assertEquals("explore", tiles.get(i).kind().category);
                // Row 2 = battle only (viable without scanner)
                for (int i = 6; i < 9; i++) assertEquals("battle", tiles.get(i).kind().category);

                if (singleBiome) {
                    assertEquals(MasterCircuit.TileKind.CATCH_DISTINCT_SPECIES, tiles.get(1).kind());
                    assertEquals(3, tiles.get(1).target());
                    assertEquals(MasterCircuit.TileKind.SCAN_DISTINCT_SPECIMENS, tiles.get(3).kind());
                    assertEquals(4, tiles.get(3).target());
                } else {
                    assertEquals(MasterCircuit.TileKind.CATCH_BIOMES, tiles.get(1).kind());
                    assertEquals(MasterCircuit.TileKind.SCAN_BIOMES, tiles.get(3).kind());
                }
            }
        }

        // Precision substitutions
        var prec = MasterCircuit.tilesFor(MasterCircuit.TEMPLATE_PRECISION, false);
        assertEquals(MasterCircuit.TileKind.CATCH_SAME_SPECIES, prec.get(2).kind());
        assertEquals(MasterCircuit.TileKind.WIN_NO_SWITCH, prec.get(8).kind());

        // Expedition substitutions
        var exp = MasterCircuit.tilesFor(MasterCircuit.TEMPLATE_EXPEDITION, false);
        assertEquals(3, exp.get(3).target());
        assertEquals(MasterCircuit.TileKind.WIN_DIFFERENT_FINISHERS, exp.get(6).kind());

        // Never repeat same template two weeks in a row
        String prev = "";
        for (int w = 0; w < 24; w++) {
            String cycle = "2026-W" + w;
            String chosen = MasterCircuit.selectTemplate(cycle, MasterCircuit.ALL_TEMPLATES, prev, "test-world");
            assertNotEquals(prev, chosen, "Template must never repeat back-to-back");
            prev = chosen;
        }
    }

    @Test
    void allEightLinesUnlockFinalesAndSwitchingResetsOnlyActiveFinale() {
        MasterCircuit engine = new MasterCircuit();
        MasterCircuit.Config cfg = MasterCircuit.Config.defaults();
        UUID pid = UUID.randomUUID();
        MasterCircuit.WorldBoard board = new MasterCircuit.WorldBoard();
        board.weeklyCycle = "2026-12-21";
        board.templateId = MasterCircuit.TEMPLATE_CLASSIC;

        // Verify every single one of the 8 lines unlocks its expected finale
        for (int lineIdx = 0; lineIdx < MasterCircuit.LINES.length; lineIdx++) {
            MasterCircuit.PlayerState st = new MasterCircuit.PlayerState();
            st.normalize(board.weeklyCycle);
            var defs = MasterCircuit.tilesFor(board.templateId, false);
            for (int cell : MasterCircuit.LINES[lineIdx]) {
                st.tileProgress[cell] = defs.get(cell).target();
            }
            assertTrue(MasterCircuit.completedLines(st, board).contains(lineIdx));
            assertTrue(MasterCircuit.unlockedFinales(st, board).contains(MasterCircuit.LINE_FINALES[lineIdx]));
        }

        // Complete 2 lines simultaneously (Row 0 = capture, Row 1 = explore), start capture, make progress, then switch to explore
        MasterCircuit.PlayerState st = new MasterCircuit.PlayerState();
        st.normalize(board.weeklyCycle);
        var defs = MasterCircuit.tilesFor(board.templateId, false);
        for (int i = 0; i < 6; i++) st.tileProgress[i] = defs.get(i).target();
        assertEquals(Set.of(MasterCircuit.FINALE_CAPTURE, MasterCircuit.FINALE_EXPLORE),
            MasterCircuit.unlockedFinales(st, board));

        assertEquals(MasterCircuit.ActionResult.OK,
            engine.startOrSwitchFinale(pid, st, board, cfg, board.weeklyCycle, MasterCircuit.FINALE_CAPTURE));
        engine.onCapture(st, board, cfg, "worldA", "cap-1", "cobblemon:pidgey", "", false,
            "minecraft:plains", MasterCircuit.REQUIRED_BALL, T0);
        assertEquals("minecraft:plains", st.captureBiome);

        // Switch to explore -> resets capture progress, preserves all 6 completed tiles!
        assertEquals(MasterCircuit.ActionResult.OK,
            engine.startOrSwitchFinale(pid, st, board, cfg, board.weeklyCycle, MasterCircuit.FINALE_EXPLORE));
        assertEquals(MasterCircuit.FINALE_EXPLORE, st.activeFinale);
        assertEquals("", st.captureBiome);
        assertEquals(6, MasterCircuit.completedTileCount(st, board));
    }

    @Test
    void mixedFinaleValidatesExactUuidEvolutionDefeatAndDeduplicatesVictory() {
        MasterCircuit engine = new MasterCircuit();
        MasterCircuit.Config cfg = MasterCircuit.Config.defaults();
        UUID pid = UUID.randomUUID();
        MasterCircuit.WorldBoard board = new MasterCircuit.WorldBoard();
        board.weeklyCycle = "2026-12-21";
        board.templateId = MasterCircuit.TEMPLATE_CLASSIC;

        MasterCircuit.PlayerState st = new MasterCircuit.PlayerState();
        st.normalize(board.weeklyCycle);

        // Complete main diagonal [0, 4, 8] through real events!
        // Tile 0: 2 distinct species caught
        engine.onCapture(st, board, cfg, "worldA", "c1", "cobblemon:rattata", "", false,
            "minecraft:plains", "cobblemon:great_ball", T0);
        engine.onCapture(st, board, cfg, "worldA", "c2", "cobblemon:sentret", "", false,
            "minecraft:plains", "cobblemon:great_ball", T0);
        assertEquals(2, st.tileProgress[0]);

        // Tile 4: scan 3 distinct species (rescanning same specimen does NOT double count!)
        engine.onScan(st, board, cfg, "worldA", "s1", "cobblemon:bidoof", "", false, "minecraft:plains", T0);
        engine.onScan(st, board, cfg, "worldA", "s1", "cobblemon:bidoof", "", false, "minecraft:plains", T0);
        engine.onScan(st, board, cfg, "worldA", "s2", "cobblemon:starly", "", false, "minecraft:plains", T0);
        engine.onScan(st, board, cfg, "worldA", "s3", "cobblemon:shinx", "", false, "minecraft:plains", T0);
        assertEquals(3, st.tileProgress[4]);

        // Tile 8: win with super-effective finisher
        engine.onBattleVictory(pid, st, board, cfg, "worldA", "b-se", false, false, 20, 18,
            false, true, false, false, "starter-uuid", "cobblemon:charmander", "", false, T0);
        assertEquals(1, st.tileProgress[8]);
        assertTrue(MasterCircuit.completedLines(st, board).contains(6)); // Main diagonal!

        // Start Mixed Finale ("De desconocido a campeón")
        assertEquals(MasterCircuit.ActionResult.OK,
            engine.startOrSwitchFinale(pid, st, board, cfg, board.weeklyCycle, MasterCircuit.FINALE_MIXED));

        // 1. Scan wild Pikachu (uuid-A)
        engine.onScan(st, board, cfg, "worldA", "pikachu-A", "cobblemon:pikachu", "", true, "minecraft:forest", T0);
        assertEquals(1, st.mixedScanned.size());

        // 2. Catch a DIFFERENT Pikachu (uuid-B, same species!) -> MUST NOT advance!
        var wrongCap = engine.onCapture(st, board, cfg, "worldA", "pikachu-B", "cobblemon:pikachu", "", false,
            "minecraft:forest", MasterCircuit.REQUIRED_BALL, T0);
        assertEquals("", st.mixedCompanionUuid);
        assertEquals("circuit_fb_mixed_wrong_specimen", wrongCap.feedbackKey());

        // 3. Catch the EXACT scanned Pikachu (uuid-A) -> advances to stage 2!
        engine.onCapture(st, board, cfg, "worldA", "pikachu-A", "cobblemon:pikachu", "", true,
            "minecraft:forest", MasterCircuit.REQUIRED_BALL, T0);
        assertEquals("pikachu-A", st.mixedCompanionUuid);
        assertEquals("minecraft:forest", st.mixedOriginBiome);

        // 4. Evolve pikachu-A into Raichu -> same UUID preserved, species updated!
        assertTrue(engine.onEvolution(st, board.weeklyCycle, "pikachu-A", "cobblemon:raichu", "alolan", true));
        assertEquals("cobblemon:raichu", st.mixedCompanionSpecies);
        assertEquals("alolan", st.mixedCompanionForm);

        // 5. Defeat in battle -> companion preserved!
        var defeat = engine.onBattleDefeat(pid, st, cfg, board.weeklyCycle, false);
        assertEquals("pikachu-A", st.mixedCompanionUuid);
        assertEquals("circuit_fb_mixed_defeat_kept", defeat.feedbackKey());

        // 6. Passive KO -> rejected with explanation, companion preserved!
        var passive = engine.onBattleVictory(pid, st, board, cfg, "worldA", "b-pass", false, false, 30, 28,
            false, false, false, true, "", "", "", false, T0);
        assertFalse(passive.wonWeek());
        assertEquals("circuit_fb_ambiguous_ko", passive.feedbackKey());
        assertEquals("pikachu-A", st.mixedCompanionUuid);

        // 7. Opponent too low-level -> rejected with min level 25!
        var lowLvl = engine.onBattleVictory(pid, st, board, cfg, "worldA", "b-low", false, false, 30, 20,
            false, false, false, false, "pikachu-A", "cobblemon:raichu", "alolan", true, T0);
        assertFalse(lowLvl.wonWeek());
        assertEquals("circuit_fb_low_level", lowLvl.feedbackKey());
        assertEquals("25", lowLvl.feedbackArg());

        // 8. Different finisher -> rejected, companion preserved!
        var wrongFin = engine.onBattleVictory(pid, st, board, cfg, "worldA", "b-other", false, false, 30, 28,
            false, false, false, false, "other-uuid", "cobblemon:bulbasaur", "", false, T0);
        assertFalse(wrongFin.wonWeek());
        assertEquals("circuit_fb_mixed_wrong_finisher", wrongFin.feedbackKey());

        // 9. Exact companion uuid-A finishes valid battle -> WINS week!
        var win = engine.onBattleVictory(pid, st, board, cfg, "worldA", "b-win", false, false, 30, 28,
            false, false, false, false, "pikachu-A", "cobblemon:raichu", "alolan", true, T0);
        assertTrue(win.wonWeek());
        assertEquals(MasterCircuit.FINALE_MIXED, win.newRibbon());
        assertEquals(1, st.postcards.size());
        var card = st.postcards.getFirst();
        assertEquals("cobblemon:raichu", card.primarySpecies());
        assertEquals("alolan", card.primaryForm());
        assertTrue(card.primaryShiny());
        assertEquals("minecraft:forest", card.biome());
        assertFalse(card.goldBorder());

        // 10. Duplicate victory notification -> still ONLY 1 postcard!
        var dup = engine.onBattleVictory(pid, st, board, cfg, "worldA", "b-win", false, false, 30, 28,
            false, false, false, false, "pikachu-A", "cobblemon:raichu", "alolan", true, T0);
        assertFalse(dup.wonWeek());
        assertEquals(1, st.postcards.size());
    }

    @Test
    void captureAndExploreAndBattleFinalesFollowExactRules() {
        MasterCircuit engine = new MasterCircuit();
        MasterCircuit.Config cfg = MasterCircuit.Config.defaults();
        UUID pid = UUID.randomUUID();

        // A. Capture finale ("Pareja de hábitat")
        MasterCircuit.WorldBoard board = new MasterCircuit.WorldBoard();
        board.weeklyCycle = "2026-12-21";
        board.templateId = MasterCircuit.TEMPLATE_CLASSIC;
        MasterCircuit.PlayerState stCap = new MasterCircuit.PlayerState();
        stCap.normalize(board.weeklyCycle);
        stCap.tileProgress[0] = 2; stCap.tileProgress[1] = 2; stCap.tileProgress[2] = 1;
        assertEquals(MasterCircuit.ActionResult.OK,
            engine.startOrSwitchFinale(pid, stCap, board, cfg, board.weeklyCycle, MasterCircuit.FINALE_CAPTURE));

        // Wrong ball ignored
        assertEquals("circuit_fb_capture_ball", engine.onCapture(stCap, board, cfg, "w", "u1", "cobblemon:pidgey",
            "", false, "minecraft:plains", "cobblemon:ultra_ball", T0).feedbackKey());
        // 1st valid capture locks biome
        engine.onCapture(stCap, board, cfg, "w", "u2", "cobblemon:pidgey", "", false,
            "minecraft:plains", MasterCircuit.REQUIRED_BALL, T0);
        assertEquals("minecraft:plains", stCap.captureBiome);
        // Outside biome ignored without reset
        var wrongBiome = engine.onCapture(stCap, board, cfg, "w", "u3", "cobblemon:zubat", "", false,
            "minecraft:taiga", MasterCircuit.REQUIRED_BALL, T0);
        assertEquals("circuit_fb_capture_wrong_biome", wrongBiome.feedbackKey());
        assertEquals("minecraft:plains", stCap.captureBiome);
        // Same species ignored
        assertEquals("circuit_fb_capture_same_species", engine.onCapture(stCap, board, cfg, "w", "u4", "cobblemon:pidgey",
            "", false, "minecraft:plains", MasterCircuit.REQUIRED_BALL, T0).feedbackKey());
        // 2nd distinct species in locked biome wins!
        var capWin = engine.onCapture(stCap, board, cfg, "w", "u5", "cobblemon:rattata", "", false,
            "minecraft:plains", MasterCircuit.REQUIRED_BALL, T0);
        assertTrue(capWin.wonWeek());
        assertEquals("cobblemon:pidgey", stCap.postcards.getFirst().primarySpecies());
        assertEquals("cobblemon:rattata", stCap.postcards.getFirst().secondarySpecies());

        // B. Explore finale ("Tras la pista") — normal & single-biome
        MasterCircuit.PlayerState stExp = new MasterCircuit.PlayerState();
        stExp.normalize(board.weeklyCycle);
        stExp.tileProgress[3] = 2; stExp.tileProgress[4] = 3; stExp.tileProgress[5] = 2;
        engine.startOrSwitchFinale(pid, stExp, board, cfg, board.weeklyCycle, MasterCircuit.FINALE_EXPLORE);
        engine.onScan(stExp, board, cfg, "w", "e1", "cobblemon:eevee", "", false, "minecraft:plains", T0);
        // Duplicate specimen rejected
        assertEquals("circuit_fb_explore_duplicate",
            engine.onScan(stExp, board, cfg, "w", "e1", "cobblemon:eevee", "", false, "minecraft:forest", T0).feedbackKey());
        // Same biome rejected
        assertEquals("circuit_fb_explore_same_biome",
            engine.onScan(stExp, board, cfg, "w", "e2", "cobblemon:eevee", "", false, "minecraft:plains", T0).feedbackKey());
        // Scanning another species keeps eevee clue!
        engine.onScan(stExp, board, cfg, "w", "v1", "cobblemon:vulpix", "", false, "minecraft:taiga", T0);
        // Second eevee in different biome wins!
        var expWin = engine.onScan(stExp, board, cfg, "w", "e3", "cobblemon:eevee", "", false, "minecraft:forest", T0);
        assertTrue(expWin.wonWeek());

        // Single-biome mode Explore: 3 distinct specimens of same species in same biome
        MasterCircuit.WorldBoard singleBoard = new MasterCircuit.WorldBoard();
        singleBoard.weeklyCycle = "2026-12-21";
        singleBoard.templateId = MasterCircuit.TEMPLATE_CLASSIC;
        singleBoard.singleBiomeMode = true;
        MasterCircuit.PlayerState stSingle = new MasterCircuit.PlayerState();
        stSingle.normalize(singleBoard.weeklyCycle);
        stSingle.tileProgress[3] = 4; stSingle.tileProgress[4] = 3; stSingle.tileProgress[5] = 2;
        engine.startOrSwitchFinale(pid, stSingle, singleBoard, cfg, singleBoard.weeklyCycle, MasterCircuit.FINALE_EXPLORE);
        engine.onScan(stSingle, singleBoard, cfg, "w", "sb1", "cobblemon:wooloo", "", false, "minecraft:plains", T0);
        engine.onScan(stSingle, singleBoard, cfg, "w", "sb2", "cobblemon:wooloo", "", false, "minecraft:plains", T0);
        assertFalse(stSingle.weekWon);
        var sbWin = engine.onScan(stSingle, singleBoard, cfg, "w", "sb3", "cobblemon:wooloo", "", false, "minecraft:plains", T0);
        assertTrue(sbWin.wonWeek());

        // C. Battle finale ("Relevo") — repeated finisher, passive KO, mid-battle exit vs normal exit
        MasterCircuit.PlayerState stBat = new MasterCircuit.PlayerState();
        stBat.normalize(board.weeklyCycle);
        stBat.tileProgress[6] = 2; stBat.tileProgress[7] = 1; stBat.tileProgress[8] = 1;
        engine.startOrSwitchFinale(pid, stBat, board, cfg, board.weeklyCycle, MasterCircuit.FINALE_BATTLE);

        engine.onBattleVictory(pid, stBat, board, cfg, "w", "r1", false, false, 25, 22,
            false, false, false, false, "partner-A", "cobblemon:charizard", "", false, T0);
        assertEquals(1, stBat.relayWins);
        // Same finisher repeated -> rejected without wiping win #1
        assertEquals("circuit_fb_relay_same_finisher",
            engine.onBattleVictory(pid, stBat, board, cfg, "w", "r2", false, false, 25, 22,
                false, false, false, false, "partner-A", "cobblemon:charizard", "", false, T0).feedbackKey());
        assertEquals(1, stBat.relayWins);
        // Disconnect OUTSIDE battle -> preserves relayWins!
        assertFalse(engine.onPlayerDisconnect(pid, stBat, cfg, board.weeklyCycle));
        assertEquals(1, stBat.relayWins);
        // Start a battle and quit world MID-BATTLE -> resets ONLY relayWins, NEVER tiles!
        engine.onBattleStart(pid, false, new MasterCircuit.ActiveBattle("r-mid", 25, 25));
        assertTrue(engine.breakActiveBattlesOnWorldStop(id -> stBat, cfg, board.weeklyCycle));
        assertEquals(0, stBat.relayWins);
        assertEquals(3, MasterCircuit.completedTileCount(stBat, board));
        // Now complete clean 2-win relay with A then B!
        engine.onBattleVictory(pid, stBat, board, cfg, "w", "r3", false, false, 25, 22,
            false, false, false, false, "partner-A", "cobblemon:charizard", "", false, T0);
        var relWin = engine.onBattleVictory(pid, stBat, board, cfg, "w", "r4", false, false, 25, 22,
            false, false, false, false, "partner-B", "cobblemon:blastoise", "", false, T0);
        assertTrue(relWin.wonWeek());
        assertEquals("cobblemon:charizard", stBat.postcards.getFirst().primarySpecies());
        assertEquals("cobblemon:blastoise", stBat.postcards.getFirst().secondarySpecies());
        assertEquals(1, stBat.personalBest.get(MasterCircuit.personalBestKey(MasterCircuit.FINALE_BATTLE, false)));
    }

    @Test
    void goldBorderWorksBeforeAndAfterWinAndFourWeeksUnlockCircuitMaster() {
        MasterCircuit engine = new MasterCircuit();
        MasterCircuit.Config cfg = MasterCircuit.Config.defaults();
        UUID pid = UUID.randomUUID();

        // Check Sunday -> Monday 16:59 UTC (same week) -> Monday 17:00 UTC (next week)
        String sun = ChallengeRules.weeklyCycleKey(ZonedDateTime.of(2026, 12, 27, 23, 0, 0, 0, ZoneOffset.UTC));
        String monBefore = ChallengeRules.weeklyCycleKey(ZonedDateTime.of(2026, 12, 28, 16, 59, 0, 0, ZoneOffset.UTC));
        String monAfter = ChallengeRules.weeklyCycleKey(ZonedDateTime.of(2026, 12, 28, 17, 0, 0, 0, ZoneOffset.UTC));
        assertEquals(sun, monBefore);
        assertNotEquals(sun, monAfter);

        // 1. Win with 3 tiles, then complete remaining 6 -> upgrades postcard to gold border!
        MasterCircuit.WorldBoard w1 = MasterCircuit.ensureWorldBoard(null, cfg, "2026-12-07", "worldA");
        w1.templateId = MasterCircuit.TEMPLATE_CLASSIC;
        MasterCircuit.PlayerState st = new MasterCircuit.PlayerState();
        st.normalize(w1.weeklyCycle);
        st.tileProgress[0] = 2; st.tileProgress[1] = 2; st.tileProgress[2] = 1;
        engine.startOrSwitchFinale(pid, st, w1, cfg, w1.weeklyCycle, MasterCircuit.FINALE_CAPTURE);
        engine.onCapture(st, w1, cfg, "worldA", "w1c1", "cobblemon:pidgey", "", false, "minecraft:plains", MasterCircuit.REQUIRED_BALL, T0);
        engine.onCapture(st, w1, cfg, "worldA", "w1c2", "cobblemon:rattata", "", false, "minecraft:plains", MasterCircuit.REQUIRED_BALL, T0);
        assertTrue(st.weekWon);
        assertFalse(st.postcards.getFirst().goldBorder());

        // Complete tiles 3..8 afterwards -> gold border activates on w1 postcard!
        st.tileProgress[3] = 2; st.tileProgress[4] = 3; st.tileProgress[5] = 2;
        st.tileProgress[6] = 2; st.tileProgress[7] = 1;
        var goldOut = engine.onBattleVictory(pid, st, w1, cfg, "worldA", "w1b", false, false, 20, 20,
            false, true, false, false, "fin1", "cobblemon:pikachu", "", false, T0);
        assertTrue(goldOut.goldBorderUpgraded());
        assertTrue(st.postcards.getFirst().goldBorder());

        // 2. Week 2: complete all 9 tiles BEFORE winning explore -> postcard born with goldBorder == true!
        MasterCircuit.WorldBoard w2 = MasterCircuit.ensureWorldBoard(w1, cfg, "2026-12-14", "worldA");
        assertNotEquals(w1.templateId, w2.templateId);
        st.normalize(w2.weeklyCycle);
        assertFalse(st.weekWon);
        assertEquals(1, st.postcards.size()); // w1 postcard preserved!
        assertEquals(1, st.ribbons.size());   // w1 ribbon preserved!
        var w2Defs = MasterCircuit.tilesFor(w2.templateId, false);
        for (var d : w2Defs) st.tileProgress[d.index()] = d.target();
        engine.startOrSwitchFinale(pid, st, w2, cfg, w2.weeklyCycle, MasterCircuit.FINALE_EXPLORE);
        engine.onScan(st, w2, cfg, "worldA", "w2s1", "cobblemon:eevee", "", false, "minecraft:plains", T0);
        engine.onScan(st, w2, cfg, "worldA", "w2s2", "cobblemon:eevee", "", false, "minecraft:forest", T0);
        assertTrue(st.postcards.getFirst().goldBorder());
        assertEquals(2, st.ribbons.size());
        assertFalse(st.circuitMasterTitle);

        // 3. Week 3: win battle
        MasterCircuit.WorldBoard w3 = MasterCircuit.ensureWorldBoard(w2, cfg, "2026-12-21", "worldA");
        st.normalize(w3.weeklyCycle);
        for (var d : MasterCircuit.tilesFor(w3.templateId, false)) st.tileProgress[d.index()] = d.target();
        engine.startOrSwitchFinale(pid, st, w3, cfg, w3.weeklyCycle, MasterCircuit.FINALE_BATTLE);
        engine.onBattleVictory(pid, st, w3, cfg, "worldA", "w3b1", false, false, 20, 20, false, false, false, false, "pa", "cobblemon:gengar", "", false, T0);
        engine.onBattleVictory(pid, st, w3, cfg, "worldA", "w3b2", false, false, 20, 20, false, false, false, false, "pb", "cobblemon:snorlax", "", false, T0);
        assertEquals(3, st.ribbons.size());
        assertFalse(st.circuitMasterTitle);

        // 4. Week 4: win mixed -> unlocks Circuit Master title!
        MasterCircuit.WorldBoard w4 = MasterCircuit.ensureWorldBoard(w3, cfg, "2026-12-28", "worldA");
        st.normalize(w4.weeklyCycle);
        for (var d : MasterCircuit.tilesFor(w4.templateId, false)) st.tileProgress[d.index()] = d.target();
        engine.startOrSwitchFinale(pid, st, w4, cfg, w4.weeklyCycle, MasterCircuit.FINALE_MIXED);
        engine.onScan(st, w4, cfg, "worldA", "w4m1", "cobblemon:lucario", "", false, "minecraft:plains", T0);
        engine.onCapture(st, w4, cfg, "worldA", "w4m1", "cobblemon:lucario", "", false, "minecraft:plains", MasterCircuit.REQUIRED_BALL, T0);
        var w4Win = engine.onBattleVictory(pid, st, w4, cfg, "worldA", "w4b1", false, false, 20, 20, false, false, false, false, "w4m1", "cobblemon:lucario", "", false, T0);
        assertTrue(w4Win.unlockedMasterTitle());
        assertTrue(st.circuitMasterTitle);
        assertEquals(4, st.ribbons.size());
        assertEquals(4, st.postcards.size());
    }

    @Test
    void invalidConfigFallsBackWithoutOverwritingAndLegacyStateLoadsCleanly(@TempDir Path dir) throws IOException {
        Path badCfg = dir.resolve("circuito.json");
        String invalidJson = "{ \"enabled\": true, \"enabled_templates\": [\"bogus_template\"] }";
        Files.writeString(badCfg, invalidJson, StandardCharsets.UTF_8);

        MasterCircuit.Config loaded = MasterCircuit.Config.loadOrDefault(badCfg, GSON);
        assertTrue(loaded.isEnabled());
        assertEquals(MasterCircuit.ALL_TEMPLATES, loaded.enabledTemplates());
        assertEquals(invalidJson, Files.readString(badCfg, StandardCharsets.UTF_8),
            "Invalid circuito.json must NEVER be overwritten");

        // Template change applies next weekly cycle, NOT mid-week
        MasterCircuit.Config onlyExp = new MasterCircuit.Config();
        onlyExp.enabled = true;
        onlyExp.enabled_templates = List.of(MasterCircuit.TEMPLATE_EXPEDITION);
        MasterCircuit.WorldBoard active = new MasterCircuit.WorldBoard();
        active.weeklyCycle = "2026-12-21";
        active.templateId = MasterCircuit.TEMPLATE_CLASSIC;
        assertSame(active, MasterCircuit.ensureWorldBoard(active, onlyExp, "2026-12-21", "w"));
        MasterCircuit.WorldBoard rotated = MasterCircuit.ensureWorldBoard(active, onlyExp, "2026-12-28", "w");
        assertEquals(MasterCircuit.TEMPLATE_EXPEDITION, rotated.templateId());

        // Legacy 1.2.0/1.4.2 state JSON without circuitBoard/circuit loads cleanly!
        UUID playerId = UUID.randomUUID();
        Path legacyState = dir.resolve("state.json");
        Files.writeString(legacyState, """
            {
              "schemaVersion": 1,
              "dailyCycle": "2026-12-26",
              "weeklyCycle": "2026-12-21",
              "players": {
                "%s": {
                  "dailyCycle": "2026-12-26",
                  "weeklyCycle": "2026-12-21",
                  "trainer": { "missions": 12, "bestStreak": 4 }
                }
              }
            }
            """.formatted(playerId), StandardCharsets.UTF_8);
        ChallengeManager manager = new ChallengeManager();
        assertTrue(manager.loadStateFrom(legacyState));
        assertTrue(manager.hasPlayerForTest(playerId));
        assertEquals(12, manager.trainerForTest(playerId).missions);
    }

    @Test
    void spanishAndEnglishCircuitLangKeysMatchExactly() throws IOException {
        Path langDir = Path.of("src/main/resources/assets/cobbleverse_challenges/lang");
        JsonObject es = JsonParser.parseString(Files.readString(langDir.resolve("es_es.json"), StandardCharsets.UTF_8)).getAsJsonObject();
        JsonObject en = JsonParser.parseString(Files.readString(langDir.resolve("en_us.json"), StandardCharsets.UTF_8)).getAsJsonObject();

        List<String> esCircuitKeys = es.keySet().stream().filter(k -> k.contains("circuit")).sorted().toList();
        List<String> enCircuitKeys = en.keySet().stream().filter(k -> k.contains("circuit")).sorted().toList();
        assertFalse(esCircuitKeys.isEmpty());
        assertEquals(esCircuitKeys, enCircuitKeys, "es_es and en_us must define identical Master Circuit translation keys");
    }
}
