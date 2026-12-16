package server

import drone.DroneConnection
import drone.FlightOrder
import java.net.InetSocketAddress
import java.net.SocketTimeoutException
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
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

    // Aquí arranco la escucha de clientes, la telemetría y la API dentro del mismo servidor.
    fun start() = runBlocking(Dispatchers.IO) {
        tls.serverSocketFactory.createServerSocket().use { serverSocket ->
            serverSocket.bind(InetSocketAddress("127.0.0.1", port))
            serverSocket.soTimeout = 1_000

            val telemetryPublisher = TelemetryPublisher()
            val history = CommandHistory()
            val droneHost = if (simulated) "127.0.0.1" else "192.168.10.1"
            val flight = FlightSession(history, physical = !simulated) { command ->
                // Le doy más tiempo al Tello para contestar a una orden que requiere moverse.
                val timeout = when {
                    simulated -> 300
                    FlightOrder.parse(command)?.needsAcknowledgement == true -> 8_000
                    else -> 2_000
                }
                DroneConnection(host = droneHost, responseTimeoutMillis = timeout).use {
                    it.sendCommand(command)
                }
            }
            val turnManager = TurnManager(
                hasTelemetry = { flight.isAvailable(telemetryPublisher.snapshot()) },
                onPilotDisconnected = { flight.requireLandingIfAirborne(telemetryPublisher.snapshot()) }
            )
            val commands = FlightCommands(turnManager, flight)

            BrokerHttpApi(httpPort, turnManager, history, telemetryPublisher).use { api ->
                api.start()
                println("Broker iniciado en el puerto $port (TLS)")
                println("Consultas HTTP en 127.0.0.1:$httpPort")
                println("Esperando conexiones...")

                launch {
                    TelemetryReceiver(
                        telemetryPublisher,
                        senderHost = droneHost,
                        listenHost = if (simulated) "127.0.0.1" else "0.0.0.0"
                    ).listen()
                }

                launch {
                    telemetryPublisher.samples
                        .map { "Telemetría: batería=${it.batteryPercent} %, altura=${it.heightCm} cm" }
                        .distinctUntilChanged()
                        .collect { println(it) }
                }

                launch {
                    while (isActive) {
                        // Reviso la señal y el turno aunque los clientes lleven un rato sin escribir.
                        delay(250)
                        turnManager.refresh { flight.landIfNeeded() }
                    }
                }

                launch {
                    // Solo aviso cuando cambia el estado de la señal, para no repetir el mensaje.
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
                    val clientSocket = try {
                        serverSocket.accept() as SSLSocket
                    } catch (_: SocketTimeoutException) {
                        continue
                    }

                    launch {
                        ClientHandler(clientSocket, turnManager, telemetryPublisher, accounts, commands).handle()
                    }
                }
            }
        }
    }
}
