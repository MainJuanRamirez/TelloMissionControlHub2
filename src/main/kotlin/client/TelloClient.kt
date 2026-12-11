package client

import java.net.Socket
import java.net.InetSocketAddress
import java.io.IOException

class TelloClient(
    private val host: String = "127.0.0.1",
    private val port: Int = 5000
) {

    fun connect() {

        Socket().use { socket ->

            socket.connect(
                InetSocketAddress(host, port),
                2000
            )

            socket.soTimeout = 3000

            println("Conectado al broker")

            val reader = socket
                .getInputStream()
                .bufferedReader(Charsets.UTF_8)

            val writer = socket
                .getOutputStream()
                .bufferedWriter(Charsets.UTF_8)

            val welcome = reader.readLine()

            println("Servidor: $welcome")

            val messages = listOf(
                "PING",
                "UNKNOWN",
                "QUIT"
            )

            for (message in messages) {

                println("Enviando: $message")

                writer.write("$message\n")
                writer.flush()

                val response = reader.readLine()
                    ?: break

                println("Servidor: $response")
            }
        }
    }
}

fun main() {

    try {

        TelloClient().connect()

    } catch (e: IOException) {

        println("Error de conexión: ${e.message}")
    }
}