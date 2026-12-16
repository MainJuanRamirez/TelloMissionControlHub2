# Guía técnica

## Vocabulario

| Término | Significado |
| --- | --- |
| Broker | Servidor intermediario que recibe peticiones de los clientes, decide quién tiene el turno y reparte la telemetría. |
| Socket | Extremo de comunicación. TCP entrega un flujo de bytes ordenado. UDP envía mensajes independientes. |
| Datagrama | Mensaje individual que viaja por UDP. Puede perderse y no presupone una conexión previa. |
| Proceso hijo | Programa separado que lanza el proceso principal. Tiene su propio identificador (PID) y sus propios recursos. |
| Shutdown hook | Hilo que registra la JVM para ejecutar limpieza al recibir un cierre normal. |
| Corrutina | Tarea que puede suspenderse y reanudarse. Las lecturas de los sockets Java siguen siendo bloqueantes y aquí se ejecutan en el grupo de hilos de E/S. |
| Mutex | Cerrojo que permite a una sola corrutina modificar el estado protegido cada vez. |
| FIFO | Orden de atención por llegada a la cola. La primera persona en entrar es la primera en salir. |
| StateFlow | Flujo que conserva y publica el valor actual. Aquí representa al titular del turno. |
| SharedFlow | Flujo compartido que permite que varios receptores observen los mismos eventos. Aquí conserva la última muestra. |

## Componentes

| Componente | Entrada y salida | Cómo comprobarlo |
| --- | --- | --- |
| [Main.kt](../src/main/kotlin/server/Main.kt) y [ProcessManager.kt](../src/main/kotlin/simulator/ProcessManager.kt) | Coordinan el arranque y el ciclo de vida del simulador. `ProcessBuilder` ejecuta la JVM hija con la ruta de Java y las clases del proyecto. | Buscar el PID y comprobar su desaparición al cerrar el servidor. |
| [DroneDetector.kt](../src/main/kotlin/drone/DroneDetector.kt) y [DroneConnection.kt](../src/main/kotlin/drone/DroneConnection.kt) | En modo automático, envían una consulta UDP al dispositivo y esperan una respuesta durante hasta dos segundos. El socket se cierra al terminar la detección. | Probar el simulador con `drone.TestDroneKt`; la detección física requiere el entorno del aula. |
| [TelloSimulator.kt](../src/main/kotlin/simulator/TelloSimulator.kt) | Recibe consultas UDP en el puerto 8889 y devuelve una respuesta al origen. | Ejecutar la consulta de batería de `TestDrone.kt`. |
| [BrokerServer.kt](../src/main/kotlin/server/BrokerServer.kt) y [ClientHandler.kt](../src/main/kotlin/server/ClientHandler.kt) | Reciben líneas TCP de cada cliente por el puerto local 5000. Devuelven respuestas y, por la misma conexión, eventos asíncronos. | Abrir dos clientes y comparar las respuestas descritas abajo. |
| [TurnManager.kt](../src/main/kotlin/server/TurnManager.kt) | Recibe solicitudes, liberaciones y desconexiones; actualiza el titular y la cola. El broker comprueba la caducidad de 60 s cada 250 ms. | Ejecutar `TurnManagerTest` y repetir el recorrido de dos clientes. |
| [TelemetryReceiver.kt](../src/main/kotlin/server/TelemetryReceiver.kt) y [TelemetryPublisher.kt](../src/main/kotlin/server/TelemetryPublisher.kt) | Reciben UDP en el puerto local 8890, extraen batería y altura, publican la muestra y calculan su antigüedad. | Buscar la línea del cliente y el estado del watchdog en el broker. |

## Recorrido de un turno

```text
Cliente A → REQUEST_TURN → broker → TURN_GRANTED
Cliente B → REQUEST_TURN → broker → WAITING:1
Cliente A → RELEASE_TURN → broker → TURN_RELEASED
Cliente B ← EVENT:TURN_ACTIVE ← broker
```

El primer cliente ocupa el turno. Si otro lo solicita mientras está ocupado, el gestor lo añade al final de la cola. El Mutex protege la comprobación y el cambio en la misma operación para evitar que dos peticiones vean un turno libre a la vez. Al liberar, desconectar o caducar el titular, sale el primero de la cola. StateFlow permite que el manejador del nuevo titular detecte cuándo pasa a ser el activo. El titular también puede recibir su evento al obtener el turno directamente. Los eventos y las respuestas pueden intercalarse, incluso cuando una última muestra coincide con el cierre. `PING` devuelve `PONG` y `QUIT` devuelve `BYE` y cierra la conexión. Después de identificarse, un cliente puede mirar la telemetría o esperar en la cola sin escribir. El turno conserva su límite de 60 segundos.

