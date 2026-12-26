package com.cobbleverse.challenges.client;

import static com.cobbleverse.challenges.client.QuestTheme.*;

import com.cobblemon.mod.common.api.pokemon.PokemonSpecies;
import com.cobblemon.mod.common.client.gui.PokemonGuiUtilsKt;
import com.cobblemon.mod.common.client.gui.ProfileTransformType;
import com.cobblemon.mod.common.client.render.models.blockbench.FloatingState;
import com.cobblemon.mod.common.client.render.models.blockbench.repository.VaryingModelRepository;
import com.cobblemon.mod.common.entity.PoseType;
import com.cobblemon.mod.common.pokemon.RenderablePokemon;
import com.cobblemon.mod.common.pokemon.Species;
import com.cobbleverse.challenges.AtlasCatalog;
import com.cobbleverse.challenges.AtlasCatalog.Row;
import com.cobbleverse.challenges.AtlasRules.Task;
import com.cobbleverse.challenges.CobbleverseChallenges;
import com.cobbleverse.challenges.atlas133.CodexGuide;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.item.ItemStack;
import net.minecraft.registry.Registries;
import net.minecraft.resource.ResourceManager;
import net.minecraft.util.Identifier;
import org.joml.Quaternionf;

/**
 * Client-only icon, 3D Cobblemon specimen showcase, and regional map texture resolver (Daily Quest 1.4.2).
 * Map, inspector and detail use the same indexed sprite. A model is only needed
 * when a pack or a new species has no individual sprite.
 * Resolved once on screen init or resource reload; zero JSON parsing or disk reads per frame.
 */
final class AtlasIcons {
    private static final Identifier INDEX = Identifier.of(CobbleverseChallenges.MOD_ID, "atlas/icons.json");
    private static final Identifier SEAL_QUILL = Identifier.of(CobbleverseChallenges.MOD_ID, "textures/gui/atlas135/items/item_codex_seal_quill.png");
    private static final Identifier LEAGUE_HALL = Identifier.of(CobbleverseChallenges.MOD_ID, "textures/gui/atlas135/structures/struct_league_hall.png");

    private static final Map<String, String> REGION_SLUGS = Map.ofEntries(
        Map.entry("legendaries", "kanto"),
        Map.entry("johto_legenderies", "johto"),
        Map.entry("hoenn_legenderies", "hoenn"),
        Map.entry("legendaries_6187957a8895dbf9", "sinnoh"),
        Map.entry("generation_v", "unova"),
        Map.entry("generation_vi", "kalos"),
        Map.entry("generation_vii", "alola"),
        Map.entry("generation_viii", "galar"),
        Map.entry("generation_ix", "paldea"),
        Map.entry("paradox", "paradox")
    );

    private final Map<String, Entry> byQuest = new HashMap<>();
    private final Map<String, Identifier> regionMaps = new HashMap<>();
    private final Map<String, FloatingState> poseStates = new HashMap<>();
    private final Map<String, Identifier> speciesSpriteCache = new HashMap<>();
    private final Map<String, RenderablePokemon> speciesModelCache = new HashMap<>();
    private final ResourceManager resources;
    private final boolean hasSealQuill;
    private final boolean hasLeagueHall;
    private static volatile int generation;
    private final int loadedGeneration = generation;

    static void invalidate() { generation++; }
    boolean stale() { return loadedGeneration != generation; }

    record ModelTransform(double tx, double ty, double tz, float scale, boolean useSummaryTransform, float yawBaseDeg) {}

    private record Entry(
        Identifier structureArt,
        Identifier itemArt,
        ItemStack stack,
        Identifier sprite,
        Identifier pixelArt,
        Identifier fallback,
        RenderablePokemon pokemon,
        String poseKey,
        boolean shiny,
        boolean hasIndividualArt
    ) {}

    AtlasIcons(ResourceManager resources) {
        this.resources = resources;
        this.hasSealQuill = resources.getResource(SEAL_QUILL).isPresent();
        this.hasLeagueHall = resources.getResource(LEAGUE_HALL).isPresent();
        for (String slug : REGION_SLUGS.values()) {
            Identifier mapId = Identifier.of(CobbleverseChallenges.MOD_ID, "textures/gui/atlas135/maps/map_" + slug + ".png");
            if (resources.getResource(mapId).isPresent()) {
                regionMaps.put(slug, mapId);
            }
        }

        AtlasCatalog catalog = ClientAtlasState.catalog();
        var existsCache = new HashMap<Identifier, Boolean>();
        var speciesCache = new HashMap<String, RenderablePokemon>();

        // Load low priority first. A partial pack can replace one row without
        // losing the rest of the bundled index, including form-specific paths.
        for (var file : resources.getAllResources(INDEX)) {
            try (var reader = file.getReader()) {
                var root = JsonParser.parseReader(reader).getAsJsonObject();
                for (var entry : root.entrySet()) {
                    if (!entry.getValue().isJsonObject()) continue;
                    String questId = entry.getKey();
                    Row row = catalog == null ? null : catalog.row(questId);
                    try {
                        buildEntry(resources, existsCache, speciesCache, questId, row, entry.getValue().getAsJsonObject());
                    } catch (RuntimeException invalid) {
                        CobbleverseChallenges.LOGGER.warn("Invalid atlas icon {}", questId, invalid);
                    }
                }
            } catch (IOException | RuntimeException badPack) {
                CobbleverseChallenges.LOGGER.warn("Could not read {}", INDEX, badPack);
            }
        }

        // 2. Ensure every Codex quest & gate in atlas.json has a crisp entry even if absent from icons.json
        if (catalog != null) {
            for (Row row : catalog.orderedRows()) {
                if (!byQuest.containsKey(row.id())) {
                    buildEntry(resources, existsCache, speciesCache, row.id(), row, new JsonObject());
                }
            }
        }
    }

