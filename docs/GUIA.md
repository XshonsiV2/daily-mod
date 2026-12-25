# Daily Quest 1.4.2 · Guía de juego

## Controles del diario

Abre el diario con la tecla **K** (reasignable en Controles). Pulsa **1–5** o las flechas izquierda y derecha para cambiar entre **Principales**, **Diarias**, **Semanales**, **Entrenador** e **Historial**. El diario recuerda la última pestaña durante la sesión.

En el índice de **Principales**, **Espacio** alterna entre **Historia** y **Especiales**, y el botón **Códice Legendario** abre la vista dedicada del Atlas (**Códice**, **Crónicas**, **Ecos** y **Archivo**). Con **Tab** o **Mayús + Tab** seleccionas una ficha, con **Intro** la abres y con **P** activas o quitas el seguimiento. Vuelve con **Esc** o con el botón derecho.

Cuando aparezca un premio pendiente, libera espacio en tu inventario. El servidor conserva los objetos que faltan por entregar incluso tras desconectar y reconectar.

## Campaña principal y rotativas

A Lía le faltan ocho páginas del atlas. Entra en **Principales → Historia** y elige **Mi primer compañero → Dos firmas**. Si ya tienes un Pokémon en el equipo o en el PC, podrás empezar con él.

![Primer encargo de Lía](qa/lost-atlas/primer-companero.png)

- **Campaña permanente (`128` misiones en `24` capítulos)**: `56` encargos de **Historia** (`8` capítulos de `7` encargos cada uno) y `72` encargos en **Especiales** (`16` capítulos opcionales, incluidas las expediciones legendarias).
- **Misiones rotativas (`1.036` definiciones)**: `774` diarias y `262` semanales. Cada tablero selecciona `10` diarias y `5` semanales (la quinta semanal es Élite opcional).
- Las diarias cambian a las **17:00 UTC** y las semanales los **lunes a las 17:00 UTC**. Completa una diaria individual para mantener la racha.
- Recibes los PX al completar el encargo y puedes reclamar CobbleDollars y objetos desde el diario o con `/challenges claim <id>`.

![Ocho capítulos del atlas](qa/lost-atlas/historia.png)

## Códice Legendario, Crónicas, Ecos y Archivo

Desde **Principales → Códice Legendario** accedes a cuatro secciones con mapas ilustrados regionales y los **539 recursos PNG** integrados directamente dentro del JAR (no hace falta instalar ni activar ningún resource pack externo):

- **Códice (`294` misiones en `10` regiones)**: Kanto, Johto, Hoenn, Sinnoh, Teselia, Kalos, Alola, Galar, Paldea y Paradoja, con `35` variantes variocolor y `67` requisitos de acceso. Puedes alternar entre vista de mapa (zoom y arrastre) y lista, usar filtros y consultar la ficha lateral o completa.
- **Crónicas (`160` crónicas, `342` etapas, `96.200 CD`)**: `100` investigaciones regionales, `20` expediciones, `10` finales regionales y `30` crónicas secretas con escenas ilustradas de `128×128`.
- **Ecos**: `20` ecos del Atlas, `15` expediciones, `10` misterios regionales, `10` puzles, `6` capítulos de historia, `7` especialidades, `8` rangos de investigador y sistema de compañero Pokémon.
- **Archivo**: resumen de progreso regional, diario personal, galería de `20` reliquias (`4` colecciones) y `10` personalizaciones desbloqueables.

## Expediciones opcionales de campaña

En **Principales → Especiales**, además de encargos del huerto, la escuela y el equipo, encontrarás cuatro expediciones legendarias opcionales (puedes terminar la historia aunque falte un encuentro legendario en tu mundo):

| Expedición | Se abre tras el capítulo | Capturas en orden |
| --- | --- | --- |
| Las tres tormentas | 4 | Articuno, Zapdos, Moltres |
| La torre de las campanas | 5 | Raikou, Entei, Suicune |
| El pulso de las mareas | 6 | Kyogre, Groudon, Rayquaza |
| El reloj de las estrellas | 7 | Dialga, Palkia, Giratina |

Cada expedición empieza con una investigación de 3.500 CD. Las primeras dos capturas dan 14.000 CD cada una y la última da 26.000 CD, además de objetos y PX. Cada premio se cobra una vez por jugador y mundo.

Si encuentras un legendario antes de abrir su misión, captúralo: a partir de la instalación del mod se registran las capturas aunque falten requisitos para cobrar. Los intercambios, los regalos y las capturas anteriores a la instalación quedan fuera del registro.

![Encargo de Luz con una pista del radar](qa/lost-atlas/articuno.png)

En Cobbleverse, abre una captura activa para ver la pista del radar de LumyMon. Los encuentros dependen de los mods y de la configuración del servidor; Daily Quest no modifica las apariciones naturales.

## Instalación y actualización

Usa **Minecraft 1.21.1** con **Java 21**, **Fabric Loader 0.17.2 o posterior** (probado con `0.20.1`), **Fabric API** (`0.116.18+1.21.1`), **Cobblemon 1.8.4** y **CobbleDollars 2.0.0 Beta 5.1 o Beta 6.1**.

1. Con el juego y el servidor cerrados, haz una copia de seguridad del mundo.
2. Sustituye el JAR anterior de Daily Quest en la carpeta `mods` por `daily-quest-1.4.2.jar` (sin añadir resource packs externos del Atlas).
3. En multijugador, instala la misma versión en el servidor y en cada cliente.
4. Al actualizar desde versiones anteriores (como `1.2.0`), el servidor crea un respaldo `catalog.pre-v7.json` en `<mundo>/config/cobbleverse_challenges/` y conserva tus ciclos activos, nivel, PX, racha, historial y premios pendientes.

Las imágenes de esta guía corresponden a demostraciones de versiones anteriores.
