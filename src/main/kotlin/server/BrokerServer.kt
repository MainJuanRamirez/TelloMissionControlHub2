// Reúne los servicios del broker: recibe conexiones, reparte turnos y escucha las muestras del simulador.
package server

import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.SocketTimeoutException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking

class BrokerServer(
    private val port: Int = 5000,
    private val httpPort: Int = 8090,
    private val simulated: Boolean = false
) {
    private val turnManager = TurnManager()

    fun start() = runBlocking(Dispatchers.IO) {
        ServerSocket().use { serverSocket ->
            serverSocket.bind(InetSocketAddress("127.0.0.1", port))
            serverSocket.soTimeout = 1_000

            val telemetryPublisher = TelemetryPublisher()
            val history = CommandHistory()
            val queries = if (simulated) SimulatorQueries(turnManager, history) else null

            BrokerHttpApi(httpPort, turnManager, history, telemetryPublisher).use { api ->
                api.start()
                println("Broker iniciado en el puerto $port")
                println("Consultas HTTP en 127.0.0.1:$httpPort")
                println("Esperando conexiones...")

                // Una tarea escucha UDP sin interrumpir la llegada de nuevos clientes.
                launch {
                    TelemetryReceiver(telemetryPublisher).listen()
                }

                launch {
                    telemetryPublisher.samples.collect { sample ->
                        println(
                            "Telemetría: batería=${sample.batteryPercent} %, " +
                                    "altura=${sample.heightCm} cm"
                        )
                    }
                }

                launch {
                    while (isActive) {
                        // Revisar el plazo aquí permite cambiar el turno aunque nadie envíe comandos.
                        delay(250)
                        turnManager.expireIfNeeded()
                    }
                }

                launch {
                    var previousStatus: TelemetryStatus? = null

                    while (isActive) {
                        val currentStatus = telemetryPublisher.status()

                        if (currentStatus != previousStatus) {
                            when (currentStatus) {
                                TelemetryStatus.WAITING ->
                                    println("[WATCHDOG] Esperando la primera muestra")

                                TelemetryStatus.ACTIVE ->
                                    println("[WATCHDOG] Telemetría activa")

                                TelemetryStatus.STALE ->
                                    println("[WATCHDOG] 5 segundos sin telemetría")
                            }

                            previousStatus = currentStatus
                        }

                        delay(500)
                    }
                }

                while (isActive) {
                    // Cada conexión tiene su propia tarea de atención.
                    val clientSocket = try {
                        serverSocket.accept()
                    } catch (_: SocketTimeoutException) {
                        continue
                    }

                    launch {
                        ClientHandler(clientSocket, turnManager, telemetryPublisher, queries).handle()
                    }
                }
            }
        }
    }
}

fun main(args: Array<String>) {
    BrokerServer().start()
}
