# Daily Quest 1.3 · El atlas perdido

## Cambios en 1.3.1

Se acortaron nueve cantidades en cinco misiones de expedición y maestría. Se conservan sus identificadores, los requisitos y el pago. La rotación mantiene cuatro encargos fáciles, cuatro normales y dos difíciles al día (17.000 CD) y uno fácil, uno normal, dos difíciles y uno élite a la semana (64.000 CD). Los importes son máximos por completar esos encargos individuales. El efecto en los precios de un servidor depende de su actividad y de sus gastos.

La rotación v6 tiene 750 diarias (270 fáciles, 320 normales y 160 difíciles) y 250 semanales (25 fáciles, 75 normales, 100 difíciles y 50 élite). Conserva las 800 misiones de la versión 1.2. El encargo de evolucionar dos Pokémon pasa al paquete semanal normal de 7.000 CD desde el siguiente ciclo.

| Objetivos permanentes | Misiones | CobbleDollars | PX |
| --- | ---: | ---: | ---: |
| Historia de ocho capítulos | 56 | 145.750 | 1.072 |
| Huerto, escuela, equipo y primeras leyendas | 8 | 74.500 | 196 |
| Cuatro expediciones legendarias | 16 | 230.000 | 504 |
| Total de una sola entrega por jugador y mundo | 80 | 450.250 | 1.772 |

Cada capítulo abre un encargo, dos en paralelo, otros tres y un cierre. No hay tiempos de espera. Las capturas legendarias anteriores al desbloqueo se guardan por especie desde la actualización. Una misma captura puede servir al archivo general y a su expedición. Cada misión solo paga una vez. Las cuatro expediciones pagan 3.500 CD por la preparación, 14.000 por cada una de las dos primeras capturas y 26.000 al completar el trío.

Los premios permanentes se contabilizan aparte. La simulación de 7, 30 y 90 días de la rotación v6 reproduce los nueve resultados de la versión 1.2 que se detallan más abajo. El mínimo teórico sin campaña sigue correspondiendo a la rotación por sí sola.

# Daily Quest 1.2 · Catálogo y balance

El banco bilingüe del ZIP se convirtió al esquema ejecutable del mod. Las 28 definiciones de `368688e` conservan sus identificadores y objetivos. Las 772 nuevas usan los eventos y registros de Cobblemon 1.8.4F. La validación estructural compara las acciones, los filtros y los criterios de diversidad de cada objetivo sin usar las cantidades para distinguir misiones.

| Dificultad | Diarias | Semanales | PX por misión |
| --- | ---: | ---: | ---: |
| Fácil | 220 | 20 | 10 |
| Normal | 260 | 60 | 18 |
| Difícil | 120 | 80 | 28 |
| Élite | 0 | 40 | 42 |
| Total | 600 | 200 | |

La rotación selecciona 4 fáciles, 4 normales y 2 difíciles cada día. Cada semana selecciona 1 fácil, 1 normal, 2 difíciles y 1 élite opcional. La selección ponderada favorece actividades distintas y reparte los candidatos en grupos de cuatro ciclos. Si faltan candidatos en un grupo, se amplía la búsqueda determinista dentro de la misma dificultad. Los tableros y sus reglas se guardan hasta el siguiente reinicio.

La rotación se apoya en los spawns habilitados por Cobblemon, las dimensiones y biomas disponibles en el generador y las recetas de fabricación cargadas. Las misiones que dependen de eclosión, PNJ o curación después de combate quedan disponibles en configuraciones administradas. La disponibilidad a distancia razonable del jugador depende de la generación y de los requisitos de aparición.

El bono diario es de 30 PX y el semanal de 65 PX. Completar las 10 diarias da **198 PX** con su bono. Completar las 5 semanales da **191 PX** con el bono de las cuatro requeridas. El tramo de nivel mantiene 180 PX iniciales, el incremento de 70 PX y el nivel máximo 30. Si un mundo conservaba las seis tasas predeterminadas de la versión previa, se actualizan. Las tasas personalizadas, el XP acumulado, las reclamaciones, los rangos configurados y la curva se conservan.

Cada misión toma un paquete completo del catálogo 1.1.0 en `583426a`, con los mismos CobbleDollars, caramelos raros y objetos de ese paquete. Se conservan las coincidencias directas. Para los objetivos nuevos, la referencia se elige por período, dificultad y similitud de la actividad y el esfuerzo. Las diarias pagan 750, 1.750 o 3.500 CobbleDollars. Las semanales pagan 3.000, 7.000, 14.000 o 26.000. Ganar PX de entrenador y cobrar el paquete tradicional siguen siendo operaciones independientes.

Al actualizar un mundo con el catálogo de `4fd9046`, los paquetes de las definiciones predeterminadas se sustituyen para los próximos ciclos. La migración conserva los premios prometidos en el tablero activo y las definiciones que editó el administrador.

## Simulación

La prueba `ChallengeBalanceTest` ejecuta la rotación desde el 7 de diciembre de 2026 y suma los premios definidos en el catálogo. Excluye las misiones que requieren eclosión, PNJ o curación especial. Mide los CobbleDollars directos de Daily Quest. Las cifras varían con las misiones sorteadas, los registros del mundo, la reventa y los ingresos de otros mods.

| Actividad | Días | PX | Nivel | CobbleDollars |
| --- | ---: | ---: | ---: | ---: |
| Ocasional | 7 | 124 | 1 | 12.750 |
| Ocasional | 30 | 534 | 3 | 54.250 |
| Ocasional | 90 | 1.602 | 6 | 162.750 |
| Habitual | 7 | 742 | 3 | 88.000 |
| Habitual | 30 | 3.212 | 8 | 375.500 |
| Habitual | 90 | 9.590 | 15 | 1.120.000 |
| Intensiva | 7 | 1.577 | 5 | 183.000 |
| Intensiva | 30 | 6.704 | 12 | 766.000 |
| Intensiva | 90 | 20.112 | 22 | 2.298.000 |

La actividad ocasional completa dos fáciles y una normal en tres días por semana, más una semanal fácil. La habitual juega cinco días con una diaria completa, cuatro días de ocho misiones y tres semanales. La intensiva completa todos los tableros incluidos los extras. La semana se liquida al finalizar siete días en la simulación.

### Mínimo teórico para el nivel 30

Desde cero se requieren **33.640 PX**. Con 198 PX por tablero diario y 191 PX por tablero semanal incluida la élite, 148 diarias y los 22 semanales que pueden coincidir con ellas suman 33.506 PX. El objetivo se alcanza en el **día de rotación 149**, aproximadamente 21 semanas. Con 149 diarias y 22 semanales se obtienen 33.704 PX. Una alineación que abarque un lunes adicional permite completar 23 semanales y sumar 33.895 PX. El cálculo usa los reinicios UTC y supone que todos los objetivos están disponibles y se completan al abrir cada tablero.

## Adaptaciones del banco

- La captura de Pidgey exige el hábitat de llanuras. La evolución de tipo Normal quedó definida como la transición de Rattata a Raticate.
- El entrenamiento de tres Pokémon exige que cada uno gane un nivel por experiencia de combate. Los demás objetivos de PX de combate acreditan PX del evento real y los de nivel mantienen su contador aparte.
- La recuperación exige curación completa tras debilitarse en combate salvaje. Los objetivos de bayas por cantidad usan los objetos que emitió la cosecha y los de variedad registran el cultivo.
- Cada parte de una misión compuesta tiene su propio contador y sus claves de repetición. El bono, la experiencia y el cobro usan el estado completado de la misión entera.
