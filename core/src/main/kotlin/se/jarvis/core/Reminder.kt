package se.jarvis.core

import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

@Serializable
data class Reminder(
    val id: Long,
    val text: String,
    /** When it fires, in epoch milliseconds. */
    val dueAt: Long,
    val done: Boolean = false,
)

object ReminderWire {
    /** Data Layer path the phone writes the reminder list to, for the watch to read. */
    const val PATH = "/jarvis/reminders"
    const val KEY_JSON = "json"

    private val json = Json { ignoreUnknownKeys = true }
    private val listSerializer = ListSerializer(Reminder.serializer())

    fun encode(reminders: List<Reminder>): String = json.encodeToString(listSerializer, reminders)
    fun decode(text: String): List<Reminder> = json.decodeFromString(listSerializer, text)
}