    private void buildEntry(ResourceManager resources, Map<Identifier, Boolean> existsCache,
                            Map<String, RenderablePokemon> speciesCache, String questId, Row row, JsonObject v) {
        Identifier sprite = textureField(resources, existsCache, v, "sprite");
        Entry previous = byQuest.get(questId);
        if (sprite == null && previous != null) sprite = previous.sprite;
        Identifier fallback = textureField(resources, existsCache, v, "fallback");
        // Suppress generic purple orb fallback when better distinct art is available
        boolean fallbackIsGenericOrb = fallback != null && fallback.getPath().endsWith("/orb.png");

        String itemRaw = v.has("item") ? v.get("item").getAsString() : "";
        if (itemRaw.isEmpty() && row != null) {
            for (Task t : row.tasks()) {
                if ("item".equals(t.kind()) && !t.target().isBlank()) {
                    itemRaw = t.target();
                    break;
                }
            }
        }
        ItemStack stack = ItemStack.EMPTY;
        if (!itemRaw.isEmpty()) {
            Identifier id = Identifier.tryParse(itemRaw);
            if (id != null) {
                stack = Registries.ITEM.getOrEmpty(id).map(ItemStack::new).orElse(ItemStack.EMPTY);
            }
        }

        boolean shiny = (v.has("shinyBadge") && v.get("shinyBadge").getAsBoolean()) || (row != null && row.shiny());
        String speciesId = v.has("species") ? v.get("species").getAsString() : "";
        String form = v.has("form") ? v.get("form").getAsString() : "";
        if (speciesId.isEmpty() && row != null) {
            for (Task t : row.tasks()) {
                if (("catch".equals(t.kind()) || "evolve_into".equals(t.kind()) || "revive_fossil".equals(t.kind()))
                    && !t.target().isBlank()) {
                    speciesId = t.target();
                    if (form.isEmpty()) form = t.form();
                    break;
                }
            }
        }
        // Special case: Armored Mewtwo advancement quest
        if ("cv52_1cc53f5e30bc1aed".equals(questId) && speciesId.isEmpty()) {
            speciesId = "cobblemon:armored_mewtwo";
        }

        RenderablePokemon pokemon = null;
        String poseKey = "";
        if (sprite == null && !speciesId.isEmpty() && !"cobblemon:armored_mewtwo".equals(speciesId)) {
            poseKey = speciesId + "|" + form + "|" + shiny;
            if (!speciesCache.containsKey(poseKey)) {
                speciesCache.put(poseKey, resolvePokemon(speciesId, form, shiny));
            }
            pokemon = speciesCache.get(poseKey);
        }

        Identifier structureArt = resolveStructureArt(resources, existsCache, questId, row);
        Identifier itemArt = resolveItemArt(resources, existsCache, questId, itemRaw, row);
        Identifier pixelArt = null;
        if (speciesId.isEmpty() && sprite == null && row != null && row.chapter() != null && fallback == null) {
            pixelArt = pickTex(resources, existsCache, "chronicles/badges/badge_" + regionSlug(row.chapter()));
        }

        boolean individual = pokemon != null || structureArt != null || itemArt != null || !stack.isEmpty() || sprite != null;
        Identifier safeFallback = (fallbackIsGenericOrb && (individual || pixelArt != null)) ? null : fallback;

        if (structureArt != null || itemArt != null
            || !stack.isEmpty() || sprite != null || pixelArt != null || safeFallback != null || pokemon != null) {
            byQuest.put(questId, new Entry(structureArt, itemArt,
                stack, sprite, pixelArt, safeFallback, pokemon, poseKey, shiny, individual));
        }
    }

    private static boolean hasResource(ResourceManager resources, Map<Identifier, Boolean> cache, Identifier id) {
        if (id == null) return false;
        return cache.computeIfAbsent(id, k -> resources.getResource(k).isPresent());
    }

    private static Identifier textureField(ResourceManager resources, Map<Identifier, Boolean> cache,
                                           JsonObject data, String field) {
        if (!data.has(field)) return null;
        Identifier id = Identifier.tryParse(data.get(field).getAsString());
        return hasResource(resources, cache, id) ? id : null;
    }

