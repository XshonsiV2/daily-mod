# Propuesta de Retos Voluntarios con Reglas (Investigación)

> Documento de investigación técnica sobre la viabilidad de **retos voluntarios con reglas** en Daily Quest sobre **Minecraft 1.21.1 + Fabric + Cobblemon 1.8.4**. Solo análisis y diseño; no incluye código.

---

## 1. Base verificada en el código actual y en Cobblemon 1.8.4

### 1.1 Qué ya registra Daily Quest
- **`CobblemonBridge.java`** suscribe en `CobblemonEvents`:
  - Captura y exploración: `POKEMON_CAPTURED` (especie, nivel, variocolor, legendario, bioma, **tipo de Poké Ball**, tipos), `POKEMON_SCANNED`, `FOSSIL_REVIVED`, `POKEMON_GAINED`.
  - Evolución, crianza e intercambio: `EVOLUTION_COMPLETE`, `COLLECT_EGG`, `HATCH_EGG_POST`, `TRADE_EVENT_POST`.
  - Combate y entrenamiento: `BATTLE_VICTORY`, `BATTLE_FAINTED`, `EXPERIENCE_GAINED_EVENT_POST` (filtrando `BattleExperienceSource` y `!source.getBattle().isPvP()`), `POKEMON_HEALED`.
  - Recolección: `APRICORN_HARVESTED`, `BERRY_HARVEST`.
- **`CobblemonBattleTranslator.java`** ya clasifica victorias y derrotas (`PLAYER_WIN_WILD`, `PLAYER_WIN_NPC`, `PLAYER_DEFEAT`, ignorando PvP) y analiza `PokemonBattle.getShowdownMessages()` para cambios (`|switch|`, `|drag|`), turnos (`|turn|`), movimientos (`|move|`), eficacia (`|-supereffective|`, `|-resisted|`, `|-immune|`) y KOs pasivos (`|-damage|...0 fnt|[from]`, `|faint|`).
- **`ChronicleManager.java` / `ChronicleFinaleEngine.java`** ya implementan pruebas con equipo fijado por UUID y reinicio de racha al perder.
- **`VanillaChallengeEvents.java` y `ChallengeManager.java`** ya controlan `ServerPlayConnectionEvents.JOIN`, `onDisconnect(UUID)`, minería, pesca, fabricación y exploración por regiones.

### 1.2 Eventos y datos relevantes disponibles en Cobblemon 1.8.4 (`cobblemon-1.8.4F.jar`)
Verificados directamente sobre las clases compiladas de Cobblemon 1.8.4:
- **Inicio y cierre de combate:**
  - `CobblemonEvents.BATTLE_STARTED_POST` (`BattleStartedEvent.Post`) → `PokemonBattle` (`getBattleId()`, `isPvW()`, `isPvP()`, `isPvN()`, `getTurn()`, `getFormat()`, `getActors()`, `getShowdownMessages()`).
  - `CobblemonEvents.BATTLE_VICTORY` (`BattleVictoryEvent`) → `getWinners()`, `getLosers()`, `getWasWildCapture()`.
  - `CobblemonEvents.BATTLE_FAINTED` (`BattleFaintedEvent`) → `getKilled()` (`BattlePokemon`), `getBattle()`, `getPnx()`.
  - `CobblemonEvents.BATTLE_FLED` (`BattleFledEvent`) → `getPlayer()` (`PlayerBattleActor`), `getBattle()`.
  - `CobblemonEvents.BATTLE_ENDED` (`BattleEndedEvent`) → `getResult()` (`BattleEndResult`: `VICTORY`, `CAPTURE`, `FORFEIT`, `FLED`, `STOPPED`), `getForfeitedBy()`, `getWasFled()`, `getWasForfeit()`, `getWasStopped()`.
- **Estado del actor y del Pokémon en combate:**
  - `BattleActor`: `getType()` (`PLAYER`, `WILD`, `NPC`), `getPokemonList()`, `getActivePokemon()`, `getItemsUsed()` (`List<BagItem>`), `getShowdownId()`.
  - `BattlePokemon`: `getOriginalPokemon()`, `getEffectedPokemon()`, `getUuid()`, `getHealth()`, `getMaxHealth()`, `getFacedOpponents()`.
  - `Pokemon`: `getSpecies()`, `getLevel()`, `getTypes()`, `getShiny()`, `isLegendary()`, `isMythical()`, `getHeldItem$common()`, `getCaughtBall()`, `getOriginalTrainer()`, `isFainted()`.
