# Changelog

## 1.4.2 · Atlas artwork in progress

- Fixed Chronicle gameplay logic (`ChronicleManager`, `CobblemonBridge`, `CobblemonBattleTranslator`): prevented `weather_time_study` overlap and dawn/day tick gaps, recorded player battle defeats so streaks reset properly, evaluated super-effective hits per KO without status-move false positives, filtered passive/self-KO finishing moves and resisted/immune lines, fixed `structure_or_field` to accept structure visit or 48 blocks in the fallback biome, counted won battles rather than individual KOs in Galar streaks, and added alternative routes for fossil-revival and egg-hatching bottlenecks.
- Restored the exact 342 Chronicle stages (`96,200 CD`), aligned all 342 stage labels with engine rules, rewrote all 160 ES/EN clues, replaced repeated `128×128` scenes (29 unique scenes), fixed partial Chronicle save/sync (`ChronicleManager.applyEventDetailed` + `AtlasManager`), and added 52 missing ES/EN Chronicle UI and Finale feedback translation keys.
- Removed all external `cobblemon_quests` texture lookups and bundled all 539 PNG textures and `atlas/icons.json` (1,458 entries) directly inside the JAR so no external resource pack is required, including a custom Pokédex frame, 32 gym badges, 4 Team Galactic portraits, shiny Arceus/Darkrai/Shaymin, redrawn silhouettes for 18 species + 17 shiny counterparts, simplified palettes on 119 sprites and 11 portraits, and revised story illustrations.
- Enforced 2D bundled sprite priority over 3D models whenever a sprite exists while preserving Cobblemon 1.8.4 `Summary`/`PartySlotWidget` 3D fallback framing (`AtlasIcons.computeModelTransform` + per-species `FloatingState`), added device-pixel alignment (`AtlasPixelGrid` + `AtlasIcons.drawPixelAligned`) across Codex, Chronicles, Echoes, maps, and journal cards, refreshed cached icons on resource reload, and fixed `AtlasIcons.nativeTexSide()` for all bundled square texture sizes (`16`–`256` px).
- Added JUnit suites `Chronicles142Test`, `AtlasArtTest`, `AtlasIconsTransformTest`, and `AtlasPixelGridTest` (111 passing pure JUnit tests on `4f1b9e5`, excluding GameTests).

## 1.4.1 · Regional Chronicles

- Renewed all 160 Regional Chronicles with a 130-step regional progression order, 30 finale emblems, regional progression cues, interactive finale controls, distinctions shelf, and HUD pin.
- Added the 10-finale state engine (`ChronicleFinaleEngine`), `TypeChart`, rich Cobblemon battle hooks, legacy save migration, and `Chronicles141Test`.

## 1.4.0 · Echoes of the Atlas

- Added Echoes of the Atlas (`echoes_catalog.json`, `EchoesManager`, `EchoesView`): 20 echoes, 15 expeditions, 10 regional mysteries, 10 puzzles, 6 story chapters, 7 researcher specialties, 8 ranks, 20 relics across 4 sets, companion adventures, and 10 Atlas customizations.
- Expanded the Archive into a personal adventure journal with relics and customization tabs, added a configurable HUD tracker, and added `Echoes140Test`.

## 1.3.5 · The Living Atlas

- Redesigned the Codex and Chronicles workspace with 10 illustrated regional maps, split-pane interactive side inspector, dedicated Codex chrome, visual Archive, and `LivingAtlas135Test`.

## 1.3.4 · Legendary Chronicles

- Added the 160-entry Regional Chronicles catalog, spatial map layout (`CodexMapLayout`) with cursor-centered zoom and minimap, server progression hooks, and direct access from the Main bar.

## 1.3.2 / 1.3.3 · Legendary Codex

- Integrated the 294-quest Legendary Codex (including 35 shiny variants and 67 regional access gates) across 10 regions with verified routes, Pokédex UI (`LegendsCodexView`, `AtlasIcons`), compact sync, and expanded rotating/permanent catalogs (v7 / v3: 1,036 rotating quests and 128 permanent quests).

## 1.3.1 · The Lost Atlas

- Restored the shared 1.2 journal palette, added keyboard navigation, session tab memory, chapter endings and pending mission reward indicators.
- Revised the eight chapter openings and endings in both languages. Reduced nine targets and retained existing quest IDs and rewards. Back up the world before upgrading.
- Updated stock campaigns only, with a backup before migration. Recounted progress towards reduced targets.
- Cached active quests and reduced repeated work in rotation selection and journal synchronization.

## 1.3.0 · The Lost Atlas

- Added 56 story quests, 24 optional quests, legendary expeditions and 20 pixel-art icons.
- Added 150 daily and 50 weekly quests. Kept every 1.2 mission and enriched 60 existing research assignments.
- Added bilingual chapter navigation, detailed objectives, field notes, tracking and completion notices.
- Added optional LumyMon radar clues for twelve legendary captures in Cobbleverse.
- Preserved rotation quotas, XP rates and level rewards. Corrected the weekly evolution package and improved selection across compound objectives.
- Added world-specific campaigns with persistent claims, companion detection and individual partner training.

## 1.2.0 · Trainer’s Journey

- Added 800 Cobblemon missions in English and Spanish, with captures, Pokédex research, battles, training, evolution, harvesting, crafting and multi-stage objectives.
- Added deterministic boards with ten daily missions and five weekly missions. The weekly Elite is optional for the weekly bonus.
- Added trainer XP up to level 30, ranks, daily streaks, board bonuses and ten configurable milestones with CobbleDollars and multiple items.
- Restored 1.1.0-scale mission rewards alongside trainer XP.
- Added recovery for pending mission and milestone rewards across saves and reconnects. Existing worlds retain active boards, progress, history and claims.

## 1.1.0

- Redesigned the daily, weekly and history views as a responsive quest journal
  with an original pixel-art atlas.
- Cached quest display data and preserved the open screen across progress syncs.
- Added 100 challenges and reviewed difficulty across the entire catalog.
- Added optional objectives for Pokémon types, blocks, crafted items and biomes.
- Migrated the world catalog and preserved active rotations and player data.

## 1.0

- Rebuilt the mod as a complete Fabric Loom project for Minecraft 1.21.1.
- Declared Cobblemon and CobbleDollars as required dependencies.
- Preserved the 800-challenge catalog and English/Spanish translations.
- Corrected Cobblemon event attribution for capture, evolution, breeding,
  trading, healing, battles, and defeated Pokémon.
- Added weighted deterministic challenge selection and strict catalog checks.
- Made reward claims server-authoritative and require successful persistence
  before reward delivery.
- Added atomic, bounded state-file handling and reduced redundant polling,
  writes, and client synchronization.
- Added automated tests for selection, progress, cycle resets, and persistence.