    /** Maps all 39 Codex structure quests & league gates to dedicated 64x64 pixel-art structure mini-scenes. */
    private static Identifier resolveStructureArt(ResourceManager resources, Map<Identifier, Boolean> cache,
                                                  String questId, Row row) {
        if (ClientAtlasState.CHARTER_GATE_ID.equals(questId)) return null; // Charter uses quill item art
        String target = "";
        String title = "";
        if (row != null) {
            title = (row.en_us() != null ? row.en_us().title() : (row.label() != null ? row.label().en_us() : ""))
                .toLowerCase(Locale.ROOT);
            for (Task t : row.tasks()) {
                if ("structure".equals(t.kind())) {
                    target = t.target().toLowerCase(Locale.ROOT);
                    break;
                }
            }
        }
        if ("cv52_2d3bf583b8b93eda".equals(questId)) return pickTex(resources, cache, "atlas135/structures/struct_moltres_tower");
        if (questId.startsWith("gate52_") && (title.contains("gym") || title.contains("elite")
            || title.contains("champion") || title.contains("league"))) {
            return pickTex(resources, cache, "atlas135/structures/struct_league_hall");
        }
        if (target.isEmpty()) {
            if ("cv52_3ed45e727496b99e".equals(questId)) return pickTex(resources, cache, "chronicles/structures/struct_sunne_altar");
            return null;
        }
        String path = null;
        if (target.contains("sol_henge")) path = "atlas135/structures/struct_sol_henge";
        else if (target.contains("luna_henge")) path = "atlas135/structures/struct_luna_henge";
        else if (target.contains("legendary/articuno")) path = "atlas135/structures/struct_articuno_tower";
        else if (target.contains("legendary/zapdos")) path = "atlas135/structures/struct_zapdos_tower";
        else if (target.contains("legendary/moltres")) path = "atlas135/structures/struct_moltres_tower";
        else if (target.contains("rocket_tower") || target.contains("rocket_radio")) path = "atlas135/structures/struct_rocket_tower";
        else if (target.contains("mythical/mew")) path = "atlas135/structures/struct_origin_temple";
        else if (target.contains("celebi_shrine") || target.contains("secret_garden")) path = "atlas135/structures/struct_celebi_shrine";
        else if (target.contains("whirl_island")) path = "atlas135/structures/struct_whirl_island";
        else if (target.contains("burned_tower")) path = "atlas135/structures/struct_burned_tower";
        else if (target.contains("bell_tower")) path = "chronicles/structures/struct_bell_tower";
        else if (target.contains("mythical/jirachi")) path = "atlas135/structures/struct_wish_cave";
        else if (target.contains("mythical/deoxys")) path = "chronicles/relics/relic_hoenn_meteor";
        else if (target.contains("regice") || target.contains("regirock") || target.contains("registeel") || target.contains("snowpoint_temple")) path = "atlas135/structures/struct_regi_vault";
        else if (target.contains("legendary/kyogre")) path = "atlas135/structures/struct_kyogre_trench";
        else if (target.contains("legendary/groudon") || target.contains("stark_mountain")) path = "atlas135/structures/struct_groudon_caldera";
        else if (target.contains("sky_pillar")) path = "chronicles/structures/struct_sky_pillar";
        else if (target.contains("spear_pillar")) path = "chronicles/structures/struct_spear_pillar";
        else if (target.contains("lake_")) path = "atlas135/structures/struct_sinnoh_lake";
        else if (target.contains("turnback_cave")) path = "atlas135/structures/struct_turnback_cave";
        else if (target.contains("flower_paradise")) path = "atlas135/structures/struct_flower_paradise";
        else if (target.contains("fullmoon_island")) path = "atlas135/structures/struct_fullmoon_isle";
        else if (target.contains("crescent_isle")) path = "atlas135/structures/struct_newmoon_isle";
        else if (target.contains("crown_cemetery")) path = "atlas135/structures/struct_crown_cemetery";
        else if (target.contains("crown_spire")) path = "atlas135/structures/struct_crown_spire";
        else if (target.contains("dyna_tree")) path = "atlas135/structures/struct_dyna_tree";
        else if (target.contains("eternatus_cocoon")) path = "atlas135/structures/struct_eternatus_cocoon";
        else if (target.contains("split_decision_temple")) path = "atlas135/structures/struct_split_temple";
        else if (target.contains("lush_gimmi_tower")) path = "atlas135/structures/struct_gimmi_lush";
        else if (target.contains("frozen_gimmi_tower")) path = "atlas135/structures/struct_gimmi_frozen";
        else if (target.contains("deserted_gimmi_tower")) path = "atlas135/structures/struct_gimmi_desert";
        return path == null ? null : pickTex(resources, cache, path);
    }

