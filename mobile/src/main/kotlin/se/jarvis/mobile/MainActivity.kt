package se.jarvis.mobile

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    private val notificationPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) {}

    private var contactsAllowed by mutableStateOf(false)
    private val contactsPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { contactsAllowed = it }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        contactsAllowed = checkSelfPermission(Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED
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
                        Assistant.answer(this@MainActivity, "", question)
                    }
                },
                answerDraft = { id, send -> withContext(Dispatchers.IO) { PhoneEmail.desk(this@MainActivity).answerPress(id, send) } },
                emailAddressInitially = PhoneEmail.account(this)?.address,
                onSaveEmail = { address, password, host, port, name ->
                    withContext(Dispatchers.IO) { PhoneEmail.saveAccount(this@MainActivity, address, password, host, port, name) }
                },
                onClearEmail = { PhoneEmail.clearAccount(this) },
                hasContactsAccess = contactsAllowed,
                onAllowContacts = { contactsPermission.launch(Manifest.permission.READ_CONTACTS) },
            )
        }
    }
}
