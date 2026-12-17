# Tello Mission Control Hub

Dos personas quieren controlar el mismo dron. A pide turno primero y lo recibe. B sigue viendo la batería y la altura mientras espera. Cuando A cede el turno, el servidor avisa a B de que ya puede mandar órdenes.

Puedes probarlo en tu ordenador con un simulador, que imita lo que hace el dron. El proyecto también puede conectarse a un Tello físico.

## Probar la demo en Windows con IntelliJ

Necesitas **JDK 21**. Descarga el proyecto desde la rama `main` y abre en IntelliJ la carpeta que contiene `Tello.cmd`. En el panel **Terminal**, comprueba la versión con `java -version`. También puedes usar tres ventanas de PowerShell abiertas en la carpeta del proyecto. [Descargar desde GitHub](https://github.com/MainJuanRamirez/TelloMissionControlHub2/tree/main) · [Manual desde cero](docs/primer-arranque-windows.md)

1. En la primera pestaña, ejecuta `.\Tello.cmd preparar`. La primera vez necesitas Internet para descargar las herramientas. El programa te pedirá una contraseña para los certificados y una para cada cuenta de la demo.
2. En la misma pestaña, ejecuta `.\Tello.cmd servidor` y escribe la contraseña de los certificados. Espera a que aparezca `Esperando conexiones...` y deja esa pestaña abierta.
3. Pulsa **+** dos veces para abrir otras dos pestañas. En cada una, ejecuta `.\Tello.cmd cliente`. Escribe primero la contraseña de los certificados y después el usuario y su contraseña. En la segunda pestaña entra con `alumno-a` y en la tercera con `alumno-b`. Cuando aparezca `WELCOME`, el cliente está conectado.

Antes de escribir una orden, mira en qué pestaña estás. El turno dura 60 segundos desde que se concede.

| Pestaña | Qué escribes | Qué verás |
| --- | --- | --- |
| 2 · A | `REQUEST_TURN` | `EVENT:TURN_ACTIVE`. A ya tiene permiso. |
| 3 · B | `REQUEST_TURN` | `WAITING:1`. B queda primero en la cola y sigue viendo los datos. |
| 3 · B | `COMMAND:battery?` | `ERROR:NOT_ACTIVE`. B todavía está esperando. |
| 2 · A | `COMMAND:battery?` | `RESULT:100`. A ha consultado la batería del simulador. |
| 2 · A | `RELEASE_TURN` | `TURN_RELEASED` en A y `EVENT:TURN_ACTIVE` en B. |
| 3 · B | `COMMAND:takeoff` | `RESULT:ok` y después `h=50`. El simulador está en el aire. |
| 3 · B | `COMMAND:land` | `RESULT:ok` y después `h=0`. El simulador vuelve al suelo. |

Si cambian la batería o la altura, aparece una nueva lectura. Puedes escribir `TELEMETRIA` para volver a ver el último dato. Si alguien sale de la cola y cambias de puesto, verás un aviso como `EVENT:QUEUE_POSITION:1`.

Para enseñar el historial, abre una cuarta pestaña de PowerShell con el servidor todavía en marcha y ejecuta:

```powershell
(Invoke-RestMethod http://127.0.0.1:8090/api/v1/history).entries
```

**Dos extras para cerrar la demo**

- **En vuelo** · Con el turno activo y una altura mayor que cero, escribe `COMMAND:baile` en el cliente. El dron gira como si dijera «no». Espera `BAILE_COMPLETADO` y aterriza con `COMMAND:land`. En el simulador, mira los cambios de rumbo en la pestaña 1. Para el Tello físico, lee antes la [guía del baile](docs/guia-tecnica.md#baile-del-tello).
- **En el suelo** · Cuando veas `h=0`, escribe `FIESTA` en cualquier cliente. Verás un dron animado y confeti durante siete segundos. Puedes cerrar la ventana con un clic. Es un efecto de pantalla que funciona sin turno y no envía órdenes al dron.

Al terminar, escribe `QUIT` en A y B. Después pulsa **Ctrl+C** en la pestaña del servidor para detenerlo junto con el simulador.

## Si te quedas atascado

- **Ves `PS C:\...>` en una pestaña de cliente.** El cliente se ha cerrado. Vuelve a ejecutar `.\Tello.cmd cliente` en esa pestaña.
- **Ves `ERROR:NOT_ACTIVE` cuando te toca enviar una orden.** Pide turno de nuevo con `REQUEST_TURN` y espera a `EVENT:TURN_ACTIVE`.
- **Ves `ERROR:TELEMETRY_UNAVAILABLE`.** El servidor está esperando datos recientes o una confirmación de aterrizaje. Mira los avisos en la primera pestaña.
- **Quieres probar con el Tello del aula.** Usa `.\Tello.cmd servidor-auto` y comprueba que aparece `Modo real`. Empieza con el aparato en el suelo. La ruta física se probó con un dispositivo emulado y queda validarla con el Tello del aula. [Prueba supervisada con el Tello](docs/guia-tecnica.md#comprobación-pendiente-con-el-tello-del-aula)

## Pruebas y documentación

- Para ejecutar las pruebas automáticas en Windows, escribe `.\gradlew.bat check`. En Linux también puedes ejecutar la prueba que abre el servidor y varios clientes. [Pruebas de integración](docs/guia-tecnica.md#arranque-manual-y-pruebas-de-integración)
- Para entender qué hace el servidor desde que A pide turno hasta que B puede mandar una orden, empieza por la guía técnica. [Guía técnica](docs/guia-tecnica.md)
- Para la entrega, la memoria explica la arquitectura, cómo viajan las órdenes, cómo se protegen y qué hemos probado. [Memoria técnica](docs/memoria-tecnica.md) · [Contrato OpenAPI](docs/openapi.yaml)
- Para consultar resultados de cada cambio y las decisiones sobre las cuentas y la conexión segura, abre el seguimiento y el diseño de seguridad. [Seguimiento](docs/seguimiento.md) · [Diseño de seguridad](docs/diseno-seguridad-tcp.md)
