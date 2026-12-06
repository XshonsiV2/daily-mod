# Changelog

## 1.2.0 · Final catalog and balance

- Expanded the catalog to 800 bilingual Cobblemon missions while preserving the original 28.
- Added difficulty-based 10/5 rotations and an optional weekly Elite.
- Added compound objectives, species and habitat filters, named harvests, and battle XP accounting.
- Rebalanced default Trainer XP and rewards while preserving configured rates and saved progress.

## 1.2.0 · Trainer's Journey

- Rebuilt the default catalog around 28 Cobblemon objectives and solo core rotations.
- Added permanent trainer XP, levels, ranks, streaks, board bonuses and milestone rewards.
- Added the Trainer tab and server-side progression settings.
- Rebalanced default CobbleDollars and item rewards. Preserved older active missions,
  custom definitions, progress, claims and history during migration.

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
