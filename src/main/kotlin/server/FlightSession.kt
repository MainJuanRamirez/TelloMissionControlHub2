// Recuerda si el dron puede estar en el aire. Si se pierde la señal, comprueba el aterrizaje antes de devolver el turno.
package server

import drone.FlightOrder
import java.io.IOException

/**
 * Recuerda si un despegue pudo ejecutarse y si queda un aterrizaje por confirmar.
 * Si el dron deja de enviar datos durante el vuelo, el vigilante pide aterrizar.
 * Con el Tello, la cola solo se reabre después de un ok y de una lectura posterior a cero.
 */
class FlightSession(
    private val history: CommandHistory,
    private val physical: Boolean = false,
    private val nowNanos: () -> Long = System::nanoTime,
    private val send: (String) -> String
) {
    // var guarda un valor que puede cambiar. Separamos dos preguntas: si el simulador
    // podría estar en el aire y si ya decidimos que debe aterrizar antes de seguir.
    private var mayBeAirborne = false
    private var pendingLanding = false
    private var landingAcknowledgedAt: Long? = null
    private var lastLandingAttempt: Long? = null

    // Todas estas operaciones se ejecutan con el cerrojo del gestor de turnos puesto.
    fun isAvailable(state: TelemetrySnapshot): Boolean {
        val hasSignal = state.status == TelemetryStatus.ACTIVE
        // Para el Tello también tenemos en cuenta la última altura conocida: ya podía estar en el aire.
        if (!hasSignal && (mayBeAirborne || (physical && (state.sample?.heightCm ?: 0) > 0))) {
            if (!pendingLanding) {
                pendingLanding = true
                landingAcknowledgedAt = null
                lastLandingAttempt = null
            }
        }

        // Recuperar datos no cancela un aterrizaje ya decidido. En el Tello esperamos
        // que la orden haya sido aceptada y que una lectura reciente indique altura cero.
        val confirmedAt = landingAcknowledgedAt
        val receivedAt = state.receivedAtNanos
        if (physical && pendingLanding && hasSignal && state.sample?.heightCm == 0 &&
            confirmedAt != null && receivedAt != null && receivedAt - confirmedAt >= 0
        ) {
            clearLanding()
            println("[WATCHDOG] Aterrizaje del Tello confirmado por la telemetría")
        }
        return hasSignal && !pendingLanding
    }

    // Aquí llegan comandos que ya superaron la comprobación del turno.
    // Si el simulador confirma el comando, guardamos un registro con el nombre de quien lo envió.
    fun execute(userId: String, command: String): String {
        // Si se pierde la respuesta, el dron podría haber despegado o recibido un movimiento.
        val order = checkNotNull(FlightOrder.parse(command))
        if (command == "takeoff" || order.isMovement) mayBeAirborne = true
        // exchange devuelve texto si hubo respuesta y null cuando se perdió la comunicación.
        // En ese caso ?: corta este método con un mensaje de error y no escribe un éxito en el historial.
        val error = if (physical) "ERROR:DRONE_COMMAND" else "ERROR:SIMULATOR_QUERY"
        val response = exchange(command) ?: return error
        if (response.isEmpty() || response.startsWith("error", ignoreCase = true)) return error
        if (order.needsAcknowledgement && response != "ok") return error
        if (command == "land") mayBeAirborne = false

        history.record(userId, command)
        return "RESULT:$response"
    }

    // El vigilante pide aterrizar aunque no haya piloto activo. Nunca reintenta un despegue.
    fun landIfNeeded() {
        if (!pendingLanding || landingAcknowledgedAt != null) return
        val now = nowNanos()
        // En modo físico dejamos al menos un segundo entre intentos de aterrizaje.
        if (physical && lastLandingAttempt?.let { now - it < 1_000_000_000L } == true) return
        lastLandingAttempt = now

        if (exchange("land") == "ok") {
            landingAcknowledgedAt = nowNanos()
            history.record("watchdog", "land")
            if (physical) {
                println("[WATCHDOG] Tello aceptó aterrizar. Esperando una lectura reciente a cero.")
            } else {
                // El simulador envía ok después de poner a cero la altura que guarda en memoria.
                clearLanding()
                println("[WATCHDOG] Aterrizaje simulado confirmado")
            }
        }
    }

    private fun clearLanding() {
        pendingLanding = false
        landingAcknowledgedAt = null
        mayBeAirborne = false
    }

    private fun exchange(command: String): String? = try {
        send(command)
    } catch (_: IOException) {
        null
    }
}