## Recorrido de la telemetría

```text
Datagrama UDP → receptor :8890 → muestra Kotlin → SharedFlow → manejador TCP → cliente
```

La entrada `bat:85;h:0;` representa un 85 % de batería y una altura de 0 cm. El receptor lee solo los bytes del datagrama y comprueba que batería y altura sean enteros y que la batería esté entre 0 y 100. El cliente recibe `EVENT:TELEMETRY;bat=85;h=0`. SharedFlow conserva la última muestra para clientes nuevos. Si un suscriptor se retrasa, puede saltarse muestras antiguas, porque interesa el estado reciente. El watchdog muestra cuándo aún no ha recibido una muestra, cuándo hay telemetría activa y cuándo han pasado cinco segundos sin datos. La marca de tiempo usa un reloj monotónico para medir duraciones aunque cambie la hora del sistema.

En [DronUDP](https://github.com/osorcom/DronUDP/blob/daffd88eb42145ea985ca5283fb19e661a29f564/src/main/kotlin/cat/inslaferreria/TelloClient.kt) se observó el patrón de enviar un datagrama y limitar la espera de la respuesta con `soTimeout`. En este proyecto la detección usa ese patrón; el receptor de telemetría usa su espera corta para volver a comprobar la cancelación.

Para la memoria de 5–8 páginas, resumid esta guía en arquitectura, protocolos, decisiones sobre concurrencia y seguridad, instalación y evidencias. Incluid el contrato OpenAPI en la sección de protocolos.

## Arranque y cierre del hito simulado

```text
Main.kt → ProcessManager → JVM hija: TelloSimulator.kt
   └──→ BrokerServer → UDP :8890 / TCP :5000
               ↑ UDP cada ~1 s   └──→ cliente A y cliente B
```

`--simulated` salta la detección física para que la prueba sea repetible. El gestor usa `java.exe` en Windows y `java` en Linux, en ambos casos dentro de `java.home/bin`. Pasa cada argumento de `ProcessBuilder` por separado, de modo que una ruta con espacios permanece entera. La salida estándar y la de error se combinan y un hilo las lee para que la tubería del hijo no se llene. El proceso no usa su entrada estándar, así que el padre la cierra.

El simulador reutiliza el socket UDP de consultas y envía `bat:100;h:0;` aproximadamente cada segundo al puerto 8890. El tiempo de espera de 200 ms en la recepción de consultas permite que el mismo bucle revise cuándo toca la próxima muestra. El instante se mide con tiempo monotónico. Si inicialmente falta el receptor UDP, la siguiente muestra vuelve a proporcionar datos.

El cliente espera líneas TCP continuamente y usa un hilo aparte para leer la consola. Por eso puede mostrar eventos mientras el usuario aún no ha escrito un comando. Los ejemplos siguientes se observaron en Linux:

```text
[broker] [WATCHDOG] Telemetría activa
[A] EVENT:TELEMETRY;bat=100;h=0
[B] WAITING:1
[B] EVENT:TURN_ACTIVE
[broker] Simulador detenido correctamente
```

Ante un cierre normal de la JVM, el shutdown hook pide al proceso hijo que termine. Si no lo hace en dos segundos, solicita una terminación forzada y vuelve a esperar. Si el arranque del broker falla, `finally` llama al mismo método. La limpieza comprueba si el hijo sigue vivo y serializa las llamadas para que dos rutas de cierre no compitan. Un cierre forzado del proceso padre, por ejemplo SIGKILL, impide que la JVM ejecute su hook.

## Preguntas para la defensa

1. **¿Por qué aparece telemetría aunque nadie escriba?** El hilo de la consola puede estar bloqueado en la lectura del teclado mientras el hilo principal del cliente sigue leyendo la conexión. El servidor envía los eventos por esa misma conexión sin esperar una petición del cliente.
2. **¿Por qué se comprueba que desaparece el PID?** Una línea de consola solo confirma que se pasó por una parte del código. La comprobación del PID verifica que el proceso hijo realmente terminó después de señalizar al padre.
3. **¿Por qué tienen tiempos de espera diferentes la detección y el simulador?** La detección espera una respuesta concreta hasta dos segundos. El simulador vuelve de `receive` cada 200 ms cuando no llegan consultas, para que el mismo bucle pueda mantener el envío periódico.


## Cómo se comprueban las caducidades

La [prueba de integración](../scripts/prueba-simulacion.py) deja caducar el turno del cliente B sin que nadie envíe `RELEASE_TURN` durante ese turno. Durante la espera, ambos clientes dejan el teclado sin usar. Cuando A recibe el turno y B aún puede enviar otra solicitud, quedan comprobadas la espera del observador, la continuidad de ambas conexiones y la caducidad del turno. Al recibir A su segundo `EVENT:TURN_ACTIVE`, el antiguo titular B intenta liberar y debe recibir `ERROR:NOT_ACTIVE`.

Para probar la telemetría, el script pausa solo la JVM hija en Linux con SIGSTOP. El broker y los clientes siguen ejecutándose. Tras cinco segundos sin muestras, el watchdog debe registrar el estado caducado. El bloque `finally` reanuda el hijo con SIGCONT incluso si falla la comprobación. Cuando el broker recibe otra muestra, el watchdog vuelve a registrar que la telemetría está activa. El ensayo comprueba el aviso y la recuperación del flujo.


## Contrato de consultas HTTP (RA4)

El [contrato OpenAPI](openapi.yaml) define qué solicita el cliente y cómo responde el broker. El enunciado pide diseñarlo antes de integrar `HttpServer` en el mismo proceso. Las consultas son `GET` y devuelven JSON. El contrato usa una URL base relativa para que el cliente conserve las mismas rutas aunque cambie el puerto. El broker usa HTTP local en `127.0.0.1:8090`.

| Consulta | Respuesta y origen |
| --- | --- |
| `/api/v1/queue` | `pilot` identifica al titular y vale `null` si el turno está libre. `waiting` es la cola FIFO, con el próximo titular primero. `TurnManager.snapshot()` lee ambos campos bajo el mismo Mutex, para que correspondan al mismo instante. |
| `/api/v1/history` | `entries` empieza vacío y contiene las órdenes ejecutadas de la más antigua a la más reciente. Cada registro contiene identificador de ejecución, identificador de cliente, orden y hora UTC. `CommandHistory` solo registra consultas al simulador con respuesta correcta y conserva las entradas en memoria. |
| `/api/v1/telemetry` | `status` vale `waiting`, `active` o `stale`. Antes de recibir datos, `sample` vale `null`. Al caducar la muestra se sigue devolviendo con su fecha original. La hora UTC permite situar una muestra; el reloj monotónico del watchdog mide su antigüedad. |

La batería se expresa en porcentaje y la altura en centímetros. El contrato fija temperaturas en grados Celsius y velocidad por ejes en metros por segundo. El simulador actual publica batería y altura, de modo que temperatura y velocidad aparecen como `null` cuando faltan. Si el Tello envía temperaturas y velocidades por eje, el receptor las añade y convierte la velocidad a metros por segundo. Este mapeo se comprobó con mensajes de prueba.

Una consulta sin datos devuelve HTTP 200 con la lista vacía o con el estado `waiting`, según el caso. HTTP 500 indica un fallo inesperado del broker y usa un cuerpo JSON común. Los ejemplos del YAML ilustran ambos casos. La prueba de integración consulta las rutas con el broker ejecutándose. El test de Kotlin comprueba el caso sin muestras y las respuestas 405 para un método incorrecto y 404 para un sufijo de ruta desconocido.


### Cómo se llena el historial

El cliente que tiene el turno puede pedir `COMMAND:battery?` o `COMMAND:height?` en modo simulado. El [manejador TCP](../src/main/kotlin/server/ClientHandler.kt) entrega la consulta a [FlightCommands](../src/main/kotlin/server/FlightCommands.kt), que revisa el titular y usa [DroneConnection](../src/main/kotlin/drone/DroneConnection.kt) para intercambiar el datagrama con el simulador local. Si hay una respuesta correcta, el [historial](../src/main/kotlin/server/CommandHistory.kt) guarda la ejecución y TCP devuelve `RESULT:…`. El cliente en espera recibe `ERROR:NOT_ACTIVE`. En modo automático, si se detecta el Tello, las consultas se envían a su IP fija. El modo simulado conserva su ruta local.

El Mutex del turno cubre la comprobación del titular y el intercambio UDP de lectura. Esto impide ceder el turno mientras esa consulta está en curso. Si el simulador no responde, la espera de hasta dos segundos también puede retrasar otras operaciones sobre la cola. El historial usa su propio monitor para copiar las entradas de forma coherente al atender una petición HTTP.

[BrokerHttpApi](../src/main/kotlin/server/BrokerHttpApi.kt) arranca y se cierra con el broker. Convierte las instantáneas de la cola, el historial y la telemetría a JSON con kotlinx.serialization. El receptor conserva en una sola instantánea la muestra y su hora UTC para que la respuesta no pueda asociar datos de un datagrama con la marca de otro.


## Diseño de seguridad TCP (RA5)

El [diseño de autenticación y TLS](diseno-seguridad-tcp.md) describe cómo el puerto 5000 cifra la conexión, comprueba la cuenta y concede un token por turno. Explica cómo verificar el certificado antes de enviar credenciales, cómo gestionar la cuenta tras la negociación TLS y qué relación tiene el token con el turno. Distingue la comprobación aislada con Java 21 de la prueba integrada que usa el broker y dos clientes reales en modo simulado.


### Inicio de sesión en el cliente TCP

Antes de conectar, [TelloClient.kt](../src/main/kotlin/client/TelloClient.kt) recoge las credenciales. Espera a que Java verifique la identidad del broker por TLS antes de enviarlas. [ClientHandler.kt](../src/main/kotlin/server/ClientHandler.kt) lee la primera línea con un límite de tamaño y de tiempo. [AccountStore.kt](../src/main/kotlin/security/AccountStore.kt) busca la cuenta y comprueba que la contraseña produce el resumen guardado con la sal de esa cuenta. El archivo se lee al iniciar el broker, de modo que cambiarlo requiere reiniciar el proceso.

Si la contraseña coincide, el cliente recibe `AUTH_OK` y después `WELCOME`. A partir de ahí el broker habilita la cola y la suscripción de telemetría. Si la cuenta no existe, la contraseña no coincide o la primera línea no es una solicitud de login válida, llega `ERROR:AUTH_FAILED` y se cierra la conexión. Los UUID de sesión internos siguen separados del nombre de usuario. El token que autoriza consultas corresponde a una concesión concreta del turno.

## Arranque manual y pruebas de integración

Para la demostración en Windows se recomienda el lanzador del [README](../README.md#probar-la-demo-en-windows-con-intellij). Si se quiere configurar una ejecución Kotlin manual en IntelliJ, el servidor `server.MainKt` recibe el argumento `--simulated` y las variables `TELLO_TLS_KEYSTORE`, `TELLO_TLS_KEYSTORE_PASSWORD` y `TELLO_ACCOUNTS_FILE`. El cliente `client.TelloClientKt` recibe `TELLO_TLS_TRUSTSTORE` y `TELLO_TLS_TRUSTSTORE_PASSWORD`. Cuando el IDE no proporciona una consola interactiva, el cliente también toma `TELLO_USERNAME` y `TELLO_PASSWORD` de su entorno. Conservad las variables y ficheros privados en configuraciones locales.

En Linux, con JDK 21 y con TCP 5000 y 8090 y UDP 8889 y 8890 libres, ejecutad:

```bash
bash ./gradlew check installDist
python3 scripts/prueba-simulacion.py
```

El script crea sus propias cuentas y certificados temporales, abre el broker y dos clientes, comprueba los avisos y pausa el simulador para verificar el aviso de telemetría caducada. También verifica que se respeta el turno y que desaparece el proceso hijo al cerrar. Esta comprobación usa señales de Linux y no es un requisito para la demo de Windows.


### Consultas con permiso de turno

`TurnManager` crea un UUID distinto cada vez que concede el turno. `ClientHandler` envía este código únicamente a su titular por TLS. El cliente muestra `EVENT:TURN_ACTIVE` y adjunta el token automáticamente al escribir `COMMAND:battery?` o `COMMAND:height?`. Si el token no coincide con la concesión del titular se devuelve `ERROR:INVALID_TOKEN`. Si el cliente ya no tiene el turno o lo ha perdido por caducidad, recibe `ERROR:NOT_ACTIVE`. El servidor comprueba todos los datos antes de enviar una consulta UDP al simulador. El token no se muestra en pantalla ni forma parte del historial.


### Qué ocurre si el simulador deja de enviar datos

En la demo, el gestor de turnos consulta si ha llegado alguna muestra y si la última tiene menos de cinco segundos. Mientras espera la primera muestra o si la última caduca, deja la cola en pausa. Si había un titular, pierde su código y vuelve al primer puesto. Se puede seguir pidiendo turno y consultando el estado por HTTP.

El cliente que pierde el turno recibe `EVENT:TURN_REVOKED`. Si intenta consultar batería o altura durante la pausa, recibe `ERROR:TELEMETRY_UNAVAILABLE`. Cuando llega una muestra reciente y se ha confirmado el aterrizaje si era necesario, el primero de la cola recibe `EVENT:TURN_ACTIVE` con un código nuevo y un turno de 60 segundos. El cliente guarda el código sin mostrarlo. El broker conserva la última muestra caducada para que sea posible consultar qué dato llegó por última vez.

La demo permite a su titular enviar `COMMAND:takeoff` y `COMMAND:land`. El despegue cambia la altura a 50 cm y el aterrizaje la deja a cero. [FlightSession.kt](../src/main/kotlin/server/FlightSession.kt) recuerda que el simulador podría estar en el aire incluso si se perdió la respuesta al despegue. Al caducar la telemetría, el broker intenta aterrizar y mantiene el turno en pausa aunque vuelvan las muestras. Si no recibe respuesta, reintenta. La confirmación `ok` procede del simulador después de poner su altura a cero. El historial identifica ese aterrizaje como `clientId: watchdog`, que es una acción del servidor y no de un cliente.

La prueba integrada detiene temporalmente el simulador tras comprobar los 50 cm. Verifica que las consultas quedan bloqueadas, reanuda el simulador y espera la confirmación del aterrizaje, una muestra a cero y la devolución del turno. La ruta física se probó con un dispositivo UDP emulado. Falta validarla con el Tello del aula.

### Desplazar y girar durante el turno

El cliente interpreta órdenes como `COMMAND:forward 30`. [FlightOrder.kt](../src/main/kotlin/drone/FlightOrder.kt) separa dirección y cantidad antes de que el servidor compruebe el turno y su permiso. Se aceptan `forward`, `back`, `left`, `right`, `up` y `down` con 20 a 500 centímetros. Para girar se usa `cw` a la derecha o `ccw` a la izquierda, con 1 a 3600 grados. Las órdenes que tienen un número fuera del intervalo se rechazan con `ERROR:UNKNOWN_COMMAND`.

En la demo, el simulador guarda la posición en centímetros y gira respecto a su rumbo. Su consola muestra la posición después de moverse. Si todavía está en el suelo, responde con error a un movimiento. Para volver al suelo se utiliza `land`. Las órdenes aceptadas aparecen en el historial sin el código de turno.

## Comprobación pendiente con el Tello del aula

Usa primero el [manual de la demo](primer-arranque-windows.md) para confirmar que Java, las cuentas y los clientes funcionan. Para comprobar el dispositivo físico, prepara el espacio con el profesor y empieza con el dron en el suelo.

1. Apaga el servidor de la demo. Conecta el ordenador a la Wi-Fi del Tello y, en la pestaña del servidor, ejecuta `.\Tello.cmd servidor-auto`. Debe decir `Tello real detectado` y `Modo real`. Si dice `Modo simulación`, no ha recibido la respuesta de detección. Revisa la Wi-Fi y no interpretes las lecturas simuladas como lecturas del Tello.
2. Espera `[WATCHDOG] Telemetría activa`. Desde otro cliente solicita el turno. Cuando aparezca `EVENT:TURN_ACTIVE`, empieza con `COMMAND:battery?` y `COMMAND:height?`. Comprueba en una cuarta pestaña `Invoke-RestMethod http://127.0.0.1:8090/api/v1/telemetry`.
3. Comprueba un despegue y un aterrizaje manuales únicamente en una sesión supervisada. La prueba automática de pérdida de señal se puede demostrar con el simulador. Cortar por completo la conexión física también puede impedir que llegue la orden de aterrizaje. El programa reintenta y mantiene la cola bloqueada mientras no pueda confirmarlo.
4. Si el Tello acepta el aterrizaje de seguridad, el servidor espera una lectura a altura cero posterior a la respuesta `ok`. Si no llega, conserva la pausa. El comportamiento de ese dato y los tiempos de respuesta deben confirmarse en el equipo del aula. Cierra el servidor después de comprobar que el dron está en el suelo.

El botón de inicio para la presentación sigue siendo `.\Tello.cmd servidor`. Ese comando siempre arranca el simulador.
