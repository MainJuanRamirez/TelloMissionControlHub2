// Atiende a un cliente y le envía tanto las respuestas a sus comandos como los avisos espontáneos.
package server

import java.io.BufferedReader
import java.io.IOException
import java.net.SocketTimeoutException
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLSocket
import java.util.UUID
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import security.AccountStore

/**
 * Una instancia dura lo que dura una conexión. Primero verifica la cuenta y luego lee
 * líneas de órdenes y escucha cambios del servidor, como un permiso o una nueva lectura.
 * Al salir, quita esa conexión de la cola y devuelve el turno si lo tenía.
 */
class ClientHandler(
    private val socket: SSLSocket,
    private val turnManager: TurnManager,
    private val telemetryPublisher: TelemetryPublisher,
    private val accounts: AccountStore,
    private val commands: FlightCommands
) {
    // El servidor asigna un identificador distinto a cada conexión. Si alguien sale y
    // vuelve a entrar con la misma cuenta, la conexión nueva tiene otro identificador.
    private val userId = UUID.randomUUID().toString()

    suspend fun handle() {
        var authenticated = false
        try {
            coroutineScope {
                socket.use { clientSocket ->
                    // Acordamos el canal cifrado antes de leer comandos o enviar WELCOME.
                    clientSocket.soTimeout = 5_000
                    clientSocket.startHandshake()

                    val reader = clientSocket.getInputStream()
                        .bufferedReader(Charsets.UTF_8)
                    val writer = clientSocket.getOutputStream()
                        .bufferedWriter(Charsets.UTF_8)

                    // El mismo cliente recibe respuestas cuando escribe y avisos aunque esté en silencio.
                    // Protegemos cada mensaje completo para que dos tareas no escriban sus mitades mezcladas.
                    fun sendLine(message: String) {
                        // Los avisos y las respuestas comparten la salida. Escribimos una línea cada vez.
                        synchronized(writer) {
                            writer.write("$message\n")
                            writer.flush()
                        }
                    }

                    // Solo una sesión identificada puede entrar a la cola o escuchar los avisos.
                    // La primera línea debe traer el acceso a la cuenta. Solo después de comprobarla
                    // se crean las tareas que envían avisos. Así nadie sin acceso recibe telemetría ni un turno.
                    val login = try {
                        readLogin(reader)
                    } catch (_: SocketTimeoutException) {
                        null
                    }
                    if (login == null || !accounts.accepts(login)) {
                        sendLine("ERROR:AUTH_FAILED")
                        return@coroutineScope
                    }
                    // Una vez identificada, la persona puede mirar los datos o esperar en la cola sin escribir.
                    // El cero quita el límite de espera de lectura. El turno sigue caducando a los 60 segundos
                    // en el gestor de turnos. Si se cierra la conexión, dejamos de enviar datos y retiramos al cliente.
                    authenticated = true
                    clientSocket.soTimeout = 0
                    sendLine("AUTH_OK")
                    sendLine("WELCOME")

                    val notifications = launch {
                        try {
                            var hadTurn = false
                            turnManager.activeTurn.collect { grant ->
                                val hasTurn = grant?.userId == userId
                                if (hasTurn) {
                                    // El código del turno viaja solo a la conexión que lo ha recibido.
                                    sendLine("EVENT:TURN_ACTIVE;TOKEN:${grant.token}")
                                // Solo avisamos de la pérdida de turno si esta misma conexión lo tenía antes.
                                // Un usuario que sigue esperando no recibe una revocación por el turno de otra persona.
                                } else if (hadTurn) {
                                    sendLine("EVENT:TURN_REVOKED")
                                }
                                hadTurn = hasTurn
                            }
                        } catch (e: IOException) {
                            clientSocket.close()
                        }
                    }

                    val telemetryNotifications = launch {
                        try {
                            telemetryPublisher.samples.collect { sample ->
                                sendLine(
                                    "EVENT:TELEMETRY;bat=${sample.batteryPercent};h=${sample.heightCm}"
                                )
                            }
                        } catch (e: IOException) {
                            clientSocket.close()
                        }
                    }

                    try {
                        while (true) {
                            // Cada vuelta atiende una sola línea del cliente. Si la conexión se cerró y ya no hay línea,
                            // readLine devuelve null y break sale del bucle.
                            val message = reader.readLine() ?: break

                            // when decide qué tarea corresponde al texto recibido. Cada caso construye
                            // la respuesta que enviamos al final. Las solicitudes desconocidas reciben un error.
                            val response = when (message) {
                                "PING" -> "PONG"

                                "REQUEST_TURN" -> {
                                    val position = turnManager.requestTurn(userId)
                                    if (position == 0) {
                                        "TURN_GRANTED"
                                    } else {
                                        "WAITING:$position"
                                    }
                                }

                                "RELEASE_TURN" -> {
                                    if (turnManager.releaseTurn(userId)) {
                                        "TURN_RELEASED"
                                    } else {
                                        "ERROR:NOT_ACTIVE"
                                    }
                                }

                                "QUIT" -> "BYE"
                                else -> if (message.startsWith("COMMAND:")) {
                                    commands.execute(userId, message.removePrefix("COMMAND:"))
                                } else {
                                    "ERROR:UNKNOWN_COMMAND"
                                }
                            }

                            sendLine(response)

                            if (message == "QUIT") {
                                break
                            }
                        }
                    } finally {
                        // Al salir dejamos de enviar avisos y de escuchar cambios para este cliente.
                        // El bloque finally corre tanto después de QUIT como después de un error al leer.
                        notifications.cancel()
                        telemetryNotifications.cancel()
                    }
                }
            }
        } catch (e: IOException) {
            println("Conexión cerrada: ${e.message}")
        } finally {
            // Quitamos al cliente de la cola incluso si su tarea se ha cancelado.
            if (authenticated) {
                withContext(NonCancellable) {
                    turnManager.disconnect(userId)
                }
            }
        }
    }

    // Leemos como máximo una línea de acceso. Si llega a medias, dejamos de esperar
    // al vencer el plazo. ? en String? permite devolver null cuando no tenemos una línea válida.
    private fun readLogin(reader: BufferedReader): String? {
        // El plazo cubre toda la línea, aunque el otro extremo envíe un carácter de vez en cuando.
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
        val line = StringBuilder()
        while (line.length <= AccountStore.MAX_AUTH_LINE) {
            val remaining = deadline - System.nanoTime()
            if (remaining <= 0) return null
            socket.soTimeout = TimeUnit.NANOSECONDS.toMillis(remaining).coerceAtLeast(1).toInt()
            when (val next = reader.read()) {
                -1 -> return null
                '\n'.code -> return line.toString().removeSuffix("\r")
                else -> line.append(next.toChar())
            }
        }
        return null
    }
}
