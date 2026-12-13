// Comprueba el permiso del titular antes de enviar un comando al simulador.
package server

import java.util.UUID

class SimulatorQueries(
    private val turnManager: TurnManager,
    private val simulator: SimulatorFlight
) {
    suspend fun execute(userId: String, payload: String): String {
        val command = payload.substringBefore(';')
        val presented = payload.substringAfter(";TOKEN:", "")
        val token = runCatching { UUID.fromString(presented) }.getOrNull()
            ?.takeIf { it.toString().equals(presented, ignoreCase = true) }
        if (command !in setOf("battery?", "height?", "takeoff", "land")) return "ERROR:UNKNOWN_COMMAND"

        // Validar el turno y enviar el comando forman un solo paso: nadie puede intercalarse.
        return turnManager.executeIfAuthorized(userId, token) {
            simulator.execute(userId, command)
        }
    }
}