    /** Maps addon & relic item quests (plus the Charter Seal) to crisp bespoke 32x32 pixel-art icons. */
    private static Identifier resolveItemArt(ResourceManager resources, Map<Identifier, Boolean> cache,
                                             String questId, String itemRaw, Row row) {
        if (ClientAtlasState.CHARTER_GATE_ID.equals(questId)) return pickTex(resources, cache, "atlas135/items/item_codex_seal_quill");
        if ("cv52_4a8275a9d57fa697".equals(questId)) return pickTex(resources, cache, "chronicles/items/item_azure_flute");
        if ("cv52_69c28be0445f9d7f".equals(questId)) return pickTex(resources, cache, "atlas135/items/item_manaphy_egg");
        if ("cv52_4d71af808a9fe779".equals(questId)) return pickTex(resources, cache, "atlas135/items/item_oak_letter");
        if (row != null && "team_galactic".equals(row.chapter())) {
            for (Task task : row.tasks()) {
                if (!"advancement".equals(task.kind())) continue;
                String target = task.target();
                String name = target.substring(target.lastIndexOf('_') + 1);
                if (name.matches("[a-z]+")) {
                    Identifier art = pickTex(resources, cache, "atlas135/gates/" + name);
                    if (art != null) return art;
                }
            }
        }
        if (itemRaw == null || itemRaw.isEmpty()) return null;

        String name = stripNamespace(itemRaw).toLowerCase(Locale.ROOT);
        if (itemRaw.startsWith("cobbleversebadges:") && name.matches("[a-z_]+_badge")) {
            Identifier badge = pickTex(resources, cache, "atlas135/gates/" + name);
            if (badge != null) return badge;
        }
        // 17 Silvally Memory Discs
        if (name.endsWith("_memory")) {
            String type = name.substring(0, name.length() - "_memory".length());
            Identifier mem = pickTex(resources, cache, "atlas135/items/mem_" + type);
            if (mem != null) return mem;
        }
        // 17 Arceus Elemental Plates -> dedicated carved elemental stone tablets
        if (name.endsWith("_plate")) {
            String type = switch (name) {
                case "zap_plate" -> "electric";
                case "flame_plate" -> "fire";
                case "toxic_plate" -> "poison";
                case "insect_plate" -> "bug";
                case "dread_plate" -> "dark";
                case "fist_plate" -> "fighting";
                case "mind_plate" -> "psychic";
                case "splash_plate" -> "water";
                case "draco_plate" -> "dragon";
                case "meadow_plate" -> "grass";
                case "earth_plate" -> "ground";
                case "stone_plate" -> "rock";
                case "iron_plate" -> "steel";
                case "icicle_plate" -> "ice";
                case "sky_plate" -> "flying";
                case "spooky_plate" -> "ghost";
                case "pixie_plate" -> "fairy";
                default -> "";
            };
            if (!type.isEmpty()) return pickTex(resources, cache, "atlas135/items/plate_" + type);
        }

        String path = switch (name) {
            case "rusted_sword" -> "chronicles/items/item_rusted_sword";
            case "rusted_shield" -> "chronicles/items/item_rusted_shield";
            case "scroll_of_darkness" -> "atlas135/items/item_scroll_darkness";
            case "scroll_of_waters" -> "atlas135/items/item_scroll_waters";
            case "calyrex_crown" -> "atlas135/items/item_calyrex_crown";
            case "iceroot_carrot" -> "atlas135/items/item_iceroot_carrot";
            case "shaderoot_carrot" -> "atlas135/items/item_shaderoot_carrot";
            case "galar_particle" -> "atlas135/items/item_galar_particle";
            case "spark_relic" -> "atlas135/items/item_spark_relic";
            case "draco_relic" -> "atlas135/items/item_draco_relic";
            case "cornerstone_mask" -> "atlas135/items/item_mask_cornerstone";
            case "wellspring_mask" -> "atlas135/items/item_mask_wellspring";
            case "hearthflame_mask" -> "atlas135/items/item_mask_hearthflame";
            case "gs_ball" -> "atlas135/items/item_gs_ball";
            case "ancient_origin_ball" -> "atlas135/items/item_origin_ball";
            case "rocket_armor" -> "atlas135/items/item_rocket_armor";
            case "ancient_dna", "synthetic_matrix" -> "chronicles/items/item_dna_helix";
            case "cloning_catalyst" -> "chronicles/relics/relic_mewtwo_vial";
            case "origin_fossil" -> "atlas135/items/item_origin_fossil";
            case "titan_relic" -> "atlas135/items/item_titan_relic";
            case "silver_wing" -> "atlas135/items/item_silver_wing";
            case "rainbow_wing" -> "chronicles/items/item_rainbow_wing";
            case "blue_orb", "ocean_core", "sapphire_dew", "primordial_gem" -> "chronicles/items/item_blue_orb";
            case "red_orb", "earth_core", "ruby_dew", "desolate_gem" -> "chronicles/items/item_red_orb";
            case "magma_stone", "magmatic_cluster", "heat_fragment", "heat_splinter" -> "atlas135/items/item_magma_stone";
            case "emerald_emblem", "sky_core", "aether_gem" -> "chronicles/items/item_jade_orb";
            case "meteorite_crystal", "deoxys_meteorite" -> "chronicles/items/item_meteorite";
            case "griseous_core", "corrupted_shard", "shadow_heart", "shadow_soul_stone", "nightmare_weaver" -> "chronicles/items/item_griseous_orb";
            case "adamant_crystal", "adamant_orb" -> "atlas135/items/item_adamant_crystal";
            case "lustrous_globe", "lustrous_orb" -> "atlas135/items/item_lustrous_globe";
            case "prof_oak_letter" -> "atlas135/items/item_oak_letter";
            case "dream_catcher", "moonlight_amulet" -> "atlas135/items/item_dream_catcher";
            case "star_core" -> "atlas135/items/item_star_core";
            case "reveal_glass" -> "atlas135/items/item_reveal_glass";
            case "melodic_tape_vol_1" -> "atlas135/items/item_melodic_tape";
            case "burn_drive" -> "atlas135/items/item_burn_drive";
            case "chill_drive" -> "atlas135/items/item_chill_drive";
            case "douse_drive" -> "atlas135/items/item_douse_drive";
            case "shock_drive" -> "atlas135/items/item_shock_drive";
            case "cryo_relic" -> "atlas135/items/item_cryo_relic";
            case "pebble_relic" -> "atlas135/items/item_pebble_relic";
            case "metal_relic" -> "atlas135/items/item_metal_relic";
            case "zygarde_cell" -> "chronicles/items/item_zygarde_cell";
            case "zygarde_core" -> "atlas135/items/item_zygarde_core";
            case "zygarde_cube" -> "atlas135/items/item_zygarde_cube";
            case "reassembly_unit" -> "atlas135/items/item_reassembly_unit";
            case "prison_bottle" -> "atlas135/items/item_prison_bottle";
            case "move_upgrade_smithing_template" -> "atlas135/items/item_smithing_tm";
            default -> null;
        };
        return path == null ? null : pickTex(resources, cache, path);
    }

