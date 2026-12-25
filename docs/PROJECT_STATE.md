# Estado de Daily Quest

## 1.4.2 en `main` (`4f1b9e5`)

La rama principal `main` de `XshonsiV2/daily-mod` unifica la revisión artística del Atlas (`591404e`) con todas las correcciones de lógica, sincronización, traducciones y renderizado de 1.4.2 (`4c20487` → `de6e7a8` → `562e59c` → `4f1b9e5`). El artefacto compilado es `build/libs/daily-quest-1.4.2.jar` (`SHA-256: 4beedf4260271f9e43a337433364662f482092b7ffbda3b9a191595063c49d19`).

### Contenido activo en `main`
- **Catálogo rotativo (`catalog.json`, v7)**: `1.036` misiones (`774` diarias y `262` semanales), conservando íntegras las `800` misiones de 1.2.0 y los `42` colores originales en `QuestTheme.java`.
- **Campaña permanente (`campaign.json`, v3)**: `128` misiones en `24` capítulos (`56` de Historia en `8` capítulos + `72` Especiales en `16` capítulos).
- **Códice Legendario (`atlas.json`)**: `294` misiones (`35` variocolor) en `10` regiones y `67` requisitos de acceso.
- **Crónicas Regionales (`chronicles.json`)**: `160` crónicas (`100` investigaciones, `20` expediciones, `10` finales regionales y `30` secretas), `342` etapas exactas y `96.200 CD` en recompensas.
- **Ecos del Atlas (`echoes_catalog.json`)**: `20` ecos, `15` expediciones, `10` misterios regionales, `10` puzles, `6` capítulos de historia, `7` especialidades, `8` rangos, `20` reliquias (`4` colecciones) y `10` personalizaciones.
- **Recursos gráficos embebidos**: `539` PNG y `1.458` entradas en `atlas/icons.json` integrados directamente dentro del JAR (sin dependencia de `cobblemon_quests` ni resource pack externo), con alineación a píxel físico (`AtlasPixelGrid` + `AtlasIcons.drawPixelAligned`) y detección de tamaño nativo para todas las texturas cuadradas (`AtlasIcons.nativeTexSide()`).

### Estado de verificación y revisión abierta
- **Pruebas**: `111 / 111` pruebas JUnit puras en `4f1b9e5` (sin GameTests), servidor dedicado en mundo nuevo (`Prueba A`) y migración real `1.2.0 → 1.4.2` con reclamo único y reconexión (`Prueba B`) superadas, y revisión visual en escalas GUI 2, 3 y 4 (`Prueba C`, 27 capturas) con observaciones menores de recorte de texto. Consulta el detalle exacto y lo marcado como `NO PROBADO` en [pruebas](TESTING.md).
- **Revisión artística**: aunque los 539 recursos del paquete están integrados y validados técnicamente, la revisión artística general sigue marcada como abierta para futuros refinamientos de anatomía, objetos y rutas secundarias.

## Entorno y repositorio

- Repositorio oficial: `XshonsiV2/daily-mod` (`main` para fuentes; `downloads` para artefactos históricos).
- Dependencias declaradas en `build.gradle` y `fabric.mod.json`: Minecraft `1.21.1`, Yarn `1.21.1+build.3`, Java `21`, Loom `1.9.2`, Fabric Loader `>=0.17.2` (probado con `0.20.1`), Fabric API `>=0.116.6+1.21.1` (compilado y probado con `0.116.18+1.21.1`), Cobblemon `>=1.8.4+1.21.1` y CobbleDollars `>=2.0.0+Beta-5.1+1.21.1` (probado con `2.0.0+Beta-6.1+1.21.1`).
- Compilación con Gradle `8.14.3` (el repositorio no incluye Gradle Wrapper).

## Referencias históricas anteriores

- **1.3.1 · Diario y campaña** (`development/v1.3.1-polish`, base `a51928f`): `80` permanentes, `1.000` rotativas y `42` colores compartidos de 1.2.
- **1.3.0 · El atlas perdido** (`development/v1.3-lost-atlas`, base `0fa045b`): catálogo v6 de `1.000` rotativas y campaña independiente de `80` permanentes.
- **1.2.0 · Trainer’s Journey** (`v1.2.0` / `development/v1.2-trainers-journey`): catálogo base de `800` misiones, rotación determinista `10/5`, XP de entrenador hasta nivel 30 y `10` hitos.
