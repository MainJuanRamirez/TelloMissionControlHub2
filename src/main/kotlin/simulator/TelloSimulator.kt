// Imita un Tello local: guarda una posición simulada y comunica su altura cada segundo.
package simulator

import drone.FlightOrder
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.SocketTimeoutException
import java.util.concurrent.TimeUnit
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * El estado de vuelo se representa con una altura. takeoff la pone a 50 cm y land a cero.
 * Por una parte escucha peticiones. Por otra, envía batería y altura periódicamente
 * sin esperar a que un cliente solicite esos datos.
 */
fun main() {
    // El simulador vive en este mismo ordenador, por eso escucha en 127.0.0.1.
    // Usa el puerto 8889 para oír peticiones y envía batería y altura al puerto 8890.
    val address = InetAddress.getByName("127.0.0.1")
    val telemetryInterval = TimeUnit.SECONDS.toNanos(1)
    // El vuelo de la demo se representa con este número. Empieza en el suelo.
    // La orden de despegue pone 50, la de aterrizaje vuelve a poner cero.
    val flight = SimulatedPosition()

    DatagramSocket(8889, address).use { socket ->
        // Si no llegan consultas, volvemos pronto al bucle para enviar la siguiente muestra.
        socket.soTimeout = 200

        println("Simulador Tello iniciado")
        println("Consultas UDP en 127.0.0.1:8889")
        println("Enviando telemetría a 127.0.0.1:8890 cada segundo")

        val buffer = ByteArray(1024)
        var lastTelemetryAt = System.nanoTime() - telemetryInterval

        // En cada vuelta miramos si ya toca anunciar una muestra y luego esperamos una orden.
        // La espera breve permite hacer las dos cosas con el mismo bucle.
        while (true) {
            val now = System.nanoTime()

            if (now - lastTelemetryAt >= telemetryInterval) {
                // Convertimos la lectura actual en un texto como bat:100;h:50;.
                // Luego lo enviamos al servidor aunque ningún cliente haya pedido medir la altura.
                val telemetryBytes = "bat:100;h:${flight.heightCm};".toByteArray(Charsets.UTF_8)
                val telemetryPacket = DatagramPacket(
                    telemetryBytes,
                    telemetryBytes.size,
                    address,
                    8890
                )
                socket.send(telemetryPacket)
                lastTelemetryAt = now
            }

            val request = DatagramPacket(buffer, buffer.size)

            try {
                socket.receive(request)
            } catch (_: SocketTimeoutException) {
                continue
            }

            // Leemos solo los bytes de la orden recibida. trim quita espacios sobrantes al principio
            // y al final, antes de comparar el texto con las órdenes que entiende el simulador.
            val command = String(
                request.data,
                request.offset,
                request.length,
                Charsets.UTF_8
            ).trim()

            println("Comando recibido: $command")

            val response = if (command == "command") {
                "ok"
            } else {
                val order = FlightOrder.parse(command)
                if (order == null) "error" else flight.execute(order)
            }

            val responseBytes = response.toByteArray(Charsets.UTF_8)
            // Enviamos la respuesta a la dirección y al puerto del programa que hizo la pregunta.
            val responsePacket = DatagramPacket(
                responseBytes,
                responseBytes.size,
                request.address,
                request.port
            )

            socket.send(responsePacket)
        }
    }
}

/**
 * Guarda el vuelo de la demo. La posición empieza en el suelo y el rumbo inicial es cero.
 * El registro muestra la posición tras cada movimiento, aunque la telemetría básica solo
 * envía batería y altura a los clientes.
 */
private class SimulatedPosition {
    var heightCm = 0
        private set
    private var xCm = 0.0
    private var yCm = 0.0
    private var heading = 0

    fun execute(order: FlightOrder): String {
        when (order.name) {
            "battery?" -> return "100"
            "height?" -> return "${heightCm}cm"
            "takeoff" -> heightCm = 50
            "land" -> heightCm = 0
            else -> if (heightCm == 0 || !move(order)) return "error"
        }
        println("Posición simulada: x=${xCm.roundToInt()} cm, y=${yCm.roundToInt()} cm, altura=$heightCm cm, rumbo=$heading°")
        return "ok"
    }

    private fun move(order: FlightOrder): Boolean {
        val amount = checkNotNull(order.amount)
        when (order.name) {
            "cw" -> heading = (heading + amount).mod(360)
            "ccw" -> heading = (heading - amount).mod(360)
            "up" -> heightCm += amount
            "down" -> {
                if (amount >= heightCm) return false
                heightCm -= amount
            }
            else -> {
                // Avanzar toma como referencia hacia dónde mira el dron, no la pantalla.
                val angle = when (order.name) {
                    "forward" -> heading
                    "back" -> heading + 180
                    "left" -> heading - 90
                    "right" -> heading + 90
                    else -> return false
                }
                val radians = Math.toRadians(angle.toDouble())
                xCm += cos(radians) * amount
                yCm += sin(radians) * amount
            }
        }
        return true
    }
}
