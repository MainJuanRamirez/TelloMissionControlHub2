// Arranca el simulador como un programa aparte y lo detiene cuando termina el broker.
package simulator

import java.nio.file.Path
import kotlin.concurrent.thread
import java.util.concurrent.TimeUnit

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

        // Cada argumento va por separado. Así funcionan también las rutas con espacios.
        val processBuilder = ProcessBuilder(
            javaExecutable,
            "-cp",
            classpath,
            "simulator.TelloSimulatorKt"
        )

        // El simulador solo habla UDP. No necesita las contraseñas ni las rutas de TLS.
        processBuilder.environment().keys.removeIf { it.startsWith("TELLO_TLS_", ignoreCase = true) || it.equals("TELLO_ACCOUNTS_FILE", ignoreCase = true) }
        processBuilder.redirectErrorStream(true)

        val process = processBuilder.start()

        process.outputStream.close()

        // Vaciamos la salida del simulador para que sus mensajes no lo dejen bloqueado.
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

            process.destroy()

            if (!process.waitFor(2, TimeUnit.SECONDS)) {

                // Si no termina después del cierre normal, lo detenemos y comprobamos el resultado.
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
