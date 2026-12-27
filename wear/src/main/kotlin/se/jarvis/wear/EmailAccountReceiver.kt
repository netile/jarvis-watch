package se.jarvis.wear

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import se.jarvis.core.EmailAccount
import se.jarvis.core.SmtpClient
import kotlin.concurrent.thread

/**
 * Saves the account the watch sends email from when the phone is away, sent from the computer
 * with adb in the same way as the API key (see [ApiKeyReceiver]):
 *
 *   adb shell am broadcast -n se.jarvis.assistant/se.jarvis.wear.EmailAccountReceiver -a se.jarvis.SET_EMAIL
 *     --es address namn@exempel.se --es password hemligt --es server smtp.exempel.se --ei port 465 --es name Wilma
 *
 * Without an address the account is removed. The sign-in is tried straight away, and the reply says how it went.
 */
class EmailAccountReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION) return
        val address = intent.getStringExtra("address")
        if (address.isNullOrBlank()) {
            WatchEmail.clearAccount(context)
            resultData = "Mejlkontot är borttaget från klockan."
            return
        }
        val account = try {
            EmailAccount.create(
                address = address,
                password = intent.getStringExtra("password").orEmpty(),
                host = intent.getStringExtra("server").orEmpty(),
                port = if (intent.hasExtra("port")) intent.getIntExtra("port", 0) else null,
                senderName = intent.getStringExtra("name").orEmpty(),
            )
        } catch (e: IllegalArgumentException) {
            resultData = e.message
            return
        }
        WatchEmail.saveAccount(context, account)
        val pending = goAsync()
        thread {
            val result = runCatching { SmtpClient(account, timeoutMs = 4_000).verify() }.fold(
                { "Mejlkontot är sparat på klockan och inloggningen fungerar." },
                { "Mejlkontot är sparat, men testet misslyckades: ${it.message}" },
            )
            Log.i("JarvisWakeWord", result)
            pending.resultData = result
            pending.finish()
        }
    }

    companion object {
        const val ACTION = "se.jarvis.SET_EMAIL"
    }
}
