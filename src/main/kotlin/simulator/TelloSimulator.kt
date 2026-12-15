// Imita un Tello local: mantiene una altura simulada y la comunica cada segundo.
package simulator

import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.SocketTimeoutException
import java.util.concurrent.TimeUnit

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
    var heightCm = 0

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
                val telemetryBytes = "bat:100;h:$heightCm;".toByteArray(Charsets.UTF_8)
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

            // Despegar y aterrizar solo cambian la altura guardada en este programa.
            val response = when (command) {
                "command" -> "ok"
                "battery?" -> "100"
                "height?" -> "${heightCm}cm"
                "takeoff" -> {
                    heightCm = 50
                    "ok"
                }
                "land" -> {
                    // Es seguro repetir la orden aunque el simulador ya esté en el suelo.
                    heightCm = 0
                    "ok"
                }
                else -> "error"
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
