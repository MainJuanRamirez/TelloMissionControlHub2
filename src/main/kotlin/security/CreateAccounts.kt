// Prepara un archivo de cuentas desde la consola, sin guardar las contraseñas originales.
package security

import java.nio.channels.Channels
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardOpenOption.CREATE_NEW
import java.nio.file.StandardOpenOption.WRITE
import java.nio.file.attribute.PosixFilePermissions
import kotlinx.serialization.json.JsonArray

/**
 * Herramienta de preparación. Recibe una ruta y los nombres de las cuentas.
 * Pide una contraseña por cuenta y guarda un archivo nuevo con la sal y el resumen.
 * Ese archivo se usa al arrancar el servidor, fuera de la carpeta del proyecto.
 */
fun main(args: Array<String>) {
    require(args.size >= 2) { "Indica la ruta de salida y al menos un nombre de usuario." }
    // El primer dato que recibe el programa es la ruta donde crear el archivo.
    // Los demás datos son los nombres de las cuentas. Las contraseñas se piden después.
    val path = Path.of(args.first())
    // drop(1) deja fuera la ruta de salida. El resultado contiene solo los nombres
    // para los que preguntaremos contraseñas en la consola.
    val usernames = args.drop(1)
    require(usernames.all(AccountStore::validUsername) && usernames.distinct().size == usernames.size) {
        "Usa nombres distintos con letras ASCII, números, punto, guion o guion bajo."
    }
    require(!Files.exists(path)) { "El archivo de cuentas ya existe. Elige otra ruta." }
    val console = requireNotNull(System.console()) { "Ejecuta esta herramienta desde una terminal interactiva." }
    // map recorre cada nombre y devuelve una fila de cuenta. readPassword permite
    // escribir la contraseña sin que aparezca en la pantalla.
    val entries = usernames.map { username ->
        val password = requireNotNull(console.readPassword("Contraseña para %s: ", username)) {
            "La entrada de la contraseña se cerró."
        }
        try {
            AccountStore.createEntry(username, String(password))
        } finally {
            password.fill('\u0000')
        }
    }
    // CREATE_NEW evita que un error de ruta borre un archivo que ya tenía cuentas.
    val attributes = if (Files.getFileStore(path.toAbsolutePath().parent).supportsFileAttributeView("posix")) {
        // En Linux solo el propietario puede leer y escribir el archivo nuevo.
        arrayOf(PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")))
    } else {
        emptyArray()
    }
    // Escribimos la lista en un archivo nuevo. El escritor se cierra al salir de use,
    // de modo que se guardan todos los caracteres antes de anunciar que el archivo está listo.
    val output = Files.newByteChannel(path, setOf(CREATE_NEW, WRITE), *attributes)
    Channels.newWriter(output, Charsets.UTF_8).use { it.write(JsonArray(entries).toString()) }
    println("Archivo creado con ${entries.size} cuentas.")
}
