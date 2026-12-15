// Prepara los certificados que usa Java para cifrar y verificar una conexión.
package security

import java.nio.file.Files
import java.nio.file.Path
import java.security.KeyStore
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManagerFactory

// object reúne estas funciones en un único lugar. TLS protege lo que se envía por la red.
// En este archivo se cargan los archivos que Java necesita antes de abrir la conexión.
/**
 * Cada lado carga un archivo distinto. El servidor carga su clave y certificado.
 * El cliente carga los certificados que reconoce. Java usa ambos archivos para comprobar
 * la identidad del servidor antes de que el cliente envíe su contraseña.
 */
object TlsContexts {
    fun server(): SSLContext = withStore("TELLO_TLS_KEYSTORE") { store, password ->
        // El broker demuestra su identidad con el certificado y su clave privada.
        // El servidor lee el archivo que contiene su certificado y su clave privada. Java usa esa clave
        // para demostrar su identidad en la conexión. El cliente nunca recibe la clave privada.
        val keys = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm())
        keys.init(store, password)
        SSLContext.getInstance("TLS").apply { init(keys.keyManagers, null, null) }
    }

    fun client(): SSLContext = withStore("TELLO_TLS_TRUSTSTORE") { store, _ ->
        // El cliente lleva una lista separada de certificados en los que puede confiar.
        // El cliente lee otro archivo, con el certificado público que acepta.
        // Si se conecta alguien con un certificado distinto, Java no da por buena esa identidad.
        val trust = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm())
        trust.init(store)
        SSLContext.getInstance("TLS").apply { init(null, trust.trustManagers, null) }
    }

    private fun withStore(
        variable: String,
        configure: (KeyStore, CharArray) -> SSLContext
    ): SSLContext {
        // La ruta y la contraseña se reciben de la configuración del proceso.
        // El código del proyecto no contiene la clave con la que se abre el archivo.
        val path = setting(variable)
        val password = setting("${variable}_PASSWORD").toCharArray()
        try {
            val store = KeyStore.getInstance("PKCS12")
            Files.newInputStream(Path.of(path)).use { store.load(it, password) }
            return configure(store, password)
        } finally {
            // Limpiamos la copia de la contraseña que pasamos a Java.
            password.fill('\u0000')
        }
    }

    private fun setting(name: String): String =
        requireNotNull(System.getenv(name)?.takeUnless { it.isBlank() }) {
            "Falta la variable $name para configurar TLS."
        }
}
