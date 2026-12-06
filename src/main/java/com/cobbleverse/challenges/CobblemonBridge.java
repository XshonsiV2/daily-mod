package com.cobbleverse.challenges;

import com.cobblemon.mod.common.api.Priority;
import com.cobblemon.mod.common.api.battles.model.actor.ActorType;
import com.cobblemon.mod.common.api.events.CobblemonEvents;
import com.cobblemon.mod.common.api.events.battles.BattleFaintedEvent;
import com.cobblemon.mod.common.api.events.battles.BattleVictoryEvent;
import com.cobblemon.mod.common.api.events.pokemon.ExperienceGainedEvent;
import com.cobblemon.mod.common.api.events.pokemon.PokemonCapturedEvent;
import com.cobblemon.mod.common.api.events.pokemon.healing.PokemonHealedEvent;
import com.cobblemon.mod.common.api.events.pokedex.scanning.PokemonScannedEvent;
import com.cobblemon.mod.common.api.pokemon.experience.BattleExperienceSource;
import com.cobblemon.mod.common.api.reactive.Observable;
import com.cobblemon.mod.common.api.types.ElementalType;
import com.cobblemon.mod.common.pokemon.Pokemon;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.function.Consumer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;

public final class CobblemonBridge {
    private static final ConcurrentLinkedQueue<PendingHeal> PENDING_HEALS = new ConcurrentLinkedQueue<>();

    private CobblemonBridge() {
    }

