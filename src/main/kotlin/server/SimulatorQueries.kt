// Deja que el titular consulte la batería o la altura del simulador y registra los resultados correctos.
package server

import drone.DroneConnection
import java.io.IOException
import java.util.UUID

class SimulatorQueries(
    private val turnManager: TurnManager,
    private val history: CommandHistory
) {
    suspend fun execute(userId: String, payload: String): String {
        val command = payload.substringBefore(';')
        val presented = payload.substringAfter(";TOKEN:", "")
        val token = runCatching { UUID.fromString(presented) }.getOrNull()
            ?.takeIf { it.toString().equals(presented, ignoreCase = true) }
        if (command != "battery?" && command != "height?") return "ERROR:UNKNOWN_COMMAND"

        // El turno no se puede ceder entre la comprobación y el envío de la consulta.
        return turnManager.executeIfAuthorized(userId, token) {
            try {
                val response = DroneConnection(host = "127.0.0.1").use { it.sendCommand(command) }
                if (response == "error") {
                    "ERROR:SIMULATOR_QUERY"
                } else {
                    // El historial refleja lo que respondió el simulador, no intentos fallidos.
                    history.record(userId, command)
                    "RESULT:$response"
                }
            } catch (_: IOException) {
                "ERROR:SIMULATOR_QUERY"
            }
        }
    }
}
