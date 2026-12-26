# Daily Quest 1.3.0 · Guía de juego

## Controles del diario

Abre el diario con la tecla **K** (reasignable en Controles). Pulsa **1–5** o las flechas izquierda y derecha para cambiar entre **Principales**, **Diarias**, **Semanales**, **Entrenador** e **Historial**.

- En **Principales**, **Espacio** alterna entre **Historia** y **Especiales**, y el botón **★ Códice Legendario** abre la vista dedicada del Atlas (**Códice**, **Crónicas**, **Ecos** y **Archivo**).
- En **Diarias**, **Espacio** alterna entre **Diarias** (con la barra del **Cofre del Día**) y **Pokémon del Día**.
- En **Semanales**, **Espacio** alterna entre **Semanales**, **Retos** y **Circuito** (en **Circuito**, pulsa **P** para fijar o quitar la línea seleccionada del HUD).
- En **Entrenador**, **Espacio** alterna entre **Progresión** y **Diario del Entrenador**.
- Con **Tab** o **Mayús + Tab** seleccionas una ficha, con **Intro** la abres y con **P** fijas o quitas una misión del HUD. Vuelve con **Esc** o clic derecho.
- La visibilidad y esquina del HUD se guardan por instancia en `<minecraft>/config/cobbleverse_challenges/client.json`.

Cuando aparezca un premio pendiente por inventario lleno, libera espacio y vuelve a pulsar: el juego conserva tu premio sin volver a sortearlo ni perderlo aunque cierres y vuelvas a abrir.

## Campaña principal y rotativas

- **Campaña permanente (`128` misiones en `24` capítulos)**: `56` encargos de **Historia** (`8` capítulos de `7` encargos) y `72` encargos en **Especiales** (`16` capítulos opcionales, incluidas 4 expediciones legendarias).
- **Misiones rotativas (`1.036` definiciones)**: `774` diarias y `262` semanales (conservando las `800` misiones originales de 1.2.0). Cada tablero activa `10` diarias y `5` semanales (la quinta semanal es Élite opcional).
- Las diarias, el **Cofre del Día** y el **Pokémon del Día** cambian a las **17:00 UTC**; las semanales y los premios semanales de **Retos** cambian los **lunes a las 17:00 UTC**.

## Cofre del Día (`Diarias → Diarias`)

- Se desbloquea al reclamar **5 misiones diarias** del ciclo actual (configurable de 1 a 10 en `daily_chest.json`).
- Un cofre por ciclo diario (no se acumula). El premio se sortea y se guarda antes de entregarse; si el inventario está lleno, queda pendiente sin volver a sortearse.

## Pokémon del Día (`Diarias → Pokémon del Día`)

- Cada día el mod elige una especie que aparezca de forma natural en el mundo actual (sin legendarios ni míticos) a partir de los datos reales de aparición de Cobblemon, y muestra sus **pistas de bioma y horario**.
- **Premio base**: `500 CD` al capturarlo (solo capturas salvajes; no cuentan intercambios ni crías).
- **Medallas por suma de IV**: **Plata (110+ IV)** añade `+250 CD` y **Oro (135+ IV)** añade `+1.000 CD`. Si más tarde ese mismo día capturas uno mejor, recibes **solo la diferencia** (por ejemplo, `+250 CD` al subir a Plata y `+750 CD` al subir de Plata a Oro).
- **Racha diaria**: `+100 CD` por cada día consecutivo adicional (a partir del 2.º día), hasta un máximo de `+500 CD`.
- Todas tus capturas del Pokémon del Día quedan anotadas en el **Diario del Entrenador**.

## Retos Voluntarios (`Semanales → Retos`)

Solo puedes tener **un reto activo** a la vez y puedes abandonarlo cuando quieras (abandonar borra el avance actual). Cada reto otorga **`2.500 CD`** una vez por semana (configurable en `retos.json`):

