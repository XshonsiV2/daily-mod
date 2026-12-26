package com.cobbleverse.challenges;

import com.cobblemon.mod.common.Cobblemon;
import com.cobblemon.mod.common.api.Priority;
import com.cobblemon.mod.common.api.battles.model.actor.ActorType;
import com.cobblemon.mod.common.api.events.CobblemonEvents;
import com.cobblemon.mod.common.api.events.battles.BattleEndedEvent;
import com.cobblemon.mod.common.api.events.battles.BattleFaintedEvent;
import com.cobblemon.mod.common.api.events.battles.BattleFledEvent;
import com.cobblemon.mod.common.api.events.battles.BattleStartedEvent;
import com.cobblemon.mod.common.api.events.battles.BattleVictoryEvent;
import com.cobblemon.mod.common.api.events.pokemon.ExperienceGainedEvent;
import com.cobblemon.mod.common.api.events.pokemon.PokemonCapturedEvent;
import com.cobblemon.mod.common.api.events.pokemon.healing.PokemonHealedEvent;
import com.cobblemon.mod.common.api.events.pokedex.scanning.PokemonScannedEvent;
import com.cobblemon.mod.common.api.pokemon.experience.BattleExperienceSource;
import com.cobblemon.mod.common.api.reactive.Observable;
import com.cobblemon.mod.common.api.types.ElementalType;
import com.cobblemon.mod.common.pokemon.Pokemon;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.function.Consumer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.entity.Entity;
import net.minecraft.registry.Registries;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;

public final class CobblemonBridge {
    private static final ConcurrentLinkedQueue<PendingHeal> PENDING_HEALS = new ConcurrentLinkedQueue<>();
    private static final java.util.concurrent.ConcurrentHashMap<String, CachedBattleKo> LAST_BATTLE_KO = new java.util.concurrent.ConcurrentHashMap<>();

    private record CachedBattleKo(
        String finisherUuid,
        String finisherSpecies,
        String finisherForm,
        boolean finisherShiny,
        boolean superEffective,
        boolean switched,
        boolean passiveKo
    ) {}

    private CobblemonBridge() {
    }

