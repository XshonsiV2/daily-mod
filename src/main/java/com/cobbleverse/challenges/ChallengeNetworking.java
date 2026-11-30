/*
 * Decompiled with CFR 0.152.
 */
package com.cobbleverse.challenges;

import com.cobbleverse.challenges.CobbleverseChallenges;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.network.RegistryByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.packet.CustomPayload;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.util.Identifier;

public final class ChallengeNetworking {
    public static final CustomPayload.Id<ChallengePayload> STATE_ID = new CustomPayload.Id(Identifier.of((String)"cobbleverse_challenges", (String)"state"));
    public static final CustomPayload.Id<RequestPayload> REQUEST_ID = new CustomPayload.Id(Identifier.of((String)"cobbleverse_challenges", (String)"request"));
    private static final PacketCodec<RegistryByteBuf, ChallengePayload> CODEC = PacketCodec.of(
        (payload, buffer) -> buffer.writeString(payload.data, 262_144),
        buffer -> new ChallengePayload(buffer.readString(262_144))
    );
    private static final PacketCodec<RegistryByteBuf, RequestPayload> REQUEST_CODEC = PacketCodec.of(
        (payload, buffer) -> buffer.writeString(payload.data, 128),
        buffer -> new RequestPayload(buffer.readString(128))
    );

    private ChallengeNetworking() {
    }

    public static void registerServer() {
        PayloadTypeRegistry.playS2C().register(STATE_ID, CODEC);
        PayloadTypeRegistry.playC2S().register(REQUEST_ID, REQUEST_CODEC);
        ServerPlayNetworking.registerGlobalReceiver(REQUEST_ID, (payload, context) -> context.server().execute(() -> CobbleverseChallenges.manager().handleClientRequest(context.player(), payload.data)));
    }

    public static void send(ServerPlayerEntity player, String data) {
        if (ServerPlayNetworking.canSend((ServerPlayerEntity)player, STATE_ID)) {
            ServerPlayNetworking.send((ServerPlayerEntity)player, (CustomPayload)new ChallengePayload(data));
        }
    }

    public record ChallengePayload(String data) implements CustomPayload
    {
        public CustomPayload.Id<? extends CustomPayload> getId() {
            return STATE_ID;
        }
    }

    public record RequestPayload(String data) implements CustomPayload
    {
        public CustomPayload.Id<? extends CustomPayload> getId() {
            return REQUEST_ID;
        }
    }
}
