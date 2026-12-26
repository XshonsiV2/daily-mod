# Pruebas de Daily Quest

## 1.3.0 · Verificación integral de un solo jugador + Circuito Maestro (`development/v1.3.0`)

- **Compilación y JUnit puro (`gradle --offline clean test build`, Java 21, Gradle 8.14.3, `--dry-run` sin GameTests)**: **153 / 153 pruebas JUnit superadas** (`0` fallos, `0` errores, `0` omitidas), incluyendo `MasterCircuitTest` (8 pruebas: `finisherPnx` en individuales/dobles/cambios y rechazo de KO pasivo, 3 plantillas + modo bioma único sin repetición consecutiva, 8 líneas y cambio de final, final mixta con UUID exacto/evolución/derrota/deduplicación, finales Captura/Exploración/Relevo, borde dorado antes/después de ganar y título Maestro del Circuito tras 4 semanas, `circuito.json` inválido intacto y carga de guardados antiguos, paridad `es_es`/`en_us`), `VoluntaryChallengesTest`, `PokemonOfTheDayTest`, `SinglePlayerIsolationAndAuditTest`, `DailyChestTest`, `TrainerJournalTest`, `QuestHudConfigTest`, `AtlasPixelGridTest` (validando los 547 PNG incluidos los 8 del Circuito), `AtlasArtTest`, `Chronicles142Test` y `Echoes140Test`.
- **JAR final**: `build/libs/daily-quest-1.3.0.jar` — SHA-256 `bd638e45a2b03e4ce32094c4b79220c7fefd8cc7fb837d1cc0c8c56e56b0e9a4`.
- **Cliente normal aislado con mundos locales** (Minecraft `1.21.1`, Java 21, Fabric Loader `0.20.1`, Fabric API `0.116.18+1.21.1`, Cobblemon `1.8.4`, CobbleDollars `2.0.0 Beta 6.1`, sin resource packs externos):
  - **Circuito Maestro en vivo (`CircuitWorldA` → `CircuitWorldB` → `CircuitWorldA`)**: **PASÓ** (28/28 comprobaciones en verde, `0` errores del mod).
    - `circuito.json` creado automáticamente por mundo; fijado real C2S de la diagonal 6 (`Diagonal ↘ · Mixta`) visible en `QuestHud`.
    - Identidad real UUID en Cobblemon 1.8.4: dos `PokemonEntity` salvajes de `cobblemon:pikachu` generaron UUID distintos; escanear el individuo A (`POKEMON_SCANNED`) y capturar el individuo B (`POKEMON_CAPTURED`) fue rechazado (`circuit_fb_mixed_wrong_specimen`); capturar el individuo A fijó el compañero; `forceEvolve` real de Cobblemon evolucionó `pikachu` → `cobblemon:raichu` conservando el mismo UUID exacto y actualizando la final.
    - Derrota conservó al compañero (`circuit_fb_mixed_defeat_kept`); KO pasivo rechazado; victoria válida con el UUID de Raichu cerró la semana con **0 CD (`diff=0`)** y **0 XP (`diff=0`)**, `1` sola postal (evento duplicado ignorado) y cinta `mixed`.
    - Completar las 9/9 casillas tras ganar actualizó la postal al **borde dorado**; tras retirar a Raichu del equipo, el **Álbum del Circuito Maestro** en el Diario renderizó su retrato 3D dinámico correctamente.
    - Cambio `CircuitWorldA` → `CircuitWorldB` → `CircuitWorldA` en la misma sesión: `0` fugas en `CircuitWorldB` (`0` casillas, álbum vacío, HUD sin fijar) y recuperación total en `CircuitWorldA` (`9/9`, semana ganada, línea 6 fijada y postal dorada).
  - **Regresión visual del Circuito Maestro (`24` capturas en `1920×1080`, `es_es` y `en_us`, escalas GUI 2, 3 y 4)**: **PASÓ** (`0` errores del mod) — HUD fijado en mundo, cuadrícula 3×3 y vista previa, banner de semana ganada + 4 finales y Álbum del Circuito en el Diario (4 cintas pixel art, filtros y postal dorada con retrato de Raichu).
  - **Jugabilidad, pausa y aislamiento entre mundos (`WorldA` → `WorldB`)**: **PASÓ** (31/31 comprobaciones en verde, `0` errores del mod).
    - Configuraciones por mundo creadas en `<mundo>/config/cobbleverse_challenges/` (`catalog.json`, `campaign.json`, `progression.json`, `daily_chest.json`, `retos.json`, `circuito.json`, `pokemon_del_dia.json`, `legends.json`, `echoes.json`) y por instancia en `<minecraft>/config/cobbleverse_challenges/client.json`.
    - **Pokémon del Día**: seleccionó `cobblemon:kecleon` (`#cobblemon:is_jungle`, `any`) desde `CobblemonSpawnPools.WORLD_SPAWN_POOL`; capturas reales IV `90 → 115 → 145 → 160` abonaron exactamente `+500`, `+250`, `+750`, `+0 CD` (`+1.500 CD` total, solo diferencia al subir de medalla) y anotaron `160 IV (Oro)` en el Diario del Entrenador.
    - **Retos Voluntarios**: Cazador Clásico ignoró Nv. 15 y Great Ball, completó 5 especies Nv. 24 con `cobblemon:poke_ball` y pagó exactamente `+2.500 CD`. Victoria Limpia avanzó a `1/5`, conservó `1/5` tras pausa (`GameMenuScreen`) y salir/reentrar fuera de combate, y reinició a `0/5` al salir del mundo en pleno combate.
    - **Cofre del Día**: desbloqueado al reclamar 5 diarias y abierto correctamente en `WorldA`.
    - **Cambio `WorldA` → `WorldB` en la misma sesión**: `WorldB` inició limpio con `0` fugas de HUD fijado, Cofre (`Bloqueado 0/5`), Retos (`sin reto activo`), Diario (`0` capturas) y Pokémon del Día (`sin capturar`).
  - **Cierre forzado (`SIGKILL` / `kill -9`) durante cobro (`CrashWorld`)**: **PASÓ** (`0` errores del mod) — proceso muerto con `rc=-9` inmediatamente tras `claimVoluntaryChallenge`; al reabrir `CrashWorld`, el saldo fue exactamente `2.500 CD` (`0 → 2.500`) y un reintento duplicado mantuvo `2.500 CD` (`claimed_this_week: true`, `pending_payout: false`).
  - **Actualización de copias locales `1.2.0` (`Copy120`) y `1.4.2` (`Copy142`)**: **PASÓ** (`0` errores del mod) — ambos mundos cargaron conservando `trainer_xp=38`, `trainer_missions=3`, `trainer_best_streak=1`, crearon respaldos `state.pre-v2.json` y `catalog.pre-v7.json`, generaron `retos.json`, `pokemon_del_dia.json` y `circuito.json` (`circuit_enabled: true`, `circuit_template: classic`).
  - **Regresión visual general (`72` capturas en `1920×1080`, `es_es` y `en_us`, escalas GUI 2, 3 y 4)**: **PASÓ** (`0` errores del mod) — HUD en mundo, Principales, Diarias + Cofre, Pokémon del Día (retrato 3D a todo color tras corregir `blockLight=13`), Semanales, Retos Voluntarios, Progresión, Diario del Entrenador, Historial, Códice, Crónicas y Ecos.
