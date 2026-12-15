// Lee comandos del teclado y muestra las respuestas y avisos que llegan del broker.
package client

import java.io.IOException
import java.net.InetSocketAddress
import java.net.Socket
import java.security.GeneralSecurityException
import java.util.concurrent.atomic.AtomicReference
import javax.net.ssl.SSLSocket
import kotlin.system.exitProcess
import security.AccountStore
import security.TlsContexts
import kotlin.concurrent.thread

// Aquí empieza el cliente de consola. Pide los datos de acceso, abre una conexión
// con el servidor, espera el permiso para entrar y luego permite escribir órdenes.
// La dirección 127.0.0.1 indica que el servidor está en el mismo ordenador.
/**
 * Recorrido en pantalla: usuario y contraseña → WELCOME → avisos → órdenes.
 * Si escribes REQUEST_TURN, el servidor puede responder TURN_GRANTED o WAITING:n.
 * El permiso llega en otro mensaje. Espera EVENT:TURN_ACTIVE antes de dar una orden.
 */
fun main() {
    try {
        // Recogemos los datos antes de conectar para que la persona pueda escribir con calma.
        // El servidor cuenta el plazo de acceso a partir de la conexión, no desde que abres el programa.
        val login = loginLine()
        val tls = TlsContexts.client()
        val host = "127.0.0.1"
        val port = 5000

        Socket().use { connection ->
            connection.connect(InetSocketAddress(host, port), 2_000)
            val client = tls.socketFactory.createSocket(connection, host, port, true) as SSLSocket
            client.use { socket ->
                // Además de confiar en el certificado, comprobamos que identifica esta dirección.
                val parameters = socket.sslParameters
                parameters.endpointIdentificationAlgorithm = "HTTPS"
                socket.sslParameters = parameters
                socket.soTimeout = 5_000
                // Aquí se realiza el saludo inicial de TLS. Java comprueba el certificado con los archivos del cliente.
                // Si falla esa comprobación, saltamos al bloque catch y nunca llegamos a enviar el acceso.
                socket.startHandshake()

                println("Canal seguro establecido (${socket.session.protocol}).")
                val console = System.`in`.bufferedReader()
                val writer = socket.getOutputStream().bufferedWriter(Charsets.UTF_8)
                val reader = socket.getInputStream().bufferedReader(Charsets.UTF_8)

                // Enviamos la contraseña después de comprobar el certificado del broker.
                // reader recibe texto del servidor y writer lo envía. Cada mensaje termina con un
                // salto de línea. flush() lo manda en ese momento, sin esperar a acumular más texto.
                writer.write(login)
                writer.newLine()
                writer.flush()
                // Recibir datos cifrados no demuestra que la cuenta sea válida.
                // AUTH_OK es la respuesta que confirma que el usuario y la contraseña han sido aceptados.
                if (reader.readLine() != "AUTH_OK") {
                    throw IOException("El broker rechazó la autenticación.")
                }
                socket.soTimeout = 0
                println("Autenticación correcta.")

                println("Conectado al broker. Escribe REQUEST_TURN para pedir el turno o QUIT para salir.")
                // El hilo que lee los avisos deja aquí el código para el hilo que envía comandos.
                // Tenemos dos hilos que comparten este único valor: uno lo actualiza al recibir el turno y otro lo lee al enviar órdenes.
                // AtomicReference permite compartirlo sin preparar un cerrojo para todo el cliente. null significa «todavía no tengo un código».
                val turnToken = AtomicReference<String?>(null)

                // La consola puede seguir esperando entrada tras un cierre del servidor.
                // Este hilo atiende el teclado. El hilo principal se queda escuchando al servidor,
                // así que la batería y la altura siguen apareciendo aunque aún no estés escribiendo.
                thread(isDaemon = true, name = "entrada-cliente") {
                    try {
                        while (true) {
                            val command = console.readLine()?.trim() ?: "QUIT"
                            if (command.isEmpty()) continue

                            // when compara el comando con los casos de abajo. Si pide consultar o mover
                            // el simulador, añade al mensaje el código del turno que recibió el cliente.
                            val outgoing = when (command) {
                                "COMMAND:battery?", "COMMAND:height?", "COMMAND:takeoff", "COMMAND:land" -> {
                                    val token = turnToken.get()
                                    if (token == null) command else "$command;TOKEN:$token"
                                }
                                // Al liberar el turno borramos nuestra copia local. El servidor comprueba de nuevo quién tiene permiso,
                                // así que una copia antigua tampoco serviría si alguien intenta enviarla manualmente.
                                "RELEASE_TURN" -> {
                                    turnToken.set(null)
                                    command
                                }
                                else -> command
                            }
                            writer.write(outgoing)
                            writer.newLine()
                            writer.flush()
                            if (command == "QUIT") break
                        }
                    } catch (_: IOException) {
                        socket.close()
                    }
                }

                // La red se lee continuamente, aunque nadie escriba en la consola.
                reader.useLines { messages ->
                    messages.forEach { message ->
                        if (message.startsWith("EVENT:TURN_ACTIVE;TOKEN:")) {
                            // substringAfter devuelve el texto que viene después del separador.
                            // En este aviso esa parte es el código de turno, que la persona no necesita copiar.
                            turnToken.set(message.substringAfter(";TOKEN:"))
                            // Mostramos el aviso al usuario, sin volcar el código en la consola.
                            println("EVENT:TURN_ACTIVE")
                        } else {
                            // Al perder el turno, el código anterior tampoco sirve en este cliente.
                            if (message == "EVENT:TURN_REVOKED") turnToken.set(null)
                            println(message)
                        }
                    }
                }
            }
        }
    } catch (e: IOException) {
        clientError("Conexión cerrada", e)
    } catch (e: GeneralSecurityException) {
        clientError("No se pudo preparar TLS", e)
    } catch (e: IllegalArgumentException) {
        clientError("Configuración TLS incompleta", e)
    }
}

private fun clientError(message: String, error: Exception): Nothing {
    System.err.println("$message: ${error.message}")
    exitProcess(1)
}

// El lanzador normal pide los datos en pantalla. El mismo cliente también admite
// datos preparados en el entorno para que las pruebas no tengan que teclear.
private fun loginLine(): String {
    val terminal = System.console()
    val username = System.getenv("TELLO_USERNAME") ?: terminal?.readLine("Usuario: ")
    require(username != null && AccountStore.validUsername(username)) {
        "Indica un usuario válido en la terminal o en TELLO_USERNAME."
    }
    val password = System.getenv("TELLO_PASSWORD")?.toCharArray() ?: terminal?.readPassword("Contraseña: ")
    requireNotNull(password) { "Usa una terminal interactiva o configura TELLO_PASSWORD en el cliente." }
    try {
        require(password.size in 1..AccountStore.MAX_PASSWORD_LENGTH) { "La longitud de la contraseña no es válida." }
        return AccountStore.loginLine(username, String(password))
    } finally {
        password.fill('\u0000')
    }
}
