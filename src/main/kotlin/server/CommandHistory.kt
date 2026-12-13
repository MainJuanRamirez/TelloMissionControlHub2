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

    @Synchronized
    fun snapshot(): List<ExecutedCommand> = entries.sortedBy { it.executedAt }
}
