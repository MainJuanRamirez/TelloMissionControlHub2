// Decide qué cliente tiene el turno y cuál entra después, por orden de llegada.
package server

import java.util.concurrent.TimeUnit
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first

data class TurnSnapshot(val pilot: String?, val waiting: List<String>)

class TurnManager(turnDurationMillis: Long = 60_000) {

    // Este cerrojo deja que una sola tarea compruebe o cambie la cola a la vez.
    private val mutex = Mutex()
    private val waitingQueue = ArrayDeque<String>()
    private val turnDurationNanos = TimeUnit.MILLISECONDS.toNanos(turnDurationMillis)

    private val _activeTurn = MutableStateFlow<String?>(null)
    val activeTurn = _activeTurn.asStateFlow()

    private val activeUser: String?
        get() = _activeTurn.value

    private var turnStartedAt = 0L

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

    suspend fun executeIfActive(userId: String, action: () -> String): String? = mutex.withLock {
        expireLocked()
        if (activeUser == userId) action() else null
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
        if (activeUser != null &&
            System.nanoTime() - turnStartedAt >= turnDurationNanos
        ) {
            grantTurnLocked(waitingQueue.removeFirstOrNull())
        }
    }

    private fun grantTurnLocked(userId: String?) {
        turnStartedAt = System.nanoTime()
        _activeTurn.value = userId
    }

}
