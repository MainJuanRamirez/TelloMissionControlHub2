// Recuerda si el simulador puede estar en el aire y confirma su aterrizaje antes de devolver el turno.
package server

import drone.DroneConnection
import java.io.IOException

class SimulatorFlight(
    private val history: CommandHistory,
    private val send: (String) -> String = { command ->
        DroneConnection(host = "127.0.0.1", responseTimeoutMillis = 300).use { it.sendCommand(command) }
    }
) {
    private var mayBeAirborne = false
    private var pendingLanding = false

    // Todas estas operaciones se ejecutan con el cerrojo del gestor de turnos puesto.
    fun isAvailable(status: TelemetryStatus): Boolean {
        if (status != TelemetryStatus.ACTIVE && mayBeAirborne) {
            pendingLanding = true
        }
        // Recuperar datos no cancela un aterrizaje ya decidido.
        return status == TelemetryStatus.ACTIVE && !pendingLanding
    }

    fun execute(userId: String, command: String): String {
        // Si se pierde la respuesta de despegue, el simulador podría haber recibido y ejecutado la orden.
        if (command == "takeoff") mayBeAirborne = true
        val response = exchange(command) ?: return "ERROR:SIMULATOR_QUERY"
        if (response == "error") return "ERROR:SIMULATOR_QUERY"
        if (command == "land") {
            if (response != "ok") return "ERROR:SIMULATOR_QUERY"
            mayBeAirborne = false
        }
        if (command == "takeoff" && response != "ok") return "ERROR:SIMULATOR_QUERY"

        history.record(userId, command)
        return "RESULT:$response"
    }

    fun landIfNeeded() {
        if (!pendingLanding) return

        // Si el simulador tampoco responde aquí, se reintentará en la siguiente revisión.
        if (exchange("land") == "ok") {
            pendingLanding = false
            mayBeAirborne = false
            history.record("watchdog", "land")
            println("[WATCHDOG] Aterrizaje simulado confirmado")
        }
    }

    private fun exchange(command: String): String? = try {
        send(command)
    } catch (_: IOException) {
        null
    }
}
