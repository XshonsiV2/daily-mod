# Pruebas de Daily Quest

## Compilación y regresión

- Java 21 y Gradle 8.14.3. `--offline clean test build` en una copia aislada bajo `build/trainer-qa/source`. Resultado de la última ejecución con los cambios de Trainer’s Journey. 18 pruebas, 0 fallos y JAR remapeado de 1.2.0.
- Las pruebas cubren la rotación y el cálculo del calendario, la configuración migrada, las definiciones retiradas que siguen activas, los topes de progreso, el guardado atómico, los bonos por ciclo, la racha y el cobro de hitos tras serializar los datos.

## Minecraft 1.21.1 en Modrinth App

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