- **NO PROBADO**:
  - **Copia aislada de un perfil Cobbleverse en Modrinth App**: ninguno de los 7 perfiles instalados en Modrinth App se identificó inequívocamente como Cobbleverse; quedó pendiente.
  - **Combates reales iniciados manualmente contra entidades salvajes/NPC en pantalla (resolución de `BATTLE_FAINTED` → `finisherPnx` en un combate Showdown vivo) y pulsación física de teclas `K` / `P`**: en el cliente aislado se dispararon escaneos (`POKEMON_SCANNED`), capturas (`POKEMON_CAPTURED`) y evoluciones (`forceEvolve`) reales de Cobblemon sobre entidades `PokemonEntity`, mientras que las victorias de combate del Circuito se probaron vía `ChallengeManager` y el traductor Showdown (`CobblemonBattleTranslator`) se verificó en JUnit (individuales, dobles, cambios y KO pasivo). Conviene una comprobación manual rápida en un combate salvaje vivo.

## 1.4.2 · Verificación en `main` (`4f1b9e5`)

- **Compilación y JUnit puro (`4f1b9e5`)**: con Java 21 y Gradle 8.14.3 en copia aislada (`gradle --offline clean test build`, verificado con `--dry-run` sin GameTests), pasaron **111 de 111 pruebas JUnit** (`0` fallos, `0` errores, `0` omitidas), incluyendo `AtlasPixelGridTest.nativeTexSideMatchesEveryBundledSquareTexture()`, `AtlasArtTest`, `AtlasIconsTransformTest` y `Chronicles142Test`.
- **JAR probado**: `build/libs/daily-quest-1.4.2.jar` — SHA-256 `4beedf4260271f9e43a337433364662f482092b7ffbda3b9a191595063c49d19`.
- **Entorno de servidor dedicado aislado (`2026-12-25`, `20:13–20:36 UTC`, fuera de la rotación de las `17:00 UTC`)**: Minecraft `1.21.1`, Java 21, Fabric Loader `0.20.1`, `fabric-api-0.116.18+1.21.1.jar`, `Cobblemon-fabric-1.8.4+1.21.1.jar` y `CobbleDollars-fabric-2.0.0+Beta-6.1+1.21.1.jar`, descargados de fuentes oficiales, sin resource packs externos.

