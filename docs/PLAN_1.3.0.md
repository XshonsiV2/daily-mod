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
- [ ] `pendiente` — Inspeccionar datos reales de aparición de Cobblemon 1.8.4 para seleccionar una especie natural por ciclo diario (sin legendarios ni míticos) y generar pistas reales de bioma y horario.
- [ ] `pendiente` — Crear configuración `pokemon_del_dia.json` (activado, premios base/medallas/racha configurables; archivo inválido avisa en log, usa defaults y no sobrescribe).
- [ ] `pendiente` — Implementar motor `PokemonOfTheDay.java`: 500 CD por captura, medallas por suma de IV (plata 110+: +250 CD, oro 135+: +1.000 CD; si luego capturas uno mejor, paga solo la diferencia), racha diaria (+100 CD por día consecutivo, máx. +500 CD), solo capturas (nunca intercambios ni crías), sin pagos duplicados (`MilestonePayout`).
- [ ] `pendiente` — Registrar capturas del Pokémon del Día en el Diario del Entrenador (`TrainerJournal.java` y `TrainerJournalView.java`).
- [ ] `pendiente` — Integrar tarjeta/panel del Pokémon del Día en la interfaz existente (con pista de bioma/horario, medalla actual, racha y progreso) y textos en `en_us.json` y `es_es.json`.
- [ ] `pendiente` — Pruebas JUnit de selección determinista sin legendarios/míticos, pistas reales de bioma/horario, subida de medalla pagando solo la diferencia, racha diaria con tope +500, bloqueo de intercambios/crías, cero pagos duplicados, `pokemon_del_dia.json` inválido y compatibilidad con guardados antiguos.
- [ ] `pendiente` — `gradle clean test build`, commit, push y CI en verde.

## Fase 3: Prueba Total (Un solo jugador)
- [ ] `pendiente` — Auto-auditoría de código (duplicaciones, pagos repetidos, fugas de estado entre mundos, paquetes falsos del cliente), corrección de hallazgos y pruebas nuevas.
- [ ] `pendiente` — `gradle clean test build` completo sin errores.
- [ ] `pendiente` — Cliente normal con mundo local: mundo nuevo y copias aisladas de mundos `1.2.0` y `1.4.2` (verificando respaldos y cero pérdida de datos).
- [ ] `pendiente` — Pausa, salir al menú y volver, y cambiar entre dos mundos locales: comprobar que ningún progreso, HUD, cofre, reto ni Pokémon del Día pasa de un mundo a otro.
- [ ] `pendiente` — Combates y capturas reales en mundo local para Retos Voluntarios (incluyendo salir en combate vs fuera de combate) y Pokémon del Día.
- [ ] `pendiente` — Cierre forzado del juego (`SIGKILL`) durante un cobro y comprobación de saldo y premios tras reiniciar.
- [ ] `pendiente` — Regresión visual completa (misiones, reclamos, cofre, diario, retos, Pokémon del Día, Códice, Crónicas, Ecos, HUD y tecla K) en `es_es` y `en_us` a escalas 2, 3 y 4 con capturas.
- [ ] `pendiente` — Documentar si cada archivo de configuración es por mundo o por instancia.
- [ ] `pendiente` — Solicitar al usuario la ruta de su instancia de Cobbleverse y probar sobre una copia aislada.
- [ ] `pendiente` — Revisión de logs sin errores del mod, commits de correcciones (si los hay), push y CI en verde.

## Fase 4: Preparar 1.3.0
- [ ] `pendiente` — Cambiar versión a `1.3.0` en `build.gradle`, `fabric.mod.json` y documentación.
- [ ] `pendiente` — Reescribir `CHANGELOG.md` con una sola entrada `1.3.0` respecto a `1.2.0` (indicando que `1.3.x` y `1.4.x` fueron números internos).
- [ ] `pendiente` — Actualizar `README.md`, `GUIA.md`, `docs/PROJECT_STATE.md` y `docs/TESTING.md`.
- [ ] `pendiente` — Redactar `docs/RELEASE_1.3.0.md` con novedades, requisitos, guía de actualización con respaldo, configuración (indicando por mundo vs por instancia), limitaciones conocidas y SHA-256 final.
- [ ] `pendiente` — Compilar `build/libs/daily-quest-1.3.0.jar`, re-ejecutar pruebas, commit, push y confirmar CI en verde.
- [ ] `pendiente` — Detenerse y entregar informe final (sin publicar hasta confirmación exacta `PUBLICA`).
