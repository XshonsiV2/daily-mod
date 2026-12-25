# Estado de Daily Quest

## 1.4.2 · Revisión artística del Atlas

La rama `development/v1.4.2-art-overhaul` parte de `2d648b0`. Sus 498 texturas originales coinciden con el paquete entregado como base. El conjunto revisado suma 539 PNG con tres variantes variocolor, 32 medallas y cuatro retratos nuevos. El cambio afecta a los recursos y al cliente. El catálogo v7 de esta base contiene 774 encargos diarios y 262 semanales. Conserva 160 Crónicas, 294 entradas de Códice y 67 requisitos de acceso.

La revisión técnica pasó [las comprobaciones de cliente y JUnit](TESTING.md). La revisión artística sigue abierta. Quedan por contrastar la anatomía, los acabados de objetos y la posición de rutas secundarias de los mapas. La rama paralela de correcciones avanzó hasta `4c20487` durante este trabajo. Revisa [el traspaso](HANDOFF.md) antes de integrar.

Desde la primera entrega se revisaron 172 imágenes y se añadieron dos paisajes. Cambiaron las siluetas de 18 especies y 17 variantes, las paletas de otros 119 sprites y 11 retratos y nueve ilustraciones en total.

## 1.3.1 · Diario y campaña

La rama local `development/v1.3.1-polish` parte de `a51928f`. El artefacto remapeado es `build/libs/daily-quest-1.3.1.jar`. Se conservan 80 encargos permanentes y 1.000 rotativos. La interfaz comparte los 42 colores de 1.2. Consulta [pruebas y límites](TESTING.md) antes de distribuir la versión.

## Base 1.3.0

La rama `development/v1.3-lost-atlas` parte de `0fa045b`. El catálogo v6 contiene 1.000 misiones rotativas. El archivo de campaña independiente incorpora 80 misiones permanentes. El JAR para cliente y servidor se genera en `build/libs/daily-quest-1.3.0.jar`. Consulta [balance](BALANCE.md) y [pruebas](TESTING.md).

## Referencia de la versión anterior


Daily Quest 1.2.0 Trainer’s Journey tiene el catálogo final de 800 misiones en `development/v1.2-trainers-journey`. La revisión del banco bilingüe parte de `368688e`. El repositorio oficial es `XshonsiV2/daily-mod` y `downloads` contiene los binarios históricos.

Las fuentes declaran Minecraft 1.21.1, Yarn 1.21.1+build.3, Java 21, Loom 1.9.2, Fabric Loader 0.17.2, Fabric API 0.116.18+1.21.1, Cobblemon 1.8.4F y CobbleDollars 2.0.0+Beta-6.1. El repositorio usa Gradle 8.14.3 para QA y carece de Gradle Wrapper.

La rotación predeterminada asigna diez diarias y cinco semanales con una élite opcional. Las migraciones mantienen los tableros activos y conservan el XP acumulado. El JAR local está en `build/libs/daily-quest-1.2.0.jar`. Consulta [balance](BALANCE.md) y [pruebas](TESTING.md) para el detalle de cobertura.
