// Comprueba que las cuentas guardadas se pueden verificar y no contienen la contraseña original.
package server

import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue
import kotlinx.serialization.json.JsonArray
import security.AccountStore

// Preparamos dos cuentas con la misma contraseña y comprobamos que el archivo guarda
// sales y resúmenes diferentes. Luego probamos tanto accesos correctos como errores.
/** Comprueba que una cuenta válida entra y que una contraseña errónea o una petición rota se rechazan. */
class AccountStoreTest {
    @Test
    fun verificaLaCuentaYRechazaPeticionesInvalidas() {
        val password = "contraseña de prueba con \"comillas\""
        // Si las dos cuentas comparten contraseña, las sales deberían hacer que el resultado guardado siga siendo distinto.
        val first = AccountStore.createEntry("alumno-a", password)
        val second = AccountStore.createEntry("alumno-b", password)
        assertNotEquals(first["saltBase64"], second["saltBase64"])
        assertNotEquals(first["hashBase64"], second["hashBase64"])
        assertEquals(setOf("username", "saltBase64", "hashBase64"), first.keys)

        val path = Files.createTempFile("tello-cuentas-", ".json")
        try {
            Files.writeString(path, JsonArray(listOf(first, second)).toString())
            val accounts = AccountStore.load(path)
            assertTrue(accounts.accepts(AccountStore.loginLine("alumno-a", password)))
            assertTrue(accounts.accepts(AccountStore.loginLine("alumno-b", password)))
            // assertFalse requiere que el intento salga rechazado. Comprobamos también un texto roto y una petición fuera de lugar.
            assertFalse(accounts.accepts(AccountStore.loginLine("alumno-a", "otra")))
            assertFalse(accounts.accepts(AccountStore.loginLine("desconocido", password)))
            assertFalse(accounts.accepts("AUTH:{"))
            assertFalse(accounts.accepts("REQUEST_TURN"))

            Files.writeString(path, JsonArray(listOf(first, first)).toString())
            assertFailsWith<IllegalArgumentException> { AccountStore.load(path) }
        } finally {
            Files.deleteIfExists(path)
        }
    }
}
