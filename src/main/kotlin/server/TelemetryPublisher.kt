// Recuerda la última muestra y reparte cada muestra nueva a los clientes conectados.
package server

import java.time.Instant
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow

// Una muestra es un pequeño grupo de lecturas tomadas juntas. Aquí guardamos
// la batería en porcentaje y la altura en centímetros.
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

/**
 * Entrada: una muestra válida. Salida: el aviso que reciben los clientes y la copia
 * que puede leer la consulta HTTP. Si la muestra envejece, conservamos los datos
 * pero su estado cambia a caducado para que no se confundan con una lectura reciente.
 */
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

    // SharedFlow reparte las muestras a varios oyentes. Mostramos samples para que
    // los clientes se suscriban, y reservamos _samples para quien publica los datos.
    val samples = _samples.asSharedFlow()

    // El servidor que escucha las muestras y el que contesta consultas pueden usar hilos distintos.
    // Volatile hace que ambos puedan ver la referencia más reciente guardada en latest.
    @Volatile
    private var latest: ReceivedSample? = null

    @Synchronized
    fun publish(sample: TelemetrySample) {
        // La hora UTC sirve para mostrar cuándo llegó. El contador mide cuánto ha pasado.
        latest = ReceivedSample(sample, Instant.now(), System.nanoTime())
        _samples.tryEmit(sample)
    }

    fun status(maxAgeMillis: Long = 5_000): TelemetryStatus = snapshot(maxAgeMillis).status

    // Devolvemos el estado junto con la última lectura que lo acompaña. Si esa lectura
    // caducó, se conserva para poder saber qué llegó antes de perder la señal.
    fun snapshot(maxAgeMillis: Long = 5_000): TelemetrySnapshot {
        val received = latest ?: return TelemetrySnapshot(TelemetryStatus.WAITING, null, null)
        // Restamos dos lecturas del mismo contador para medir el tiempo transcurrido.
        // Eso sigue funcionando si Windows cambia la hora del reloj.
        val age = System.nanoTime() - received.receivedAtNanos
        val status = if (age >= TimeUnit.MILLISECONDS.toNanos(maxAgeMillis)) {
            TelemetryStatus.STALE
        } else {
            TelemetryStatus.ACTIVE
        }
        return TelemetrySnapshot(status, received.sample, received.receivedAt, received.receivedAtNanos)
    }
}
