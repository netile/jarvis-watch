package se.jarvis.wear

import android.content.Context
import android.net.Uri
import com.google.android.gms.wearable.DataClient
import com.google.android.gms.wearable.DataEvent
import com.google.android.gms.wearable.DataMapItem
import com.google.android.gms.wearable.Wearable
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.tasks.await
import se.jarvis.core.Reminder
import se.jarvis.core.ReminderWire

/** Reads the reminder list the phone app mirrors to the watch, and follows changes to it. */
class WatchReminders(context: Context) {
    private val dataClient = Wearable.getDataClient(context)

    fun updates(): Flow<List<Reminder>> = callbackFlow {
        val listener = DataClient.OnDataChangedListener { events ->
            events.filter { it.type == DataEvent.TYPE_CHANGED && it.dataItem.uri.path == ReminderWire.PATH }
                .forEach { trySend(decode(DataMapItem.fromDataItem(it.dataItem).dataMap.getString(ReminderWire.KEY_JSON))) }
        }
        dataClient.addListener(listener)
        trySend(current())
        awaitClose { dataClient.removeListener(listener) }
    }

    private suspend fun current(): List<Reminder> {
        val items = dataClient.getDataItems(Uri.parse("wear://*${ReminderWire.PATH}")).await()
        return try {
            items.firstOrNull()?.let { decode(DataMapItem.fromDataItem(it).dataMap.getString(ReminderWire.KEY_JSON)) } ?: emptyList()
        } finally {
            items.release()
        }
    }

    private fun decode(json: String?): List<Reminder> =
        json?.let { runCatching { ReminderWire.decode(it) }.getOrNull() }
            ?.filter { !it.done && it.dueAt > System.currentTimeMillis() }
            ?.sortedBy { it.dueAt }
            ?: emptyList()
}
