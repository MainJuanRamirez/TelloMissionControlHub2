# Seguimiento del proyecto

## Estado inicial revisado

Rama de origen `feature/turn-management`, commit `ce74bc200001c0d0db586ace8584c14e136d52ca`. Rama local de revisión `feature/arranque-simulado`. El historial muestra primero UDP, luego el broker TCP concurrente y, por último, los turnos y la difusión de telemetría. La rama no incluía documentación técnica. Se usaron el enunciado para los requisitos, la rúbrica para las evidencias y el manual como referencia del equipo físico. La nota de contexto anterior al trabajo en estas ramas describe propuestas y comprobaciones históricas; el código de la revisión determina el estado del repositorio.

| RA | Presente en la base según el código | Pendiente en la base |
| --- | --- | --- |
| RA1 | Detector UDP, ProcessBuilder, captura de salida y hook de la JVM. | `Main.kt` espera cinco segundos y no arranca el broker. La ruta `java.exe` solo sirve en Windows. |
| RA2 | Cola FIFO con Mutex, caducidad de 60 s, StateFlow, SharedFlow y aviso de muestra caducada. | El watchdog solamente registra cambios de estado. Falta la actuación prevista en el enunciado. |
| RA3 | Broker TCP local, receptor UDP local y consultas UDP del simulador. El código de emisión periódica quedó en el archivo del cliente, bajo el paquete `simulator`, fuera del punto de entrada que lanza el broker. | Cliente TCP de consola, recorrido integrado y comprobación con el dispositivo físico. |
| RA4 | Sin API HTTP ni contrato en esta revisión. | Diseñar el contrato OpenAPI antes de implementar los endpoints. |
| RA5 | Identificador UUID por conexión y comprobación de titular para liberar un turno. | TLS, autenticación, almacenamiento con sal y token UUID de piloto. El identificador de conexión no actúa como credencial. |

La recepción de un datagrama manual en IntelliJ fue comunicada por el equipo. Las pruebas existentes examinan la cola, peticiones concurrentes, avisos de titular y difusión de una muestra; no recorren UDP, TCP y el proceso hijo de extremo a extremo.

## Hito de simulación integrado

- **RA1.** `Main.kt` arranca el broker y gestiona la JVM hija. Se añadió `--simulated` y selección de ejecutable según el sistema. Linux verificado. Windows e IntelliJ están pendientes de ejecución.
- **RA2.** Se conservó el gestor de turnos y el protocolo. Se verificaron la cola de dos clientes y el cambio del watchdog a telemetría activa. Quedan pendientes una prueba integrada de 60 s y una de transición a telemetría caducada. La actuación ante pérdida de comunicación pertenece a otro hito.
- **RA3.** El modo simulado publica datos por UDP y el cliente los recibe por TCP. El broker y el receptor de telemetría siguen limitados a la interfaz local. La detección y la recepción con el Tello físico quedan pendientes.
- **RA4 y RA5.** Sin cambios funcionales. El contrato OpenAPI, HTTP, TLS, credenciales con sal y token siguen pendientes.

### Evidencias ejecutadas en Linux con JDK 21

| Comando | Resultado |
| --- | --- |
| `bash gradlew --no-daemon check` en el estado inicial | `BUILD SUCCESSFUL`. Se ejecutaron las pruebas de turnos y publicación. |
| `bash gradlew --no-daemon clean check installDist` con los cambios | `BUILD SUCCESSFUL`. Cinco casos, cero fallos, cero errores y cero omitidos. Se generaron los lanzadores de Linux y Windows. |
| `python3 scripts/prueba-simulacion.py` | Dos muestras en cada cliente. `PONG`, `TURN_GRANTED`, `WAITING:1`, `TURN_RELEASED`, `EVENT:TURN_ACTIVE` y `BYE` observados. El PID del hijo desapareció tras SIGTERM y también cuando el broker falló al abrir el puerto TCP ocupado. |
| `printf 'PING\nQUIT\n' \| bash gradlew --offline --no-daemon --console=plain runClient` con el broker iniciado | `BUILD SUCCESSFUL`. Se observaron `WELCOME`, `PONG` y `BYE`. Llegó un evento de telemetría que coincidió con el cierre. |
| `git diff --check` | Sin avisos de espacios o finales de línea. |

En Cloud se usó el JDK 21 preparado y el almacén de certificados y proxy del entorno para el Wrapper. En la instalación habitual de Windows basta con seleccionar el JDK y usar el Wrapper del repositorio.

### Comprobación pendiente en Windows e IntelliJ

Seguid el [README](../README.md) con dos clientes. Pedid turno desde ambos, liberad el primero y comprobad el aviso del segundo. Desde PowerShell, anotad el PID que anuncia el broker de la distribución, cerrad con Ctrl+C y ejecutad `Get-Process -Id <PID> -ErrorAction SilentlyContinue`, sustituyendo `<PID>` por el número. El comando debe quedar sin salida. Si PowerShell pregunta si debe terminar el archivo por lotes, confirmad y repetid la comprobación. Para ejecutar la ruta de consola en Windows con el mismo JDK del IDE, comprobad que `JAVA_HOME` apunta al JDK 21 antes de ejecutar el Wrapper.
### Siguiente hito propuesto

Revisar el recorrido en pareja y automatizar la caducidad de turno y la transición del watchdog a estado caducado. Después, diseñar el contrato OpenAPI con los endpoints del enunciado antes de escribir el servidor HTTP. Confirmad en el aula las pruebas que podrá realizar cada integrante con el Tello físico.
