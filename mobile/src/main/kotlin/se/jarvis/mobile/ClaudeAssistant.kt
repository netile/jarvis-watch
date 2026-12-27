package se.jarvis.mobile

import se.jarvis.core.AssistantPrompt
import se.jarvis.core.ContactBook
import se.jarvis.core.EmailDesk
import se.jarvis.core.EmailTools

import com.anthropic.client.AnthropicClient
import com.anthropic.client.okhttp.AnthropicOkHttpClient
import com.anthropic.core.JsonValue
import com.anthropic.errors.AnthropicIoException
import com.anthropic.errors.AnthropicServiceException
import com.anthropic.errors.PaymentRequiredException
import com.anthropic.errors.RateLimitException
import com.anthropic.errors.UnauthorizedException
import com.anthropic.models.beta.AnthropicBeta
import com.anthropic.models.beta.messages.BetaContentBlockParam
import com.anthropic.models.beta.messages.BetaMessage
import com.anthropic.models.beta.messages.BetaMessageParam
import com.anthropic.models.beta.messages.BetaOutputConfig
import com.anthropic.models.beta.messages.BetaStopReason
import com.anthropic.models.beta.messages.BetaTool
import com.anthropic.models.beta.messages.BetaToolResultBlockParam
import com.anthropic.models.beta.messages.BetaToolUseBlock
import com.anthropic.models.beta.messages.MessageCreateParams
import java.time.Clock
import java.time.Duration
import java.time.Instant

/** What Claude can do on the phone besides answering. Reminders live on the phone. */
interface AssistantActions {
    /** Returns a short result for Claude, such as the reminder's id and time. */
    fun createReminder(text: String, dueAt: String): String
    fun listReminders(): String
    fun cancelReminder(id: Long): String
}

/**
 * Answers questions with Claude. On the phone, [actions] lets Claude create and manage
 * reminders; on the watch without the phone it is null and Claude only answers.
 *
 * Keeps a short conversation so follow-up questions work, and forgets it after [idleTimeout]
 * without a question. History is only ever appended to, which keeps Claude's earlier
 * reasoning valid across turns.
 */
