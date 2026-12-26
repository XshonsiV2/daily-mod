/*
 * Decompiled with CFR 0.152.
 */
package com.cobbleverse.challenges;

import com.cobbleverse.challenges.ChallengeManager;
import com.cobbleverse.challenges.ChallengeNetworking;
import com.cobbleverse.challenges.CobblemonBridge;
import com.cobbleverse.challenges.VanillaChallengeEvents;
import com.mojang.brigadier.arguments.ArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.command.CommandManager;
import net.minecraft.server.command.ServerCommandSource;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.text.Text;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public final class CobbleverseChallenges
implements ModInitializer {
    public static final String MOD_ID = "cobbleverse_challenges";
    public static final Logger LOGGER = LoggerFactory.getLogger((String)"cobbleverse_challenges");
    private static ChallengeManager manager;

    public void onInitialize() {
        manager = new ChallengeManager();
        ChallengeNetworking.registerServer();
        MilestonePayout.register();
        VanillaChallengeEvents.register(manager);
        CobblemonBridge.register();
        ServerLifecycleEvents.SERVER_STARTED.register(manager::start);
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> {
            manager.beginShutdown();
            manager.stop();
        });
        net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents.DISCONNECT.register((handler, server) ->
            server.execute(() -> manager.onDisconnect(handler.player.getUuid())));
        ServerTickEvents.END_SERVER_TICK.register(this::tick);
        CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, environment) -> dispatcher.register((LiteralArgumentBuilder)((LiteralArgumentBuilder)((LiteralArgumentBuilder)CommandManager.literal((String)"challenges").then(CommandManager.literal((String)"status").executes(context -> {
            ((ServerCommandSource)context.getSource()).sendFeedback(() -> Text.literal((String)manager.status()), false);
            return 1;
        }))).then(((LiteralArgumentBuilder)CommandManager.literal((String)"reload").requires(source -> source.hasPermissionLevel(2))).executes(context -> {
            boolean reloaded = manager.reloadCatalog();
            ((ServerCommandSource)context.getSource()).sendFeedback(
                () -> Text.translatable(reloaded
                    ? "message.cobbleverse_challenges.catalog_reloaded"
                    : "message.cobbleverse_challenges.catalog_reload_failed"),
                true
            );
            return reloaded ? 1 : 0;
        }))).then(CommandManager.literal((String)"claim").then(CommandManager.argument((String)"id", (ArgumentType)StringArgumentType.word()).executes(context -> {
            ServerPlayerEntity player = ((ServerCommandSource)context.getSource()).getPlayerOrThrow();
            String id = StringArgumentType.getString((CommandContext)context, (String)"id");
            if (id.startsWith("cv52_")) {
                return manager.claimAtlas(player, id) ? 1 : 0;
            }
            return manager.claim(player, id) ? 1 : 0;
        }))).then(CommandManager.literal((String)"atlas").then(CommandManager.literal((String)"accept").executes(context -> {
            ServerPlayerEntity player = ((ServerCommandSource)context.getSource()).getPlayerOrThrow();
            return manager.acceptAtlasCharter(player) ? 1 : 0;
        })))));
        LOGGER.info("Cobbleverse Challenges inicializado");
    }

    private void tick(MinecraftServer server) {
        manager.tick(server);
    }

    public static ChallengeManager manager() {
        return manager;
    }
}
