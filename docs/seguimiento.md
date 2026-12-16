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
- **RA2.** Se conservó el gestor de turnos y el protocolo. Se verificaron la cola de dos clientes y el cambio del watchdog a telemetría activa. El hito de caducidades amplía esta verificación con el turno de 60 s y la recuperación de la telemetría. La actuación ante pérdida de comunicación pertenece a otro hito.
- **RA3.** El modo simulado publica datos por UDP y el cliente los recibe por TCP. El broker y el receptor de telemetría siguen limitados a la interfaz local. La detección y la recepción con el Tello físico quedan pendientes.
- **RA4 y RA5.** El hito de simulación no incluyó cambios de API ni de seguridad.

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

## Hito de caducidades

El script de integración usa el plazo real de 60 s. Durante ese turno, ambos clientes envían `PING`. Se espera la reasignación y se comprueba que el cliente anterior ya no pueda liberar el turno. A continuación, se pausa y reanuda el simulador para observar el paso del watchdog de telemetría activa a caducada y de vuelta a activa.

| Comprobación en Linux con JDK 21 | Resultado |
| --- | --- |
| `bash gradlew --offline --no-daemon clean check installDist` | `BUILD SUCCESSFUL`. Cinco pruebas ejecutadas, sin fallos ni omisiones. |
| `python3 scripts/prueba-simulacion.py` | A recibió el turno por caducidad tras 60,02 s. B recibió `ERROR:NOT_ACTIVE`. El watchdog registró cinco segundos sin telemetría y volvió a activo tras reanudar el simulador. Los dos escenarios de cierre del hijo también pasaron. |

En Windows e IntelliJ podéis reproducir el turno de 60 s abriendo dos clientes, pidiendo turno desde ambos y enviando `PING` en los dos antes de cada bloque de 30 s. Sin liberar el turno, el segundo cliente debe recibir `EVENT:TURN_ACTIVE`; al enviar `RELEASE_TURN` desde el primero debe llegar `ERROR:NOT_ACTIVE`. La prueba automática de pausa y reanudación usa señales de Linux.

## Hito de contrato OpenAPI (RA4)

El [contrato OpenAPI 3.1](openapi.yaml) recoge los tres GET exigidos por el enunciado para la cola, el historial y la telemetría. Se decidió devolver HTTP 200 para los estados sin datos, usar UTC en las marcas temporales y conservar la última muestra aunque caduque. La temperatura y la velocidad serán `null` cuando el origen no las proporcione.

| Comprobación | Resultado |
| --- | --- |
| `PYTHONPATH=/tmp/tello-openapi-validator python3 -m openapi_spec_validator docs/openapi.yaml` con `openapi-spec-validator==0.7.2` | `docs/openapi.yaml: OK`. |
| Validación directa con `jsonschema.Draft202012Validator` y comprobación de formatos | Ocho ejemplos válidos. Cinco casos inválidos rechazados, incluidos batería superior al 100 %, fecha incompleta y combinaciones incompatibles de estado y muestra. |
| `git diff --check` | Sin avisos. |

Para repetir la validación del documento fuera de Cloud, instala `openapi-spec-validator==0.7.2` en un entorno virtual Python y ejecuta `python -m openapi_spec_validator docs/openapi.yaml` desde la raíz. La comprobación del documento se complementa con las peticiones del hito HTTP.

## Hito de servicio HTTP (RA4)

Se integró `HttpServer` en el proceso del broker, con consultas locales en `127.0.0.1:8090`. La cola se consulta como una instantánea del gestor de turnos y el historial de consultas simuladas se mantiene en memoria. La telemetría conserva la última muestra y su hora UTC aunque caduque. Las consultas de batería y altura solo salen hacia el simulador local, con un turno activo. El contrato de consulta HTTP se mantiene en [openapi.yaml](openapi.yaml).

| Comprobación en Linux con JDK 21 | Resultado |
| --- | --- |
| `bash gradlew --no-daemon check installDist` | `BUILD SUCCESSFUL`. Seis pruebas pasaron, incluida la de HTTP inicial, método incorrecto y ruta desconocida. |
| `python3 scripts/prueba-simulacion.py` | Cola y cambio de piloto verificados. El cliente en espera no generó entradas. Las dos consultas aceptadas se registraron en orden. Se observó `active → stale → active`, caducidad del turno tras 60,08 s y cierre del hijo. |
| Validación de los JSON capturados por el script con `jsonschema.Draft202012Validator` y los esquemas 200 de OpenAPI | Nueve respuestas reales válidas: tres de cola, tres de historial y tres de telemetría. |