1. **Cazador Clásico**: captura `5` especies distintas de nivel `20+` usando únicamente `cobblemon:poke_ball`.
2. **Victoria Limpia**: gana `5` combates seguidos (salvajes o NPC) sin ninguna baja propia.
3. **Monotipo**: gana `5` combates seguidos (salvajes o NPC) con al menos `3` Pokémon en tu equipo y todos del tipo elemental elegido al activar el reto.

**Reglas de combate**: solo combates salvajes o contra NPC (nunca PvP). El nivel máximo del bando rival debe ser al menos el nivel máximo de tu equipo menos `5`; de lo contrario, el combate no cuenta. **Perder, huir, rendirse o salir del mundo en pleno combate rompe la racha**; salir del mundo fuera de combate la conserva.

## Circuito Maestro (`Semanales → Circuito`)

Cada semana (lunes a las **17:00 UTC**) aparece una cuadrícula **3×3** con tres filas temáticas (**Captura**, **Exploración** y **Combate**). Las 9 casillas cuentan desde el inicio del ciclo sin consumir tu hueco de Reto Voluntario y con **0 CD y 0 XP** en esta entrega:

- **Ocho líneas válidas**: completar una fila desbloquea la final de su especialidad (**Pareja de hábitat**, **Tras la pista** o **Relevo**); completar cualquier columna o diagonal desbloquea la final mixta (**De desconocido a campeón**).
- **HUD con P**: selecciona cualquiera de las 8 líneas y pulsa **P** para seguir sus 3 casillas en el HUD.
- **Tres plantillas semanales** (`classic`, `precision`, `expedition`) que nunca repiten dos semanas seguidas, más variante opcional de **bioma único** en `circuito.json`.
- **Postales, borde dorado y cintas**: ganar una final guarda una postal permanente en **Entrenador → Diario del Entrenador** (con retratos dinámicos aunque el Pokémon ya no esté en el equipo). Completar las 9 casillas en esa misma semana —antes o después de ganar— añade el **borde dorado**. Reunir las 4 cintas de especialidad desbloquea el título **Maestro del Circuito**.

## Diario del Entrenador (`Entrenador → Diario del Entrenador`)

Registra por mundo y jugador:
- Fecha de inicio del registro (nunca inventa fechas pasadas en mundos anteriores).
- Totales de capturas, capturas variocolor, misiones completadas y mejor racha.
- Hitos de **Primera captura**, **Primer variocolor** y **Primer legendario** (especie, nivel y fecha).
- Resumen e historial reciente del **Pokémon del Día** (especie, suma de IV y medalla).
- **Álbum del Circuito Maestro**: 4 cintas de especialidad, título **Maestro del Circuito**, filtros por final y postal destacada con retrato dinámico.

## Códice Legendario, Crónicas, Ecos y Archivo (`Principales → ★ Códice Legendario`)

- **Códice (`294` misiones en `10` regiones)**: mapas ilustrados, `35` variantes variocolor y `67` requisitos de acceso.
- **Crónicas (`160` crónicas, `342` etapas, `96.200 CD`)**: investigaciones, expediciones, finales regionales y secretas.
- **Ecos**: `20` ecos, `15` expediciones, `10` misterios regionales, `10` puzles, especialidades, rangos y compañero Pokémon.
- **Archivo**: progreso regional, diario personal, `20` reliquias y `10` personalizaciones.

Todos los **547 PNG** están integrados en el JAR; no necesitas instalar ningún resource pack externo.

## Instalación y actualización

Usa **Minecraft 1.21.1**, **Java 21**, **Fabric Loader 0.17.2+** (probado con `0.20.1`), **Fabric API 0.116.6+** (`0.116.18+1.21.1`), **Cobblemon 1.8.4+** y **CobbleDollars 2.0.0 Beta 5.1+** (`Beta 6.1`).

1. Cierra Minecraft y haz una **copia de seguridad** de tu mundo.
2. Sustituye el JAR anterior de Daily Quest en `mods/` por `daily-quest-1.3.0.jar`.
3. Al abrir un mundo de `1.2.0` o de builds internas previas, Daily Quest crea respaldos automáticos (`catalog.pre-v7.json` y `state.pre-v2.json`) y conserva tu progreso, XP, racha, historial y premios pendientes.
