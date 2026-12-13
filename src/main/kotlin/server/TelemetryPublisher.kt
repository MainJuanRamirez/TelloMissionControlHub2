package server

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

class TelemetryPublisher {

    private val _samples = MutableSharedFlow<TelemetrySample>(
        replay = 1,
        onBufferOverflow = BufferOverflow.DROP_OLDEST
    )

    val samples = _samples.asSharedFlow()

    @Volatile
    private var lastSampleAtNanos: Long? = null

    fun publish(sample: TelemetrySample) {
        lastSampleAtNanos = System.nanoTime()
        _samples.tryEmit(sample)
    }

    fun status(maxAgeMillis: Long = 5_000): TelemetryStatus {
        val lastSample = lastSampleAtNanos ?: return TelemetryStatus.WAITING
        val age = System.nanoTime() - lastSample

        return if (age >= TimeUnit.MILLISECONDS.toNanos(maxAgeMillis)) {
            TelemetryStatus.STALE
        } else {
            TelemetryStatus.ACTIVE
        }
    }
}