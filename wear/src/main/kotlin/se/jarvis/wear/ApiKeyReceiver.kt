package se.jarvis.wear

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log

/**
 * Saves the Claude API key on the watch, so it can ask Claude itself when the phone is away.
 * Typing a key on the watch is impractical, so it is sent from the computer with adb:
 *
 *   adb shell am broadcast -n se.jarvis.assistant/se.jarvis.wear.ApiKeyReceiver -a se.jarvis.SET_API_KEY --es key sk-ant-...
 *
 * The manifest requires the sender to hold android.permission.DUMP, which adb has and ordinary
 * apps cannot get, so no other app on the watch can change the key.
 */
class ApiKeyReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION) return
        val store = ApiKeyStore(context)
        val key = intent.getStringExtra("key")?.trim()
        if (key.isNullOrEmpty()) {
            store.clear()
            WatchClaude.invalidate()
            resultData = "API-nyckeln är borttagen från klockan."
        } else {
            store.set(key)
            WatchClaude.invalidate()
            resultData = "API-nyckeln är sparad på klockan."
        }
        Log.i("JarvisWakeWord", resultData)
    }

    companion object {
        const val ACTION = "se.jarvis.SET_API_KEY"
    }
}
