package client

import drone.FlightOrder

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

// Aquí conecto la consola con el servidor y recojo las órdenes del teclado.
fun main() {
    try {
        // Pido el usuario antes de conectar para que dé tiempo a escribir la contraseña.
        val login = loginLine()
        val tls = TlsContexts.client()
        val host = "127.0.0.1"
        val port = 5000

        Socket().use { connection ->
            connection.connect(InetSocketAddress(host, port), 2_000)
            val client = tls.socketFactory.createSocket(connection, host, port, true) as SSLSocket
            client.use { socket ->
                val parameters = socket.sslParameters
                parameters.endpointIdentificationAlgorithm = "HTTPS"
                socket.sslParameters = parameters
                socket.soTimeout = 5_000
                socket.startHandshake()

                println("Canal seguro establecido (${socket.session.protocol}).")
                val console = System.`in`.bufferedReader()
                val writer = socket.getOutputStream().bufferedWriter(Charsets.UTF_8)
                val reader = socket.getInputStream().bufferedReader(Charsets.UTF_8)

                // Primero compruebo el certificado. Solo después envío los datos de acceso.
                writer.write(login)
                writer.newLine()
                writer.flush()
                if (reader.readLine() != "AUTH_OK") {
                    throw IOException("El broker rechazó la autenticación.")
                }
                socket.soTimeout = 0
                println("Autenticación correcta.")

                println("Conectado al broker. Escribe REQUEST_TURN para pedir el turno o QUIT para salir.")
                // Comparto el código del turno entre la tarea que recibe avisos y la que lee el teclado.
                val turnToken = AtomicReference<String?>(null)
                val latestTelemetry = AtomicReference<String?>(null)
                println("Escribe TELEMETRIA para volver a ver la última lectura.")

                // Leo el teclado aparte para poder mostrar la batería y la altura mientras alguien escribe.
                thread(isDaemon = true, name = "entrada-cliente") {
                    try {
                        while (true) {
                            val command = console.readLine()?.trim() ?: "QUIT"
                            if (command.isEmpty()) continue
                            if (command == "TELEMETRIA") {
                                println(latestTelemetry.get() ?: "Esperando la primera lectura.")
                                continue
                            }
                            // La fiesta se queda en esta pantalla. No envío nada al servidor.
                            if (command.equals("FIESTA", ignoreCase = true)) {
                                if (latestTelemetry.get()?.endsWith(";h=0") == true) {
                                    Fiesta.mostrar()
                                } else {
                                    println("Espera a ver h=0 después de aterrizar y escribe FIESTA otra vez.")
                                }
                                continue
                            }

                            val outgoing = if (
                                command.startsWith("COMMAND:") &&
                                FlightOrder.parse(command.removePrefix("COMMAND:")) != null
                            ) {
                                val token = turnToken.get()
                                if (token == null) command else "$command;TOKEN:$token"
                            } else {
                                if (command == "RELEASE_TURN") turnToken.set(null)
                                command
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

                reader.useLines { messages ->
                    messages.forEach { message ->
                        if (message.startsWith("EVENT:TURN_ACTIVE;TOKEN:")) {
                            // Guardo el código aquí para añadirlo a las órdenes sin que nadie tenga que copiarlo.
                            turnToken.set(message.substringAfter(";TOKEN:"))
                            println("EVENT:TURN_ACTIVE")
                        } else if (message.startsWith("EVENT:TELEMETRY;")) {
                            if (latestTelemetry.getAndSet(message) != message) println(message)
                        } else {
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

// En las pruebas leo el usuario y la contraseña de la configuración para evitar teclearlos.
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
