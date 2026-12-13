// Comprueba si el Tello responde antes de elegir entre el dispositivo y el simulador.
package drone

import java.io.IOException

class DroneDetector {

    fun isRealDroneAvailable(): Boolean {

        return try {

            DroneConnection().use { drone ->

                // Que exista un socket no demuestra que haya un dron. Esperamos su «ok».
                val response = drone.sendCommand("command")

                response == "ok"
            }

        } catch (e: IOException) {

            false
        }
    }
}
