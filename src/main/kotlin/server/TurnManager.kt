// Decide qué cliente tiene el turno y cuál entra después, por orden de llegada.
package server

import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

data class TurnSnapshot(val pilot: String?, val waiting: List<String>)

// El titular y su permiso se publican juntos. Cada concesión tiene un permiso nuevo.
class TurnGrant(val userId: String, val token: UUID, val startedAtNanos: Long)

/**
 * A pide turno y obtiene un permiso. Si B pide turno después, queda en la cola.
 * Al liberar A o agotar los 60 segundos, B recibe un permiso distinto.
 * El cerrojo hace que cada comprobación y el cambio correspondiente sucedan juntos.
 */
class TurnManager(
    turnDurationMillis: Long = 60_000,
    private val nowNanos: () -> Long = System::nanoTime,
    private val hasTelemetry: () -> Boolean = { true }
) {

    // Este cerrojo deja que una sola tarea compruebe o cambie la cola a la vez.
    private val mutex = Mutex()
    private val waitingQueue = ArrayDeque<String>()
    private val turnDurationNanos = TimeUnit.MILLISECONDS.toNanos(turnDurationMillis)

    // StateFlow recuerda el valor actual y avisa cuando cambia. null significa que
    // nadie tiene el turno. Los clientes pueden escuchar el cambio sin preguntar cada segundo.
    private val _activeTurn = MutableStateFlow<TurnGrant?>(null)
    val activeTurn = _activeTurn.asStateFlow()

    private val activeUser: String?
        get() = _activeTurn.value?.userId

    // El resultado es 0 si el usuario ya tiene el turno. Si debe esperar, se devuelve
    // su posición empezando por 1. Pedirlo otra vez no añade una copia de su nombre.
    suspend fun requestTurn(userId: String): Int = mutex.withLock {
        // Antes de dar el turno hacemos una lectura de si el simulador está disponible.
        // Decidir con esa misma lectura evita que la primera y la segunda parte de la petición usen estados distintos.
        val available = hasTelemetry()
        refreshLocked(available)
        if (activeUser == userId) return@withLock 0

        // Toda petición entra por el final de la cola, incluso si se acaba de recuperar la señal.
        if (userId !in waitingQueue) waitingQueue.addLast(userId)
        refreshLocked(available)

        if (activeUser == userId) 0 else waitingQueue.indexOf(userId) + 1
    }

    // Solo el titular puede liberar su turno. Si espera otra persona, se revisa enseguida
    // si ya puede recibirlo. Si falta señal, la cola se queda guardada hasta recuperarla.
    suspend fun releaseTurn(userId: String): Boolean = mutex.withLock {
        refreshLocked()

        if (activeUser == userId) {
            grantTurnLocked(null)
            refreshLocked()
            true
        } else {
            false
        }
    }

    // Salir de la aplicación quita al cliente de la lista. Si estaba usando el turno,
    // su permiso desaparece y se revisa quién sigue.
    suspend fun disconnect(userId: String) {
        mutex.withLock {
            waitingQueue.remove(userId)

            if (activeUser == userId) {
                grantTurnLocked(null)
            }
            refreshLocked()
        }
    }

    suspend fun snapshot(): TurnSnapshot = mutex.withLock {
        refreshLocked()
        TurnSnapshot(activeUser, waitingQueue.toList())
    }

    // Comprobamos la señal, el titular y su código antes de ejecutar la acción.
    // Mantener el cerrojo durante ese paso impide validar un turno y usarlo después de cederlo.
    suspend fun executeIfAuthorized(userId: String, token: UUID?, action: () -> String): String = mutex.withLock {
        // Usamos la misma lectura de la señal para actualizar el turno y autorizar esta consulta.
        val available = hasTelemetry()
        refreshLocked(available)
        val grant = _activeTurn.value
        // Tener una copia del token de otra persona no da derecho a usar su turno.
        when {
            !available -> "ERROR:TELEMETRY_UNAVAILABLE"
            grant == null || grant.userId != userId -> "ERROR:NOT_ACTIVE"
            // El nombre de la conexión y el código deben coincidir con la concesión que está vigente.
            // Un código válido en un turno anterior ya no autoriza a ese cliente en un turno nuevo.
            grant.token != token -> "ERROR:INVALID_TOKEN"
            else -> action()
        }
    }

    suspend fun getActiveUser(): String? = mutex.withLock {
        refreshLocked()
        activeUser
    }

    suspend fun getWaitingQueue(): List<String> = mutex.withLock {
        refreshLocked()
        waitingQueue.toList()
    }

    suspend fun refresh(onPaused: () -> Unit = {}) {
        mutex.withLock {
            val available = hasTelemetry()
            refreshLocked(available)
            if (!available) {
                // El vigilante actúa mientras los turnos están en pausa y comprueba luego si puede reabrirlos.
                onPaused()
                refreshLocked()
            }
        }
    }

    // Actualizamos la cola bajo el mismo cerrojo que usamos para comprobar un permiso.
    private fun refreshLocked(available: Boolean = hasTelemetry()) {
        val grant = _activeTurn.value
        if (!available) {
            // Si dejamos de recibir datos, guardamos el puesto del titular, pero anulamos su código.
            if (grant != null) {
                // El titular vuelve al principio durante la pausa porque ya había esperado su turno.
                // Nadie recibe otro código hasta que el vigilante permite reabrir el acceso.
                waitingQueue.addFirst(grant.userId)
                grantTurnLocked(null)
            }
            return
        }

        // Al volver las muestras se respeta el orden de espera y se crea un código nuevo.
        if (grant == null || nowNanos() - grant.startedAtNanos >= turnDurationNanos) {
            grantTurnLocked(waitingQueue.removeFirstOrNull())
        }
    }

    private fun grantTurnLocked(userId: String?) {
        // Al cambiar el turno desaparece el permiso anterior, incluso si vuelve la misma persona.
        // Si hay un siguiente usuario, let crea para él una concesión con un código nuevo y su hora de inicio.
        // Si no queda nadie, el resultado es null y podemos mostrar que el turno está libre.
        _activeTurn.value = userId?.let { TurnGrant(it, UUID.randomUUID(), nowNanos()) }
    }

}
