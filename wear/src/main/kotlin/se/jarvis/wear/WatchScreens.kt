package se.jarvis.wear

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.wear.compose.foundation.lazy.TransformingLazyColumn
import androidx.wear.compose.foundation.lazy.rememberTransformingLazyColumnState
import androidx.wear.compose.material3.AppScaffold
import androidx.wear.compose.material3.Button
import androidx.wear.compose.material3.CircularProgressIndicator
import androidx.wear.compose.material3.FilledTonalButton
import androidx.wear.compose.material3.ListHeader
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.SwitchButton
import androidx.wear.compose.material3.Text
import se.jarvis.core.Reminder
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private val reminderTime = DateTimeFormatter.ofPattern("EEE d MMM HH:mm", Locale.forLanguageTag("sv-SE"))

@Composable
fun WatchTheme(content: @Composable () -> Unit) {
    MaterialTheme { AppScaffold { content() } }
}

@Composable
fun AskScreen(
    state: AskState,
    onAsk: () -> Unit,
    onShowReminders: () -> Unit,
    wakeWordOn: Boolean = false,
    onWakeWordChange: (Boolean) -> Unit = {},
) {
    val listState = rememberTransformingLazyColumnState()
    ScreenScaffold(scrollState = listState) { contentPadding ->
        TransformingLazyColumn(state = listState, contentPadding = contentPadding) {
            when (state) {
                AskState.Idle -> {
                    item { ListHeader { Text("J.A.R.V.I.S") } }
                    item { Button(onClick = onAsk, modifier = Modifier.fillMaxWidth()) { Text("Fråga") } }
                    item {
                        SwitchButton(
                            checked = wakeWordOn,
                            onCheckedChange = onWakeWordChange,
                            modifier = Modifier.fillMaxWidth(),
                            label = { Text("\"Okay Jarvis\"") },
                            secondaryLabel = { Text(if (wakeWordOn) "Lyssnar" else "Av") },
                        )
                    }
                    item {
                        FilledTonalButton(onClick = onShowReminders, modifier = Modifier.fillMaxWidth()) {
                            Text("Påminnelser")
                        }
                    }
                }

                AskState.Listening -> {
                    item {
                        Text(
                            "Jag lyssnar…",
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth().padding(top = 24.dp, start = 16.dp, end = 16.dp),
                        )
                    }
                    item { CircularProgressIndicator(modifier = Modifier.padding(top = 16.dp).size(56.dp)) }
                }

                is AskState.Thinking -> {
                    item {
                        Text(
                            state.question,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth().padding(top = 24.dp, start = 16.dp, end = 16.dp),
                        )
                    }
                    item { CircularProgressIndicator(modifier = Modifier.padding(top = 16.dp).size(56.dp)) }
                }

                is AskState.Answered -> {
                    item {
                        Text(
                            state.question,
                            style = MaterialTheme.typography.labelSmall,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth().padding(top = 16.dp, start = 24.dp, end = 24.dp),
                        )
                    }
                    item {
                        Text(
                            state.answer,
                            color = if (state.error) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onBackground,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
                        )
                    }
                    item { Button(onClick = onAsk, modifier = Modifier.fillMaxWidth()) { Text("Fråga igen") } }
                    item {
                        FilledTonalButton(onClick = onShowReminders, modifier = Modifier.fillMaxWidth()) {
                            Text("Påminnelser")
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun RemindersScreen(reminders: List<Reminder>, zone: ZoneId = ZoneId.systemDefault()) {
    val listState = rememberTransformingLazyColumnState()
    ScreenScaffold(scrollState = listState) { contentPadding ->
        TransformingLazyColumn(state = listState, contentPadding = contentPadding) {
            item { ListHeader { Text("Påminnelser") } }
            if (reminders.isEmpty()) {
                item { Text("Inga kommande påminnelser.", textAlign = TextAlign.Center) }
            }
            reminders.forEach { reminder ->
                item(key = reminder.id) {
                    FilledTonalButton(
                        onClick = {},
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text(reminder.text) },
                        secondaryLabel = { Text(reminderTime.format(Instant.ofEpochMilli(reminder.dueAt).atZone(zone))) },
                    )
                }
            }
        }
    }
}
