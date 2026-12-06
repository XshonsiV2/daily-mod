# Daily Quest

Daily Quest 1.2.0 adds 28 curated Cobblemon objectives to Minecraft 1.21.1.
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

The default rotation draws three core daily missions and four core weekly
missions. An optional weekly mission may require breeding, NPC battles or
battle recovery. Optional missions can grant XP and rewards of their own.

## Server configuration and migration

Use `/challenges status` to inspect the active cycles. Use
`/challenges reload` as an operator to reload the catalog and trainer settings.

- `<world>/config/cobbleverse_challenges/catalog.json` defines missions and
  rewards. Use `rotation_slot` 1–3 for daily core missions and 1–4 for weekly
  core missions. Leave the field out or set it to 0 for optional rotation.
- `<world>/config/cobbleverse_challenges/progression.json` controls whether
  progression is enabled, XP by difficulty, board bonuses, the level curve,
  the level cap, ranks, and milestone item rewards. Rank entries use
  `level` and `label`. Milestone entries use `level`, `item` and `count`.
  Milestone claim records are keyed by level.
- `<world>/data/cobbleverse_challenges/state.json` stores the active boards
  and player progress, claims, history and trainer data.

An upgrade from 1.1.0 backs up the configured catalog to
`catalog.pre-1.2.0.json`, removes exact matches to old bundled definitions, and
keeps customized definitions and settings. Existing missions remain active
through the end of their cycle with their saved progress and rewards. The
new catalog supplies the next cycle. Trainer progression starts at level 1.
Previously completed objectives remain claimable based on their saved state.

## Progress sources

Cobblemon's server events report captures, wild battle knockouts, NPC
victories, evolution, egg collection and hatching, Pokédex scans, harvests,
and Pokémon levels gained from battle. Unique-species and biome missions
record distinct qualifying captures, knockouts or scans during the cycle.
Recovery credit requires a wild-battle faint followed by a full heal of
that Pokémon, once per Pokémon and cycle.

Crafting reads the server's crafted-item statistics. Legacy or custom mining,
fishing, trade and exploration definitions remain supported. The
optional `filters` object supports `pokemon_type` for `catch` and `defeat`,
`item` for `craft`, `block` for `mine`, and `biome` for `explore`. Use one
filter per mission.

## Build and tests

Run `gradle test build` with JDK 21. Gradle 8.14.3 was used for this release.
The remapped artifact is `build/libs/daily-quest-1.2.0.jar`.

## License

Daily Quest is distributed under the MIT License; see [LICENSE](LICENSE).
