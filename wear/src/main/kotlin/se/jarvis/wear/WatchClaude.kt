package se.jarvis.wear

import android.content.Context

/**
 * One Claude conversation on the watch, used when the phone is out of reach. Without the phone
 * there are no reminders, but Claude can answer and send email.
 */
object WatchClaude {
    private var cached: Pair<String, DirectClaude>? = null

    @Synchronized
    fun get(context: Context): DirectClaude? {
        val key = runCatching { ApiKeyStore(context.applicationContext).get() }.getOrNull() ?: return null
        cached?.let { (cachedKey, assistant) -> if (cachedKey == key) return assistant }
        return DirectClaude(apiKey = key, desk = WatchEmail.desk(context), contacts = WatchEmail.contacts(context)).also { cached = key to it }
    }

    @Synchronized
    fun invalidate() {
        cached = null
    }
}
