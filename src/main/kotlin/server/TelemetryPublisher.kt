// Recuerda la última muestra y reparte cada muestra nueva a los clientes conectados.
package server

import java.time.Instant
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow

data class TelemetrySample(
    val batteryPercent: Int,
    val heightCm: Int
)

enum class TelemetryStatus {
    WAITING,
    ACTIVE,
    STALE
}

data class TelemetrySnapshot(
    val status: TelemetryStatus,
    val sample: TelemetrySample?,
    val receivedAt: Instant?
)

class TelemetryPublisher {

    private data class ReceivedSample(
        val sample: TelemetrySample,
        val receivedAt: Instant,
        val receivedAtNanos: Long
    )

    // Un cliente nuevo recibe la última muestra; si se retrasa, puede saltarse las antiguas.
    private val _samples = MutableSharedFlow<TelemetrySample>(
        replay = 1,
        onBufferOverflow = BufferOverflow.DROP_OLDEST
    )

    val samples = _samples.asSharedFlow()

    @Volatile
    private var latest: ReceivedSample? = null

    @Synchronized
    fun publish(sample: TelemetrySample) {
        // La hora UTC sirve para mostrar cuándo llegó. El contador mide cuánto ha pasado.
        latest = ReceivedSample(sample, Instant.now(), System.nanoTime())
        _samples.tryEmit(sample)
    }

    fun status(maxAgeMillis: Long = 5_000): TelemetryStatus = snapshot(maxAgeMillis).status

    fun snapshot(maxAgeMillis: Long = 5_000): TelemetrySnapshot {
        val received = latest ?: return TelemetrySnapshot(TelemetryStatus.WAITING, null, null)
        val age = System.nanoTime() - received.receivedAtNanos
        val status = if (age >= TimeUnit.MILLISECONDS.toNanos(maxAgeMillis)) {
            TelemetryStatus.STALE
        } else {
            TelemetryStatus.ACTIVE
        }
        return TelemetrySnapshot(status, received.sample, received.receivedAt)
    }
}
