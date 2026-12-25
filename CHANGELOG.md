# Changelog

## 1.4.2 · Atlas artwork in progress

- Use the same variant sprite on the map, in the inspector and on the detail page. Refresh cached icons when resources reload. Draw the shiny marker in the UI so it does not obscure wing tips in sprite files.
- Add shiny Arceus, Darkrai and Shaymin, 32 gym badges and four Team Galactic portraits. Update regional maps and journal artwork.
- Keep the mission catalog, Chronicles and rewards unchanged from the artwork baseline.
- Redraw 18 species and 17 shiny counterparts, simplify shading on 119 more sprites and 11 portraits, and revise nine story illustrations. Align specimen previews to physical pixels to keep thin outlines stable.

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
