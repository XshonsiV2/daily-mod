# Estado de Daily Quest

## 1.3.0 · The Living Atlas (rama `development/v1.3.0`)

La rama `development/v1.3.0` prepara el lanzamiento público **Daily Quest 1.3.0** (para un solo jugador en Minecraft `1.21.1` con Fabric, Cobblemon `1.8.4` y CobbleDollars `2.0.0 Beta 6.1`), unificando todas las mejoras internas de `1.3.x` / `1.4.x` junto con el **Cofre del Día**, **Diario del Entrenador**, **Retos Voluntarios**, **Pokémon del Día**, configuración persistente del **HUD** y aislamiento completo entre mundos locales.

### Contenido activo en 1.3.0
- **Catálogo rotativo (`catalog.json`, v7)**: `1.036` misiones (`774` diarias y `262` semanales), conservando íntegras las `800` misiones de 1.2.0 y los `42` colores originales en `QuestTheme.java`.
- **Campaña permanente (`campaign.json`, v3)**: `128` misiones en `24` capítulos (`56` de Historia en `8` capítulos + `72` Especiales en `16` capítulos).
- **Códice Legendario (`atlas.json`)**: `294` misiones (`35` variocolor) en `10` regiones y `67` requisitos de acceso.
- **Crónicas Regionales (`chronicles.json`)**: `160` crónicas (`100` investigaciones, `20` expediciones, `10` finales regionales y `30` secretas), `342` etapas exactas y `96.200 CD` en recompensas.
- **Ecos del Atlas (`echoes_catalog.json`)**: `20` ecos, `15` expediciones, `10` misterios regionales, `10` puzles, `6` capítulos de historia, `7` especialidades, `8` rangos, `20` reliquias (`4` colecciones) y `10` personalizaciones.
- **Cofre del Día (`daily_chest.json`)**: 1 cofre por ciclo diario al reclamar `required_claims` diarias (por defecto `5`, rango `1..10`), tabla ponderada modesta y entrega duradera ante inventario lleno.
- **Pokémon del Día (`pokemon_del_dia.json`)**: 1 especie natural diaria desde `CobblemonSpawnPools.WORLD_SPAWN_POOL` (sin legendarios ni míticos), pistas reales de bioma y horario, `500 CD` base, medallas IV Plata (`110+`, `+250 CD`) y Oro (`135+`, `+1.000 CD`, solo diferencia), racha diaria (`+100 CD/día`, máx. `+500 CD`), solo capturas, anotado en el Diario.
- **Retos Voluntarios (`retos.json`)**: 1 reto activo a la vez (`Cazador Clásico`, `Victoria Limpia`, `Monotipo`), `2.500 CD` semanal por reto, solo salvajes y NPC, nivel rival `>= máx. equipo - 5`, rotura de racha al perder/huir/rendirse/desconectarse/salir del mundo en combate (salir sin combate la conserva).
- **Diario del Entrenador**: hitos de primera captura, primer variocolor y primer legendario, totales, mejor racha e historial de Pokémon del Día, con respaldo automático `state.pre-v2.json`.
- **HUD configurable (`client.json`)**: visibilidad y esquina persistentes por instancia.
- **Recursos gráficos embebidos**: `539` PNG y `1.458` entradas en `atlas/icons.json` integrados dentro del JAR, con alineación a píxel físico (`AtlasPixelGrid`), detección de tamaño nativo (`AtlasIcons.nativeTexSide()`) e iluminación corregida para retratos 3D de Cobblemon (`blockLight = 13`).

### Estado de verificación
- **Pruebas JUnit puras**: `145 / 145` superadas (sin GameTests).
- **Pruebas en cliente normal con mundos locales**: jugabilidad completa, pausa, salir y volver, aislamiento entre dos mundos (`WorldA` → `WorldB`), cierre forzado (`SIGKILL`) durante cobro, actualización de copias de mundos `1.2.0` y `1.4.2`, y `72` capturas de regresión visual en `es_es` y `en_us` a escalas 2, 3 y 4 con `0` errores del mod.
- **Pendiente de prueba**: prueba sobre copia de la instancia Cobbleverse del usuario (pendiente de recibir la ruta). Ver detalle completo en [TESTING.md](TESTING.md).

## Entorno y repositorio

- Repositorio oficial: `XshonsiV2/daily-mod` (`development/v1.3.0` en preparación; `main` sin fusionar hasta autorización `PUBLICA`).
- Dependencias: Minecraft `1.21.1`, Yarn `1.21.1+build.3`, Java `21`, Loom `1.9.2`, Fabric Loader `>=0.17.2` (probado con `0.20.1`), Fabric API `>=0.116.6+1.21.1` (`0.116.18+1.21.1`), Cobblemon `>=1.8.4+1.21.1` y CobbleDollars `>=2.0.0+Beta-5.1+1.21.1` (`Beta-6.1+1.21.1`).
- Compilación con Gradle `8.14.3` (sin Gradle Wrapper).