### Resultados del informe de pruebas (`informe.md`)

- **Preparación**: **PASÓ** — SHA-256 del JAR `1.4.2` verificado, JAR oficial `daily-quest-1.2.0.jar` descargado de GitHub Releases y verificado contra `daily-quest-1.2.0.jar.sha256` (`0ef8315a474fe131...`), y EULA aceptado por el usuario.
- **Prueba A (mundo nuevo `world_test_a_142` con `1.4.2`)**: **PASÓ** — Primer arranque (`Done (5.244s)`), `/challenges status`, `/challenges reload` (`Challenge catalog reloaded.`), apagado limpio y segundo arranque (`Done (1.288s)`) con `0` errores y `0` advertencias de `cobbleverse_challenges` (`1.036` rotativas, `128` principales, `82/294` Códice, `160` Crónicas, `20` Ecos, ciclo diario `2026-12-25` con `10` misiones y semanal `2026-12-21` con `5`). *(Observación informativa sin fallo: el log `INFO` imprime `Legendary Codex 1.4.1 — Regional Chronicles loaded` aunque Fabric carga `1.4.2`.)*
- **Prueba B (actualización `1.2.0` → `1.4.2`)**: **PASÓ** — En un mundo nuevo `world_test_b_120` con servidor y cliente `1.2.0`, el jugador de prueba `DailyQuestQA` completó capturas reales, reclamó `tj12_catch_roggenrola` (`+$750`, `1 cobblemon:poke_ball`) y dejó `tj12_type_dragon_catch` (`2/2`) sin reclamar (`xp=28`, `missions=2`, `streak=1`, `bestStreak=1`, `lastStreakDay=2026-12-25`, `history=1`, `weeklyProgress: tj12_week_growing/0=3`). Al copiar el mundo a `world_test_b_142_upgraded` y arrancar `1.4.2`:
  - `0` errores/advertencias de `cobbleverse_challenges`.
  - Se creó el respaldo `catalog.pre-v7.json` con SHA-256 `8f2d47b6ad1e9b1aef2892c001b19e91e9821ed7265aefce456e7cb4f400114e` (idéntico al `catalog.json` de `1.2.0`).
  - Se conservaron exactamente ciclos, `10` diarias activas, `5` semanales activas, XP (`28`), racha (`1`), historial (`1`) y progreso/pendientes.
  - Al reclamar `tj12_type_dragon_catch` en el cliente `1.4.2`, el saldo pasó de `$ 750` a `$ 2.5K` (`+1.750 CD`) y el inventario recibió `1 cobblemon:great_ball` y `1 cobblemon:rare_candy` una sola vez; un intento duplicado inmediato, una desconexión + reconexión y un tercer intento tras reconectar mantuvieron exactamente `$ 2.5K` y el mismo inventario.