- **Interacciones y progresión fuera de combate:**
  - `CobblemonEvents.POKEMON_CAPTURED` (`PokemonCapturedEvent`) → `getPokemon()`, `getPlayer()`, `getPokeBallEntity().getPokeBall().getName()`.
  - `CobblemonEvents.EXPERIENCE_GAINED_EVENT_POST` (`ExperienceGainedEvent.Post`) → `getSource()`, `getPokemon()`, `getPreviousLevel()`, `getCurrentLevel()`.
  - `CobblemonEvents.EXPERIENCE_CANDY_USE_POST` (`ExperienceCandyUseEvent.Post`) → `getPlayer()`, `getPokemon()`, `getItem()`.
  - `CobblemonEvents.HELD_ITEM_POST` (`HeldItemEvent.Post`), `CobblemonEvents.TRADE_EVENT_POST` (`TradeEvent.Post`), `CobblemonEvents.MEGA_EVOLUTION` / `TERASTALLIZATION` / `ZPOWER_USED`.

### 1.3 Vacíos técnicos detectados en Cobblemon 1.8.4
1. **No existe evento de movimiento `PC ↔ Equipo` en `CobblemonEvents`:** `PlayerPartyStore.swap(...)` y `set(...)` no emiten un observable público. Por tanto, cualquier regla sobre composición de equipo debe validarse al entrar y terminar cada combate (`actor.getPokemonList()`) o mediante inscripción explícita de UUIDs, nunca asumiendo vigilancia continua del PC.
2. **`HealingSource` es una interfaz marcadora vacía:** `PokemonHealedEvent.getSource()` no ofrece un enumerado estándar para distinguir de forma portable entre máquina de curación, pociones fuera de combate, curación al dormir o bloques de otros mods.
3. **PvP no distingue combates genuinos de pactados:** `BattleVictoryEvent` expone `isPvP()` y los actores, pero no puede detectar si un amigo se rinde o entra con equipo de nivel 1. Todo reto con reglas debe excluir `isPvP()`.
4. **Desconexión / *combat-log*:** desconectarse en medio de un combate cierra la batalla con `BattleEndedEvent` (`STOPPED` o `FORFEIT`) y `ServerPlayConnectionEvents.DISCONNECT`. Si el jugador tiene un `battleId` activo, el servidor debe contar la desconexión o huida como rotura de racha.

---

## 2. Propuesta: 6 retos voluntarios comprobables de forma fiable

Todos los retos serían **opcionales (activación voluntaria por jugador)**, evaluados 100 % en el servidor, sin modificar estadísticas ni bloquear mecánicas base de Cobblemon.

### Reto 1: Racha Monotipo
- **Regla:** Ganar `N` combates seguidos (salvajes o entrenadores NPC, p. ej. 5 o 10) llevando un equipo completo donde **todos** los Pokémon del jugador compartan un mismo tipo elemental elegido al iniciar el reto (y frente a rivales con nivel mínimo `>= maxNivelEquipo - 5`).
- **Cómo se comprueba:**
  - `CobblemonEvents.BATTLE_STARTED_POST` (`BattleStartedEvent.Post`): validar `!battle.isPvP()`, comprobar que todos los `BattlePokemon` en `battle.getActor(player).getPokemonList()` contienen el tipo elegido en `getOriginalPokemon().getTypes()` y registrar `battleId` y nivel máximo del equipo.
  - `CobblemonEvents.BATTLE_VICTORY` (`BattleVictoryEvent`): reutilizar `CobblemonBattleTranslator.classifyBattleVictory(...)` (solo `PLAYER_WIN_WILD` / `PLAYER_WIN_NPC`, excluyendo `wasWildCapture`); confirmar el nivel del rival derrotado y volver a comprobar los tipos del actor. En `PLAYER_DEFEAT`, reiniciar racha.
  - `CobblemonEvents.BATTLE_FLED` y `CobblemonEvents.BATTLE_ENDED` (`FORFEIT`/`STOPPED`) + `ChallengeManager.onDisconnect(UUID)` con combate activo: reiniciar racha.
