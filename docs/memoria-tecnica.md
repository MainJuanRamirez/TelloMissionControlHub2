# Tello Mission Control Hub

**Memoria técnica · DAM · Módulo 0490**

## 1. Objetivo y alcance

El proyecto permite que varias personas compartan un dron sin darle órdenes contradictorias. Cada cliente puede ver los datos, pero solo quien tiene el turno puede enviar una orden. El servidor central, llamado *broker* en el código, coordina la cola, comprueba los permisos y conserva un historial durante la ejecución.

La aplicación se ha escrito en Kotlin para Java 21. Tiene un modo simulado para la demostración y un modo automático para el aula. En modo automático, el servidor intenta reconocer el Tello en su Wi-Fi. Si no responde, lanza el simulador. La demostración se puede hacer enteramente con el simulador, tal como permite el enunciado.

**Alcance de la comprobación.** En Linux se ejecutaron las pruebas automatizadas y una demostración con dos clientes reales conectados al simulador. La ruta UDP para el Tello se probó con un dispositivo emulado. La ejecución en Windows e IntelliJ y la prueba con un Tello físico siguen pendientes.

**Dónde consultar los detalles.** El [manual de primer arranque](primer-arranque-windows.md) guía la demostración desde cero. El [seguimiento](seguimiento.md) recoge los resultados de cada hito y la [guía técnica](guia-tecnica.md) amplía el recorrido por el código.

## 2. Arquitectura y procesos

```text
Cliente A ─┐                                   ┌─ Tello físico
           ├─ TCP cifrado ─► Servidor ── UDP ──┤
Cliente B ─┘                 │                 └─ Simulador (proceso hijo)
                             └─ HTTP local para consultar el estado
```

Los clientes y el servidor se ejecutan como programas separados. El simulador, si hace falta, se inicia desde el servidor con `ProcessBuilder`. Java identifica ese proceso con un PID. El servidor lee la salida del simulador en un hilo aparte y lo detiene durante el cierre normal. Si falla el arranque del servidor después de lanzar el simulador, también ejecuta la limpieza.

En el servidor hay tareas que avanzan por separado. Una espera conexiones, otra escucha las muestras del dron y otras revisan el plazo de los turnos y el estado de la telemetría. Cada cliente conectado tiene una tarea que lee sus peticiones y otras que le envían los avisos de cambio de turno y las muestras. Así, los clientes pueden ver la batería aunque nadie esté escribiendo en su consola.

**Tareas que avanzan a la vez dentro del servidor**

```text
Servidor
├─ Aceptar clientes TCP
│  └─ Por cliente: leer órdenes y enviar avisos
├─ Escuchar muestras UDP ─► repartir batería y altura
├─ Revisar turnos y falta de señal ─► aterrizar si procede
└─ Atender consultas HTTP ─► cola, historial y última muestra
```

**Archivos clave.** [Main.kt](../src/main/kotlin/server/Main.kt) elige el modo. [BrokerServer.kt](../src/main/kotlin/server/BrokerServer.kt) reúne las tareas. [ProcessManager.kt](../src/main/kotlin/simulator/ProcessManager.kt) arranca y cierra el simulador.

## 3. Protocolo entre cliente y servidor

El cliente abre TCP en el puerto `5000` del mismo ordenador. El canal se cifra con TLS. Los mensajes de aplicación son líneas de texto UTF-8. Primero se identifica la cuenta y luego se habilitan las peticiones y los avisos.

- `AUTH:{…}` lleva usuario y contraseña por el canal cifrado. `AUTH_OK` y `WELCOME` anuncian que el acceso es válido. Si falla, el servidor envía `ERROR:AUTH_FAILED` y cierra.
- `REQUEST_TURN` devuelve `TURN_GRANTED` o `WAITING:n`. Si cambia tu posición en la cola, llega `EVENT:QUEUE_POSITION:n`. Cuando se obtiene el turno, llega `EVENT:TURN_ACTIVE;TOKEN:<uuid>`. El cliente muestra el aviso y guarda el permiso sin mostrar su valor.
- `COMMAND:battery?;TOKEN:<uuid>` es un ejemplo de orden enviada por el cliente. También se aceptan `height?`, `takeoff` y `land`, y movimientos como `forward 30` o `cw 90`. El usuario escribe solo el comando y el cliente añade el token.
- `RELEASE_TURN` devuelve el turno. `EVENT:TURN_REVOKED` avisa al cliente cuando pierde el permiso. `PING` / `PONG` permite comprobar la conexión. `QUIT` / `BYE` la cierra.
- `EVENT:TELEMETRY;bat=100;h=0` es una muestra para los clientes conectados. Indica batería al 100 % y altura de 0 cm. La consola muestra los cambios y permite volver a ver la última lectura con `TELEMETRIA`.

