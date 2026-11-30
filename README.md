# Daily Quest

Daily Quest adds per-player daily and weekly Cobblemon challenges to Minecraft 1.21.1.
The catalog contains 900 challenges (675 daily and 225 weekly), with English and
Spanish translations and an illustrated quest journal.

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

- Press **K** (rebindable in Controls) to open the quest screen.
- Use `/challenges status` to inspect active cycles.
- Use `/challenges reload` as an operator to reload the world catalog.
- Claim rewards in the screen or with `/challenges claim <id>`.

Daily cycles reset at 17:00 UTC. Weekly cycles reset Monday at 17:00 UTC.
Reset times are UTC-based and do not depend on the host's local timezone or
daylight-saving changes.

The default catalog is copied to
`<world>/config/cobbleverse_challenges/catalog.json`. Per-player progress is
stored in `<world>/data/cobbleverse_challenges/state.json`.

When updating from 1.0, the world catalog receives the new missions and revised
bundled metadata. The server keeps custom definitions, progress, claims and
history. New objectives enter the rotation at the next reset for their period.

## Progress sources

Capture, evolution, egg collection, trade, healing, battle victories, and
opponent Pokémon knockouts are observed from Cobblemon events. Mining uses
Fabric's server-side block-break event. Crafting and fishing are derived from
vanilla player statistics; fishing progress is therefore limited to catches
that increment `Stats.FISH_CAUGHT`. Exploration means entering a new 4x4-chunk
area within a dimension during the active cycle.

Catalog objectives can include an optional `filters` object with one field.
Use `pokemon_type` for captures or wild knockouts, `block` for broken blocks,
`item` for crafted items, or `biome` for exploration. Pokémon types use names
such as `water`. Blocks, items and biomes use registry IDs such as
`minecraft:copper_ore`.

## Difficulty

Difficulty reflects active play time, setup, access and risk within the
mission's daily or weekly period. Easy covers short, accessible tasks. Normal
requires moderate preparation or a longer session. Hard covers sustained work,
less common targets or additional progression. Elite combines the highest time,
access or combat demands for its period. Existing reward amounts carry over.

Cobblemon's battle and healing flows still need in-game testing with the exact
server modpack. In particular, third-party fishing changes may not update the
vanilla fish statistic.

## Build and tests

Run `gradle clean test build` with JDK 21 and Gradle 8.11.1. The distributable
remapped mod is `build/libs/daily-quest-1.1.0.jar`.

## License

Daily Quest is distributed under the MIT License; see [LICENSE](LICENSE).
