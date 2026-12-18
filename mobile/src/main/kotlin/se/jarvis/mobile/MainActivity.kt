package se.jarvis.mobile

import android.Manifest
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    private val notificationPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) {}

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        val keyStore = ApiKeyStore(this)
        val reminderRepository = ReminderRepository.get(this)
        setContent {
            val reminders by reminderRepository.reminders.collectAsStateWithLifecycle()
            PhoneApp(
                hasKeyInitially = keyStore.get() != null,
                reminders = reminders.filter { !it.done }.sortedBy { it.dueAt },
                onSaveKey = { keyStore.set(it); Assistant.invalidate() },
                onClearKey = { keyStore.clear(); Assistant.invalidate() },
                onDeleteReminder = { reminderRepository.remove(it) },
                ask = { question ->
                    withContext(Dispatchers.IO) {
                        Assistant.get(this@MainActivity)?.ask(question) ?: "Lägg in API-nyckeln först."
                    }
                },
            )
        }
    }
}
