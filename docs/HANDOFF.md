# Traspaso de Daily Quest

1. Trabaja en `development/v1.2-trainers-journey`. La revisión del catálogo final parte de `368688e`. Consulta [el estado](PROJECT_STATE.md) y [el balance](BALANCE.md).
2. Usa `graphify-out/graph.json` y Serena para localizar el motor de filtros, la rotación y los eventos de Cobblemon. [Arquitectura](ARCHITECTURE.md) describe el estado que debe conservarse durante el siguiente ciclo.
3. El JAR remapeado está en `build/libs/daily-quest-1.2.0.jar`. Consulta [las pruebas](TESTING.md) antes de repetir QA.
4. Verifica la eclosión con una integración de crianza que emita `HATCH_EGG_POST`. El perfil comprobado carga el evento de Cobblemon 1.8.4F y carece de un productor de eclosiones identificado.
5. Queda por probar la conexión multijugador al servidor dedicado y la interrupción durante una entrega real de objetos o CobbleDollars. El arranque dedicado en GameTest y la interrupción del proceso de prueba tras reservar un hito tienen cobertura separada.
