package server

import drone.FlightOrder
import java.util.UUID

// Separo la orden de su código de turno antes de pedirle al gestor que la autorice.
class FlightCommands(
    private val turnManager: TurnManager,
    private val flight: FlightSession
) {
    suspend fun execute(userId: String, payload: String): String {
        val command = FlightOrder.parse(payload.substringBefore(';')) ?: return "ERROR:UNKNOWN_COMMAND"
        val presented = payload.substringAfter(";TOKEN:", "")
        val token = runCatching { UUID.fromString(presented) }.getOrNull()
            ?.takeIf { it.toString().equals(presented, ignoreCase = true) }
        return turnManager.executeIfAuthorized(userId, token) {
            flight.execute(userId, command.wireText())
        }
    }
}
