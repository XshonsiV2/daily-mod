# El atlas perdido · 1.3

Compila con Java 21 y Gradle 8.14.3 mediante `gradle test build`. Instala la misma versión de Daily Quest en servidor y clientes. Guarda una copia del mundo antes de actualizar. El catálogo v6 respeta las definiciones personalizadas y guarda el anterior en `catalog.pre-v6.json`. El contenido de campaña se configura por mundo en `campaign.json`. Comprueba las apariciones legendarias de tu paquete con los complementos habituales de Cobbleverse. Las ramas opcionales no bloquean la historia.

## Referencia histórica de 1.2


La versión anterior se desarrolló en `development/v1.2-trainers-journey`. El JAR remapeado está en `build/libs/daily-quest-1.2.0.jar`. La revisión final desde `4c5dec6` dio GO con el catálogo de 800 misiones, los diez hitos y la progresión existentes. [Balance](BALANCE.md) · [Pruebas](TESTING.md).

Los hitos y las misiones guardan el paquete pendiente y escriben el saldo, el inventario y el recibo juntos en el NBT del jugador. Los objetos siguen pendientes hasta que haya espacio. La entrega se reanuda con el jugador conectado. Los niveles cobrados en builds anteriores conservan su estado y premios históricos. Ante una entrega incompleta de una build anterior, revisa el caso antes de compensar manualmente.

## Pendiente de lanzamiento

- Esperar la selección de fotografías antes de publicar en las tres plataformas.
- La eclosión manual queda fuera del cierre 1.2.0.
