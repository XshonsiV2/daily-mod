package com.cobbleverse.challenges.client;

import static com.cobbleverse.challenges.client.QuestTheme.*;

import com.cobblemon.mod.common.api.pokemon.PokemonSpecies;
import com.cobblemon.mod.common.client.gui.PokemonGuiUtilsKt;
import com.cobblemon.mod.common.client.gui.ProfileTransformType;
import com.cobblemon.mod.common.client.render.models.blockbench.FloatingState;
import com.cobblemon.mod.common.entity.PoseType;
import com.cobblemon.mod.common.pokemon.RenderablePokemon;
import com.cobblemon.mod.common.pokemon.Species;
import com.cobbleverse.challenges.atlas133.CodexGuide;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.item.ItemStack;
import net.minecraft.registry.Registries;
import net.minecraft.resource.ResourceManager;
import net.minecraft.util.Identifier;
import org.joml.Quaternionf;

/**
 * Client-only icon & specimen renderer. Loaded once on screen init or resource reload;
 * never parses JSON or resolves resources per frame. Uses CodexGuide.portrait() for eased
 * entrance and subtle motion with reduced-motion support, without mutating any live entity.
 */
final class AtlasIcons {
    private static final Identifier INDEX = Identifier.of("cobbleverse_challenges", "atlas/icons.json");

    private final Map<String, Entry> byQuest = new HashMap<>();
    private final FloatingState poseState = new FloatingState();
    private boolean liveRenderDisabled;

    private record Entry(Identifier sprite, ItemStack stack, Identifier fallback,
                         RenderablePokemon pokemon, boolean shiny) {}

    AtlasIcons(ResourceManager resources) {
        var file = resources.getResource(INDEX);
        if (file.isEmpty()) return;
        var textureCache = new HashMap<String, Identifier>();
        var speciesCache = new HashMap<String, RenderablePokemon>();
        try (var reader = file.get().getReader()) {
            var root = JsonParser.parseReader(reader).getAsJsonObject();
            for (var row : root.entrySet()) {
                if (!row.getValue().isJsonObject()) continue;
                JsonObject v = row.getValue().getAsJsonObject();
                Identifier sprite = texture(resources, textureCache, v, "sprite");
                Identifier fallback = texture(resources, textureCache, v, "fallback");
                ItemStack item = ItemStack.EMPTY;
                if (v.has("item")) {
                    Identifier id = Identifier.tryParse(v.get("item").getAsString());
                    if (id != null) {
                        item = Registries.ITEM.getOrEmpty(id).map(ItemStack::new).orElse(ItemStack.EMPTY);
                    }
                }
                boolean shiny = v.has("shinyBadge") && v.get("shinyBadge").getAsBoolean();
                RenderablePokemon pokemon = null;
                if (v.has("species")) {
                    String speciesId = v.get("species").getAsString();
                    String form = v.has("form") ? v.get("form").getAsString() : "";
                    String cacheKey = speciesId + "|" + form + "|" + shiny;
                    if (!speciesCache.containsKey(cacheKey)) {
                        speciesCache.put(cacheKey, resolvePokemon(speciesId, form, shiny));
                    }
                    pokemon = speciesCache.get(cacheKey);
                }
                if (sprite != null || !item.isEmpty() || fallback != null || pokemon != null) {
                    byQuest.put(row.getKey(), new Entry(sprite, item, fallback, pokemon, shiny));
                }
            }
        } catch (IOException | RuntimeException badPack) {
            byQuest.clear();
        }
    }

