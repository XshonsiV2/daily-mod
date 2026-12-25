# Daily Quest

[Guía de juego en español](docs/GUIA.md)

Daily Quest 1.4.2 includes 1,618 Cobblemon quests for Minecraft 1.21.1 across
rotating daily/weekly boards, permanent story and special chapters, the
Legendary Codex, and Regional Chronicles, plus Echoes of the Atlas (echoes,
expeditions, regional mysteries, puzzles, relics, and researcher progression).
The Spanish and English journals show each player's active missions, trainer
rank, experience, daily streak, milestones, and claim history, using 539
bundled PNG textures embedded directly in the JAR (no external resource pack
required).

## Content summary

- **Rotating catalog (`catalog.json`, v7)**: 1,036 quests (774 daily, 262 weekly).
- **Permanent campaign (`campaign.json`, v3)**: 128 quests across 24 chapters (56 Story quests across 8 chapters and 72 Special quests across 16 chapters).
- **Legendary Codex (`atlas.json`)**: 294 quests (including 35 shiny variants) across 10 regions and 67 regional access gates.
- **Regional Chronicles (`chronicles.json`)**: 160 chronicles (100 investigations, 20 expeditions, 10 regional finales, and 30 secrets) spanning 342 stages and 96,200 CD in rewards.
- **Echoes of the Atlas (`echoes_catalog.json`)**: 20 echoes, 15 expeditions, 10 regional mysteries, 10 puzzles, 6 story chapters, 7 specialties, 8 researcher ranks, 20 relics (4 sets), and 10 customizations.
- **Bundled artwork**: 539 PNG textures and 1,458 entries in `atlas/icons.json` packaged inside the JAR, with device-pixel alignment (`AtlasPixelGrid`) and native texture-size matching (`AtlasIcons.nativeTexSide`).

## Requirements

- Minecraft 1.21.1
- Java 21
- Fabric Loader 0.17.2 or newer (tested with 0.20.1)
- Fabric API 0.116.6+1.21.1 or newer (built and tested with 0.116.18+1.21.1)
- Cobblemon 1.8.4+1.21.1 or newer
- CobbleDollars for Minecraft 1.21.1 (declared `>=2.0.0+Beta-5.1+1.21.1`, tested with `2.0.0+Beta-6.1+1.21.1`)

Install Daily Quest on **both the client and the dedicated server**. The server
owns progress, rewards, and saved state; the client includes the quest journal
and bundled artwork. Cobblemon and CobbleDollars are required on both sides by
their own mod metadata.

## Usage

- Press **K** to open the journal. The key can be rebound in Controls.
- Switch top tabs (**Main**, **Daily**, **Weekly**, **Trainer**, **History**) with **1–5** or the arrow keys. Use **Tab** and **Enter** to open a card, **P** to track a mission, and **Space** to switch branches in the main index.
- Open **Main → Story** for 56 permanent quests across eight chapters, **Main → Special** for 72 optional quests across sixteen chapters, or **Main → Legendary Codex** to browse **Codex (294)**, **Chronicles (160)**, **Echoes**, and **Archive**.
- Regional maps support zooming, panning, list/map toggling, filters, and a side inspector. Bundled 2D pixel-art sprites take priority over live 3D Cobblemon models whenever an indexed sprite exists.
- Your server must provide encounters for legendary/regional species. Daily Quest does not alter natural spawn rules or add extra required dependencies.
- On Cobbleverse 1.8.1, open an active legendary capture to see a field clue and the matching LumyMon radar. Without the radar, the journal shows a general clue. Encounter rules can differ on servers with custom datapacks.
- Open a card for its story, goals, and rewards. Track an active mission on the HUD.
- Complete one solo daily mission to extend your streak. The Trainer tab shows your running streak and personal best.
- Claim mission items and CobbleDollars in the journal or with `/challenges claim <id>`. Trainer XP is awarded at completion. Claim level milestones from the Trainer tab.
- Daily boards rotate at 17:00 UTC. Weekly boards rotate Monday at 17:00 UTC. Complete every core mission on a board for its XP bonus.

The default rotation draws ten daily missions and five weekly missions across
difficulty tiers. The fifth weekly mission is an optional Elite mission.
Owned Pokémon training, wild observations, and crafting also appear as stages
inside compound missions, which require every stage to be completed.

## Default trainer milestones

Claim each milestone once from the Trainer tab. If your inventory is full, the journal marks the reward as pending and delivers the remaining items when space is available.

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

## Server configuration and migration

Use `/challenges status` to inspect the active cycles. Use
`/challenges reload` as an operator to reload catalogs and trainer settings.

- `<world>/config/cobbleverse_challenges/catalog.json` defines rotating missions and rewards (`catalog_version: 7`, `rotation_mode: difficulty`). Custom catalogs can keep `slots` mode with `rotation_slot` 1–3 for daily core missions, 1–4 for weekly core missions, and slot 0 for optional rotation.
- `<world>/config/cobbleverse_challenges/campaign.json` defines ordered permanent chapters (`campaign_version: 3`) with unique IDs and `requires` lists.
- `<world>/config/cobbleverse_challenges/progression.json` controls trainer progression, XP by difficulty, board bonuses, level curve, ranks, and milestone rewards.
- `<world>/config/cobbleverse_challenges/legends.json` configures Legendary Codex availability and alternative field routes.
- `<world>/config/cobbleverse_challenges/echoes.json` configures Echoes of the Atlas features.
- `<world>/data/cobbleverse_challenges/state.json` stores active boards, player progress, claims, history, trainer data, campaign progress, Codex, Chronicles, and Echoes state.

Catalog upgrades back up the previous configured catalog to
`catalog.pre-v7.json` (verified in upgrading from `1.2.0` to `1.4.2`). All 800
missions from 1.2 remain in the expanded 1,036-entry rotation. Custom catalogs
preserve their configuration. Active missions, progress, history, trainer XP,
streaks, and unclaimed rewards are preserved across upgrades.

## Progress sources

The first partner counts from your party or PC. A legendary capture counts
from the time this version is installed, even before its quest opens. Trades,
gifts, and Pokédex ownership cannot prove that you caught a legendary yourself.
The `catch_train` objective tracks battle levels per Pokémon caught during
the quest and displays the best individual total. Permanent quests never reset
or earn board bonuses or daily streak credit.

Cobblemon's server events report captures, wild battle knockouts, NPC
victories, player battle defeats, evolution, egg collection and hatching,
Pokédex scans, harvests, and Pokémon experience and levels gained from battle.
Missions can combine species, type, habitat, weather, time-of-day, or capture
ball predicates. Recovery credit requires a wild-battle faint followed by a
full heal of that Pokémon, once per Pokémon and cycle.

Crafting reads the server's crafted-item statistics. Legacy or custom mining,
fishing, trade, and exploration definitions remain supported. See the bundled
catalogs for schema examples.

## Build and tests

Run `gradle clean test build` with JDK 21 and Gradle 8.14.3 (this repository
does not ship a Gradle Wrapper). The remapped artifact is
`build/libs/daily-quest-1.4.2.jar`. See [docs/TESTING.md](docs/TESTING.md) for
the verified JUnit and dedicated-server test results.

## License

Daily Quest is distributed under the MIT License; see [LICENSE](LICENSE).
