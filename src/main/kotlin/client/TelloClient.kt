// Lee comandos del teclado y muestra las respuestas y avisos que llegan del broker.
package client

import java.io.IOException
import java.net.InetSocketAddress
import java.net.Socket
import kotlin.concurrent.thread

fun main() {
    try {
        Socket().use { socket ->
            socket.connect(InetSocketAddress("127.0.0.1", 5000), 2_000)
            val console = System.`in`.bufferedReader()
            val writer = socket.getOutputStream().bufferedWriter(Charsets.UTF_8)

            println("Conectado al broker. Escribe PING, REQUEST_TURN, RELEASE_TURN o QUIT.")

            // La consola puede seguir esperando entrada tras un cierre del servidor.
            thread(isDaemon = true, name = "entrada-cliente") {
                try {
                    while (true) {
                        val command = console.readLine()?.trim() ?: "QUIT"
                        if (command.isEmpty()) continue

                        writer.write(command)
                        writer.newLine()
                        writer.flush()
                        if (command == "QUIT") break
                    }
                } catch (_: IOException) {
                    socket.close()
                }
            }

            // La red se lee continuamente, aunque nadie escriba en la consola.
            socket.getInputStream().bufferedReader(Charsets.UTF_8).useLines { messages ->
                messages.forEach(::println)
            }
        }
    } catch (e: IOException) {
        System.err.println("Conexión cerrada: ${e.message}")
    }
}
