package security

import java.nio.channels.Channels
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardOpenOption.CREATE_NEW
import java.nio.file.StandardOpenOption.WRITE
import java.nio.file.attribute.PosixFilePermissions
import kotlinx.serialization.json.JsonArray

// Pido las contraseñas en la consola y guardo la sal y el resumen de cada cuenta.
fun main(args: Array<String>) {
    require(args.size >= 2) { "Indica la ruta de salida y al menos un nombre de usuario." }
    val path = Path.of(args.first())
    val usernames = args.drop(1)
    require(usernames.all(AccountStore::validUsername) && usernames.distinct().size == usernames.size) {
        "Usa nombres distintos con letras ASCII, números, punto, guion o guion bajo."
    }
    require(!Files.exists(path)) { "El archivo de cuentas ya existe. Elige otra ruta." }
    val console = requireNotNull(System.console()) { "Ejecuta esta herramienta desde una terminal interactiva." }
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
    val attributes = if (Files.getFileStore(path.toAbsolutePath().parent).supportsFileAttributeView("posix")) {
        arrayOf(PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")))
    } else {
        emptyArray()
    }
    // Abro el archivo como nuevo para evitar sobrescribir las cuentas que ya existan.
    val output = Files.newByteChannel(path, setOf(CREATE_NEW, WRITE), *attributes)
    Channels.newWriter(output, Charsets.UTF_8).use { it.write(JsonArray(entries).toString()) }
    println("Archivo creado con ${entries.size} cuentas.")
}