    public static void register() {
        bind(CobblemonEvents.POKEMON_GAINED, event -> withPlayer(event.getPlayerId(), CobblemonBridge::checkCompanion));
        bind(CobblemonEvents.POKEMON_CAPTURED, CobblemonBridge::onCaptured);
        bind(CobblemonEvents.POKEMON_SCANNED, CobblemonBridge::onScanned);
        bind(CobblemonEvents.FOSSIL_REVIVED, event -> {
            Pokemon pokemon = event.getPokemon();
            ServerPlayerEntity player = event.getPlayer() != null ? event.getPlayer() : pokemon.getOwnerPlayer();
            if (player != null) {
                CobbleverseChallenges.manager().recordAtlasReviveFossil(player, species(pokemon), pokemon.getShiny(),
                    form(pokemon), pokemonTypes(pokemon.getTypes()));
            }
        });
        bind(CobblemonEvents.EVOLUTION_COMPLETE, event -> {
            Pokemon result = event.getPokemon();
            String source = species(event.getSourcePokemon());
            Map<String, Set<String>> targets = pokemonTargets(result);
            targets.put("source_species", Set.of(source));
            ServerPlayerEntity owner = result.getOwnerPlayer();
            CobbleverseChallenges.manager().record(owner, "evolve", 1, Map.copyOf(targets),
                result.getUuid() + "/" + source + "/" + species(result));
            if (owner != null) {
                CobbleverseChallenges.manager().recordAtlasEvolve(owner, species(result), result.getShiny(),
                    form(result), pokemonTypes(result.getTypes()));
                CobbleverseChallenges.manager().recordCircuitEvolution(owner, result.getUuid().toString(),
                    species(result), form(result), result.getShiny());
            }
        });
        bind(CobblemonEvents.TRADE_EVENT_POST, event -> {
            recordUuid(event.getTradeParticipant1().getUuid(), "trade");
            recordUuid(event.getTradeParticipant2().getUuid(), "trade");
        });
        bind(CobblemonEvents.COLLECT_EGG, event -> {
            if (!event.isCanceled()) record(event.getPlayer(), "breed");
        });
        bind(CobblemonEvents.HATCH_EGG_POST, event -> {
            Pokemon pokemon = event.getPokemon();
            CobbleverseChallenges.manager().record(event.getPlayer(), "hatch", 1, pokemonTargets(pokemon),
                pokemon.getUuid().toString());
            if (event.getPlayer() != null) {
                CobbleverseChallenges.manager().recordAtlasHatch(event.getPlayer(), species(pokemon), pokemon.getShiny(),
                    form(pokemon), pokemonTypes(pokemon.getTypes()));
            }
        });
        bind(CobblemonEvents.BATTLE_STARTED_POST, CobblemonBridge::onBattleStarted);
        bind(CobblemonEvents.BATTLE_VICTORY, CobblemonBridge::onBattleVictory);
        bind(CobblemonEvents.BATTLE_FAINTED, CobblemonBridge::onBattleFainted);
        bind(CobblemonEvents.BATTLE_FLED, CobblemonBridge::onBattleFled);
        bind(CobblemonEvents.BATTLE_ENDED, CobblemonBridge::onBattleEnded);
        bind(CobblemonEvents.EXPERIENCE_GAINED_EVENT_POST, CobblemonBridge::onExperience);
        bind(CobblemonEvents.APRICORN_HARVESTED, event -> harvest(event.getPlayer(), "apricorn",
            Registries.ITEM.getId(event.getApricorn().item()).toString(), event.getWorld(), event.getPos()));
        bind(CobblemonEvents.BERRY_HARVEST, event -> {
            if (!event.getDrops().isEmpty()) {
                String berry = event.getBerry().getIdentifier().toString();
                harvest(event.getPlayer(), "berry", berry, event.getWorld(), event.getPos());
                var drops = new HashMap<String, Integer>();
                for (var stack : event.getDrops()) {
                    var item = Registries.ITEM.getId(stack.getItem());
                    if (com.cobblemon.mod.common.api.berry.Berries.getByIdentifier(item) != null) {
                        drops.merge(item.toString(), stack.getCount(), Integer::sum);
                    }
                }
                for (var drop : drops.entrySet()) {
                    CobbleverseChallenges.manager().record(event.getPlayer(), "berry_yield", drop.getValue(),
                        Map.of("berry", Set.of(drop.getKey())), harvestKey(event.getWorld(), event.getPos()) + "/" + drop.getKey());
                }
            }
        });
        bind(CobblemonEvents.POKEMON_HEALED, CobblemonBridge::onHealing);
        ServerTickEvents.END_SERVER_TICK.register(CobblemonBridge::finishHeals);
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> {
            PENDING_HEALS.clear();
            LAST_BATTLE_KO.clear();
        });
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

    static void checkCompanion(ServerPlayerEntity player) {
        // A transferred Pokémon also counts as a companion, but never as a capture.
        try {
            var storage = Cobblemon.INSTANCE.getStorage();
            if (!storage.getParty(player).iterator().hasNext() && !storage.getPC(player).iterator().hasNext()) return;
        } catch (RuntimeException exception) {
            CobbleverseChallenges.LOGGER.warn("Could not check Pokémon storage for {}.", player.getUuid(), exception);
            return;
        }
        CobbleverseChallenges.manager().record(player, "own", 1);
    }

    /** Strictly read-only party snapshot for 1.4.1 Regional Chronicles (never mutates Pokémon). */
    static java.util.List<com.cobbleverse.challenges.atlas134.ChronicleManager.PartyMember> readChronicleParty(ServerPlayerEntity player) {
        if (player == null) return java.util.List.of();
        try {
            var party = Cobblemon.INSTANCE.getStorage().getParty(player);
            var out = new java.util.ArrayList<com.cobbleverse.challenges.atlas134.ChronicleManager.PartyMember>(6);
            for (Pokemon p : party) {
                if (p == null) continue;
                String name = p.getDisplayName(false).getString();
                out.add(new com.cobbleverse.challenges.atlas134.ChronicleManager.PartyMember(
                    p.getUuid().toString(),
                    species(p),
                    name == null || name.isBlank() ? species(p) : name,
                    Set.copyOf(pokemonTypes(p.getTypes())),
                    p.getLevel()
                ));
                if (out.size() >= 6) break;
            }
            return java.util.List.copyOf(out);
        } catch (Throwable ignored) {
            return java.util.List.of();
        }
    }

