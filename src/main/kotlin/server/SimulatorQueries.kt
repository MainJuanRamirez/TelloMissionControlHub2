package server

import drone.DroneConnection
import java.io.IOException

class SimulatorQueries(
    private val turnManager: TurnManager,
    private val history: CommandHistory
) {
    suspend fun execute(userId: String, command: String): String {
        if (command != "battery?" && command != "height?") return "ERROR:UNKNOWN_COMMAND"

        return turnManager.executeIfActive(userId) {
            try {
                val response = DroneConnection(host = "127.0.0.1").use { it.sendCommand(command) }
                if (response == "error") {
                    "ERROR:SIMULATOR_QUERY"
                } else {
                    history.record(userId, command)
                    "RESULT:$response"
                }
            } catch (_: IOException) {
                "ERROR:SIMULATOR_QUERY"
            }
        } ?: "ERROR:NOT_ACTIVE"
    }
}
