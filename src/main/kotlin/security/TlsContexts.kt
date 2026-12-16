package security

import java.nio.file.Files
import java.nio.file.Path
import java.security.KeyStore
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManagerFactory

object TlsContexts {
    // Cargo el certificado y la clave privada con los que el servidor demuestra su identidad.
    fun server(): SSLContext = withStore("TELLO_TLS_KEYSTORE") { store, password ->
        val keys = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm())
        keys.init(store, password)
        SSLContext.getInstance("TLS").apply { init(keys.keyManagers, null, null) }
    }

    // Cargo los certificados que el cliente acepta antes de que pueda enviar su contraseña.
    fun client(): SSLContext = withStore("TELLO_TLS_TRUSTSTORE") { store, _ ->
        val trust = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm())
        trust.init(store)
        SSLContext.getInstance("TLS").apply { init(null, trust.trustManagers, null) }
    }

    private fun withStore(
        variable: String,
        configure: (KeyStore, CharArray) -> SSLContext
    ): SSLContext {
        val path = setting(variable)
        val password = setting("${variable}_PASSWORD").toCharArray()
        try {
            val store = KeyStore.getInstance("PKCS12")
            Files.newInputStream(Path.of(path)).use { store.load(it, password) }
            return configure(store, password)
        } finally {
            password.fill('\u0000')
        }
    }

    private fun setting(name: String): String =
        requireNotNull(System.getenv(name)?.takeUnless { it.isBlank() }) {
            "Falta la variable $name para configurar TLS."
        }
}
