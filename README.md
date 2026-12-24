# Daily Quest

[Guía de juego en español](docs/GUIA.md)

Daily Quest 1.3.1 · The Lost Atlas includes 1,080 Cobblemon missions for Minecraft 1.21.1.
The Spanish and English journals show each player's active missions, trainer
rank, experience, daily streak, milestones and claim history.

## Requirements

- Minecraft 1.21.1
- Java 21
- Fabric Loader 0.17.2 or newer
- Fabric API 0.116.6+1.21.1 or newer
- Cobblemon 1.8.4+1.21.1 or newer
- CobbleDollars for Minecraft 1.21.1 (tested with 2.0.0 Beta 5.1 and Beta 6.1)

Install Daily Quest on **both the client and the dedicated server**. The server
owns progress, rewards, and saved state; the client includes the quest screen.
Cobblemon and CobbleDollars are required on both sides by their own mod metadata.

## Usage

- Press **K** to open the journal. The key can be rebound in Controls.
- Switch tabs with **1–5** or the arrow keys. Use **Tab** and **Enter** to open a card, **P** to track a mission and **Space** to switch story branches in the main index.
- Open **Main → Story** for 56 permanent quests across eight chapters. Complete a
  mission to unlock its successors. Collect rewards at your own pace.
- **Main → Special quests** adds 24 optional quests. Four extra expeditions
  follow the legendary birds, beasts, weather trio and creation trio. Your
  server must provide encounters for the corresponding species. This mod
  does not change spawn rules or introduce new dependencies.
- On Cobbleverse 1.8.1, open an active legendary capture to see a field clue
  and the matching LumyMon radar. Without the radar, the journal shows a general clue.
  Encounter rules can differ on servers with custom datapacks.
- Open a card for its story, goals and rewards. Track one active mission on
  the HUD. The pin clears when claimed, on rotation or upon disconnect.
- Complete one solo daily mission to extend your streak. The Trainer tab shows
  your running streak and personal best.
- Claim mission items and CobbleDollars in the journal or with
  `/challenges claim <id>`. Trainer XP is awarded at completion. Claim level
  milestones from the Trainer tab.
- Daily boards rotate at 17:00 UTC. Weekly boards rotate Monday at 17:00 UTC.
  Complete every core mission on a board for its XP bonus.

The default rotation draws ten daily missions and five weekly missions across
difficulty tiers. The fifth weekly mission is an optional Elite mission.
Owned Pokémon training, wild observations and crafting also appear as stages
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
`/challenges reload` as an operator to reload both catalogs and trainer settings.

- `<world>/config/cobbleverse_challenges/catalog.json` defines missions and
  rewards. The default `rotation_mode` is `difficulty`. Custom catalogs can
  keep the `slots` mode with `rotation_slot` 1–3 for daily core missions and
  1–4 for weekly core missions. Use slot 0 for optional rotation.
- `<world>/config/cobbleverse_challenges/campaign.json` defines ordered
  chapters with unique IDs. Each mission has a list of earlier mission IDs
  in `requires`. Keep IDs stable across edits. Required chapters cannot
  depend on optional quests. Missions omit the rotation period and slot.
- `<world>/config/cobbleverse_challenges/progression.json` controls whether
  progression is enabled, XP by difficulty, board bonuses, the level curve,
  the level cap, ranks, and milestone rewards. Rank entries use
  `level` and `label`. Milestones use `level`, `cobbleDollars` and an `items`
  array of objects with `item` and `count`. Existing custom milestones retain
  their rewards. The six previous defaults migrate to the ten above. Claims
  are keyed by level, so previously claimed milestones remain claimed.
- `<world>/data/cobbleverse_challenges/state.json` stores the active boards
  and player progress, claims, history and trainer data.

Catalog upgrades back up the configured catalog to
`catalog.pre-v6.json`. Upgrades from 1.1.0 remove exact matches to
retired definitions. All 800 missions from 1.2 remain in the expanded 1,000-entry rotation.
Custom catalogs preserve their configuration. Active missions, progress and
rewards last through the end of their cycle. Trainer XP and claims stay in the
saved world.

## Progress sources

The first partner counts from your party or PC. A legendary capture counts
from the time this version is installed, even before its quest opens. Trades,
gifts and Pokédex ownership cannot prove that you caught a legendary yourself.
The `catch_train` objective tracks battle levels per Pokémon caught during
the quest and displays the best individual total. Permanent quests never reset
or earn board bonuses or daily streak credit.

Cobblemon's server events report captures, wild battle knockouts, NPC
victories, evolution, egg collection and hatching, Pokédex scans, harvests,
and Pokémon experience and levels gained from battle. Missions can combine
species, type, habitat or capture ball predicates. Acquisition, diversity and
multi-stage counters are stored separately for each active objective.
Recovery credit requires a wild-battle faint followed by a full heal of
that Pokémon, once per Pokémon and cycle.

Crafting reads the server's crafted-item statistics. Legacy or custom mining,
fishing, trade and exploration definitions remain supported. The
optional `filters` object supports the predicates applicable to each event.
A compound mission uses the `objectives` array in the same order as its
description. See the bundled catalog for examples.

## Build and tests

Run `gradle test build` with JDK 21. Gradle 8.14.3 was used for this release.
The remapped artifact is `build/libs/daily-quest-1.3.1.jar`.

## License

Daily Quest is distributed under the MIT License; see [LICENSE](LICENSE).
