// Comprueba que recuperar una muestra no basta si el aterrizaje aún no ha sido confirmado.
package server

import java.net.SocketTimeoutException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

// La prueba sustituye el envío por una función que falla dos veces y luego confirma.
// Así comprueba los reintentos sin arrancar un simulador ni esperar una pérdida real de red.
/** Finge respuestas perdidas para comprobar que la cola queda pausada hasta confirmar el aterrizaje. */
class FlightSessionTest {
    @Test
    fun reintentaAterrizajeAunqueLaTelemetriaHayaVuelto() {
        val history = CommandHistory()
        var attempts = 0
        val simulator = FlightSession(history) { command ->
            if (command == "takeoff") throw SocketTimeoutException()
            assertEquals("land", command)
            attempts++
            // Las dos primeras respuestas se pierden; la tercera confirma el aterrizaje.
            if (attempts <= 2) throw SocketTimeoutException()
            "ok"
        }

        // Una orden de despegue sin respuesta también exige recuperar el estado con un aterrizaje.
        assertEquals("ERROR:SIMULATOR_QUERY", simulator.execute("piloto", "takeoff"))
        // Marcamos pérdida de señal después de un despegue sin confirmación. El gestor debe conservar la pausa aunque vuelva la telemetría.
        assertFalse(simulator.isAvailable(TelemetrySnapshot(TelemetryStatus.STALE, null, null)))
        // Cada llamada representa una revisión del vigilante. La tercera es la primera que obtiene confirmación.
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
