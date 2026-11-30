/*
 * Decompiled with CFR 0.152.
 */
package com.cobbleverse.challenges.client;

import com.cobbleverse.challenges.ChallengeNetworking;
import com.cobbleverse.challenges.CobbleverseChallenges;
import com.cobbleverse.challenges.client.ChallengeScreen;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.network.packet.CustomPayload;

public final class ClientChallengeState {
    private static volatile JsonObject snapshot = new JsonObject();

    private ClientChallengeState() {
    }

    public static void register() {
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> snapshot = new JsonObject());
        ClientPlayNetworking.registerGlobalReceiver(ChallengeNetworking.STATE_ID, (payload, context) -> context.client().execute(() -> {
            if (payload.data().startsWith("sync:")) {
                try {
                    JsonObject parsed = JsonParser.parseString(payload.data().substring(5)).getAsJsonObject();
                    snapshot = parsed;
                    Screen patt0$temp = context.client().currentScreen;
                    if (patt0$temp instanceof ChallengeScreen) {
                        ChallengeScreen screen = (ChallengeScreen)patt0$temp;
                        screen.refresh();
                    }
                }
                catch (RuntimeException exception) {
                    CobbleverseChallenges.LOGGER.warn("Ignoring malformed Daily Quest state snapshot.", exception);
                }
            }
        }));
    }

    public static JsonObject snapshot() {
        return snapshot;
    }

    public static void requestClaim(String id) {
        if (id == null || !id.matches("[a-z0-9][a-z0-9_-]{0,63}")) {
            return;
        }
        if (ClientPlayNetworking.canSend(ChallengeNetworking.REQUEST_ID)) {
            ClientPlayNetworking.send((CustomPayload)new ChallengeNetworking.RequestPayload("claim:" + id));
        } else {
            CobbleverseChallenges.LOGGER.warn("Cannot claim a Daily Quest challenge because the server does not support its request payload.");
        }
    }

    public static void requestSync() {
        if (ClientPlayNetworking.canSend(ChallengeNetworking.REQUEST_ID)) {
            ClientPlayNetworking.send((CustomPayload)new ChallengeNetworking.RequestPayload("sync"));
        } else {
            CobbleverseChallenges.LOGGER.warn("Cannot request Daily Quest state because the server does not support its request payload.");
        }
    }
}
