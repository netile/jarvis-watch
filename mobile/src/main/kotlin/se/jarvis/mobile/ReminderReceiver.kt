package se.jarvis.mobile

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat

/**
 * Shows the reminder notification when its alarm fires, and handles its "Klar" action.
 * Phone notifications are mirrored to the Galaxy Watch, so the alert also buzzes there.
 */
class ReminderReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getLongExtra(EXTRA_ID, -1)
        val repository = ReminderRepository.get(context)
        when (intent.action) {
            ACTION_FIRE -> repository.get(id)?.takeIf { !it.done }?.let { notify(context, it.id, it.text) }
            ACTION_DONE -> {
                repository.markDone(id)
                NotificationManagerCompat.from(context).cancel(id.toInt())
            }
        }
    }

    private fun notify(context: Context, id: Long, text: String) {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        ensureChannel(context)

        val done = PendingIntent.getBroadcast(
            context,
            id.toInt(),
            Intent(context, ReminderReceiver::class.java).setAction(ACTION_DONE).putExtra(EXTRA_ID, id),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val open = PendingIntent.getActivity(
            context, 0, Intent(context, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_popup_reminder)
            .setContentTitle("Påminnelse")
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setContentIntent(open)
            .addAction(0, "Klar", done)
            .setAutoCancel(true)
            .build()
        NotificationManagerCompat.from(context).notify(id.toInt(), notification)
    }

    private fun ensureChannel(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java)
        if (manager.getNotificationChannel(CHANNEL_ID) == null) {
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "Påminnelser", NotificationManager.IMPORTANCE_HIGH),
            )
        }
    }

    companion object {
        const val ACTION_FIRE = "se.jarvis.mobile.REMINDER_FIRE"
        const val ACTION_DONE = "se.jarvis.mobile.REMINDER_DONE"
        const val EXTRA_ID = "id"
        private const val CHANNEL_ID = "reminders"
    }
}
