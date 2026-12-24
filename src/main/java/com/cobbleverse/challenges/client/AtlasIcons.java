package com.cobbleverse.challenges.client;

import static com.cobbleverse.challenges.client.QuestTheme.*;

import com.cobblemon.mod.common.api.pokemon.PokemonSpecies;
import com.cobblemon.mod.common.client.gui.PokemonGuiUtilsKt;
import com.cobblemon.mod.common.client.gui.ProfileTransformType;
import com.cobblemon.mod.common.client.render.models.blockbench.FloatingState;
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
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.item.ItemStack;
import net.minecraft.registry.Registries;
import net.minecraft.resource.ResourceManager;
import net.minecraft.util.Identifier;
import org.joml.Quaternionf;

/**
 * Client-only icon, specimen portrait, and regional map texture resolver for Daily Quest 1.3.5.
 * Resolved once on screen init or resource reload; zero JSON parsing or disk reads per frame.
 *
 * Resolution priority for species quests:
 *   1. Runtime user-installed cobblemon_quests resourcepack sprites (117/117 species + shinies, never bundled in JAR)
 *   2. Original bundled atlas135/species/*.png portraits (16 Gen 7-8 legendaries)
 *   3. Live 3D Cobblemon RenderablePokemon in the Inspector showcase when species is implemented
 *   4. Dedicated regional portrait / distinct emblem (never generic repeated purple orbs)
 *
 * Structure and item quests resolve to dedicated 64x64 structure mini-scenes, live registered ItemStacks,
 * or bespoke 32x32 atlas135/items & chronicles/items pixel art.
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

    private static final Map<String, String> SPECIES_RP_STEMS = Map.ofEntries(
        Map.entry("arceus", "arceus-normal"),
        Map.entry("brutebonnet", "brute-bonnet"),
        Map.entry("chienpao", "chien-pao"),
        Map.entry("chiyu", "chi-yu"),
        Map.entry("deoxys", "deoxys-normal"),
        Map.entry("enamorus", "enamorus-incarnate"),
        Map.entry("fluttermane", "flutter-mane"),
        Map.entry("giratina", "giratina-altered"),
        Map.entry("gougingfire", "gouging-fire"),
        Map.entry("greattusk", "great-tusk"),
        Map.entry("hooh", "ho-oh"),
        Map.entry("hoopa", "hoopa-confined"),
        Map.entry("ironboulder", "iron-boulder"),
        Map.entry("ironbundle", "iron-bundle"),
        Map.entry("ironcrown", "iron-crown"),
        Map.entry("ironhands", "iron-hands"),
        Map.entry("ironjugulis", "iron-jugulis"),
        Map.entry("ironleaves", "iron-leaves"),
        Map.entry("ironmoth", "iron-moth"),
        Map.entry("ironthorns", "iron-thorns"),
        Map.entry("irontreads", "iron-treads"),
        Map.entry("ironvaliant", "iron-valiant"),
        Map.entry("keldeo", "keldeo-ordinary"),
        Map.entry("landorus", "landorus-incarnate"),
        Map.entry("meloetta", "meloetta-aria"),
        Map.entry("ogerpon", "ogerpon-teal"),
        Map.entry("ragingbolt", "raging-bolt"),
        Map.entry("roaringmoon", "roaring-moon"),
        Map.entry("sandyshocks", "sandy-shocks"),
        Map.entry("screamtail", "scream-tail"),
        Map.entry("shaymin", "shaymin-land"),
        Map.entry("slitherwing", "slither-wing"),
        Map.entry("tapubulu", "tapu-bulu"),
        Map.entry("tapufini", "tapu-fini"),
        Map.entry("tapukoko", "tapu-koko"),
        Map.entry("tapulele", "tapu-lele"),
        Map.entry("terapagos", "terapagos-normal"),
        Map.entry("thundurus", "thundurus-incarnate"),
        Map.entry("tinglu", "ting-lu"),
        Map.entry("tornadus", "tornadus-incarnate"),
        Map.entry("typenull", "type-null"),
        Map.entry("urshifu", "urshifu-single-strike"),
        Map.entry("walkingwake", "walking-wake"),
        Map.entry("wochien", "wo-chien"),
        Map.entry("xerneas", "xerneas-active"),
        Map.entry("zacian", "zacian-hero"),
        Map.entry("zamazenta", "zamazenta-hero")
    );

    private final Map<String, Entry> byQuest = new HashMap<>();
    private final Map<String, Identifier> regionMaps = new HashMap<>();
    private final FloatingState poseState = new FloatingState();
    private final boolean hasSealQuill;
    private final boolean hasLeagueHall;
    private boolean liveRenderDisabled;

    private record Entry(
        Identifier speciesSprite,
        Identifier bundledSpecies,
        Identifier structureArt,
        Identifier itemArt,
        ItemStack stack,
        Identifier sprite,
        Identifier pixelArt,
        Identifier fallback,
        RenderablePokemon pokemon,
        boolean shiny,
        boolean hasIndividualArt
    ) {}

    AtlasIcons(ResourceManager resources) {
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

        // 1. Parse icons.json entries
        var file = resources.getResource(INDEX);
        if (file.isPresent()) {
            try (var reader = file.get().getReader()) {
                var root = JsonParser.parseReader(reader).getAsJsonObject();
                for (var entry : root.entrySet()) {
                    if (!entry.getValue().isJsonObject()) continue;
                    String questId = entry.getKey();
                    JsonObject v = entry.getValue().getAsJsonObject();
                    Row row = catalog == null ? null : catalog.row(questId);
                    buildEntry(resources, existsCache, speciesCache, questId, row, v);
                }
            } catch (IOException | RuntimeException badPack) {
                byQuest.clear();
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
        if (!speciesId.isEmpty() && !"cobblemon:armored_mewtwo".equals(speciesId)) {
            String cacheKey = speciesId + "|" + form + "|" + shiny;
            if (!speciesCache.containsKey(cacheKey)) {
                speciesCache.put(cacheKey, resolvePokemon(speciesId, form, shiny));
            }
            pokemon = speciesCache.get(cacheKey);
        }

        String titleHint = row == null ? "" : (row.en_us() != null ? row.en_us().title() : (row.label() != null ? row.label().en_us() : ""));
        Identifier speciesSprite = speciesId.isEmpty() ? null
            : resolveRuntimeSpeciesSprite(resources, existsCache, speciesId, form, shiny, titleHint);
        Identifier bundledSpecies = speciesId.isEmpty() ? null
            : resolveBundledSpeciesPortrait(resources, existsCache, speciesId);
        Identifier structureArt = resolveStructureArt(resources, existsCache, questId, row);
        Identifier itemArt = resolveItemArt(resources, existsCache, questId, itemRaw, row);
        Identifier pixelArt = resolveFallbackPixelArt(resources, existsCache, speciesId, questId, row);

        boolean individual = speciesSprite != null || bundledSpecies != null || pokemon != null
            || structureArt != null || itemArt != null || !stack.isEmpty() || sprite != null;
        Identifier safeFallback = (fallbackIsGenericOrb && (individual || pixelArt != null)) ? null : fallback;

        if (speciesSprite != null || bundledSpecies != null || structureArt != null || itemArt != null
            || !stack.isEmpty() || sprite != null || pixelArt != null || safeFallback != null || pokemon != null) {
            byQuest.put(questId, new Entry(speciesSprite, bundledSpecies, structureArt, itemArt,
                stack, sprite, pixelArt, safeFallback, pokemon, shiny, individual));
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

    /**
     * Resolves an individual Pokémon sprite from the user's locally-enabled Cobbleverse Questbook
     * resourcepack (cobblemon_quests:textures/item/<stem>.png) without bundling third-party art.
     */
    private static Identifier resolveRuntimeSpeciesSprite(ResourceManager resources, Map<Identifier, Boolean> cache,
                                                          String speciesId, String form, boolean shiny, String titleHint) {
        String raw = stripNamespace(speciesId).toLowerCase(Locale.ROOT);
        String compact = raw.replace("_", "").replace("-", "").replace(" ", "");
        String lowForm = form == null ? "" : form.toLowerCase(Locale.ROOT);
        String lowTitle = titleHint == null ? "" : titleHint.toLowerCase(Locale.ROOT);

        List<String> baseCandidates = new ArrayList<>(4);
        if ("armoredmewtwo".equals(compact)) {
            baseCandidates.add("armored-mewtwo");
        } else if ("urshifu".equals(compact) && (lowForm.contains("rapid") || lowTitle.contains("rapid") || lowTitle.contains("fluido"))) {
            baseCandidates.add("urshifu-rapid-strike");
            baseCandidates.add("urshifu-single-strike");
        } else if (!lowForm.isEmpty()) {
            baseCandidates.add(raw + "-" + lowForm.replace("_", "-"));
            if ("galarian".equals(lowForm) || lowForm.contains("galar")) {
                baseCandidates.add(raw + "-galarian");
            }
        }
        String mapped = SPECIES_RP_STEMS.get(compact);
        if (mapped != null) baseCandidates.add(mapped);
        baseCandidates.add(raw.replace("_", "-"));
        baseCandidates.add(compact);
        if ("ogerpon".equals(compact)) baseCandidates.add("ogerpon-cornerstone");

        if (shiny) {
            for (String stem : baseCandidates) {
                Identifier a = Identifier.of("cobblemon_quests", "textures/item/" + stem + "-shiny.png");
                if (hasResource(resources, cache, a)) return a;
                Identifier b = Identifier.of("cobblemon_quests", "textures/item/shiny-" + stem + ".png");
                if (hasResource(resources, cache, b)) return b;
            }
        }
        for (String stem : baseCandidates) {
            Identifier id = Identifier.of("cobblemon_quests", "textures/item/" + stem + ".png");
            if (hasResource(resources, cache, id)) return id;
        }
        return null;
    }

    /** Resolves our 16 bundled original 64x64 pixel-art portraits in atlas135/species/. */
    private static Identifier resolveBundledSpeciesPortrait(ResourceManager resources, Map<Identifier, Boolean> cache,
                                                            String speciesId) {
        String compact = stripNamespace(speciesId).toLowerCase(Locale.ROOT).replace("_", "").replace("-", "");
        if (compact.isEmpty()) return null;
        Identifier id = Identifier.of(CobbleverseChallenges.MOD_ID, "textures/gui/atlas135/species/" + compact + ".png");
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
        if (target.isEmpty()) {
            if (questId.startsWith("gate52_") && (title.contains("gym") || title.contains("elite") || title.contains("champion") || title.contains("league"))) {
                return pickTex(resources, cache, "atlas135/structures/struct_league_hall");
            }
            if ("cv52_3ed45e727496b99e".equals(questId)) return pickTex(resources, cache, "chronicles/structures/struct_alola_altar");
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
        else if (target.contains("bell_tower")) path = "chronicles/structures/struct_johto_tower";
        else if (target.contains("mythical/jirachi")) path = "chronicles/structures/struct_kanto_sanctuary";
        else if (target.contains("mythical/deoxys")) path = "chronicles/relics/relic_hoenn_meteor";
        else if (target.contains("regice") || target.contains("regirock") || target.contains("registeel") || target.contains("snowpoint_temple")) path = "atlas135/structures/struct_regi_vault";
        else if (target.contains("legendary/kyogre")) path = "atlas135/structures/struct_kyogre_trench";
        else if (target.contains("legendary/groudon") || target.contains("stark_mountain")) path = "atlas135/structures/struct_groudon_caldera";
        else if (target.contains("sky_pillar")) path = "chronicles/structures/struct_hoenn_pillar";
        else if (target.contains("lake_") || target.contains("spear_pillar")) path = "chronicles/structures/struct_sinnoh_ruins";
        else if (target.contains("turnback_cave")) path = "chronicles/structures/struct_paradox_gate";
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
        if ("cv52_69c28be0445f9d7f".equals(questId)) return pickTex(resources, cache, "chronicles/items/item_blue_orb");
        if (itemRaw == null || itemRaw.isEmpty()) return null;

        String name = stripNamespace(itemRaw).toLowerCase(Locale.ROOT);
        // 17 Silvally Memory Discs
        if (name.endsWith("_memory")) {
            String type = name.substring(0, name.length() - "_memory".length());
            Identifier mem = pickTex(resources, cache, "atlas135/items/mem_" + type);
            if (mem != null) return mem;
        }
        // 17 Arceus Elemental Plates -> distinct elemental type medallions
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
            if (!type.isEmpty()) return pickTex(resources, cache, "atlas135/items/mem_" + type);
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
            case "origin_fossil", "titan_relic" -> "chronicles/items/item_amber_fossil";
            case "silver_wing" -> "chronicles/items/item_tidal_bell";
            case "rainbow_wing" -> "chronicles/items/item_rainbow_wing";
            case "blue_orb", "ocean_core", "sapphire_dew", "primordial_gem" -> "chronicles/items/item_blue_orb";
            case "red_orb", "earth_core", "ruby_dew", "desolate_gem", "magma_stone", "magmatic_cluster" -> "chronicles/items/item_red_orb";
            case "emerald_emblem", "sky_core", "aether_gem" -> "chronicles/items/item_jade_orb";
            case "meteorite_crystal", "deoxys_meteorite" -> "chronicles/relics/relic_hoenn_meteor";
            case "griseous_core", "corrupted_shard", "shadow_heart", "shadow_soul_stone", "nightmare_weaver" -> "chronicles/items/item_griseous_orb";
            case "adamant_crystal", "lustrous_globe" -> "chronicles/items/item_azure_flute";
            case "prof_oak_letter" -> "atlas135/items/item_codex_seal_quill";
            case "dream_catcher", "moonlight_amulet" -> "chronicles/items/item_moon_flute";
            case "star_core" -> "chronicles/items/item_sun_flute";
            case "reveal_glass" -> "chronicles/relics/relic_unova_stone";
            case "melodic_tape_vol_1" -> "chronicles/relics/relic_sinnoh_flute";
            case "burn_drive" -> "atlas135/items/mem_fire";
            case "chill_drive" -> "atlas135/items/mem_ice";
            case "douse_drive" -> "atlas135/items/mem_water";
            case "shock_drive" -> "atlas135/items/mem_electric";
            case "cryo_relic" -> "atlas135/items/mem_ice";
            case "pebble_relic" -> "atlas135/items/mem_rock";
            case "metal_relic" -> "atlas135/items/mem_steel";
            case "zygarde_cell", "zygarde_core", "zygarde_cube", "reassembly_unit" -> "chronicles/items/item_zygarde_cell";
            case "prison_bottle" -> "chronicles/relics/relic_kalos_prism";
            case "move_upgrade_smithing_template" -> "chronicles/items/item_paradox_disk";
            default -> null;
        };
        return path == null ? null : pickTex(resources, cache, path);
    }

    /** Fallback distinct regional portrait/emblem ONLY if neither runtime RP nor bundled species sprite exists. */
    private static Identifier resolveFallbackPixelArt(ResourceManager resources, Map<Identifier, Boolean> cache,
                                                      String speciesId, String questId, Row row) {
        String s = speciesId == null ? "" : speciesId.toLowerCase(Locale.ROOT);
        String rel = null;
        if (s.contains("articuno")) rel = "chronicles/portraits/portrait_kanto_articuno";
        else if (s.contains("hooh") || s.contains("ho_oh") || s.contains("lugia") || s.contains("celebi")) rel = "chronicles/portraits/portrait_johto_hooh";
        else if (s.contains("rayquaza") || s.contains("kyogre") || s.contains("groudon") || s.contains("deoxys") || s.contains("jirachi")) rel = "chronicles/portraits/portrait_hoenn_rayquaza";
        else if (s.contains("arceus") || s.contains("dialga") || s.contains("palkia") || s.contains("giratina")) rel = "chronicles/portraits/portrait_sinnoh_arceus";
        else if (s.contains("kyurem") || s.contains("reshiram") || s.contains("zekrom")) rel = "chronicles/portraits/portrait_unova_kyurem";
        else if (s.contains("zygarde") || s.contains("xerneas") || s.contains("yveltal")) rel = "chronicles/portraits/portrait_kalos_zygarde";
        else if (s.contains("necrozma") || s.contains("solgaleo") || s.contains("lunala")) rel = "chronicles/portraits/portrait_alola_necrozma";
        else if (s.contains("zacian") || s.contains("zamazenta") || s.contains("calyrex") || s.contains("eternatus")) rel = "chronicles/portraits/portrait_galar_calyrex";
        else if (s.contains("terapagos") || s.contains("koraidon") || s.contains("miraidon") || s.contains("ogerpon")) rel = "chronicles/portraits/portrait_paldea_terapagos";
        else if (s.contains("iron") || s.contains("roaring") || s.contains("walking") || s.contains("raging") || s.contains("gouging") || s.contains("flutter") || s.contains("great") || s.contains("scream") || s.contains("brute") || s.contains("slither") || s.contains("sandy")) rel = "chronicles/portraits/portrait_paradox_twin";
        else if (s.contains("zapdos")) rel = "chronicles/items/item_thunder_feather";
        else if (s.contains("moltres")) rel = "chronicles/items/item_ember_feather";
        else if (s.contains("mewtwo")) rel = "chronicles/relics/relic_mewtwo_vial";
        else if (s.contains("mew")) rel = "chronicles/items/item_dna_helix";
        else if (s.contains("raikou") || s.contains("regieleki")) rel = "chronicles/items/item_thunder_feather";
        else if (s.contains("entei") || s.contains("heatran") || s.contains("victini") || s.contains("volcanion") || s.contains("chi_yu") || s.contains("chiyu")) rel = "chronicles/items/item_ember_feather";
        else if (s.contains("suicune") || s.contains("manaphy") || s.contains("phione")) rel = "chronicles/items/item_blue_orb";
        else if (s.contains("latias") || s.contains("latios")) rel = "chronicles/items/item_jade_orb";
        else if (s.contains("regi")) rel = "chronicles/items/item_amber_fossil";
        else if (s.contains("darkrai") || s.contains("spectrier")) rel = "chronicles/items/item_griseous_orb";
        else if (s.contains("cresselia")) rel = "chronicles/items/item_moon_flute";
        else if (s.contains("uxie") || s.contains("mesprit") || s.contains("azelf") || s.contains("pecharunt") || s.contains("okidogi") || s.contains("munkidori") || s.contains("fezandipiti")) rel = "chronicles/items/item_red_chain";
        else if (s.contains("cobalion") || s.contains("terrakion") || s.contains("virizion") || s.contains("keldeo") || s.contains("kubfu") || s.contains("urshifu")) rel = "chronicles/items/item_rusted_sword";
        else if (s.contains("shaymin") || s.contains("zarude") || s.contains("wochien") || s.contains("wo_chien")) rel = "chronicles/items/item_teal_mask";
        else if (s.contains("tinglu") || s.contains("ting_lu")) rel = "chronicles/items/item_red_orb";
        else if (s.contains("chienpao") || s.contains("chien_pao") || s.contains("glastrier")) rel = "chronicles/relics/relic_frost_feather";
        else if (!s.isEmpty()) rel = "chronicles/items/item_paradox_disk";
        else if (row != null && row.chapter() != null) {
            String slug = regionSlug(row.chapter());
            rel = "chronicles/badges/badge_" + slug;
        }
        return rel == null ? null : pickTex(resources, cache, rel);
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
        return e != null && (e.speciesSprite != null || e.bundledSpecies != null);
    }

    boolean hasLive3DModel(String questId) {
        Entry e = byQuest.get(questId);
        return e != null && e.pokemon != null && !liveRenderDisabled;
    }

    /** Draws a 16x16 icon for list rows and history cards. */
    boolean draw(DrawContext ctx, String quest, int x, int y) {
        return drawSized(ctx, quest, x, y, 16);
    }

    /**
     * Draws a crisp nearest-neighbor medallion icon at any size (14..64px).
     * Never spawns 3D entities per frame on the map; prioritizes individual Pokémon sprites,
     * bespoke structure mini-scenes, and dedicated item art.
     */
    boolean drawSized(DrawContext ctx, String quest, int x, int y, int size) {
        return drawSized(ctx, quest, x, y, size, true);
    }

    boolean drawSized(DrawContext ctx, String quest, int x, int y, int size, boolean drawShinyCorner) {
        Entry e = byQuest.get(quest);
        if (e == null || size <= 0) return false;
        Identifier tex = pickBest2DTexture(e);
        if (tex != null) {
            ctx.drawTexture(tex, x, y, size, size, 0f, 0f, 16, 16, 16, 16);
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

    private static Identifier pickBest2DTexture(Entry e) {
        if (e.speciesSprite != null) return e.speciesSprite;
        if (e.bundledSpecies != null) return e.bundledSpecies;
        if (e.structureArt != null) return e.structureArt;
        // Prefer registered live Minecraft/Cobblemon ItemStack over generic icon, but use our bespoke addon item art when unregistered
        if (e.stack.isEmpty() && e.itemArt != null) return e.itemArt;
        if (e.sprite != null) return e.sprite;
        if (!e.stack.isEmpty()) return null;
        if (e.itemArt != null) return e.itemArt;
        if (e.pixelArt != null) return e.pixelArt;
        return e.fallback;
    }

    boolean drawPortrait(DrawContext ctx, String quest, int x, int y, int size, float delta) {
        return drawPortrait(ctx, quest, x, y, size, delta, 300L, true);
    }

    /**
     * Draws a large Pokédex specimen showcase inside the Inspector or Detail view.
     * Supports smooth entrance + subtle motion via CodexGuide.portrait(), live 3D Cobblemon models
     * when implemented (limited strictly to the single active Inspector slot), and crisp 2D individual
     * Pokémon / structure / item art otherwise.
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
        boolean drawn = false;

        // 1. Live 3D Cobblemon profile portrait when species is implemented (only 1 per frame in Inspector!)
        if (e.pokemon != null && !liveRenderDisabled) {
            try {
                ctx.enableScissor(x + 1, y + 1, x + size - 1, y + size - 1);
                var matrices = ctx.getMatrices();
                matrices.push();
                matrices.translate(x + size / 2.0, y + size - 6.0 + pose.offsetY(), 50.0);
                float scale = Math.max(12.0F, inner * 0.44F * pose.scale());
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

        // 2. Crisp individual 2D sprite (runtime cobblemon_quests / bundled atlas135 / structure / item)
        if (!drawn) {
            Identifier tex = pickBest2DTexture(e);
            var matrices = ctx.getMatrices();
            matrices.push();
            matrices.translate(x + size / 2.0, y + size / 2.0 + pose.offsetY(), 0.0);
            matrices.scale(pose.scale(), pose.scale(), 1.0F);
            if (tex != null) {
                ctx.drawTexture(tex, -inner / 2, -inner / 2, inner, inner, 0f, 0f, 16, 16, 16, 16);
                drawn = true;
            } else if (!e.stack.isEmpty()) {
                float scale = inner / 16.0F;
                matrices.scale(scale, scale, 1.0F);
                ctx.drawItemWithoutEntity(e.stack, -8, -8);
                drawn = true;
            }
            matrices.pop();
        }
        if (drawn && e.shiny) {
            drawShinyEmblem(ctx, x + size - 9, y + 3);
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