El gestor de turnos mantiene la lista en orden de llegada. Un `Mutex` permite que una sola tarea compruebe o cambie el turno a la vez. Comprobar el titular, su permiso y la vigencia antes de enviar una orden evita que se use una autorización que acaba de caducar. El turno dura 60 segundos.

## 4. Comunicación con el dron y pérdida de señal

Las órdenes salen por UDP hacia el puerto `8889`. Los datos del dron llegan al puerto `8890`. El modo físico usa `192.168.10.1` y el simulado `127.0.0.1`. En recepción se comprueba la dirección de origen. La detección espera una respuesta `ok` al mensaje `command`. Un socket abierto por sí solo no confirma que haya un dron.

Una lectura UDP puede ser `bat:100;h:0;`. El servidor lee los campos y reparte la muestra mediante `SharedFlow`. Así la misma lectura llega a más de un cliente y una conexión nueva puede recibir el último valor. La temperatura y la velocidad se incluyen en HTTP cuando están disponibles.

**Vigilante.** Después de cinco segundos sin datos recientes, el servidor pausa el turno e invalida el permiso. Si el dron podría estar en el aire, solicita un aterrizaje. También lo solicita si se desconecta el piloto activo durante el vuelo, aunque sigan llegando lecturas. Reintenta si no recibe confirmación. En la ruta física exige una lectura posterior al `ok` que indique altura cero antes de reabrir la cola. En el simulador el `ok` ya indica que la altura se ha puesto a cero.

Si se pierde completamente el enlace físico, la orden de seguridad podría no llegar. El servidor mantiene la pausa y no afirma que el Tello haya aterrizado sin confirmación. La prueba con un equipo físico debe hacerse bajo supervisión.

## 5. Consultas HTTP y seguridad

La API HTTP de lectura escucha en `127.0.0.1:8090`. El contrato completo, con campos y ejemplos JSON, está en [OpenAPI](openapi.yaml).

- `GET /api/v1/queue` muestra el titular y la fila. El servidor obtiene los dos datos juntos para que correspondan al mismo momento.
- `GET /api/v1/history` muestra qué órdenes se ejecutaron y cuándo. El actor `watchdog` identifica una orden de aterrizaje de seguridad.
- `GET /api/v1/telemetry` muestra la última lectura y su estado. Si caduca, se conserva con estado `stale`. Sin muestras, el estado es `waiting`.
- Las tres consultas devuelven JSON. El contrato describe la respuesta correcta `200` y el error interno `500`. HTTP queda en la interfaz local y solo permite consultar.

**Contraseñas y permisos.** Las cuentas guardan un resumen SHA-256 con una sal aleatoria por cuenta, de acuerdo con el enunciado. TLS protege el intercambio y el cliente verifica la identidad del servidor antes de enviar sus datos. Certificados, contraseñas y cuentas de la demo se mantienen fuera del repositorio. El permiso de turno se genera por concesión, solo se entrega a su titular y se invalida al ceder, vencer o cerrar la conexión. El historial y la API nunca muestran ese permiso.

## 6. Instalación, prueba y defensa

**Requisitos.** Java 21 y una copia de la rama del proyecto. En Windows, IntelliJ IDEA sirve para abrir la carpeta y disponer de varias pestañas de terminal. El [manual de primer arranque](primer-arranque-windows.md) incluye los comandos, las contraseñas que se piden y las respuestas esperadas.

**Guion de comprobación.** Ejecuta `.\Tello.cmd preparar`, abre `.\Tello.cmd servidor` y conecta dos clientes con `.\Tello.cmd cliente`, uno por pestaña. A pide turno. B lo pide después y debe ver `WAITING:1`. A lo libera y B debe recibir `EVENT:TURN_ACTIVE`. B despega hasta 50 cm, puede avanzar y girar, y aterriza a 0 cm. Comprueba el historial y cierra primero los clientes y luego el servidor.

**Pruebas automatizadas.** En Windows utiliza `.\gradlew.bat check`. En el entorno de pruebas Linux se usó `bash gradlew --offline --no-daemon check installDist` y después `python3 scripts/prueba-simulacion.py`. El segundo comando prueba la demo completa, incluida la pérdida de telemetría. Las evidencias y los casos pendientes se detallan en [Seguimiento](seguimiento.md).

**Defensa en pareja.** El enunciado reserva 5 minutos para arquitectura, 5 para la demo y 2 para preguntas. Conviene que ambos sepáis mostrar una petición de turno, seguir una lectura de batería y explicar qué ocurre cuando dejan de llegar datos. La demostración con el simulador es suficiente para el bloque oral.
