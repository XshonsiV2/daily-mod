package com.cobbleverse.challenges;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import org.slf4j.Logger;

public final class CobblemonBridge {
    private static final Logger LOGGER = CobbleverseChallenges.LOGGER;

    private CobblemonBridge() {
    }

    public static void register() {
        final Object events;
        try {
            Class<?> eventsClass = Class.forName("com.cobblemon.mod.common.api.events.CobblemonEvents");
            events = eventsClass.getField("INSTANCE").get(null);
        } catch (LinkageError | ReflectiveOperationException exception) {
            LOGGER.error("Could not access Cobblemon's event registry; Cobblemon mission progress is unavailable.", exception);
            return;
        }

        bind(events, "POKEMON_CAPTURED", CobblemonBridge::onCaptured);
        bind(events, "EVOLUTION_COMPLETE", CobblemonBridge::onEvolved);
        bind(events, "TRADE_EVENT_POST", CobblemonBridge::onTrade);
        bind(events, "COLLECT_EGG", CobblemonBridge::onEggCollected);
        bind(events, "BATTLE_VICTORY", CobblemonBridge::onBattleVictory);
        bind(events, "BATTLE_FAINTED", CobblemonBridge::onBattleFainted);
        bind(events, "POKEMON_HEALED", CobblemonBridge::onPokemonHealed);
    }

    private static void bind(Object holder, String name, Consumer<Object> eventHandler) {
        try {
            Field field = holder.getClass().getField(name);
            Object observable = field.get(holder);
            if (observable == null) {
                throw new IllegalStateException("Event observable is null");
            }
            Method subscribe = null;
            for (Method method : observable.getClass().getMethods()) {
                if (method.getName().equals("subscribe")
                    && method.getParameterCount() == 2
                    && method.getParameterTypes()[0].isEnum()
                    && method.getParameterTypes()[1] == Consumer.class) {
                    subscribe = method;
                    break;
                }
            }
            if (subscribe == null) {
                throw new NoSuchMethodException("No subscribe(Priority, Consumer) method on " + observable.getClass().getName());
            }

            Consumer<Object> safeHandler = event -> {
                try {
                    eventHandler.accept(event);
                } catch (RuntimeException exception) {
                    LOGGER.error("Failed to process Cobblemon event {}.", name, exception);
                }
            };
            Object lowestPriority = subscribe.getParameterTypes()[0].getField("LOWEST").get(null);
            subscribe.invoke(observable, lowestPriority, safeHandler);
            LOGGER.info("Registered Cobblemon event {}.", name);
        } catch (LinkageError | ReflectiveOperationException | RuntimeException exception) {
            LOGGER.error("Could not register Cobblemon event {}; other event registrations will continue.", name, exception);
        }
    }

    private static void onCaptured(Object event) {
        if (invoke(event, "getPlayer") instanceof ServerPlayerEntity player) {
            ChallengeManager manager = CobbleverseChallenges.manager();
            if (manager != null) {
                manager.recordPokemon(player, "catch", pokemonTypes(invoke(event, "getPokemon")));
            }
        }
    }

    private static void onEvolved(Object event) {
        Object pokemon = invoke(event, "getPokemon");
        recordPlayer(invoke(pokemon, "getOwnerPlayer"), "evolve");
    }

    private static void onTrade(Object event) {
        recordUuid(invoke(invoke(event, "getTradeParticipant1"), "getUuid"), "trade");
        recordUuid(invoke(invoke(event, "getTradeParticipant2"), "getUuid"), "trade");
    }

    private static void onEggCollected(Object event) {
        if (!isCanceled(event)) {
            recordPlayer(invoke(event, "getPlayer"), "breed");
        }
    }

    private static void onBattleVictory(Object event) {
        if (Boolean.TRUE.equals(invoke(event, "getWasWildCapture"))) {
            return;
        }
        Object battle = invoke(event, "getBattle");
        boolean trainerBattle = false;
        for (Object actor : iterable(invoke(battle, "getActors"))) {
            trainerBattle |= actorTypeIs(actor, "NPC");
        }
        if (!trainerBattle) {
            return;
        }
        for (Object actor : iterable(invoke(event, "getWinners"))) {
            for (UUID playerId : playerIds(invoke(actor, "getPlayerUUIDs"))) {
                recordUuid(playerId, "battle");
            }
        }
    }

