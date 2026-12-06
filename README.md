# Daily Quest

Daily Quest 1.2.0 adds 800 curated Cobblemon missions to Minecraft 1.21.1.
The Spanish and English journals show each player's active missions, trainer
rank, experience, daily streak, milestones and claim history.

## Requirements

- Minecraft 1.21.1
- Java 21
- Fabric Loader 0.17.2 or newer
- Fabric API 0.116.6+1.21.1 or newer
- Cobblemon 1.8.4+1.21.1 or newer
- CobbleDollars 2.0.0+Beta-6.1+1.21.1 or newer

Install Daily Quest on **both the client and the dedicated server**. The server
owns progress, rewards, and saved state; the client includes the quest screen.
Cobblemon and CobbleDollars are required on both sides by their own mod metadata.

## Usage

- Press **K** to open the journal. The key can be rebound in Controls.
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

## Server configuration and migration

Use `/challenges status` to inspect the active cycles. Use
`/challenges reload` as an operator to reload the catalog and trainer settings.

- `<world>/config/cobbleverse_challenges/catalog.json` defines missions and
  rewards. The default `rotation_mode` is `difficulty`. Custom catalogs can
  keep the `slots` mode with `rotation_slot` 1–3 for daily core missions and
  1–4 for weekly core missions. Use slot 0 for optional rotation.
- `<world>/config/cobbleverse_challenges/progression.json` controls whether
  progression is enabled, XP by difficulty, board bonuses, the level curve,
  the level cap, ranks, and milestone item rewards. Rank entries use
  `level` and `label`. Milestone entries use `level`, `item` and `count`.
  Milestone claim records are keyed by level.
- `<world>/data/cobbleverse_challenges/state.json` stores the active boards
  and player progress, claims, history and trainer data.

Catalog upgrades back up the configured catalog to
`catalog.pre-final-rotation.json`. Upgrades from 1.1.0 remove exact matches to
retired definitions. The standard 28-mission catalog grows to 800 definitions.
Custom catalogs preserve their configuration. Active missions, progress and
rewards last through the end of their cycle. Trainer XP and claims stay in the
saved world.

## Progress sources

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
The remapped artifact is `build/libs/daily-quest-1.2.0.jar`.

## License

Daily Quest is distributed under the MIT License; see [LICENSE](LICENSE).
