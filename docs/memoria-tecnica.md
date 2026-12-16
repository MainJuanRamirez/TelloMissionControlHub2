# Tello Mission Control Hub

**Memoria técnica · DAM · Módulo 0490**

## 1. Qué hace el proyecto

Imagina que compartes un dron con otra persona. Si los dos enviáis órdenes a la vez, ¿a quién debería hacer caso? Nuestro programa lo resuelve con turnos. Los dos podéis ver la batería y la altura. Solo quien tiene el turno puede mandar una orden al dron.

En la demostración, A pide el turno primero. B también lo pide y queda esperando. Cuando A lo cede, el servidor avisa a B de que ya puede controlar el dron. Si A se olvida de cederlo, el turno termina a los 60 segundos.

### Las tres piezas

| Pieza | Qué hace |
|---|---|
| Cliente | Es la terminal donde cada persona escribe órdenes y ve los avisos. |
| Servidor | Comprueba quién se conecta, lleva la cola y decide qué órdenes pasan al dron. En el código también se llama *broker*. |
| Tello o simulador | Recibe las órdenes y devuelve datos como la batería y la altura. El simulador imita ese comportamiento en el mismo ordenador. |

El proyecto está escrito en Kotlin y usa Java 21. Para la demo se puede elegir directamente el simulador. También hay un modo automático que busca el Tello en su red Wi-Fi y abre el simulador si el dron no responde.

## 2. Cómo hablan las piezas

```text
Cliente A ─┐
           ├─ TCP + TLS, 5000 ─ Servidor ─ UDP ─ Tello o simulador
Cliente B ─┘                       │
                                   └─ Consultas HTTP, 8090
```

- **Entre el cliente y el servidor.** TCP mantiene abierta la conexión. TLS cifra lo que viaja por ella, como la contraseña y las órdenes.
- **Entre el servidor y el dron.** UDP envía mensajes cortos por separado. El servidor manda órdenes al puerto 8889 y escucha los datos del dron en el 8890.
- **Para consultar el estado.** HTTP permite pedir la cola, el historial y la última lectura desde el mismo ordenador.

### Qué puede pasar a la vez

```text
Servidor
├─ Acepta conexiones nuevas
├─ Lee las órdenes de cada cliente y le envía avisos
├─ Recibe y reparte la batería y la altura
├─ Revisa los turnos y la señal del dron
└─ Responde a las consultas HTTP
```

Usamos **corrutinas** para que esas tareas puedan avanzar de forma independiente. Mientras A escribe, B puede seguir recibiendo datos. Al mismo tiempo, el servidor puede comprobar si el turno ha caducado.

El simulador se abre como un programa aparte mediante `ProcessBuilder`. El servidor lee su salida y lo detiene al cerrar. Si el arranque falla después de abrirlo, también lo cierra.

## 3. Qué ocurre cuando A y B piden turno

1. **A y B entran con su cuenta.** El cliente comprueba el certificado del servidor y después envía el usuario y la contraseña. Si el acceso es válido, aparece `WELCOME`.
2. **A escribe `REQUEST_TURN`.** Recibe `EVENT:TURN_ACTIVE` y ya puede enviar órdenes.
3. **B escribe `REQUEST_TURN`.** Ve `WAITING:1`. Es la primera persona de la cola y sigue viendo la batería y la altura. Si cambia su posición, recibe `EVENT:QUEUE_POSITION:n`.
4. **A escribe `RELEASE_TURN`.** El servidor da paso a B. B recibe `EVENT:TURN_ACTIVE` y puede enviar su primera orden.

### Por qué el turno funciona aunque los dos pidan a la vez

La cola sigue el orden de llegada. Usamos un **Mutex**, que permite que una sola tarea compruebe y cambie la cola en cada momento. Así dos peticiones simultáneas no pueden tomar el mismo turno libre.

Cada turno tiene un código temporal llamado **token UUID**. Cuando A escribe `COMMAND:battery?`, el cliente añade el código automáticamente. El servidor comprueba que la orden viene de la conexión que tiene el turno y que el código sigue vigente. El código se invalida al ceder el turno, al caducar o al desconectarse.

### Cómo se guardan las contraseñas

El programa guarda un resumen calculado con **SHA-256**. Antes de calcularlo añade un valor aleatorio diferente para cada cuenta, llamado **sal**. Así dos cuentas con la misma contraseña guardan resúmenes distintos. Los archivos de cuentas y certificados se preparan en el ordenador donde se ejecuta la demo.

