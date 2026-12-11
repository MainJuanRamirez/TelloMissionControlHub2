package server

import java.net.Socket
import java.io.IOException

class ClientHandler(
    private val socket: Socket
) {

    fun handle() {

        try {

            socket.use { clientSocket ->

                println("Atendiendo cliente")

                val writer = clientSocket
                    .getOutputStream()
                    .bufferedWriter(Charsets.UTF_8)

                writer.write("Bienvenido a Tello Mission Control Hub")
                writer.newLine()
                writer.flush()
            }

        } catch (e: IOException) {

            println("Error del cliente: ${e.message}")

        } finally {

            println("Conexión del cliente finalizada")
        }
    }
}