package server

import java.net.SocketTimeoutException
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

}
