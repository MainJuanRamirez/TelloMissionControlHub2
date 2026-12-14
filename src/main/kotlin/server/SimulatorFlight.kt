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
    // var guarda un valor que puede cambiar. Separamos dos preguntas: si el simulador
    // podría estar en el aire y si ya decidimos que debe aterrizar antes de seguir.
    private var mayBeAirborne = false
    private var pendingLanding = false

    // Todas estas operaciones se ejecutan con el cerrojo del gestor de turnos puesto.
    fun isAvailable(status: TelemetryStatus): Boolean {
        // Esta condición detecta una señal ausente mientras el simulador podría estar en el aire.
        // La obligación de aterrizar se conserva en pendingLanding aunque el siguiente dato indique que la señal volvió.
        if (status != TelemetryStatus.ACTIVE && mayBeAirborne) {
            pendingLanding = true
        }
        // Recuperar datos no cancela un aterrizaje ya decidido.
        return status == TelemetryStatus.ACTIVE && !pendingLanding
    }

    // Aquí llegan comandos que ya superaron la comprobación del turno.
    // Si el simulador confirma el comando, guardamos un registro con el nombre de quien lo envió.
    fun execute(userId: String, command: String): String {
        // Si se pierde la respuesta de despegue, el simulador podría haber recibido y ejecutado la orden.
        if (command == "takeoff") mayBeAirborne = true
        // exchange devuelve texto si hubo respuesta y null cuando se perdió la comunicación.
        // En ese caso ?: corta este método con un mensaje de error y no escribe un éxito en el historial.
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

    // Este paso lo inicia el vigilante, no un cliente. Un ok confirma que el simulador
    // ya puso la altura a cero. Antes de ese ok, el servidor conserva la pausa.
    fun landIfNeeded() {
        if (!pendingLanding) return

        // Si el simulador tampoco responde aquí, se reintentará en la siguiente revisión.
        if (exchange("land") == "ok") {
            pendingLanding = false
            mayBeAirborne = false
            // El historial marca esta acción con el nombre del vigilante.
            // Eso la distingue de un aterrizaje que solicitó una persona desde su cliente.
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
