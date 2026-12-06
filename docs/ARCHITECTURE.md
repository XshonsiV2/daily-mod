# Arquitectura de Daily Quest

- Fabric carga `CobbleverseChallenges` y `CobbleverseChallengesClient` desde `src/main`. `fabric.mod.json` declara ambos puntos de entrada.
- `ChallengeManager` controla los ciclos, el progreso y los cobros en el hilo del servidor. `TrainerProgress` aplica la curva de niveles, los bonos por ciclo, las rachas y los hitos. El progreso, los recibos de experiencia y los cobros se guardan en un mismo archivo mediante `AtomicStateFile`.
- `ChallengeCatalogUpgrade` elimina coincidencias exactas con los catálogos antiguos y mantiene entradas editadas y campos adicionales. El servidor guarda las definiciones activas antes de cambiar el catálogo para restaurarlas también tras reiniciar. El respaldo local conserva el catálogo previo.
- `CobblemonBridge` usa eventos tipados de Cobblemon 1.8.4. `VanillaChallengeEvents` conserva las estadísticas de fabricación y las señales de misiones heredadas. Los objetivos por especie, hábitat o Pokémon guardan sus claves únicas por misión y ciclo.
- `ChallengeNetworking` comunica el estado al diario. El cliente envía el identificador y el ciclo de la misión o el nivel del hito. El servidor comprueba disponibilidad, progreso y cobro previo. Un paquete de un ciclo vencido no puede cobrar en el siguiente.
- `ChallengeScreen` y `ClientChallengeState` muestran el diario y la progresión del entrenador. Las traducciones antiguas siguen empaquetadas para el historial y los ciclos migrados.
- Las pruebas unitarias viven en `src/test`.