    /** Strictly read-only party snapshot for Companion Bond selection. Never mutates any Pokémon. */
    static java.util.List<com.cobbleverse.challenges.echoes140.EchoesManager.PartySlotView> readPartySlots(ServerPlayerEntity player) {
        if (player == null) return java.util.List.of();
        try {
            var party = Cobblemon.INSTANCE.getStorage().getParty(player);
            var out = new java.util.ArrayList<com.cobbleverse.challenges.echoes140.EchoesManager.PartySlotView>(6);
            for (Pokemon p : party) {
                if (p == null) continue;
                String name = p.getDisplayName(false).getString();
                String nature = p.getNature() == null || p.getNature().getName() == null ? "hardy" : p.getNature().getName().getPath();
                out.add(new com.cobbleverse.challenges.echoes140.EchoesManager.PartySlotView(
                    p.getUuid().toString(),
                    species(p),
                    name == null || name.isBlank() ? species(p) : name,
                    java.util.List.copyOf(pokemonTypes(p.getTypes())),
                    nature,
                    p.getLevel(),
                    p.getFriendship(),
                    p.getShiny()
                ));
                if (out.size() >= 6) break;
            }
            return java.util.List.copyOf(out);
        } catch (Throwable ignored) {
            return java.util.List.of();
        }
    }

    static Map<String, Set<String>> captureTargets(Pokemon pokemon, String biome, String ball) {
        var targets = pokemonTargets(pokemon);
        if (pokemon.isLegendary()) targets.put("category", Set.of("legendary"));
        if (biome != null) targets.put("biome", Set.of(biome));
        targets.put("ball", Set.of(ball));
        return Map.copyOf(targets);
    }

    private static void onCaptured(PokemonCapturedEvent event) {
        ServerPlayerEntity player = event.getPlayer();
        Pokemon pokemon = event.getPokemon();
        ChallengeManager manager = CobbleverseChallenges.manager();
        String biome = biome(event.getPokeBallEntity());
        String ball = event.getPokeBallEntity().getPokeBall().getName().toString();
        Map<String, Set<String>> facts = captureTargets(pokemon, biome, ball);
        manager.record(player, "catch", 1, facts, pokemon.getUuid().toString());
        manager.record(player, "catch_unique", 1, facts, species(pokemon));
        if (biome != null) manager.record(player, "habitat_catch", 1, facts, biome);
        manager.recordAtlasCatch(player, species(pokemon), pokemon.getShiny(), form(pokemon), pokemonTypes(pokemon.getTypes()));
        manager.recordJournalCapture(player, species(pokemon), pokemon.getLevel(), pokemon.getShiny(),
            pokemon.isLegendary(), pokemon.getUuid().toString());
        manager.recordVoluntaryCapture(player, species(pokemon), pokemon.getLevel(), ball, pokemon.getUuid().toString());
        int ivSum = pokemon.getIvs() == null ? 0 : pokemon.getIvs().total();
        manager.recordDailyPokemonCapture(player, species(pokemon), ivSum, pokemon.getUuid().toString());
        manager.recordCircuitCapture(player, pokemon.getUuid().toString(), species(pokemon), form(pokemon),
            pokemon.getShiny(), biome, ball);
    }

    private static void onScanned(PokemonScannedEvent event) {
        var scanned = event.getScannedPokemonEntityData();
        if (event.isOwned() || !scanned.getPokemon().isWild()) return;
        String species = scanned.getApparentSpecies().getResourceIdentifier().toString();
        var targets = new HashMap<String, Set<String>>();
        targets.put("species", Set.of(species));
        targets.put("pokemon_type", pokemonTypes(scanned.getApparentForm().getTypes()));
        String biome = biome(event.getScannedEntity().resolveEntityScan());
        if (biome != null) targets.put("biome", Set.of(biome));
        Map<String, Set<String>> facts = Map.copyOf(targets);
        String scannedUuid = scanned.getPokemon().getUuid().toString();
        CobbleverseChallenges.manager().record(event.getPlayer(), "scan", 1, facts, species);
        CobbleverseChallenges.manager().record(event.getPlayer(), "scan_entity", 1, facts, scannedUuid);
        CobbleverseChallenges.manager().recordAtlasScan(event.getPlayer(), species,
            pokemonTypes(scanned.getApparentForm().getTypes()), biome);
        CobbleverseChallenges.manager().recordCircuitScan(event.getPlayer(), scannedUuid, species,
            form(scanned.getPokemon()), scanned.getPokemon().getShiny(), biome);
    }

