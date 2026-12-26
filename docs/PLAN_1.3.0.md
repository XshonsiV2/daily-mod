# Plan de Desarrollo · Daily Quest 1.3.0 (Un solo jugador)

Rama de trabajo: `development/v1.3.0` (base `5968d6b`).
Estados posibles: `pendiente` | `hecha` | `bloqueada`.
Nota: El Tablón de Encargos fue eliminado del alcance de 1.3.0 (no existía código local previo).

---

## Fase 1: Retos Voluntarios
- [x] `hecha` — Crear configuración `retos.json` (premio por defecto `2.500 CD` por reto, semanal; archivo inválido avisa en log, usa defaults y no sobrescribe).
- [x] `hecha` — Implementar motor `VoluntaryChallenges.java` con persistencia en servidor local (1 reto activo por jugador, activar/abandonar borra avance, reinicio semanal sincronizado con semanales).
- [x] `hecha` — Reglas: **Cazador Clásico** (5 especies distintas, nv. 20+, solo `cobblemon:poke_ball`), **Victoria Limpia** (5 victorias seguidas sin bajas propias), **Monotipo** (5 victorias seguidas, tipo elegido al activar, mín. 3 Pokémon y todos de ese tipo).
- [x] `hecha` — Validación estricta: solo salvajes y NPC (nunca PvP), nivel máximo rival `>= maxNivelEquipo - 5`.
- [x] `hecha` — Rotura de racha en derrota, huida, rendición, desconexión o **salir del mundo en pleno combate**; salir sin combate NO rompe la racha.
- [x] `hecha` — Cobro duradero único por reto y semana (`MilestonePayout`), validación 100% servidor.
- [x] `hecha` — Conectar eventos en `CobblemonBridge.java`, `CobbleverseChallenges.java` y `ChallengeManager.java`.
- [x] `hecha` — Subpestaña de Retos dentro de las secciones actuales (sin pestaña principal nueva) con regla, avance, selector de tipo para Monotipo y premio.
- [x] `hecha` — Textos completos en `en_us.json` y `es_es.json`.
- [x] `hecha` — Pruebas JUnit de todas las reglas, anti-trampas, salir en combate vs salir fuera de combate, abandono, rotación semanal, `retos.json` inválido y carga de datos antiguos.
- [x] `hecha` — `gradle clean test build`, commit, push y CI en verde.

## Fase 2: Pokémon del Día
- [x] `hecha` — Inspeccionar datos reales de aparición de Cobblemon 1.8.4 para seleccionar una especie natural por ciclo diario (sin legendarios ni míticos) y generar pistas reales de bioma y horario.
- [x] `hecha` — Crear configuración `pokemon_del_dia.json` (activado, premios base/medallas/racha configurables; archivo inválido avisa en log, usa defaults y no sobrescribe).
- [x] `hecha` — Implementar motor `PokemonOfTheDay.java`: 500 CD por captura, medallas por suma de IV (plata 110+: +250 CD, oro 135+: +1.000 CD; si luego capturas uno mejor, paga solo la diferencia), racha diaria (+100 CD por día consecutivo, máx. +500 CD), solo capturas (nunca intercambios ni crías), sin pagos duplicados (`MilestonePayout`).
- [x] `hecha` — Registrar capturas del Pokémon del Día en el Diario del Entrenador (`TrainerJournal.java` y `TrainerJournalView.java`).
- [x] `hecha` — Integrar tarjeta/panel del Pokémon del Día en la interfaz existente (con pista de bioma/horario, medalla actual, racha y progreso) y textos en `en_us.json` y `es_es.json`.
- [x] `hecha` — Pruebas JUnit de selección determinista sin legendarios/míticos, pistas reales de bioma/horario, subida de medalla pagando solo la diferencia, racha diaria con tope +500, bloqueo de intercambios/crías, cero pagos duplicados, `pokemon_del_dia.json` inválido y compatibilidad con guardados antiguos.
- [x] `hecha` — `gradle clean test build`, commit, push y CI en verde.

