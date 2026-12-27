package se.jarvis.mobile


import android.content.Context
import se.jarvis.core.AskResponse

/** One shared assistant for the app and the watch listener, so follow-up questions keep context. */
object Assistant {
    private var cached: Pair<String, ClaudeAssistant>? = null

    @Synchronized
    fun get(context: Context): ClaudeAssistant? {
        val key = ApiKeyStore(context.applicationContext).get() ?: return null
        cached?.let { (cachedKey, assistant) -> if (cachedKey == key) return assistant }
        return ClaudeAssistant(apiKey = key, actions = ReminderRepository.get(context).actions(), desk = PhoneEmail.desk(context), contacts = PhoneEmail.contacts(context)).also { cached = key to it }
    }

    /** Asks Claude and includes the email it wrote, if any. Blocking. */
    fun answer(context: Context, id: String, question: String): AskResponse {
        val assistant = get(context)
            ?: return AskResponse(id, "Lägg in din API-nyckel i J.A.R.V.I.S-appen på telefonen.", error = true)
        val text = assistant.ask(question)
        return AskResponse(id, text, draft = PhoneEmail.desk(context).draftToShow())
    }

    @Synchronized
    fun invalidate() {
        cached = null
    }
}
