// Prueba el servicio HTTP por red, con un broker sin muestras de telemetría.
package server

import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse.BodyHandlers
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.serialization.json.Json

// Consultamos el servidor igual que lo haría PowerShell y comparamos sus respuestas.
// Usamos un puerto libre elegido por el sistema para no ocupar el puerto fijo de la demo.
/** Abre un puerto de prueba y revisa respuestas HTTP reales, incluido el caso sin muestras. */
class BrokerHttpApiTest {
    @Test
    fun consultaElEstadoInicialYRechazaRutasOMetodosIncorrectos() {
        BrokerHttpApi(0, TurnManager(), CommandHistory(), TelemetryPublisher()).use { api ->
            api.start()
            HttpClient.newHttpClient().use { client ->
                val base = "http://127.0.0.1:${api.port}/api/v1"
                // Probamos el momento anterior a la primera lectura. Queremos ver waiting y sample vacío, incluso con el servidor en marcha.
                val waiting = client.send(
                    HttpRequest.newBuilder(URI("$base/telemetry")).GET().build(),
                    BodyHandlers.ofString()
                )
                assertEquals(200, waiting.statusCode())
                assertEquals("application/json", waiting.headers().firstValue("Content-Type").orElseThrow())
                assertEquals(
                    Json.parseToJsonElement("""{"status":"waiting","sample":null}"""),
                    Json.parseToJsonElement(waiting.body())
                )

                // POST se usa aquí a propósito como método equivocado. El servidor debe contestar 405 sin procesar la petición.
                val post = client.send(
                    HttpRequest.newBuilder(URI("$base/queue")).POST(HttpRequest.BodyPublishers.noBody()).build(),
                    BodyHandlers.discarding()
                )
                assertEquals(405, post.statusCode())
                assertEquals("GET", post.headers().firstValue("Allow").orElseThrow())

                val unknown = client.send(
                    HttpRequest.newBuilder(URI("$base/queue/otra")).GET().build(),
                    BodyHandlers.discarding()
                )
                assertEquals(404, unknown.statusCode())
            }
        }
    }
}
