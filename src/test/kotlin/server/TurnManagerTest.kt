// Comprueba los turnos cuando los clientes se apuntan, liberan el turno o compiten a la vez.
package server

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
import kotlin.test.assertTrue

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
                manager.activeTurn.first { titular -> titular == "Carlos" }
            }
        }

        assertTrue(manager.releaseTurn("Juan"))
        assertEquals("Carlos", aviso.await())
    }
}
