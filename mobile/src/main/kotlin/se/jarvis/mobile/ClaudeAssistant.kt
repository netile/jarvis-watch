package se.jarvis.mobile

import com.anthropic.client.AnthropicClient
import com.anthropic.client.okhttp.AnthropicOkHttpClient
import com.anthropic.errors.AnthropicServiceException
import com.anthropic.errors.UnauthorizedException
import com.anthropic.errors.PaymentRequiredException
import com.anthropic.errors.RateLimitException
import com.anthropic.errors.AnthropicIoException
import com.anthropic.models.beta.AnthropicBeta
import com.anthropic.models.beta.messages.BetaMessageParam
import com.anthropic.models.beta.messages.BetaOutputConfig
import com.anthropic.models.beta.messages.BetaStopReason
import com.anthropic.models.beta.messages.MessageCreateParams
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Answers questions from the watch with Claude.
 *
 * Keeps a short conversation so follow-up questions work, and forgets it after [idleTimeout]
 * without a question. History is only ever appended to, which keeps Claude's earlier
 * reasoning valid across turns.
 */
class ClaudeAssistant(
    apiKey: String,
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

        val params = MessageCreateParams.builder()
            .model(model)
            .maxTokens(4000L)
            .system(systemPrompt(now))
            .outputConfig(BetaOutputConfig.builder().effort(BetaOutputConfig.Effort.LOW).build())
            // If Claude Opus 5.5 declines, the API retries on a suitable model instead of failing.
            .fallbacksDefault()
            .addBeta(AnthropicBeta.SERVER_SIDE_FALLBACK_2026_07_01)
            .messages(history + BetaMessageParam.ofUser(question))
            .build()

        val response = try {
            client.beta().messages().create(params)
        } catch (e: UnauthorizedException) {
            return "API-nyckeln fungerar inte. Kontrollera den i telefonappen."
        } catch (e: PaymentRequiredException) {
            return "Kontot saknar krediter. Fyll på i Claude Console."
        } catch (e: RateLimitException) {
            return "För många frågor just nu. Försök igen om en stund."
        } catch (e: AnthropicServiceException) {
            return "Claude svarade med ett fel (${e.statusCode()}). Försök igen."
        } catch (e: AnthropicIoException) {
            return "Ingen anslutning till Claude. Kontrollera telefonens internet."
        }

        if (response.stopReason().orElse(null) == BetaStopReason.REFUSAL) {
            return "Det kan jag tyvärr inte svara på."
        }

        val answer = response.content()
            .mapNotNull { block -> block.text().orElse(null)?.text() }
            .joinToString("\n")
            .trim()

        history.add(BetaMessageParam.ofUser(question))
        history.add(response.toParam())
        return answer.ifEmpty { "Jag fick inget svar. Försök igen." }
    }

    private fun systemPrompt(now: Instant): String {
        val date = DateTimeFormatter.ofPattern("EEEE d MMMM yyyy, HH:mm", Locale.forLanguageTag("sv-SE"))
            .withZone(ZoneId.systemDefault())
            .format(now)
        return """
            Du är J.A.R.V.I.S, en personlig röstassistent som svarar via en smartklocka.
            Svaren läses upp och visas på en liten rund skärm, så:
            - Svara på svenska om inte användaren talar ett annat språk.
            - Håll svaren korta: oftast en till tre meningar. Ge mer bara om användaren ber om det.
            - Skriv vanlig text utan markdown, listor, rubriker eller emoji.
            - Frågan kommer från taligenkänning och kan innehålla felhörda ord; tolka den rimligt.
            Nu är det $date (användarens lokala tid).
        """.trimIndent()
    }

    companion object {
        const val DEFAULT_MODEL = "claude-opus-5-5"
    }
}
