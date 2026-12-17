package server

import client.ClientSession
import drone.DroneConnection
import drone.FlightOrder
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.SocketTimeoutException
import java.time.Instant
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking

// Imito un Tello en la red local para probar las lecturas y órdenes sin usar el dron físico.
class TelloModeTest {
    @Test
    fun traduceLosDatosDelTelloYDescartaUnaLecturaInvalida() {
        val receiver = TelemetryReceiver(TelemetryPublisher())
        assertEquals(
            TelemetrySample(91, 52, Temperature(61, 64), Velocity(0.25, -0.5, 0.0)),
            receiver.parseSample("pitch:0;roll:0;h:52;bat:91;templ:61;temph:64;vgx:25;vgy:-50;vgz:0;")
        )
        assertEquals(TelemetrySample(100, 0), receiver.parseSample("bat:100;h:0;"))
        assertNull(receiver.parseSample("bat:101;h:0;"))
        assertNull(receiver.parseSample("bat:91;h:desconocida;"))
    }

    @Test
    fun autorizaOrdenesPorUdpYEsperaUnaLecturaEnSueloTrasElAterrizaje() = runBlocking {
        var clock = 0L
        fun sample(height: Int, time: Long = clock) =
            TelemetrySnapshot(TelemetryStatus.ACTIVE, TelemetrySample(91, height), Instant.EPOCH, time)

        val localhost = InetAddress.getLoopbackAddress()
        val history = CommandHistory()
        DatagramSocket(0, localhost).use { emulated ->
            emulated.soTimeout = 2_000
            val commandsReceived = mutableListOf<String>()
            val responder = thread(isDaemon = true) {
                try {
                    repeat(6) {
                        val packet = DatagramPacket(ByteArray(64), 64)
                        emulated.receive(packet)
                        commandsReceived.add(String(packet.data, 0, packet.length, Charsets.UTF_8))
                        val response = "ok".toByteArray()
                        emulated.send(DatagramPacket(response, response.size, packet.socketAddress))
                    }
                } catch (_: SocketTimeoutException) {
                }
            }
            val flight = FlightSession(history, physical = true, nowNanos = { clock }) { command ->
                DroneConnection(localhost.hostAddress, emulated.localPort).use { it.sendCommand(command) }
            }
            var state = sample(0)
            val manager = TurnManager(hasTelemetry = { flight.isAvailable(state) })
            val commands = FlightCommands(manager, flight)
            assertEquals(0, manager.requestTurn("Ana"))
            val grant = checkNotNull(manager.activeTurn.value)
            val takeoff = "takeoff;TOKEN:" + grant.token
            assertEquals("ERROR:NOT_ACTIVE", commands.execute("Luis", takeoff))
            assertEquals("RESULT:ok", commands.execute("Ana", takeoff))
            assertEquals("ERROR:UNKNOWN_COMMAND", commands.execute("Ana", "forward 501;TOKEN:" + grant.token))
            assertEquals("RESULT:ok", commands.execute("Ana", "forward 30;TOKEN:" + grant.token))

            // Pruebo la ruta física con un Tello de prueba que recibe por UDP los tres giros.
            state = sample(52)
            val outgoing = ArrayDeque<String>()
            val client = ClientSession(outgoing::addLast)
            client.onMessage("EVENT:TURN_ACTIVE;TOKEN:${grant.token}")
            client.onMessage("EVENT:TELEMETRY;bat=91;h=52")
            client.onInput("COMMAND:baile")
            repeat(3) {
                val order = outgoing.removeFirst().removePrefix("COMMAND:")
                val result = commands.execute("Ana", order)
                assertEquals("RESULT:ok", result)
                client.onMessage(result)
            }
            assertTrue(outgoing.isEmpty())

            state = TelemetrySnapshot(TelemetryStatus.STALE, TelemetrySample(91, 52), Instant.EPOCH, 0)
            clock = TimeUnit.SECONDS.toNanos(5)
            manager.refresh { flight.landIfNeeded() }
            assertNull(manager.activeTurn.value)
            assertEquals("ERROR:TELEMETRY_UNAVAILABLE", commands.execute("Ana", takeoff))

            state = sample(0, clock - 1)
            // Compruebo que una lectura a cero anterior al «ok» no basta para devolver el turno.
            assertFalse(flight.isAvailable(state))
            state = sample(52, clock + 1)
            assertFalse(flight.isAvailable(state))
            clock++
            state = sample(0)
            manager.refresh { flight.landIfNeeded() }
            val recovered = checkNotNull(manager.activeTurn.value)
            assertEquals("Ana", recovered.userId)
            assertTrue(recovered.token != grant.token)
            assertEquals("ERROR:INVALID_TOKEN", commands.execute("Ana", takeoff))
            responder.join(2_500)
            assertEquals(listOf("takeoff", "forward 30", "cw 45", "ccw 90", "cw 45", "land"), commandsReceived)
            assertEquals(List(5) { "Ana" } + "watchdog", history.snapshot().map(ExecutedCommand::clientId))
        }
    }
    @Test
    fun validaLosLimitesDeDesplazamientoYGiro() {
        for (command in listOf("forward 20", "right 500", "cw 1", "ccw 3600", "up 30", "down 30")) {
            assertEquals(command, FlightOrder.parse(command)?.wireText())
        }
        for (command in listOf("forward 19", "left 501", "cw 0", "ccw 3601", "up -20", "right 20;land")) {
            assertNull(FlightOrder.parse(command))
        }
    }

}
