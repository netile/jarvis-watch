package se.jarvis.wear

import android.content.Context
import com.google.android.gms.wearable.CapabilityClient
import com.google.android.gms.wearable.MessageClient
import com.google.android.gms.wearable.Wearable
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeoutOrNull
import se.jarvis.core.AskRequest
import se.jarvis.core.AskResponse
import se.jarvis.core.Paths
import se.jarvis.core.Wire
import java.util.UUID

/** Sends questions to the phone app and waits for its answer. */
class PhoneLink(context: Context) {
    private val capabilityClient = Wearable.getCapabilityClient(context)
    private val messageClient = Wearable.getMessageClient(context)

    suspend fun isReachable(): Boolean = findPhone() != null

    private suspend fun findPhone() = runCatching {
        capabilityClient
            .getCapability(Paths.PHONE_CAPABILITY, CapabilityClient.FILTER_REACHABLE)
            .await()
            .nodes
            .firstOrNull()
    }.getOrNull()

    suspend fun ask(question: String): AskResponse = request(Paths.ASK, question)

    suspend fun answerDraft(id: String, send: Boolean): AskResponse =
        request(if (send) Paths.SEND_EMAIL else Paths.CANCEL_EMAIL, id)

    private suspend fun request(path: String, text: String): AskResponse {
        val phone = findPhone()
            ?: return AskResponse("", "Hittar inte telefonen. Är J.A.R.V.I.S installerad där och i närheten?", error = true)

        val request = AskRequest(id = UUID.randomUUID().toString(), text = text)
        val reply = CompletableDeferred<AskResponse>()
        val listener = MessageClient.OnMessageReceivedListener { event ->
            if (event.path == Paths.ANSWER) {
                runCatching { Wire.decodeResponse(event.data) }
                    .getOrNull()
                    ?.takeIf { it.id == request.id }
                    ?.let { reply.complete(it) }
            }
        }

        messageClient.addListener(listener).await()
        return try {
            messageClient.sendMessage(phone.id, path, Wire.encode(request)).await()
            withTimeoutOrNull(TIMEOUT_MS) { reply.await() }
                ?: AskResponse(
                    request.id,
                    if (path == Paths.SEND_EMAIL) "Inget svar från telefonen. Kolla om mejlet kom iväg innan du skickar igen." else "Inget svar från telefonen. Försök igen.",
                    error = true,
                )
        } catch (e: Exception) {
            AskResponse(request.id, "Kunde inte nå telefonen. Försök igen.", error = true)
        } finally {
            messageClient.removeListener(listener)
        }
    }

    private companion object {
        const val TIMEOUT_MS = 45_000L
    }
}