    private static void onExperience(ExperienceGainedEvent.Post event) {
        if (!(event.getSource() instanceof BattleExperienceSource source) || source.getBattle().isPvP()) return;
        Pokemon pokemon = event.getPokemon();
        var player = pokemon.getOwnerPlayer();
        var manager = CobbleverseChallenges.manager();
        var targets = pokemonTargets(pokemon);
        String receipt = pokemon.getUuid() + "/" + source.getBattle().getBattleId();
        manager.record(player, "train_xp", event.getExperience(), targets, receipt);
        int levels = event.getCurrentLevel() - event.getPreviousLevel();
        if (levels > 0) manager.record(player, "train", levels, targets, receipt);
    }

    private static String biome(Entity entity) {
        return entity == null ? null : entity.getWorld().getBiome(entity.getBlockPos()).getKey()
            .map(key -> key.getValue().toString()).orElse(null);
    }

    private static void harvest(ServerPlayerEntity player, String action, String id, World world, BlockPos pos) {
        CobbleverseChallenges.manager().record(player, action, 1, Map.of(action, Set.of(id)), harvestKey(world, pos));
    }

    private static String harvestKey(World world, BlockPos pos) {
        return world.getRegistryKey().getValue() + "/" + pos.asLong() + "/" + world.getTime();
    }

    private static void onBattleStarted(BattleStartedEvent.Post event) {
        var battle = event.getBattle();
        if (battle == null || battle.isPvP()) return;
        String battleId = battle.getBattleId().toString();
        boolean isNpc = battle.isPvN();
        for (var actor : battle.getActors()) {
            if (actor.getType() != ActorType.PLAYER) continue;
            int playerMax = 1;
            var partyTypes = new java.util.ArrayList<Set<String>>();
            for (var bp : actor.getPokemonList()) {
                if (bp == null || bp.getOriginalPokemon() == null) continue;
                Pokemon orig = bp.getOriginalPokemon();
                playerMax = Math.max(playerMax, orig.getLevel());
                partyTypes.add(pokemonTypes(orig.getTypes()));
            }
            int oppMax = 1;
            for (var other : battle.getActors()) {
                if (other.getSide() == actor.getSide()) continue;
                for (var bp : other.getPokemonList()) {
                    if (bp != null && bp.getOriginalPokemon() != null) {
                        oppMax = Math.max(oppMax, bp.getOriginalPokemon().getLevel());
                    }
                }
            }
            var tracked = new VoluntaryChallenges.ActiveBattle(
                battleId, isNpc, playerMax, oppMax, partyTypes.size(), java.util.List.copyOf(partyTypes));
            var circuitTracked = new MasterCircuit.ActiveBattle(battleId, playerMax, oppMax);
            for (UUID playerId : actor.getPlayerUUIDs()) {
                withPlayer(playerId, player -> {
                    CobbleverseChallenges.manager().recordVoluntaryBattleStart(player, false, tracked);
                    CobbleverseChallenges.manager().recordCircuitBattleStart(player, false, circuitTracked);
                });
            }
        }
    }

    private static void onBattleFled(BattleFledEvent event) {
        var battle = event.getBattle();
        if (battle == null || battle.isPvP()) return;
        var playerActor = event.getPlayer();
        if (playerActor == null) return;
        String battleId = battle.getBattleId().toString();
        for (UUID playerId : playerActor.getPlayerUUIDs()) {
            LAST_BATTLE_KO.remove(battleId + ":" + playerId);
            withPlayer(playerId, player -> {
                CobbleverseChallenges.manager().recordVoluntaryBattleFled(player, false);
                CobbleverseChallenges.manager().recordCircuitBattleFled(player, false);
            });
        }
    }

