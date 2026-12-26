# Notas de lanzamiento · Daily Quest 1.3.0

> `1.3.1`–`1.3.5` y `1.4.0`–`1.4.2` fueron números internos de desarrollo. **`1.3.0`** es la versión pública sucesora directa de **`1.2.0`**, enfocada en partidas de un solo jugador en Minecraft `1.21.1`.

## Novedades respecto a 1.2.0

- **Campaña permanente *El atlas perdido*** (`128` misiones en `24` capítulos: `56` de Historia + `72` Especiales con 4 expediciones legendarias).
- **Catálogo rotativo ampliado** (`1.036` misiones: `774` diarias y `262` semanales), conservando intactas las `800` misiones originales de 1.2.0 y los `42` colores históricos de la interfaz.
- **Códice Legendario, Crónicas Regionales y Ecos del Atlas**: `294` misiones legendarias en `10` mapas regionales ilustrados, `160` crónicas (`342` etapas, `96.200 CD`), `20` ecos, `15` expediciones, `10` misterios, `10` puzles, `20` reliquias y `10` personalizaciones, con **539 texturas PNG integradas directamente en el JAR** (sin resource packs externos).
- **Cofre del Día** (`Diarias → Diarias`): se desbloquea al reclamar `5` diarias del ciclo actual (configurable de `1` a `10`), con premios modestos ponderados y reintento seguro con inventario lleno sin volver a sortear.
- **Pokémon del Día** (`Diarias → Pokémon del Día`): 1 especie natural diaria del pool real de Cobblemon (sin legendarios ni míticos), con pistas reales de bioma y horario, `500 CD` por captura, medallas de IV (**Plata 110+**: `+250 CD`; **Oro 135+**: `+1.000 CD`, pagando solo la diferencia al mejorar) y racha diaria (`+100 CD` por día consecutivo, máx. `+500 CD`). Solo cuenta capturar y se anota en el Diario.
- **Retos Voluntarios** (`Semanales → Retos`): 1 reto activo a la vez (**Cazador Clásico**, **Victoria Limpia** y **Monotipo**), `2.500 CD` semanal por reto, solo salvajes y NPC (nunca PvP), rival `>= máx. equipo - 5`, con rotura de racha al perder, huir, rendirse o salir del mundo en pleno combate (salir fuera de combate la conserva).
- **Circuito Maestro** (`Semanales → Circuito`): cuadrícula semanal **3×3** con `3` plantillas (`classic`, `precision`, `expedition`), modo opcional de bioma único, `8` líneas que desbloquean `4` finales de especialidad (**Pareja de hábitat**, **Tras la pista**, **Relevo**, **De desconocido a campeón**), seguimiento en el HUD con **P**, postales permanentes en el Diario (con **borde dorado** al completar las 9 casillas antes o después de ganar), `4` cintas de especialidad en pixel art propio, título **Maestro del Circuito** y **0 CD / 0 XP** en 1.3.0.
- **Diario del Entrenador y Álbum del Circuito** (`Entrenador → Diario del Entrenador`): primera captura, primer variocolor, primer legendario, totales, mejor racha, historial de Pokémon del Día y álbum de postales/cintas sin inventar fechas pasadas.
- **HUD configurable**: visibilidad y esquina persistentes por instancia.
- **Correcciones y seguridad**: pagos duraderos con `MilestonePayout` (resistentes a cierres forzados `SIGKILL`), aislamiento completo al cambiar entre mundos locales, iluminación corregida para retratos 3D (`blockLight = 13`), mensajes localizados y soporte completo en `en_us` y `es_es` a escalas GUI 2, 3 y 4.

## Requisitos

- **Minecraft**: `1.21.1`
- **Java**: `21`
- **Fabric Loader**: `>=0.17.2` (probado con `0.20.1`)
- **Fabric API**: `>=0.116.6+1.21.1` (probado con `0.116.18+1.21.1`)
- **Cobblemon**: `>=1.8.4+1.21.1`
- **CobbleDollars**: `>=2.0.0+Beta-5.1+1.21.1` (probado con `2.0.0+Beta-6.1+1.21.1`)

## Cómo actualizar (desde 1.2.0 o builds internas 1.3.x / 1.4.x)

