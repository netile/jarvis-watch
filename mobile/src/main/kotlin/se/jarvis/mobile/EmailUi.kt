package se.jarvis.mobile

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import se.jarvis.core.EmailDraft

/** Checks and saves the account. Returns what went wrong, or null. */
typealias SaveEmail = suspend (address: String, password: String, host: String, port: Int?, name: String) -> String?

@Composable
internal fun EmailSettings(
    addressInitially: String?,
    onSave: SaveEmail,
    onClear: () -> Unit,
    hasContactsAccess: Boolean,
    onAllowContacts: () -> Unit,
) {
    var saved by remember { mutableStateOf(addressInitially) }
    var address by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var name by remember { mutableStateOf("") }
    var host by remember { mutableStateOf("") }
    var port by remember { mutableStateOf("") }
    var problem by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Mejl", style = MaterialTheme.typography.titleMedium)
        val current = saved
        if (current != null) {
            Text("Jarvis skickar mejl från $current.")
            OutlinedButton(onClick = { onClear(); saved = null }) { Text("Ta bort kontot") }
        } else {
            Text("Lägg in adressen som Jarvis ska skicka från. Har du tvåstegsinloggning behövs oftast ett applösenord från mejlleverantören.")
            Field("Mejladress", address, KeyboardType.Email) { address = it }
            Field("Lösenord eller applösenord", password, KeyboardType.Password) { password = it }
            Field("Ditt namn (visas för mottagaren)", name) { name = it }
            Field("Utgående server, SMTP (tomt för Gmail, iCloud, Yahoo)", host, KeyboardType.Uri) { host = it }
            Field("Port (tomt för 465)", port, KeyboardType.Number) { port = it.filter(Char::isDigit) }
            Button(
                enabled = address.isNotBlank() && password.isNotBlank() && !busy,
                onClick = {
                    busy = true
                    scope.launch {
                        problem = onSave(address, password, host, port.toIntOrNull(), name)
                        if (problem == null) {
                            saved = address.trim()
                            password = ""
                        }
                        busy = false
                    }
                },
            ) { Text(if (busy) "Testar inloggningen…" else "Testa och spara") }
            problem?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        }
        if (!hasContactsAccess) {
            Text("Med tillgång till kontakterna räcker det att säga namnet på den du vill mejla.")
            OutlinedButton(onClick = onAllowContacts) { Text("Tillåt kontakter") }
        }
    }
}

@Composable
private fun Field(label: String, value: String, type: KeyboardType = KeyboardType.Text, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = type),
        visualTransformation = if (type == KeyboardType.Password) PasswordVisualTransformation() else VisualTransformation.None,
        modifier = Modifier.fillMaxWidth(),
    )
}

/** An email waiting for a yes. */
@Composable
internal fun DraftCard(draft: EmailDraft, enabled: Boolean, onAnswer: (send: Boolean) -> Unit) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(if (draft.name.isEmpty()) "Till: ${draft.to}" else "Till: ${draft.name}, ${draft.to}")
            Text(draft.subject, style = MaterialTheme.typography.titleSmall)
            Text(draft.body)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(enabled = enabled, onClick = { onAnswer(true) }) { Text("Skicka") }
                OutlinedButton(enabled = enabled, onClick = { onAnswer(false) }) { Text("Avbryt") }
            }
        }
    }
}
