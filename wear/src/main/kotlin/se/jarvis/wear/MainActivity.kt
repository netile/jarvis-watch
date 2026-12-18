package se.jarvis.wear

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.speech.RecognizerIntent
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.wear.compose.foundation.lazy.TransformingLazyColumn
import androidx.wear.compose.foundation.lazy.rememberTransformingLazyColumnState
import androidx.wear.compose.material3.AppScaffold
import androidx.wear.compose.material3.Button
import androidx.wear.compose.material3.CircularProgressIndicator
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.Text

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme {
                AppScaffold {
                    AskScreen()
                }
            }
        }
    }
}

@Composable
private fun AskScreen(viewModel: AskViewModel = viewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val listState = rememberTransformingLazyColumnState()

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

    ScreenScaffold(scrollState = listState) { contentPadding ->
        TransformingLazyColumn(state = listState, contentPadding = contentPadding) {
            when (val s = state) {
                AskState.Idle -> {
                    item { Text("J.A.R.V.I.S", style = MaterialTheme.typography.titleMedium) }
                    item {
                        Button(onClick = startListening, modifier = Modifier.fillMaxWidth()) {
                            Text("Fråga")
                        }
                    }
                }

                is AskState.Thinking -> {
                    item { Text(s.question, textAlign = TextAlign.Center) }
                    item { CircularProgressIndicator() }
                }

                is AskState.Answered -> {
                    item {
                        Text(
                            s.question,
                            style = MaterialTheme.typography.labelSmall,
                            textAlign = TextAlign.Center,
                        )
                    }
                    item {
                        Text(
                            s.answer,
                            color = if (s.error) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onBackground,
                            textAlign = TextAlign.Center,
                        )
                    }
                    item {
                        Button(onClick = startListening, modifier = Modifier.fillMaxWidth()) {
                            Text("Fråga igen")
                        }
                    }
                }
            }
        }
    }
}
