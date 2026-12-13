// Atiende a un cliente y le envía tanto las respuestas a sus comandos como los avisos espontáneos.
package server

import java.io.IOException
import javax.net.ssl.SSLSocket
import java.util.UUID
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class ClientHandler(
    private val socket: SSLSocket,
    private val turnManager: TurnManager,
    private val telemetryPublisher: TelemetryPublisher,
    private val queries: SimulatorQueries? = null
) {
    private val userId = UUID.randomUUID().toString()

    suspend fun handle() {
        try {
            coroutineScope {
                socket.use { clientSocket ->
                    // Acordamos el canal cifrado antes de leer comandos o enviar WELCOME.
                    clientSocket.soTimeout = 5_000
                    clientSocket.startHandshake()
                    clientSocket.soTimeout = 30_000

                    val reader = clientSocket.getInputStream()
                        .bufferedReader(Charsets.UTF_8)
                    val writer = clientSocket.getOutputStream()
                        .bufferedWriter(Charsets.UTF_8)

                    fun sendLine(message: String) {
                        // Los avisos y las respuestas comparten la salida. Escribimos una línea cada vez.
                        synchronized(writer) {
                            writer.write("$message\n")
                            writer.flush()
                        }
                    }

                    sendLine("WELCOME")

                    val notifications = launch {
                        try {
                            turnManager.activeTurn.collect { activeUser ->
                                if (activeUser == userId) {
                                    sendLine("EVENT:TURN_ACTIVE")
                                }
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
                            val message = reader.readLine() ?: break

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

                                "COMMAND:battery?", "COMMAND:height?" ->
                                    queries?.execute(userId, message.removePrefix("COMMAND:"))
                                        ?: "ERROR:UNKNOWN_COMMAND"

                                "QUIT" -> "BYE"
                                else -> "ERROR:UNKNOWN_COMMAND"
                            }

                            sendLine(response)

                            if (message == "QUIT") {
                                break
                            }
                        }
                    } finally {
                        notifications.cancel()
                        telemetryNotifications.cancel()
                    }
                }
            }
        } catch (e: IOException) {
            println("Conexión cerrada: ${e.message}")
        } finally {
            // Quitamos al cliente de la cola incluso si su tarea se ha cancelado.
            withContext(NonCancellable) {
                turnManager.disconnect(userId)
            }
        }
    }
}
