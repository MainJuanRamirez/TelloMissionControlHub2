# Tello Mission Control Hub desde cero en Windows

Vas a usar tres pestañas en el mismo ordenador. La primera mantiene el simulador en marcha. En las otras dos entran A y B. Al final verás cómo A pasa el turno a B y cómo sube y baja la altura en la pantalla.

Copia solo el texto de cada recuadro y pulsa **Intro**. Los mensajes que aparecen entre comillas o en letra de código te ayudan a saber si ya puedes seguir.

## 1. Instala Java 21 y abre el proyecto

1. Si aún no tienes IntelliJ IDEA, instálalo desde la [página de IntelliJ IDEA](https://www.jetbrains.com/idea/download/).
2. Si aún no tienes Java 21, descarga el **JDK 21** para Windows desde [Eclipse Adoptium](https://adoptium.net/temurin/releases/?version=21). Elige **JDK** y el instalador para Windows. Si el instalador ofrece **Add to PATH** y **Set JAVA_HOME**, actívalas. Cierra y vuelve a abrir IntelliJ si estaba abierto al instalar Java.
3. Si no tienes el proyecto, abre la [rama en GitHub](https://github.com/MainJuanRamirez/TelloMissionControlHub2/tree/main). Comprueba que el selector de ramas dice `main`. Pulsa **Code → Download ZIP** y extrae el ZIP en una carpeta que recuerdes, por ejemplo, **Documentos**. Si ya tienes el proyecto en IntelliJ, cambia a esa rama y actualiza tu copia.
4. En IntelliJ pulsa **File → Open**. Selecciona la carpeta extraída que contiene `Tello.cmd` y `README.md`. Si aparece una pregunta de confianza, revisa que sea el proyecto que acabas de descargar y acepta abrirlo.
5. Pulsa **View → Tool Windows → Terminal**. Este panel suele aparecer en la parte inferior de IntelliJ. Si muestra Git Bash, escribe `powershell` y pulsa **Enter** para usar PowerShell.

En el panel **Terminal** escribe estos dos comandos, uno por uno:

```powershell
dir Tello.cmd
java -version
```

El primero debe encontrar `Tello.cmd`. El segundo debe mostrar Java **21**. Si alguno falla, corrígelo antes de seguir. Las soluciones más comunes están [al final del manual](#si-un-paso-falla).

## 2. Pestaña 1 · Prepara la demo

En la misma pestaña del panel **Terminal**, escribe:

```powershell
.\Tello.cmd preparar
```

La primera vez puede tardar varios minutos. Cuando te pida contraseñas, elige y recuerda estas tres:

| Cuando pregunte por… | Escribe… | Cuándo la volverás a usar |
| --- | --- | --- |
| Certificados | Una contraseña de al menos seis caracteres. | Para abrir el servidor y los dos clientes. |
| `alumno-a` | La contraseña de la primera cuenta. | Al iniciar sesión en el cliente A. |
| `alumno-b` | La contraseña de la segunda cuenta. | Al iniciar sesión en el cliente B. |

Es normal que no aparezcan letras ni asteriscos al escribirlas. Escribe cada contraseña y pulsa **Enter**. La de los certificados sirve para abrir los archivos que permiten al cliente reconocer a tu servidor. Las otras dos sirven para que A y B entren con su propia cuenta.

**Puedes seguir cuando veas** `Preparación completada.` o `La preparación ya existe.`. Si ya estaba preparada, el programa conserva las contraseñas que elegiste la primera vez. Los archivos de la demo se guardan en la carpeta `.tello-mission-control` de tu usuario de Windows, fuera del proyecto.

## 3. Pestaña 1 · Enciende el servidor

En la **misma pestaña**, escribe:

```powershell
.\Tello.cmd servidor
```

Escribe la **contraseña de los certificados**. El servidor pondrá en marcha el simulador por su cuenta.

**Puedes seguir cuando veas** `Esperando conexiones...`. Después pueden aparecer líneas de batería y altura. **Deja esta pestaña en marcha.** Cambiar de pestaña permite usar otro programa mientras el servidor sigue funcionando. Si una pestaña nueva vuelve a abrir Git Bash, escribe `powershell` también en esa pestaña antes de continuar.

## 4. Pestaña 2 · Abre el cliente A

1. Mira la parte de arriba del panel **Terminal**. Pulsa el botón **+** de ese panel. Si no lo ves, abre el menú del panel y elige **New Session** o **Nueva sesión**.
2. Aparecerá otra pestaña junto a la del servidor. Selecciona la que se acaba de abrir. IntelliJ puede llamar a las dos **Local**. Para distinguirlas, la primera ya muestra mensajes del servidor y la nueva espera un comando.
3. En la nueva pestaña, escribe:

   ```powershell
   .\Tello.cmd cliente
   ```

4. Escribe la contraseña de los **certificados**. Cuando pregunte por el usuario, escribe `alumno-a`. Después, escribe la contraseña de **alumno-a**.

**Puedes seguir cuando veas** `WELCOME` y una línea como `EVENT:TELEMETRY;bat=100;h=0`. Esa línea significa batería al 100 % y altura de 0 cm.

## 5. Pestaña 3 · Abre el cliente B

1. Pulsa **+** otra vez en el mismo panel **Terminal**. Aparece la tercera pestaña.
2. Escribe `.\Tello.cmd cliente`.
3. Escribe la misma contraseña de los **certificados**. En **Usuario**, escribe `alumno-b`. Después, escribe la contraseña de **alumno-b**.
4. Espera también `WELCOME` y la línea de batería y altura.

Ya tienes las tres pestañas abiertas dentro de IntelliJ. El dibujo muestra dónde ir en el resto del manual. Los nombres sirven para orientarte y pueden diferir de los que ponga IntelliJ.

```text
Panel Terminal
┌─────────────────┬───────────────┬───────────────┬───┐
│ 1. Servidor     │ 2. Cliente A  │ 3. Cliente B  │ + │
│ Déjalo en marcha│ alumno-a      │ alumno-b      │   │
└─────────────────┴───────────────┴───────────────┴───┘
```

## 6. Pásale el turno de un cliente al otro

Antes de escribir, mira si estás en la pestaña de A o en la de B. Los mensajes de batería y altura pueden aparecer entre las respuestas de la tabla.

| Paso | Pestaña en la que escribes | Comando | Resultado esperado |
| --- | --- | --- | --- |
| 1 | **2 · Cliente A** | `REQUEST_TURN` | A ve `TURN_GRANTED` y `EVENT:TURN_ACTIVE`. A tiene el turno. |
| 2 | **3 · Cliente B** | `REQUEST_TURN` | B ve `WAITING:1`. B es el primero de la cola. |
| 3 | **2 · Cliente A** | `COMMAND:battery?` | A ve `RESULT:100`. Si B pide la misma consulta mientras espera, verá `ERROR:NOT_ACTIVE`. |
| 4 | **2 · Cliente A** | `RELEASE_TURN` | A ve `TURN_RELEASED`. |
| 5 | **3 · Cliente B** | Mira la pantalla. | B ve `EVENT:TURN_ACTIVE` sin tener que pedir el turno otra vez. |

El turno dura 60 segundos. Puedes esperar en la cola o mirar los datos sin escribir. Si se mezclan las líneas de telemetría con lo que estás escribiendo, pega el comando completo y pulsa **Intro**. Si aparece de nuevo `PS C:\...>`, vuelve a ejecutar `.\Tello.cmd cliente` en esa pestaña e inicia sesión de nuevo.

**Si quieres ver qué pasa cuando el turno caduca**, repite la prueba con un turno recién concedido. Haz que el segundo cliente pida turno y muestre `WAITING:1`. Deja ambas pestañas abiertas sin escribir. Al cumplirse 60 segundos desde la concesión del primer turno, el segundo cliente debe mostrar `EVENT:TURN_ACTIVE`. El turno pasa por sí solo.

**Para comprobar la cola con tres clientes**, abre otra pestaña de cliente y entra con una de las cuentas. Con A al mando y B en espera, pide turno en la tercera conexión. Verás `WAITING:2`. Cierra B con `QUIT` y comprueba que la tercera conexión muestra `EVENT:QUEUE_POSITION:1` sin volver a pedir turno.

La terminal muestra las lecturas cuando cambian la batería o la altura. Puedes escribir `TELEMETRIA` en la pestaña del cliente para volver a ver el último dato.

## 7. Despega y aterriza el simulador

1. En la **pestaña 3**, con el turno de B activo, escribe `COMMAND:takeoff`. Espera `RESULT:ok` y una línea que termine en `h=50`. La altura simulada ha subido a 50 cm.
2. En la **misma pestaña**, escribe `COMMAND:land`. Espera `RESULT:ok` y una línea que termine en `h=0`. El simulador está en el suelo.

Si el turno ya caducó cuando llegas a este paso, pídelo otra vez con `REQUEST_TURN` y espera `EVENT:TURN_ACTIVE` antes de escribir el comando de despegue.

### Prueba un movimiento mientras está en el aire

En la pestaña de quien tiene el turno, después de ver `h=50` y antes de aterrizar, escribe `COMMAND:forward 30`. Debe responder `RESULT:ok`. Después escribe `COMMAND:cw 90`. En la pestaña del **servidor**, busca `Posición simulada` para ver la posición y el giro. Cambia de nuevo a la pestaña del cliente para aterrizar con `COMMAND:land`.

### Ver lo que guarda el servidor

Con el servidor todavía abierto, pulsa **+** para abrir una **cuarta pestaña**. Déjala en PowerShell y copia estos comandos uno por uno. Cada uno muestra una parte distinta de la demo.

```powershell
Invoke-RestMethod http://127.0.0.1:8090/api/v1/queue
(Invoke-RestMethod http://127.0.0.1:8090/api/v1/history).entries
(Invoke-RestMethod http://127.0.0.1:8090/api/v1/telemetry).sample
```

En `queue` verás quién tiene el turno y quién espera. Los identificadores son códigos que el servidor asigna a cada conexión. En `history` puedes buscar `battery?`, `takeoff` y `land`. En `telemetry`, busca `batteryPercent` y `heightCm`. Si acabas de aterrizar, espera un segundo y vuelve a ejecutar el último comando para leer la altura más reciente.

## 8. Cierra la demo en este orden

1. En la **pestaña 2**, escribe `QUIT`. El cliente responde `BYE` y vuelve a la línea de comandos. Si ya aparece esa línea, el cliente está cerrado.
2. Haz lo mismo en la **pestaña 3**.
3. En la **pestaña 1**, haz clic dentro del panel y pulsa **Ctrl+C**. Deberías ver que el servidor detiene el simulador. Si Windows pregunta si debe terminar el archivo por lotes, confirma.
4. Si el servidor se cerró y quieres ejecutar las pruebas automáticas, escribe `.\gradlew.bat check`. Espera `BUILD SUCCESSFUL`.

En la próxima sesión empieza por `.\Tello.cmd servidor`. Vuelve a preparar con `.\Tello.cmd preparar` si has descargado una versión nueva del proyecto o si el lanzador te indica que falta la preparación.

## Si un paso falla

| Qué ves | Qué hacer |
| --- | --- |
| `dir Tello.cmd` no encuentra el archivo | Comprueba que abriste la rama indicada y la carpeta de dentro del ZIP. Debes ver `Tello.cmd` en el panel de archivos de IntelliJ. |
| `java` no se reconoce o aparece otra versión | Instala JDK 21, revisa que el instalador añada Java a **PATH** y que `JAVA_HOME` apunte al JDK 21, y cierra y vuelve a abrir IntelliJ. |
| `Primero ejecuta Tello.cmd preparar.` | Vuelve al paso 2 y espera el mensaje de preparación. |
| Se rechaza la conexión | Mira la pestaña 1. Debe mostrar `Esperando conexiones...`. Si volvió a la línea de comandos, el servidor se cerró. Vuelve a arrancarlo en esa pestaña. |
| Se rechaza el inicio de sesión | Usa `alumno-a` o `alumno-b` con su contraseña de cuenta. La contraseña de los certificados es la que pide al principio, antes del nombre de usuario. |
| `ERROR:NOT_ACTIVE` o `ERROR:INVALID_TOKEN` | Pide turno otra vez y espera `EVENT:TURN_ACTIVE`. Usa el comando de la tabla tal cual. El cliente añade el código del turno. |
| `ERROR:TELEMETRY_UNAVAILABLE` | La demo está esperando datos recientes del simulador. Mira la pestaña 1 y espera a que vuelva a mostrar `Telemetría activa` y a que tu cliente reciba `EVENT:TURN_ACTIVE`. |

Para seguir el recorrido por dentro, abre primero [LocalDemo.kt](../src/main/kotlin/tools/LocalDemo.kt), luego [Main.kt](../src/main/kotlin/server/Main.kt), [TelloClient.kt](../src/main/kotlin/client/TelloClient.kt) y [TurnManager.kt](../src/main/kotlin/server/TurnManager.kt). Los comentarios están junto al código que realiza cada paso.
