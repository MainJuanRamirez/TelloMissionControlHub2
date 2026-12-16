package server

import java.net.SocketTimeoutException
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

// Hago que se pierdan dos respuestas para comprobar que el vigilante insiste en aterrizar.
class FlightSessionTest {
    @Test
    fun reintentaAterrizajeAunqueLaTelemetriaHayaVuelto() {
        val history = CommandHistory()
        var attempts = 0
        val simulator = FlightSession(history) { command ->
            if (command == "takeoff") throw SocketTimeoutException()
            assertEquals("land", command)
            attempts++
            if (attempts <= 2) throw SocketTimeoutException()
            "ok"
        }

        assertEquals("ERROR:SIMULATOR_QUERY", simulator.execute("piloto", "takeoff"))
        assertFalse(simulator.isAvailable(TelemetrySnapshot(TelemetryStatus.STALE, null, null)))
        simulator.landIfNeeded()
        assertFalse(simulator.isAvailable(TelemetrySnapshot(TelemetryStatus.ACTIVE, null, null)))
        simulator.landIfNeeded()
        assertFalse(simulator.isAvailable(TelemetrySnapshot(TelemetryStatus.ACTIVE, null, null)))
        assertTrue(history.snapshot().isEmpty())

        simulator.landIfNeeded()
        simulator.landIfNeeded()
        assertTrue(simulator.isAvailable(TelemetrySnapshot(TelemetryStatus.ACTIVE, null, null)))
        assertEquals(listOf("land"), history.snapshot().map(ExecutedCommand::command))
        assertEquals(3, attempts)
    }

    @Test
    fun esperaUnaLecturaDeSueloTrasPerderAlPiloto() = runBlocking {
        var clock = 10L
        fun reading(height: Int) = TelemetrySnapshot(
            TelemetryStatus.ACTIVE, TelemetrySample(100, height), null, clock
        )
        var sample = reading(50)
        val sent = mutableListOf<String>()
        val flight = FlightSession(CommandHistory(), physical = true, nowNanos = { clock }) { command ->
            sent.add(command)
            "ok"
        }
        val manager = TurnManager(
            hasTelemetry = { flight.isAvailable(sample) },
            onPilotDisconnected = { flight.requireLandingIfAirborne(sample) }
        )
        assertEquals(0, manager.requestTurn("piloto"))
        assertEquals(1, manager.requestTurn("siguiente"))

        manager.disconnect("piloto")
        assertEquals(TurnSnapshot(null, listOf("siguiente")), manager.snapshot())
        manager.refresh { flight.landIfNeeded() }
        assertEquals(listOf("land"), sent)
        assertEquals(TurnSnapshot(null, listOf("siguiente")), manager.snapshot())

        clock++
        sample = reading(0)
        assertEquals(TurnSnapshot("siguiente", emptyList()), manager.snapshot())
    }

}
