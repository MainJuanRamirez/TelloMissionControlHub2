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
    suspend fun listen() = withContext(Dispatchers.IO) {
        val loopback = InetAddress.getByName("127.0.0.1")

        DatagramSocket(port, loopback).use { socket ->
            socket.soTimeout = 500
            val buffer = ByteArray(1024)

            println("Telemetría UDP escuchando en 127.0.0.1:$port")


            while (isActive) {
                val packet = DatagramPacket(buffer, buffer.size)

                try {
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

                val sample = parseSample(payload) ?: continue
                publisher.publish(sample)
            }
        }
    }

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

        val battery = fields["bat"]?.toIntOrNull() ?: return null
        val height = fields["h"]?.toIntOrNull() ?: return null

        if (battery !in 0..100) return null

        return TelemetrySample(batteryPercent = battery, heightCm = height)
    }
}