    public static void register() {
        bind(CobblemonEvents.POKEMON_CAPTURED, CobblemonBridge::onCaptured);
        bind(CobblemonEvents.POKEMON_SCANNED, CobblemonBridge::onScanned);
        bind(CobblemonEvents.EVOLUTION_COMPLETE, event -> record(event.getPokemon().getOwnerPlayer(), "evolve"));
        bind(CobblemonEvents.TRADE_EVENT_POST, event -> {
            recordUuid(event.getTradeParticipant1().getUuid(), "trade");
            recordUuid(event.getTradeParticipant2().getUuid(), "trade");
        });
        bind(CobblemonEvents.COLLECT_EGG, event -> {
            if (!event.isCanceled()) record(event.getPlayer(), "breed");
        });
        bind(CobblemonEvents.HATCH_EGG_POST, event -> record(event.getPlayer(), "hatch"));
        bind(CobblemonEvents.BATTLE_VICTORY, CobblemonBridge::onBattleVictory);
        bind(CobblemonEvents.BATTLE_FAINTED, CobblemonBridge::onBattleFainted);
        bind(CobblemonEvents.EXPERIENCE_GAINED_EVENT_POST, CobblemonBridge::onExperience);
        bind(CobblemonEvents.APRICORN_HARVESTED, event -> record(event.getPlayer(), "apricorn"));
        bind(CobblemonEvents.BERRY_HARVEST, event -> {
            if (!event.getDrops().isEmpty()) record(event.getPlayer(), "berry");
        });
        bind(CobblemonEvents.POKEMON_HEALED, CobblemonBridge::onHealing);
        ServerTickEvents.END_SERVER_TICK.register(CobblemonBridge::finishHeals);
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> PENDING_HEALS.clear());
    }

    private static <T> void bind(Observable<T> observable, Consumer<T> handler) {
        Consumer<T> safeHandler = event -> {
            try {
                handler.accept(event);
            } catch (RuntimeException exception) {
                CobbleverseChallenges.LOGGER.error("Could not process Cobblemon event {}.", event.getClass().getSimpleName(), exception);
            }
        };
        observable.subscribe(Priority.LOWEST, safeHandler);
    }

    private static void onCaptured(PokemonCapturedEvent event) {
        ServerPlayerEntity player = event.getPlayer();
        Pokemon pokemon = event.getPokemon();
        ChallengeManager manager = CobbleverseChallenges.manager();
        manager.recordPokemon(player, "catch", pokemonTypes(pokemon), pokemon.getUuid());
        manager.recordUnique(player, "catch_unique", pokemon.getSpecies().getResourceIdentifier().toString());
        player.getWorld().getBiome(event.getPokeBallEntity().getBlockPos()).getKey().ifPresent(key ->
            manager.recordUnique(player, "habitat_catch", key.getValue().toString()));
    }

    private static void onScanned(PokemonScannedEvent event) {
        var scanned = event.getScannedPokemonEntityData();
        Pokemon pokemon = scanned.getPokemon();
        if (!event.isOwned() && pokemon != null && pokemon.isWild()) {
            CobbleverseChallenges.manager().recordUnique(event.getPlayer(), "scan",
                scanned.getApparentSpecies().getResourceIdentifier().toString());
        }
    }

    private static void onExperience(ExperienceGainedEvent.Post event) {
        if (event.getSource() instanceof BattleExperienceSource source && !source.getBattle().isPvP()
            && event.getCurrentLevel() > event.getPreviousLevel()) {
            CobbleverseChallenges.manager().record(event.getPokemon().getOwnerPlayer(), "train",
                event.getCurrentLevel() - event.getPreviousLevel());
        }
    }

    private static void onBattleVictory(BattleVictoryEvent event) {
        if (event.getWasWildCapture() || event.getLosers().stream().noneMatch(actor -> actor.getType() == ActorType.NPC)) return;
        Set<UUID> winners = new HashSet<>();
        event.getWinners().forEach(actor -> actor.getPlayerUUIDs().forEach(winners::add));
        for (UUID winner : winners) {
            withPlayer(winner, player -> CobbleverseChallenges.manager().recordUnique(player, "battle",
                event.getBattle().getBattleId().toString()));
        }
    }

    private static void onBattleFainted(BattleFaintedEvent event) {
        var defeated = event.getKilled();
        var actor = defeated.getActor();
        Pokemon pokemon = defeated.getOriginalPokemon();
        if (actor.getType() == ActorType.PLAYER) {
            for (var opponent : event.getBattle().getActors()) {
                if (opponent.getSide() != actor.getSide() && opponent.getType() == ActorType.WILD) {
                    UUID owner = pokemon.getOwnerUUID();
                    if (owner != null) {
                        withPlayer(owner, player -> CobbleverseChallenges.manager().noteBattleFaint(player, pokemon.getUuid()));
                    }
                    break;
                }
            }
            return;
        }
        if (actor.getType() != ActorType.WILD) return;
        Set<UUID> opponents = new HashSet<>();
        for (var opponent : event.getBattle().getActors()) {
            if (opponent.getSide() != actor.getSide()) opponent.getPlayerUUIDs().forEach(opponents::add);
        }
        Set<String> types = pokemonTypes(pokemon);
        String species = pokemon.getSpecies().getResourceIdentifier().toString();
        for (UUID opponent : opponents) {
            withPlayer(opponent, player -> {
                ChallengeManager manager = CobbleverseChallenges.manager();
                manager.recordPokemon(player, "defeat", types, pokemon.getUuid());
                manager.recordUnique(player, "defeat_unique", species);
            });
        }
    }

    private static void onHealing(PokemonHealedEvent event) {
        Pokemon pokemon = event.getPokemon();
        int missing = pokemon.getMaxHealth() - pokemon.getCurrentHealth();
        ServerPlayerEntity player = pokemon.getOwnerPlayer();
        if (player == null || event.isCanceled() || missing * 2 < pokemon.getMaxHealth()
            || (!event.isFullHeal() && event.getAmount() < missing)) return;
        if (CobbleverseChallenges.manager().tracksHealing()) PENDING_HEALS.add(new PendingHeal(player, event));
    }

    private static void finishHeals(MinecraftServer server) {
        PendingHeal heal;
        while ((heal = PENDING_HEALS.poll()) != null) {
            var pokemon = heal.event.getPokemon();
            if (!heal.event.isCanceled() && pokemon.isFullHealth() && pokemon.getOwnerPlayer() == heal.player
                && server.getPlayerManager().getPlayer(heal.player.getUuid()) == heal.player) {
                CobbleverseChallenges.manager().recordBattleHeal(heal.player, pokemon.getUuid());
            }
        }
    }

    private static Set<String> pokemonTypes(Pokemon pokemon) {
        Set<String> types = new HashSet<>();
        for (ElementalType type : pokemon.getTypes()) types.add(type.getName());
        return types;
    }

    private static void record(ServerPlayerEntity player, String action) {
        CobbleverseChallenges.manager().record(player, action);
    }

    private static void recordUuid(UUID uuid, String action) {
        withPlayer(uuid, player -> record(player, action));
    }

    private static void withPlayer(UUID id, Consumer<ServerPlayerEntity> action) {
        MinecraftServer server = CobbleverseChallenges.manager().server();
        if (server == null) return;
        if (!server.isOnThread()) {
            server.execute(() -> withPlayer(id, action));
            return;
        }
        ServerPlayerEntity player = server.getPlayerManager().getPlayer(id);
        if (player != null) action.accept(player);
    }

    private record PendingHeal(ServerPlayerEntity player, PokemonHealedEvent event) {
    }
}
