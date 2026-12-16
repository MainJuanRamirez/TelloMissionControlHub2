package drone

import java.io.IOException

// Para saber si hay un Tello, le envío command y espero su «ok». Si falla, puedo arrancar el simulador.
class DroneDetector {

    fun isRealDroneAvailable(): Boolean {

        return try {

            DroneConnection().use { drone ->

                val response = drone.sendCommand("command")

                response == "ok"
            }

        } catch (e: IOException) {

            false
        }
    }
}
