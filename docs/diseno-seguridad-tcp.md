# Diseño de autenticación y TLS para TCP (RA5)

Este documento conserva el diseño de RA5. En `212c609`, el broker y su cliente todavía usaban TCP local sin TLS. La sección de TLS ya se integró en el código y se verifica en la [prueba de integración](../scripts/prueba-simulacion.py). La autenticación de cuentas y la comprobación del token para consultas al simulador también están implementadas. La prueba aislada de JDK continúa disponible para comprobar los dos almacenes por separado.

## Qué protege cada pieza

| Pieza | Problema que resuelve | Punto de integración |
| --- | --- | --- |
| TLS | Protege las líneas TCP en tránsito y permite verificar la identidad del broker. El certificado vincula una clave pública con los nombres o direcciones admitidos. | [BrokerServer.kt](../src/main/kotlin/server/BrokerServer.kt) aceptará con `SSLServerSocket`. [TelloClient.kt](../src/main/kotlin/client/TelloClient.kt) conectará con `SSLSocket`. |
| Autenticación | Confirma qué cuenta está detrás de la conexión. Un hash es un resumen que se recalcula al verificar una contraseña. La sal es un valor aleatorio diferente por cuenta. | [ClientHandler.kt](../src/main/kotlin/server/ClientHandler.kt) consultará un almacén local antes de suscribirse a los eventos o gestionar el turno. |
| Token temporal | Autoriza a una conexión autenticada a actuar durante una concesión concreta del turno. | [TurnManager.kt](../src/main/kotlin/server/TurnManager.kt) gestionará la concesión y su revocación bajo el mismo Mutex. [SimulatorQueries.kt](../src/main/kotlin/server/SimulatorQueries.kt) comprobará la autorización antes de consultar el simulador. |

El requisito de TLS cubre todo el protocolo TCP de clientes, incluido `PING`. [OpenAPI](openapi.yaml) sigue describiendo el servicio HTTP de solo consulta en la interfaz local según RA4. Sus identificadores públicos de sesión se mantienen separados del token. Los canales UDP del simulador y del dispositivo quedan fuera de TLS.

## 1. Establecer el canal TLS

```text
Cliente → negocia TLS → verifica certificado y nombre
Cliente → AUTH dentro del canal TLS → broker verifica la cuenta
Broker  → AUTH_OK → habilita eventos y peticiones
```

La clave privada y el certificado del broker se guardarán en un PKCS#12 del servidor. El cliente tendrá otro almacén de confianza con la parte pública del certificado de laboratorio. Un almacén de confianza indica qué certificados acepta el cliente. Ambos extremos usan Java 21 y JSSE, la biblioteca TLS de Java. El cliente configura la identificación del extremo con `SSLParameters.setEndpointIdentificationAlgorithm("HTTPS")`. Ese nombre selecciona cómo comprobar la dirección del certificado. El canal seguirá transportando líneas del protocolo TCP del proyecto.

Antes de enviar credenciales, el cliente completará `startHandshake()`, la negociación TLS. El servidor limita la espera de lectura durante la negociación TLS y cierra la conexión si falla. Después de TLS, el manejador limita la línea de autenticación a 4096 caracteres y concede cinco segundos para recibirla completa. La migración usará el mismo puerto local 5000 y requerirá actualizar cliente y broker juntos.

Para preparar material local del laboratorio, ejecutad estos comandos en una carpeta fuera del repositorio. Usad el `keytool` del JDK 21 y dejad que pida las contraseñas de los almacenes. Los comandos funcionan en Linux y en PowerShell si el JDK está en `PATH`.

```text
keytool -genkeypair -alias tello-broker -keyalg EC -groupname secp256r1 -storetype PKCS12 -keystore broker.p12 -dname "CN=Tello Broker Laboratorio" -ext "SAN=DNS:localhost,IP:127.0.0.1" -validity 30
keytool -exportcert -rfc -alias tello-broker -keystore broker.p12 -file broker.crt
keytool -printcert -file broker.crt
keytool -importcert -alias tello-broker -storetype PKCS12 -keystore confianza.p12 -file broker.crt
```

El campo SAN enumera las direcciones que el cliente puede verificar. Si se comparte `broker.crt` con el otro integrante, comparad la huella SHA-256 mostrada por `-printcert` con la del equipo que generó el certificado antes de confirmar la importación. Conservad `broker.p12`, las contraseñas de los almacenes y el archivo de cuentas fuera de Git. La configuración de IntelliJ y de terminal deberá indicar las rutas según el proceso que se ejecute.

## 2. Autenticar la conexión

La primera línea de aplicación será una solicitud como `AUTH:{"username":"alumno","password":"<contraseña escrita en el cliente>"}`. El prefijo identifica la operación. JSON delimita ambos campos y permite representar caracteres especiales. El cliente recogerá la contraseña con una entrada que no la muestre cuando haya consola, y la enviará después de verificar el certificado.

