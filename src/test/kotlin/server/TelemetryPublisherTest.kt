// Comprueba que dos clientes reciben la misma muestra y que otro puede leerla más tarde.
package server

import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlin.test.Test
import kotlin.test.assertEquals

// Hay dos oyentes esperando y un tercero llega después. Las tres comprobaciones
// muestran qué dato recibe cada cliente sin necesidad de arrancar la aplicación.
/** Suscribe varios oyentes para comprobar que reciben la misma lectura y la última sigue disponible. */
class TelemetryPublisherTest {

    @Test
    fun reparteLaMuestraYLaConservaParaNuevosSuscriptores() = runBlocking {
        // Creamos el publicador dentro de la prueba para partir de un estado vacío. No hay un dron enviando datos.
        val publisher = TelemetryPublisher()
        val sample = TelemetrySample(batteryPercent = 85, heightCm = 0)

        withTimeout(3_000) {
            val clientA = async(start = CoroutineStart.UNDISPATCHED) {
                publisher.samples.first()
            }
            val clientB = async(start = CoroutineStart.UNDISPATCHED) {
                publisher.samples.first()
            }

            publisher.publish(sample)

            assertEquals(sample, clientA.await())
            assertEquals(sample, clientB.await())
            assertEquals(sample, publisher.samples.first())
        }
    }
}
