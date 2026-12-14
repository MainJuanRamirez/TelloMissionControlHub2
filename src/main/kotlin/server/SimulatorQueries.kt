// Comprueba el permiso del titular antes de enviar un comando al simulador.
package server

import java.util.UUID

class SimulatorQueries(
    private val turnManager: TurnManager,
    private val simulator: SimulatorFlight
) {
    // El cliente manda una línea como COMMAND:battery?;TOKEN:... . El manejador quita
    // COMMAND: y aquí separamos la consulta del código. UUID es el formato del código.
    suspend fun execute(userId: String, payload: String): String {
        val command = payload.substringBefore(';')
        // Si el cliente omitió el código usamos texto vacío. Si el código no se puede leer como UUID,
        // getOrNull deja null. El gestor sabe rechazar tanto ese caso como un código distinto del vigente.
        val presented = payload.substringAfter(";TOKEN:", "")
        val token = runCatching { UUID.fromString(presented) }.getOrNull()
            ?.takeIf { it.toString().equals(presented, ignoreCase = true) }
        // Solo estas cuatro órdenes existen en la demo. Las demás se rechazan antes
        // de abrir la comunicación con el simulador.
        if (command !in setOf("battery?", "height?", "takeoff", "land")) return "ERROR:UNKNOWN_COMMAND"

        // Validar el turno y enviar el comando forman un solo paso: nadie puede intercalarse.
        // Pasamos la operación en un bloque entre llaves. El gestor decidirá si lo ejecuta;
        // llegar a esta línea no implica que la orden se haya enviado todavía.
        return turnManager.executeIfAuthorized(userId, token) {
            simulator.execute(userId, command)
        }
    }
}
