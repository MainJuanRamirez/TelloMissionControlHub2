// Envía una consulta por UDP y espera la respuesta en el mismo extremo de red.
package drone

import java.net.DatagramSocket
import java.net.DatagramPacket
import java.net.InetAddress
import java.net.SocketTimeoutException
import java.io.Closeable

class DroneConnection(
    private val host: String = "192.168.10.1",
    private val port: Int = 8889,
    responseTimeoutMillis: Int = 2_000
) : Closeable {

    private val address = InetAddress.getByName(host)
    private val socket = DatagramSocket()

    init {
        // UDP no promete respuesta. Esta espera limita cuánto nos quedamos escuchando.
        socket.soTimeout = responseTimeoutMillis
        socket.connect(address, port)
    }

    // Solo puede haber una consulta pendiente en este socket para no mezclar respuestas.
    @Synchronized
    fun sendCommand(command: String): String {

        val data = command.toByteArray(Charsets.UTF_8)

        val packet = DatagramPacket(
            data,
            data.size,
            address,
            port
        )

        socket.send(packet)

        val buffer = ByteArray(1024)

        val responsePacket = DatagramPacket(
            buffer,
            buffer.size
        )

        try {
            socket.receive(responsePacket)
        } catch (e: SocketTimeoutException) {
            throw SocketTimeoutException(
                "El dron no ha respondido al comando: $command"
            )
        }

        return String(
            responsePacket.data,
            responsePacket.offset,
            responsePacket.length,
            Charsets.UTF_8
        ).trim()
    }

    override fun close() {
        socket.close()
    }
}
