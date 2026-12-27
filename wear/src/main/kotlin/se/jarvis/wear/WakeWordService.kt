package se.jarvis.wear

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Bundle
import android.os.IBinder
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Listens for "Okay Jarvis" in the background. When it hears it, the watch buzzes, listens for
 * the question, asks the phone, reads the answer aloud and shows it as a notification, then
 * goes back to listening for the wake word.
 *
 * Runs as a microphone foreground service with an ongoing notification. Android only lets it
 * start while the app is open, so after a restart the user opens J.A.R.V.I.S once.
 */
class WakeWordService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var listenJob: Job? = null
    private var recognizer: SpeechRecognizer? = null
    private val handler = Handler(Looper.getMainLooper())
    private lateinit var answerer: Answerer
    private lateinit var speaker: Speaker

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        answerer = Answerer(this)
        speaker = Speaker(this)
        createChannels()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP ||
            ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED
        ) {
            stopSelf()
            return START_NOT_STICKY
        }
        ServiceCompat.startForeground(
            this,
            ONGOING_ID,
            ongoingNotification("Lyssnar efter \"Okay Jarvis\""),
            ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE,
        )
        if (listenJob?.isActive != true) startWakeWordLoop()
        return START_STICKY
    }

    override fun onDestroy() {
        scope.cancel()
        recognizer?.destroy()
        speaker.shutdown()
        super.onDestroy()
    }

    @SuppressLint("MissingPermission") // Checked in onStartCommand.
    private fun startWakeWordLoop() {
        // Only ever one listening loop, or two detections race for the microphone.
        listenJob?.cancel()
        listenJob = scope.launch {
            val detected = try {
                withContext(Dispatchers.Default) { listenForWakeWord() }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                // Never let the wake word take the app down: switch it off and say so.
                Log.e(TAG, "Wake word could not run", e)
                giveUp()
                return@launch
            }
            if (detected) onWakeWord()
        }
    }

    private fun giveUp() {
        WakeWordSettings.setEnabled(this, false)
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) {
            getSystemService(NotificationManager::class.java).notify(
                ANSWER_ID,
                NotificationCompat.Builder(this, ANSWER_CHANNEL)
                    .setSmallIcon(android.R.drawable.ic_btn_speak_now)
                    .setContentTitle("J.A.R.V.I.S")
                    .setContentText("\"Okay Jarvis\" kunde inte starta och har stängts av.")
                    .build(),
            )
        }
        stopSelf()
    }

    /** Blocks until the wake word is heard (true) or the job is cancelled (false). */
    @SuppressLint("MissingPermission")
    private suspend fun listenForWakeWord(): Boolean = withContext(Dispatchers.Default) {
        val models = mutableListOf<LiteRtModel>()
        try {
            models += LiteRtModel(this@WakeWordService, "wakeword/melspectrogram.tflite", outputSize = 8 * WakeWordPipeline.MEL_BINS)
            models += LiteRtModel(this@WakeWordService, "wakeword/embedding_model.tflite", outputSize = WakeWordPipeline.EMBEDDING_DIM)
            models += LiteRtModel(this@WakeWordService, "wakeword/hey_jarvis_v0.1.tflite", outputSize = 1)
        } catch (e: Throwable) {
            models.forEach { it.close() }
            throw e
        }
        val pipeline = WakeWordPipeline(models[0], models[1], models[2])
        val minBuffer = AudioRecord.getMinBufferSize(
            WakeWordPipeline.SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT,
        )
        val record = AudioRecord(
            MediaRecorder.AudioSource.VOICE_RECOGNITION,
            WakeWordPipeline.SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
            maxOf(minBuffer, WakeWordPipeline.CHUNK_SAMPLES * 2 * 4),
        )
        val chunk = ShortArray(WakeWordPipeline.CHUNK_SAMPLES)
        try {
            record.startRecording()
            while (isActive) {
                var filled = 0
                while (filled < chunk.size && isActive) {
                    val read = record.read(chunk, filled, chunk.size - filled)
                    if (read < 0) error("AudioRecord read failed: $read")
                    filled += read
                }
                if (pipeline.process(chunk) >= THRESHOLD) return@withContext true
            }
            false
        } finally {
            if (record.recordingState == AudioRecord.RECORDSTATE_RECORDING) record.stop()
            record.release()
            models.forEach { it.close() }
        }
    }

    private fun onWakeWord() {
        speaker.stop()
        Log.i(TAG, "Wake word heard")
        getSystemService(Vibrator::class.java)?.vibrate(VibrationEffect.createOneShot(80, VibrationEffect.DEFAULT_AMPLITUDE))
        updateOngoing("Jag lyssnar…")
        AnswerBoard.state.value = AskState.Listening
        AnswerBoard.level.value = 0f
        openApp()
        // Answer like the real Jarvis, then listen. Listening starts only after speaking,
        // so the watch does not hear itself.
        speaker.play(R.raw.yes_sir) { listenForQuestion() }
    }

    /** Brings the app to the screen. Android may block this while the app is in the background. */
    private fun openApp() {
        try {
            startActivity(appIntent())
        } catch (e: Exception) {
            Log.w(TAG, "Could not open the app", e)
        }
    }

    private fun appIntent() = Intent(this, MainActivity::class.java)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)

    private fun listenForQuestion(retriesLeft: Int = 1) {
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            fail("Klockan har ingen taligenkänning som appen kan använda.")
            return
        }
        // A fresh recognizer per question. The previous one is destroyed as soon as it finishes:
        // destroying it right before starting the next one disconnects the new one (error 11).
        val sr = SpeechRecognizer.createSpeechRecognizer(this)
        recognizer = sr
        var finished = false
        fun release() {
            finished = true
            handler.post {
                sr.destroy()
                if (recognizer === sr) recognizer = null
            }
        }
        sr.setRecognitionListener(object : RecognitionListener {
            override fun onResults(results: Bundle) {
                if (finished) return
                AnswerBoard.level.value = 0f
                release()
                val question = results.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
                Log.i(TAG, "Heard question: \"$question\"")
                if (question.isNullOrBlank()) fail("Jag hörde ingen fråga.") else answer(question)
            }

            override fun onError(error: Int) {
                if (finished) return
                release()
                Log.w(TAG, "Speech recognition error $error")
                when (error) {
                    SpeechRecognizer.ERROR_SERVER_DISCONNECTED, SpeechRecognizer.ERROR_CLIENT, SpeechRecognizer.ERROR_RECOGNIZER_BUSY ->
                        if (retriesLeft > 0) {
                            handler.postDelayed({ listenForQuestion(retriesLeft - 1) }, 300)
                        } else {
                            fail("Taligenkänningen fungerade inte (fel $error).")
                        }
                    SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> fail("Jag hörde ingen fråga.")
                    SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED, SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE ->
                        fail("Svensk taligenkänning saknas på klockan (fel $error).")
                    SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> fail("Appen får inte använda mikrofonen (fel $error).")
                    else -> fail("Taligenkänningen fungerade inte (fel $error).")
                }
            }

            override fun onReadyForSpeech(params: Bundle?) {
                updateOngoing("Jag lyssnar…")
            }

            override fun onBeginningOfSpeech() {
                Log.i(TAG, "Speech started")
            }

            override fun onRmsChanged(rmsdB: Float) {
                // Roughly -2 dB (silence) to 10 dB (speech).
                AnswerBoard.level.value = ((rmsdB + 2f) / 12f).coerceIn(0f, 1f)
            }
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {}
            override fun onPartialResults(partialResults: Bundle?) {}
            override fun onEvent(eventType: Int, params: Bundle?) {}
        })
        sr.startListening(
            Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "sv-SE")
                .putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, packageName),
        )
    }

    /** Tells the user what went wrong, out loud and as a notification, then listens for the wake word again. */
    private fun fail(message: String) {
        Log.i(TAG, "Telling the user: $message")
        getSystemService(Vibrator::class.java)?.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 60, 80, 60), -1))
        AnswerBoard.state.value = AskState.Answered("Okay Jarvis", message, error = true)
        showAnswer("J.A.R.V.I.S", message)
        speaker.speak(message) { backToWakeWord() }
    }

    private fun answer(question: String) {
        Log.i(TAG, "Asking")
        updateOngoing("Tänker…")
        AnswerBoard.state.value = AskState.Thinking(question)
        scope.launch {
            val response = answerer.ask(question)
            Log.i(TAG, "Answer ready (error=${response.error}): ${response.text}")
            AnswerBoard.state.value = AskState.Answered(question, response.text, response.error, response.draft)
            showAnswer(question, response.text)
            // Listen again only after the answer is spoken, so the watch does not hear itself.
            speaker.speak(response.text) { backToWakeWord() }
        }
    }

    private fun backToWakeWord() {
        updateOngoing("Lyssnar efter \"Okay Jarvis\"")
        startWakeWordLoop()
    }

    private fun showAnswer(question: String, answer: String) {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            Log.w(TAG, "Notifications not allowed; cannot show: $answer")
            return
        }
        val open = PendingIntent.getActivity(this, 2, appIntent(), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val notification = NotificationCompat.Builder(this, ANSWER_CHANNEL)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle(question)
            .setContentText(answer)
            .setStyle(NotificationCompat.BigTextStyle().bigText(answer))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setContentIntent(open)
            // Opens the app on screen when the watch allows it; otherwise it pops up as an alert.
            .setFullScreenIntent(open, true)
            .setAutoCancel(true)
            .build()
        getSystemService(NotificationManager::class.java).notify(ANSWER_ID, notification)
        Log.i(TAG, "Answer shown as notification")
    }

    private fun updateOngoing(text: String) {
        getSystemService(NotificationManager::class.java).notify(ONGOING_ID, ongoingNotification(text))
    }

    private fun ongoingNotification(text: String): Notification {
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val stop = PendingIntent.getService(
            this, 1, Intent(this, WakeWordService::class.java).setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(this, ONGOING_CHANNEL)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle("J.A.R.V.I.S")
            .setContentText(text)
            .setOngoing(true)
            .setSilent(true)
            .setContentIntent(open)
            .addAction(0, "Stäng av", stop)
            .build()
    }

    private fun createChannels() {
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel(ONGOING_CHANNEL, "Lyssnar", NotificationManager.IMPORTANCE_LOW))
        // The old answer channel was too quiet to notice; a channel's importance cannot be raised later.
        manager.deleteNotificationChannel("answers")
        manager.createNotificationChannel(NotificationChannel(ANSWER_CHANNEL, "Svar", NotificationManager.IMPORTANCE_HIGH))
    }

    companion object {
        private const val TAG = "JarvisWakeWord"
        private const val ONGOING_CHANNEL = "listening"
        private const val ANSWER_CHANNEL = "answers_alert"
        private const val ONGOING_ID = 1
        private const val ANSWER_ID = 2
        private const val ACTION_STOP = "se.jarvis.wear.STOP_WAKE_WORD"

        /** openWakeWord's default. Raise it if it triggers by mistake, lower it if it misses you. */
        const val THRESHOLD = 0.5f

        fun start(context: Context) {
            ContextCompat.startForegroundService(context, Intent(context, WakeWordService::class.java))
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, WakeWordService::class.java))
        }
    }
}
