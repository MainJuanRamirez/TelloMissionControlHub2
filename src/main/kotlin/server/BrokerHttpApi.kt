// Sirve en HTTP de solo consulta lo que el broker sabe de la cola, el historial y la telemetría.
package server

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray

/**
 * Este servidor pequeño responde a tres consultas locales: cola, historial y telemetría.
 * Lee una copia de los datos del broker y la devuelve en formato JSON. Por ejemplo,
 * la consulta de cola muestra quién pilota y quién espera en el mismo momento.
 */
class BrokerHttpApi(
    port: Int,
    private val turnManager: TurnManager,
    private val history: CommandHistory,
    private val telemetry: TelemetryPublisher
) : AutoCloseable {
    // Esta es una puerta aparte para consultar el estado desde PowerShell o el navegador.
    // Quien entra por aquí puede leer datos. Las acciones de los clientes usan otra conexión.
    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", port), 0)

    init {
        // Cada ruta es una dirección de consulta. La conectamos con la función que construye
        // la respuesta. El doble signo :: pasa la función para usarla más tarde, cuando llegue una petición.
        route("/api/v1/queue", ::queueBody)
        route("/api/v1/history", ::historyBody)
        route("/api/v1/telemetry", ::telemetryBody)
    }

    val port: Int get() = server.address.port

    fun start() = server.start()

    override fun close() = server.stop(0)

    private fun route(path: String, body: () -> JsonObject) {
        // HttpServer acepta por prefijo; comprobamos la ruta completa antes de responder.
        server.createContext(path) { exchange ->
            exchange.use {
                when {
                    exchange.requestURI.path != path -> exchange.sendResponseHeaders(404, -1)
                    // GET equivale a «quiero leer». Si este programa recibe otro tipo de petición,
                    // devuelve 405 e indica cuál admite. Aquí no se piden turnos ni se mueve el simulador.
                    exchange.requestMethod != "GET" -> {
                        exchange.responseHeaders.set("Allow", "GET")
                        exchange.sendResponseHeaders(405, -1)
                    }
                    else -> {
                        // El cuerpo es el texto que verá quien consulta. Si la lectura sale bien usamos 200.
                        // Si el servidor falla al prepararlo, responde 500 con una explicación breve.
                        val response = try {
                            200 to body()
                        } catch (e: Exception) {
                            System.err.println("Error HTTP al consultar $path: ${e.message}")
                            500 to buildJsonObject {
                                put("code", "INTERNAL_ERROR")
                                put("message", "No se pudo consultar el estado del broker.")
                            }
                        }
                        exchange.sendJson(response.first, response.second)
                    }
                }
            }
        }
    }

    private fun HttpExchange.sendJson(status: Int, body: JsonObject) {
        // JSON es texto con nombres y valores. Lo convertimos a bytes para indicar
        // el tamaño exacto que tiene que leer quien recibe la respuesta.
        val bytes = body.toString().toByteArray(Charsets.UTF_8)
        responseHeaders.set("Content-Type", "application/json")
        sendResponseHeaders(status, bytes.size.toLong())
        responseBody.use { it.write(bytes) }
    }

    private fun queueBody(): JsonObject {
        // Pedimos la cola y el titular juntos, para que ambos datos sean del mismo momento.
        val state = runBlocking { turnManager.snapshot() }
        return buildJsonObject {
            put("pilot", state.pilot?.let(::JsonPrimitive) ?: JsonNull)
            putJsonArray("waiting") { state.waiting.forEach { add(it) } }
        }
    }

    private fun historyBody(): JsonObject = buildJsonObject {
        putJsonArray("entries") {
            history.snapshot().forEach { entry ->
                add(buildJsonObject {
                    put("id", entry.id)
                    put("clientId", entry.clientId)
                    put("command", entry.command)
                    put("executedAt", entry.executedAt.toString())
                })
            }
        }
    }

    private fun telemetryBody(): JsonObject {
        val state = telemetry.snapshot()
        return buildJsonObject {
            put("status", state.status.name.lowercase())
            // Puede que todavía no haya llegado ninguna muestra. En ese caso enviamos null en el campo sample
            // para distinguir la falta de datos de una altura o batería que realmente valga cero.
            val sample = state.sample
            put("sample", if (sample == null) JsonNull else buildJsonObject {
                put("receivedAt", checkNotNull(state.receivedAt).toString())
                put("batteryPercent", sample.batteryPercent)
                put("heightCm", sample.heightCm)
                put("temperatureCelsius", sample.temperatureCelsius?.let { temperature ->
                    buildJsonObject {
                        put("low", temperature.low)
                        put("high", temperature.high)
                    }
                } ?: JsonNull)
                put("velocityMps", sample.velocityMps?.let { velocity ->
                    buildJsonObject {
                        put("x", velocity.x)
                        put("y", velocity.y)
                        put("z", velocity.z)
                    }
                } ?: JsonNull)
            })
        }
    }
}
