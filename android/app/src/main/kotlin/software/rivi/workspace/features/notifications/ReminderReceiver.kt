package software.rivi.workspace.features.notifications

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import software.rivi.workspace.R
import software.rivi.workspace.app.MainActivity

/** A reminder's alarm went off: its notification, whose tap opens the app where its route says. */
class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val reminder = intent.getStringExtra(EXTRA_REMINDER)?.let(StoredReminder::decode)?.firstOrNull() ?: return
        ReminderChannels.ensure(context)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        val text = listOf(reminder.subtitle, reminder.body).filter { it.isNotEmpty() }
        val notification =
            NotificationCompat.Builder(context, ReminderChannels.idFor(reminder.group))
                .setSmallIcon(R.drawable.ic_notification)
                .setColor(ContextCompat.getColor(context, R.color.accent))
                .setContentTitle(reminder.title)
                .setContentText(reminder.body)
                .setStyle(NotificationCompat.BigTextStyle().bigText(text.joinToString("\n")))
                .setWhen(reminder.fireAtMillis)
                .setShowWhen(true)
                .setCategory(if (reminder.group == "tasks") NotificationCompat.CATEGORY_REMINDER else NotificationCompat.CATEGORY_EVENT)
                .setGroup(reminder.group)
                .setAutoCancel(true)
                .setContentIntent(tapIntent(context, reminder))
                .build()
        NotificationManagerCompat.from(context).notify(reminder.id, 0, notification)
    }

    private fun tapIntent(context: Context, reminder: StoredReminder): PendingIntent {
        val intent =
            Intent(context, MainActivity::class.java)
                .setAction(Intent.ACTION_VIEW)
                .setData("workspace-reminder://${reminder.id}".toUri())
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        for ((key, value) in reminder.route) intent.putExtra(ROUTE_PREFIX + key, value)
        return PendingIntent.getActivity(context, 0, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    companion object {
        const val EXTRA_REMINDER: String = "software.rivi.workspace.reminder"

        /** The prefix of a tapped reminder's route keys among the activity's extras. */
        const val ROUTE_PREFIX: String = "software.rivi.workspace.route."
    }
}

/** After a restart or an update of the app, which both drop its alarms: the kept plan goes back on. */
class ReminderBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED -> ReminderScheduler(context).rearm()
        }
    }
}

/** The reminders' channels, one per kind, so the person can quiet one in the system's settings. */
object ReminderChannels {
    private const val CALENDAR = "calendar"
    private const val TASKS = "tasks"

    fun idFor(group: String): String = if (group == TASKS) TASKS else CALENDAR

    fun ensure(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(CALENDAR, "Calendar events", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "A reminder before each event starts, and on the morning of an all-day event."
            },
        )
        manager.createNotificationChannel(
            NotificationChannel(TASKS, "Tasks due today", NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "Each morning, the open tasks due that day."
            },
        )
    }
}