    private static RenderablePokemon resolvePokemon(String speciesId, String form, boolean shiny) {
        try {
            Identifier id = Identifier.tryParse(speciesId);
            if (id == null) return null;
            Species species = PokemonSpecies.getByIdentifier(id);
            if (species == null || !species.getImplemented()) return null;
            Set<String> aspects = new LinkedHashSet<>();
            if (shiny) aspects.add("shiny");
            if (form != null && !form.isBlank()) aspects.add(form);
            return new RenderablePokemon(species, aspects, ItemStack.EMPTY);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static Identifier texture(ResourceManager manager, Map<String, Identifier> cache,
                                      JsonObject data, String field) {
        if (!data.has(field)) return null;
        String path = data.get(field).getAsString();
        if (!cache.containsKey(path)) {
            Identifier id = Identifier.tryParse(path);
            cache.put(path, id != null && manager.getResource(id).isPresent() ? id : null);
        }
        return cache.get(path);
    }

    boolean has(String questId) {
        return byQuest.containsKey(questId);
    }

    /** Draws a 16x16 icon for list rows, map nodes, and history cards. */
    boolean draw(DrawContext ctx, String quest, int x, int y) {
        Entry e = byQuest.get(quest);
        if (e == null) return false;
        if (e.sprite != null) {
            ctx.drawTexture(e.sprite, x, y, 16, 16, 0f, 0f, 16, 16, 16, 16);
        } else if (!e.stack.isEmpty()) {
            ctx.drawItemWithoutEntity(e.stack, x, y);
        } else if (e.fallback != null) {
            ctx.drawTexture(e.fallback, x, y, 16, 16, 0f, 0f, 64, 64, 64, 64);
        } else {
            return false;
        }
        if (e.shiny) drawShinyEmblem(ctx, x + 11, y);
        return true;
    }

    boolean drawPortrait(DrawContext ctx, String quest, int x, int y, int size, float delta) {
        return drawPortrait(ctx, quest, x, y, size, delta, 300L, true);
    }

    /**
     * Draws a framed Pokédex specimen showcase with smooth reveal and subtle bob via CodexGuide.portrait().
     * Respects reducedMotion, shiny palettes and regional forms; falls back to PNG or ItemStack if models are absent.
     */
    boolean drawPortrait(DrawContext ctx, String quest, int x, int y, int size, float delta,
                         long elapsedMs, boolean reducedMotion) {
        Entry e = byQuest.get(quest);
        if (e == null || size < 16) return false;
        CodexGuide.Pose pose = CodexGuide.portrait(elapsedMs, reducedMotion);

        int edge = e.shiny ? MILESTONE_GOLD : CARD_EDGE;
        ctx.fill(x + 1, y, x + size - 1, y + size, edge);
        ctx.fill(x, y + 1, x + 1, y + size - 1, edge);
        ctx.fill(x + size - 1, y + 1, x + size, y + size - 1, edge);
        ctx.fill(x + 1, y + 1, x + size - 1, y + size - 1, HEADER);
        if (e.shiny) {
            ctx.fill(x + 2, y + 2, x + size - 2, y + 3, MILESTONE_GOLD_BACKGROUND);
        }

        int pad = 3;
        int inner = size - pad * 2;
        boolean drawn = false;
        if (e.sprite != null) {
            var matrices = ctx.getMatrices();
            matrices.push();
            matrices.translate(x + size / 2.0, y + size / 2.0 + pose.offsetY(), 0.0);
            matrices.scale(pose.scale(), pose.scale(), 1.0F);
            ctx.drawTexture(e.sprite, -inner / 2, -inner / 2, inner, inner, 0f, 0f, 16, 16, 16, 16);
            matrices.pop();
            drawn = true;
        } else if (e.pokemon != null && !liveRenderDisabled) {
            try {
                ctx.enableScissor(x + 1, y + 1, x + size - 1, y + size - 1);
                var matrices = ctx.getMatrices();
                matrices.push();
                matrices.translate(x + size / 2.0, y + size - 6.0 + pose.offsetY(), 50.0);
                float scale = Math.max(10.0F, inner * 0.42F * pose.scale());
                Quaternionf rotation = new Quaternionf().rotationXYZ(
                    (float) Math.toRadians(13.0),
                    (float) Math.toRadians(35.0 + pose.yawDegrees()),
                    0.0F
                );
                PokemonGuiUtilsKt.drawProfilePokemon(
                    e.pokemon, matrices, rotation, PoseType.PROFILE, poseState,
                    delta, scale, ProfileTransformType.PROFILE, true,
                    1.0F, 1.0F, 1.0F, 1.0F, 0.0F, 0.0F, 15728880);
                matrices.pop();
                ctx.disableScissor();
                drawn = true;
            } catch (Throwable failed) {
                try { ctx.disableScissor(); } catch (Throwable ignored) {}
                liveRenderDisabled = true;
            }
        }
        if (!drawn) {
            var matrices = ctx.getMatrices();
            matrices.push();
            matrices.translate(x + size / 2.0, y + size / 2.0 + pose.offsetY(), 0.0);
            matrices.scale(pose.scale(), pose.scale(), 1.0F);
            if (!e.stack.isEmpty()) {
                float scale = inner / 16.0F;
                matrices.scale(scale, scale, 1.0F);
                ctx.drawItemWithoutEntity(e.stack, -8, -8);
                drawn = true;
            } else if (e.fallback != null) {
                ctx.drawTexture(e.fallback, -inner / 2, -inner / 2, inner, inner, 0f, 0f, 64, 64, 64, 64);
                drawn = true;
            }
            matrices.pop();
        }
        if (drawn && e.shiny) {
            drawShinyEmblem(ctx, x + size - 8, y + 3);
        }
        return drawn;
    }

    static void drawShinyEmblem(DrawContext ctx, int x, int y) {
        ctx.fill(x + 1, y, x + 4, y + 5, OUTLINE);
        ctx.fill(x, y + 1, x + 5, y + 4, OUTLINE);
        ctx.fill(x + 2, y, x + 3, y + 5, MILESTONE_GOLD_BACKGROUND);
        ctx.fill(x, y + 2, x + 5, y + 3, MILESTONE_GOLD_BACKGROUND);
    }
}
