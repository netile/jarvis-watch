package se.jarvis.mobile

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val keyStore = ApiKeyStore(this)
        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                Scaffold { padding ->
                    SettingsScreen(
                        hasKeyInitially = keyStore.get() != null,
                        onSaveKey = { keyStore.set(it); Assistant.invalidate() },
                        onClearKey = { keyStore.clear(); Assistant.invalidate() },
                        ask = { question ->
                            withContext(Dispatchers.IO) {
                                Assistant.get(this@MainActivity)?.ask(question) ?: "Lägg in API-nyckeln först."
                            }
                        },
                        modifier = Modifier.padding(padding),
                    )
                }
            }
        }
    }
}

@Composable
private fun SettingsScreen(
    hasKeyInitially: Boolean,
    onSaveKey: (String) -> Unit,
    onClearKey: () -> Unit,
    ask: suspend (String) -> String,
    modifier: Modifier = Modifier,
) {
    var hasKey by remember { mutableStateOf(hasKeyInitially) }
    var keyInput by remember { mutableStateOf("") }
    var question by remember { mutableStateOf("") }
    var answer by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    Column(
        modifier = modifier.fillMaxSize().padding(20.dp).verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("J.A.R.V.I.S", style = MaterialTheme.typography.headlineMedium)
        Text(if (hasKey) "API-nyckel sparad. Klockan kan ställa frågor." else "Ingen API-nyckel sparad.")

        OutlinedTextField(
            value = keyInput,
            onValueChange = { keyInput = it },
            label = { Text("Claude API-nyckel") },
            visualTransformation = PasswordVisualTransformation(),
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Button(
            enabled = keyInput.isNotBlank(),
            onClick = { onSaveKey(keyInput); keyInput = ""; hasKey = true },
        ) { Text("Spara nyckel") }
        if (hasKey) {
            OutlinedButton(onClick = { onClearKey(); hasKey = false }) { Text("Ta bort nyckel") }
        }

        Text("Testa en fråga", style = MaterialTheme.typography.titleMedium)
        OutlinedTextField(
            value = question,
            onValueChange = { question = it },
            label = { Text("Fråga") },
            modifier = Modifier.fillMaxWidth(),
        )
        Button(
            enabled = hasKey && question.isNotBlank() && !busy,
            onClick = {
                busy = true
                scope.launch {
                    answer = ask(question)
                    busy = false
                }
            },
        ) { Text(if (busy) "Tänker…" else "Fråga") }
        if (answer.isNotEmpty()) Text(answer)
    }
}
