package server

import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

data class TurnSnapshot(val pilot: String?, val waiting: List<String>)

class TurnGrant(val userId: String, val token: UUID, val startedAtNanos: Long)

// Doy el turno por orden de llegada. Uso un Mutex para que solo una tarea cambie la cola a la vez.
class TurnManager(
    turnDurationMillis: Long = 60_000,
    private val nowNanos: () -> Long = System::nanoTime,
    private val hasTelemetry: () -> Boolean = { true },
    private val onPilotDisconnected: () -> Unit = {}
) {

    private val mutex = Mutex()
    private val waitingQueue = ArrayDeque<String>()
    private val turnDurationNanos = TimeUnit.MILLISECONDS.toNanos(turnDurationMillis)

    private val _activeTurn = MutableStateFlow<TurnGrant?>(null)
    val activeTurn = _activeTurn.asStateFlow()
    private val _queue = MutableStateFlow<List<String>>(emptyList())
    val queue = _queue.asStateFlow()

    private val activeUser: String?
        get() = _activeTurn.value?.userId

    suspend fun requestTurn(userId: String): Int = mutex.withLock {
        val available = hasTelemetry()
        refreshLocked(available)
        if (activeUser == userId) return@withLock 0

        if (userId !in waitingQueue) waitingQueue.addLast(userId)
        refreshLocked(available)

        if (activeUser == userId) 0 else waitingQueue.indexOf(userId) + 1
    }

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

    suspend fun disconnect(userId: String) {
        mutex.withLock {
            waitingQueue.remove(userId)

            if (activeUser == userId) {
                onPilotDisconnected()
                grantTurnLocked(null)
            }
            refreshLocked()
        }
    }

    suspend fun snapshot(): TurnSnapshot = mutex.withLock {
        refreshLocked()
        TurnSnapshot(activeUser, waitingQueue.toList())
    }

    // Compruebo quién envía la orden y si su permiso sigue vigente antes de enviarla.
    suspend fun executeIfAuthorized(userId: String, token: UUID?, action: () -> String): String = mutex.withLock {
        val available = hasTelemetry()
        refreshLocked(available)
        val grant = _activeTurn.value
        when {
            !available -> "ERROR:TELEMETRY_UNAVAILABLE"
            grant == null || grant.userId != userId -> "ERROR:NOT_ACTIVE"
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
                onPaused()
                refreshLocked()
            }
        }
    }

    // Si pierdo la telemetría, guardo primero en la cola a quien tenía el turno.
    private fun refreshLocked(available: Boolean = hasTelemetry()) {
        val grant = _activeTurn.value
        if (!available) {
            if (grant != null) {
                waitingQueue.addFirst(grant.userId)
                grantTurnLocked(null)
            }
        } else if (grant == null || nowNanos() - grant.startedAtNanos >= turnDurationNanos) {
            grantTurnLocked(waitingQueue.removeFirstOrNull())
        }
        _queue.value = waitingQueue.toList()
    }

    // Creo un código nuevo en cada turno, incluso si se lo asigno otra vez a la misma persona.
    private fun grantTurnLocked(userId: String?) {
        _activeTurn.value = userId?.let { TurnGrant(it, UUID.randomUUID(), nowNanos()) }
    }

}
