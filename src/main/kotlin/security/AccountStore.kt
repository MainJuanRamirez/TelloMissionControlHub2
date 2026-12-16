// Lee las cuentas del broker y comprueba contraseñas sin guardarlas en el archivo.
package security

import java.nio.file.Files
import java.nio.file.Path
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * Al arrancar carga las cuentas en memoria. Al entrar un cliente recibe un texto AUTH
 * con usuario y contraseña, vuelve a calcular el resumen y responde con sí o no.
 * Las cuentas no conceden turnos. Solo indican quién puede entrar al servidor.
 */
class AccountStore private constructor(private val accounts: Map<String, Account>) {
    // Cada cuenta guarda dos grupos de bytes: la sal, que es un valor aleatorio,
    // y el resumen que resulta de combinarla con la contraseña. El archivo no guarda la contraseña.
    private data class Account(val salt: ByteArray, val hash: ByteArray)

    fun accepts(line: String): Boolean {
        if (!line.startsWith("AUTH:")) return false
        // El cliente envía un texto con dos campos: usuario y contraseña. El operador ?: devuelve
        // el resultado de la derecha si falta algo o el texto no se puede leer como se esperaba.
        val request = parseJson(line.removePrefix("AUTH:")) as? JsonObject ?: return false
        // Comparamos los nombres de los campos, no su orden. Un campo ausente o extra indica
        // que el mensaje no tiene el formato que espera el servidor.
        if (request.keys != setOf("username", "password")) return false
        val username = request.text("username") ?: return false
        val password = request.text("password") ?: return false
        if (!validUsername(username) || password.length !in 1..MAX_PASSWORD_LENGTH) return false

        // Una cuenta desconocida también pasa por el cálculo del resumen antes del rechazo.
        val account = accounts[username]
        val expected = account ?: emptyAccount
        // Calculamos el resumen del texto recibido con la sal de esa cuenta. isEqual compara los bytes
        // del resultado, sin convertirlos a texto ni comparar contraseñas en claro.
        val matches = MessageDigest.isEqual(expected.hash, digest(expected.salt, password))
        return account != null && matches
    }

    companion object {
        const val MAX_PASSWORD_LENGTH = 256
        const val MAX_AUTH_LINE = 4096
        private val usernamePattern = Regex("[A-Za-z0-9._-]{1,64}")
        private val random = SecureRandom()
        private val emptyAccount = Account(ByteArray(16), ByteArray(32))

        fun fromEnvironment(): AccountStore {
            val file = requireNotNull(System.getenv("TELLO_ACCOUNTS_FILE")?.takeUnless { it.isBlank() }) {
                "Falta TELLO_ACCOUNTS_FILE con la ruta del archivo de cuentas."
            }
            return load(Path.of(file))
        }

        // La lista se lee una vez, al arrancar. Si el archivo tiene una fila incompleta o
        // un nombre repetido, se detiene el arranque en vez de aceptar datos a medias.
        fun load(path: Path): AccountStore {
            val entries = parseJson(Files.readString(path)) as? JsonArray
            require(!entries.isNullOrEmpty()) { "El archivo de cuentas debe contener una lista de cuentas." }

            val accounts = mutableMapOf<String, Account>()
            entries.forEachIndexed { index, entry ->
                val data = entry as? JsonObject
                val username = data?.text("username")
                val salt = data?.text("saltBase64")?.decodeBase64()
                val hash = data?.text("hashBase64")?.decodeBase64()
                require(
                    data?.keys == setOf("username", "saltBase64", "hashBase64") &&
                        username != null && validUsername(username) && salt?.size == 16 && hash?.size == 32
                ) { "Cuenta inválida en la posición ${index + 1}." }
                // El mapa guarda una cuenta por nombre. Si ese nombre ya estaba en el mapa, el archivo sería ambiguo
                // y la comprobación hace que el servidor se detenga antes de admitir conexiones.
                require(accounts.putIfAbsent(username, Account(salt, hash)) == null) {
                    "El archivo contiene un nombre de usuario repetido."
                }
            }
            return AccountStore(accounts)
        }

        fun validUsername(username: String): Boolean = usernamePattern.matches(username)

        // Esta función prepara una fila nueva para el archivo. Base64 permite escribir
        // los bytes de la sal y del resumen como texto dentro del JSON.
        fun createEntry(username: String, password: String): JsonObject {
            require(validUsername(username)) { "El nombre de cuenta no tiene un formato válido." }
            require(password.length in 1..MAX_PASSWORD_LENGTH) { "La longitud de la contraseña no es válida." }
            // Cada cuenta recibe sus propios bytes aleatorios, aunque dos personas elijan la misma contraseña.
            val salt = ByteArray(16).also(random::nextBytes)
            val encoder = Base64.getEncoder()
            return buildJsonObject {
                put("username", username)
                put("saltBase64", encoder.encodeToString(salt))
                put("hashBase64", encoder.encodeToString(digest(salt, password)))
            }
        }

        fun loginLine(username: String, password: String): String = "AUTH:" + buildJsonObject {
            put("username", username)
            put("password", password)
        }

        private fun digest(salt: ByteArray, password: String): ByteArray {
            val bytes = password.toByteArray(Charsets.UTF_8)
            try {
                // El enunciado pide SHA-256 de la sal seguida de la contraseña.
                return MessageDigest.getInstance("SHA-256").apply { update(salt) }.digest(bytes)
            } finally {
                bytes.fill(0)
            }
        }

        private fun parseJson(text: String) = try {
            Json.parseToJsonElement(text)
        } catch (_: SerializationException) {
            null
        }

        private fun JsonObject.text(name: String): String? =
            (this[name] as? JsonPrimitive)?.takeIf { it.isString }?.content

        private fun String.decodeBase64(): ByteArray? = try {
            Base64.getDecoder().decode(this)
        } catch (_: IllegalArgumentException) {
            null
        }
    }
}
