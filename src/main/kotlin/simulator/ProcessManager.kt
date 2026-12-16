package simulator

import java.nio.file.Path
import kotlin.concurrent.thread
import java.util.concurrent.TimeUnit

// Abro el simulador como un programa aparte y guardo su referencia para poder cerrarlo.
class ProcessManager {

    fun startSimulator(): Process {

        val executableName = if (System.getProperty("os.name").startsWith("Windows", ignoreCase = true)) {
            "java.exe"
        } else {
            "java"
        }
        val javaExecutable = Path.of(
            System.getProperty("java.home"),
            "bin",
            executableName
        ).toString()

        val classpath = System.getProperty("java.class.path")

        val processBuilder = ProcessBuilder(
            javaExecutable,
            "-cp",
            classpath,
            "simulator.TelloSimulatorKt"
        )

        processBuilder.environment().keys.removeIf { it.startsWith("TELLO_TLS_", ignoreCase = true) || it.equals("TELLO_ACCOUNTS_FILE", ignoreCase = true) }
        processBuilder.redirectErrorStream(true)

        val process = processBuilder.start()

        // Cierro su entrada porque el simulador recibe órdenes por UDP, no por teclado.
        process.outputStream.close()

        // Leo su salida en paralelo para que escribir mensajes no deje bloqueado al simulador.
        thread(isDaemon = true) {

            process.inputStream.bufferedReader().useLines { lines ->

                lines.forEach { line ->

                    println("[SIMULADOR] $line")

                }
            }
        }

        return process
    }
    @Synchronized
    fun stopSimulator(process: Process) {

        if (!process.isAlive) {
            return
        }

        println("Deteniendo simulador...")

        try {

            // Primero pido que se cierre. Si no acaba a tiempo, fuerzo el cierre y vuelvo a comprobarlo.
            process.destroy()

            if (!process.waitFor(2, TimeUnit.SECONDS)) {

                process.destroyForcibly()

                if (!process.waitFor(2, TimeUnit.SECONDS)) {
                    println("No se pudo confirmar el cierre")
                    return
                }
            }

            println("Simulador detenido correctamente")

        } catch (e: InterruptedException) {

            process.destroyForcibly()
            Thread.currentThread().interrupt()
        }
    }
}
