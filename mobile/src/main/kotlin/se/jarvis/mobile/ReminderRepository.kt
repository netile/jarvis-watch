package se.jarvis.mobile

import se.jarvis.core.AssistantActions
import se.jarvis.core.ClaudeAssistant

import android.content.Context
import android.util.Log
import com.google.android.gms.wearable.PutDataMapRequest
import com.google.android.gms.wearable.Wearable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import se.jarvis.core.Reminder
import se.jarvis.core.ReminderWire
import java.time.Instant
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.util.Locale

/**
 * Keeps reminders on the phone, schedules their alarms, and mirrors the list to the watch.
 * Everything goes through here so the stored list, the alarms and the watch stay in step.
 */
class ReminderRepository private constructor(private val context: Context) {
    private val prefs = context.getSharedPreferences("jarvis_reminders", Context.MODE_PRIVATE)
    private val alarms = ReminderAlarms(context)
    private val _reminders = MutableStateFlow(load())
    val reminders: StateFlow<List<Reminder>> = _reminders

    fun upcoming(): List<Reminder> = _reminders.value.filter { !it.done }.sortedBy { it.dueAt }

    fun get(id: Long): Reminder? = _reminders.value.firstOrNull { it.id == id }

    @Synchronized
    fun add(text: String, dueAt: Instant): Reminder {
        val reminder = Reminder(id = nextId(), text = text.trim(), dueAt = dueAt.toEpochMilli())
        save(_reminders.value + reminder)
        alarms.schedule(reminder)
        return reminder
    }

    @Synchronized
    fun markDone(id: Long) {
        alarms.cancel(id)
        save(_reminders.value.map { if (it.id == id) it.copy(done = true) else it })
    }

    @Synchronized
    fun remove(id: Long): Boolean {
        val before = _reminders.value
        if (before.none { it.id == id }) return false
        alarms.cancel(id)
        save(before.filterNot { it.id == id })
        return true
    }

    /** After a reboot alarms are gone: schedule the upcoming ones again. */
    fun rescheduleAll() {
        upcoming().forEach(alarms::schedule)
        syncToWatch(_reminders.value)
    }

    private fun nextId(): Long = (_reminders.value.maxOfOrNull { it.id } ?: 0L) + 1

    private fun load(): List<Reminder> =
        prefs.getString(KEY, null)?.let { runCatching { ReminderWire.decode(it) }.getOrNull() } ?: emptyList()

    private fun save(list: List<Reminder>) {
        // Keep done reminders for a week so "what did I have today" still works, then drop them.
        val cutoff = System.currentTimeMillis() - 7L * 24 * 60 * 60 * 1000
        val kept = list.filter { !it.done || it.dueAt > cutoff }
        prefs.edit().putString(KEY, ReminderWire.encode(kept)).apply()
        _reminders.value = kept
        syncToWatch(kept)
    }

    private fun syncToWatch(list: List<Reminder>) {
        val request = PutDataMapRequest.create(ReminderWire.PATH).apply {
            dataMap.putString(ReminderWire.KEY_JSON, ReminderWire.encode(list.filter { !it.done }))
            dataMap.putLong("updated", System.currentTimeMillis())
        }.asPutDataRequest().setUrgent()
        Wearable.getDataClient(context).putDataItem(request)
            .addOnFailureListener { Log.w("JarvisReminders", "Could not sync reminders to watch", it) }
    }

    /** What Claude can do with reminders. */
    fun actions(zone: ZoneId = ZoneId.systemDefault()): AssistantActions = object : AssistantActions {
        private val spoken = DateTimeFormatter.ofPattern("EEEE d MMMM 'kl.' HH:mm", Locale.forLanguageTag("sv-SE")).withZone(zone)

        override fun createReminder(text: String, dueAt: String): String {
            val instant = parseTime(dueAt, zone)
            require(instant.isAfter(Instant.now())) { "Tiden $dueAt har redan passerat." }
            val reminder = add(text, instant)
            return "Skapad: id ${reminder.id}, ${spoken.format(instant)}, \"${reminder.text}\"."
        }

        override fun listReminders(): String {
            val list = upcoming()
            if (list.isEmpty()) return "Inga kommande påminnelser."
            return list.joinToString("\n") { "id ${it.id}: ${spoken.format(Instant.ofEpochMilli(it.dueAt))}: ${it.text}" }
        }

        override fun cancelReminder(id: Long): String =
            if (remove(id)) "Påminnelse $id borttagen." else "Ingen påminnelse med id $id."
    }

    companion object {
        private const val KEY = "list"

        @Volatile private var instance: ReminderRepository? = null

        fun get(context: Context): ReminderRepository =
            instance ?: synchronized(this) {
                instance ?: ReminderRepository(context.applicationContext).also { instance = it }
            }

        internal fun parseTime(value: String, zone: ZoneId): Instant = try {
            OffsetDateTime.parse(value).toInstant()
        } catch (e: DateTimeParseException) {
            LocalDateTime.parse(value).atZone(zone).toInstant()
        }
    }
}
