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

    // Este método mantiene el servidor funcionando. Dispatchers.IO permite asignar
    // las esperas de red a un grupo de hilos pensado para operaciones de entrada y salida.
    fun start() = runBlocking(Dispatchers.IO) {
        // Todas las conexiones de clientes pasan primero por un servidor que sabe hablar TLS.
        tls.serverSocketFactory.createServerSocket().use { serverSocket ->
            serverSocket.bind(InetSocketAddress("127.0.0.1", port))
            serverSocket.soTimeout = 1_000

            val telemetryPublisher = TelemetryPublisher()
            val history = CommandHistory()
            // Solo en la demo creamos el objeto capaz de enviar comandos al simulador.
            // En el modo físico, esta ruta del programa no envía esos comandos.
            val simulator = if (simulated) SimulatorFlight(history) else null
            // En la demo hacen falta muestras recientes y, tras un fallo, un aterrizaje confirmado.
            val turnManager = TurnManager(hasTelemetry = {
                simulator?.isAvailable(telemetryPublisher.status()) ?: true
            })
            // El ? antes de let hace que solo creemos el servicio de órdenes si existe un simulador.
            // Si no se creó, al manejador del cliente le llega null y esa ruta de órdenes queda deshabilitada.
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

                // launch inicia una tarea que puede avanzar por separado. collect recibe cada
                // muestra publicada y permite mostrarla en la consola del servidor.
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
                        // delay espera un cuarto de segundo entre revisiones y deja que otras tareas del servidor avancen.
                        // Esta revisión también corre cuando todos los clientes están en silencio.
                        delay(250)
                        turnManager.refresh { simulator?.landIfNeeded() }
                    }
                }

                // Este vigilante mira cuándo llegó el último dato. Solo escribe cuando hay un
                // cambio de estado para que la consola no repita el mismo aviso cada medio segundo.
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
                    // accept espera al siguiente cliente. Si pasa el plazo de espera de este socket,
                    // continue vuelve al inicio del bucle para que el servidor pueda revisar si debe seguir escuchando.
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
