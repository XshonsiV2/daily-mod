# Arquitectura de Daily Quest

- Fabric carga `CobbleverseChallenges` y `CobbleverseChallengesClient` desde `src/main`. `fabric.mod.json` declara ambos puntos de entrada.
- `ChallengeManager` controla ciclos, progreso y cobros en el hilo del servidor. `TrainerProgress` aplica niveles, bonos, rachas e hitos. El estado compartido guarda progreso, recibos de experiencia y cobros mediante `AtomicStateFile`.
- `ChallengeCatalogUpgrade` preserva las definiciones activas como instantáneas y mantiene las entradas personalizadas. La rotación que se aplicó al crear cada tablero forma parte de la instantánea. El respaldo local conserva el catálogo configurado antes de migrar.
- `ChallengeRotation` aplica las cuotas por dificultad a los candidatos de `ChallengeAvailability`. La disponibilidad consulta spawns, dimensiones, biomas y recetas cargados. Los catálogos personalizados pueden mantener la rotación por plazas.
- `ChallengeFilters` valida los filtros permitidos por cada acción. `CobblemonBridge` usa eventos tipados de Cobblemon 1.8.4F y `VanillaChallengeEvents` conserva las señales de fabricación y compatibilidad heredada.
- Las misiones compuestas guardan el avance de cada objetivo bajo su propia clave en el mismo estado de ciclo. El identificador principal recibe el número de objetivos completos. La experiencia y el cobro comprueban la misión completa.
- `ChallengeNetworking` sincroniza el estado del diario. Cada cobro comprueba en el servidor el ciclo activo, la disponibilidad, el avance y los recibos anteriores.
- `ChallengeScreen` y `ClientChallengeState` muestran dificultad, recompensas y avance por etapas. Las traducciones antiguas siguen disponibles para el historial y las misiones migradas.
