package se.jarvis.mobile

import android.util.Log
import com.google.android.gms.tasks.Tasks
import com.google.android.gms.wearable.MessageEvent
import com.google.android.gms.wearable.Wearable
import com.google.android.gms.wearable.WearableListenerService
import se.jarvis.core.AskResponse
import se.jarvis.core.Paths
import se.jarvis.core.Wire

/** Answers questions sent from the watch. Callbacks run on a background thread. */
class PhoneListenerService : WearableListenerService() {

    override fun onMessageReceived(event: MessageEvent) {
        when (event.path) {
            Paths.ASK -> answer(event)
            Paths.RESET -> Assistant.get(this)?.reset()
        }
    }

    private fun answer(event: MessageEvent) {
        val request = runCatching { Wire.decodeRequest(event.data) }.getOrElse {
            Log.w(TAG, "Bad request from watch", it)
            return
        }
        val assistant = Assistant.get(this)
        val response = if (assistant == null) {
            AskResponse(request.id, "Lägg in din API-nyckel i J.A.R.V.I.S-appen på telefonen.", error = true)
        } else {
            AskResponse(request.id, assistant.ask(request.text))
        }
        runCatching {
            Tasks.await(Wearable.getMessageClient(this).sendMessage(event.sourceNodeId, Paths.ANSWER, Wire.encode(response)))
        }.onFailure { Log.w(TAG, "Could not send answer to watch", it) }
    }

    private companion object {
        const val TAG = "JarvisPhone"
    }
}
