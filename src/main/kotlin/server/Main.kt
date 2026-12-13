// Es el punto de entrada: elige el modo, arranca el broker y se ocupa del cierre del simulador.
package server

import drone.DroneDetector
import simulator.ProcessManager

fun main(args: Array<String>) {
    println("Tello Mission Control Hub")
    println("Iniciando servidor...")

    // El argumento de simulación evita intentar conectar con el dron físico.
    if ("--simulated" !in args && DroneDetector().isRealDroneAvailable()) {
        println("Tello real detectado")
        println("Modo real")
        BrokerServer().start()
        return
    }

    println("Modo simulación")
    val processManager = ProcessManager()
    val simulator = processManager.startSimulator()
    val runtime = Runtime.getRuntime()
    val shutdownHook = Thread({
        println("Cerrando servidor...")
        processManager.stopSimulator(simulator)
    }, "cierre-simulador")
    // Java llama a este hilo durante un cierre normal, por ejemplo al pulsar Ctrl+C.
    runtime.addShutdownHook(shutdownHook)

    try {
        println("PID del simulador: ${simulator.pid()}")
        BrokerServer(simulated = true).start()
    } finally {
        processManager.stopSimulator(simulator)
        try {
            runtime.removeShutdownHook(shutdownHook)
        } catch (_: IllegalStateException) {
            // Si la JVM ya se está cerrando, el hook puede estar en ejecución.
        }
    }
}
