package se.jarvis.wear

import android.content.Context
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import se.jarvis.core.AskResponse

/**
 * Gets an answer from the phone when it is nearby (it can also make reminders), and otherwise
 * asks Claude straight from the watch over Wi-Fi, if an API key is saved on the watch.
 */
class Answerer(context: Context) {
    private val appContext = context.applicationContext
    private val phone = PhoneLink(appContext)

    suspend fun ask(question: String): AskResponse {
        if (phone.isReachable()) return phone.ask(question)
        val claude = WatchClaude.get(appContext)
            ?: return AskResponse(
                "",
                "Hittar inte telefonen, och ingen API-nyckel finns på klockan.",
                error = true,
            )
        Log.i(TAG, "Phone not reachable; asking Claude from the watch")
        return try {
            AskResponse("", withContext(Dispatchers.IO) { claude.ask(question) })
        } catch (e: Exception) {
            Log.e(TAG, "Asking Claude failed", e)
            AskResponse("", "Kunde inte fråga Claude. Är klockan ansluten till wifi?", error = true)
        }
    }

    private companion object {
        const val TAG = "JarvisWakeWord"
    }
}
