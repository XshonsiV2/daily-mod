# Decisiones de trabajo

## 1.4.2 · Identidad visual

- Se mantiene `cobbleverse_challenges` porque es el identificador Fabric de Daily Quest. Todos los PNG del paquete viven en ese espacio. No hace falta instalar otro mod de misiones para cargarlos.
- El dibujo de un modelo 3D puede terminar sin excepción aunque quede fuera del encuadre. Para especies con sprite local el mapa y el inspector usan el mismo archivo, incluso en formas regionales y variocolor. Se eliminan las sustituciones por Pokémon distintos.
- El índice de misiones mantiene sus 1.458 claves. Los requisitos de acceso usan el catálogo del Atlas para resolver su ilustración.
- La visibilidad en el cliente y la corrección de las rutas se comprueban por separado de la fidelidad artística. Los mapas regionales son esquemáticos.
- Se elimina el zoom continuo de los sprites de especie para evitar que las líneas finas cambien de grosor durante la animación. El umbral de ocupación evita encoger demasiado las vistas pequeñas.

## 1.3.1 · Compatibilidad

- La referencia cromática es el código de `0fa045b`. Para comparar colores, se usan capturas F2 del juego. Una lectura del escritorio con rojo y azul intercambiados alteraba la comparación.
- Se conserva una copia de la campaña de fábrica en `campaign-v1.json`. La actualización solo sustituye el JSON que coincide estructuralmente con esa versión y guarda el anterior antes de escribir.
- Las misiones legendarias siguen siendo opcionales. Una pista general sustituye a la del radar cuando este no existe. El mod no modifica las apariciones.
- Los GameTests se empaquetan aparte para no incluir jugadores simulados ni servidores de prueba en producción.

## Base 368688e

- Trainer’s Journey se desarrolla en `development/v1.2-trainers-journey` desde `583426a`. `downloads` contiene los artefactos de referencia.
- Java 21, Minecraft 1.21.1, Fabric, Cobblemon 1.8.4F y CobbleDollars 2.0.0+Beta-6.1 siguen fijados como en 1.1.0. Kotlin stdlib 2.2.20 se usa únicamente para compilar firmas de la API tipada de Cobblemon.
- Las diarias sortean una captura, un combate o entrenamiento y una actividad de suministros. Las semanales sortean cuatro objetivos centrales y un extra cuando hay candidatos. El intercambio se mantiene en configuraciones personalizadas y ciclos heredados. La racha requiere una diaria individual por ciclo.
- El nuevo catálogo paga entre 35 y 60 CobbleDollars por diaria y entre 90 y 160 por semanal. El máximo predeterminado es de 160 diarios y 710 semanales, incluso con el extra. En 1.1.0 cada misión pagaba entre 750 y 6.500 en diarias y entre 3.000 y 26.000 en semanales. Los bonos de tablero suman XP y los hitos entregan objetos. Las misiones activas migradas conservan sus recompensas originales.
- La dificultad considera acceso al equipo, ingredientes, tiempo y esfuerzo. La captura inicial y las tareas de suministros dan una vía corta para la racha. El escaneo requiere Pokédex. La eclosión, los combates con PNJ y la recuperación tras un debilitamiento se ofrecen como extras. La recuperación exige un debilitamiento registrado frente a un Pokémon salvaje y una curación completa posterior.
- La experiencia se abona al completar el objetivo y se guarda en la misma escritura que su progreso. Los hitos y recompensas de misiones se reservan en disco antes de entregar objetos o moneda. Ante un cierre abrupto entre ambos pasos puede quedar un cobro registrado con una entrega pendiente de revisar por un administrador. Un reintento automático en esa situación podría duplicar la entrega.
- El perfil de QA es `CASINO PRUEBAS` en Modrinth App. Las pruebas usan un mundo nuevo y una copia de un mundo de QA 1.1.0.

## Catálogo final

- El catálogo de 800 conserva las 28 definiciones iniciales. La rotación predeterminada sigue cuotas por dificultad, favorece actividades distintas y deja la quinta semanal fuera del bono. Las plazas personalizadas anteriores mantienen sus reglas mientras sigan activas.
- El balance final y su simulación están en [Catálogo y balance](BALANCE.md). El cálculo usa los premios ejecutables de las definiciones y conserva los importes de las 28 iniciales.
- Las capturas de QA usan el capturador interno de Minecraft. Para controlar la interfaz de prueba, se identifica por adelantado el cliente con su título y el identificador de ventana.
