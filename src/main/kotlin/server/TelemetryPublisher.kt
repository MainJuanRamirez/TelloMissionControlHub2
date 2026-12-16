package server

import java.time.Instant
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow

data class TelemetrySample(
    val batteryPercent: Int,
    val heightCm: Int,
    val temperatureCelsius: Temperature? = null,
    val velocityMps: Velocity? = null
)

data class Temperature(val low: Int, val high: Int)
data class Velocity(val x: Double, val y: Double, val z: Double)

enum class TelemetryStatus {
    WAITING,
    ACTIVE,
    STALE
}

data class TelemetrySnapshot(
    val status: TelemetryStatus,
    val sample: TelemetrySample?,
    val receivedAt: Instant?,
    val receivedAtNanos: Long? = null
)

// Reparto la telemetría a los oyentes y guardo la última lectura para la API.
class TelemetryPublisher {

    private data class ReceivedSample(
        val sample: TelemetrySample,
        val receivedAt: Instant,
        val receivedAtNanos: Long
    )

    // Le doy la última muestra a quien acaba de llegar. Si se queda atrás, puede saltarse muestras viejas.
    private val _samples = MutableSharedFlow<TelemetrySample>(
        replay = 1,
        onBufferOverflow = BufferOverflow.DROP_OLDEST
    )

    val samples = _samples.asSharedFlow()

    @Volatile
    private var latest: ReceivedSample? = null

    @Synchronized
    fun publish(sample: TelemetrySample) {
        latest = ReceivedSample(sample, Instant.now(), System.nanoTime())
        _samples.tryEmit(sample)
    }

    fun status(maxAgeMillis: Long = 5_000): TelemetryStatus = snapshot(maxAgeMillis).status

    fun snapshot(maxAgeMillis: Long = 5_000): TelemetrySnapshot {
        val received = latest ?: return TelemetrySnapshot(TelemetryStatus.WAITING, null, null)
        // Mido el tiempo con un contador para que un cambio en el reloj de Windows no altere la espera.
        val age = System.nanoTime() - received.receivedAtNanos
        val status = if (age >= TimeUnit.MILLISECONDS.toNanos(maxAgeMillis)) {
            TelemetryStatus.STALE
        } else {
            TelemetryStatus.ACTIVE
        }
        return TelemetrySnapshot(status, received.sample, received.receivedAt, received.receivedAtNanos)
    }
}
