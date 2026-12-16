// Es el punto de entrada: elige el modo, arranca el broker y se ocupa del cierre del simulador.
package server

import drone.DroneDetector
import security.AccountStore
import security.TlsContexts
import simulator.ProcessManager

// main es el primer trozo de código que ejecuta Java al abrir el servidor.
// args es la lista de opciones de arranque. La demo pasa --simulated por esa lista.
/**
 * La opción --simulated usa siempre el simulador. Sin esa opción, se prueba el Tello.
 * Si el Tello responde, se abre el servidor para él. Si no responde, se abre un
 * programa simulador separado y preparamos su cierre junto al del servidor.
 */
fun main(args: Array<String>) {
    println("Tello Mission Control Hub")
    println("Iniciando servidor...")
    // Comprobamos la configuración TLS antes de lanzar el simulador.
    // Comprobamos estas dos piezas antes de lanzar el simulador: la identidad del servidor
    // y el archivo con las cuentas permitidas. Si alguna falta, el programa falla antes de abrir el simulador.
    val tls = TlsContexts.server()
    val accounts = AccountStore.fromEnvironment()

    // El argumento de simulación evita intentar conectar con el dron físico.
    // El símbolo && significa que se deben cumplir las dos condiciones.
    // Si la demo pidió simulación, Kotlin no evalúa la segunda y no intenta contactar con el Tello.
    if ("--simulated" !in args && DroneDetector().isRealDroneAvailable()) {
        println("Tello real detectado")
        println("Modo real")
        BrokerServer(tls = tls, accounts = accounts).start()
        return
    }

    println("Modo simulación")
    val processManager = ProcessManager()
    // val crea un nombre para un valor que no se vuelve a asignar. Aquí guardamos
    // la referencia al programa del simulador para poder cerrarlo más adelante.
    val simulator = processManager.startSimulator()
    val runtime = Runtime.getRuntime()
    // Este bloque queda registrado para ejecutarse cuando se cierra Java,
    // incluso si la aplicación estaba todavía atendiendo clientes al pulsar Ctrl+C.
    val shutdownHook = Thread({
        println("Cerrando servidor...")
        processManager.stopSimulator(simulator)
    }, "cierre-simulador")
    // Java llama a este hilo durante un cierre normal, por ejemplo al pulsar Ctrl+C.
    runtime.addShutdownHook(shutdownHook)

    try {
        println("PID del simulador: ${simulator.pid()}")
        // Esta llamada queda en marcha mientras el servidor funciona. Al salir del bloque,
        // finally ejecuta la limpieza aunque el servidor haya fallado al abrirse.
        BrokerServer(simulated = true, tls = tls, accounts = accounts).start()
    } finally {
        processManager.stopSimulator(simulator)
        try {
            runtime.removeShutdownHook(shutdownHook)
        } catch (_: IllegalStateException) {
            // Si la JVM ya se está cerrando, el hook puede estar en ejecución.
        }
    }
}