- **Cómo se podría hacer trampa y mitigación:**
  - *Cambios de equipo en el PC:* irrelevantes si se valida todo `actor.getPokemonList()` (los hasta 6 huecos) al inicio y fin de cada combate; opcionalmente exigir ≥ 3 especies distintas para evitar 1 solo Pokémon repetido.
  - *Combates amañados con amigos:* bloqueados excluyendo `battle.isPvP()`.
  - *Farmear salvajes de nivel 2:* bloqueado exigiendo `nivelRival >= maxNivelEquipo - 5` (o solo `isPvN()` si hay entrenadores NPC).
  - *Desconexión/huida antes de perder:* bloqueada tratando `FLED`, `FORFEIT`, `STOPPED` y `DISCONNECT` en batalla como reinicio.
- **Esfuerzo estimado:** **Bajo-Medio (2–3 días)** — reaprovecha `CobblemonBridge` y `CobblemonBattleTranslator`.

### Reto 2: Victoria Limpia (Sin Bajas)
- **Regla:** Ganar `N` combates consecutivos (salvajes con nivel mínimo o NPC) sin que ningún Pokémon del jugador caiga debilitado (`0` KOs propios) y sin huir.
- **Cómo se comprueba:**
  - `CobblemonEvents.BATTLE_STARTED_POST`: registrar `battleId` activo y verificar que el rival entra con salud completa (`opp.getHealth() == opp.getMaxHealth()`).
  - `CobblemonEvents.BATTLE_FAINTED` (`BattleFaintedEvent`): si `event.getKilled().getActor()` pertenece al jugador, marcar el combate como fallido y reiniciar la racha.
  - `CobblemonEvents.BATTLE_VICTORY`: verificar que ningún miembro de `actor.getPokemonList()` está debilitado (`getHealth() > 0 && !getOriginalPokemon().isFainted()`) y que el nivel rival cumple el mínimo.
  - `CobblemonEvents.BATTLE_FLED`, `BATTLE_ENDED` (`FORFEIT`/`STOPPED`) y `DISCONNECT` en combate activo: reinician racha.
- **Cómo se podría hacer trampa y mitigación:**
  - *Desconectarse cuando un Pokémon queda a 1 PS:* mitigado cerrando la racha al detectar `DISCONNECT` / `STOPPED` / `FORFEIT` con `battleId` activo.
  - *Revivir al Pokémon debilitado en mitad del combate:* mitigado escuchando `BATTLE_FAINTED` en tiempo real (aunque luego se use Revivir, la baja ya quedó registrada).
  - *Combates amañados o rivales triviales:* excluir `isPvP()` y exigir `nivelRival >= maxNivelEquipo - 5`.
- **Esfuerzo estimado:** **Bajo (1–2 días)**.

### Reto 3: Sin Objetos en Combate (Austeridad)
- **Regla:** Ganar `N` combates seguidos (PvW/PvN con nivel mínimo) sin usar ningún objeto de mochila en batalla y sin llevar objetos equipados (*held items*) en ningún Pokémon del equipo.
- **Cómo se comprueba:**
  - `CobblemonEvents.BATTLE_STARTED_POST`: comprobar `bp.getOriginalPokemon().getHeldItem$common().isEmpty()` en todos los miembros de `actor.getPokemonList()`.
  - `CobblemonEvents.BATTLE_VICTORY`: comprobar `actor.getItemsUsed().isEmpty()` y que el log de Showdown (`battle.getShowdownMessages()`) no registre consumo de objeto equipado del lado del jugador (`|-enditem|<side>`), además de `!battle.isPvP()` y nivel rival mínimo.
  - `CobblemonEvents.BATTLE_FLED`, `BATTLE_ENDED` (`FORFEIT`/`STOPPED`) y `DISCONNECT` en combate activo: reinician racha.
- **Cómo se podría hacer trampa y mitigación:**
  - *Equipar un objeto solo en el Pokémon de reserva:* bloqueado validando los 6 huecos en `BATTLE_STARTED_POST`.
  - *Curar fuera de combate:* no es trampa si la regla se formula honestamente como *"sin objetos durante el combate"* (ver sección 3 sobre curación global).
  - *PvP amañado o desconexión:* excluir `isPvP()` y penalizar `FORFEIT`/`STOPPED`/`DISCONNECT`.
- **Esfuerzo estimado:** **Bajo (1–2 días)**.

