package se.jarvis.mobile

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.ContactsContract.CommonDataKinds.Email
import se.jarvis.core.Contact
import se.jarvis.core.ContactBook
import se.jarvis.core.EmailAccount
import se.jarvis.core.EmailAddress
import se.jarvis.core.EmailDesk
import se.jarvis.core.SavedContacts
import se.jarvis.core.SmtpClient

/** The phone's email account, contacts and the draft waiting to be sent. */
object PhoneEmail {
    private var desk: EmailDesk? = null
    private var contacts: ContactBook? = null

    @Synchronized
    fun desk(context: Context): EmailDesk {
        val app = context.applicationContext
        return desk ?: EmailDesk(account = { account(app) }, contacts = contacts(app)).also { desk = it }
    }

    @Synchronized
    fun contacts(context: Context): ContactBook =
        contacts ?: PhoneContacts(context.applicationContext).also { contacts = it }

    fun account(context: Context): EmailAccount? = runCatching { store(context).get()?.let(EmailAccount::decode) }.getOrNull()

    /** Signs in to check the account and saves it if that works. Returns what went wrong, or null. Blocking. */
    fun saveAccount(context: Context, address: String, password: String, host: String, port: Int?, name: String): String? = try {
        val account = EmailAccount.create(address, password, host, port, name)
        SmtpClient(account).verify()
        store(context).set(EmailAccount.encode(account))
        null
    } catch (e: Exception) {
        e.message ?: "Kontot kunde inte sparas."
    }

    fun clearAccount(context: Context) = store(context).clear()

    private fun store(context: Context) = ApiKeyStore(context.applicationContext, "email_account")
}

/** Addresses used before, then the phone's own contacts if the user has allowed it. */
private class PhoneContacts(private val context: Context) : ContactBook {
    private val prefs = context.getSharedPreferences("jarvis_contacts", Context.MODE_PRIVATE)
    private val saved = SavedContacts({ prefs.getString("json", null) }, { prefs.edit().putString("json", it).apply() })

    override fun find(name: String): List<Contact> =
        (saved.find(name) + inPhonebook(name)).distinctBy { it.address.lowercase() }

    override fun remember(contact: Contact) = saved.remember(contact)

    private fun inPhonebook(name: String): List<Contact> {
        if (name.isBlank() || context.checkSelfPermission(Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) return emptyList()
        val found = mutableListOf<Contact>()
        context.contentResolver.query(
            Uri.withAppendedPath(Email.CONTENT_FILTER_URI, Uri.encode(name.trim())),
            arrayOf(Email.DISPLAY_NAME_PRIMARY, Email.ADDRESS),
            null, null, null,
        )?.use { cursor ->
            while (cursor.moveToNext()) {
                val address = cursor.getString(1)?.trim().orEmpty()
                if (EmailAddress.isValid(address)) found += Contact(cursor.getString(0) ?: name, address)
            }
        }
        return found
    }
}
