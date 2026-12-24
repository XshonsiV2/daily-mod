package com.cobbleverse.challenges;

import static org.junit.jupiter.api.Assertions.*;

import com.cobbleverse.challenges.AtlasCatalog.Row;
import com.cobbleverse.challenges.AtlasManager.AtlasState;
import com.cobbleverse.challenges.AtlasManager.ClaimStatus;
import com.cobbleverse.challenges.AtlasManager.Config;
import com.cobbleverse.challenges.atlas133.CodexGuide;
import com.cobbleverse.challenges.atlas133.CodexGuide.State;
import com.cobbleverse.challenges.atlas133.CodexRoutes;
import com.cobbleverse.challenges.atlas133.CodexRoutes.Capability;
import com.cobbleverse.challenges.atlas133.CodexRoutes.Entry;
import com.cobbleverse.challenges.atlas133.CodexRoutes.Event;
import com.cobbleverse.challenges.atlas133.CodexRoutes.Point;
import com.cobbleverse.challenges.atlas133.CodexRoutes.Route;
import com.google.gson.Gson;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.*;
import net.minecraft.util.Identifier;
import org.junit.jupiter.api.Test;

class Codex133Test {
    private static AtlasManager.CapabilityResolver baseServerWithBiomesAndSpawns(boolean legendarySpawns, boolean mewtwoFossil) {
        return new AtlasManager.CapabilityResolver() {
            @Override public boolean hasItem(Identifier id) {
                return id.getNamespace().equals("minecraft") || id.getNamespace().equals("cobblemon");
            }
            @Override public boolean hasAdvancement(Identifier id) {
                return id.getNamespace().equals("minecraft");
            }
            @Override public boolean hasStructure(Identifier id) {
                return id.getNamespace().equals("minecraft") || id.getNamespace().equals("cobblemon");
            }
            @Override public boolean hasSpecies(Identifier id, String form) {
                return id.getNamespace().equals("cobblemon");
            }
            @Override public Capability biomeAvailability(Identifier id) {
                return id.getNamespace().equals("minecraft") ? Capability.VERIFIED : Capability.MISSING;
            }
            @Override public Capability wildSpeciesAvailability(int requiredDistinct) {
                return Capability.VERIFIED;
            }
            @Override public Capability naturalSpawnAvailability(Identifier speciesId, String requiredForm) {
                if (!speciesId.getNamespace().equals("cobblemon")) return Capability.MISSING;
                return legendarySpawns ? Capability.VERIFIED : Capability.UNKNOWN;
            }
            @Override public Capability fossilAvailability(Identifier speciesId, boolean shiny) {
                return mewtwoFossil && speciesId.toString().equals("cobblemon:mewtwo")
                    ? Capability.VERIFIED : Capability.MISSING;
            }
        };
    }

    @Test
    void loads93RoutesMatchesCatalogWithMoltresOverrideAndPreservesDefaultOriginalMode() throws IOException {
        AtlasCatalog catalog = AtlasManager.loadBundledCatalog();
        Map<String, Entry> routes = AtlasManager.loadBundledRoutes();
        assertEquals(93, routes.size());

        long surveys = routes.values().stream().filter(e -> e.kind().equals("survey")).count();
        long species = routes.values().stream().filter(e -> e.kind().equals("species")).count();
        long catches = routes.values().stream().filter(e -> e.kind().equals("catch")).count();
        long fossils = routes.values().stream().filter(e -> e.kind().equals("revive_fossil")).count();
        assertEquals(39, surveys);
        assertEquals(8, species);
        assertEquals(44, catches);
        assertEquals(2, fossils);

        // Moltres Tower override must align with routes.json target cobbleverse:legendary/moltres
        Entry moltresEntry = routes.get(AtlasManager.MOLTRES_TOWER_ID);
        assertNotNull(moltresEntry);
        assertEquals(AtlasManager.MOLTRES_STRUCTURE, moltresEntry.sourceTarget());

        // Default mode (enableAlternativeExpeditions=false): zero FIELD routes, exact 82 original base quests active!
        AtlasManager defaultMgr = new AtlasManager(new Random(133));
        defaultMgr.loadForTest(catalog, new Config(), baseServerWithBiomesAndSpawns(true, true), false);
        assertEquals(0, defaultMgr.routesByNode().values().stream().filter(r -> r == Route.FIELD).count());
        long defaultActive = catalog.quests().stream().filter(q -> defaultMgr.index().enabled(q.id())).count();
        assertEquals(82, defaultActive);

        // Opt-in mode WITHOUT legendary spawns/mewtwo fossil: biome surveys & training gates activate,
        // while unspawnable legendaries stay UNVERIFIED (never creating impossible quests!).
        Config optIn = new Config();
        optIn.enableAlternativeExpeditions = true;
        AtlasManager safeAltMgr = new AtlasManager(new Random(133));
        safeAltMgr.loadForTest(catalog, optIn, baseServerWithBiomesAndSpawns(false, false), false);
        long fieldSurveys = safeAltMgr.routesByNode().entrySet().stream()
            .filter(e -> e.getValue() == Route.FIELD && routes.get(e.getKey()).kind().equals("survey")).count();
        assertTrue(fieldSurveys > 0, "Reachable biome survey routes activate in opt-in mode");
        assertEquals(Route.UNVERIFIED, safeAltMgr.routesByNode().get("cv52_57644f9d5d425090"),
            "Articuno without verified spawn stays UNVERIFIED, not impossible FIELD");
        assertEquals(Route.UNAVAILABLE, safeAltMgr.routesByNode().get("cv52_319866cde3c64773"),
            "Mewtwo revive without fossil recipe stays UNAVAILABLE");

        // Opt-in mode WITH verified spawns + fossil: catch & revive alternatives activate cleanly
        AtlasManager fullAltMgr = new AtlasManager(new Random(133));
        fullAltMgr.loadForTest(catalog, optIn, baseServerWithBiomesAndSpawns(true, true), false);
        assertEquals(Route.FIELD, fullAltMgr.routesByNode().get("cv52_57644f9d5d425090"));
        assertEquals(Route.FIELD, fullAltMgr.routesByNode().get(AtlasManager.MOLTRES_TOWER_ID));
    }

