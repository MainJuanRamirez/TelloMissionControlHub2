// Comprueba los turnos cuando los clientes se apuntan, liberan el turno o compiten a la vez.
package server

import java.util.UUID
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

// Cada función marcada con @Test prepara una cola nueva. Las comprobaciones comparan
// lo que el gestor hizo con lo que esperábamos que ocurriera en ese escenario.
/** Prueba con plazos controlados para reproducir turnos, permisos caducados y cambios de cola. */
class TurnManagerTest {

    @Test
    fun testFIFO() = runBlocking {
        val manager = TurnManager()

        assertEquals(0, manager.requestTurn("Juan"))
        assertEquals(1, manager.requestTurn("Carlos"))
        assertEquals(2, manager.requestTurn("Marta"))

        assertEquals("Juan", manager.getActiveUser())
        assertTrue(manager.releaseTurn("Juan"))
        assertEquals("Carlos", manager.getActiveUser())
        assertTrue(manager.releaseTurn("Carlos"))
        assertEquals("Marta", manager.getActiveUser())
    }

    @Test
    fun testDuplicadosYPermisos() = runBlocking {
        val manager = TurnManager()

        manager.requestTurn("Juan")
        manager.requestTurn("Carlos")
        manager.requestTurn("Carlos")

        assertEquals(listOf("Carlos"), manager.getWaitingQueue())
        assertFalse(manager.releaseTurn("Carlos"))
        assertEquals("Juan", manager.getActiveUser())
    }

    @Test
    fun testConcurrencia() = runBlocking {
        val manager = TurnManager()

        val results = (1..100).map { id ->
            async(Dispatchers.Default) {
                manager.requestTurn("Usuario$id")
            }
        }.awaitAll()

        assertEquals(1, results.count { it == 0 })
        assertEquals(99, manager.getWaitingQueue().size)
        assertEquals((0..99).toList(), results.sorted())
    }

    @Test
    fun publicaElNuevoTitularAlLiberarElTurno() = runBlocking {
        val manager = TurnManager()

        assertEquals(0, manager.requestTurn("Juan"))
        assertEquals(1, manager.requestTurn("Carlos"))

        val aviso = async(start = CoroutineStart.UNDISPATCHED) {
            withTimeout(3_000) {
                manager.activeTurn.first { grant -> grant?.userId == "Carlos" }
            }
        }

        assertTrue(manager.releaseTurn("Juan"))
        assertEquals("Carlos", aviso.await()?.userId)
    }

    @Test
    fun protegeElTurnoYRevocaElTokenEnCadaCambio() = runBlocking {
        // Usamos un reloj que maneja esta prueba. Al adelantarlo podemos simular los 60 segundos sin hacer esperar a quien ejecuta las pruebas.
        var clock = 0L
        val manager = TurnManager(turnDurationMillis = 60_000, nowNanos = { clock })
        manager.requestTurn("Ana")
        manager.requestTurn("Luis")
        val first = checkNotNull(manager.activeTurn.value).token
        val query = { "RESULT:100" }
        val unexpected = { error("Una consulta rechazada no debe ejecutarse") }

        assertEquals("RESULT:100", manager.executeIfAuthorized("Ana", first, query))
        assertEquals("ERROR:INVALID_TOKEN", manager.executeIfAuthorized("Ana", null, unexpected))
        assertEquals("ERROR:INVALID_TOKEN", manager.executeIfAuthorized("Ana", UUID.randomUUID(), unexpected))
        assertEquals("ERROR:NOT_ACTIVE", manager.executeIfAuthorized("Luis", first, unexpected))

        clock = 60_000_000_000L
        assertEquals("ERROR:NOT_ACTIVE", manager.executeIfAuthorized("Ana", first, unexpected))
        val second = checkNotNull(manager.activeTurn.value).token
        assertNotEquals(first, second)
        assertEquals("RESULT:100", manager.executeIfAuthorized("Luis", second, query))

        manager.requestTurn("Ana")
        manager.disconnect("Luis")
        val third = checkNotNull(manager.activeTurn.value).token
        assertNotEquals(first, third)
        assertEquals("ERROR:INVALID_TOKEN", manager.executeIfAuthorized("Ana", first, unexpected))

        manager.releaseTurn("Ana")
        manager.requestTurn("Ana")
        val fourth = checkNotNull(manager.activeTurn.value).token
        assertNotEquals(third, fourth)
        assertEquals("ERROR:INVALID_TOKEN", manager.executeIfAuthorized("Ana", third, unexpected))
        assertEquals("RESULT:100", manager.executeIfAuthorized("Ana", fourth, query))
    }
    @Test
    fun suspendeLaColaHastaQueVuelvenLasMuestras() = runBlocking {
        // Una variable representa si están llegando muestras. Cambiarla permite ensayar la pérdida y la recuperación de señal con el mismo gestor.
        var signal = false
        val manager = TurnManager(hasTelemetry = { signal })
        val never = { error("Sin señal o con un código antiguo no se debe consultar el simulador") }

        assertEquals(1, manager.requestTurn("Ana"))
        assertEquals(2, manager.requestTurn("Luis"))
        assertNull(manager.activeTurn.value)

        signal = true
        manager.refresh()
        val first = checkNotNull(manager.activeTurn.value).token
        assertEquals("Ana", manager.getActiveUser())

        signal = false
        assertEquals("ERROR:TELEMETRY_UNAVAILABLE", manager.executeIfAuthorized("Ana", first, never))
        assertEquals(TurnSnapshot(null, listOf("Ana", "Luis")), manager.snapshot())
        assertEquals(3, manager.requestTurn("Marta"))

        signal = true
        manager.refresh()
        val recovered = checkNotNull(manager.activeTurn.value)
        assertEquals("Ana", recovered.userId)
        assertNotEquals(first, recovered.token)
        assertEquals(listOf("Luis", "Marta"), manager.getWaitingQueue())
        assertEquals("ERROR:INVALID_TOKEN", manager.executeIfAuthorized("Ana", first, never))
        assertEquals("RESULT:100", manager.executeIfAuthorized("Ana", recovered.token) { "RESULT:100" })
    }

}