### Reto 4: Duelo en Desventaja de Nivel (*Underdog*)
- **Regla:** Ganar `N` combates (PvW o PvN) donde el nivel **máximo** de todo el equipo del jugador sea al menos `K` niveles inferior (p. ej. 5 niveles menos) al nivel máximo del bando rival, entrando el rival con PS al 100 %.
- **Cómo se comprueba:**
  - `CobblemonEvents.BATTLE_STARTED_POST`: guardar `playerMaxLevel` (máximo de `getOriginalPokemon().getLevel()` sobre todo `actor.getPokemonList()`) y `opponentMaxLevel` (comprobando `opp.getHealth() == opp.getMaxHealth()` para todo rival), verificando `playerMaxLevel + K <= opponentMaxLevel`.
  - `CobblemonEvents.BATTLE_VICTORY`: validar victoria real (`!battle.isPvP()`, `!wasWildCapture`) asociada a ese `battleId` calificado.
- **Cómo se podría hacer trampa y mitigación:**
  - *Llevar un nivel 100 escondido en el equipo y sacar solo uno nivel 15:* bloqueado calculando `playerMaxLevel` sobre **todo** `actor.getPokemonList()`.
  - *Que un amigo debilite al salvaje antes para rematarlo con nivel bajo:* mitigado exigiendo `opp.getHealth() == opp.getMaxHealth()` (y sin estado alterado previo `opp.getOriginalPokemon().getStatus() == null`) al iniciar la batalla.
  - *Combates PvP amañados:* excluidos (`!battle.isPvP()`).
  - *Subir de nivel durante la batalla y romper la cuenta:* al fijar `playerMaxLevel` en `BATTLE_STARTED_POST`, el nivel ganado por experiencia al vencer no produce falsos negativos.
- **Esfuerzo estimado:** **Bajo-Medio (2 días)**.

### Reto 5: Cazador Clásico (Solo Poké Ball básica)
- **Regla:** Capturar `N` especies distintas (con nivel mínimo, p. ej. ≥ 20, o de una familia/tipo concreto) usando únicamente `cobblemon:poke_ball` estándar.
- **Cómo se comprueba:**
  - `CobblemonEvents.POKEMON_CAPTURED` (`PokemonCapturedEvent`): leer `event.getPokeBallEntity().getPokeBall().getName().toString().equals("cobblemon:poke_ball")` (ya extraído en `CobblemonBridge.onCaptured`), `pokemon.getLevel() >= minLevel`, y registrar `species` en un conjunto de especies únicas del reto (deduplicado por `pokemon.getUuid()`).
- **Cómo se podría hacer trampa y mitigación:**
  - *Intercambiar o recibir Pokémon ya atrapados en Poké Ball:* bloqueado porque solo cuenta `POKEMON_CAPTURED` (nunca `TRADE_EVENT_POST` ni `POKEMON_GAINED`).
  - *Liberar y recapturar siempre la misma especie débil:* bloqueado exigiendo especies distintas (`Set<String>`) y nivel mínimo.
  - *Ayuda de otro jugador debilitando al salvaje antes de lanzar la Ball:* parcialmente mitigable si además se exige captura en combate propio (`BATTLE_VICTORY` con `wasWildCapture == true` y `battle.getPlayers().size() == 1`), aunque dejarlo abierto a captura directa es aceptable si la regla declara explícitamente *"capturar con Poké Ball estándar"*.
- **Esfuerzo estimado:** **Muy Bajo (1 día)** — prácticamente toda la captura de hechos ya existe en `CobblemonBridge.captureTargets(...)`.

### Reto 6: Entrenamiento Purista (Equipo Fijo sin Caramelos)
- **Regla:** Inscribir un equipo de `1–6` Pokémon (por UUID) y subir un total de `X` niveles (o ganar `N` combates) usando únicamente experiencia de combates reales PvW/PvN, sin caramelos de experiencia ni intercambios.
- **Cómo se comprueba:**
  - Al inscribirse: el servidor guarda los UUIDs actuales de `Cobblemon.INSTANCE.getStorage().getParty(player)`.
  - `CobblemonEvents.EXPERIENCE_GAINED_EVENT_POST`: sumar `currentLevel - previousLevel` solo cuando `event.getSource() instanceof BattleExperienceSource src && !src.getBattle().isPvP()` y el UUID del Pokémon pertenezca al conjunto inscrito.
  - `CobblemonEvents.BATTLE_STARTED_POST`: exigir que todos los `BattlePokemon` del actor pertenezcan al equipo inscrito (evita "carrear" con un nivel 100 externo usando Repartir Exp).
  - `CobblemonEvents.EXPERIENCE_CANDY_USE_POST` (`ExperienceCandyUseEvent.Post`) y `CobblemonEvents.TRADE_EVENT_POST`: si involucran un UUID inscrito, anulan o fallan el reto.
