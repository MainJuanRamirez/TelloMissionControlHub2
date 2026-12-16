package drone

import java.io.IOException
import java.net.SocketTimeoutException

// Uso esta prueba para consultar la batería directamente por UDP, sin abrir el servidor.
fun main(args: Array<String>) {

    val host = if ("--real" in args) {
        "192.168.10.1"
    } else {
        "127.0.0.1"
    }

    println("Conectando con: $host")

    try {
        DroneConnection(host).use { drone ->

            val response = drone.sendCommand("command")

            println("Respuesta: $response")

            if (response != "ok") {
                println("No se pudo activar el modo SDK")
                return
            }

            val battery = drone.sendCommand("battery?")

            println("Batería: $battery %")
        }

    } catch (e: SocketTimeoutException) {
        println("Tiempo de espera agotado: ${e.message}")

    } catch (e: IOException) {
        println("Error de comunicación: ${e.message}")
    }
}
