# Arquitectura de Daily Quest

## 1.3.1 · Estado y presentación

`QuestTheme` centraliza el color del diario y del HUD. La textura de la carcasa procede de Cobblemon. La selección de pestaña dura una sesión. El cliente interpreta el indicador `pending` de la instantánea enviada por el servidor. La clave para una misión permanente incluye su ID y para una rotativa incluye también periodo y ciclo.

`Campaign.Progress` reutiliza la lista de misiones activas hasta que cambia el conjunto de definiciones o el número de completadas. La recarga invalida la caché. El servidor recalcula etapas ya satisfechas al leer progreso anterior, agrupa sincronizaciones por jugador y programa la siguiente comprobación de rotación para las 17:00 UTC. El lunes cambia también la semana. Al parar se guarda el estado antes de liberar las referencias a los jugadores.

## Premios de nivel del entrenador

En `config/cobbleverse_challenges/progression.json` dentro del mundo, cada entrada de `milestones` acepta un nivel, un importe y hasta cuatro objetos distintos.

```json
{"level": 3, "cobbleDollars": 5000, "items": [{"item": "cobblemon:great_ball", "count": 10}, {"item": "cobblemon:exp_candy_s", "count": 5}]}
```

Los seis hitos predeterminados anteriores se actualizan a diez. Las listas personalizadas conservan sus niveles y premios, y el formato anterior de un objeto se convierte al nuevo. El servidor conserva la lista de niveles ya cobrados y guarda cada nueva reserva antes de entregar dinero y objetos.

- Fabric carga `CobbleverseChallenges` y `CobbleverseChallengesClient` desde `src/main`. `fabric.mod.json` declara ambos puntos de entrada.
- `ChallengeManager` controla ciclos, progreso y cobros en el hilo del servidor. `TrainerProgress` aplica niveles, bonos, rachas e hitos. El estado compartido guarda progreso, recibos de experiencia y cobros mediante `AtomicStateFile`.
- `ChallengeCatalogUpgrade` preserva las definiciones activas como instantáneas y mantiene las entradas personalizadas. La rotación que se aplicó al crear cada tablero forma parte de la instantánea. El respaldo local conserva el catálogo configurado antes de migrar.
- `ChallengeRotation` aplica las cuotas por dificultad a los candidatos de `ChallengeAvailability`. La disponibilidad consulta spawns, dimensiones, biomas y recetas cargados. Los catálogos personalizados pueden mantener la rotación por plazas.
- `ChallengeFilters` valida los filtros permitidos por cada acción. `CobblemonBridge` usa eventos tipados de Cobblemon 1.8.4F y `VanillaChallengeEvents` conserva las señales de fabricación y compatibilidad heredada.
- Las misiones compuestas guardan el avance de cada objetivo bajo su propia clave en el mismo estado de ciclo. El identificador principal recibe el número de objetivos completos. La experiencia y el cobro comprueban la misión completa.
- `ChallengeNetworking` sincroniza el estado del diario. Cada cobro comprueba en el servidor el ciclo activo, la disponibilidad, el avance y los recibos anteriores.
- `ChallengeScreen` y `ClientChallengeState` muestran dificultad, recompensas y avance por etapas. Las traducciones antiguas siguen disponibles para el historial y las misiones migradas.
