package se.jarvis.mobile

import android.content.Context
import se.jarvis.core.ClaudeAssistant

/** One shared assistant for the app and the watch listener, so follow-up questions keep context. */
object Assistant {
    private var cached: Pair<String, ClaudeAssistant>? = null

    @Synchronized
    fun get(context: Context): ClaudeAssistant? {
        val key = ApiKeyStore(context.applicationContext).get() ?: return null
        cached?.let { (cachedKey, assistant) -> if (cachedKey == key) return assistant }
        return ClaudeAssistant(apiKey = key).also { cached = key to it }
    }

    @Synchronized
    fun invalidate() {
        cached = null
    }
}
