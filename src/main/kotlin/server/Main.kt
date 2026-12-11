package server

import drone.DroneDetector
import simulator.ProcessManager
import java.util.concurrent.TimeUnit

fun main() {

    println("Tello Mission Control Hub")
    println("Iniciando servidor...")

    val detector = DroneDetector()
    val processManager = ProcessManager()

    if (detector.isRealDroneAvailable()) {

        println("Tello real detectado")
        println("Modo real")

    } else {

        println("Tello real no disponible")
        println("Modo simulación")

        val simulator = processManager.startSimulator()

        println("PID del simulador: ${simulator.pid()}")

        Runtime.getRuntime().addShutdownHook(

            Thread {

                println("Cerrando servidor...")

                processManager.stopSimulator(simulator)

            }
        )

        // Prueba temporal de 5 segundos
        if (simulator.waitFor(5, TimeUnit.SECONDS)) {

            println("El simulador ha finalizado con código: ${simulator.exitValue()}")

        } else {

            println("Finalizando prueba del servidor...")

        }
    }
}