    private static void onBattleEnded(BattleEndedEvent event) {
        var battle = event.getBattle();
        if (battle == null || event.isPvP()) return;
        String battleId = battle.getBattleId().toString();
        boolean wasVictory = event.getWasVictory();
        boolean wasCapture = event.getWasCapture();
        boolean wasForfeit = event.getWasForfeit();
        boolean wasFled = event.getWasFled();
        boolean wasStopped = event.getWasStopped();
        for (UUID playerId : battle.getPlayerUUIDs()) {
            LAST_BATTLE_KO.remove(battleId + ":" + playerId);
            withPlayer(playerId, player -> {
                CobbleverseChallenges.manager().recordVoluntaryBattleEnded(
                    player, false, wasVictory, wasCapture, wasForfeit, wasFled, wasStopped);
                CobbleverseChallenges.manager().recordCircuitBattleEnded(
                    player, false, wasVictory, wasCapture, wasForfeit, wasFled, wasStopped);
            });
        }
    }

    private static void onBattleVictory(BattleVictoryEvent event) {
        if (event.getWasWildCapture()) {
            if (event.getBattle() != null) {
                String bid = event.getBattle().getBattleId().toString();
                boolean pvp = event.getBattle().isPvP();
                for (UUID pid : event.getBattle().getPlayerUUIDs()) {
                    LAST_BATTLE_KO.remove(bid + ":" + pid);
                    withPlayer(pid, p -> {
                        CobbleverseChallenges.manager().recordVoluntaryBattleEnded(
                            p, pvp, false, true, false, false, false);
                        CobbleverseChallenges.manager().recordCircuitBattleEnded(
                            p, pvp, false, true, false, false, false);
                    });
                }
            }
            return;
        }
        boolean isPvP = event.getBattle() != null && event.getBattle().isPvP();
        boolean winnerNpc = event.getWinners().stream().anyMatch(actor -> actor.getType() == ActorType.NPC);
        boolean winnerWild = event.getWinners().stream().anyMatch(actor -> actor.getType() == ActorType.WILD);
        boolean loserNpc = event.getLosers().stream().anyMatch(actor -> actor.getType() == ActorType.NPC);
        boolean loserWild = event.getLosers().stream().anyMatch(actor -> actor.getType() == ActorType.WILD);

        // 1. Process player victories (PvN / PvW)
        Set<UUID> winners = new HashSet<>();
        event.getWinners().forEach(actor -> {
            if (actor.getType() == ActorType.PLAYER) actor.getPlayerUUIDs().forEach(winners::add);
        });
        for (UUID winner : winners) {
            var outcome = CobblemonBattleTranslator.classifyBattleVictory(
                false, true, winnerNpc, winnerWild, false, loserNpc, loserWild);
            if (outcome == CobblemonBattleTranslator.Outcome.PLAYER_WIN_NPC
                    || outcome == CobblemonBattleTranslator.Outcome.PLAYER_WIN_WILD) {
                var battle = event.getBattle();
                int oppMax = 1;
                int pMax = 1;
                var pTypes = new java.util.ArrayList<Set<String>>();
                boolean anyFainted = false;
                for (var wActor : event.getWinners()) {
                    if (wActor.getType() != ActorType.PLAYER) continue;
                    boolean containsWinner = false;
                    for (UUID pid : wActor.getPlayerUUIDs()) {
                        if (winner.equals(pid)) { containsWinner = true; break; }
                    }
                    if (!containsWinner) continue;
                    for (var bp : wActor.getPokemonList()) {
                        if (bp == null || bp.getOriginalPokemon() == null) continue;
                        Pokemon orig = bp.getOriginalPokemon();
                        pMax = Math.max(pMax, orig.getLevel());
                        pTypes.add(pokemonTypes(orig.getTypes()));
                        if (bp.getHealth() <= 0 || orig.isFainted() || bp.getFaintedAt() != null) {
                            anyFainted = true;
                        }
                    }
                }
                for (var lActor : event.getLosers()) {
                    for (var bp : lActor.getPokemonList()) {
                        if (bp != null && bp.getOriginalPokemon() != null) {
                            oppMax = Math.max(oppMax, bp.getOriginalPokemon().getLevel());
                        }
                    }
                }
                final int finalPlayerMax = pMax;
                final int finalOppMax = oppMax;
                final var finalPartyTypes = java.util.List.copyOf(pTypes);
                final boolean finalAnyFainted = anyFainted;
                withPlayer(winner, player -> {
                    String battleId = battle.getBattleId().toString();
                    if (outcome == CobblemonBattleTranslator.Outcome.PLAYER_WIN_NPC) {
                        CobbleverseChallenges.manager().recordUnique(player, "battle", battleId);
                        CobbleverseChallenges.manager().recordAtlasTrainerVictory(player);
                    }
                    if (outcome == CobblemonBattleTranslator.Outcome.PLAYER_WIN_WILD) {
                        CobbleverseChallenges.manager().recordUnique(player, "wild_battle", battleId);
                    }
                    CobbleverseChallenges.manager().recordVoluntaryBattleVictory(
                        player, battleId, isPvP, false, finalPlayerMax, finalOppMax,
                        finalPartyTypes.size(), finalPartyTypes, finalAnyFainted);
                    CachedBattleKo ko = LAST_BATTLE_KO.remove(battleId + ":" + winner);
                    CobbleverseChallenges.manager().recordCircuitBattleVictory(
                        player, battleId, isPvP, false, finalPlayerMax, finalOppMax, finalAnyFainted,
                        ko != null && ko.superEffective(),
                        ko != null && ko.switched(),
                        ko == null || ko.passiveKo(),
                        ko == null ? "" : ko.finisherUuid(),
                        ko == null ? "" : ko.finisherSpecies(),
                        ko == null ? "" : ko.finisherForm(),
                        ko != null && ko.finisherShiny());
                });
            }
        }

        // 2. Process true player battle defeats (player in losers vs NPC/WILD; disconnects/stops never fire this!)
        Set<UUID> defeatedPlayers = new HashSet<>();
        for (var loser : event.getLosers()) {
            if (loser.getType() == ActorType.PLAYER) loser.getPlayerUUIDs().forEach(defeatedPlayers::add);
        }
        for (UUID loserId : defeatedPlayers) {
            var outcome = CobblemonBattleTranslator.classifyBattleVictory(
                false, false, winnerNpc, winnerWild, true, loserNpc, loserWild);
            if (outcome == CobblemonBattleTranslator.Outcome.PLAYER_DEFEAT) {
                if (event.getBattle() != null) {
                    LAST_BATTLE_KO.remove(event.getBattle().getBattleId() + ":" + loserId);
                }
                withPlayer(loserId, player -> {
                    CobbleverseChallenges.manager().recordAtlasBattleDefeat(player);
                    CobbleverseChallenges.manager().recordVoluntaryBattleDefeat(player, isPvP);
                    CobbleverseChallenges.manager().recordCircuitBattleDefeat(player, isPvP);
                });
            }
        }
    }