    @Test
    void testsSurveyDistanceAntiFlightSpeciesDedupKantoVsGalarAndReviveVsCatch() throws IOException {
        AtlasCatalog catalog = AtlasManager.loadBundledCatalog();
        Config optIn = new Config();
        optIn.enableAlternativeExpeditions = true;
        AtlasManager mgr = new AtlasManager(new Random(133));
        mgr.loadForTest(catalog, optIn, baseServerWithBiomesAndSpawns(true, true), false);

        // 1. Survey route (Articuno Tower -> snowy_plains, 3 points >= 64 blocks apart, grounded/swimming only)
        String articunoTowerId = "cv52_57401dde6a08a5cb";
        assertEquals(Route.FIELD, mgr.routesByNode().get(articunoTowerId));
        AtlasState st = new AtlasState();
        mgr.acceptCharter(null, st);
        // Airborne point rejected
        assertFalse(mgr.applyFieldEvent(st, new Event("survey", "minecraft:snowy_plains", false, "", null,
            new Point("minecraft:overworld", 0, 0), false)));
        // First valid grounded point
        assertTrue(mgr.applyFieldEvent(st, new Event("survey", "minecraft:snowy_plains", false, "", null,
            new Point("minecraft:overworld", 0, 0), true)));
        // 63 blocks away rejected (< 64)
        assertFalse(mgr.applyFieldEvent(st, new Event("survey", "minecraft:snowy_plains", false, "", null,
            new Point("minecraft:overworld", 63, 0), true)));
        // Different dimension rejected vs prior point
        assertFalse(mgr.applyFieldEvent(st, new Event("survey", "minecraft:snowy_plains", false, "", null,
            new Point("minecraft:the_nether", 200, 0), true)));
        // Second valid point at 64 blocks
        assertTrue(mgr.applyFieldEvent(st, new Event("survey", "minecraft:snowy_plains", false, "", null,
            new Point("minecraft:overworld", 64, 0), true)));
        assertFalse(st.completed.contains(articunoTowerId));
        // Third valid point completes the survey node (and clears partial record)
        assertTrue(mgr.applyFieldEvent(st, new Event("survey", "minecraft:snowy_plains", false, "", null,
            new Point("minecraft:overworld", 128, 0), true)));
        assertTrue(st.completed.contains(articunoTowerId));

        // 2. Kanto Articuno catch alternative (unlocked after Articuno Tower!):
        //    Galarian Articuno NEVER substitutes Kanto; shiny Articuno requires shiny=true!
        String articunoId = "cv52_57644f9d5d425090";
        String articunoShinyId = "cv52_3ad8315e4a9e02da";
        assertEquals(Route.FIELD, mgr.routesByNode().get(articunoId));
        assertEquals(Route.FIELD, mgr.routesByNode().get(articunoShinyId));
        // Galarian catch must NOT complete Kanto Articuno
        mgr.onCatch(null, st, "cobblemon:articuno", false, "galarian", Set.of("psychic", "flying"));
        assertFalse(st.completed.contains(articunoId), "Galarian Articuno must never substitute Kanto form");
        // Normal Kanto catch completes Articuno (but NOT shiny Articuno!)
        assertTrue(mgr.onCatch(null, st, "cobblemon:articuno", false, "", Set.of("ice", "flying")));
        assertTrue(st.completed.contains(articunoId));
        assertFalse(st.completed.contains(articunoShinyId));
        // Shared campaign link STILL refuses duplicate Codex payout!
        assertEquals(ClaimStatus.LINKED_TO_CAMPAIGN, mgr.prepareClaim(st, articunoId, false, id -> true).status());
        // Shiny Kanto catch completes shiny Articuno
        assertTrue(mgr.onCatch(null, st, "cobblemon:articuno", true, "", Set.of("ice", "flying")));
        assertTrue(st.completed.contains(articunoShinyId));
        assertEquals(ClaimStatus.OK, mgr.prepareClaim(st, articunoShinyId, false, id -> true).status());

        // 3 & 4. Regional training gate (species wild_victory, 6 distinct wild species)
        //        and Mewtwo revive_fossil alternative (on a server with mod items + Mewtwo fossil, without cobbleverse structures/advancements):
        AtlasManager.CapabilityResolver withItems = new AtlasManager.CapabilityResolver() {
            @Override public boolean hasItem(Identifier id) { return true; }
            @Override public boolean hasAdvancement(Identifier id) { return id.getNamespace().equals("minecraft"); }
            @Override public boolean hasStructure(Identifier id) { return false; }
            @Override public boolean hasSpecies(Identifier id, String form) { return id.getNamespace().equals("cobblemon"); }
            @Override public Capability biomeAvailability(Identifier id) { return Capability.VERIFIED; }
            @Override public Capability wildSpeciesAvailability(int n) { return Capability.VERIFIED; }
            @Override public Capability naturalSpawnAvailability(Identifier id, String f) { return Capability.VERIFIED; }
            @Override public Capability fossilAvailability(Identifier id, boolean s) { return Capability.VERIFIED; }
        };
        AtlasManager itemsMgr = new AtlasManager(new Random(133));
        itemsMgr.loadForTest(catalog, optIn, withItems, false);

        String kantoLeagueGate = "gate52_0e787685d592affc";
        assertEquals(Route.FIELD, itemsMgr.routesByNode().get(kantoLeagueGate));
        AtlasState sGate = new AtlasState();
        sGate.completed.addAll(catalog.row(kantoLeagueGate).requires());
        assertTrue(itemsMgr.onWildVictory(null, sGate, "cobblemon:pidgey"));
        assertFalse(itemsMgr.onWildVictory(null, sGate, "cobblemon:pidgey"), "Duplicate species must not count twice");
        for (String sp : List.of("cobblemon:rattata", "cobblemon:caterpie", "cobblemon:weedle", "cobblemon:ekans", "cobblemon:pikachu")) {
            assertTrue(itemsMgr.onWildVictory(null, sGate, sp));
        }
        assertTrue(sGate.completed.contains(kantoLeagueGate));

        String mewtwoId = "cv52_319866cde3c64773";
        AtlasState sMewtwo = new AtlasState();
        sMewtwo.completed.addAll(catalog.row(mewtwoId).requires());
        assertEquals(Route.FIELD, itemsMgr.routesByNode().get(mewtwoId));
        itemsMgr.onCatch(null, sMewtwo, "cobblemon:mewtwo", false, "", Set.of("psychic"));
        assertFalse(sMewtwo.completed.contains(mewtwoId), "Catching Mewtwo must NOT satisfy revive_fossil");
        assertTrue(itemsMgr.onReviveFossil(null, sMewtwo, "cobblemon:mewtwo", false, "", Set.of("psychic")));
        assertTrue(sMewtwo.completed.contains(mewtwoId));

        // 5. Mode toggle preserves completed & claimed progress even when alternatives are disabled later!
        AtlasManager revertedMgr = new AtlasManager(new Random(133));
        revertedMgr.loadForTest(catalog, new Config(), baseServerWithBiomesAndSpawns(false, false), false);
        var guideStates = revertedMgr.guide().states(revertedMgr.index().enabledIds(), st.completed);
        assertEquals(State.DONE, guideStates.get(articunoShinyId), "Completed mission remains DONE after disabling alternatives");
        assertEquals(ClaimStatus.OK, revertedMgr.prepareClaim(st, articunoShinyId, false, id -> true).status(),
            "Earned reward remains claimable once after mode toggle");
    }