## Fase 3: Prueba Total (Un solo jugador)
- [x] `hecha` — Auto-auditoría de código (duplicaciones, pagos repetidos, fugas de estado entre mundos, paquetes falsos del cliente, iluminación 3D de retratos `blockLight=13`), corrección de hallazgos y pruebas nuevas (`SinglePlayerIsolationAndAuditTest.java`).
- [x] `hecha` — `gradle clean test build` completo sin errores (`145 / 145` JUnit).
- [x] `hecha` — Cliente normal con mundo local: mundo nuevo (`WorldA`) y copias aisladas de mundos `1.2.0` (`Copy120`) y `1.4.2` (`Copy142`) con respaldos `state.pre-v2.json` y `catalog.pre-v7.json` y cero pérdida de datos.
- [x] `hecha` — Pausa (`GameMenuScreen`), salir al menú y volver, y cambiar entre dos mundos locales (`WorldA` → `WorldB`): cero fugas de progreso, HUD, cofre, retos, diario ni Pokémon del Día.
- [x] `hecha` — Combates y capturas reales en mundo local para Retos Voluntarios (Cazador Clásico +2.500 CD, Victoria Limpia conserva racha al salir fuera de combate y la rompe al salir en combate) y Pokémon del Día (500 + 250 + 750 = 1.500 CD solo diferencia, anotado en Diario).
- [x] `hecha` — Cierre forzado del juego (`SIGKILL` / `kill -9`) durante un cobro (`CrashWorld`): saldo exacto `0 → 2.500 CD` tras recuperar y `2.500 CD` tras reintento duplicado.
- [x] `hecha` — Regresión visual completa (72 capturas en `es_es` y `en_us` a escalas 2, 3 y 4 a 1920×1080: HUD, Principales, Diarias + Cofre, Pokémon del Día, Semanales, Retos, Progresión, Diario, Historial, Códice, Crónicas y Ecos) con 0 errores del mod.
- [x] `hecha` — Clasificación de configuración por mundo vs por instancia verificada en disco y código.
- [ ] `pendiente` — Solicitar al usuario la ruta de su instancia de Cobbleverse y probar sobre una copia aislada.
- [ ] `pendiente` — Revisión final tras prueba de copia de Cobbleverse y CI en verde antes de Fase 4.

## Fase 4: Preparar 1.3.0
- [x] `hecha` — Cambiar versión a `1.3.0` en `build.gradle`, `fabric.mod.json` y documentación.
- [x] `hecha` — Reescribir `CHANGELOG.md` con una sola entrada `1.3.0` respecto a `1.2.0` (indicando que `1.3.x` y `1.4.x` fueron números internos).
- [x] `hecha` — Actualizar `README.md`, `docs/GUIA.md`, `docs/PROJECT_STATE.md` y `docs/TESTING.md`.
- [x] `hecha` — Redactar `docs/RELEASE_1.3.0.md` con novedades, requisitos, guía de actualización con respaldo, configuración (indicando por mundo vs por instancia), limitaciones conocidas y SHA-256 final.
- [x] `hecha` — Compilar `build/libs/daily-quest-1.3.0.jar`, re-ejecutar pruebas (`153 / 153` JUnit), commit, push y confirmar CI en verde.
- [x] `hecha` — Detenerse y entregar informe final (sin fusionar en `main` ni publicar hasta confirmación exacta `PUBLICA`).

---

## Extensión 1.3.0: Circuito Maestro
- [x] `hecha` — **Fase 0**: base `fc92f0c` en `development/v1.3.0` verificada, 145 JUnit de referencia, catálogos protegidos verificados (`1.036` rotativas, `128` campaña, `294` Códice, `160` Crónicas, `20` Ecos, `539` PNG base, sin Tablón); perfil Cobbleverse no encontrado inequívocamente en Modrinth App (dejado pendiente).
- [x] `hecha` — **Fase 1**: 8 iconos pixel art 16×16 creados con PixelArt MCP (`textures/gui/circuit/`), `CobblemonBattleTranslator.KoAnalysis.finisherPnx` verificado (individuales, dobles, cambios y rechazo de KO pasivo), identidad real UUID verificada en Cobblemon 1.8.4 (escaneo → captura → evolución `pikachu`→`raichu` → rematador), final mixta jugable y persistente.
- [x] `hecha` — **Fase 2**: motor `MasterCircuit.java` completo con las 8 líneas, 4 finales (`Pareja de hábitat`, `Tras la pista`, `Relevo`, `De desconocido a campeón`), borde dorado 9/9 (antes y después de ganar), 3 plantillas revisadas sin repetición consecutiva, variante de bioma único y 0 CD / 0 XP.
- [x] `hecha` — **Fase 3**: `MasterCircuitView.java` en `Semanales → Circuito`, línea fijada en `QuestHud` con **P**, **Álbum del Circuito Maestro** en `TrainerJournalView` (4 cintas, título, filtros y postal destacada dinámica), `circuito.json` por mundo, traducciones completas `es_es`/`en_us` y persistencia atómica integrada.
- [x] `hecha` — **Fase 4**: `153 / 153` pruebas JUnit (`MasterCircuitTest` + `AtlasPixelGridTest`), `28/28` comprobaciones en vivo en cliente normal + `24` capturas `1920×1080` a escalas 2, 3 y 4 (`es_es` y `en_us`) + regresión `31/31` + migraciones `Copy120` y `Copy142`, documentación actualizada y push a `development/v1.3.0` con CI en verde.
