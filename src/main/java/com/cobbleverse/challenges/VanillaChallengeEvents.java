/*
 * Decompiled with CFR 0.152.
 */
package com.cobbleverse.challenges;

import com.cobbleverse.challenges.ChallengeManager;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.server.network.ServerPlayerEntity;

public final class VanillaChallengeEvents {
    private VanillaChallengeEvents() {
    }

    public static void register(ChallengeManager manager) {
        PlayerBlockBreakEvents.AFTER.register((world, player, pos, state, blockEntity) -> {
            if (player instanceof ServerPlayerEntity) {
                ServerPlayerEntity serverPlayer = (ServerPlayerEntity)player;
                manager.record(serverPlayer, "mine");
            }
        });
        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> manager.onJoin(handler.player));
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            for (ServerPlayerEntity player : server.getPlayerManager().getPlayerList()) {
                if (player.age % 20 == 0) {
                    manager.trackFishing(player);
                }
                manager.recordExploration(player);
                if (player.age % 100 == 0) {
                    manager.trackCrafting(player);
                }
            }
        });
    }
}