    private static Identifier pickTex(ResourceManager resources, Map<Identifier, Boolean> cache, String relGuiPath) {
        Identifier id = Identifier.of(CobbleverseChallenges.MOD_ID, "textures/gui/" + relGuiPath + ".png");
        return hasResource(resources, cache, id) ? id : null;
    }

    private static String stripNamespace(String id) {
        if (id == null) return "";
        int colon = id.indexOf(':');
        return colon >= 0 ? id.substring(colon + 1) : id;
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

    static String regionSlug(String regionIdOrSlug) {
        if (regionIdOrSlug == null || regionIdOrSlug.isBlank()) return "kanto";
        String mapped = REGION_SLUGS.get(regionIdOrSlug);
        if (mapped != null) return mapped;
        String low = regionIdOrSlug.toLowerCase(Locale.ROOT);
        if (REGION_SLUGS.containsValue(low)) return low;
        return "kanto";
    }

    Identifier regionalMap(String regionIdOrSlug) {
        return regionMaps.get(regionSlug(regionIdOrSlug));
    }

    Identifier sealQuill() {
        return hasSealQuill ? SEAL_QUILL : null;
    }

    Identifier leagueHall() {
        return hasLeagueHall ? LEAGUE_HALL : null;
    }

    boolean has(String questId) {
        return byQuest.containsKey(questId);
    }

    boolean hasIndividualArt(String questId) {
        Entry e = byQuest.get(questId);
        return e != null && e.hasIndividualArt;
    }

    boolean hasIndividualSpeciesSprite(String questId) {
        Entry e = byQuest.get(questId);
        return e != null && e.sprite != null && e.sprite.getPath().contains("/species/");
    }

    boolean hasLive3DModel(String questId) {
        Entry e = byQuest.get(questId);
        return e != null && e.pokemon != null;
    }

    /** Draws a 16x16 icon for list rows and history cards. */
    boolean draw(DrawContext ctx, String quest, int x, int y) {
        return drawSized(ctx, quest, x, y, 16);
    }

    /**
     * Draws a crisp nearest-neighbor medallion icon at any size (14..64px).
     * Prioritizes individual Pokémon sprites,
     * bespoke structure mini-scenes, and dedicated item art.
     */
    boolean drawSized(DrawContext ctx, String quest, int x, int y, int size) {
        return drawSized(ctx, quest, x, y, size, true);
    }

    boolean drawSized(DrawContext ctx, String quest, int x, int y, int size, boolean drawShinyCorner) {
        Entry e = byQuest.get(quest);
        if (e == null || size <= 0) return false;
        if (size >= 18 && e.sprite == null && e.pokemon != null) {
            if (drawLive3DModel(ctx, e, x, y, size, 1, Math.max(8, size - 2), 0.0F, CodexGuide.portrait(300L, true), false)) {
                if (drawShinyCorner && e.shiny) drawShinyEmblem(ctx, x + size - 6, y + 1);
                return true;
            }
        }
        return draw2DSized(ctx, quest, x, y, size, drawShinyCorner);
    }

    /** Draws only the crisp device-pixel-aligned 2D asset (sprite/structure/item/fallback) without invoking 3D rendering. */
    boolean draw2DSized(DrawContext ctx, String quest, int x, int y, int size, boolean drawShinyCorner) {
        Entry e = byQuest.get(quest);
        if (e == null || size <= 0) return false;
        Identifier tex = pickBest2DTexture(e);
        if (tex != null) {
            drawPixelAligned(ctx, tex, x, y, size, size, 0.0F);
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
        } else {
            return false;
        }
        if (drawShinyCorner && e.shiny) drawShinyEmblem(ctx, x + size - 6, y + 1);
        return true;
    }

    static int nativeTexSide(Identifier tex) {
        if (tex == null) return 16;
        String p = tex.getPath();
        if (p.contains("/landscapes/")) return 256;
        if (p.contains("/illustrations/")) return 128;
        if (p.contains("/portraits/")) return 96;
        if (p.contains("/species/") || p.contains("/structures/") || p.contains("/atlas/icons/")
            || p.endsWith("/trophy_atlas_master.png")) return 64;
        if (p.contains("/relics/")) return 48;
        if (p.contains("/items/") || p.contains("/gates/") || p.contains("/badges/")
            || p.contains("/awards/") || p.contains("/echoes/") || p.contains("/distinctions/")
            || p.contains("/trophies/") || p.contains("/ranks/") || p.contains("/specialties/")) return 32;
        return 16;
    }

    static void drawPixelAligned(DrawContext ctx, Identifier tex, int x, int y, int boxSize, int inner, float offsetY) {
        int texSide = nativeTexSide(tex);
        MinecraftClient mc = MinecraftClient.getInstance();
        double scale = (mc != null && mc.getWindow() != null) ? mc.getWindow().getScaleFactor() : 1.0;
        if (scale <= 0.0) scale = 1.0;
        int pixels = AtlasPixelGrid.side(inner, scale, texSide);
        double left = AtlasPixelGrid.origin(x, boxSize, scale, pixels, 0.0F);
        double top = AtlasPixelGrid.origin(y, boxSize, scale, pixels, offsetY);
        var matrices = ctx.getMatrices();
        matrices.push();
        try {
            matrices.translate(left, top, 0.0);
            float unit = (float) (1.0 / scale);
            matrices.scale(unit, unit, 1.0F);
            ctx.drawTexture(tex, 0, 0, pixels, pixels, 0f, 0f, texSide, texSide, texSide, texSide);
        } finally {
            matrices.pop();
        }
    }

    private static Identifier pickBest2DTexture(Entry e) {
        if (e.sprite != null) return e.sprite;
        if (e.structureArt != null) return e.structureArt;
        if (e.itemArt != null) return e.itemArt;
        if (!e.stack.isEmpty()) return null;
        if (e.pixelArt != null) return e.pixelArt;
        return e.fallback;
    }

    boolean drawPortrait(DrawContext ctx, String quest, int x, int y, int size, float delta) {
        return drawPortrait(ctx, quest, x, y, size, delta, 300L, true);
    }

    /**
     * Draws a large Pokédex specimen showcase inside the Inspector or Detail view.
     * Uses the same sprite as the map and animates its entrance via CodexGuide.portrait().
     */
    boolean drawPortrait(DrawContext ctx, String quest, int x, int y, int size, float delta,
                         long elapsedMs, boolean reducedMotion) {
        return drawShowcase(ctx, quest, x, y, size, delta, elapsedMs, reducedMotion, true);
    }

    /** Draws the specimen showcase with optional dark framed plate (frameless mode matches the Living Atlas Inspector). */
    boolean drawShowcase(DrawContext ctx, String quest, int x, int y, int size, float delta,
                         long elapsedMs, boolean reducedMotion, boolean drawFrame) {
        Entry e = byQuest.get(quest);
        if (e == null || size < 16) return false;
        CodexGuide.Pose pose = CodexGuide.portrait(elapsedMs, reducedMotion);

        if (drawFrame) {
            int edge = e.shiny ? MILESTONE_GOLD : CARD_EDGE;
            ctx.fill(x + 1, y, x + size - 1, y + size, edge);
            ctx.fill(x, y + 1, x + 1, y + size - 1, edge);
            ctx.fill(x + size - 1, y + 1, x + size, y + size - 1, edge);
            ctx.fill(x + 1, y + 1, x + size - 1, y + size - 1, HEADER);
            if (e.shiny) {
                ctx.fill(x + 2, y + 2, x + size - 2, y + 3, MILESTONE_GOLD_BACKGROUND);
            }
        }

        int pad = drawFrame ? 3 : 2;
        int inner = size - pad * 2;
        boolean drawn = (e.sprite == null) && drawLive3DModel(ctx, e, x, y, size, pad, inner, delta, pose, true);

        // Use the same crisp pixel-aligned artwork as the selected map node.
        if (!drawn) {
            Identifier tex = pickBest2DTexture(e);
            if (tex != null) {
                drawPixelAligned(ctx, tex, x, y, size, inner, pose.offsetY());
                drawn = true;
            } else if (!e.stack.isEmpty()) {
                var matrices = ctx.getMatrices();
                matrices.push();
                try {
                    matrices.translate(x + size / 2.0, y + size / 2.0 + pose.offsetY(), 0.0);
                    float scale = inner / 16.0F;
                    matrices.scale(scale, scale, 1.0F);
                    ctx.drawItemWithoutEntity(e.stack, -8, -8);
                    drawn = true;
                } finally {
                    matrices.pop();
                }
            }
        }
        if (drawn && e.shiny) {
            drawShinyEmblem(ctx, x + size - 9, y + 3);
        }
        return drawn;
    }

    /**
     * Renders ONLY the live 3D Cobblemon model transparently over an existing 128x128 scene backdrop.
     * Never overrides an indexed 2D species sprite; returns false when a bundled sprite exists or
     * when the species is unimplemented / has no registered poser.
     */
    boolean drawLive3DOverlay(DrawContext ctx, String quest, int x, int y, int size, float delta,
                              long elapsedMs, boolean reducedMotion) {
        Entry e = byQuest.get(quest);
        if (e == null || e.sprite != null || e.pokemon == null || size < 16) return false;
        CodexGuide.Pose pose = CodexGuide.portrait(elapsedMs, reducedMotion);
        boolean drawn = drawLive3DModel(ctx, e, x, y, size, 2, size - 4, delta, pose, true);
        if (drawn && e.shiny) {
            drawShinyEmblem(ctx, x + size - 9, y + 3);
        }
        return drawn;
    }

    /**
     * Pure framing math derived directly from Cobblemon 1.8.4's Summary ModelWidget (66x66: offsetY=-10,
     * baseScale=2.0*20=40, z=0, yaw=325°, SUMMARY transform) and PartySlotWidget (25x25: offsetY=-3,
     * scale=2.5*4.5=11.25, z=0, yaw=35°, PROFILE transform).
     * Negative Y offset is essential because drawProfilePokemon translates downward by +1.5 * profileScale * scale.
     */
    static ModelTransform computeModelTransform(int x, int y, int size, int pad, float poseScale, float poseOffsetY, boolean showcase) {
        int inner = Math.max(8, size - pad * 2);
        boolean useSummary = showcase && size >= 44;
        double tx = x + size * 0.5;
        double ty = useSummary
            ? y - (inner * 0.14) + poseOffsetY
            : y - (inner * 0.12) + poseOffsetY;
        float scale = useSummary
            ? Math.max(12.0F, inner * 0.56F * poseScale)
            : Math.max(5.0F, inner * 0.45F * poseScale);
        float yawBase = useSummary ? 325.0F : 35.0F;
        return new ModelTransform(tx, ty, 0.0, scale, useSummary, yawBase);
    }

    private FloatingState stateFor(Entry e) {
        String key = e.poseKey == null || e.poseKey.isEmpty()
            ? e.pokemon.getSpecies().getResourceIdentifier().toString() : e.poseKey;
        return poseStates.computeIfAbsent(key, k -> new FloatingState());
    }

    private boolean drawLive3DModel(DrawContext ctx, Entry e, int x, int y, int size, int pad, int inner,
                                    float delta, CodexGuide.Pose pose, boolean showcase) {
        if (e.pokemon == null) return false;
        var matrices = ctx.getMatrices();
        try {
            Identifier spId = e.pokemon.getSpecies().getResourceIdentifier();
            FloatingState state = stateFor(e);
            state.setCurrentAspects(e.pokemon.getAspects());
            if (VaryingModelRepository.INSTANCE.getPoser(spId, state) == null) return false;
            ctx.enableScissor(x + 1, y + 1, x + size - 1, y + size - 1);
            try {
                matrices.push();
                try {
                    ModelTransform tf = computeModelTransform(x, y, size, pad, pose.scale(), pose.offsetY(), showcase);
                    matrices.translate(tf.tx(), tf.ty(), tf.tz());
                    Quaternionf rotation = new Quaternionf().rotationXYZ(
                        (float) Math.toRadians(13.0),
                        (float) Math.toRadians(tf.yawBaseDeg() + pose.yawDegrees()),
                        0.0F
                    );
                    ProfileTransformType transformType = tf.useSummaryTransform()
                        ? ProfileTransformType.SUMMARY : ProfileTransformType.PROFILE;
                    PokemonGuiUtilsKt.drawProfilePokemon(
                        e.pokemon, matrices, rotation, PoseType.PROFILE, state,
                        delta, tf.scale(), transformType, true,
                        1.0F, 1.0F, 1.0F, 1.0F, 0.0F, 0.0F, 13);
                    return true;
                } finally {
                    matrices.pop();
                }
            } finally {
                ctx.disableScissor();
            }
        } catch (RuntimeException | LinkageError failed) {
            return false;
        }
    }

    boolean drawSpeciesSprite(DrawContext ctx, String speciesId, boolean shiny, int x, int y, int size) {
        if (speciesId == null || speciesId.isBlank() || resources == null) return false;
        String slug = stripNamespace(speciesId).toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9_]", "");
        if (slug.isEmpty()) return false;
        String key = shiny ? slug + "_shiny" : slug;
        Identifier resolved;
        if (speciesSpriteCache.containsKey(key)) {
            resolved = speciesSpriteCache.get(key);
        } else {
            resolved = null;
            if (shiny) {
                Identifier shinyId = Identifier.of(CobbleverseChallenges.MOD_ID, "textures/gui/atlas135/species/" + slug + "_shiny.png");
                if (resources.getResource(shinyId).isPresent()) resolved = shinyId;
            }
            if (resolved == null) {
                Identifier normalId = Identifier.of(CobbleverseChallenges.MOD_ID, "textures/gui/atlas135/species/" + slug + ".png");
                if (resources.getResource(normalId).isPresent()) resolved = normalId;
            }
            speciesSpriteCache.put(key, resolved);
        }
        if (resolved == null) return false;
        drawPixelAligned(ctx, resolved, x, y, size, size, 0.0F);
        return true;
    }

