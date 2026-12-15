// Arranca el simulador como un programa aparte y lo detiene cuando termina el broker.
package simulator

import java.nio.file.Path
import kotlin.concurrent.thread
import java.util.concurrent.TimeUnit

/**
 * Abre Java como otro programa y devuelve una referencia a ese proceso. El servidor
 * usa la referencia para leer su salida y luego confirmar que terminó al cerrar.
 * El simulador tiene su propia consola de mensajes aunque se muestre en la del servidor.
 */
class ProcessManager {

    fun startSimulator(): Process {

        // En Windows el ejecutable termina en .exe. En Linux se llama java.
        // Usamos el Java con el que ya se abrió el servidor para arrancar también el simulador.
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

        // El classpath le indica a Java dónde están las clases de este proyecto.
        // Se lo pasamos también al simulador, porque se inicia como otro programa.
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

        // start abre el programa, obtiene su identificador y devuelve el control al servidor.
        // A partir de aquí ambos programas siguen funcionando a la vez.
        val process = processBuilder.start()

        // El simulador no espera órdenes por el teclado. Cerramos esa entrada y dejamos
        // abierta su salida para poder mostrar los mensajes junto a los del servidor.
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

            // Primero pedimos un cierre normal. waitFor devuelve si terminó dentro del plazo.
            process.destroy()

            // El símbolo ! significa «no». Si el cierre normal no termina dentro del plazo,
            // pedimos un cierre forzado y volvemos a esperar para comprobarlo.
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
