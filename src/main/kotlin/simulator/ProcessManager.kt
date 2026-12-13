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

        val processBuilder = ProcessBuilder(
            javaExecutable,
            "-cp",
            classpath,
            "simulator.TelloSimulatorKt"
        )

        processBuilder.redirectErrorStream(true)

        val process = processBuilder.start()

        process.outputStream.close()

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