    private static void onBattleFainted(BattleFaintedEvent event) {
        var defeated = event.getKilled();
        var actor = defeated.getActor();
        Pokemon pokemon = defeated.getOriginalPokemon();
        if (actor.getType() == ActorType.PLAYER) {
            UUID owner = pokemon.getOwnerUUID();
            if (owner != null) {
                String faintedUuid = pokemon.getUuid().toString();
                String battleId = event.getBattle() == null ? "" : event.getBattle().getBattleId().toString();
                boolean isPvP = event.getBattle() != null && event.getBattle().isPvP();
                withPlayer(owner, player -> {
                    CobbleverseChallenges.manager().recordAtlasPlayerFaint(player, faintedUuid);
                    CobbleverseChallenges.manager().recordVoluntaryOwnFaint(player, battleId, isPvP);
                    CobbleverseChallenges.manager().recordCircuitOwnFaint(player, battleId, isPvP);
                });
            }
            for (var opponent : event.getBattle().getActors()) {
                if (opponent.getSide() != actor.getSide() && opponent.getType() == ActorType.WILD) {
                    if (owner != null) {
                        withPlayer(owner, player -> CobbleverseChallenges.manager().noteBattleFaint(player, pokemon.getUuid()));
                    }
                    break;
                }
            }
            return;
        }
        if (actor.getType() != ActorType.WILD && actor.getType() != ActorType.NPC) return;
        Set<UUID> opponents = new HashSet<>();
        for (var opponent : event.getBattle().getActors()) {
            if (opponent.getSide() != actor.getSide()) opponent.getPlayerUUIDs().forEach(opponents::add);
        }
        Map<String, Set<String>> targets = Map.copyOf(pokemonTargets(pokemon));
        String species = species(pokemon);
        Set<String> defTypes = pokemonTypes(pokemon.getTypes());
        int oppLevel = pokemon.getLevel();
        for (UUID opponent : opponents) {
            withPlayer(opponent, player -> {
                ChallengeManager manager = CobbleverseChallenges.manager();
                if (actor.getType() == ActorType.WILD) {
                    manager.record(player, "defeat", 1, targets, pokemon.getUuid().toString());
                    manager.record(player, "defeat_unique", 1, targets, species);
                }
                BattleSnapshot snap = inspectBattleForPlayer(event.getBattle(), player, defTypes, actor.getSide(), defeated);
                String bid = event.getBattle().getBattleId().toString();
                LAST_BATTLE_KO.put(bid + ":" + player.getUuid(), new CachedBattleKo(
                    snap.verifiedFinisherUuid, snap.verifiedFinisherSpecies, snap.verifiedFinisherForm,
                    snap.verifiedFinisherShiny, snap.superEffective, snap.switched, snap.passiveKo));
                manager.recordAtlasRichBattleVictory(player, species, defTypes, oppLevel, snap.activeLevel,
                    snap.finisherUuid, snap.finishingMoveType, snap.superEffective, snap.switched,
                    snap.anyFainted, snap.participated, snap.fainted,
                    bid, snap.battleWon);
            });
        }
    }

