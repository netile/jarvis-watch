package se.jarvis.mobile

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import se.jarvis.core.AskResponse
import se.jarvis.core.EmailDraft
import se.jarvis.core.Reminder
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private val reminderTime = DateTimeFormatter.ofPattern("EEE d MMM HH:mm", Locale.forLanguageTag("sv-SE"))

@Composable
fun PhoneApp(
    hasKeyInitially: Boolean,
    reminders: List<Reminder>,
    onSaveKey: (String) -> Unit,
    onClearKey: () -> Unit,
    onDeleteReminder: (Long) -> Unit,
    ask: suspend (String) -> AskResponse,
    zone: ZoneId = ZoneId.systemDefault(),
    answerDraft: suspend (id: String, send: Boolean) -> AskResponse = { _, _ -> AskResponse("", "") },
    emailAddressInitially: String? = null,
    onSaveEmail: SaveEmail = { _, _, _, _, _ -> null },
    onClearEmail: () -> Unit = {},
    hasContactsAccess: Boolean = false,
    onAllowContacts: () -> Unit = {},
) {
    var hasKey by remember { mutableStateOf(hasKeyInitially) }
    var keyInput by remember { mutableStateOf("") }
    var question by remember { mutableStateOf("") }
    var answer by remember { mutableStateOf("") }
    var draft by remember { mutableStateOf<EmailDraft?>(null) }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    MaterialTheme(colorScheme = darkColorScheme()) {
        Scaffold { padding ->
            Column(
                modifier = Modifier.padding(padding).fillMaxSize().padding(20.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text("J.A.R.V.I.S", style = MaterialTheme.typography.headlineMedium)

                Text("Påminnelser", style = MaterialTheme.typography.titleMedium)
                if (reminders.isEmpty()) {
                    Text("Inga kommande påminnelser. Säg till exempel \"påminn mig i morgon kl. 9 att ringa tandläkaren\" på klockan.")
                } else {
                    Card(modifier = Modifier.fillMaxWidth()) {
                        reminders.forEachIndexed { index, reminder ->
                            if (index > 0) HorizontalDivider()
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(reminder.text, style = MaterialTheme.typography.bodyLarge)
                                    Text(
                                        reminderTime.format(Instant.ofEpochMilli(reminder.dueAt).atZone(zone)),
                                        style = MaterialTheme.typography.bodySmall,
                                    )
                                }
                                TextButton(onClick = { onDeleteReminder(reminder.id) }) { Text("Ta bort") }
                            }
                        }
                    }
                }

                HorizontalDivider()
                Text("Inställningar", style = MaterialTheme.typography.titleMedium)
                Text(if (hasKey) "API-nyckel sparad. Klockan kan ställa frågor." else "Ingen API-nyckel sparad.")
                OutlinedTextField(
                    value = keyInput,
                    onValueChange = { keyInput = it },
                    label = { Text("Claude API-nyckel") },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        enabled = keyInput.isNotBlank(),
                        onClick = { onSaveKey(keyInput); keyInput = ""; hasKey = true },
                    ) { Text("Spara nyckel") }
                    if (hasKey) {
                        OutlinedButton(onClick = { onClearKey(); hasKey = false }) { Text("Ta bort nyckel") }
                    }
                }

                HorizontalDivider()
                EmailSettings(emailAddressInitially, onSaveEmail, onClearEmail, hasContactsAccess, onAllowContacts)

                HorizontalDivider()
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
                            val response = ask(question)
                            answer = response.text
                            draft = response.draft
                            busy = false
                        }
                    },
                ) { Text(if (busy) "Tänker…" else "Fråga") }
                if (answer.isNotEmpty()) Text(answer)
                draft?.let { waiting ->
                    DraftCard(waiting, enabled = !busy) { send ->
                        busy = true
                        scope.launch {
                            answer = answerDraft(waiting.id, send).text
                            draft = null
                            busy = false
                        }
                    }
                }
            }
        }
    }
}
