# El atlas perdido · Traspaso

## 1.4.2 · Entrega del Atlas

Usa Java 21 y Gradle 8.14.3. El JAR remapeado en `build/libs/daily-quest-1.4.2.jar` incluye el arte. El paquete independiente de formato 34 reproduce las texturas y el índice para Minecraft 1.21.1. El cambio de selección de retratos requiere el cliente actualizado. Si se carga otro pack por encima, revisa sus sustituciones de `atlas/icons.json`.

Esta rama preserva la campaña de `2d648b0`. Antes de integrarla con `development/v1.4.2-fixes-and-art`, concilia los cambios de encuadre de `AtlasIcons` y las siete escenas modificadas en paralelo. Repite las pruebas del cliente y comprueba una partida aislada con servidor. El control actual se ejecutó desde el menú sin datos de progreso. Revisa el ajuste de los textos estrechos y distingue los requisitos de Liga que aún comparten edificio.

Mantén el JAR de esta revisión para comprobar la escala y la elección de escenas de Kanto. Al tocar el visor, revisa la estrella sobre alas y crestas y las vistas de 48 unidades a escala 3. Para otras escalas verifica la legibilidad en paneles pequeños.

## Actualización a 1.3.1

Usa Java 21 y Gradle 8.14.3 con `gradle clean test build`. Guarda el mundo con el cliente y el servidor cerrados. Instala el JAR remapeado en ambos lados. Al abrir un mundo con la campaña original de 1.3.0, comprueba que `config/cobbleverse_challenges/campaign.pre-1.3.1.json` conserva la definición anterior. Las campañas personalizadas mantienen sus objetivos. Para revertir todos los cambios, restaura la copia completa junto con el JAR anterior.

Quedan por probar dos clientes humanos simultáneos, las apariciones naturales en cada paquete y un corte de proceso durante la escritura de una entrega. El ensayo de reconexión emplea un servidor temporal en la interfaz local.

## Base 1.3.0

Compila con Java 21 y Gradle 8.14.3 mediante `gradle test build`. Instala la misma versión de Daily Quest en servidor y clientes. Guarda una copia del mundo antes de actualizar. El catálogo v6 respeta las definiciones personalizadas y guarda el anterior en `catalog.pre-v6.json`. El contenido de campaña se configura por mundo en `campaign.json`. Comprueba las apariciones legendarias de tu paquete con los complementos habituales de Cobbleverse. Las ramas opcionales no bloquean la historia.

## Referencia histórica de 1.2


La versión anterior se desarrolló en `development/v1.2-trainers-journey`. El JAR remapeado está en `build/libs/daily-quest-1.2.0.jar`. La revisión final desde `4c5dec6` dio GO con el catálogo de 800 misiones, los diez hitos y la progresión existentes. [Balance](BALANCE.md) · [Pruebas](TESTING.md).

Los hitos y las misiones guardan el paquete pendiente y escriben el saldo, el inventario y el recibo juntos en el NBT del jugador. Los objetos siguen pendientes hasta que haya espacio. La entrega se reanuda con el jugador conectado. Los niveles cobrados en builds anteriores conservan su estado y premios históricos. Ante una entrega incompleta de una build anterior, revisa el caso antes de compensar manualmente.

## Pendiente de lanzamiento

- Esperar la selección de fotografías antes de publicar en las tres plataformas.
- La eclosión manual queda fuera del cierre 1.2.0.