    private record BattleSnapshot(int activeLevel, String finisherUuid, String finishingMoveType,
                                  boolean superEffective, boolean switched, boolean anyFainted,
                                  Set<String> participated, Set<String> fainted, boolean battleWon,
                                  boolean passiveKo, String verifiedFinisherUuid, String verifiedFinisherSpecies,
                                  String verifiedFinisherForm, boolean verifiedFinisherShiny) {}

    private static BattleSnapshot inspectBattleForPlayer(com.cobblemon.mod.common.api.battles.model.PokemonBattle battle,
                                                         ServerPlayerEntity player, Set<String> defenderTypes,
                                                         com.cobblemon.mod.common.battles.BattleSide defeatedSide,
                                                         com.cobblemon.mod.common.battles.pokemon.BattlePokemon defeated) {
        int activeLevel = 1;
        String finisherUuid = "";
        String finishingMoveType = "";
        boolean superEffective = false;
        boolean switched = false;
        boolean battleWon = true;
        boolean passiveKo = true;
        String verifiedFinisherUuid = "";
        String verifiedFinisherSpecies = "";
        String verifiedFinisherForm = "";
        boolean verifiedFinisherShiny = false;
        Set<String> participated = new HashSet<>();
        Set<String> fainted = new HashSet<>();
        try {
            // Check whether every opposing Pokémon on defeatedSide has now fainted (so 1 battle = 1 duel win!)
            if (defeatedSide != null) {
                for (var oppActor : defeatedSide.getActors()) {
                    for (var obp : oppActor.getPokemonList()) {
                        if (obp != null && obp != defeated && obp.getHealth() > 0 && obp.getFaintedAt() == null) {
                            battleWon = false;
                            break;
                        }
                    }
                    if (!battleWon) break;
                }
            }
            var pActor = battle.getActor(player);
            if (pActor != null) {
                for (var bp : pActor.getPokemonList()) {
                    if (bp == null) continue;
                    String u = bp.getUuid().toString();
                    if (!bp.getFacedOpponents().isEmpty()) {
                        participated.add(u);
                        activeLevel = Math.max(activeLevel, bp.getOriginalPokemon().getLevel());
                    }
                    if (bp.getFaintedAt() != null) fainted.add(u);
                }
                for (var act : pActor.getActivePokemon()) {
                    if (act != null && act.getBattlePokemon() != null) {
                        var bp = act.getBattlePokemon();
                        finisherUuid = bp.getUuid().toString();
                        activeLevel = bp.getOriginalPokemon().getLevel();
                        participated.add(finisherUuid);
                        break;
                    }
                }
                var analysis = CobblemonBattleTranslator.analyzeLatestKo(
                    battle.getShowdownMessages(), pActor.getShowdownId(), defenderTypes, participated.size(),
                    moveKey -> {
                        var tpl = com.cobblemon.mod.common.api.moves.Moves.getByName(moveKey);
                        if (tpl == null || tpl.getElementalType() == null) return null;
                        var cat = tpl.getDamageCategory();
                        boolean damaging = cat != null && !"status".equalsIgnoreCase(cat.getName());
                        return new CobblemonBattleTranslator.MoveInfo(
                            tpl.getElementalType().getName().toLowerCase(Locale.ROOT), damaging);
                    });
                finishingMoveType = analysis.finishingMoveType();
                superEffective = analysis.superEffectiveKo();
                switched = analysis.switchedInBattle();
                passiveKo = analysis.passiveKo();
                if (!passiveKo && analysis.finisherPnx() != null && !analysis.finisherPnx().isEmpty()) {
                    com.cobblemon.mod.common.battles.pokemon.BattlePokemon resolvedBp = null;
                    for (var act : pActor.getActivePokemon()) {
                        if (act == null || act.getBattlePokemon() == null) continue;
                        String pnx = act.getPNX();
                        if (pnx != null && pnx.equalsIgnoreCase(analysis.finisherPnx())) {
                            resolvedBp = act.getBattlePokemon();
                            break;
                        }
                    }
                    if (resolvedBp == null && pActor.getActivePokemon().size() == 1
                            && analysis.finisherPnx().startsWith(pActor.getShowdownId())) {
                        var only = pActor.getActivePokemon().getFirst();
                        if (only != null) resolvedBp = only.getBattlePokemon();
                    }
                    if (resolvedBp != null && resolvedBp.getOriginalPokemon() != null) {
                        Pokemon fin = resolvedBp.getOriginalPokemon();
                        verifiedFinisherUuid = fin.getUuid().toString();
                        verifiedFinisherSpecies = species(fin);
                        verifiedFinisherForm = form(fin);
                        verifiedFinisherShiny = fin.getShiny();
                    }
                }
            }
        } catch (Throwable ignored) {
            // Safe fallback if a custom battle format omits showdown messages
        }
        return new BattleSnapshot(activeLevel, finisherUuid, finishingMoveType, superEffective, switched,
            !fainted.isEmpty(), Set.copyOf(participated), Set.copyOf(fainted), battleWon,
            passiveKo, verifiedFinisherUuid, verifiedFinisherSpecies, verifiedFinisherForm, verifiedFinisherShiny);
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

    private static String species(Pokemon pokemon) {
        return pokemon.getSpecies().getResourceIdentifier().toString();
    }

    private static String form(Pokemon pokemon) {
        for (String aspect : pokemon.getAspects()) {
            String normalized = AtlasManager.normalizeForm(aspect);
            if (normalized.equals("galarian") || normalized.equals("alolan")
                || normalized.equals("hisuian") || normalized.equals("paldean")) {
                return normalized;
            }
        }
        String name = pokemon.getForm() == null ? "" : pokemon.getForm().getName();
        return "normal".equalsIgnoreCase(name) ? "" : AtlasManager.normalizeForm(name);
    }

    private static Map<String, Set<String>> pokemonTargets(Pokemon pokemon) {
        var targets = new HashMap<String, Set<String>>();
        targets.put("species", Set.of(species(pokemon)));
        targets.put("pokemon_uuid", Set.of(pokemon.getUuid().toString()));
        targets.put("pokemon_type", pokemonTypes(pokemon.getTypes()));
        return targets;
    }

    private static Set<String> pokemonTypes(Iterable<ElementalType> elementalTypes) {
        Set<String> types = new HashSet<>();
        for (ElementalType type : elementalTypes) types.add(type.getName().toLowerCase(Locale.ROOT));
        return Set.copyOf(types);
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
