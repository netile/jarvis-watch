package se.jarvis.wear

import android.content.Context
import se.jarvis.core.ClaudeAssistant

/**
 * One Claude conversation on the watch, used when the phone is out of reach. Without the phone
 * there are no reminders, so Claude only answers.
 */
object WatchClaude {
    private var cached: Pair<String, ClaudeAssistant>? = null

    @Synchronized
    fun get(context: Context): ClaudeAssistant? {
        val key = runCatching { ApiKeyStore(context.applicationContext).get() }.getOrNull() ?: return null
        cached?.let { (cachedKey, assistant) -> if (cachedKey == key) return assistant }
        return ClaudeAssistant(apiKey = key, actions = null).also { cached = key to it }
    }

    @Synchronized
    fun invalidate() {
        cached = null
    }
}
