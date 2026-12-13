// Lee comandos del teclado y muestra las respuestas y avisos que llegan del broker.
package client

import java.io.IOException
import java.net.InetSocketAddress
import java.net.Socket
import java.security.GeneralSecurityException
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

                println("Conectado al broker. Escribe PING, REQUEST_TURN, RELEASE_TURN o QUIT.")

                // La consola puede seguir esperando entrada tras un cierre del servidor.
                thread(isDaemon = true, name = "entrada-cliente") {
                    try {
                        while (true) {
                            val command = console.readLine()?.trim() ?: "QUIT"
                            if (command.isEmpty()) continue

                            writer.write(command)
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
                    messages.forEach(::println)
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
