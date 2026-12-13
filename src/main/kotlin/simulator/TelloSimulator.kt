// Imita un Tello local: responde a consultas sencillas y envía muestras periódicas.
package simulator

import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.SocketTimeoutException
import java.util.concurrent.TimeUnit

fun main() {
    val address = InetAddress.getByName("127.0.0.1")
    val telemetryInterval = TimeUnit.SECONDS.toNanos(1)
    val telemetryBytes = "bat:100;h:0;".toByteArray(Charsets.UTF_8)

    DatagramSocket(8889, address).use { socket ->
        // Si no llegan consultas, volvemos pronto al bucle para enviar la siguiente muestra.
        socket.soTimeout = 200

        println("Simulador Tello iniciado")
        println("Consultas UDP en 127.0.0.1:8889")
        println("Enviando telemetría a 127.0.0.1:8890 cada segundo")

        val buffer = ByteArray(1024)
        var lastTelemetryAt = System.nanoTime() - telemetryInterval

        while (true) {
            val now = System.nanoTime()

            if (now - lastTelemetryAt >= telemetryInterval) {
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

            // Las respuestas inventadas permiten ensayar consultas sin el aparato físico.
            val response = when (command) {
                "command" -> "ok"
                "battery?" -> "100"
                "height?" -> "0cm"
                else -> "error"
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