## Hito de diseño de seguridad TCP (RA5)

El [diseño](diseno-seguridad-tcp.md) especifica cómo preparar confianza TLS, autenticar cada conexión con el fichero de cuentas y autorizar consultas con un UUID por turno. Incluye la migración del protocolo, el alcance del servicio HTTP de solo consulta y los casos pendientes con broker y cliente reales. El código de la aplicación sigue en el estado del hito HTTP.

| Comprobación en Linux con JDK 21 | Resultado |
| --- | --- |
| `java scripts/PruebaTls.java <carpeta-de-los-almacenes>` con PKCS#12 generados por `keytool` | TLS 1.3 y byte recibido en la conexión de confianza. La negociación fue rechazada con nombre distinto y sin confianza en el certificado. |
| `git diff --check` | Sin avisos. |

## Comentarios en el código e integración TLS

Los archivos propios de Kotlin, las pruebas y los scripts incluyen comentarios que explican su tarea y las partes menos evidentes del recorrido. Los comentarios también cubren la configuración del proyecto que mantenemos directamente. El README conserva las instrucciones de arranque y añade las cuatro variables TLS según el programa.

El broker usa `SSLServerSocket` y el cliente verifica el certificado y su dirección con `SSLSocket`. El broker espera la negociación antes de ofrecer el saludo. La API HTTP de consultas continúa en la interfaz local y el simulador sigue comunicándose por UDP. En esta fase todavía no se solicitan credenciales de usuario ni se emiten tokens.

| Comprobación en Linux con JDK 21 | Resultado |
| --- | --- |
| `bash gradlew --offline --no-daemon check installDist` | `BUILD SUCCESSFUL`. Seis pruebas pasaron y se generó la distribución. |
| `python3 scripts/prueba-simulacion.py` | Ambos clientes negociaron TLS 1.3. Se rechazaron TCP en texto plano, un nombre distinto y un certificado sin confianza. Pasaron los recorridos de cola, historial, telemetría y cierre. |
| Validación de los JSON del recorrido con `jsonschema.Draft202012Validator` | Nueve respuestas HTTP cumplieron OpenAPI. |
| Comprobación de enlaces locales y `git diff --check` | Enlaces válidos y ningún aviso. |

## Hito de autenticación de cuentas

El cliente envía la identificación una vez verificado el certificado TLS. El broker lee el archivo indicado en `TELLO_ACCOUNTS_FILE`, comprueba el resumen SHA-256 con la sal de esa cuenta y habilita turnos y avisos solo después de responder `AUTH_OK`. La herramienta `CreateAccountsKt` pide contraseñas en una terminal, escribe solo resúmenes y sales y evita sobrescribir un archivo existente. Las cuentas se cargan al arrancar. [Preparación de cuentas y arranque](primer-arranque-windows.md).

| Comprobación en Linux con JDK 21 | Resultado |
| --- | --- |
| `bash gradlew --offline --no-daemon check installDist` | `BUILD SUCCESSFUL`. Siete pruebas sin fallos, incluida la verificación del archivo de cuentas y de peticiones inválidas. |
| Herramienta `security.CreateAccountsKt` desde una terminal de prueba | Creó dos cuentas con sales diferentes, sin contraseña en el archivo. Se comprobó el permiso `0600` en Linux y se rechazó sobrescribir el archivo. |
| `python3 scripts/prueba-simulacion.py` | Dos clientes válidos y seis intentos rechazados: comando anticipado, contraseña incorrecta, cuenta desconocida, JSON inválido, línea demasiado larga y línea incompleta. Pasaron los recorridos de cola, historial, telemetría y cierre. |
| Validación de los JSON capturados por el script con `jsonschema.Draft202012Validator` | Nueve respuestas HTTP siguieron cumpliendo los esquemas de OpenAPI. |

## Hito de token de turno y demostración en Windows

El permiso del turno se concede a una conexión concreta. El cliente recibe el UUID por TLS, lo adjunta a las consultas simuladas y solo muestra el aviso de turno activo. El broker rechaza los UUID incorrectos, caducados y de otro cliente antes de consultar por UDP. Los comentarios del [gestor](../src/main/kotlin/server/TurnManager.kt), del [cliente](../src/main/kotlin/client/TelloClient.kt) y del [manejador TCP](../src/main/kotlin/server/ClientHandler.kt) explican el recorrido dentro del propio código.

El [README](../README.md) empieza ahora con la ruta de Windows desde la terminal de IntelliJ. `Tello.cmd` llama al lanzador Kotlin, que prepara los certificados y las cuentas fuera de Git y arranca los procesos con las rutas necesarias. La integración con señales de Linux queda como referencia de pruebas en la guía técnica.

