package se.jarvis.core

/** A Claude tool, described without tying it to the SDK (phone) or raw JSON (watch). */
data class ToolSpec(
    val name: String,
    val description: String,
    /** Parameter name to description. All are required strings. */
    val parameters: Map<String, String>,
)

/** The email tools, shared by the phone and by the watch when it asks Claude itself. */
object EmailTools {
    val specs = listOf(
        ToolSpec(
            "find_contact",
            "Sök användarens kontakter efter en mejladress. Använd den när användaren nämner en mottagare vid namn.",
            mapOf("name" to "Namnet, t.ex. \"Anna\" eller \"Anna Svensson\"."),
        ),
        ToolSpec(
            "draft_email",
            "Skriv ett mejl och visa det för användaren. Skickar INTE mejlet. Ersätter ett tidigare utkast, så använd den också för ändringar.",
            mapOf(
                "to" to "Mottagarens mejladress, från find_contact eller som användaren sa den.",
                "name" to "Mottagarens namn som användaren sa det, eller tom sträng.",
                "subject" to "Kort ämnesrad.",
                "body" to "Hela mejltexten, färdig att skicka.",
            ),
        ),
        ToolSpec(
            "send_email",
            "Skicka utkastet som användaren just har fått se. Använd den bara när användaren i sitt senaste meddelande tydligt har sagt ja till att skicka.",
            emptyMap(),
        ),
        ToolSpec("cancel_email", "Kasta utkastet när användaren inte vill skicka det.", emptyMap()),
    )

    fun handles(tool: String): Boolean = specs.any { it.name == tool }

    /** Runs a tool and returns the text for Claude. Throws with an explanation when it fails. */
    fun run(tool: String, desk: EmailDesk, contacts: ContactBook, input: (String) -> String?): String = when (tool) {
        "find_contact" -> {
            val found = contacts.find(input("name").orEmpty()).take(5)
            if (found.isEmpty()) {
                "Ingen träff. Be användaren säga mejladressen."
            } else {
                found.joinToString("\n") { "${it.name}: ${it.address}" }
            }
        }
        "draft_email" -> desk.write(
            name = input("name").orEmpty(),
            to = input("to") ?: error("to saknas"),
            subject = input("subject").orEmpty(),
            body = input("body") ?: error("body saknas"),
        )
        "send_email" -> desk.sendAfterSpokenYes()
        "cancel_email" -> desk.cancel()
        else -> error("Okänt verktyg: $tool")
    }
}

/** Addresses used before, kept as JSON in [load]/[save]. */
class SavedContacts(private val load: () -> String?, private val save: (String) -> Unit) : ContactBook {
    private val json = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }
    private val serializer = kotlinx.serialization.builtins.ListSerializer(Contact.serializer())

    private fun all(): List<Contact> = load()?.let { runCatching { json.decodeFromString(serializer, it) }.getOrNull() }.orEmpty()

    @Synchronized
    override fun find(name: String): List<Contact> {
        val words = name.lowercase().split(' ').filter { it.isNotBlank() }
        if (words.isEmpty()) return emptyList()
        return all().filter { contact -> words.all { it in contact.name.lowercase() } }
    }

    @Synchronized
    override fun remember(contact: Contact) {
        save(json.encodeToString(serializer, all().filterNot { it.name.equals(contact.name, ignoreCase = true) } + contact))
    }
}