    /**
     * Draws a species portrait: bundled 2D sprite first, falling back to Cobblemon's live 3D model
     * (cached per species, zero per-frame lookups) for any naturally spawning non-codex species.
     */
    boolean drawSpeciesPortrait(DrawContext ctx, String speciesId, boolean shiny, int x, int y, int size, float delta) {
        return drawSpeciesPortrait(ctx, speciesId, "", shiny, x, y, size, delta);
    }

    /**
     * Draws a species portrait with optional regional/alternate form: bundled 2D sprite first (when default form),
     * falling back to Cobblemon's live 3D model (cached per species+form+shiny) so postcards and POTD render
     * even after a Pokémon leaves the player's party.
     */
    boolean drawSpeciesPortrait(DrawContext ctx, String speciesId, String form, boolean shiny, int x, int y, int size, float delta) {
        if (speciesId == null || speciesId.isBlank() || size < 16) return false;
        String cleanForm = form == null ? "" : form.trim().toLowerCase(Locale.ROOT);
        if (cleanForm.isEmpty() && drawSpeciesSprite(ctx, speciesId, shiny, x, y, size)) return true;
        String key = speciesId.toLowerCase(Locale.ROOT) + "|" + cleanForm + (shiny ? "|shiny" : "");
        RenderablePokemon model;
        if (speciesModelCache.containsKey(key)) {
            model = speciesModelCache.get(key);
        } else {
            model = resolvePokemon(speciesId, cleanForm, shiny);
            if (model == null && !cleanForm.isEmpty()) {
                model = resolvePokemon(speciesId, "", shiny);
            }
            speciesModelCache.put(key, model);
        }
        if (model == null) {
            return drawSpeciesSprite(ctx, speciesId, shiny, x, y, size);
        }
        try {
            Identifier spId = model.getSpecies().getResourceIdentifier();
            FloatingState state = poseStates.computeIfAbsent("potd:" + key, k -> new FloatingState());
            state.setCurrentAspects(model.getAspects());
            if (VaryingModelRepository.INSTANCE.getPoser(spId, state) == null) return false;
            var matrices = ctx.getMatrices();
            ctx.enableScissor(x + 1, y + 1, x + size - 1, y + size - 1);
            try {
                matrices.push();
                try {
                    ModelTransform tf = computeModelTransform(x, y, size, 2, 1.0F, 0.0F, size >= 44);
                    matrices.translate(tf.tx(), tf.ty(), tf.tz());
                    Quaternionf rotation = new Quaternionf().rotationXYZ(
                        (float) Math.toRadians(13.0),
                        (float) Math.toRadians(tf.yawBaseDeg()),
                        0.0F
                    );
                    ProfileTransformType transformType = tf.useSummaryTransform()
                        ? ProfileTransformType.SUMMARY : ProfileTransformType.PROFILE;
                    PokemonGuiUtilsKt.drawProfilePokemon(
                        model, matrices, rotation, PoseType.PROFILE, state,
                        delta, tf.scale(), transformType, true,
                        1.0F, 1.0F, 1.0F, 1.0F, 0.0F, 0.0F, 13);
                    return true;
                } finally {
                    matrices.pop();
                }
            } finally {
                ctx.disableScissor();
            }
        } catch (RuntimeException | LinkageError failed) {
            return false;
        }
    }

    static void drawShinyEmblem(DrawContext ctx, int x, int y) {
        ctx.fill(x + 1, y, x + 4, y + 5, OUTLINE);
        ctx.fill(x, y + 1, x + 5, y + 4, OUTLINE);
        ctx.fill(x + 2, y, x + 3, y + 5, MILESTONE_GOLD_BACKGROUND);
        ctx.fill(x, y + 2, x + 5, y + 3, MILESTONE_GOLD_BACKGROUND);
    }
}
