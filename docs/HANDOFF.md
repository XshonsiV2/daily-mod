# Traspaso de Daily Quest

Trabaja en `development/v1.2-trainers-journey`. El JAR remapeado está en `build/libs/daily-quest-1.2.0.jar`. La compilación aislada con Java 21 pasó 32 pruebas. Se verificaron el catálogo de 800 misiones, sus traducciones, los paquetes históricos y los diez hitos. [Balance](BALANCE.md) · [Pruebas anteriores en Minecraft](TESTING.md).

La entrega ahora conserva el sobrante de una pila y lo reserva al jugador. Las solicitudes de conexiones cerradas se descartan. Los cobros de misiones e hitos guardan la reserva antes de entregar premios. La prueba de cierre abrupto cubre esa reserva. Si el juego se interrumpe entre la reserva y la entrega, un administrador debe revisar el cobro antes de compensarlo manualmente.

Pendiente en Minecraft

- Instalar el JAR al cerrar la sesión abierta de `CASINO PRUEBAS`. Revisar la tarjeta dorada del nivel 30 y el cobro con inventario parcialmente lleno.
- Probar una sesión multijugador por red y un cierre durante la entrega real de objetos o CobbleDollars.
- Verificar la eclosión con una integración de crianza que emita `HATCH_EGG_POST`. El perfil no tiene un productor de eclosiones identificado.
