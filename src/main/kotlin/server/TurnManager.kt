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

class TurnManager(
    turnDurationMillis: Long = 60_000,
    private val nowNanos: () -> Long = System::nanoTime
) {

    // Este cerrojo deja que una sola tarea compruebe o cambie la cola a la vez.
    private val mutex = Mutex()
    private val waitingQueue = ArrayDeque<String>()
    private val turnDurationNanos = TimeUnit.MILLISECONDS.toNanos(turnDurationMillis)

    private val _activeTurn = MutableStateFlow<TurnGrant?>(null)
    val activeTurn = _activeTurn.asStateFlow()

    private val activeUser: String?
        get() = _activeTurn.value?.userId

    suspend fun requestTurn(userId: String): Int = mutex.withLock {
        expireLocked()

        when {
            activeUser == userId -> 0

            activeUser == null -> {
                grantTurnLocked(userId)
                0
            }

            else -> {
                if (userId !in waitingQueue) {
                    // Quien llega se coloca detrás de los que ya esperan.
                    waitingQueue.addLast(userId)
                }
                waitingQueue.indexOf(userId) + 1
            }
        }
    }

    suspend fun releaseTurn(userId: String): Boolean = mutex.withLock {
        expireLocked()

        if (activeUser == userId) {
            grantTurnLocked(waitingQueue.removeFirstOrNull())
            true
        } else {
            false
        }
    }

    suspend fun disconnect(userId: String) {
        mutex.withLock {
            waitingQueue.remove(userId)

            if (activeUser == userId) {
                grantTurnLocked(waitingQueue.removeFirstOrNull())
            } else {
                expireLocked()
            }
        }
    }

    suspend fun snapshot(): TurnSnapshot = mutex.withLock {
        expireLocked()
        TurnSnapshot(activeUser, waitingQueue.toList())
    }

    suspend fun executeIfAuthorized(userId: String, token: UUID?, action: () -> String): String = mutex.withLock {
        expireLocked()
        val grant = _activeTurn.value
        // Tener una copia del token de otra persona no da derecho a usar su turno.
        when {
            grant == null || grant.userId != userId -> "ERROR:NOT_ACTIVE"
            grant.token != token -> "ERROR:INVALID_TOKEN"
            else -> action()
        }
    }

    suspend fun getActiveUser(): String? = mutex.withLock {
        expireLocked()
        activeUser
    }

    suspend fun getWaitingQueue(): List<String> = mutex.withLock {
        expireLocked()
        waitingQueue.toList()
    }

    suspend fun expireIfNeeded() {
        mutex.withLock {
            expireLocked()
        }
    }

    // Se llama con el cerrojo puesto. Al vencer el plazo, pasa el primero de la cola.
    private fun expireLocked() {
        val grant = _activeTurn.value ?: return
        if (nowNanos() - grant.startedAtNanos >= turnDurationNanos) {
            grantTurnLocked(waitingQueue.removeFirstOrNull())
        }
    }

    private fun grantTurnLocked(userId: String?) {
        // Al cambiar el turno desaparece el permiso anterior, incluso si vuelve la misma persona.
        _activeTurn.value = userId?.let { TurnGrant(it, UUID.randomUUID(), nowNanos()) }
    }

}