class ClaudeAssistant(
    apiKey: String,
    private val actions: AssistantActions?,
    private val desk: EmailDesk,
    private val contacts: ContactBook,
    private val model: String = DEFAULT_MODEL,
    private val idleTimeout: Duration = Duration.ofMinutes(5),
    private val clock: Clock = Clock.systemDefaultZone(),
    private val client: AnthropicClient = AnthropicOkHttpClient.builder().apiKey(apiKey).build(),
) {
    private val history = mutableListOf<BetaMessageParam>()
    private var lastAsked: Instant = Instant.EPOCH

    @Synchronized
    fun reset() {
        history.clear()
    }

    /** Blocking network call: run it off the main thread. */
    @Synchronized
    fun ask(question: String): String {
        val now = clock.instant()
        if (Duration.between(lastAsked, now) > idleTimeout) history.clear()
        lastAsked = now
        desk.beginTurn()
        val sender = desk.senderAddress()

        // Work on a copy so a failed turn leaves no half-finished exchange in the history.
        val turn = history.toMutableList()
        turn.add(BetaMessageParam.ofUser(question))

        repeat(MAX_TOOL_ROUNDS) {
            val response = try {
                client.beta().messages().create(params(turn, now, sender))
            } catch (e: UnauthorizedException) {
                return desk.afterFailure("API-nyckeln fungerar inte. Kontrollera att den är rätt inlagd.")
            } catch (e: PaymentRequiredException) {
                return desk.afterFailure("Kontot saknar krediter. Fyll på i Claude Console.")
            } catch (e: RateLimitException) {
                return desk.afterFailure("För många frågor just nu. Försök igen om en stund.")
            } catch (e: AnthropicServiceException) {
                return desk.afterFailure("Claude svarade med ett fel (${e.statusCode()}). Försök igen.")
            } catch (e: AnthropicIoException) {
                return desk.afterFailure("Ingen anslutning till Claude. Kontrollera internetanslutningen.")
            }

            if (response.stopReason().orElse(null) == BetaStopReason.REFUSAL) {
                return desk.afterFailure("Det kan jag tyvärr inte svara på.")
            }

            turn.add(response.toParam())
            val calls = response.content().mapNotNull { it.toolUse().orElse(null) }
            if (calls.isNotEmpty() && response.stopReason().orElse(null) != BetaStopReason.TOOL_USE) {
                return desk.afterFailure("Svaret blev för långt. Försök igen.")
            }
            if (calls.isEmpty()) {
                history.clear()
                history.addAll(turn)
                return textOf(response).ifEmpty { "Klart." }
            }
            turn.add(BetaMessageParam.ofUserOfContentBlockParams(calls.map(::runTool)))
        }
        return desk.afterFailure("Det tog för många steg. Försök formulera om.")
    }

    private fun params(messages: List<BetaMessageParam>, now: Instant, sender: String?) = MessageCreateParams.builder()
        .model(model)
        .maxTokens(4000L)
        .system(systemPrompt(now, sender))
        .outputConfig(BetaOutputConfig.builder().effort(BetaOutputConfig.Effort.LOW).build())
        // If Claude Opus 5.5 declines, the API retries on a suitable model instead of failing.
        .fallbacksDefault()
        .addBeta(AnthropicBeta.SERVER_SIDE_FALLBACK_2026_07_01)
        .apply {
            if (actions != null) {
                addTool(CREATE_REMINDER)
                addTool(LIST_REMINDERS)
                addTool(CANCEL_REMINDER)
            }
            if (sender != null) EMAIL_TOOLS.forEach { addTool(it) }
        }
        .messages(messages)
        .build()

    private fun runTool(call: BetaToolUseBlock): BetaContentBlockParam {
        val input = runCatching { call._input().convert(Map::class.java) ?: emptyMap<String, Any?>() }.getOrDefault(emptyMap<String, Any?>())
        val actions = actions
        val (result, isError) = try {
            when {
                EmailTools.handles(call.name()) -> EmailTools.run(call.name(), desk, contacts) { input[it] as? String } to false
                actions == null -> "Påminnelser kräver telefonen." to true
                else -> when (call.name()) {
                "create_reminder" -> actions.createReminder(
                    text = input["text"] as? String ?: error("text saknas"),
                    dueAt = input["due_at"] as? String ?: error("due_at saknas"),
                ) to false
                "list_reminders" -> actions.listReminders() to false
                "cancel_reminder" -> actions.cancelReminder(
                    (input["id"] as? Number)?.toLong() ?: error("id saknas"),
                ) to false
                    else -> "Okänt verktyg: ${call.name()}" to true
                }
            }
        } catch (e: Exception) {
            "Fel: ${e.message}" to true
        }
        return BetaContentBlockParam.ofToolResult(
            BetaToolResultBlockParam.builder().toolUseId(call.id()).content(result).isError(isError).build(),
        )
    }

    private fun textOf(message: BetaMessage): String =
        message.content().mapNotNull { it.text().orElse(null)?.text() }.joinToString("\n").trim()

    private fun systemPrompt(now: Instant, sender: String?): String =
        AssistantPrompt.build(now, clock.zone, withReminders = actions != null, sender = sender)

    companion object {
        const val DEFAULT_MODEL = AssistantPrompt.MODEL
        private const val MAX_TOOL_ROUNDS = 5

        private fun schema(properties: Map<String, Any>, required: List<String>) = BetaTool.InputSchema.builder()
            .properties(
                BetaTool.InputSchema.Properties.builder()
                    .apply { properties.forEach { (name, spec) -> putAdditionalProperty(name, JsonValue.from(spec)) } }
                    .build(),
            )
            .required(required)
            .putAdditionalProperty("additionalProperties", JsonValue.from(false))
            .build()

        private val EMAIL_TOOLS: List<BetaTool> = EmailTools.specs.map { spec ->
            BetaTool.builder()
                .name(spec.name)
                .description(spec.description)
                .inputSchema(schema(spec.parameters.mapValues { mapOf("type" to "string", "description" to it.value) }, spec.parameters.keys.toList()))
                .strict(true)
                .build()
        }

        private val CREATE_REMINDER: BetaTool = BetaTool.builder()
            .name("create_reminder")
            .description("Skapa en påminnelse som larmar på användarens klocka och telefon vid en viss tidpunkt.")
            .inputSchema(
                schema(
                    mapOf(
                        "text" to mapOf("type" to "string", "description" to "Vad användaren ska påminnas om, kort, i andra person (t.ex. \"Ring tandläkaren\")."),
                        "due_at" to mapOf("type" to "string", "description" to "Tidpunkt i ISO 8601 med tidszonsförskjutning, t.ex. 2026-12-19T09:00:00+01:00."),
                    ),
                    listOf("text", "due_at"),
                ),
            )
            .strict(true)
            .build()

        private val LIST_REMINDERS: BetaTool = BetaTool.builder()
            .name("list_reminders")
            .description("Lista användarens kommande påminnelser med id, tid och text.")
            .inputSchema(schema(emptyMap(), emptyList()))
            .strict(true)
            .build()

        private val CANCEL_REMINDER: BetaTool = BetaTool.builder()
            .name("cancel_reminder")
            .description("Ta bort en kommande påminnelse. Hämta id med list_reminders först.")
            .inputSchema(schema(mapOf("id" to mapOf("type" to "integer")), listOf("id")))
            .strict(true)
            .build()
    }
}