- **Prueba C (revisión visual en `1920×1080` a escalas GUI 2, 3 y 4 — 27 capturas en cliente `1.4.2`)**: **PASÓ (con observaciones menores)** — Arte pixel art nítido sin desenfoque ni recuadros vacíos y sin sustitución 3D en pestañas (`Diarias`, `Entrenador`), mapa del Códice (`Galar`, `Sinnoh`), ficha (`Rayquaza variocolor`), Crónicas (`Kanto`, `Sinnoh`), Ecos y Archivo. Observaciones menores de maquetación detectadas sin modificar código: truncado de `Crónicas (16...` en escalas 2–3 y `Códice (29...` en escala 4; banner de bienvenida de Ecos con texto `(1.4.0)`, botón `Enten...` y corte vertical en la 2.ª línea; recorte parcial de la última línea visible del panel lateral desplazable justo sobre el botón inferior y textos abreviados con `...` en escala 4.
- **NO PROBADO**:
  - Pulsación física de la tecla **K** por el usuario en su cliente real (las pantallas de la Prueba C se abrieron instanciando `ChallengeScreen` en un cliente aislado conectado al servidor dedicado).
  - Subpestañas internas de Ecos y Archivo (`Expediciones`, `Investigador`, `Compañero`, `Reliquias`, `Personalizar`).
  - Revisión visual manual directa por el usuario en su entorno habitual.

## 1.4.2 · Arte y previsualización del Códice (rama `development/v1.4.2-art-overhaul`)

Con Java 21 y Gradle 8.14.3, `gradle --offline test build` pasó 103 de 103 pruebas JUnit. Se excluyeron los GameTests. `AtlasArtTest` verifica las rutas y transparencias del índice de 1.458 entradas, las variantes, los vínculos de Crónicas y las 36 nuevas texturas de acceso. Para cada una de las 35 parejas variocolor se exige la misma silueta y al menos un cambio de color visible. Los 539 PNG y el índice son idénticos en el JAR y en el ZIP. Los 16 JSON restantes comprobados conservan el contenido de `2d648b0`. El SHA-256 del JAR es `873c36c7bab81f6e745035c7c1eb0a7a77246c64174899015e435aaf51dfd3ad`.

En Modrinth App, Minecraft 1.21.1 a 1920 × 1080 y escala 3, un auxiliar de prueba temporal llamó a `drawSized` y `drawShowcase` para los 361 nodos. Las ocho hojas obtenidas del framebuffer tienen píxeles visibles en las 722 celdas. Se abrieron mapa y ficha para Articuno variocolor, Darkrai variocolor, Articuno de Galar, Rayquaza, Mewtwo, Suicune, Giratina en forma modificada y Kyogre variocolor. El auxiliar usó `ClientAtlasState.EMPTY` desde el menú. No se cargaron mundos ni se verificaron conexiones, progreso o recarga en caliente de paquetes externos. El auxiliar queda fuera del artefacto y del perfil.

Las dos pruebas de `AtlasPixelGridTest` cubren el ajuste al píxel. Se compararon los 154 sprites de las hojas del cliente con sus PNG de 64 × 64 ampliados a 128 × 128 por vecino más próximo sobre el mismo fondo. Hubo cero diferencias RGB en la superficie comparada. En las 35 variantes se excluyeron 18 × 11 píxeles de la esquina superior derecha que contiene el emblema. La captura adicional de nueve escenas comprueba la carga directa de texturas, sin simular el avance de las Crónicas.

## 1.3.1 · Diario y campaña

La base `a51928f` pasó 51 pruebas. Con Java 21 y Gradle 8.14.3, `gradle --offline clean test build` pasó 58 de 58, sin omisiones. El JAR remapeado de `d635b88` tiene SHA-256 `9133e92c5551fffd0f198ff3870c1b02f2f7fe03dd8b5ef3a1256cbea91b75fc`. No contiene las clases de GameTest.

