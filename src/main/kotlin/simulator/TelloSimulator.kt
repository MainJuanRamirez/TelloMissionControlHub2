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

// Imito al Tello en el mismo ordenador. Escucho órdenes en el 8889 y envío datos al 8890.
fun main() {
    val address = InetAddress.getByName("127.0.0.1")
    val telemetryInterval = TimeUnit.SECONDS.toNanos(1)
    val flight = SimulatedPosition()

    DatagramSocket(8889, address).use { socket ->
        // Uso una espera corta para que el simulador pueda publicar datos aunque no lleguen órdenes.
        socket.soTimeout = 200

        println("Simulador Tello iniciado")
        println("Consultas UDP en 127.0.0.1:8889")
        println("Enviando telemetría a 127.0.0.1:8890 cada segundo")

        val buffer = ByteArray(1024)
        var lastTelemetryAt = System.nanoTime() - telemetryInterval

        while (true) {
            val now = System.nanoTime()

            if (now - lastTelemetryAt >= telemetryInterval) {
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

// Para la demo, pongo la altura a 50 cm al despegar y a cero al aterrizar.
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

    // Calculo los desplazamientos según hacia dónde mira el dron.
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
