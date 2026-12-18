package se.jarvis.wear

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import se.jarvis.core.AssistantPrompt
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.time.Clock
import java.time.Duration
import java.time.Instant

/**
 * Asks Claude straight from the watch with a plain HTTPS request to the Messages API.
 * The phone uses the Anthropic SDK, but on the watch it would add ~100 MB to the app, and the
 * watch only needs questions and answers (no tools).
 *
 * Keeps a short conversation for follow-up questions, appending Claude's replies unchanged
 * (thinking blocks included), and forgets it after [idleTimeout].
 */
class DirectClaude(
    private val apiKey: String,
    private val baseUrl: String = "https://api.anthropic.com",
    private val model: String = AssistantPrompt.MODEL,
    private val idleTimeout: Duration = Duration.ofMinutes(5),
    private val clock: Clock = Clock.systemDefaultZone(),
) {
    private val json = Json { ignoreUnknownKeys = true }
    private val history = mutableListOf<JsonElement>()
    private var lastAsked: Instant = Instant.EPOCH

    /** Blocking network call: run it off the main thread. */
    @Synchronized
    fun ask(question: String): String {
        val now = clock.instant()
        if (Duration.between(lastAsked, now) > idleTimeout) history.clear()
        lastAsked = now

        val user = message("user", buildJsonArray { add(buildJsonObject { put("type", "text"); put("text", question) }) })
        val body = buildJsonObject {
            put("model", model)
            put("max_tokens", 4000)
            put("system", AssistantPrompt.build(now, clock.zone, withReminders = false))
            put("output_config", buildJsonObject { put("effort", "low") })
            // If Claude declines, the API retries on a suitable model instead of failing.
            put("fallbacks", "default")
            put("messages", JsonArray(history + user))
        }

        val (status, text) = try {
            post(body.toString())
        } catch (e: IOException) {
            return "Ingen anslutning till Claude. Är klockan ansluten till wifi?"
        }
        when (status) {
            200 -> Unit
            401, 403 -> return "API-nyckeln fungerar inte. Lägg in den på nytt."
            402 -> return "Kontot saknar krediter. Fyll på i Claude Console."
            429 -> return "För många frågor just nu. Försök igen om en stund."
            else -> return "Claude svarade med ett fel ($status). Försök igen."
        }

        val response = json.parseToJsonElement(text).jsonObject
        if (response["stop_reason"]?.jsonPrimitive?.contentOrNull == "refusal") {
            return "Det kan jag tyvärr inte svara på."
        }
        val content = response["content"]?.jsonArray ?: JsonArray(emptyList())
        history.add(user)
        history.add(message("assistant", content))
        return content
            .mapNotNull { block ->
                val obj = block.jsonObject
                if (obj["type"]?.jsonPrimitive?.contentOrNull == "text") obj["text"]?.jsonPrimitive?.contentOrNull else null
            }
            .joinToString("\n")
            .trim()
            .ifEmpty { "Jag har inget svar på det." }
    }

    private fun message(role: String, content: JsonArray): JsonObject = buildJsonObject {
        put("role", role)
        put("content", content)
    }

    private fun post(body: String): Pair<Int, String> {
        val connection = URL("$baseUrl/v1/messages").openConnection() as HttpURLConnection
        try {
            connection.requestMethod = "POST"
            connection.connectTimeout = 15_000
            connection.readTimeout = 90_000
            connection.doOutput = true
            connection.setRequestProperty("content-type", "application/json")
            connection.setRequestProperty("x-api-key", apiKey)
            connection.setRequestProperty("anthropic-version", "2023-06-01")
            connection.setRequestProperty("anthropic-beta", "server-side-fallback-2026-07-01")
            connection.outputStream.use { it.write(body.toByteArray()) }
            val status = connection.responseCode
            val stream = if (status in 200..299) connection.inputStream else connection.errorStream
            return status to (stream?.bufferedReader()?.use { it.readText() } ?: "")
        } finally {
            connection.disconnect()
        }
    }
}
