# Tello Mission Control Hub

Proyecto de DAM (M490) en Kotlin/JVM. Un servidor intermediario coordina el turno de varios clientes y distribuye la telemetría de un Tello. El primer hito se prueba con el simulador local.

- [Guía técnica y recorridos](docs/guia-tecnica.md)
- [Seguimiento por RA y evidencias](docs/seguimiento.md)
- [Contrato OpenAPI de las consultas HTTP](docs/openapi.yaml)
- [Diseño de autenticación, TLS y tokens TCP](docs/diseno-seguridad-tcp.md)

## Requisitos

JDK 21, IntelliJ IDEA para trabajar desde el IDE y acceso a los repositorios de Gradle en la primera instalación. Gradle Wrapper fija Gradle 9.6.0.

## Arrancar en IntelliJ IDEA

1. Abre la raíz como proyecto Gradle. Selecciona JDK 21 en la configuración del proyecto y en **Gradle JVM**. Selecciona el Wrapper como distribución de Gradle.
2. Crea una configuración **Kotlin** con la clase principal `server.MainKt` (archivo [Main.kt](src/main/kotlin/server/Main.kt)), el classpath del módulo principal y el argumento `--simulated`. Ejecuta esa configuración. El broker inicia la JVM hija por sí solo.
3. Ejecuta `client.TelloClientKt` desde [TelloClient.kt](src/main/kotlin/client/TelloClient.kt). Espera `WELCOME` y al menos dos líneas `EVENT:TELEMETRY;bat=100;h=0` sin escribir nada. Usa `QUIT` para cerrar el cliente.
4. Para verificar el cierre normal en Windows, ejecuta el lanzador de terminal que aparece abajo, pulsa **Ctrl+C** y comprueba el PID como se indica en el seguimiento. El botón **Stop** del IDE puede terminar la JVM de forma abrupta según la configuración.

## Arrancar desde terminal

Desde la raíz, en dos terminales. Deja libres TCP 5000 y 8090 y UDP 8889 y 8890 y ejecuta primero el broker.

**Windows PowerShell**

```powershell
.\gradlew.bat installDist
.\build\install\TelloMissionControlHub\bin\TelloMissionControlHub.bat --simulated
```

En la otra terminal, `.\gradlew.bat --console=plain runClient`.

**Linux**

```bash
bash ./gradlew installDist
./build/install/TelloMissionControlHub/bin/TelloMissionControlHub --simulated
```

En la otra terminal, `bash ./gradlew --console=plain runClient`. Escribe `REQUEST_TURN`, `RELEASE_TURN`, `PING` o `QUIT` en la consola del cliente. Si se omite `--simulated`, el arranque consulta primero si hay un Tello disponible.

## Pruebas

- Windows: `.\gradlew.bat check`.
- Linux: `bash ./gradlew check`.
- Recorrido integrado en Linux: con JDK 21 en `JAVA_HOME` o en `PATH`, crea la distribución con `bash ./gradlew installDist` y ejecuta `python3 scripts/prueba-simulacion.py`. La prueba necesita los cuatro puertos locales libres. Lanza el broker y dos clientes, comprueba los eventos, espera la caducidad real del turno de 60 s, pausa y reanuda el simulador para verificar el watchdog y comprueba el cierre del hijo con SIGTERM. Reserva unos 70 segundos para el recorrido.


## Consultar la API HTTP

Con el broker iniciado, abre otra terminal. En Windows, usa `Invoke-RestMethod http://127.0.0.1:8090/api/v1/queue`. En Linux, usa `curl --fail http://127.0.0.1:8090/api/v1/queue`. Cambia `queue` por `history` o `telemetry` para consultar los otros recursos del contrato.

Para ver el historial con datos, en el cliente TCP simulado envía `REQUEST_TURN` y, cuando recibas `TURN_GRANTED`, envía `COMMAND:battery?` y `COMMAND:height?`. Verás `RESULT:100` y `RESULT:0cm`. Consulta de nuevo `/api/v1/history`. Las entradas duran mientras esté en marcha el broker.