| Comprobación en Linux con JDK 21 | Resultado |
| --- | --- |
| `bash gradlew --offline --no-daemon check installDist` | `BUILD SUCCESSFUL`. Ocho pruebas sin fallos, incluida la revocación por caducidad, liberación y desconexión. |
| `python3 scripts/prueba-simulacion.py` | Un token incorrecto produjo `ERROR:INVALID_TOKEN` sin registrar una consulta. Las consultas con el código correcto devolvieron batería y altura. Pasaron la caducidad, la telemetría y el cierre. |
| Respuestas HTTP capturadas por la integración | Diez respuestas cumplen los esquemas de OpenAPI. |
| Entradas `preparar`, `servidor` y `cliente` del lanzador Kotlin, probadas desde una terminal de Linux | Se crearon y reutilizaron los archivos de la demo. Se inició sesión, se obtuvo `RESULT:100` y Ctrl+C cerró el simulador. La ejecución de `Tello.cmd` y de IntelliJ en Windows queda pendiente. |

## Pausa y recuperación cuando faltan muestras

En modo simulado, el broker comprueba si la última muestra tiene menos de cinco segundos. Mientras espera una muestra reciente, la cola conserva el orden y no tiene titular. Si ya había un turno, se revoca y su titular queda primero. Al recuperar la señal, la primera persona de la cola recibe un token nuevo y otros 60 segundos. La consulta HTTP de telemetría conserva la última muestra y muestra `stale` mientras está caducada. El código que decide estos pasos está comentado dentro de [TurnManager.kt](../src/main/kotlin/server/TurnManager.kt).

| Comprobación en Linux con JDK 21 | Resultado |
| --- | --- |
| `bash gradlew --offline --no-daemon check` | Nueve pruebas sin fallos. La nueva prueba comprueba la espera antes de la primera muestra, la revocación del permiso, el orden de la cola y el rechazo del código anterior al recuperarse. |

| `python3 scripts/prueba-simulacion.py` | La consulta falló con `ERROR:TELEMETRY_UNAVAILABLE` durante la pausa y no creó una entrada en el historial. Al reanudar, la cola conservó el orden y se pudo consultar la batería otra vez. También pasaron la caducidad normal y el cierre. |
| Validación de los JSON capturados por el script | Dieciséis respuestas HTTP conformes con los esquemas de OpenAPI. |

