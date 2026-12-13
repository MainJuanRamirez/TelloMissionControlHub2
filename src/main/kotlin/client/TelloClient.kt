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

fun main() {
    try {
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
                socket.startHandshake()

                println("Canal seguro establecido (${socket.session.protocol}).")
                val console = System.`in`.bufferedReader()
                val writer = socket.getOutputStream().bufferedWriter(Charsets.UTF_8)
                val reader = socket.getInputStream().bufferedReader(Charsets.UTF_8)

                // Enviamos la contraseña después de comprobar el certificado del broker.
                writer.write(login)
                writer.newLine()
                writer.flush()
                if (reader.readLine() != "AUTH_OK") {
                    throw IOException("El broker rechazó la autenticación.")
                }
                socket.soTimeout = 0
                println("Autenticación correcta.")

                println("Conectado al broker. Escribe REQUEST_TURN para pedir el turno o QUIT para salir.")
                // El hilo que lee los avisos deja aquí el código para el hilo que envía comandos.
                val turnToken = AtomicReference<String?>(null)

                // La consola puede seguir esperando entrada tras un cierre del servidor.
                thread(isDaemon = true, name = "entrada-cliente") {
                    try {
                        while (true) {
                            val command = console.readLine()?.trim() ?: "QUIT"
                            if (command.isEmpty()) continue

                            val outgoing = when (command) {
                                "COMMAND:battery?", "COMMAND:height?", "COMMAND:takeoff", "COMMAND:land" -> {
                                    val token = turnToken.get()
                                    if (token == null) command else "$command;TOKEN:$token"
                                }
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
