# Changelog

## 1.3.0 · The Living Atlas

> **Version numbering note:** `1.3.1`–`1.3.5` and `1.4.0`–`1.4.2` were internal development build numbers used while building and iterating on this release. **`1.3.0`** is the first public release after **`1.2.0`**, unifying all of those systems together with the single-player quality-of-life, challenge, and daily-encounter updates below.

### New gameplay systems (since 1.2.0)
- **The Lost Atlas Campaign (`campaign.json`, v3)**: `128` permanent quests across `24` chapters (`56` Story quests in `8` chapters + `72` optional Special quests in `16` chapters, including four legendary expeditions), with chapter openings/endings, companion detection, individual partner training, and optional LumyMon radar clues.
- **Expanded Rotating Catalog (`catalog.json`, v7)**: `1,036` rotating quests (`774` daily and `262` weekly), preserving all `800` quests from `1.2.0`, deterministic `10/5` rotation, XP rates, and level milestones (`catalog.pre-v7.json` automatic backup on upgrade).
- **Legendary Codex (`atlas.json`)**: `294` quests (including `35` shiny variants) across `10` illustrated regional maps (Kanto, Johto, Hoenn, Sinnoh, Unova, Kalos, Alola, Galar, Paldea, Paradox) and `67` regional access gates, with cursor-centered zoom, panning, filters, side inspector, and localized claim messages.
- **Regional Chronicles (`chronicles.json`)**: `160` regional chronicles (`100` investigations, `20` expeditions, `10` regional finales, `30` secrets) spanning `342` stages and `96,200 CD`, with interactive finale trials, distinction shelf, alternative routes for fossil/egg bottlenecks, and 29 unique `128×128` scenes.
- **Echoes of the Atlas (`echoes_catalog.json`)**: `20` echoes, `15` expeditions, `10` regional mysteries, `10` puzzles, `6` story chapters, `7` researcher specialties, `8` ranks, `20` relics across `4` sets, companion adventures, and `10` Atlas customizations.
- **Daily Chest (`daily_chest.json`)**: Unlocks once per daily cycle after claiming a configurable number of active daily quests (`required_claims`, default `5`, range `1..10`). Weighted CobbleDollars and item table with modest defaults, persisted roll before delivery, full-inventory retry without re-rolling, and invalid-config fallback without overwriting.
- **Pokémon of the Day (`pokemon_del_dia.json`)**: One naturally spawning, non-legendary, non-mythical species per daily cycle selected from Cobblemon's live world spawn pool, with real biome and time-of-day hints. Grants `500 CD` on wild capture, IV-sum medals (**Silver 110+**: `+250 CD`, **Gold 135+**: `+1,000 CD`, paying only the difference on same-day upgrades), and a consecutive daily streak bonus (`+100 CD/day` after day 1, capped at `+500 CD`). Wild captures only (no trades or eggs), logged in the Trainer Journal.
- **Voluntary Challenges (`retos.json`)**: One active rule-based challenge at a time inside **Weekly → Challenges** (**Classic Hunter**: 5 distinct species Lv. 20+ with `cobblemon:poke_ball` only; **Clean Victory**: 5 consecutive wild/NPC wins with 0 own faints; **Monotype**: 5 consecutive wild/NPC wins with `>= 3` party Pokémon all sharing the chosen type). Wild and NPC only (never PvP), opponent max level `>= maxPartyLevel - 5`; losing, fleeing, forfeiting, disconnecting, or leaving the world mid-battle breaks the streak (leaving outside battle preserves it). Reward: `2,500 CD` per challenge once per weekly cycle.
- **Master Circuit (`circuito.json`)**: Weekly 3×3 grid inside **Weekly → Circuit** synchronized with Monday `17:00 UTC`, featuring `3` hand-reviewed weekly templates (`classic`, `precision`, `expedition`, never repeated back-to-back) and an optional single-biome variant. Completing any of the `8` lines unlocks its specialty finale (**Habitat Pair**, **On the Trail**, **Relay**, or **Stranger to Champion**) with exact Pokémon UUID identity across scan → capture → evolution → battle finisher, clear feedback on ambiguous/passive KOs, live minimum opponent level, **P** to pin any line to the HUD, permanent weekly **Postcards** (upgraded with a **Gold Border** when all 9 tiles are completed before or after winning), `4` permanent **Specialty Ribbons**, the **Circuit Master** title, personal best tracking, and `0 CD / 0 XP` in `1.3.0`.
- **Trainer Journal & Circuit Album**: New **Trainer → Trainer Journal** sub-tab recording first capture, first shiny, first legendary (species, level, date), totals, best streak, Pokémon of the Day history, and the **Master Circuit Album** (4 pixel-art ribbons, finale filters, and dynamically rendered featured postcards that work even after a Pokémon leaves the party) without fabricating past dates (`state.pre-v2.json` automatic backup before schema upgrade).
- **Configurable Adventure HUD (`client.json`)**: Persists HUD visibility and screen corner (`TOP_RIGHT`, `TOP_LEFT`, `BOTTOM_RIGHT`, `BOTTOM_LEFT`) per Minecraft instance and tracks pinned missions or Master Circuit lines.

### Visuals, persistence, and reliability fixes
- **Embedded pixel-art resource suite**: All `547` PNG textures (`539` Atlas/Codex/Chronicles/Echoes textures + `8` original 16×16 Master Circuit ribbons and tile states) and `1,458` entries in `atlas/icons.json` bundled directly inside the JAR (no external resource pack or `cobblemon_quests` dependency), with device-pixel alignment (`AtlasPixelGrid`), accurate `AtlasIcons.nativeTexSide()`, custom Pokédex frame, and corrected Cobblemon 3D portrait lighting (`blockLight = 13`).
- **UI & layout fixes**: Fixed tab-label truncation in Codex/Chronicles across GUI scales 2–4, Echoes welcome banner clipping, scrollable side inspector clearance above bottom buttons, and full `en_us` / `es_es` coverage.
- **Atomic persistence & world isolation**: Drained full byte buffers in `AtomicStateFile.copyAtomic`, durable `MilestonePayout` receipts across integrated `level.dat` / `playerdata` checkpoints (verified under forced `SIGKILL`), full server/client teardown when switching between local worlds, and `153` passing pure JUnit tests.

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
