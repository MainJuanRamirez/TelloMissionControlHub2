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

El primer cliente ocupa el turno. Si otro lo solicita mientras está ocupado, el gestor lo añade al final de la cola. El Mutex protege la comprobación y el cambio en la misma operación para evitar que dos peticiones vean un turno libre a la vez. Al liberar, desconectar o caducar el titular, sale el primero de la cola. StateFlow permite que el manejador del nuevo titular detecte cuándo pasa a ser el activo. El titular también puede recibir su evento al obtener el turno directamente. Los eventos y las respuestas pueden intercalarse, incluso cuando una última muestra coincide con el cierre. `PING` devuelve `PONG` y `QUIT` devuelve `BYE` y cierra la conexión. Un cliente inactivo deja de ser atendido tras 30 segundos sin enviar ninguna línea.

## Recorrido de la telemetría

```text
Datagrama UDP → receptor :8890 → muestra Kotlin → SharedFlow → manejador TCP → cliente
```

La entrada `bat:85;h:0;` representa un 85 % de batería y una altura de 0 cm. El receptor lee solo los bytes del datagrama y comprueba que batería y altura sean enteros y que la batería esté entre 0 y 100. El cliente recibe `EVENT:TELEMETRY;bat=85;h=0`. SharedFlow conserva la última muestra para clientes nuevos. Si un suscriptor se retrasa, puede saltarse muestras antiguas, porque interesa el estado reciente. El watchdog muestra cuándo aún no ha recibido una muestra, cuándo hay telemetría activa y cuándo han pasado cinco segundos sin datos. La marca de tiempo usa un reloj monotónico para medir duraciones aunque cambie la hora del sistema.

En [DronUDP](https://github.com/osorcom/DronUDP/blob/daffd88eb42145ea985ca5283fb19e661a29f564/src/main/kotlin/cat/inslaferreria/TelloClient.kt) se observó el patrón de enviar un datagrama y limitar la espera de la respuesta con `soTimeout`. En este proyecto la detección usa ese patrón; el receptor de telemetría usa su espera corta para volver a comprobar la cancelación.

Para la memoria de 5–8 páginas, resumid esta guía en arquitectura, protocolos, decisiones sobre concurrencia y seguridad, instalación y evidencias. Añadid el contrato OpenAPI cuando se trabaje RA4.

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
