# Tello Mission Control Hub

El proyecto deja que dos personas compartan un dron por turnos. Para la demo, el servidor arranca un dron simulado y los clientes ven su batería y altura. Puedes probarlo en tu ordenador sin tener el Tello a mano.

> **¿No ves los comentarios en GitHub?** En la lista de ramas elige [`feature/arranque-simulado`](https://github.com/MainJuanRamirez/TelloMissionControlHub2/tree/feature/arranque-simulado). Si tienes el proyecto en IntelliJ, actualiza esa misma rama y abre los archivos enlazados en [Dónde leer el código](#dónde-leer-el-código).

## Arrancar en Windows desde IntelliJ

Necesitas **JDK 21**. Abre en IntelliJ la carpeta que contiene `Tello.cmd` y entra en **Terminal**. Los comandos de esta guía se escriben en esa pestaña.

### 1. Preparar la demo una vez

```powershell
.\Tello.cmd preparar
```

El programa te pide tres contraseñas que eliges tú: una para proteger los certificados y una para cada cuenta, `alumno-a` y `alumno-b`. Al escribirlas no aparecen caracteres en pantalla. El comando prepara todo fuera del repositorio, en la carpeta `.tello-mission-control` de tu usuario de Windows. Si vuelves a ejecutarlo, compila el código actualizado y reutiliza las cuentas existentes.

### 2. Abrir el servidor

```powershell
.\Tello.cmd servidor
```

Introduce la **contraseña de los certificados**. Cuando aparezca `Esperando conexiones...`, deja esa pestaña abierta. El servidor ya ha arrancado el simulador.

### 3. Abrir dos clientes y probar un turno

Abre una **pestaña nueva** con el botón **+** de Terminal y ejecuta:

```powershell
.\Tello.cmd cliente
```

Introduce la contraseña de los certificados y después el usuario `alumno-a` y su contraseña. Cuando veas `WELCOME`, puedes esperar a que lleguen las líneas con batería y altura. Abre otra pestaña y repite el paso con `alumno-b`.

| Escribe esto | Qué verás |
| --- | --- |
| `REQUEST_TURN` en la pestaña de `alumno-a` | `TURN_GRANTED` y `EVENT:TURN_ACTIVE`. Ya tiene el turno. |
| `REQUEST_TURN` en la pestaña de `alumno-b` | `WAITING:1`. Es el primero de la cola. |
| `COMMAND:battery?` en la pestaña de `alumno-a` | `RESULT:100`. El cliente adjunta el token del turno automáticamente. |
| `RELEASE_TURN` en la pestaña de `alumno-a` | La pestaña de `alumno-b` muestra `EVENT:TURN_ACTIVE`. |

El turno dura 60 segundos. Si una pestaña del cliente se cierra tras 30 segundos sin escribir, ábrela de nuevo; durante la demo puedes escribir `PING` para mantenerla conectada.

Escribe `QUIT` para cerrar cada cliente. Para cerrar la demo, pulsa **Ctrl+C** en la pestaña del servidor. Si quieres consultar quién tiene el turno desde otra pestaña, usa `Invoke-RestMethod http://127.0.0.1:8090/api/v1/queue`.

### Ver despegar y aterrizar el simulador

Con el turno activo, escribe `COMMAND:takeoff`. Verás `RESULT:ok` y la altura del simulador subirá a 50 cm. Escribe `COMMAND:land` para volver a 0 cm. Si el servidor pierde las muestras durante el despegue, mantiene la cola en pausa hasta que el simulador confirme el aterrizaje.

## Dónde leer el código

Sigue este orden. Los comentarios están dentro de los archivos y explican el paso que vas a ver cuando ejecutas la demo.

1. [Main.kt](src/main/kotlin/server/Main.kt) elige el modo simulado, arranca el simulador y lo detiene al cerrar.
2. [TelloClient.kt](src/main/kotlin/client/TelloClient.kt) envía lo que escribes y recibe los avisos del servidor. Guarda el token del turno sin mostrarlo en pantalla.
3. [ClientHandler.kt](src/main/kotlin/server/ClientHandler.kt) comprueba el inicio de sesión y responde a cada cliente.
4. [TurnManager.kt](src/main/kotlin/server/TurnManager.kt) lleva la lista de espera y cambia el permiso cada vez que cambia el turno.
5. [TelloSimulator.kt](src/main/kotlin/simulator/TelloSimulator.kt) mantiene la altura de la demo. [SimulatorFlight.kt](src/main/kotlin/server/SimulatorFlight.kt) pide aterrizar si se pierde la señal con el simulador en el aire.

## Si un paso falla

| Mensaje o problema | Qué comprobar |
| --- | --- |
| Java no se encuentra o la versión es incorrecta | Usa JDK 21 y comprueba su versión con `java -version` en la terminal de IntelliJ. |
| `Primero ejecuta Tello.cmd preparar` | Vuelve al paso 1 desde la carpeta del proyecto. |
| La contraseña de los certificados es incorrecta | Es la que elegiste en el paso 1 antes de crear `alumno-a` y `alumno-b`. |
| Se rechaza la conexión | Abre primero el servidor y espera a que diga `Esperando conexiones...`. |
| Se rechaza el inicio de sesión | Usa `alumno-a` o `alumno-b` con su propia contraseña de cuenta. |
| Ves `ERROR:TELEMETRY_UNAVAILABLE` | El simulador todavía no envía datos recientes. El servidor guarda la cola y vuelve a avisar con `EVENT:TURN_ACTIVE` cuando recupera un turno. |
| El puerto está ocupado | Cierra la demo anterior en la pestaña donde la arrancaste y vuelve a abrir el servidor. |

## Pruebas y documentación del proyecto

- En Windows, ejecuta `.\gradlew.bat check` para las pruebas automáticas de Kotlin.
- [Guía técnica](docs/guia-tecnica.md), [seguimiento y resultados](docs/seguimiento.md), [contrato OpenAPI](docs/openapi.yaml) y [diseño de seguridad](docs/diseno-seguridad-tcp.md).
- [Arranque manual y pruebas de Linux](docs/guia-tecnica.md#arranque-manual-y-pruebas-de-integración). Linux se usa para la validación del entorno Cloud, incluida la prueba que pausa el simulador. Para usar la demo en Windows basta con los pasos de arriba.
