# Tello Mission Control Hub

El proyecto deja que dos personas compartan un dron por turnos. Para la demo, el servidor arranca un dron simulado y los clientes ven su batería y altura. Puedes probarlo en tu ordenador sin tener el Tello a mano.

> **¿No ves los comentarios en GitHub?** En la lista de ramas elige [`develop`](https://github.com/MainJuanRamirez/TelloMissionControlHub2/tree/develop). Si tienes el proyecto en IntelliJ, actualiza esa misma rama y abre los archivos enlazados en [Dónde leer el código](#dónde-leer-el-código).

**Para empezar desde cero:** sigue el [manual de primer arranque en Windows](docs/primer-arranque-windows.md). Incluye descarga, instalación, las tres pestañas de IntelliJ y los mensajes que debes ver en cada paso.

## Probar la demo en Windows con IntelliJ

### Antes de empezar

1. En IntelliJ, pulsa **File → Open** y selecciona la carpeta del proyecto que contiene el archivo `Tello.cmd`.
2. Abre **View → Tool Windows → Terminal**. Aparece un panel en la parte inferior de IntelliJ donde puedes escribir comandos. En PowerShell la línea empieza por `PS`. Si tu terminal muestra Git Bash, escribe `powershell` y pulsa **Enter** para usar los comandos de esta guía.
3. Escribe `dir Tello.cmd`. Si IntelliJ muestra el archivo, estás en la carpeta correcta. Escribe también `java -version` y comprueba que la versión empieza por `21`. Si Java no aparece, instala **JDK 21**, configura `JAVA_HOME` y la ruta de Java en Windows, y vuelve a abrir IntelliJ.

Durante la demo usarás **tres pestañas del panel Terminal**, todas dentro de la misma ventana de IntelliJ. El botón **+** de ese panel abre otra pestaña de comandos y deja la anterior funcionando. Es distinto del botón para abrir un archivo en el editor. El dibujo usa nombres para que te orientes. IntelliJ puede llamar **Local** a todas las pestañas.

```text
Panel Terminal de IntelliJ
┌───────────────┬───────────────┬───────────────┬─────┐
│ 1. Servidor   │ 2. Cliente A  │ 3. Cliente B  │  +  │
└───────────────┴───────────────┴───────────────┴─────┘
  Se queda          alumno-a        alumno-b      Abre una
  en marcha                                       pestaña aquí
```

Si no ves el **+**, abre el menú del panel Terminal y busca **New Session** o **Nueva sesión**. Si prefieres usar PowerShell fuera de IntelliJ, puedes abrir tres ventanas de PowerShell en la carpeta del proyecto y seguir el mismo orden.

### 1. Pestaña 1 · Preparar y abrir el servidor

En la primera pestaña, escribe:

```powershell
.\Tello.cmd preparar
```

La primera vez puede tardar porque descarga las herramientas del proyecto. Después, responde a las tres preguntas en este orden:

| Pregunta que aparece | Qué debes escribir |
| --- | --- |
| Contraseña para los certificados | Elige una de al menos seis caracteres. La usarás al abrir el servidor y los dos clientes. |
| Contraseña para `alumno-a` | Elige la contraseña con la que entrará el primer cliente. |
| Contraseña para `alumno-b` | Elige la contraseña con la que entrará el segundo cliente. |

La primera contraseña abre los archivos que ayudan al cliente a comprobar que está hablando con tu servidor. Las otras dos sirven para entrar a cada cuenta. Al escribir una contraseña no verás letras ni asteriscos. Escríbela y pulsa **Enter** como siempre. Cuando salga `Preparación completada.` o `La preparación ya existe.`, en **esa misma pestaña** escribe:

```powershell
.\Tello.cmd servidor
```

Escribe la contraseña de los **certificados**, la primera de la tabla. Espera el mensaje `Esperando conexiones...`. Las líneas de batería y altura que aparezcan después son normales: el servidor está recibiendo datos del simulador. **Deja la pestaña 1 abierta y en marcha.** No escribas en ella el comando de cliente.

### 2. Pestaña 2 · Abrir el cliente A

1. Pulsa **+** en el panel **Terminal**. Deberías ver dos pestañas. Selecciona la que se acaba de abrir. Si se abre en otra carpeta, escribe `cd "C:\ruta\TelloMissionControlHub2"` cambiando la ruta del ejemplo por la carpeta que abriste en IntelliJ. Comprueba que `dir Tello.cmd` encuentra el archivo.
2. En la **pestaña 2**, escribe:

   ```powershell
   .\Tello.cmd cliente
   ```

3. Escribe la contraseña de los **certificados**. Cuando pregunte por el usuario, escribe `alumno-a`. Después, escribe la contraseña que elegiste para **alumno-a**.
4. Si aparece `WELCOME`, el cliente ha entrado. Deberías ver líneas como `EVENT:TELEMETRY;bat=100;h=0`. Significa batería al 100 % y altura de 0 cm. Por ahora deja la pestaña abierta. Pulsa **+** para seguir con el cliente B, sin pulsar la **X** de la pestaña que ya está abierta.

### 3. Pestaña 3 · Abrir el cliente B

Pulsa **+** una vez más. En la **pestaña 3** ejecuta el mismo comando, `.\Tello.cmd cliente`. Escribe la contraseña de los **certificados** y, esta vez, entra como **`alumno-b`** con su propia contraseña. Espera a que aparezca `WELCOME`. Ahora las tres pestañas están en uso.

### 4. Probar cómo se pasan el turno

Haz clic en la pestaña indicada antes de escribir cada comando. Los avisos de batería y altura pueden seguir apareciendo mientras escribes.

| Paso | Haz clic en | Escribe y pulsa **Enter** | Qué comprobar |
| --- | --- | --- | --- |
| 1 | Pestaña 2, cliente A | `REQUEST_TURN` | Aparece `TURN_GRANTED` y también `EVENT:TURN_ACTIVE`. A ya tiene permiso. |
| 2 | Pestaña 3, cliente B | `REQUEST_TURN` | Aparece `WAITING:1`. B queda primero en la cola. |
| 3 | Pestaña 2, cliente A | `COMMAND:battery?` | Aparece `RESULT:100`. A puede consultar la batería. |
| 4 | Pestaña 2, cliente A | `RELEASE_TURN` | A ve `TURN_RELEASED` y, al volver a mirar la pestaña 3, B ve `EVENT:TURN_ACTIVE`. |

Si quieres ver el vuelo, **en la pestaña del cliente que tiene el turno** escribe `COMMAND:takeoff`. Verás `RESULT:ok` y la altura subirá a 50 cm. Escribe `COMMAND:forward 30` para avanzar 30 cm y `COMMAND:cw 90` para girar 90 grados a la derecha. La pestaña del servidor muestra la posición y el rumbo. Escribe `COMMAND:land` para volver a 0 cm.

El turno dura 60 segundos desde que se concede. Si estás mirando los datos o esperando en la cola, puedes dejar el cliente abierto sin escribir. Las líneas `EVENT:TELEMETRY` seguirán apareciendo aunque pegues una orden. Pégala en la pestaña del cliente y pulsa **Intro**. Si vuelve a aparecer `PS C:\...>`, el cliente se ha cerrado. Ejecuta allí otra vez `.\Tello.cmd cliente` y entra de nuevo.

### 5. Cerrar la demo

En las pestañas **2 y 3**, escribe `QUIT` y espera a que vuelva la línea de comandos. Luego selecciona la **pestaña 1**, la del servidor, y pulsa **Ctrl+C**. Así se cierra también el simulador.

La preparación reutiliza las cuentas existentes. Solo necesitas volver a ejecutar `.\Tello.cmd preparar` si acabas de descargar cambios o todavía no has preparado esa cuenta de Windows.

## Dónde leer el código

Sigue este orden. Los comentarios están dentro de los archivos y explican el paso que vas a ver cuando ejecutas la demo.

1. [Main.kt](src/main/kotlin/server/Main.kt) elige el modo simulado, arranca el simulador y lo detiene al cerrar.
2. [TelloClient.kt](src/main/kotlin/client/TelloClient.kt) envía lo que escribes y recibe los avisos del servidor. Guarda el token del turno sin mostrarlo en pantalla.
3. [ClientHandler.kt](src/main/kotlin/server/ClientHandler.kt) comprueba el inicio de sesión y responde a cada cliente.
4. [TurnManager.kt](src/main/kotlin/server/TurnManager.kt) lleva la lista de espera y cambia el permiso cada vez que cambia el turno.
5. [TelloSimulator.kt](src/main/kotlin/simulator/TelloSimulator.kt) mantiene la altura de la demo. [FlightSession.kt](src/main/kotlin/server/FlightSession.kt) pide aterrizar si se pierde la señal con el simulador en el aire.

## Si un paso falla

| Mensaje o problema | Qué comprobar |
| --- | --- |
| Java no se encuentra o la versión es incorrecta | Usa JDK 21 y comprueba su versión con `java -version` en la terminal de IntelliJ. |
| `Primero ejecuta Tello.cmd preparar` | Vuelve al paso de preparar la demo desde la carpeta donde está `Tello.cmd`. |
| La contraseña de los certificados es incorrecta | Es la primera de las tres que te pidió el programa al preparar la demo. |
| Se rechaza la conexión | Abre primero el servidor y espera a que diga `Esperando conexiones...`. |
| Se rechaza el inicio de sesión | Usa `alumno-a` o `alumno-b` con su propia contraseña de cuenta. |
| Ves `ERROR:TELEMETRY_UNAVAILABLE` | El simulador todavía no envía datos recientes. El servidor guarda la cola y vuelve a avisar con `EVENT:TURN_ACTIVE` cuando recupera un turno. |
| El puerto está ocupado | Cierra la demo anterior en la pestaña donde la arrancaste y vuelve a abrir el servidor. |

## Usar el Tello físico

La demo anterior utiliza el simulador. El comando `.\Tello.cmd servidor-auto` intenta detectar el Tello en su Wi-Fi y arranca el simulador si no recibe respuesta. La ruta física ya está implementada y probada con un equipo emulado. Para comprobarla con el aparato del aula, sigue la [prueba supervisada con el Tello](docs/guia-tecnica.md#comprobación-pendiente-con-el-tello-del-aula).

## Pruebas y documentación del proyecto

- En Windows, ejecuta `.\gradlew.bat check` para las pruebas automáticas de Kotlin.
- [Guía técnica](docs/guia-tecnica.md), [seguimiento y resultados](docs/seguimiento.md), [contrato OpenAPI](docs/openapi.yaml) y [diseño de seguridad](docs/diseno-seguridad-tcp.md).
- [Arranque manual y pruebas de Linux](docs/guia-tecnica.md#arranque-manual-y-pruebas-de-integración). Linux se usa para la validación del entorno Cloud, incluida la prueba que pausa el simulador. Para usar la demo en Windows basta con los pasos de arriba.

- [Memoria técnica](docs/memoria-tecnica.md). Resume la arquitectura, los protocolos, las decisiones y las pruebas de la entrega.
