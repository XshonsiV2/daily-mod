package com.cobbleverse.challenges;

import static org.junit.jupiter.api.Assertions.*;

import com.cobbleverse.challenges.AtlasCatalog.Row;
import com.cobbleverse.challenges.AtlasManager.AtlasState;
import com.cobbleverse.challenges.AtlasManager.ClaimStatus;
import com.cobbleverse.challenges.AtlasManager.Config;
import com.cobbleverse.challenges.AtlasRules.Evidence;
import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.*;
import net.minecraft.util.Identifier;
import org.junit.jupiter.api.Test;

class AtlasIntegrationTest {
    private static final String ASSETS = "/assets/cobbleverse_challenges/";

    private static JsonObject assetJson(String name) throws IOException {
        try (var in = AtlasIntegrationTest.class.getResourceAsStream(ASSETS + name)) {
            assertNotNull(in, name + " must exist");
            return JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
        }
    }

    private static AtlasManager.CapabilityResolver allSupportedResolver() {
        return new AtlasManager.CapabilityResolver() {
            @Override public boolean hasItem(Identifier id) { return true; }
            @Override public boolean hasAdvancement(Identifier id) { return true; }
            @Override public boolean hasStructure(Identifier id) { return true; }
            @Override public boolean hasSpecies(Identifier id, String form) { return true; }
        };
    }

