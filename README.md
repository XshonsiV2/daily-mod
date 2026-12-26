# Daily Quest

[Guía de juego en español](docs/GUIA.md) · [Notas de lanzamiento 1.3.0](docs/RELEASE_1.3.0.md)

Daily Quest **1.3.0** brings **1,618 Cobblemon quests** for Minecraft 1.21.1 (single-player and local worlds) across rotating daily/weekly boards, permanent story and special chapters, the Legendary Codex, Regional Chronicles, and Echoes of the Atlas—plus the **Master Circuit (Circuito Maestro)**, **Daily Chest**, **Pokémon of the Day**, **Voluntary Challenges**, **Trainer Journal**, and a configurable **Adventure HUD**. All **547** bundled PNG textures are embedded directly inside the JAR (no external resource pack required) with full English (`en_us`) and Spanish (`es_es`) translations.

## Content summary

- **Rotating catalog (`catalog.json`, v7)**: 1,036 quests (774 daily, 262 weekly), keeping all 800 original 1.2.0 missions intact.
- **Permanent campaign (`campaign.json`, v3)**: 128 quests across 24 chapters (56 Story quests across 8 chapters and 72 Special quests across 16 chapters).
- **Legendary Codex (`atlas.json`)**: 294 quests (including 35 shiny variants) across 10 illustrated regional maps and 67 regional access gates.
- **Regional Chronicles (`chronicles.json`)**: 160 chronicles (100 investigations, 20 expeditions, 10 regional finales, and 30 secrets) spanning 342 stages and 96,200 CD in rewards.
- **Echoes of the Atlas (`echoes_catalog.json`)**: 20 echoes, 15 expeditions, 10 regional mysteries, 10 puzzles, 6 story chapters, 7 specialties, 8 researcher ranks, 20 relics (4 sets), and 10 customizations.
- **Daily Chest (`daily_chest.json`)**: Unlocked once per daily cycle after claiming 5 active dailies (configurable 1–10), with weighted modest CobbleDollars/item rewards and durable full-inventory retry.
- **Pokémon of the Day (`pokemon_del_dia.json`)**: Daily naturally spawning species (non-legendary, non-mythical) picked from Cobblemon's live world spawn pool, with real biome & time hints, 500 CD base capture reward, Silver (110+ IV, +250 CD) and Gold (135+ IV, +1,000 CD) difference-only medal upgrades, and a daily streak bonus (+100 CD/consecutive day, max +500 CD).
- **Voluntary Challenges (`retos.json`)**: Optional weekly challenges (**Classic Hunter**, **Clean Victory**, **Monotype**) for 2,500 CD each once per weekly cycle, wild & NPC battles only (never PvP), level floor `>= maxPartyLevel - 5`, with streak reset on loss, flee, forfeit, disconnect, or leaving the world mid-battle.
- **Master Circuit (`circuito.json`)**: Weekly 3×3 board inside **Weekly → Circuit** with 3 hand-reviewed templates (`classic`, `precision`, `expedition`), optional single-biome mode, 8 lines unlocking 4 specialty finales (**Habitat Pair**, **On the Trail**, **Relay**, **Stranger to Champion**), **P** to pin any line to the HUD, permanent weekly **Postcards** (with automatic 9-tile **Gold Border**), 4 permanent **Specialty Ribbons**, the **Circuit Master** title, and **0 CD / 0 XP** in 1.3.0.
- **Trainer Journal**: Tracks first capture, first shiny, first legendary, capture totals, best streak, Pokémon of the Day history, and the **Master Circuit Album** (ribbons, finale filters, dynamic featured postcard) without inventing past dates.
- **Bundled artwork**: 547 PNG textures (including 8 original pixel-art Circuit ribbons and tile states) and 1,458 entries in `atlas/icons.json` packaged inside the JAR, with device-pixel alignment (`AtlasPixelGrid`), native texture-size matching (`AtlasIcons.nativeTexSide`), and calibrated Cobblemon 3D portrait lighting.

## Requirements

- Minecraft 1.21.1
- Java 21
- Fabric Loader 0.17.2 or newer (tested with 0.20.1)
- Fabric API 0.116.6+1.21.1 or newer (built and tested with 0.116.18+1.21.1)
- Cobblemon 1.8.4+1.21.1 or newer
- CobbleDollars for Minecraft 1.21.1 (`>=2.0.0+Beta-5.1+1.21.1`, tested with `2.0.0+Beta-6.1+1.21.1`)

