package drone

import java.io.IOException
import java.net.SocketTimeoutException

fun main() {

    println("Conectando con el Tello...")

    try {
        DroneConnection().use { drone ->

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