    private static void onBattleFainted(Object event) {
        Object killed = invoke(event, "getKilled");
        Object defeatedActor = invoke(killed, "getActor");
        if (!actorTypeIs(defeatedActor, "WILD")) {
            return;
        }
        Object defeatedSide = invoke(defeatedActor, "getSide");
        Object battle = invoke(event, "getBattle");
        Set<UUID> opposingPlayers = new HashSet<>();
        for (Object actor : iterable(invoke(battle, "getActors"))) {
            if (actor == defeatedActor || sameActor(actor, defeatedActor)) {
                continue;
            }
            Object actorSide = invoke(actor, "getSide");
            if (defeatedSide == null || actorSide == null || defeatedSide.equals(actorSide)) {
                continue;
            }
            opposingPlayers.addAll(playerIds(invoke(actor, "getPlayerUUIDs")));
        }
        if (!opposingPlayers.isEmpty()) {
            Set<String> types = pokemonTypes(invoke(killed, "getOriginalPokemon"));
            for (UUID playerId : opposingPlayers) {
                recordUuid(playerId, "defeat", types);
            }
        }
    }

    private static void onPokemonHealed(Object event) {
        if (!isCanceled(event) && Boolean.TRUE.equals(invoke(event, "isHealed"))) {
            Object pokemon = invoke(event, "getPokemon");
            recordPlayer(invoke(pokemon, "getOwnerPlayer"), "heal");
        }
    }

    private static boolean sameActor(Object first, Object second) {
        Object firstId = invoke(first, "getUuid");
        Object secondId = invoke(second, "getUuid");
        return firstId != null && firstId.equals(secondId);
    }

    private static boolean actorTypeIs(Object actor, String expected) {
        Object type = invoke(actor, "getType");
        return type instanceof Enum<?> actorType && actorType.name().equals(expected);
    }

    private static boolean isCanceled(Object event) {
        Object canceled = invoke(event, "isCanceled");
        return Boolean.TRUE.equals(canceled);
    }

    private static List<?> iterable(Object value) {
        if (value instanceof Iterable<?> iterable) {
            ArrayList<Object> values = new ArrayList<>();
            iterable.forEach(values::add);
            return values;
        }
        return List.of();
    }

    private static Set<UUID> playerIds(Object value) {
        HashSet<UUID> ids = new HashSet<>();
        for (Object candidate : iterable(value)) {
            if (candidate instanceof UUID id) {
                ids.add(id);
            }
        }
        return ids;
    }

    private static Set<String> pokemonTypes(Object pokemon) {
        if (!(invoke(pokemon, "getTypes") instanceof Iterable<?> elementalTypes)) {
            return Set.of();
        }
        Set<String> types = new HashSet<>();
        for (Object elementalType : elementalTypes) {
            if (invoke(elementalType, "getName") instanceof String name && !name.isBlank()) {
                types.add(name);
            }
        }
        return Set.copyOf(types);
    }

    private static void recordPlayer(Object value, String action) {
        if (value instanceof ServerPlayerEntity player) {
            ChallengeManager manager = CobbleverseChallenges.manager();
            if (manager != null) {
                manager.record(player, action);
            }
        }
    }

    private static void recordUuid(Object value, String action) {
        recordUuid(value, action, Set.of());
    }

    private static void recordUuid(Object value, String action, Set<String> types) {
        if (!(value instanceof UUID uuid)) {
            return;
        }
        ChallengeManager manager = CobbleverseChallenges.manager();
        MinecraftServer server = manager == null ? null : manager.server();
        if (server != null && !server.isOnThread()) {
            server.execute(() -> recordUuid(uuid, action, types));
            return;
        }
        ServerPlayerEntity player = server == null ? null : server.getPlayerManager().getPlayer(uuid);
        if (player != null) {
            if (types.isEmpty()) {
                manager.record(player, action);
            } else {
                manager.recordPokemon(player, action, types);
            }
        }
    }

    private static Object invoke(Object target, String methodName) {
        if (target == null) {
            return null;
        }
        try {
            return target.getClass().getMethod(methodName).invoke(target);
        } catch (ReflectiveOperationException | RuntimeException exception) {
            LOGGER.warn("Could not read {} from Cobblemon event object {}.", methodName, target.getClass().getName(), exception);
            return null;
        }
    }
}
