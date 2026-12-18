package se.jarvis.core

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Claude's instructions, shared by the phone and by the watch when it asks Claude itself. */
object AssistantPrompt {
    const val MODEL = "claude-opus-5-5"

    private val INTRO = """
        Du är J.A.R.V.I.S, en personlig röstassistent som svarar via en smartklocka.
        Svaren läses upp och visas på en liten rund skärm, så:
        - Svara på svenska om inte användaren talar ett annat språk.
        - Håll svaren korta: oftast en till tre meningar. Ge mer bara om användaren ber om det.
        - Skriv vanlig text utan markdown, listor, rubriker eller emoji.
        - Frågan kommer från taligenkänning och kan innehålla felhörda ord; tolka den rimligt.
    """.trimIndent()

    private val REMINDER_GUIDE = """
        Påminnelser: när användaren ber dig påminna om något, använd create_reminder.
        Saknas en tid helt, fråga kort när. "I morgon" utan klockslag betyder 09:00.
        Bekräfta med dag och klockslag, till exempel "Okej, jag påminner dig i morgon kl. 9 om att ringa tandläkaren."
        Använd list_reminders och cancel_reminder när användaren frågar om eller vill ta bort påminnelser.
    """.trimIndent()

    private const val NO_REMINDER_GUIDE =
        "Klockan är just nu inte ansluten till telefonen, så du kan inte skapa eller visa påminnelser. " +
            "Ber användaren om en påminnelse, säg kort att det fungerar när telefonen är i närheten."

    fun build(now: Instant, zone: ZoneId, withReminders: Boolean): String {
        val readable = DateTimeFormatter.ofPattern("EEEE d MMMM yyyy, HH:mm", Locale.forLanguageTag("sv-SE")).withZone(zone).format(now)
        val iso = DateTimeFormatter.ISO_OFFSET_DATE_TIME.withZone(zone).format(now)
        val reminders = if (withReminders) REMINDER_GUIDE else NO_REMINDER_GUIDE
        return "$INTRO\n\n$reminders\n\nNu är det $readable ($iso, tidszon ${zone.id})."
    }
}
