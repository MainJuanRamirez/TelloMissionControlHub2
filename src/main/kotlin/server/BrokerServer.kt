// Reúne los servicios del broker: recibe conexiones, reparte turnos y escucha las muestras del simulador.
package server

import java.net.InetSocketAddress
import java.net.SocketTimeoutException
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import security.AccountStore
import security.TlsContexts

class BrokerServer(
    private val port: Int = 5000,
    private val httpPort: Int = 8090,
    private val simulated: Boolean = false,
    private val tls: SSLContext = TlsContexts.server(),
    private val accounts: AccountStore = AccountStore.fromEnvironment()
) {

    fun start() = runBlocking(Dispatchers.IO) {
        // Todas las conexiones de clientes pasan primero por un servidor que sabe hablar TLS.
        tls.serverSocketFactory.createServerSocket().use { serverSocket ->
            serverSocket.bind(InetSocketAddress("127.0.0.1", port))
            serverSocket.soTimeout = 1_000

            val telemetryPublisher = TelemetryPublisher()
            val history = CommandHistory()
            val simulator = if (simulated) SimulatorFlight(history) else null
            // En la demo hacen falta muestras recientes y, tras un fallo, un aterrizaje confirmado.
            val turnManager = TurnManager(hasTelemetry = {
                simulator?.isAvailable(telemetryPublisher.status()) ?: true
            })
            val queries = simulator?.let { SimulatorQueries(turnManager, it) }

            BrokerHttpApi(httpPort, turnManager, history, telemetryPublisher).use { api ->
                api.start()
                println("Broker iniciado en el puerto $port (TLS)")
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
                        // Revisa el plazo y la señal aunque ningún cliente esté enviando órdenes.
                        delay(250)
                        turnManager.refresh { simulator?.landIfNeeded() }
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
                        serverSocket.accept() as SSLSocket
                    } catch (_: SocketTimeoutException) {
                        continue
                    }

                    launch {
                        ClientHandler(clientSocket, turnManager, telemetryPublisher, accounts, queries).handle()
                    }
                }
            }
        }
    }
}

fun main(args: Array<String>) {
    BrokerServer().start()
}
