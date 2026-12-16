// Lista de órdenes que el cliente, el servidor y el simulador entienden por igual.
package drone

/**
 * Convierte el texto de una orden en un nombre y, cuando hace falta, un número.
 * Los desplazamientos están en centímetros y los giros en grados.
 * Por ejemplo, forward 30 avanza 30 cm y cw 90 gira 90 grados a la derecha.
 */
class FlightOrder private constructor(val name: String, val amount: Int? = null) {
    val isMovement: Boolean
        get() = amount != null

    val needsAcknowledgement: Boolean
        get() = isMovement || name == "takeoff" || name == "land"

    fun wireText(): String = if (amount == null) name else "$name $amount"

    companion object {
        private val simple = setOf("battery?", "height?", "takeoff", "land")
        private val translations = setOf("forward", "back", "left", "right", "up", "down")
        private val rotations = setOf("cw", "ccw")
        private val withAmount = Regex("([a-z]+) ([0-9]{1,4})")

        fun parse(text: String): FlightOrder? {
            if (text in simple) return FlightOrder(text)
            val (name, value) = withAmount.matchEntire(text)?.destructured ?: return null
            val amount = value.toInt()
            // Los límites del SDK evitan enviar valores que el Tello no entiende.
            return when {
                name in translations && amount in 20..500 -> FlightOrder(name, amount)
                name in rotations && amount in 1..3600 -> FlightOrder(name, amount)
                else -> null
            }
        }
    }
}
