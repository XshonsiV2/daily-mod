/*
 * Decompiled with CFR 0.152.
 */
package com.cobbleverse.challenges.client;

import com.cobbleverse.challenges.client.ChallengeScreen;
import com.cobbleverse.challenges.client.ClientChallengeState;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.util.InputUtil;

public final class CobbleverseChallengesClient
implements ClientModInitializer {
    private static KeyBinding openChallenges;

    public void onInitializeClient() {
        ClientChallengeState.register();
        openChallenges = KeyBindingHelper.registerKeyBinding((KeyBinding)new KeyBinding("key.cobbleverse_challenges.open", InputUtil.Type.KEYSYM, 75, "key.categories.misc"));
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            while (openChallenges.wasPressed()) {
                ClientChallengeState.requestSync();
                client.setScreen((Screen)new ChallengeScreen());
            }
        });
    }
}

