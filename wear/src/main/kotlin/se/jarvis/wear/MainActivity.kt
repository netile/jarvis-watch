package se.jarvis.wear

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.content.Intent
import android.os.Bundle
import android.speech.RecognizerIntent
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // "Okay Jarvis" opens the app to show the answer, also when the screen is off.
        setShowWhenLocked(true)
        setTurnScreenOn(true)
        setContent { WatchApp() }
    }
}

@Composable
private fun WatchApp(viewModel: AskViewModel = viewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val level by viewModel.level.collectAsStateWithLifecycle()
    val reminders by viewModel.reminders.collectAsStateWithLifecycle()
    var showReminders by rememberSaveable { mutableStateOf(false) }
    val context = LocalContext.current
    var wakeWordOn by remember { mutableStateOf(WakeWordSettings.isEnabled(context)) }

    fun setWakeWord(on: Boolean) {
        wakeWordOn = on
        WakeWordSettings.setEnabled(context, on)
        if (on) WakeWordService.start(context) else WakeWordService.stop(context)
    }

    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { granted ->
        setWakeWord(granted[Manifest.permission.RECORD_AUDIO] == true)
    }
    val onWakeWordChange: (Boolean) -> Unit = { on ->
        if (on && ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            permissionLauncher.launch(arrayOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.POST_NOTIFICATIONS))
        } else {
            setWakeWord(on)
        }
    }

    // The service may only start while the app is open: resume it here if it was switched on.
    LaunchedEffect(Unit) {
        if (wakeWordOn && ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            WakeWordService.start(context)
        }
    }

    val speechLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            result.data
                ?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
                ?.firstOrNull()
                ?.let(viewModel::ask)
        }
    }
    val startListening = {
        viewModel.stopSpeaking()
        speechLauncher.launch(
            Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "sv-SE")
                .putExtra(RecognizerIntent.EXTRA_PROMPT, "Vad undrar du?"),
        )
    }

    BackHandler(enabled = showReminders) { showReminders = false }
    WatchTheme {
        if (showReminders) {
            RemindersScreen(reminders = reminders)
        } else {
            AskScreen(
                state = state,
                onAsk = startListening,
                onShowReminders = { showReminders = true },
                wakeWordOn = wakeWordOn,
                onWakeWordChange = onWakeWordChange,
                level = level,
                onAnswerDraft = viewModel::answerDraft,
            )
        }
    }
}
