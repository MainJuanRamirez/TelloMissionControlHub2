package client

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.assertFalse

// Guardo lo que se enviaría al servidor para poder ensayar sin conectar un Tello.
class ClientSessionTest {
    private val sent = mutableListOf<String>()
    private val shown = mutableListOf<String>()
    private val session = ClientSession({ sent.add(it) }, { shown.add(it) })

    private fun startDance() {
        session.onMessage("EVENT:TURN_ACTIVE;TOKEN:turno")
        session.onMessage("EVENT:TELEMETRY;bat=85;h=80")
        session.onInput("COMMAND:baile")
        assertEquals(listOf("COMMAND:cw 45;TOKEN:turno"), sent)
    }

    @Test
    fun soloBailaConTurnoYAlturaPositiva() {
        session.onMessage("EVENT:TELEMETRY;bat=85;h=80")
        session.onInput("COMMAND:baile")
        assertEquals("ERROR:NOT_ACTIVE", shown.last())
        session.onMessage("EVENT:TURN_ACTIVE;TOKEN:turno")
        session.onMessage("EVENT:TELEMETRY;bat=85;h=0")
        session.onInput("COMMAND:baile")
        assertTrue(sent.isEmpty())
    }

    @Test
    fun esperaLaConfirmacionDeCadaGiro() {
        startDance()
        session.onMessage("EVENT:TELEMETRY;bat=84;h=81")
        session.onInput("COMMAND:baile")
        assertEquals(1, sent.size)
        session.onMessage("RESULT:ok")
        assertEquals("COMMAND:ccw 90;TOKEN:turno", sent.last())
        session.onMessage("RESULT:ok")
        assertEquals("COMMAND:cw 45;TOKEN:turno", sent.last())
        assertFalse("BAILE_COMPLETADO" in shown)
        session.onMessage("RESULT:ok")
        assertEquals("BAILE_COMPLETADO", shown.last())
        assertEquals(3, sent.size)
    }

    @Test
    fun noConfundeElOkDelDespegueConElDelPrimerGiro() {
        session.onMessage("EVENT:TURN_ACTIVE;TOKEN:turno")
        session.onInput("COMMAND:takeoff")
        session.onMessage("EVENT:TELEMETRY;bat=85;h=80")
        session.onInput("COMMAND:baile")
        session.onMessage("RESULT:ok")
        assertEquals(listOf("COMMAND:takeoff;TOKEN:turno"), sent)
    }

    @Test
    fun siFallaUnGiroNoLoRepiteNiHaceElSiguiente() {
        startDance()
        session.onMessage("ERROR:DRONE_COMMAND")
        session.onMessage("RESULT:ok")
        assertEquals(1, sent.size)
        assertFalse("BAILE_COMPLETADO" in shown)
    }

    @Test
    fun unTurnoNuevoNoRetomaElBaileAnterior() {
        startDance()
        session.onMessage("EVENT:TURN_REVOKED")
        session.onMessage("EVENT:TURN_ACTIVE;TOKEN:nuevo")
        session.onMessage("RESULT:ok")
        assertEquals(1, sent.size)
    }

    @Test
    fun aterrizarCancelaLosGirosPendientes() {
        startDance()
        session.onInput("COMMAND:land")
        session.onMessage("RESULT:ok")
        session.onMessage("RESULT:ok")
        assertEquals(listOf("COMMAND:cw 45;TOKEN:turno", "COMMAND:land;TOKEN:turno"), sent)
        assertFalse("BAILE_COMPLETADO" in shown)
    }
}
