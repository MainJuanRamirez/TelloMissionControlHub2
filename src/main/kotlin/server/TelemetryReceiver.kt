// Escucha mensajes UDP con datos del dron y los convierte en valores que entiende Kotlin.
package server

import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.SocketTimeoutException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.collect

class TelemetryReceiver(
    private val publisher: TelemetryPublisher,
    private val port: Int = 8890
) {
    // Este método espera mensajes de un puerto local. suspend indica que forma parte
    // de una tarea que se puede coordinar con las demás sin bloquear el resto del servidor.
    suspend fun listen() = withContext(Dispatchers.IO) {
        val loopback = InetAddress.getByName("127.0.0.1")

        // loopback significa «este mismo ordenador». Al escuchar solo en esa dirección,
        // la demo recoge los mensajes que manda su simulador local.
        DatagramSocket(port, loopback).use { socket ->
            socket.soTimeout = 500
            val buffer = ByteArray(1024)

            println("Telemetría UDP escuchando en 127.0.0.1:$port")


            while (isActive) {
                val packet = DatagramPacket(buffer, buffer.size)

                try {
                    // Al vencer la espera revisamos si el broker se está cerrando.
                    socket.receive(packet)
                } catch (_: SocketTimeoutException) {
                    continue
                }

                val payload = String(
                    packet.data,
                    packet.offset,
                    packet.length,
                    Charsets.UTF_8
                )

                // Si el mensaje está incompleto o los números no son válidos, continue pasa al siguiente.
                // Un mensaje mal formado no se convierte en una lectura del dron.
                val sample = parseSample(payload) ?: continue
                publisher.publish(sample)
            }
        }
    }

    // El simulador envía algo como bat:100;h:0;. Primero separamos por punto y coma,
    // y después partimos cada campo alrededor de los dos puntos.
    private fun parseSample(payload: String): TelemetrySample? {
        val fields = payload.split(';')
            .mapNotNull { field ->
                val parts = field.split(':', limit = 2)
                if (parts.size == 2) {
                    parts[0].trim() to parts[1].trim()
                } else {
                    null
                }
            }
            .toMap()

        // Solo publicamos muestras con batería y altura legibles.
        val battery = fields["bat"]?.toIntOrNull() ?: return null
        val height = fields["h"]?.toIntOrNull() ?: return null

        // 0..100 incluye el cero y el cien. Un porcentaje fuera de ese tramo se considera inválido.
        if (battery !in 0..100) return null

        return TelemetrySample(batteryPercent = battery, heightCm = height)
    }
}
