package com.cobbleverse.challenges;

import com.cobblemon.mod.common.Cobblemon;
import com.cobblemon.mod.common.api.events.CobblemonEvents;
import com.cobblemon.mod.common.api.events.pokemon.PokemonCapturedEvent;
import com.cobblemon.mod.common.api.pokemon.PokemonSpecies;
import com.cobblemon.mod.common.entity.pokeball.EmptyPokeBallEntity;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.util.Set;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.util.Identifier;

public final class CompanionGameTest implements FabricGameTest {
    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE)
    public void firstPartyMemberAndReturningPcOwner(TestContext context) {
        var storage = Cobblemon.INSTANCE.getStorage();
        var player = context.createMockCreativeServerPlayerInWorld();
        var initial = snapshot(player);
        context.assertEquals(128, initial.getAsJsonArray("main").size(), "Complete campaign loaded");
        context.assertEquals(10, initial.getAsJsonArray("daily").size(), "Daily board loaded");
        context.assertEquals(5, initial.getAsJsonArray("weekly").size(), "Weekly board loaded");
        context.assertTrue(initial.has("atlas") && initial.getAsJsonObject("atlas").get("loaded").getAsBoolean(), "Legendary Codex loaded");
        context.assertEquals(0, companionProgress(initial), "Empty party and PC grant no progress");

        var partner = PokemonSpecies.getByIdentifier(Identifier.of("cobblemon", "bulbasaur")).create(5);
        context.assertTrue(storage.getParty(player).add(partner), "Added partner to the party");
        var gained = snapshot(player);
        context.assertEquals(1, companionProgress(gained), "Party addition emitted a gain event");
        CobbleverseChallenges.manager().onJoin(player);
        context.assertEquals(gained.getAsJsonObject("trainer").get("totalXp").getAsLong(),
            snapshot(player).getAsJsonObject("trainer").get("totalXp").getAsLong(), "Join does not award XP again");

        var returning = context.createMockCreativeServerPlayerInWorld();
        var legend = PokemonSpecies.getByIdentifier(Identifier.of("cobblemon", "mewtwo")).create(70);
        context.assertTrue(storage.getPC(returning).add(legend), "Added a Pokémon directly to the PC");
        context.assertFalse(storage.getParty(returning).iterator().hasNext(), "Returning player's party is empty");
        CobbleverseChallenges.manager().onJoin(returning);
        context.assertEquals(1, companionProgress(snapshot(returning)), "PC ownership counts on join");

        var normal = CobblemonBridge.captureTargets(partner, null, "cobblemon:poke_ball");
        context.assertFalse(normal.containsKey("category"), "An ordinary catch is not legendary");
        var legendary = CobblemonBridge.captureTargets(legend, "minecraft:plains", "cobblemon:ultra_ball");
        context.assertEquals(Set.of("legendary"), legendary.get("category"), "Real legendary species label");
        context.assertEquals(Set.of("cobblemon:mewtwo"), legendary.get("species"), "Capture retains species");
        context.assertEquals(Set.of("minecraft:plains"), legendary.get("biome"), "Capture retains habitat");
        context.assertEquals(Set.of("cobblemon:ultra_ball"), legendary.get("ball"), "Capture retains ball");
        context.complete();
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE)
    public void permanentClaimsAndEarlyLegendaryProgress(TestContext context) {
        var manager = CobbleverseChallenges.manager();
        var player = context.createMockCreativeServerPlayerInWorld();
        var other = context.createMockCreativeServerPlayerInWorld();
        var wallet = (fr.harmex.cobbledollars.common.utils.CobbleDollarsPlayer) player;
        var initial = wallet.cobbleDollars$getCobbleDollars();
        var partner = PokemonSpecies.getByIdentifier(Identifier.of("cobblemon", "articuno")).create(50);
        context.assertTrue(Cobblemon.INSTANCE.getStorage().getParty(player).add(partner), "Party member added");
        String id = "main_companion_1";
        var first = snapshot(player);
        context.assertEquals(0, progress(first, "main_storm_2"), "Ownership is not a legendary capture");
        context.assertTrue(manager.claim(player, id), "First reward accepted");
        context.assertFalse(manager.claim(player, id), "Repeated claim refused");
        context.assertEquals(initial.add(java.math.BigInteger.valueOf(750)), wallet.cobbleDollars$getCobbleDollars(),
            "Exactly one payment");
        var facts = CobblemonBridge.captureTargets(partner, "minecraft:plains", "cobblemon:ultra_ball");
        manager.record(player, "catch_unique", 1, facts, "cobblemon:articuno");
        manager.record(player, "catch_unique", 1, facts, "cobblemon:articuno");
        var next = snapshot(player);
        context.assertEquals(1, progress(next, "main_storm_2"), "Locked capture is recorded");
        context.assertEquals(1, progress(next, "main_legends_2"), "A species only counts once");
        context.assertFalse(manager.claim(player, "main_storm_2"), "Cannot pay for locked quests");
        context.assertEquals(0, progress(snapshot(other), "main_legends_2"), "Progress is private per UUID");
        context.assertEquals(0, companionProgress(snapshot(other)), "Other player has no partner");
        context.assertTrue(manager.reloadCatalog(), "World configuration reloads");
        context.assertFalse(manager.claim(player, id), "Reload retains claims");
        context.assertEquals(1, progress(snapshot(player), "main_storm_2"), "Reload retains the capture");
        context.assertTrue(manager.snapshot(player).length() < 150000, "Journal fits the payload with history headroom");
        context.complete();
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE)
    public void allLegendaryCaptureEventsReachTheirQuests(TestContext context) {
        var player = context.createMockCreativeServerPlayerInWorld();
        String[][] routes = {
            {"storm", "articuno", "zapdos", "moltres"},
            {"tower", "raikou", "entei", "suicune"},
            {"tides", "kyogre", "groudon", "rayquaza"},
            {"cosmos", "dialga", "palkia", "giratina"}
        };
        int distinct = 0;
        for (String[] route : routes) {
            for (int i = 1; i < route.length; i++) {
                String id = "main_" + route[0] + "_" + (i + 1);
                context.assertEquals(0, progress(snapshot(player), id), "Other species do not advance " + id);
                var pokemon = PokemonSpecies.getByIdentifier(Identifier.of("cobblemon", route[i])).create(70);
                var ball = new EmptyPokeBallEntity(player.getWorld());
                var event = new PokemonCapturedEvent(pokemon, player, ball);
                CobblemonEvents.POKEMON_CAPTURED.post(event);
                CobblemonEvents.POKEMON_CAPTURED.post(event);
                var state = snapshot(player);
                context.assertEquals(1, progress(state, id), "Capture registered for " + route[i]);
                context.assertEquals(Math.min(++distinct, 3), progress(state, "main_legends_2"),
                    "Only distinct legendary species count toward the trio");
                context.assertFalse(CobbleverseChallenges.manager().claim(player, id), "Prerequisites still apply");
            }
        }
        context.complete();
    }

    private static int progress(JsonObject snapshot, String id) {
        return snapshot.getAsJsonArray("main").asList().stream().map(row -> row.getAsJsonObject())
            .filter(row -> id.equals(row.get("id").getAsString()))
            .findFirst().orElseThrow().get("progress").getAsInt();
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE)
    public void twoPlayersClaimInOneTickWithoutDoubleCredit(TestContext context) {
        var manager = CobbleverseChallenges.manager();
        var first = context.createMockCreativeServerPlayerInWorld();
        var second = context.createMockCreativeServerPlayerInWorld();
        var players = java.util.List.of(first, second);
        var initial = new java.util.HashMap<java.util.UUID, java.math.BigInteger>();
        for (var player : players) {
            var wallet = (fr.harmex.cobbledollars.common.utils.CobbleDollarsPlayer) player;
            initial.put(player.getUuid(), wallet.cobbleDollars$getCobbleDollars());
            var partner = PokemonSpecies.getByIdentifier(Identifier.of("cobblemon", "bulbasaur")).create(5);
            Cobblemon.INSTANCE.getStorage().getParty(player).add(partner);
        }
        for (var player : players) {
            context.assertTrue(manager.claim(player, "main_companion_1"), "Independent claim");
        }
        for (var player : players.reversed()) {
            context.assertFalse(manager.claim(player, "main_companion_1"), "Same tick replay rejected");
            var wallet = (fr.harmex.cobbledollars.common.utils.CobbleDollarsPlayer) player;
            context.assertEquals(initial.get(player.getUuid()).add(java.math.BigInteger.valueOf(750)),
                wallet.cobbleDollars$getCobbleDollars(), "Exactly one payout per player");
            context.assertEquals(1, snapshot(player).getAsJsonArray("history").size(), "One history entry");
        }
        context.complete();
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE)
    public void legendaryCodexCharterCaptureFossilClaimAndCompactSnapshot(TestContext context) {
        var manager = CobbleverseChallenges.manager();
        var player = context.createMockCreativeServerPlayerInWorld();
        var wallet = (fr.harmex.cobbledollars.common.utils.CobbleDollarsPlayer) player;
        var initialBalance = wallet.cobbleDollars$getCobbleDollars();

        // 1. Capture daily & weekly boards BEFORE interacting with Codex
        var beforeBoards = snapshot(player);
        String dailyBefore = beforeBoards.getAsJsonArray("daily").toString();
        String weeklyBefore = beforeBoards.getAsJsonArray("weekly").toString();

        // 2. Accept Codex Charter on server -> must NOT alter daily or weekly boards!
        context.assertTrue(manager.acceptAtlasCharter(player), "Charter accepted once");
        context.assertFalse(manager.acceptAtlasCharter(player), "Charter acceptance is idempotent");
        var afterCharter = snapshot(player);
        context.assertEquals(dailyBefore, afterCharter.getAsJsonArray("daily").toString(), "Signing Codex never alters daily board");
        context.assertEquals(weeklyBefore, afterCharter.getAsJsonArray("weekly").toString(), "Signing Codex never alters weekly board");

        // 3. Capture a Paradox Pokémon (Great Tusk) via real Cobblemon event
        var paradox = PokemonSpecies.getByIdentifier(Identifier.of("cobblemon", "greattusk")).create(60);
        var ball = new EmptyPokeBallEntity(player.getWorld());
        CobblemonEvents.POKEMON_CAPTURED.post(new PokemonCapturedEvent(paradox, player, ball));

        String greatTuskId = manager.atlas().catalog().quests().stream()
            .filter(q -> q.tasks().stream().anyMatch(t -> t.target().equals("cobblemon:greattusk")))
            .findFirst().orElseThrow().id();
        var beforeClaim = snapshot(player);
        String dailyBeforeClaim = beforeClaim.getAsJsonArray("daily").toString();
        String weeklyBeforeClaim = beforeClaim.getAsJsonArray("weekly").toString();
        context.assertTrue(manager.claimAtlas(player, greatTuskId), "Great Tusk Codex reward claimed");
        context.assertFalse(manager.claimAtlas(player, greatTuskId), "Duplicate Codex claim rejected");
        context.assertTrue(wallet.cobbleDollars$getCobbleDollars().compareTo(initialBalance) >= 0, "Wallet preserved or increased");
        var afterClaim = snapshot(player);
        context.assertEquals(dailyBeforeClaim, afterClaim.getAsJsonArray("daily").toString(), "Claiming Codex never alters daily board");
        context.assertEquals(weeklyBeforeClaim, afterClaim.getAsJsonArray("weekly").toString(), "Claiming Codex never alters weekly board");

        // 4. Verify snapshot length remains well below 262,144 char networking limit
        String payload = manager.snapshot(player);
        context.assertTrue(payload.length() < 160000, "Snapshot with 128 main + 10/5 + compact 1.3.3 atlas fits comfortably: " + payload.length());
        context.complete();
    }

    private static JsonObject snapshot(ServerPlayerEntity player) {
        return JsonParser.parseString(CobbleverseChallenges.manager().snapshot(player)).getAsJsonObject();
    }

    private static int companionProgress(JsonObject snapshot) {
        return progress(snapshot, "main_companion_1");
    }
}
