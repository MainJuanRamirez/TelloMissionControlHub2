package server

import java.net.ServerSocket
import java.net.InetSocketAddress
import java.net.SocketTimeoutException
import kotlinx.coroutines.*

class BrokerServer(
    private val port: Int = 5000
) {

    fun start() = runBlocking(Dispatchers.IO) {

        ServerSocket().use { serverSocket ->

            serverSocket.bind(
                InetSocketAddress("127.0.0.1", port)
            )

            serverSocket.soTimeout = 1000

            println("Broker iniciado en el puerto $port")
            println("Esperando conexiones...")

            while (isActive) {

                try {

                    val clientSocket = serverSocket.accept()

                    println("Nuevo cliente conectado")

                    launch(Dispatchers.IO) {

                        val handler = ClientHandler(clientSocket)

                        handler.handle()
                    }

                } catch (e: SocketTimeoutException) {
                    // Volvemos a comprobar si el servidor sigue activo
                }
            }
        }
    }
}

fun main(args: Array<String>) {
    BrokerServer().start()
}