El archivo de cuentas guarda un nombre único, una sal aleatoria de 16 bytes generada con `SecureRandom` y el resumen SHA-256. El formato local es una lista JSON con campos `username`, `saltBase64` y `hashBase64`. Base64 representa bytes como texto. Para comprobar la contraseña se decodifica la sal, se concatena con los bytes UTF-8 de la contraseña y se recalcula el resumen. Se compararán los bytes del resumen mediante `MessageDigest.isEqual`. SHA-256 con sal es el requisito académico. En un servicio de producción se usaría una función específica para contraseñas, como Argon2id.

| Resultado | Comportamiento |
| --- | --- |
| Cuenta y contraseña válidas | `AUTH_OK`; se habilitan turnos y eventos. |
| Credenciales erróneas o formato inválido | `ERROR:AUTH_FAILED`; el servidor cierra la conexión con el mismo mensaje para todas las causas. |
| Se envía un comando antes de autenticarse | Se rechaza la conexión antes de crear una suscripción o tocar la cola. |

La cuenta identifica a la persona y la sesión identifica a una conexión. Las líneas de autenticación, las contraseñas y los tokens quedan fuera de los registros. La lectura previa a la autenticación tendrá tamaño y tiempo máximos para evitar que una línea incompleta retenga el manejador indefinidamente.

## 3. Conceder y revocar el token de turno

Una conexión autenticada empieza como observadora y mantiene acceso a los avisos del broker. `REQUEST_TURN` conserva la cola FIFO. Cada nueva concesión crea un UUID distinto. La concesión incluye el identificador de conexión, el token y el inicio medido con reloj monotónico. El manejador envía el token solo al titular mediante `EVENT:TURN_ACTIVE;TOKEN:<uuid>`. El cliente conservará ese valor en memoria. Si responde, `TURN_GRANTED` sigue indicando que la petición obtuvo el turno; el cliente espera el evento para disponer del token.

En la demo, el cliente adjunta el token automáticamente al escribir `COMMAND:battery?` y envía al servidor, por ejemplo, `COMMAND:battery?;TOKEN:<uuid>`. El servidor validará bajo el Mutex que la concesión pertenece a esa conexión, sigue vigente y coincide con el UUID recibido. Después comprobará que la operación está admitida antes de enviarla al simulador. Solo las ejecuciones correctas entrarán en el historial y llevarán el nombre de la consulta sin el sufijo del token.

Al liberar el turno, desconectarse o cumplir los 60 segundos, el gestor invalida la concesión y concede otra al siguiente cliente. El nuevo titular recibe un UUID nuevo aunque se trate de la misma cuenta. Verificar identidad, vencimiento y token en el mismo estado evita que una revocación entre dos lecturas independientes deje pasar una consulta antigua.

## 4. Evidencias y comprobaciones pendientes

La [prueba aislada](../scripts/PruebaTls.java) abre un puerto local temporal, negocia TLS y confirma que el servidor recibe un byte de prueba únicamente en el caso válido. Para repetirla, generad los dos PKCS#12 de la sección 1 con la misma contraseña temporal de laboratorio y ejecutad desde la raíz `java scripts/PruebaTls.java <carpeta-de-los-almacenes>` con el JDK 21. El programa solicita la contraseña. En automatización también acepta `TELLO_RA5_PROOF_PASS` en el entorno de la prueba.

**Resultado en Linux.** Java 21 negoció TLS 1.3 con `127.0.0.1` al confiar en el certificado. Rechazó tanto un nombre que no figuraba en el SAN como el certificado de laboratorio al usar el almacén predeterminado del JDK. Esta ejecución comprueba JSSE y los almacenes de prueba. Los casos siguientes separan los que ya se comprueban en el broker de los que quedan para la autenticación y el token.

| Comprobación | Resultado esperado |
| --- | --- |
| Cliente del proyecto con certificado válido y dirección incluida en SAN | Verificado en Linux. Ambos clientes negociaron TLS 1.3 y recibieron `WELCOME`. |
| Cliente sin el certificado de confianza, nombre distinto o conexión en texto plano | Verificado en Linux. El canal se rechazó antes de intercambiar mensajes de aplicación. |
| Contraseña válida, inválida y comando anticipado | Verificado en Linux. Solo las credenciales válidas habilitaron turnos y telemetría. |
| Usuario en espera, titular con token correcto y otra conexión que intenta reutilizarlo | Verificado en Linux con pruebas de turno y consultas simuladas. El servidor exige tanto la identidad de la conexión como el token de su concesión. |
| Liberación, caducidad y desconexión | Verificado en pruebas de Kotlin. El token anterior deja de servir y la siguiente concesión recibe un UUID diferente. |
| Consulta del historial HTTP | Las pruebas integradas comprobaron que una consulta rechazada no entra en el historial y que las aceptadas conservan su formato sin token. |

Al implementar estos casos, repetid la prueba de integración con dos cuentas de laboratorio y conservad los resultados sin secretos. En Windows, comprobad también las rutas de ambos almacenes desde IntelliJ. La revisión de equipo puede usar dos preguntas: qué diferencia hay entre el certificado y el token, y qué comprueba el Mutex justo antes de una consulta.