1. **Cierra completamente Minecraft.**
2. **Haz una copia de seguridad completa de tu carpeta de mundo** (`saves/<tu_mundo>`).
3. Elimina cualquier JAR anterior de Daily Quest en `mods/` y coloca únicamente `daily-quest-1.3.0.jar`.
4. Si antes usabas un resource pack externo del Atlas, puedes retirarlo: las 539 texturas van integradas dentro del JAR.
5. Al abrir el mundo, Daily Quest crea respaldos automáticos (`config/cobbleverse_challenges/catalog.pre-v7.json` y `data/cobbleverse_challenges/state.pre-v2.json`) sin tocar tus datos originales y conserva nivel, XP, racha, misiones activas, historial y premios pendientes.

## Configuración (por mundo vs. por instancia)

Todos los archivos de configuración inválidos muestran un aviso en el log, usan valores por defecto en memoria y **nunca se sobrescriben**.

| Archivo | Ámbito | Ruta | Función principal |
| --- | --- | --- | --- |
| `catalog.json` | **Por mundo** | `<mundo>/config/cobbleverse_challenges/` | Catálogo rotativo (`1.036` misiones). |
| `campaign.json` | **Por mundo** | `<mundo>/config/cobbleverse_challenges/` | Campaña permanente (`128` misiones). |
| `progression.json` | **Por mundo** | `<mundo>/config/cobbleverse_challenges/` | XP, rangos y 10 hitos de entrenador. |
| `daily_chest.json` | **Por mundo** | `<mundo>/config/cobbleverse_challenges/` | `required_claims` (`1..10`, defecto `5`) y tabla ponderada del Cofre del Día. |
| `retos.json` | **Por mundo** | `<mundo>/config/cobbleverse_challenges/` | Activación, objetivos y premios (`2.500 CD`) de Retos Voluntarios. |
| `circuito.json` | **Por mundo** | `<mundo>/config/cobbleverse_challenges/` | Activación, plantillas habilitadas y variante de bioma único del Circuito Maestro. |
| `pokemon_del_dia.json` | **Por mundo** | `<mundo>/config/cobbleverse_challenges/` | Activación, base (`500 CD`), umbrales/bonos Plata (`110`/`250`) y Oro (`135`/`1.000`) y racha (`100`/día, máx. `500`). |
| `legends.json` | **Por mundo** | `<mundo>/config/cobbleverse_challenges/` | Ajustes y rutas alternativas del Códice Legendario. |
| `echoes.json` | **Por mundo** | `<mundo>/config/cobbleverse_challenges/` | Ajustes de Ecos del Atlas. |
| `state.json` | **Por mundo** | `<mundo>/data/cobbleverse_challenges/` | Progreso guardado del mundo y respaldo `state.pre-v2.json`. |
| `client.json` | **Por instancia** | `<minecraft>/config/cobbleverse_challenges/` | Visibilidad y esquina del HUD en el cliente. |

## Limitaciones conocidas

- **Mundos anteriores en el Diario del Entrenador**: los mundos migrados desde `1.2.0` o anteriores no tienen fechas históricas de capturas previas; los hitos previos aparecen como «Sin registro» y se indica la fecha de inicio del registro.
- **Apariciones legendarias y estructuras**: Daily Quest no modifica tasas de aparición ni genera estructuras; dependen de Cobblemon y de los datapacks/mods de tu instancia (como Cobbleverse).
- **Prueba sobre copia de la instancia Cobbleverse del usuario**: pendiente de recibir la ruta de la instancia para ejecutarla antes de publicar.
- **Revisión artística del Atlas**: los 539 PNG están integrados y validados técnicamente; refinamientos artísticos futuros de sprites secundarios quedan fuera de 1.3.0.

## Artefacto y verificación

- **JAR final**: `build/libs/daily-quest-1.3.0.jar`
- **SHA-256**: `bd638e45a2b03e4ce32094c4b79220c7fefd8cc7fb837d1cc0c8c56e56b0e9a4`
- **Pruebas automatizadas**: `153 / 153` JUnit puras en verde (sin GameTests). Ver detalles en [TESTING.md](TESTING.md).
