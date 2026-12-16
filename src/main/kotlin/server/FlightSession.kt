package server

import drone.FlightOrder
import java.io.IOException

// Recuerdo si el dron puede estar en el aire y si queda un aterrizaje por confirmar.
class FlightSession(
    private val history: CommandHistory,
    private val physical: Boolean = false,
    private val nowNanos: () -> Long = System::nanoTime,
    private val send: (String) -> String
) {
    private var mayBeAirborne = false
    private var pendingLanding = false
    private var landingAcknowledgedAt: Long? = null
    private var lastLandingAttempt: Long? = null

    // Consulto este estado desde el gestor de turnos, con el mismo bloqueo que protege la cola.
    fun isAvailable(state: TelemetrySnapshot): Boolean {
        val hasSignal = state.status == TelemetryStatus.ACTIVE
        if (!hasSignal) requireLandingIfAirborne(state)

        // Con el Tello espero un «ok» y una lectura posterior a cero antes de abrir la cola.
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

    fun requireLandingIfAirborne(state: TelemetrySnapshot) {
        val reportedAirborne = physical && (state.sample?.heightCm ?: 0) > 0
        if (!pendingLanding && (mayBeAirborne || reportedAirborne)) {
            pendingLanding = true
            landingAcknowledgedAt = null
            lastLandingAttempt = null
        }
    }

    fun execute(userId: String, command: String): String {
        val order = checkNotNull(FlightOrder.parse(command))
        // Marco el posible vuelo antes de enviar la orden porque su respuesta se puede perder.
        if (command == "takeoff" || order.isMovement) mayBeAirborne = true
        val error = if (physical) "ERROR:DRONE_COMMAND" else "ERROR:SIMULATOR_QUERY"
        val response = exchange(command) ?: return error
        if (response.isEmpty() || response.startsWith("error", ignoreCase = true)) return error
        if (order.needsAcknowledgement && response != "ok") return error
        if (command == "land") mayBeAirborne = false

        history.record(userId, command)
        return "RESULT:$response"
    }

    // Pido el aterrizaje pendiente aunque ya no haya un piloto conectado.
    fun landIfNeeded() {
        if (!pendingLanding || landingAcknowledgedAt != null) return
        val now = nowNanos()
        if (physical && lastLandingAttempt?.let { now - it < 1_000_000_000L } == true) return
        lastLandingAttempt = now

        if (exchange("land") == "ok") {
            landingAcknowledgedAt = nowNanos()
            history.record("watchdog", "land")
            if (physical) {
                println("[WATCHDOG] Tello aceptó aterrizar. Esperando una lectura reciente a cero.")
            } else {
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