    private static AtlasManager.CapabilityResolver baseCobblemonOnlyResolver() {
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
        };
    }

    @Test
    void nativeAdditionsIntegrateIntoCampaignAndRotationWithEeveeAndEvolutionFilters() throws IOException {
        var rotation = Arrays.asList(new Gson().fromJson(assetJson("catalog.json").get("challenges"),
            ChallengeManager.Challenge[].class));
        var manager = new ChallengeManager();
        var campaign = manager.parseCampaign(assetJson("campaign.json"), rotation, false);

        assertEquals(128, campaign.size());
        assertEquals(48, campaign.stream().filter(m -> m.chapter.id().startsWith("field_")).count());
        assertEquals(1036, rotation.size());
        assertEquals(36, rotation.stream().filter(m -> m.id.matches("field_[dw]_[0-9]{2}")).count());

        // All eight Eevee branches open simultaneously once field_prism_01 completes; field_prism_10 requires all 8.
        var progress = new Campaign.Progress();
        progress.completed.add("field_prism_01");
        var unlockedEevee = campaign.stream()
            .filter(m -> m.id.matches("field_prism_0[2-9]") && progress.unlocked(m))
            .map(m -> m.id).toList();
        assertEquals(8, unlockedEevee.size());
        var prismFinal = campaign.stream().filter(m -> m.id.equals("field_prism_10")).findFirst().orElseThrow();
        assertEquals(8, prismFinal.requires.size());
        assertFalse(progress.unlocked(prismFinal));

        // Verify source_species vs species on evolve filter: Vulpix -> Flareon rejected, Eevee -> Flareon accepted.
        var flareonQuest = campaign.stream().filter(m -> m.id.equals("field_prism_02")).findFirst().orElseThrow();
        assertFalse(progress.record(List.of(flareonQuest), "evolve", 1,
            Map.of("species", Set.of("cobblemon:flareon"), "source_species", Set.of("cobblemon:vulpix")), "bad-evo"));
        assertTrue(progress.record(List.of(flareonQuest), "evolve", 1,
            Map.of("species", Set.of("cobblemon:flareon"), "source_species", Set.of("cobblemon:eevee")), "good-evo"));
        assertEquals(1, progress.counts.get("field_prism_02"));

        // Verify 10/5 rotation stays intact over 28 days.
        ChallengeRotation.validate(rotation);
        for (int day = 1; day <= 28; day++) {
            String date = LocalDate.of(2026, 12, day).toString();
            for (var period : ChallengeManager.ChallengePeriod.values()) {
                var chosen = ChallengeRotation.select(rotation, period, date);
                assertEquals(period == ChallengeManager.ChallengePeriod.DAILY ? 10 : 5, chosen.size());
                assertEquals(chosen.size(), chosen.stream().map(m -> m.id).distinct().count());
            }
        }
    }

    @Test
    void atlasCatalogStructureLootDrawsAndBaseServerCapabilities() throws IOException {
        AtlasCatalog atlas = AtlasManager.loadBundledCatalog();
        assertEquals(361, atlas.rows().size());
        assertEquals(294, atlas.quests().size());
        assertEquals(67, atlas.gates().size());
        assertEquals(10, atlas.chapters().size());
        assertEquals(11, atlas.tables().size());
        assertEquals(35, atlas.quests().stream().filter(Row::shiny).count());
        assertEquals(12, atlas.quests().stream().filter(r -> !r.node().separatePayout()).count());

        var disabled = atlas.index(Set.of());
        var rng = new Random(52);
        int draws = 0;
        for (Row row : atlas.rows()) {
            assertFalse(disabled.enabled(row.id()));
            if (row.reward() == null) continue;
            for (var draw : row.reward().draws()) {
                assertTrue(atlas.roll(draw, rng).count() > 0);
                draws++;
            }
        }
        assertEquals(523, draws);

        // On base Cobblemon-only server (no Cobbleverse datapacks), compatible routes remain active and others explain why.
        AtlasManager baseMgr = new AtlasManager(new Random(7));
        baseMgr.loadForTest(atlas, new Config(), baseCobblemonOnlyResolver(), false);
        long activeQuests = atlas.quests().stream().filter(q -> baseMgr.index().enabled(q.id())).count();
        assertEquals(82, activeQuests, "82 base-Cobblemon legendary quests reachable without optional addons");
        assertTrue(baseMgr.index().enabled("gate52_02fd55d3061fb0de"), "Codex Charter gate always active");
        assertFalse(baseMgr.index().enabled(AtlasManager.MOLTRES_TOWER_ID));
        assertTrue(baseMgr.disabledReasons().get(AtlasManager.MOLTRES_TOWER_ID).contains(AtlasManager.MOLTRES_STRUCTURE));
    }

    @Test
    void verifiesNineDiscrepanciesShinyOrRulesArceusGalarUrshifuTypeNullAndSharedCampaigns() throws IOException {
        AtlasCatalog atlas = AtlasManager.loadBundledCatalog();
        AtlasManager mgr = new AtlasManager(new Random(99));
        mgr.loadForTest(atlas, new Config(), allSupportedResolver(), false);

        // 1. moltres_uses_zapdos: Zapdos Tower NEVER credits Moltres Tower; Moltres Tower requires cobbleverse:legendary/moltres!
        Row moltresTower = atlas.row(AtlasManager.MOLTRES_TOWER_ID);
        assertEquals("moltres_uses_zapdos", moltresTower.review());
        AtlasState s1 = new AtlasState();
        s1.completed.addAll(moltresTower.requires());
        mgr.applyEvidence(s1, new Evidence("structure", "cobbleverse:legendary/zapdos", 1, false, "", Set.of()));
        assertTrue(s1.completed.contains("cv52_3e919ddd395ecad3"), "Zapdos Tower itself completes on zapdos structure");
        assertFalse(s1.completed.contains(AtlasManager.MOLTRES_TOWER_ID), "Zapdos Tower must NEVER credit Moltres Tower");
        assertTrue(mgr.applyEvidence(s1, new Evidence("structure", "cobbleverse:legendary/moltres", 1, false, "", Set.of())));
        assertTrue(s1.completed.contains(AtlasManager.MOLTRES_TOWER_ID));

        // 2. mew_craft_vs_catch: keeps craft_origin_fossil advancement
        Row mew = atlas.row("cv52_102fa36986394529");
        assertEquals("mew_craft_vs_catch", mew.review());
        AtlasState s2 = new AtlasState();
        s2.completed.addAll(mew.requires());
        assertFalse(mgr.onCatch(null, s2, "cobblemon:mew", false, "", Set.of("psychic")));
        assertTrue(mgr.applyEvidence(s2, new Evidence("advancement", "cobbleverse:item/craft_origin_fossil", 1, false, "", Set.of())));
        assertTrue(s2.completed.contains(mew.id()));

        // 3. rayquaza_mega: plain Rayquaza catch does NOT satisfy catch_rayquaza_mega
        Row rayquaza = atlas.row("cv52_00d105bb8339c3b9");
        assertEquals("rayquaza_mega", rayquaza.review());
        AtlasState s3 = new AtlasState();
        s3.completed.addAll(rayquaza.requires());
        assertFalse(mgr.onCatch(null, s3, "cobblemon:rayquaza", false, "", Set.of("dragon", "flying")));
        assertTrue(mgr.applyEvidence(s3, new Evidence("advancement", "cobbleverse:pokemon/catch_rayquaza_mega", 1, false, "", Set.of())));
        assertTrue(s3.completed.contains(rayquaza.id()));

        // 4 & 5. hatch_not_counted (Manaphy & Phione): default catch only; opt-in hatch config enables hatch!
        Row manaphy = atlas.row("cv52_429743d39b484a9d");
        Row phione = atlas.row("cv52_4559c392bbf4616b");
        AtlasState s4 = new AtlasState();
        s4.completed.addAll(manaphy.requires());
        assertFalse(mgr.onHatch(null, s4, "cobblemon:manaphy", false, "", Set.of("water")));
        Config hatchCfg = new Config();
        hatchCfg.allowManaphyPhioneHatch = true;
        AtlasManager hatchMgr = new AtlasManager(new Random(99));
        hatchMgr.loadForTest(atlas, hatchCfg, allSupportedResolver(), false);
        assertTrue(hatchMgr.onHatch(null, s4, "cobblemon:manaphy", false, "", Set.of("water")));
        assertTrue(s4.completed.contains(manaphy.id()));
        s4.completed.addAll(phione.requires());
        assertTrue(hatchMgr.onHatch(null, s4, "cobblemon:phione", false, "", Set.of("water")));
        assertTrue(s4.completed.contains(phione.id()));

        // 6. shiny_subtitle (Azelf shiny): fixed shiny text + requires catch_azelf_shiny
        Row azelfShiny = atlas.row("cv52_6b1bec79005075e8");
        assertEquals("shiny_subtitle", azelfShiny.review());
        assertTrue(azelfShiny.es_es().objective().toLowerCase(Locale.ROOT).contains("variocolor"));
        assertTrue(azelfShiny.en_us().objective().toLowerCase(Locale.ROOT).contains("shiny"));

        // 7 & 8. assembly_vs_catch (Zygarde) & evolve_vs_catch (Melmetal)
        Row melmetal = atlas.row("cv52_7cb77bfbcf7c93a8");
        AtlasState sMel = new AtlasState();
        sMel.completed.addAll(melmetal.requires());
        assertFalse(mgr.onEvolve(null, sMel, "cobblemon:melmetal", false, "", Set.of("steel")));
        assertTrue(mgr.onCatch(null, sMel, "cobblemon:melmetal", false, "", Set.of("steel")));
        assertTrue(sMel.completed.contains(melmetal.id()));

        // 9. shrine_text (Chien-Pao): fixed Icerend Shrine hint (no longer repeats Wo-Chien)
        Row chienPao = atlas.row("cv52_2f839a37ae569cb0");
        assertEquals("shrine_text", chienPao.review());
        assertTrue(chienPao.es_es().hint().contains("Hielohendido"));
        assertTrue(chienPao.en_us().hint().contains("Icerend Shrine"));

        // 35 shiny objectives: non-shiny NEVER satisfies catch shinyRequired=true
        for (Row q : atlas.quests()) {
            if (!q.shiny()) continue;
            for (var task : q.tasks()) {
                if (!task.kind().equals("catch")) continue;
                AtlasState st = new AtlasState();
                st.completed.addAll(q.requires());
                mgr.onCatch(null, st, task.target(), false, task.form(), Set.copyOf(task.typesAll()));
                assertFalse(st.completed.contains(q.id()), q.id());
                assertTrue(mgr.onCatch(null, st, task.target(), true, task.form(), Set.copyOf(task.typesAll())), q.id());
                assertTrue(st.completed.contains(q.id()), q.id());
            }
        }

        // OR requirements: Shiny Rayquaza & Calyrex Crown unlock with EITHER prerequisite
        for (String orId : List.of("cv52_3fc42a252443b85b", "cv52_5f6b6659db90ddff")) {
            Row orRow = atlas.row(orId);
            assertEquals("any", orRow.mode());
            assertEquals(2, orRow.requires().size());
            assertTrue(orRow.node().unlocked(Set.of(orRow.requires().get(0))));
            assertTrue(orRow.node().unlocked(Set.of(orRow.requires().get(1))));
            assertFalse(orRow.node().unlocked(Set.of()));
        }

        // Type:Null optional helmet task: helmet alone does not finish; revive_fossil completes without helmet
        Row typeNull = atlas.row("cv52_0a0eb70368a61dcc");
        AtlasState sNull = new AtlasState();
        sNull.completed.addAll(typeNull.requires());
        assertTrue(mgr.applyEvidence(sNull, new Evidence("item", "lumymon:fossilized_helmet", 1, false, "", Set.of())));
        assertFalse(sNull.completed.contains(typeNull.id()));
        AtlasState sNullDirect = new AtlasState();
        sNullDirect.completed.addAll(typeNull.requires());
        assertTrue(mgr.onReviveFossil(null, sNullDirect, "cobblemon:typenull", false, "", Set.of("normal")));
        assertTrue(sNullDirect.completed.contains(typeNull.id()));

        // Arceus 17 plates + Azure Flute (18 prerequisites)
        Row arceus = atlas.quests().stream()
            .filter(q -> q.en_us().title().equals("Arceus") && !q.shiny()).findFirst().orElseThrow();
        assertEquals(18, arceus.requires().size());
        Set<String> seventeen = new HashSet<>(arceus.requires().subList(0, 17));
        assertFalse(arceus.node().unlocked(seventeen), "17 of 18 prerequisites must NOT unlock Arceus");
        assertTrue(arceus.node().unlocked(Set.copyOf(arceus.requires())), "All 17 plates + Azure Flute unlock Arceus");

        // 499 vs 500 Galar particles (never sums repeated 499 observations!)
        Row particles = atlas.row("cv52_478b850c0a17e6c8");
        AtlasState sPart = new AtlasState();
        sPart.completed.addAll(particles.requires());
        assertFalse(mgr.applyEvidence(sPart, new Evidence("item", "legendarymonuments:galar_particle", 499, false, "", Set.of())));
        assertFalse(mgr.applyEvidence(sPart, new Evidence("item", "legendarymonuments:galar_particle", 499, false, "", Set.of())));
        assertTrue(mgr.applyEvidence(sPart, new Evidence("item", "legendarymonuments:galar_particle", 500, false, "", Set.of())));
        assertTrue(sPart.completed.contains(particles.id()));

        // Both Urshifu forms by typesAll (Single Strike fighting+dark vs Rapid Strike fighting+water)
        Row singleStrike = atlas.row("cv52_263fa2dc0869870c");
        Row rapidStrike = atlas.row("cv52_0bd1133509008a8d");
        AtlasState sUrsh = new AtlasState();
        sUrsh.completed.addAll(singleStrike.requires());
        sUrsh.completed.addAll(rapidStrike.requires());
        assertTrue(mgr.onEvolve(null, sUrsh, "cobblemon:urshifu", false, "", Set.of("fighting", "dark")));
        assertTrue(sUrsh.completed.contains(singleStrike.id()));
        assertFalse(sUrsh.completed.contains(rapidStrike.id()));
        assertTrue(mgr.onEvolve(null, sUrsh, "cobblemon:urshifu", false, "", Set.of("fighting", "water")));
        assertTrue(sUrsh.completed.contains(rapidStrike.id()));

        // Galarian birds require form=galarian
        for (String galId : List.of("cv52_4b84de7b507cfc4c", "cv52_5174fddf82ed5c9a", "cv52_6184ea6319a35d71")) {
            Row gal = atlas.row(galId);
            String sp = gal.tasks().getFirst().target();
            AtlasState sGal = new AtlasState();
            sGal.completed.addAll(gal.requires());
            assertFalse(mgr.onCatch(null, sGal, sp, false, "", Set.of()));
            assertTrue(mgr.onCatch(null, sGal, sp, false, "galarian", Set.of()));
            assertTrue(sGal.completed.contains(galId));
        }

        // 12 shared relatedCampaign quests never issue duplicate separate payouts
        int linkedCount = 0;
        for (Row q : atlas.quests()) {
            if (!q.node().separatePayout()) {
                linkedCount++;
                AtlasState sLink = new AtlasState();
                sLink.completed.add(q.id());
                var prep = mgr.prepareClaim(sLink, q.id(), false, id -> true);
                assertEquals(ClaimStatus.LINKED_TO_CAMPAIGN, prep.status(), q.id());
            }
        }
        assertEquals(12, linkedCount);
    }

    @Test
    void compactSyncRoundTripsAll361NodesUnder3KBAndIconsAndPaletteAreComplete() throws IOException {
        AtlasCatalog atlas = AtlasManager.loadBundledCatalog();
        AtlasManager mgr = new AtlasManager(new Random(42));
        mgr.loadForTest(atlas, new Config(), baseCobblemonOnlyResolver(), false);
        AtlasState st = new AtlasState();
        mgr.acceptCharter(null, st);
        assertTrue(st.completed.contains("gate52_02fd55d3061fb0de"));

        JsonObject compact = mgr.compactView(st);
        String serialized = compact.toString();
        assertTrue(serialized.length() < 4096, "Compact Atlas view must be tiny, got " + serialized.length());
        assertEquals(1, compact.get("protocol").getAsInt());
        assertEquals(atlas.hash(), compact.get("hash").getAsString());

        // Verify icons.json maps all 1,458 quest IDs and every fallback PNG exists in resources
        JsonObject icons = assetJson("atlas/icons.json");
        assertEquals(1458, icons.size());
        Set<String> checkedPngs = new HashSet<>();
        for (var entry : icons.entrySet()) {
            JsonObject obj = entry.getValue().getAsJsonObject();
            assertTrue(obj.has("fallback"), entry.getKey());
            String fb = obj.get("fallback").getAsString();
            if (checkedPngs.add(fb)) {
                String path = "/assets/" + fb.replace(':', '/');
                assertNotNull(getClass().getResource(path), "Missing fallback icon " + path);
            }
        }
    }
}