- Se completaron las 80 misiones mediante eventos simulados. Se revisaron los objetivos rebajados, los prerrequisitos, la caché de activas y las recompensas. Para cada periodo se probaron 90 ciclos con el catálogo completo, sin repetir identificadores en los tres tableros anteriores. El cliente registró 989 misiones disponibles de 1.000 validadas según el entorno.
- El servidor de pruebas con Minecraft 1.21.1, Loader 0.20.1, Fabric API 0.116.18, Cobblemon 1.8.4 y CobbleDollars Beta 6.1 pasó [cinco GameTests](qa/polish/gametest.xml). Se incluyeron los eventos de doce legendarios y dos jugadores simulados que reclamaron en el mismo tick.
- En [otra ejecución local](qa/polish/reconexion.xml) un cliente de Modrinth reclamó una misión preparada con el inventario lleno. Se desconectó tras el abono y recibió el objeto una vez tras reconectar y liberar espacio. Para observar el [cierre de capítulo](qa/polish/cierre-1440.png), el servidor temporal se inició con una variante de prueba que marcaba siete misiones como completas. El [aviso de entrega pendiente](qa/polish/pendiente-1440.png) llegó desde el servidor.
- En un mundo de QA se mantuvieron 10 PX, una entrada de historial, 750 CD y el progreso permanente tras actualizar y reiniciar. Se observó un cambio diario con las cinco semanales intactas. El límite del lunes se probó por código.
- Se revisaron [Principales](qa/polish/tab1.png), [Diarias](qa/polish/tab2.png), [Semanales](qa/polish/tab3.png), [Entrenador](qa/polish/tab4.png) e [Historial](qa/polish/tab5.png). La [paleta](qa/polish/paleta.md) coincide con los 42 valores de 1.2. Se probaron ventanas de 1280 × 720, 1920 × 1080, 2560 × 1440 y 3840 × 2160, y muestras de escalas 2, 3 y 4 en inglés y español. En pantalla estrecha se ocultan iconos de pestaña para conservar las etiquetas. El aviso de selección inicial de Cobblemon puede tapar un borde de la ficha en 1080p.
- En `tools/QuestBench.java` se hicieron cinco rondas de calentamiento y nueve de medición por JVM, con tres pares de JVM de 512 MiB. La mediana de las medianas del evento de minería sin coincidencia bajó de 415 a 15 ns y de 328 a 32 B asignados. La selección diaria pasó de 370.834 a 197.279 ns y de 574.259 a 92.187 B. Estas medidas aisladas preceden al último ajuste visual. Faltan perfiles prolongados de memoria, FPS, TPS y concurrencia con dos clientes reales.

## 1.3.0 · El atlas perdido

