package simulator

import java.net.DatagramSocket
import java.net.DatagramPacket
import java.net.InetAddress

fun main() {

    val address = InetAddress.getByName("127.0.0.1")

    DatagramSocket(8889, address).use { socket ->

        println("Simulador Tello iniciado")
        println("Escuchando en el puerto 8889")

        while (true) {

            val buffer = ByteArray(1024)

            val packet = DatagramPacket(
                buffer,
                buffer.size
            )

            socket.receive(packet)

            val command = String(
                packet.data,
                packet.offset,
                packet.length,
                Charsets.UTF_8
            ).trim()

            println("Comando recibido: $command")

            val response = when (command) {
                "command" -> "ok"
                "battery?" -> "100"
                "height?" -> "0cm"
                else -> "error"
            }

            val data = response.toByteArray(Charsets.UTF_8)

            val responsePacket = DatagramPacket(
                data,
                data.size,
                packet.address,
                packet.port
            )

            socket.send(responsePacket)
        }
    }
}