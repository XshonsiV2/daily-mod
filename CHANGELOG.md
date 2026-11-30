# Changelog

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
