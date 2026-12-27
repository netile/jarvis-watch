package se.jarvis.mobile

import android.util.Log
import com.google.android.gms.tasks.Tasks
import com.google.android.gms.wearable.MessageEvent
import com.google.android.gms.wearable.Wearable
import com.google.android.gms.wearable.WearableListenerService
import se.jarvis.core.Paths
import se.jarvis.core.Wire

/** Answers questions sent from the watch. Callbacks run on a background thread. */
class PhoneListenerService : WearableListenerService() {

    override fun onMessageReceived(event: MessageEvent) {
        when (event.path) {
            Paths.ASK, Paths.SEND_EMAIL, Paths.CANCEL_EMAIL -> answer(event)
            Paths.RESET -> Assistant.get(this)?.reset()
        }
    }

    private fun answer(event: MessageEvent) {
        val request = runCatching { Wire.decodeRequest(event.data) }.getOrElse {
            Log.w(TAG, "Bad request from watch", it)
            return
        }
        val response = when (event.path) {
            Paths.SEND_EMAIL -> PhoneEmail.desk(this).answerPress(request.text, send = true, requestId = request.id)
            Paths.CANCEL_EMAIL -> PhoneEmail.desk(this).answerPress(request.text, send = false, requestId = request.id)
            else -> Assistant.answer(this, request.id, request.text)
        }
        runCatching {
            Tasks.await(Wearable.getMessageClient(this).sendMessage(event.sourceNodeId, Paths.ANSWER, Wire.encode(response)))
        }.onFailure { Log.w(TAG, "Could not send answer to watch", it) }
    }

    private companion object {
        const val TAG = "JarvisPhone"
    }
}