## Usage

- Press **K** to open the journal (rebindable in Controls).
- Switch top tabs (**Main**, **Daily**, **Weekly**, **Trainer**, **History**) with **1–5** or arrow keys. Use **Space** to toggle sub-tabs inside **Main**, **Daily**, **Weekly**, and **Trainer**.
- **Main**: **Story** (56), **Special** (72), and **★ Legendary Codex** (**Codex 294**, **Chronicles 160**, **Echoes**, **Archive**).
- **Daily**: **Daily Quests** (10 active quests + **Daily Chest** bar) and **Pokémon of the Day** (portrait, real biome/time hints, IV medals, streak).
- **Weekly**: **Weekly Quests** (5 active quests, 5th optional Elite), **Challenges** (Classic Hunter, Clean Victory, Monotype), and **Circuit** (Master Circuit 3×3 board & 4 finales; press **P** to pin the selected line to the HUD).
- **Trainer**: **Progression** (levels 1–30, ranks, streaks, 10 milestones) and **Trainer Journal** (capture milestones, totals, Pokémon of the Day log, and Master Circuit Album).
- **History**: Claimed quest history.
- Daily boards, Daily Chest, and Pokémon of the Day rotate at **17:00 UTC**. Weekly boards and Voluntary Challenge weekly rewards rotate **Monday at 17:00 UTC**.

## Default trainer milestones

| Level | CobbleDollars | Items |
| ---: | ---: | --- |
| 3 | 5,000 | 10 Great Balls, 5 Exp. Candy S |
| 5 | 10,000 | 10 Ultra Balls, 5 Exp. Candy M |
| 8 | 15,000 | 5 Dusk Balls, 5 Rare Candies |
| 10 | 25,000 | 10 Ultra Balls, 10 Exp. Candy M |
| 13 | 35,000 | 5 Luxury Balls, 8 Rare Candies |
| 16 | 50,000 | 10 Quick Balls, 10 Exp. Candy L |
| 20 | 75,000 | 15 Ultra Balls, 15 Rare Candies |
| 24 | 100,000 | 1 Ability Capsule, 10 Exp. Candy XL |
| 27 | 150,000 | 1 Ability Patch, 20 Rare Candies |
| 30 | 250,000 | 1 Master Ball, 30 Rare Candies, 20 Exp. Candy XL |

## Configuration scope (per-world vs. per-instance)

Use `/challenges status` to inspect active cycles and `/challenges reload` (operator level 2) to reload world configs. Invalid user configs log a warning, fall back to defaults, and are **never overwritten**.

| File | Scope | Location |
| --- | --- | --- |
| `catalog.json` | **Per world** | `<world>/config/cobbleverse_challenges/catalog.json` |
| `campaign.json` | **Per world** | `<world>/config/cobbleverse_challenges/campaign.json` |
| `progression.json` | **Per world** | `<world>/config/cobbleverse_challenges/progression.json` |
| `daily_chest.json` | **Per world** | `<world>/config/cobbleverse_challenges/daily_chest.json` |
| `retos.json` | **Per world** | `<world>/config/cobbleverse_challenges/retos.json` |
| `circuito.json` | **Per world** | `<world>/config/cobbleverse_challenges/circuito.json` |
| `pokemon_del_dia.json` | **Per world** | `<world>/config/cobbleverse_challenges/pokemon_del_dia.json` |
| `legends.json` | **Per world** | `<world>/config/cobbleverse_challenges/legends.json` |
| `echoes.json` | **Per world** | `<world>/config/cobbleverse_challenges/echoes.json` |
| `state.json` | **Per world** | `<world>/data/cobbleverse_challenges/state.json` |
| `client.json` | **Per instance** | `<minecraft>/config/cobbleverse_challenges/client.json` |

Upgrading from `1.2.0` automatically writes untouched backups (`catalog.pre-v7.json` and `state.pre-v2.json`) before saving the updated format and preserves all existing progress, XP, streaks, history, and pending rewards.

## Build and tests

Run `gradle clean test build` with JDK 21 and Gradle 8.14.3 (no Gradle Wrapper is included). The remapped production JAR is `build/libs/daily-quest-1.3.0.jar`. See [docs/TESTING.md](docs/TESTING.md) for the complete verification report.

## License

Daily Quest is distributed under the MIT License; see [LICENSE](LICENSE).
