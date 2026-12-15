// Permite probar desde la consola una consulta de batería, sin arrancar el broker.
package drone

import java.io.IOException
import java.net.SocketTimeoutException

// args contiene las palabras que se escriben después del nombre del programa.
// Esta prueba solo hace dos consultas y luego termina. Es útil para comprobar UDP por separado.
/**
 * Prueba de diagnóstico independiente de la demo. Pide permiso para usar el protocolo
 * del dron y consulta la batería. Termina después de mostrar la respuesta o el error.
 */
fun main(args: Array<String>) {

    // El destino es el simulador local salvo que se elija explícitamente el dispositivo.
    val host = if ("--real" in args) {
        "192.168.10.1"
    } else {
        "127.0.0.1"
    }

    println("Conectando con: $host")

    try {
        // El programa usa la dirección que acaba de elegir y abre una sola conversación. use asegura que
        // el extremo de red se cierre aunque haya un return antes de llegar al final.
        DroneConnection(host).use { drone ->

            val response = drone.sendCommand("command")

            println("Respuesta: $response")

            if (response != "ok") {
                println("No se pudo activar el modo SDK")
                return
            }

            // Primero comprobamos que el dispositivo responde. Solo entonces pedimos la batería.
            val battery = drone.sendCommand("battery?")

            println("Batería: $battery %")
        }

    } catch (e: SocketTimeoutException) {
        println("Tiempo de espera agotado: ${e.message}")

    } catch (e: IOException) {
        println("Error de comunicación: ${e.message}")
    }
}
