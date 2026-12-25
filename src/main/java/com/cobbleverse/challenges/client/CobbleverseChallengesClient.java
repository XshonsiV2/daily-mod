package com.cobbleverse.challenges.client;

import com.cobbleverse.challenges.CobbleverseChallenges;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.resource.ResourceManagerHelper;
import net.fabricmc.fabric.api.resource.SimpleSynchronousResourceReloadListener;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.util.InputUtil;
import net.minecraft.resource.ResourceManager;
import net.minecraft.resource.ResourceType;
import net.minecraft.util.Identifier;
import org.lwjgl.glfw.GLFW;

public final class CobbleverseChallengesClient implements ClientModInitializer {
    @Override
    public void onInitializeClient() {
        ClientChallengeState.register();
        QuestHud.register();
        ResourceManagerHelper.get(ResourceType.CLIENT_RESOURCES).registerReloadListener(new SimpleSynchronousResourceReloadListener() {
            @Override
            public Identifier getFabricId() {
                return Identifier.of(CobbleverseChallenges.MOD_ID, "chronicles_cache_cleanup");
            }

            @Override
            public void reload(ResourceManager manager) {
                AtlasIcons.invalidate();
                LegendsCodexView.clearCaches();
            }
        });
        KeyBinding openChallenges = KeyBindingHelper.registerKeyBinding(
            new KeyBinding("key.cobbleverse_challenges.open", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_K, "key.categories.misc")
        );
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            boolean openRequested = false;
            while (openChallenges.wasPressed()) {
                openRequested = true;
            }
            if (openRequested && !(client.currentScreen instanceof ChallengeScreen)) {
                // Join, progression, delivery and rollover already push authoritative snapshots.
                var state = ClientChallengeState.snapshot();
                long now = System.currentTimeMillis();
                if (state.dailyReset() <= now || state.weeklyReset() <= now) ClientChallengeState.requestSync();
                client.setScreen(new ChallengeScreen());
            }
        });
    }
}
