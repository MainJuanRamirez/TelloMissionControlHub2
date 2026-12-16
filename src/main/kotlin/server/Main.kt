package server

import drone.DroneDetector
import security.AccountStore
import security.TlsContexts
import simulator.ProcessManager

// En modo automático, busco el Tello antes de decidir si abro el simulador.
fun main(args: Array<String>) {
    println("Tello Mission Control Hub")
    println("Iniciando servidor...")
    val tls = TlsContexts.server()
    val accounts = AccountStore.fromEnvironment()

    if ("--simulated" !in args && DroneDetector().isRealDroneAvailable()) {
        println("Tello real detectado")
        println("Modo real")
        BrokerServer(tls = tls, accounts = accounts).start()
        return
    }

    println("Modo simulación")
    val processManager = ProcessManager()
    val simulator = processManager.startSimulator()
    val runtime = Runtime.getRuntime()
    // Registro el cierre del simulador para que también se pare cuando pulso Ctrl+C.
    val shutdownHook = Thread({
        println("Cerrando servidor...")
        processManager.stopSimulator(simulator)
    }, "cierre-simulador")
    runtime.addShutdownHook(shutdownHook)

    try {
        println("PID del simulador: ${simulator.pid()}")
        BrokerServer(simulated = true, tls = tls, accounts = accounts).start()
    } finally {
        processManager.stopSimulator(simulator)
        try {
            runtime.removeShutdownHook(shutdownHook)
        } catch (_: IllegalStateException) {
        }
    }
}
