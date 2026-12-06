# Traspaso de Daily Quest

1. Confirma `development/v1.2-trainers-journey` y la base `583426a` en [el estado](PROJECT_STATE.md).
2. Consulta `graphify-out/graph.json` y Serena para navegar los símbolos. [Arquitectura](ARCHITECTURE.md) describe la migración, el guardado y la integración con Cobblemon.
3. Usa el JAR de `build/libs/daily-quest-1.2.0.jar` con Java 21. La evidencia del cliente y la cobertura de casos están en [las pruebas](TESTING.md).
4. Queda pendiente ampliar la prueba de juego a bayas, eclosión, curación, combate contra PNJ y multijugador en servidor dedicado. Las firmas de eventos corresponden al JAR fijado de Cobblemon 1.8.4F.
5. El guardado reserva cada cobro antes de entregar el premio. Queda por verificar el comportamiento ante un cierre abrupto durante la entrega de objetos o CobbleDollars. El detalle de esa ventana está en [las decisiones](DECISIONS.md).
