# Traspaso de Daily Quest

Trabaja en `development/v1.2-trainers-journey`. El JAR remapeado está en `build/libs/daily-quest-1.2.0.jar`. La auditoría desde `b12a0ca` verificó las 800 misiones, sus traducciones, los paquetes históricos y los diez hitos. Pasaron 12 pruebas JUnit selectivas y el GameTest de entrega en servidor dedicado, incluida la recuperación en un proceso nuevo. [Balance](BALANCE.md) · [Pruebas](TESTING.md).

Los hitos nuevos guardan el paquete pendiente y escriben el saldo, el inventario y el recibo juntos en el NBT del jugador. Los objetos siguen pendientes hasta que haya espacio y se reintentan con el jugador conectado. Los niveles cobrados en builds anteriores conservan su estado y premios históricos. Si hubo una entrega incompleta en una de esas builds o en una misión regular, revisa el caso antes de compensar manualmente.

## Pendiente en Minecraft

- Instalar el JAR en `CASINO PRUEBAS` cuando corresponda. Revisar el diario en un cliente, incluida la tarjeta dorada del nivel 30, y el guardado del anfitrión integrado.
- Hacer una sesión multijugador con un cliente por red, incluida una desconexión alrededor del cobro. El GameTest usa un jugador con conexión embebida. La recuperación abrupta del hito está cubierta en el servidor de pruebas.
- La eclosión manual quedó fuera de esta auditoría. Requeriría una integración de crianza que emita `HATCH_EGG_POST`.
