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

    private record Entry(Identifier sprite, ItemStack stack, Identifier fallback, Identifier pixelArt,
                         int pixelArtSize, RenderablePokemon pokemon, boolean shiny) {}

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
                String speciesId = "";
                if (v.has("species")) {
                    speciesId = v.get("species").getAsString();
                    String form = v.has("form") ? v.get("form").getAsString() : "";
                    String cacheKey = speciesId + "|" + form + "|" + shiny;
                    if (!speciesCache.containsKey(cacheKey)) {
                        speciesCache.put(cacheKey, resolvePokemon(speciesId, form, shiny));
                    }
                    pokemon = speciesCache.get(cacheKey);
                }
                String artRel = resolveDistinctPixelArt(speciesId, row.getKey());
                Identifier pixelArt = null;
                int pixelArtSize = 32;
                if (artRel != null) {
                    Identifier cand = Identifier.of("cobbleverse_challenges", "textures/gui/chronicles/" + artRel + ".png");
                    if (resources.getResource(cand).isPresent()) {
                        pixelArt = cand;
                        pixelArtSize = artRel.startsWith("relics/") ? 48
                            : (artRel.startsWith("badges/") || artRel.startsWith("structures/") || artRel.startsWith("trophies/")) ? 64
                            : artRel.startsWith("portraits/") ? 96 : 32;
                    }
                }
                if (sprite != null || !item.isEmpty() || fallback != null || pixelArt != null || pokemon != null) {
                    byQuest.put(row.getKey(), new Entry(sprite, item, fallback, pixelArt, pixelArtSize, pokemon, shiny));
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

    /** Maps legendary species & families to distinct original 1.3.4 pixel-art silhouettes instead of a generic orb. */
    private static String resolveDistinctPixelArt(String speciesId, String questId) {
        String s = speciesId == null ? "" : speciesId.toLowerCase(java.util.Locale.ROOT);
        if (s.contains("articuno")) return "relics/relic_frost_feather";
        if (s.contains("zapdos")) return "items/item_thunder_feather";
        if (s.contains("moltres")) return "items/item_ember_feather";
        if (s.contains("mewtwo")) return "relics/relic_mewtwo_vial";
        if (s.contains("mew")) return "items/item_dna_helix";
        if (s.contains("hooh") || s.contains("ho_oh")) return "items/item_rainbow_wing";
        if (s.contains("lugia")) return "items/item_tidal_bell";
        if (s.contains("celebi") || s.contains("shaymin") || s.contains("virizion") || s.contains("zarude")) return "items/item_rainbow_wing";
        if (s.contains("raikou") || s.contains("regieleki") || s.contains("zeraora") || s.contains("tapu_koko") || s.contains("miraidon")) return "items/item_thunder_feather";
        if (s.contains("entei") || s.contains("heatran") || s.contains("victini") || s.contains("volcanion") || s.contains("chi_yu")) return "items/item_ember_feather";
        if (s.contains("suicune") || s.contains("kyogre") || s.contains("manaphy") || s.contains("phione") || s.contains("tapu_fini")) return "items/item_blue_orb";
        if (s.contains("groudon") || s.contains("ting_lu")) return "items/item_red_orb";
        if (s.contains("rayquaza") || s.contains("deoxys") || s.contains("jirachi")) return "relics/relic_hoenn_meteor";
        if (s.contains("latias") || s.contains("latios")) return "items/item_jade_orb";
        if (s.contains("regi")) return "items/item_amber_fossil";
        if (s.contains("arceus")) return "relics/relic_sinnoh_flute";
        if (s.contains("dialga") || s.contains("palkia")) return "items/item_azure_flute";
        if (s.contains("giratina") || s.contains("darkrai") || s.contains("marshadow") || s.contains("spectrier")) return "items/item_griseous_orb";
        if (s.contains("uxie") || s.contains("mesprit") || s.contains("azelf") || s.contains("pecharunt") || s.contains("okidogi") || s.contains("munkidori") || s.contains("fezandipiti")) return "items/item_red_chain";
        if (s.contains("cresselia") || s.contains("lunala")) return "items/item_moon_flute";
        if (s.contains("solgaleo") || s.contains("cosmog")) return "items/item_sun_flute";
        if (s.contains("reshiram")) return "items/item_light_stone";
        if (s.contains("zekrom")) return "items/item_dark_stone";
        if (s.contains("kyurem")) return "relics/relic_unova_stone";
        if (s.contains("cobalion") || s.contains("terrakion") || s.contains("keldeo") || s.contains("zacian") || s.contains("urshifu") || s.contains("kubfu")) return "items/item_rusted_sword";
        if (s.contains("zamazenta")) return "items/item_rusted_shield";
        if (s.contains("zygarde")) return "items/item_zygarde_cell";
        if (s.contains("xerneas") || s.contains("yveltal") || s.contains("diancie")) return "relics/relic_kalos_prism";
        if (s.contains("necrozma") || s.contains("tapu_")) return "relics/relic_alola_zcrest";
        if (s.contains("calyrex") || s.contains("glastrier") || s.contains("eternatus")) return "relics/relic_galar_crown";
        if (s.contains("ogerpon") || s.contains("wo_chien")) return "items/item_teal_mask";
        if (s.contains("terapagos") || s.contains("koraidon") || s.contains("chien_pao")) return "relics/relic_paldea_tera";
        if (s.contains("iron") || s.contains("roaring") || s.contains("walking") || s.contains("raging") || s.contains("gouging") || s.contains("flutter") || s.contains("great_tusk") || s.contains("scream") || s.contains("brute") || s.contains("slither") || s.contains("sandy")) return "relics/relic_paradox_lens";
        if (!s.isEmpty()) return "items/item_paradox_disk";
        return null;
    }

    /** Draws a 16x16 icon for list rows and history cards. */
    boolean draw(DrawContext ctx, String quest, int x, int y) {
        return drawSized(ctx, quest, x, y, 16);
    }

    /** Draws a crisp nearest-neighbor icon scaled to any medallion size (16..32px). */
    boolean drawSized(DrawContext ctx, String quest, int x, int y, int size) {
        Entry e = byQuest.get(quest);
        if (e == null) return false;
        if (e.sprite != null) {
            ctx.drawTexture(e.sprite, x, y, size, size, 0f, 0f, 16, 16, 16, 16);
        } else if (e.pixelArt != null) {
            int ps = e.pixelArtSize;
            ctx.drawTexture(e.pixelArt, x, y, size, size, 0f, 0f, ps, ps, ps, ps);
        } else if (!e.stack.isEmpty()) {
            if (size == 16) {
                ctx.drawItemWithoutEntity(e.stack, x, y);
            } else {
                var m = ctx.getMatrices();
                m.push();
                m.translate(x, y, 0);
                float sc = size / 16.0F;
                m.scale(sc, sc, 1.0F);
                ctx.drawItemWithoutEntity(e.stack, 0, 0);
                m.pop();
            }
        } else if (e.fallback != null) {
            ctx.drawTexture(e.fallback, x, y, size, size, 0f, 0f, 64, 64, 64, 64);
        } else {
            return false;
        }
        if (e.shiny) drawShinyEmblem(ctx, x + size - 5, y);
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
            if (e.pixelArt != null) {
                int ps = e.pixelArtSize;
                ctx.drawTexture(e.pixelArt, -inner / 2, -inner / 2, inner, inner, 0f, 0f, ps, ps, ps, ps);
                drawn = true;
            } else if (!e.stack.isEmpty()) {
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
