package drone

import java.io.IOException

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