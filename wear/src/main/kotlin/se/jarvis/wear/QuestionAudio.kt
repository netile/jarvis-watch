package se.jarvis.wear

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.ParcelFileDescriptor
import android.util.Log
import kotlinx.coroutines.isActive
import kotlin.coroutines.coroutineContext
import kotlin.math.sqrt

/**
 * Records the question with the app's own microphone access and streams it into a pipe that the
 * speech recognizer reads (RecognizerIntent.EXTRA_AUDIO_SOURCE). The recognizer then never needs
 * microphone access of its own while the app is in the background.
 *
 * Stops when the user has spoken and then been quiet for [SILENCE_MS], when nobody speaks within
 * [NO_SPEECH_MS], or after [MAX_MS].
 */
object QuestionAudio {
    const val SAMPLE_RATE = 16_000
    private const val CHUNK = 1280 // 80 ms
    private const val SILENCE_MS = 1_200
    private const val NO_SPEECH_MS = 4_000
    private const val MAX_MS = 12_000
    private const val TAG = "JarvisWakeWord"

    /** Returns true if it heard speech. Blocks until done; run it on a background dispatcher. */
    @SuppressLint("MissingPermission") // The service checks RECORD_AUDIO before it starts.
    suspend fun stream(out: ParcelFileDescriptor): Boolean {
        val record = AudioRecord(
            MediaRecorder.AudioSource.VOICE_RECOGNITION,
            SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
            maxOf(AudioRecord.getMinBufferSize(SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT), CHUNK * 2 * 4),
        )
        val samples = ShortArray(CHUNK)
        val bytes = ByteArray(CHUNK * 2)
        var noiseFloor = -1.0
        var heardSpeech = false
        var quietMs = 0
        var elapsedMs = 0
        try {
            ParcelFileDescriptor.AutoCloseOutputStream(out).use { stream ->
                record.startRecording()
                while (coroutineContext.isActive && elapsedMs < MAX_MS) {
                    var filled = 0
                    while (filled < CHUNK) {
                        val read = record.read(samples, filled, CHUNK - filled)
                        if (read < 0) error("AudioRecord read failed: $read")
                        filled += read
                    }
                    for (i in 0 until CHUNK) {
                        bytes[2 * i] = samples[i].toInt().toByte()
                        bytes[2 * i + 1] = (samples[i].toInt() shr 8).toByte()
                    }
                    stream.write(bytes)
                    elapsedMs += 80

                    val level = rms(samples)
                    if (noiseFloor < 0) noiseFloor = level
                    val speaking = level > maxOf(noiseFloor * 3, 400.0)
                    if (!speaking) noiseFloor = noiseFloor * 0.9 + level * 0.1
                    if (speaking) {
                        heardSpeech = true
                        quietMs = 0
                    } else {
                        quietMs += 80
                    }
                    if (heardSpeech && quietMs >= SILENCE_MS) break
                    if (!heardSpeech && elapsedMs >= NO_SPEECH_MS) break
                }
            }
        } catch (e: java.io.IOException) {
            // The recognizer closed its end: it has what it needs.
            Log.i(TAG, "Recognizer stopped reading: ${e.message}")
        } finally {
            if (record.recordingState == AudioRecord.RECORDSTATE_RECORDING) record.stop()
            record.release()
        }
        Log.i(TAG, "Question audio: ${elapsedMs} ms, speech=$heardSpeech")
        return heardSpeech
    }

    private fun rms(samples: ShortArray): Double {
        var sum = 0.0
        for (s in samples) sum += s.toDouble() * s
        return sqrt(sum / samples.size)
    }
}