- **Cómo se podría hacer trampa y mitigación:**
  - *Usar un nivel 100 fuera del equipo inscrito para dar Exp. Compartida:* bloqueado comprobando en `BATTLE_STARTED_POST` que todo el equipo participante está dentro de los UUIDs inscritos.
  - *Pasar el Pokémon a un amigo para que le dé Caramelos Raros y devolverlo:* detectado y anulado en `TRADE_EVENT_POST`.
  - *Subir niveles en PvP pactado:* bloqueado por `!src.getBattle().isPvP()`.
  - *Desconexión:* el progreso persiste en `state.json` por jugador; desconectarse en combate no otorga experiencia.
- **Esfuerzo estimado:** **Medio (3–4 días)**.

---

## 3. Retos descartados (no comprobables de forma fiable)

| Reto descartado | Motivo técnico (evidencia en Cobblemon 1.8.4) |
|---|---|
| **Nuzlocke clásico ("1 captura por ruta/bioma + muerte permanente")** | Minecraft no tiene rutas discretas (cruzar 2 bloques cambia de bioma y rompe la semántica de "primer encuentro"). `CobblemonEvents` no expone un evento `PC ↔ Party` ni un bloqueo de muerte permanente: el jugador puede guardar debilitados en el PC, revivirlos o cambiarlos sin que el servidor pueda impedirlo sin borrar/secuestrar Pokémon (riesgoso e invasivo). |
| **Sin curar nunca / Sin Centro Pokémon global** | `PokemonHealedEvent` expone `HealingSource`, pero es una interfaz marcadora vacía sin clasificación fiable. La regeneración pasiva (`PlayerPartyStore.onSecondPassed`), dormir en cama, bloques de otros mods y curaciones de PC en algunos modpacks generarían falsos positivos o lagunas imposibles de cerrar de forma portable. |
| **Rachas o retos de combate PvP** | `BattleVictoryEvent` indica `isPvP()` y los UUIDs de actores, pero el servidor no puede distinguir un duelo competitivo de dos amigos pactando rendiciones o llevando equipos de nivel 1. |
| **Capturar a la primera Ball sin fallar ningún lanzamiento** | `CobblemonEvents.THROWN_POKEBALL_HIT` solo se dispara cuando la Poké Ball impacta a un Pokémon, no cuando falla al suelo o al aire; tampoco hay un vínculo duradero por encuentro que impida alejarse y reintentar con otro salvaje cercano. |

---

## 4. Resumen comparativo y orden recomendado si se implementan

| Prioridad | Reto | Eventos principales | Riesgo de trampa residual | Esfuerzo |
|---|---|---|---|---|
| 1 | **Cazador Clásico (solo Poké Ball)** | `POKEMON_CAPTURED` | Muy bajo | ~1 día |
| 2 | **Victoria Limpia (sin bajas)** | `BATTLE_STARTED_POST`, `BATTLE_FAINTED`, `BATTLE_VICTORY`, `BATTLE_FLED`, `BATTLE_ENDED` | Muy bajo | 1–2 días |
| 3 | **Sin Objetos en Combate** | `BATTLE_STARTED_POST`, `BATTLE_VICTORY`, `BATTLE_ENDED` | Muy bajo | 1–2 días |
| 4 | **Duelo en Desventaja de Nivel** | `BATTLE_STARTED_POST`, `BATTLE_VICTORY` | Bajo | ~2 días |
| 5 | **Racha Monotipo** | `BATTLE_STARTED_POST`, `BATTLE_VICTORY`, `BATTLE_FLED`, `BATTLE_ENDED` | Bajo | 2–3 días |
| 6 | **Entrenamiento Purista (equipo fijo)** | `EXPERIENCE_GAINED_EVENT_POST`, `EXPERIENCE_CANDY_USE_POST`, `TRADE_EVENT_POST`, `BATTLE_STARTED_POST` | Bajo | 3–4 días |

**Recomendación arquitectónica:** implementar primero un pequeño motor común de "reto activo por jugador" (máximo 1 reto activo a la vez, abandono voluntario sin penalización, persistido en `state.json`, con cierre automático de racha ante `BATTLE_FLED`, `BATTLE_ENDED` `FORFEIT`/`STOPPED` y `onDisconnect` en combate) y lanzar inicialmente los 3–4 retos de menor esfuerzo y mayor claridad (Cazador Clásico, Victoria Limpia, Sin Objetos y Monotipo).
