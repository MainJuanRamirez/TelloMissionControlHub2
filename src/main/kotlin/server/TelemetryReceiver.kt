package server

import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.SocketTimeoutException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext

// Escucho la telemetría en el puerto UDP 8890 y paso las lecturas válidas al servidor.
class TelemetryReceiver(
    private val publisher: TelemetryPublisher,
    private val port: Int = 8890,
    private val senderHost: String = "127.0.0.1",
    private val listenHost: String = "127.0.0.1"
) {
    suspend fun listen() = withContext(Dispatchers.IO) {
        val sender = InetAddress.getByName(senderHost)
        DatagramSocket(port, InetAddress.getByName(listenHost)).use { socket ->
            socket.soTimeout = 500
            val buffer = ByteArray(1024)

            println("Telemetría UDP escuchando en $listenHost:$port, origen $senderHost")

            while (isActive) {
                val packet = DatagramPacket(buffer, buffer.size)

                try {
                    socket.receive(packet)
                } catch (_: SocketTimeoutException) {
                    continue
                }

                // Descarto mensajes de otras direcciones y me quedo con los del dispositivo elegido.
                if (packet.address != sender) continue

                val payload = String(
                    packet.data,
                    packet.offset,
                    packet.length,
                    Charsets.UTF_8
                )

                val sample = parseSample(payload) ?: continue
                publisher.publish(sample)
            }
        }
    }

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

        val battery = fields["bat"]?.toIntOrNull() ?: return null
        val height = fields["h"]?.toIntOrNull() ?: return null

        if (battery !in 0..100) return null

        // Dejo la temperatura y la velocidad vacías si faltan campos, como en el simulador.
        val low = fields["templ"]?.toIntOrNull()
        val high = fields["temph"]?.toIntOrNull()
        val temperature = if (low != null && high != null && low <= high) Temperature(low, high) else null
        // Paso la velocidad de centímetros por segundo a metros por segundo para la API.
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
