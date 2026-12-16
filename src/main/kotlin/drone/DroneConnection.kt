// Envía una consulta por UDP y espera la respuesta en el mismo extremo de red.
package drone

import java.net.DatagramSocket
import java.net.DatagramPacket
import java.net.InetAddress
import java.net.SocketTimeoutException
import java.io.Closeable

// Un socket es el extremo de la comunicación que abrimos para enviar mensajes.
// UDP los envía uno a uno. Aquí enviamos la consulta y esperamos otro mensaje de vuelta.
// El destino usa la dirección del Tello por defecto. El simulador pasa otra dirección.
/**
 * Una instancia envía mensajes a una dirección y puerto concretos.
 * Por ejemplo, battery? sale como texto y la respuesta puede ser 100.
 * Si no llega respuesta se produce un error de espera. Eso deja el resultado incierto.
 */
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
        // En UDP, connect fija el destino de este socket y descarta respuestas de otros extremos.
        // No hay un saludo previo como en TLS: el primer dato que demuestra que el destino responde es el mensaje de vuelta.
        socket.connect(address, port)
    }

    // Solo puede haber una consulta pendiente en este socket para no mezclar respuestas.
    @Synchronized
    fun sendCommand(command: String): String {

        // La red lleva bytes, no objetos de Kotlin. UTF-8 permite convertir texto en bytes
        // y recuperar el texto al recibir la respuesta.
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
            // Esta línea espera hasta que llegue algo o venza el plazo configurado.
            // Si vence, el bloque catch añade qué consulta estaba esperando para que se pueda entender el error.
            socket.receive(responsePacket)
        } catch (e: SocketTimeoutException) {
            throw SocketTimeoutException(
                "El dron no ha respondido al comando: $command"
            )
        }

        // El búfer puede ser mayor que la respuesta. Usamos solo los bytes que llegaron,
        // indicados por el tamaño del mensaje, para no leer el espacio que sobra.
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
