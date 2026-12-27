package se.jarvis.core

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.util.UUID

/** An email Claude has written but that is not sent until the user says so. */
@Serializable
data class EmailDraft(
    val id: String,
    /** The recipient as the user said it, e.g. "Anna". May be empty. */
    val name: String,
    val to: String,
    val subject: String,
    val body: String,
)

/** The account emails are sent from. */
@Serializable
data class EmailAccount(
    val address: String,
    val password: String,
    val host: String,
    val port: Int,
    /** Shown to recipients. May be empty. */
    val senderName: String = "",
) {
    companion object {
        private val json = Json { ignoreUnknownKeys = true }

        fun encode(account: EmailAccount): String = json.encodeToString(serializer(), account)
        fun decode(text: String): EmailAccount = json.decodeFromString(serializer(), text)

        /**
         * Checks what the user typed and fills in the server for well-known providers.
         * Throws [IllegalArgumentException] with a message to show when something is missing.
         */
        fun create(address: String, password: String, host: String = "", port: Int? = null, senderName: String = ""): EmailAccount {
            val cleanAddress = address.trim()
            require(EmailAddress.isValid(cleanAddress)) { "Mejladressen ser inte rätt ut." }
            val domain = cleanAddress.substringAfter('@').lowercase()
            val providerName = domain.substringBefore('.')
            require(host.isNotBlank() || providerName !in MICROSOFT) {
                "Outlook och Hotmail tillåter inte att appar skickar med lösenord. Använd en annan adress."
            }
            val known = when {
                domain == "gmail.com" || domain == "googlemail.com" -> "smtp.gmail.com" to 465
                domain == "icloud.com" || domain == "me.com" || domain == "mac.com" -> "smtp.mail.me.com" to 587
                providerName == "yahoo" -> "smtp.mail.yahoo.com" to 465
                else -> null
            }
            val server = host.trim().ifEmpty { known?.first.orEmpty() }
            require(server.isNotEmpty()) { "Fyll i utgående mejlserver (SMTP). Den står hos din mejlleverantör." }
            // Google shows app passwords in groups of four; the spaces are not part of the password.
            val cleanPassword = if (server == "smtp.gmail.com") password.filterNot(Char::isWhitespace) else password.trim()
            require(cleanPassword.isNotEmpty()) { "Lösenordet saknas." }
            val chosenPort = port ?: if (host.isBlank() && known != null) known.second else 465
            require(chosenPort in 1..65535) { "Porten ser inte rätt ut." }
            return EmailAccount(cleanAddress, cleanPassword, server, chosenPort, senderName.trim())
        }

        private val MICROSOFT = setOf("outlook", "hotmail", "live", "msn")
    }
}

object EmailAddress {
    private val pattern = Regex("[A-Za-z0-9.!#$%&'*+/=?^_`{|}~-]+@[A-Za-z0-9](?:[A-Za-z0-9-]*[A-Za-z0-9])?(?:\\.[A-Za-z0-9](?:[A-Za-z0-9-]*[A-Za-z0-9])?)+")

    fun isValid(address: String): Boolean = address.length <= 254 && pattern.matches(address)
}

@Serializable
data class Contact(val name: String, val address: String)

interface ContactBook {
    fun find(name: String): List<Contact>

    /** Remembers an address that was just used, replacing an older one with the same name. */
    fun remember(contact: Contact)
}

/**
 * Holds the one email that is waiting for the user's yes, and sends it.
 *
 * Speech recognition mishears names and addresses, so nothing is sent in the same turn as it
 * was written: the user must first have seen or heard the draft, then press "Skicka" or say so.
 * That rule is enforced here and does not depend on Claude following its instructions.
 */
class EmailDesk(
    private val account: () -> EmailAccount?,
    private val contacts: ContactBook,
    private val clock: Clock = Clock.systemUTC(),
    private val deliver: (EmailAccount, EmailDraft) -> Unit = { from, draft -> SmtpClient(from).send(draft) },
) {
    private var turn = 0
    private var pending: EmailDraft? = null
    private var pendingTurn = 0
    private var pendingSince: Instant = Instant.EPOCH
    private var sentTurn = -1

    /** The sender address, or null while no account is set up. */
    fun senderAddress(): String? = account()?.address

    /** Call when the user asks something new. */
    @Synchronized
    fun beginTurn() {
        turn++
    }

    @Synchronized
    fun write(name: String, to: String, subject: String, body: String): String {
        val address = to.trim()
        require(EmailAddress.isValid(address)) { "Ogiltig mejladress: $address" }
        require(body.isNotBlank()) { "Mejlet saknar text." }
        checkNotNull(account()) { "Ingen avsändaradress är inlagd." }
        pending = EmailDraft(UUID.randomUUID().toString(), name.trim(), address, subject.trim(), body.trim())
        pendingTurn = turn
        pendingSince = clock.instant()
        return "Utkastet visas nu på skärmen men är INTE skickat. Fråga användaren om det ska skickas."
    }

    /** The draft written in this turn, to show with "Skicka" and "Avbryt". */
    @Synchronized
    fun draftToShow(): EmailDraft? = pending?.takeIf { pendingTurn == turn }

    @Synchronized
    fun isPending(id: String): Boolean = pending?.id == id

    /** The user said yes out loud. Only works for a draft from an earlier turn. */
    @Synchronized
    fun sendAfterSpokenYes(): String {
        val draft = checkNotNull(pending) { "Det finns inget mejl som väntar på att skickas." }
        check(pendingTurn < turn) { "Användaren har inte godkänt utkastet än. Fråga först." }
        if (Duration.between(pendingSince, clock.instant()) > SPOKEN_YES_LIMIT) {
            pending = null
            error("Utkastet är för gammalt. Skriv det på nytt och fråga igen.")
        }
        return send(draft)
    }

    /** The user pressed "Skicka" on the draft with this [id]. */
    @Synchronized
    fun sendPressed(id: String): String {
        val draft = pending?.takeIf { it.id == id } ?: error("Mejlet finns inte kvar. Be mig skriva det igen.")
        return send(draft)
    }

    /** Drops the waiting draft; with an [id], only that one. */
    @Synchronized
    fun cancel(id: String? = null): String {
        if (id == null || pending?.id == id) pending = null
        return "Okej, mejlet skickas inte."
    }

    /** Handles "Skicka" ([send]) or "Avbryt" and says how it went. */
    fun answerPress(id: String, send: Boolean, requestId: String = ""): AskResponse =
        runCatching { if (send) sendPressed(id) else cancel(id) }.fold(
            { AskResponse(requestId, it) },
            { AskResponse(requestId, it.message ?: "Mejlet kunde inte skickas.", error = true) },
        )

    /**
     * What to tell the user when Claude's reply never arrived. A draft nobody was told about is
     * dropped, and an email that did go out is reported as sent.
     */
    @Synchronized
    fun afterFailure(message: String): String {
        if (sentTurn == turn) return "Mejlet är skickat."
        if (pendingTurn == turn) pending = null
        return message
    }

    private fun send(draft: EmailDraft): String {
        val from = checkNotNull(account()) { "Ingen avsändaradress är inlagd." }
        try {
            deliver(from, draft)
        } catch (e: MaybeSentException) {
            pending = null // Trying again could send it twice.
            throw e
        }
        pending = null
        sentTurn = turn
        if (draft.name.isNotEmpty()) runCatching { contacts.remember(Contact(draft.name, draft.to)) }
        return "Mejlet till ${draft.name.ifEmpty { draft.to }} är skickat."
    }

    private companion object {
        val SPOKEN_YES_LIMIT: Duration = Duration.ofMinutes(5)
    }
}