    @Test
    void codexGuideLayoutTotalsSearchAndPortraitMotionWorkAcrossAll10Regions() throws IOException {
        AtlasCatalog catalog = AtlasManager.loadBundledCatalog();
        CodexGuide guide = AtlasManager.buildGuide(catalog);
        Set<String> allIds = new HashSet<>(catalog.orderedRows().stream().map(Row::id).toList());
        var states = guide.states(allIds, Set.of());

        var totals = guide.totals("", states);
        assertEquals(294, totals.all());
        assertEquals(294, totals.accessible());
        assertEquals(0, totals.completed());
        assertEquals(35, totals.shiny());

        int totalSlots = 0;
        for (var ch : catalog.chapters()) {
            var slots = guide.layout(ch.id());
            assertFalse(slots.isEmpty(), ch.id());
            Set<String> coords = new HashSet<>();
            for (var s : slots) assertTrue(coords.add(s.column() + ":" + s.row()), s.id());
            totalSlots += slots.size();
        }
        assertEquals(294, totalSlots);

        assertEquals(35, guide.search(Map.of(), states, "", "", "", null, true).size());
        assertEquals(1.0f, CodexGuide.portrait(500, true).scale());
        assertEquals(0.0f, CodexGuide.portrait(500, true).offsetY());
        assertNotEquals(0.0f, CodexGuide.portrait(500, false).offsetY());
    }

