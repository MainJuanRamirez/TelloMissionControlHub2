// Guarda en memoria las consultas que acabaron correctamente, para poder mostrarlas en la API.
package server

import java.time.Instant
import java.util.UUID

data class ExecutedCommand(
    val id: String,
    val clientId: String,
    val command: String,
    val executedAt: Instant
)

class CommandHistory {
    private val entries = mutableListOf<ExecutedCommand>()

    @Synchronized
    fun record(clientId: String, command: String) {
        entries.add(ExecutedCommand(UUID.randomUUID().toString(), clientId, command, Instant.now()))
    }

    // La API recibe una copia ordenada. Puede leerla mientras llegan otras consultas.
    @Synchronized
    fun snapshot(): List<ExecutedCommand> = entries.sortedBy { it.executedAt }
}
