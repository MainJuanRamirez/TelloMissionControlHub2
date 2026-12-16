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

// Atiendo a una conexión desde que compruebo su cuenta hasta que sale de la cola.
class ClientHandler(
    private val socket: SSLSocket,
    private val turnManager: TurnManager,
    private val telemetryPublisher: TelemetryPublisher,
    private val accounts: AccountStore,
    private val commands: FlightCommands
) {
    private val userId = UUID.randomUUID().toString()

    suspend fun handle() {
        var authenticated = false
        try {
            coroutineScope {
                socket.use { clientSocket ->
                    clientSocket.soTimeout = 5_000
                    clientSocket.startHandshake()

                    val reader = clientSocket.getInputStream()
                        .bufferedReader(Charsets.UTF_8)
                    val writer = clientSocket.getOutputStream()
                        .bufferedWriter(Charsets.UTF_8)

                    // Escribo cada línea de una vez para que un aviso no se mezcle con una respuesta.
                    fun sendLine(message: String) {
                        synchronized(writer) {
                            writer.write("$message\n")
                            writer.flush()
                        }
                    }

                    val login = try {
                        readLogin(reader)
                    } catch (_: SocketTimeoutException) {
                        null
                    }
                    if (login == null || !accounts.accepts(login)) {
                        sendLine("ERROR:AUTH_FAILED")
                        return@coroutineScope
                    }
                    authenticated = true
                    // Dejo la conexión abierta aunque el cliente solo esté viendo los datos o esperando su turno.
                    clientSocket.soTimeout = 0
                    sendLine("AUTH_OK")
                    sendLine("WELCOME")

                    val notifications = launch {
                        try {
                            var hadTurn = false
                            turnManager.activeTurn.collect { grant ->
                                val hasTurn = grant?.userId == userId
                                if (hasTurn) {
                                    // Entrego el código únicamente a quien acaba de recibir el turno.
                                    sendLine("EVENT:TURN_ACTIVE;TOKEN:${grant.token}")
                                } else if (hadTurn) {
                                    sendLine("EVENT:TURN_REVOKED")
                                }
                                hadTurn = hasTurn
                            }
                        } catch (e: IOException) {
                            clientSocket.close()
                        }
                    }

                    val queueNotifications = launch {
                        try {
                            var previousPosition = 0
                            turnManager.queue.collect { waiting ->
                                val position = waiting.indexOf(userId) + 1
                                if (position > 0 && position != previousPosition) {
                                    sendLine("EVENT:QUEUE_POSITION:$position")
                                }
                                previousPosition = position
                            }
                        } catch (_: IOException) {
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
                        notifications.cancel()
                        queueNotifications.cancel()
                        telemetryNotifications.cancel()
                    }
                }
            }
        } catch (e: IOException) {
            println("Conexión cerrada: ${e.message}")
        } finally {
            if (authenticated) {
                withContext(NonCancellable) {
                    // Retiro al cliente de la cola incluso si su tarea se canceló.
                    turnManager.disconnect(userId)
                }
            }
        }
    }

    private fun readLogin(reader: BufferedReader): String? {
        // Pongo un plazo para la línea de acceso completa, aunque llegue letra a letra.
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
