// Comprueba si el Tello responde antes de elegir entre el dispositivo y el simulador.
package drone

import java.io.IOException

/**
 * Sirve para elegir el modo al arrancar. Envía command a la dirección fija del Tello.
 * Una respuesta ok confirma que hay un destino que acepta órdenes. Un error de red
 * devuelve false y el programa principal puede abrir el simulador.
 */
class DroneDetector {

    // Boolean es el tipo de una respuesta de sí o no: true significa que respondió
    // el Tello. use cierra la conexión tanto si llega una respuesta como si hay un error.
    fun isRealDroneAvailable(): Boolean {

        return try {

            // La detección no depende de la batería o de la altura; basta con una respuesta válida al saludo.
            DroneConnection().use { drone ->

                // Que exista un socket no demuestra que haya un dron. Esperamos su «ok».
                val response = drone.sendCommand("command")

                response == "ok"
            }

        // Si el intento falla por la red, el programa principal puede seguir con el simulador.
        } catch (e: IOException) {

            false
        }
    }
}