    @Test
    void rotationRemainsIdenticalAcross28Days8WeeksAndTwoUtc1700ResetBoundaries() throws IOException {
        List<ChallengeManager.Challenge> catalog;
        try (var in = getClass().getResourceAsStream("/assets/cobbleverse_challenges/catalog.json")) {
            assertNotNull(in);
            var root = JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
            assertEquals(7, root.get("catalog_version").getAsInt());
            catalog = Arrays.asList(new Gson().fromJson(root.get("challenges"), ChallengeManager.Challenge[].class));
        }
        assertEquals(1036, catalog.size());

        // 28 consecutive daily cycles -> deterministic, 10 unique slots, exact order repeatable
        for (int day = 0; day < 28; day++) {
            String key = LocalDate.of(2026, 12, 1).plusDays(day).toString();
            var first = ChallengeRotation.select(catalog, ChallengeManager.ChallengePeriod.DAILY, key);
            var second = ChallengeRotation.select(catalog, ChallengeManager.ChallengePeriod.DAILY, key);
            assertEquals(10, first.size());
            assertEquals(ChallengeManager.challengeIds(first), ChallengeManager.challengeIds(second));
        }

        // 8 consecutive weekly cycles -> deterministic, 5 unique slots
        for (int week = 0; week < 8; week++) {
            String key = LocalDate.of(2026, 11, 2).plusWeeks(week).toString();
            var first = ChallengeRotation.select(catalog, ChallengeManager.ChallengePeriod.WEEKLY, key);
            var second = ChallengeRotation.select(catalog, ChallengeManager.ChallengePeriod.WEEKLY, key);
            assertEquals(5, first.size());
            assertEquals(ChallengeManager.challengeIds(first), ChallengeManager.challengeIds(second));
        }

        // Two UTC 17:00 reset boundaries (daily + Monday weekly rollover)
        ZonedDateTime beforeDaily = ZonedDateTime.of(2026, 12, 23, 16, 59, 59, 0, ZoneOffset.UTC);
        ZonedDateTime atDaily = ZonedDateTime.of(2026, 12, 23, 17, 0, 0, 0, ZoneOffset.UTC);
        assertEquals("2026-12-22", ChallengeManager.dailyCycleKey(beforeDaily));
        assertEquals("2026-12-23", ChallengeManager.dailyCycleKey(atDaily));

        ZonedDateTime beforeWeekly = ZonedDateTime.of(2026, 12, 28, 16, 59, 59, 0, ZoneOffset.UTC);
        ZonedDateTime atWeekly = ZonedDateTime.of(2026, 12, 28, 17, 0, 0, 0, ZoneOffset.UTC);
        assertEquals("2026-12-21", ChallengeManager.weeklyCycleKey(beforeWeekly));
        assertEquals("2026-12-28", ChallengeManager.weeklyCycleKey(atWeekly));

        // Compact 1.3.3 Atlas sync stays tiny (< 5 KB) with partial counts & route bitsets
        AtlasCatalog atlas = AtlasManager.loadBundledCatalog();
        Config optIn = new Config();
        optIn.enableAlternativeExpeditions = true;
        AtlasManager mgr = new AtlasManager(new Random(7));
        mgr.loadForTest(atlas, optIn, baseServerWithBiomesAndSpawns(false, false), false);
        AtlasState st = new AtlasState();
        mgr.acceptCharter(null, st);
        mgr.applyFieldEvent(st, new Event("survey", "minecraft:snowy_plains", false, "", null,
            new Point("minecraft:overworld", 0, 0), true));
        String compact = mgr.compactView(st).toString();
        assertTrue(compact.length() < 5120, "Compact 1.3.3 Atlas sync must stay tiny, got " + compact.length());
        assertTrue(compact.contains("\"fieldRoutes\""));
        assertTrue(compact.contains("\"partial\""));
    }
}
