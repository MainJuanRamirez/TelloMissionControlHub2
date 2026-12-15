// Escucha mensajes UDP con datos del dron y los convierte en valores que entiende Kotlin.
package server

import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.SocketTimeoutException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext

/**
 * Recibe un mensaje UDP de la dirección esperada. Un texto como bat:100;h:0;
 * se convierte en dos números. Los campos opcionales, como la temperatura, se
 * publican cuando vienen completos. El resultado pasa a TelemetryPublisher.
 */
class TelemetryReceiver(
    private val publisher: TelemetryPublisher,
    private val port: Int = 8890,
    private val senderHost: String = "127.0.0.1",
    private val listenHost: String = "127.0.0.1"
) {
    // Este método espera mensajes de un puerto local. suspend indica que forma parte
    // de una tarea que se puede coordinar con las demás sin bloquear el resto del servidor.
    suspend fun listen() = withContext(Dispatchers.IO) {
        val sender = InetAddress.getByName(senderHost)
        // En modo físico escuchamos en las interfaces del equipo, pero solo leemos mensajes del Tello.
        DatagramSocket(port, InetAddress.getByName(listenHost)).use { socket ->
            socket.soTimeout = 500
            val buffer = ByteArray(1024)

            println("Telemetría UDP escuchando en $listenHost:$port, origen $senderHost")


            while (isActive) {
                val packet = DatagramPacket(buffer, buffer.size)

                try {
                    // Al vencer la espera revisamos si el broker se está cerrando.
                    socket.receive(packet)
                } catch (_: SocketTimeoutException) {
                    continue
                }

                if (packet.address != sender) continue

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
    internal fun parseSample(payload: String): TelemetrySample? {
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

        // Los campos adicionales pueden faltar en el simulador, que solo publica batería y altura.
        val low = fields["templ"]?.toIntOrNull()
        val high = fields["temph"]?.toIntOrNull()
        val temperature = if (low != null && high != null && low <= high) Temperature(low, high) else null
        // El Tello proporciona la velocidad por eje en cm/s y la consulta HTTP la muestra en m/s.
        val vx = fields["vgx"]?.toIntOrNull()
        val vy = fields["vgy"]?.toIntOrNull()
        val vz = fields["vgz"]?.toIntOrNull()
        val velocity = if (vx != null && vy != null && vz != null) {
            Velocity(vx / 100.0, vy / 100.0, vz / 100.0)
        } else {
            null
        }
        return TelemetrySample(battery, height, temperature, velocity)
    }
}