## 4. Qué vemos del dron y qué pasa si falla la señal

### Una lectura en las dos pantallas

El simulador puede enviar `bat:100;h:0;`. Significa 100 % de batería y 0 cm de altura. Estos datos que el dron va enviando se llaman **telemetría**. El servidor usa **SharedFlow** para repartir una lectura a varias personas y conservar la última para quien acaba de conectarse.

Tras el despegue simulado, A y B ven la altura subir a 50 cm. La terminal muestra la primera lectura y los cambios. Con `TELEMETRIA` se puede volver a ver el último dato.

### Cuándo se pide un aterrizaje de seguridad

- Si pasan cinco segundos sin datos recientes, el servidor pausa los turnos. Si el dron podría estar en el aire, solicita un aterrizaje.
- Si se desconecta quien tiene el turno y el dron podría seguir en el aire, también solicita aterrizar. La cola espera la confirmación antes de dar otro turno.

El simulador confirma que ha aterrizado al responder `ok`. Para el Tello físico, el servidor espera además una lectura posterior de altura cero. Si se corta por completo la conexión con el aparato, la orden podría no llegar. En ese caso, el servidor mantiene la pausa mientras espera la confirmación.

El arranque automático busca al Tello en `192.168.10.1` y espera una respuesta `ok`. En el modo simulado, el servidor y el simulador se comunican en el mismo ordenador.

## 5. Qué podemos consultar después de una orden

Mientras el servidor está abierto, puedes consultar su estado por HTTP en `127.0.0.1:8090`. La respuesta llega en **JSON**, un formato de texto que organiza los datos por nombre. Estas son las tres consultas disponibles.

| Consulta | Qué enseña |
|---|---|
| `GET /api/v1/queue` | Quién tiene el turno y quién espera. |
| `GET /api/v1/history` | Las órdenes confirmadas, quién las envió y a qué hora. |
| `GET /api/v1/telemetry` | La última lectura y si sigue siendo reciente. |

Después del vuelo simulado, puedes abrir el historial en otra pestaña de PowerShell.

```powershell
(Invoke-RestMethod http://127.0.0.1:8090/api/v1/history).entries
```

Si B despegó y aterrizó, puedes buscar `takeoff` y `land`. Si el servidor registró un aterrizaje de seguridad, esa orden aparece con el actor `watchdog`. Al reiniciar el servidor, el historial empieza de nuevo porque se guarda en memoria.

El contrato **OpenAPI** describe qué consultas existen y cómo debe ser cada respuesta. Está incluido en el ZIP en `docs/openapi.yaml`. La API permite consultar datos desde el propio ordenador.

## 6. Cómo probarlo

Abre en IntelliJ la carpeta del proyecto que contiene `Tello.cmd`. En la pestaña **Terminal**, comprueba que tienes **JDK 21** con `java -version`.

1. Con acceso a Internet, ejecuta `.\Tello.cmd preparar`. El programa prepara las dos cuentas de demo y los certificados. Guarda cada contraseña con su nombre.
2. En la primera pestaña, ejecuta `.\Tello.cmd servidor` y espera a que diga **Modo simulación**.
3. Abre otras dos pestañas. En cada una ejecuta `.\Tello.cmd cliente`. Entra en una como `alumno-a` y en la otra como `alumno-b`.
4. Repite el cambio de turno de la página 3. En la pestaña de B, con el turno activo, envía `COMMAND:takeoff` y comprueba que aparece `h=50`. Envía `COMMAND:land` y comprueba que vuelve a `h=0`.
5. Escribe `QUIT` en los dos clientes. Después pulsa **Ctrl+C** en la pestaña del servidor.

Para ejecutar las pruebas automáticas en Windows, usa `.\gradlew.bat check`. El manual completo está en `docs/primer-arranque-windows.md`.

**Qué se comprobó.** Pasaron 14 pruebas de Gradle y el recorrido con tres clientes en Linux. Se probaron el cambio de posición en la cola, la pérdida de telemetría y la desconexión del piloto. Las 22 respuestas HTTP del recorrido cumplieron el contrato OpenAPI. La comunicación con el Tello se probó con un dispositivo emulado. Quedan por validar el ensayo en Windows e IntelliJ y la prueba con el aparato físico.