- Java 21 y Gradle 8.14.3 completaron `gradle test build` con 51 pruebas JUnit sin fallos. Se cubrieron el recorrido de las 80 misiones mediante eventos simulados, la independencia de los ciclos, el progreso de un solo compañero, los requisitos, las traducciones, las insignias, los cobros y la economía a 7, 30 y 90 días. Las pruebas de cliente cubren la selección de los radares, las pistas bilingües, la exclusión de objetivos personalizados, la lectura de datos, misiones bloqueadas, seguimiento y geometría de las cinco pestañas a 1920 × 1080 con escalas 2, 3 y 4.
- Fabric Loader 0.17.2, Fabric API 0.116.18, Fabric GameTest API 2.0.5, Minecraft 1.21.1, Cobblemon 1.8.4F y CobbleDollars 2.0.0 Beta 6.1 ejecutaron [cuatro pruebas de servidor](qa/lost-atlas/gametest.xml) con jugadores simulados. El servidor reconoció equipo y PC, registró solo una captura temprana por especie, rechazó un cobro bloqueado, conservó el pago de 750 CD tras recargar y aisló los datos por UUID. La prueba de entrega parcial conservó saldo y objetos pendientes al recargar NBT.
- En una segunda ejecución, [las cuatro pruebas de servidor](qa/lost-atlas/gametest-cobbleverse.xml) pasaron con CobbleDollars Beta 5.1, LumyMon 0.6.6, Legendary Monuments y las definiciones de las doce especies extraídas de [Cobbleverse 1.8.1](https://modrinth.com/modpack/cobbleverse/version/3H4vNHWe), paquete de datos v33. La nueva prueba emite dos veces `POKEMON_CAPTURED` por especie. Comprueba el objetivo específico de cada captura, la deduplicación para el trío general y el bloqueo de los pagos anticipados.
- La prueba usa una selección de mods con Fabric Loader 0.17.2. El paquete de datos completo requiere estructuras que este servidor aislado no tiene. Se revisaron las condiciones de la Torre Quemada y las pistas de los radares en los archivos del paquete. La prueba de eventos no reproduce la generación de estructuras, la invocación ni la captura manual.
- El mundo de prueba cargó las 80 permanentes. La actualización del catálogo v5 a v6 elevó de 571 a 744 las candidatas disponibles en ese mundo y conservó los tableros 10/5. El respaldo coincide con el catálogo anterior y la migración coincide con las 1.000 definiciones del nuevo catálogo.
- Para repetir el GameTest, en una copia aislada del proyecto incorpora `CompanionGameTest` y `MilestonePayoutGameTest` de `src/test/gametest` al paquete principal y registra ambas clases como entradas `fabric-gametest`. Compila con `gradle remapJar`. Instala el JAR de prueba con Fabric GameTest API y los mods indicados, y ejecuta la prueba con `java -Dfabric-api.gametest -Dfabric-api.gametest.report-file=report.xml -jar fabric-server-launch.jar nogui`. El JAR distribuible excluye ambas clases y sus entradas.
- Se abrió el diario en el cliente de Minecraft con Fabric a 1920 × 1080 en las escalas de interfaz 2, 3 y 4. Un complemento de prueba externo simuló el progreso y abrió las páginas. Se comprobó el diario en inglés sin LumyMon y en español con LumyMon. En la escala 4, los detalles largos se desplazan dentro de la página y los botones permanecen visibles. Las capturas muestran el diario real con datos de demostración.
- [Historia](qa/lost-atlas/historia.png) · [Primer compañero](qa/lost-atlas/primer-companero.png) · [Ramas especiales](qa/lost-atlas/especiales.png) · [Pista de Articuno](qa/lost-atlas/articuno.png) · [Insignias](qa/lost-atlas/insignias.png)
- Falta recorrer la campaña y capturar a los doce legendarios en una partida con el paquete completo. Las 3 a 5 semanas de duración son un objetivo de diseño pendiente de medición.


## Cierre de lanzamiento desde 4c5dec6

- Regresión selectiva de cobros, persistencia y progresión con Java 21 y Gradle 8.14.3. El catálogo de 800 misiones y sus recompensas coinciden con `4c5dec6`.
- El cliente de `CASINO PRUEBAS` mostró los diez hitos, sus importes, cantidades, iconos, el nivel 30 dorado y los estados bloqueado, disponible, reclamado y pendiente. Revisado en EN-US y ES-ES a 1920 × 1080 con escalas 2, 3 y 4.
- En un mundo aislado de un jugador, se cobraron una diaria de 750 CD y el hito de nivel 5 de 10.000 CD con el inventario lleno. Tras guardar, salir, volver a entrar y liberar espacio, el saldo siguió en 10.941 CD. El anfitrión recibió una poción, diez Ultra Balls y cinco caramelos Exp. M. Las dos entregas quedaron cerradas.
- `MissionReconnectGameTest` abrió TCP únicamente en loopback. El cliente de Modrinth cobró una misión con el inventario lleno, se desconectó y volvió a entrar por una conexión nueva. El servidor confirmó que el dinero se había acreditado una vez y entregó los objetos pendientes al liberar espacio. El JAR de producción excluye la clase y su punto de entrada de pruebas.

## Auditoría local desde b12a0ca

- JUnit selectivo con Java 21 y Gradle 8.14.3. Pasaron 12 pruebas de catálogo, rotación, bonos, rachas, progresión, migración y reserva persistente. Las 800 recompensas se contrastaron con los paquetes de 1.1.0. Los textos del catálogo EN-US y ES-ES y los diez hitos se validaron contra los datos locales.
- El GameTest dedicado de `src/test/gametest/MilestonePayoutGameTest.java` usó Fabric, Cobblemon 1.8.4F y CobbleDollars. Verificó los 13 IDs de los hitos en el registro real y cubrió inventario lleno, inserción parcial, recarga de NBT, reversión tras fallo de escritura y reintento sin duplicar dinero ni objetos.
- Las fases `-Ddailyquest.gametest.restart=halt` y `-Ddailyquest.gametest.restart=resume` iniciaron dos procesos dedicados aislados. El primero terminó con código 42 después de persistir 5.000 CD y antes de entregar los objetos. El segundo cargó ese NBT, mantuvo los 5.000 CD y entregó exactamente 10 Super Balls y 5 caramelos Exp. S pendientes.
- El GameTest se compila en una copia aislada, incorporando su clase y el punto de entrada `fabric-gametest`. El JAR de producción se construye sin esa clase ni ese punto de entrada. Quedan por comprobar la presentación de los hitos en un cliente y la conexión por red. [Traspaso](HANDOFF.md)

## Catálogo final de 800 misiones

La compilación aislada con Java 21 y Gradle 8.14.3 pasó **28 pruebas JUnit** con cero fallos. Cubren la distribución 600/200, la conservación de las 28 originales, ambas traducciones, las firmas funcionales sin cantidades, los filtros tipados, el progreso de objetivos compuestos, la rotación 10/5 y la economía a 7, 30 y 90 días. La prueba de cierre abrupto inicia otro proceso Java, termina tras guardar la reserva de un hito y verifica que la reapertura conserva los PX y rechaza una segunda reserva.

El GameTest de servidor dedicado arrancó con Minecraft 1.21.1, Fabric, Cobblemon 1.8.4F y CobbleDollars. Validó las 800 definiciones con los registros cargados, encontró 571 candidatas a rotación en el mundo de la prueba y comprobó el reparto 10/5. [Informe XML de GameTest](qa/trainer-journey-final/gametest.xml).

Las pruebas gráficas se ejecutaron en mundos de QA del perfil `CASINO PRUEBAS` de Modrinth App. Los comandos prepararon las condiciones del mundo y los eventos procedieron de acciones del juego.

| Mundo | Resultado observado |
| --- | --- |
| `Codex QA 800 Migration` | Al abrir con el nuevo JAR conservó el tablero activo de 3 diarias y 5 semanales, los 200 PX, tres recompensas ya cobradas y tres entradas en el historial. Al vencer los ciclos en la copia, se aplicaron las nuevas cuotas 10/5 con los mismos PX y registros históricos. |
| `Codex QA 800 Rotation` | El diario mostró 10 diarias y 5 semanales con la élite opcional. Dos cosechas de bayas Zidra completaron la primera etapa de una misión compuesta. El progreso pasó a 4/4 en esa etapa y a 1/2 en la misión. Los PX se mantuvieron hasta completar el objetivo entero. |
| `Codex QA 800 Sources` | Una victoria real contra un PNJ de Cobblemon acreditó 1/1 y 10 PX. Un Raichu salvaje debilitó al Magikarp del equipo y el servidor guardó ese estado. El comando de curación de Cobblemon completó la misión de recuperación una sola vez e incrementó el total a 20 PX. Repetir la curación con el equipo sano conservó esos 20 PX. |

Capturas del cliente a 1920 × 1080 con escalas de GUI 3 y 4, tomadas con F2. El diario permitió cambiar de pestaña, recorrer los objetivos, consultar descripciones largas, contadores por etapa y premios, y distinguir la dificultad élite.

- [Tablero diario](qa/trainer-journey-final/diarias-gui3.png)
- [Progreso de una misión compuesta](qa/trainer-journey-final/objetivos-compuestos-gui3.png)
- [Tablero semanal y élite opcional](qa/trainer-journey-final/semanal-elite-gui3.png)
- [Tablero diario, escala 4](qa/trainer-journey-final/diarias-gui4.png)
- [Final del tablero semanal, escala 4](qa/trainer-journey-final/semanales-gui4.png)

Quedan pendientes una eclosión real, una sesión multijugador por red y una interrupción durante la entrega real de un premio en Minecraft. El perfil carece de una integración de crianza identificada que emita el evento de eclosión. El cierre abrupto en JUnit cubre el guardado de la reserva del hito.

## Compilación y regresión de la base 368688e

- Java 21 y Gradle 8.14.3. `--offline clean test build` en una copia aislada bajo `build/trainer-qa/source`. Resultado de la última ejecución con los cambios de Trainer’s Journey. 18 pruebas, 0 fallos y JAR remapeado de 1.2.0.
- Las pruebas cubren la rotación y el cálculo del calendario, la configuración migrada, las definiciones retiradas que siguen activas, los topes de progreso, el guardado atómico, los bonos por ciclo, la racha y el cobro de hitos tras serializar los datos.

## Pruebas de la base 368688e en Modrinth App

Perfil `CASINO PRUEBAS` con Fabric, Cobblemon 1.8.4F y CobbleDollars 2.0.0+Beta-6.1. Las pruebas usaron un mundo nuevo y dos copias de QA. Los comandos prepararon Pokémon, ingredientes y un bonguri maduro en esos mundos. Las acciones que acreditaron progreso se ejecutaron desde el cliente de juego.

| Mundo | Resultado observado |
| --- | --- |
| `Codex QA Trainers Journey` | Dos capturas avanzaron la diaria y el objetivo semanal de tipo Planta. Fabricar cuatro Poké Balls completó el taller. Tras cerrar y volver a lanzar Minecraft, se conservaron 90 PX y los dos cobros. Ganar el combate salvaje completó el entrenamiento y produjo un total de 200 PX, nivel 2 y un bono diario. El inventario recibió la Poké Ball de recompensa y el saldo subió 80 CD por las dos primeras misiones. El intento de volver a cobrar la diaria de captura fue rechazado. |
| `Codex QA Trainer Migration` | Una copia del mundo de QA de 1.1.0 mantuvo 10 diarias, 5 semanales, progreso parcial y una misión ya cobrada que se añadió a la copia como dato de prueba. La migración creó un respaldo y produjo un catálogo de 29 entradas con una definición modificada de prueba. Se cobró una misión heredada que estaba lista y se rechazaron dos intentos de cobro repetido. |
| `Codex QA Trainer Rollover` | Los ciclos vencidos se prepararon con fechas anteriores en la copia, sin cambiar el reloj del equipo. Al iniciar, rotaron ambos tableros y conservaron el historial. Una cosecha real completó ambos tableros reducidos de QA y dejó 370 PX y una racha de dos días. Con la curva de niveles reducida de QA, el nivel 3 entregó exactamente cinco Super Balls y el segundo clic no añadió más. Escanear Bulbasaur y Oddish completó la misión opcional y llevó el total a 450 PX. Volver a escanear la primera especie conservó el avance en 1/2. La reapertura con el JAR final conservó los 450 PX, la racha, los escaneos y las cinco Super Balls. |

Se revisó el diario en español a 1920 × 1080 con las escalas de GUI 3 y 4. Las capturas de migración y cambio de ciclo representan estados de mundos de prueba.

- [Diarias y recompensas listas, escala 3](qa/trainer-journey/diarias-gui3.png)
- [Tablero migrado desde 1.1.0, escala 3](qa/trainer-journey/migracion-diario-gui3.png)
- [Tablero semanal, escala 4](qa/trainer-journey/semanales-gui4.png)
- [Nivel 2 y bono diario, escala 4](qa/trainer-journey/entrenador-gui4.png)
- [Hito reclamado y racha de dos días, escala 4](qa/trainer-journey/hito-y-rachas-gui4.png)
