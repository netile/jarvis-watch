package se.jarvis.wear

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.AudioFormat
import android.media.AudioTrack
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
    private val appContext = context.applicationContext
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
        tts.setAudioAttributes(VOICE)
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
        Log.i(TAG, "Text-to-speech ready: engine ${tts.defaultEngine}, engines ${tts.engines.map { it.name }}, voice ${tts.voice?.name}, voices ${runCatching { tts.voices?.size }.getOrNull()}")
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

    /**
     * Plays a recorded clip (raw 16-bit mono PCM at 22.05 kHz, such as "Yes, sir?"), then calls
     * [onDone] on the main thread. The clip is played straight to the speaker with AudioTrack,
     * so it needs neither a decoder nor a text-to-speech voice on the watch.
     */
    fun play(resId: Int, onDone: () -> Unit) {
        val audio = appContext.getSystemService(AudioManager::class.java)
        Log.i(TAG, "Playing clip, media volume ${audio.getStreamVolume(AudioManager.STREAM_MUSIC)}/${audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)}")
        Thread {
            try {
                val pcm = appContext.resources.openRawResource(resId).use { it.readBytes() }
                val track = AudioTrack.Builder()
                    .setAudioAttributes(VOICE)
                    .setAudioFormat(
                        AudioFormat.Builder()
                            .setSampleRate(CLIP_RATE)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .build(),
                    )
                    .setTransferMode(AudioTrack.MODE_STATIC)
                    .setBufferSizeInBytes(pcm.size)
                    .build()
                try {
                    track.write(pcm, 0, pcm.size)
                    track.play()
                    // Wait for the clip to finish: samples / rate, plus a little slack.
                    Thread.sleep(pcm.size / 2 * 1000L / CLIP_RATE + 150)
                    track.stop()
                } finally {
                    track.release()
                }
                Log.i(TAG, "Clip played")
            } catch (e: Exception) {
                Log.w(TAG, "Could not play clip", e)
            }
            main.post(onDone)
        }.start()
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
        const val CLIP_RATE = 22_050
        val VOICE: AudioAttributes = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ASSISTANT)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
            .build()
    }
}
