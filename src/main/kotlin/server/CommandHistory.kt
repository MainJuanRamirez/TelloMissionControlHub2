// Guarda en memoria las consultas que acabaron correctamente, para poder mostrarlas en la API.
package server

import java.time.Instant
import java.util.UUID

// data class sirve para agrupar datos que van juntos. Una entrada guarda quién
// hizo la consulta, qué pidió y cuándo se completó. No guarda el código del turno.
data class ExecutedCommand(
    val id: String,
    val clientId: String,
    val command: String,
    val executedAt: Instant
)

/**
 * Recibe una entrada solo cuando se confirmó una orden. El vigilante también registra
 * el aterrizaje que pidió. De la entrada se pueden leer el comando, el autor y la hora.
 * El historial es temporal. Se vuelve a empezar al reiniciar el servidor.
 */
class CommandHistory {
    private val entries = mutableListOf<ExecutedCommand>()

    @Synchronized
    // Las entradas se guardan en la memoria del servidor. Al apagarlo desaparecen.
    // Este método también registra el aterrizaje automático como acción del vigilante.
    fun record(clientId: String, command: String) {
        // Cada entrada recibe su propio código y una marca de hora. Así podemos distinguir
        // dos consultas iguales hechas por la misma persona en momentos distintos.
        entries.add(ExecutedCommand(UUID.randomUUID().toString(), clientId, command, Instant.now()))
    }

    // La API recibe una copia ordenada. Puede leerla mientras llegan otras consultas.
    @Synchronized
    // sortedBy prepara otra lista ordenada por hora para la consulta HTTP.
    // El consumidor puede recorrerla sin modificar el historial que usa el servidor.
    fun snapshot(): List<ExecutedCommand> = entries.sortedBy { it.executedAt }
}
