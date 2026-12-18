package se.jarvis.wear

import android.content.Context

/**
 * One Claude conversation on the watch, used when the phone is out of reach. Without the phone
 * there are no reminders, so Claude only answers.
 */
object WatchClaude {
    private var cached: Pair<String, DirectClaude>? = null

    @Synchronized
    fun get(context: Context): DirectClaude? {
        val key = runCatching { ApiKeyStore(context.applicationContext).get() }.getOrNull() ?: return null
        cached?.let { (cachedKey, assistant) -> if (cachedKey == key) return assistant }
        return DirectClaude(apiKey = key).also { cached = key to it }
    }

    @Synchronized
    fun invalidate() {
        cached = null
    }
}
