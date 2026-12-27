package se.jarvis.wear

import android.content.Context
import se.jarvis.core.ContactBook
import se.jarvis.core.EmailAccount
import se.jarvis.core.EmailDesk
import se.jarvis.core.SavedContacts

/** Email on the watch itself, used when the phone is out of reach. */
object WatchEmail {
    private var desk: EmailDesk? = null
    private var contacts: ContactBook? = null

    @Synchronized
    fun desk(context: Context): EmailDesk {
        val app = context.applicationContext
        return desk ?: EmailDesk(account = { account(app) }, contacts = contacts(app)).also { desk = it }
    }

    @Synchronized
    fun contacts(context: Context): ContactBook = contacts ?: run {
        val prefs = context.applicationContext.getSharedPreferences("jarvis_contacts", Context.MODE_PRIVATE)
        SavedContacts({ prefs.getString("json", null) }, { prefs.edit().putString("json", it).apply() })
    }.also { contacts = it }

    fun account(context: Context): EmailAccount? = runCatching { store(context).get()?.let(EmailAccount::decode) }.getOrNull()

    fun saveAccount(context: Context, account: EmailAccount) = store(context).set(EmailAccount.encode(account))

    fun clearAccount(context: Context) = store(context).clear()

    private fun store(context: Context) = ApiKeyStore(context.applicationContext, "email_account")
}