La demo prueba la suspensión de consultas sin señal. El Tello físico y su aterrizaje automático quedan pendientes de implementación y validación. En Windows, el arranque de la demo sigue descrito en el [README](../README.md#probar-la-demo-en-windows-con-intellij).

## Aterrizaje de seguridad en el simulador

La demo incluye `COMMAND:takeoff` y `COMMAND:land` para el titular del turno. Cuando caducan las muestras y el dron simulado podría estar en el aire, el broker suspende los turnos y recuerda que queda un aterrizaje pendiente. Aunque vuelva la señal, no concede un turno hasta que el simulador confirme con `ok` la orden de aterrizaje. El [código comentado](../src/main/kotlin/server/FlightSession.kt) explica el bloqueo, el reintento y el registro en el historial.

| Comprobación en Linux con JDK 21 | Resultado |
| --- | --- |
| `bash gradlew --offline --no-daemon check installDist` | Diez pruebas sin fallos. La nueva prueba comprueba un despegue sin confirmación y dos reintentos de aterrizaje sin respuesta antes de confirmar la recuperación. |
| `python3 scripts/prueba-simulacion.py` | El simulador llegó a 50 cm. Al pausarlo, la consulta se rechazó y se mantuvo la cola. Tras reanudarlo, el broker confirmó el aterrizaje y la telemetría mostró 0 cm. La orden del watchdog apareció en el historial antes de la nueva consulta del titular. |
| Validación de los JSON capturados por el script | Dieciséis respuestas HTTP conformes con el contrato OpenAPI. |

El aterrizaje automático del Tello físico y la ejecución de la demo desde Windows e IntelliJ siguen pendientes de verificación.

## Cierre de la implementación y la entrega

El modo automático detecta el Tello o abre el simulador. La ruta física ya conecta las órdenes autorizadas con UDP 8889 y recibe la telemetría por UDP 8890. El vigilante solicita aterrizar al perder la señal durante el vuelo. En esa ruta solo se recupera el turno después de que llegue la respuesta `ok` y una lectura posterior de altura cero. El arranque del simulador para la presentación sigue disponible con `Tello.cmd servidor`.

| Comprobación | Resultado |
| --- | --- |
| `bash gradlew --offline --no-daemon check installDist` | Doce pruebas ejecutadas, sin fallos ni omisiones. Se generó la distribución. |
| `TelloModeTest` | Interpretó una muestra con temperatura y velocidad, y probó con UDP local el envío autorizado y el aterrizaje. Rechazó tanto una consulta sin permiso como una lectura de suelo anterior a la confirmación. |
| `python3 scripts/prueba-simulacion.py` | Pasaron la autenticación, los turnos, la caducidad, el vuelo, el aterrizaje de seguridad y el cierre. |
| Contrato OpenAPI y respuestas de la prueba integrada | Se validó el YAML y se comprobaron dieciséis respuestas HTTP reales de la demo. |

La [memoria técnica](memoria-tecnica.md) reúne la arquitectura, los protocolos, el contrato HTTP, las decisiones y las pruebas. [Comprobación pendiente con el Tello del aula](guia-tecnica.md#comprobación-pendiente-con-el-tello-del-aula). La ejecución de la demo en Windows e IntelliJ también queda pendiente de prueba en ese equipo.

## Órdenes de movimiento y diagrama de tareas

El cliente ya permite desplazarse y girar. Servidor y simulador usan una lista común de órdenes y comprueban los límites del SDK antes de aceptar sus cantidades. Las órdenes siguen sujetas al permiso del turno. El simulador registra su posición y rumbo, y la memoria incluye un dibujo de las tareas que se ejecutan a la vez.

| Comprobación | Resultado |
| --- | --- |
| Gradle con JDK 21 | Trece pruebas ejecutadas sin fallos. El Tello emulado recibió una orden de avance autorizada y el aterrizaje de seguridad. |
| Demo integrada | El titular avanzó 30 cm, giró 90 grados y volvió a avanzar 20 cm. La consola mostró x=30 cm, y=20 cm y rumbo de 90 grados. El otro cliente recibió el rechazo y una orden fuera de los límites también se rechazó. |
| OpenAPI | Se comprobó el contrato y las dieciséis respuestas HTTP de la demo. |

La prueba presencial desde Windows e IntelliJ y los movimientos con el Tello del aula siguen pendientes.

## Espera del observador y preparación de la entrega

Tras identificarse, el cliente puede recibir telemetría y esperar en la cola sin escribir. En la prueba integrada con dos clientes en Linux, el segundo recibió el turno a los 60,11 segundos sin que ninguno enviara mensajes durante la espera. El antiguo titular pudo enviar otra solicitud y el servidor confirmó que ya no tenía el turno. Pasaron las 13 pruebas de Gradle y el recorrido completo del simulador.

En el [manual de Windows](primer-arranque-windows.md) está el paso para repetir la espera con dos clientes en IntelliJ. La ejecución presencial de ese paso queda pendiente.

## Comprobación final de los criterios de evaluación

Las 13 pruebas de Gradle con Java 21 pasaron. También se ejecutó el recorrido completo en Linux con dos clientes.

| Criterio | Evidencia |
| --- | --- |
| RA1 · Procesos y detección | Sin un Tello conectado, el modo automático arrancó el simulador con `ProcessBuilder`. El proceso hijo terminó al detener el servidor. También se comprobó su cierre al fallar el arranque por puerto ocupado. |
| RA2 · Concurrencia | Las pruebas cubren la cola por orden de llegada, las solicitudes simultáneas y el reparto de telemetría. En la demo el turno pasó al segundo cliente tras 60 segundos sin que escribiera. También se observó el aterrizaje simulado tras perder la telemetría. |
| RA3 · TCP y UDP | Dos clientes se conectaron por TCP con TLS. El simulador recibió órdenes por UDP 8889 y envió telemetría por UDP 8890. Las pruebas de Gradle recorren también la ruta con un Tello emulado. |
| RA4 · API | El contrato OpenAPI se añadió en `06fccaa`, antes de la implementación HTTP de `212c609`. Las 16 respuestas de cola, historial y telemetría capturadas en la demo cumplieron sus esquemas. |
| RA5 · Seguridad | Las pruebas cubren contraseñas con SHA-256 y una sal por cuenta, conexiones y certificados TLS, accesos inválidos y rechazo de órdenes sin un código de turno vigente. |

La memoria técnica tiene seis páginas y el guion incluye el recorrido de 12 minutos del enunciado. Quedan la prueba en Windows e IntelliJ, la validación con el Tello del aula, la revisión entre los dos integrantes en GitHub y la defensa oral.
