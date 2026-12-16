// Prepara una vez la demostración local y permite abrir el servidor o un cliente desde el mismo menú.
package tools

import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.exists
import kotlin.system.exitProcess
import security.main as createAccounts

private val windows = System.getProperty("os.name").startsWith("Windows", ignoreCase = true)
private val demoFolder = Path.of(System.getProperty("user.home"), ".tello-mission-control")

/**
 * preparar crea las cuentas y los certificados. servidor usa siempre el simulador.
 * servidor-auto busca un Tello antes de decidir el modo. cliente abre el programa
 * que pide las credenciales. Los archivos de la demo quedan fuera del repositorio.
 */
fun main(args: Array<String>) {
    try {
        // Tello.cmd pasa una sola palabra. when elige aquí qué tarea tiene que empezar.
        when (args.singleOrNull()) {
            "preparar" -> prepare()
            "servidor" -> start("server.MainKt", "--simulated")
            "servidor-auto" -> start("server.MainKt")
            "cliente" -> start("client.TelloClientKt")
            else -> System.err.println("Elige preparar, servidor, servidor-auto o cliente.")
        }
    } catch (error: Exception) {
        System.err.println("No se pudo completar el paso: ${error.message}")
        exitProcess(1)
    }
}

private fun prepare() {
    // Volver a preparar desde el lanzador recompila el programa, pero no cambia las cuentas existentes.
    // Aquí comprobamos que los archivos que dejó la preparación anterior sigan presentes.
    if (demoFolder.exists()) {
        check(listOf("broker.p12", "confianza.p12", "cuentas.json").all { demoFolder.resolve(it).exists() }) {
            "La preparación existente está incompleta. Revisa la carpeta $demoFolder."
        }
        println("La preparación ya existe. Ya puedes abrir el servidor y los clientes.")
        return
    }
    val password = storePassword("Elige una contraseña para los certificados (mínimo 6 caracteres): ")
    require(password.length >= 6) { "La contraseña de los certificados necesita al menos 6 caracteres." }
    // Trabajamos en una carpeta temporal. Solo conservamos la carpeta final si todo sale bien.
    val temporary = Files.createTempDirectory(demoFolder.parent, ".tello-preparacion-")
    try {
        val server = temporary.resolve("broker.p12").toString()
        val trust = temporary.resolve("confianza.p12").toString()
        val certificate = temporary.resolve("broker.crt").toString()
        val common = listOf("-alias", "tello-broker", "-storepass:env", "TELLO_DEMO_STORE_PASS")
        val environment = mapOf("TELLO_DEMO_STORE_PASS" to password)

        // Guardamos la identidad del servidor y damos al cliente solo su certificado público.
        runProgram(listOf(jdkTool("keytool"), "-genkeypair", "-keyalg", "EC", "-groupname", "secp256r1",
            "-storetype", "PKCS12", "-keystore", server, "-dname", "CN=Tello Broker Local",
            "-ext", "SAN=IP:127.0.0.1", "-validity", "365") + common, environment)
        runProgram(listOf(jdkTool("keytool"), "-exportcert", "-rfc", "-keystore", server,
            "-file", certificate) + common, environment)
        runProgram(listOf(jdkTool("keytool"), "-importcert", "-noprompt", "-storetype", "PKCS12",
            "-keystore", trust, "-file", certificate) + common, environment)

        // Creamos las dos cuentas de la demostración. La carpeta final solo se mueve a su
        // sitio si se completaron tanto las cuentas como los certificados.
        createAccounts(arrayOf(temporary.resolve("cuentas.json").toString(), "alumno-a", "alumno-b"))
        // Movemos la carpeta cuando todos los archivos ya están listos.
        // Si un paso anterior falla, el bloque finally borra solo la carpeta temporal de ese intento.
        Files.move(temporary, demoFolder)
        println("Preparación completada. Ya puedes abrir el servidor y los clientes.")
    } finally {
        if (temporary.exists()) {
            Files.walk(temporary).use { paths ->
                paths.sorted(Comparator.reverseOrder()).forEach(Files::deleteIfExists)
            }
        }
    }
}

private fun start(mainClass: String, vararg arguments: String) {
    check(demoFolder.exists()) { "Ejecuta el paso preparar antes de abrir el servidor o cliente." }
    val password = storePassword("Contraseña de los certificados: ")
    // Formamos la orden por partes para Java: ejecutable, ruta de las clases y nombre del programa.
    // Guardar cada parte por separado evita romper las rutas que tienen espacios.
    val command = listOf(jdkTool("java"), "-cp", System.getProperty("java.class.path"), mainClass)
    // El lanzador proporciona las rutas para que el usuario no tenga que copiar variables.
    // El servidor necesita su archivo de identidad y la lista de cuentas. El cliente
    // solo necesita el archivo que le indica en qué servidor puede confiar.
    if (mainClass == "server.MainKt") {
        runProgram(command + arguments, mapOf(
            "TELLO_TLS_KEYSTORE" to demoFolder.resolve("broker.p12").toString(),
            "TELLO_TLS_KEYSTORE_PASSWORD" to password,
            "TELLO_ACCOUNTS_FILE" to demoFolder.resolve("cuentas.json").toString()
        ))
    } else {
        runProgram(command, mapOf(
            "TELLO_TLS_TRUSTSTORE" to demoFolder.resolve("confianza.p12").toString(),
            "TELLO_TLS_TRUSTSTORE_PASSWORD" to password
        ))
    }
}

private fun storePassword(prompt: String): String {
    val console = checkNotNull(System.console()) { "Abre una terminal interactiva para continuar." }
    val input = checkNotNull(console.readPassword("%s", prompt)) { "Se canceló la lectura de la contraseña." }
    try {
        return String(input)
    } finally {
        input.fill('\u0000')
    }
}

private fun jdkTool(name: String): String =
    Path.of(System.getProperty("java.home"), "bin", if (windows) "$name.exe" else name).toString()

private fun runProgram(command: List<String>, environment: Map<String, String>) {
    // inheritIO deja el teclado y los mensajes en la misma pestaña de IntelliJ.
    // Por eso puedes escribir la contraseña o los comandos aunque se haya abierto otro proceso.
    val process = ProcessBuilder(command).inheritIO().apply {
        environment().putAll(environment)
    }.start()
    val result = process.waitFor()
    check(result == 0) { "El programa terminó con código $result." }
}
