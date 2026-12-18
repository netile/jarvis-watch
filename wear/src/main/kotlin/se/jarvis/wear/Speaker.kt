package se.jarvis.wear

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import java.util.Locale

/**
 * Reads answers aloud: in Swedish when the watch has a Swedish voice, otherwise in the watch's
 * default voice, so the user always hears something.
 */
class Speaker(context: Context) {
    private val main = Handler(Looper.getMainLooper())
    private var ready = false
    private var pending: Pair<String, () -> Unit>? = null
    private val callbacks = mutableMapOf<String, () -> Unit>()
    private var nextId = 0

    private val tts: TextToSpeech = TextToSpeech(context.applicationContext) { status ->
        main.post { onInit(status) }
    }

    private fun onInit(status: Int) {
        if (status != TextToSpeech.SUCCESS) {
            Log.w(TAG, "Text-to-speech failed to start: $status")
            return
        }
        val swedish = tts.setLanguage(Locale.forLanguageTag("sv-SE"))
        if (swedish == TextToSpeech.LANG_MISSING_DATA || swedish == TextToSpeech.LANG_NOT_SUPPORTED) {
            Log.w(TAG, "No Swedish voice ($swedish); using the default voice")
            tts.setLanguage(Locale.getDefault())
        }
        tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String) {
                Log.i(TAG, "Speaking")
            }
            override fun onDone(utteranceId: String) = finish(utteranceId)

            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String) = finish(utteranceId)
            override fun onError(utteranceId: String, errorCode: Int) {
                Log.w(TAG, "Speaking failed: $errorCode")
                finish(utteranceId)
            }
        })
        Log.i(TAG, "Text-to-speech ready, voice ${tts.voice?.locale}")
        ready = true
        pending?.let { (text, done) -> pending = null; speak(text, done) }
    }

    private fun finish(utteranceId: String) {
        main.post { callbacks.remove(utteranceId)?.invoke() }
    }

    /** Speaks [text], then calls [onDone] on the main thread (also if speaking fails). */
    fun speak(text: String, onDone: () -> Unit = {}) {
        if (!ready) {
            Log.i(TAG, "Text-to-speech not ready yet; waiting")
            pending?.second?.invoke()
            pending = text to onDone
            // If the engine never comes up, do not leave the caller waiting.
            main.postDelayed({ pending?.let { (t, d) -> if (t == text) { pending = null; d() } } }, 3_000)
            return
        }
        val id = "u${nextId++}"
        callbacks[id] = onDone
        if (tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, id) != TextToSpeech.SUCCESS) finish(id)
    }

    fun stop() {
        tts.stop()
        val waiting = callbacks.values.toList()
        callbacks.clear()
        waiting.forEach { it() }
    }

    fun shutdown() {
        callbacks.clear()
        tts.shutdown()
    }

    private companion object {
        const val TAG = "JarvisWakeWord"
    }
}
