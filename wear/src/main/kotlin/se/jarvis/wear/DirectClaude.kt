package se.jarvis.wear

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import se.jarvis.core.AssistantPrompt
import se.jarvis.core.ContactBook
import se.jarvis.core.EmailDesk
import se.jarvis.core.EmailTools
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.time.Clock
import java.time.Duration
import java.time.Instant

/**
 * Asks Claude straight from the watch with a plain HTTPS request to the Messages API.
 * The phone uses the Anthropic SDK, but on the watch it would add ~100 MB to the app, and the
 * watch only needs questions, answers and the email tools.
 *
 * Keeps a short conversation for follow-up questions, appending Claude's replies unchanged
 * (thinking blocks included), and forgets it after [idleTimeout].
 */
class DirectClaude(
    private val apiKey: String,
    private val desk: EmailDesk,
    private val contacts: ContactBook,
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

        desk.beginTurn()

        // Work on a copy so a failed turn leaves no half-finished exchange in the history.
        val turn = history.toMutableList()
        turn.add(message("user", buildJsonArray { add(buildJsonObject { put("type", "text"); put("text", question) }) }))
        val sender = desk.senderAddress()

        repeat(MAX_TOOL_ROUNDS) {
            val (status, text) = try {
                post(request(turn, now, sender).toString())
            } catch (e: IOException) {
                return desk.afterFailure("Ingen anslutning till Claude. Är klockan ansluten till wifi?")
            }
            when (status) {
                200 -> Unit
                401, 403 -> return desk.afterFailure("API-nyckeln fungerar inte. Lägg in den på nytt.")
                402 -> return desk.afterFailure("Kontot saknar krediter. Fyll på i Claude Console.")
                429 -> return desk.afterFailure("För många frågor just nu. Försök igen om en stund.")
                else -> return desk.afterFailure("Claude svarade med ett fel ($status). Försök igen.")
            }

            val response = json.parseToJsonElement(text).jsonObject
            val stopReason = response.string("stop_reason")
            if (stopReason == "refusal") return desk.afterFailure("Det kan jag tyvärr inte svara på.")

            val content = response["content"]?.jsonArray ?: JsonArray(emptyList())
            turn.add(message("assistant", content))
            val calls = content.map { it.jsonObject }.filter { it.string("type") == "tool_use" }
            if (calls.isEmpty()) {
                history.clear()
                history.addAll(turn)
                return content.map { it.jsonObject }
                    .filter { it.string("type") == "text" }
                    .mapNotNull { it.string("text") }
                    .joinToString("\n")
                    .trim()
                    .ifEmpty { "Jag har inget svar på det." }
            }
            if (stopReason != "tool_use") return desk.afterFailure("Svaret blev för långt. Försök igen.")
            turn.add(message("user", JsonArray(calls.map(::runTool))))
        }
        return desk.afterFailure("Det tog för många steg. Försök formulera om.")
    }

    private fun request(messages: List<JsonElement>, now: Instant, sender: String?) = buildJsonObject {
        put("model", model)
        put("max_tokens", 4000)
        put("system", AssistantPrompt.build(now, clock.zone, withReminders = false, sender = sender))
        put("output_config", buildJsonObject { put("effort", "low") })
        // If Claude declines, the API retries on a suitable model instead of failing.
        put("fallbacks", "default")
        if (sender != null) put("tools", emailTools)
        put("messages", JsonArray(messages))
    }

    private fun runTool(call: JsonObject): JsonObject {
        val input = call["input"] as? JsonObject ?: JsonObject(emptyMap())
        val result = runCatching { EmailTools.run(call.string("name").orEmpty(), desk, contacts) { input.string(it) } }
        return buildJsonObject {
            put("type", "tool_result")
            put("tool_use_id", call.string("id"))
            put("content", result.getOrElse { "Fel: ${it.message}" })
            put("is_error", result.isFailure)
        }
    }

    private fun JsonObject.string(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull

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

    private companion object {
        const val MAX_TOOL_ROUNDS = 5

        val emailTools = JsonArray(
            EmailTools.specs.map { spec ->
                buildJsonObject {
                    put("name", spec.name)
                    put("description", spec.description)
                    put("strict", true)
                    put("input_schema", buildJsonObject {
                        put("type", "object")
                        put("properties", buildJsonObject {
                            spec.parameters.forEach { (name, description) ->
                                put(name, buildJsonObject { put("type", "string"); put("description", description) })
                            }
                        })
                        put("required", JsonArray(spec.parameters.keys.map(::JsonPrimitive)))
                        put("additionalProperties", false)
                    })
                }
            },
        )
    }
}
