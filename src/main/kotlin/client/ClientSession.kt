package client

import drone.FlightOrder

// Coordino lo que escribo y las respuestas del servidor. Con @Synchronized evito que
// una orden manual y el siguiente paso del baile se mezclen al salir por la misma conexión.
internal class ClientSession(
    private val sendLine: (String) -> Unit,
    private val show: (String) -> Unit = ::println
) {
    private var token: String? = null
    private var telemetry: String? = null
    private val height get() = telemetry?.substringAfter(";h=")?.toIntOrNull()
    private var pendingReplies = 0
    private var dance: Iterator<String>? = null

    @Synchronized
    fun onInput(command: String) {
        when {
            command == "TELEMETRIA" -> show(telemetry ?: "Esperando la primera lectura.")
            command.equals("FIESTA", ignoreCase = true) -> {
                if (height == 0) Fiesta.mostrar()
                else show("Espera a ver h=0 después de aterrizar y escribe FIESTA otra vez.")
            }
            command == "COMMAND:baile" -> when {
                token == null -> show("ERROR:NOT_ACTIVE")
                pendingReplies > 0 -> show("Espera la respuesta de la orden anterior.")
                (height ?: 0) <= 0 -> show("El baile necesita el dron en vuelo y una lectura de altura positiva.")
                else -> {
                    // Derecha, izquierda y vuelta al rumbo inicial. El dron recibe giros normales.
                    dance = listOf("cw 45", "ccw 90", "cw 45").iterator()
                    nextStep()
                }
            }
            else -> {
                // Si escribo por ejemplo COMMAND:land, descarto los giros que queden.
                stopDance()
                if (command == "RELEASE_TURN") token = null
                send(command)
            }
        }
    }

    private fun send(command: String) {
        val grant = token
        val order = command.startsWith("COMMAND:") && FlightOrder.parse(command.removePrefix("COMMAND:")) != null
        sendLine(if (order && grant != null) "$command;TOKEN:$grant" else command)
        pendingReplies++
    }

    @Synchronized
    fun onMessage(message: String) {
        when {
            message.startsWith("EVENT:TURN_ACTIVE;TOKEN:") -> {
                stopDance()
                token = message.substringAfter(";TOKEN:")
                show("EVENT:TURN_ACTIVE")
            }
            message == "EVENT:TURN_REVOKED" -> {
                token = null
                stopDance()
                show(message)
            }
            message.startsWith("EVENT:TELEMETRY;") -> {
                if (telemetry != message) show(message)
                telemetry = message
                if ((height ?: 0) <= 0) stopDance()
            }
            else -> {
                show(message)
                // Los avisos de la cola y la bienvenida no responden a órdenes del teclado.
                if (message.startsWith("EVENT:") || message == "WELCOME") return
                if (pendingReplies > 0) pendingReplies--
                if (message == "RESULT:ok") nextStep() else stopDance()
            }
        }
    }

    private fun nextStep() {
        val steps = dance ?: return
        if (steps.hasNext()) {
            send("COMMAND:${steps.next()}")
        } else {
            dance = null
            show("BAILE_COMPLETADO")
        }
    }

    private fun stopDance() {
        if (dance == null) return
        dance = null
        show("Baile interrumpido. Se han cancelado los giros pendientes.")
    }
}
