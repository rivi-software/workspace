package software.rivi.workspace.features.notifications

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.content.edit
import androidx.core.net.toUri
import java.time.Instant
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.builtins.ListSerializer
import software.rivi.workspace.kit.models.WorkspaceJson
import software.rivi.workspace.kit.notifications.PlannedReminder

/** A planned reminder as the phone keeps it between the plan and its alarm, and across a restart. */
@Serializable
data class StoredReminder(
    val id: String,
    val fireAtMillis: Long,
    val title: String,
    val subtitle: String,
    val body: String,
    val group: String,
    /** The route's keys (`NotificationRoute.userInfo`), which a tap hands back to the app. */
    val route: Map<String, String>,
) {
    companion object {
        fun of(reminder: PlannedReminder): StoredReminder =
            StoredReminder(
                reminder.id,
                reminder.fireAt.toEpochMilli(),
                reminder.title,
                reminder.subtitle,
                reminder.body,
                reminder.group,
                reminder.route.userInfo,
            )

        private val LIST = ListSerializer(serializer())

        fun encode(reminders: List<StoredReminder>): String = WorkspaceJson.encodeToString(LIST, reminders)

        fun decode(text: String): List<StoredReminder> =
            try {
                WorkspaceJson.decodeFromString(LIST, text)
            } catch (_: SerializationException) {
                emptyList()
            } catch (_: IllegalArgumentException) {
                emptyList()
            }
    }
}

/**
 * Puts the plan on the phone's alarms. Each reminder is an inexact alarm that may fire while the phone idles
 * (`setAndAllowWhileIdle`): no exact-alarm permission, and the system may hold one back a few minutes in deep sleep,
 * which suits a reminder ten minutes ahead. Alarms do not outlive a restart or an update of the app, so the plan is
 * kept and [rearm]ed then ([ReminderBootReceiver]); the app plans afresh each time it comes to the front.
 */
class ReminderScheduler(private val context: Context) {
    private val alarms = context.getSystemService(AlarmManager::class.java)
    private val preferences = context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)

    /** Replaces the pending reminders with [plan]. */
    fun replace(plan: List<PlannedReminder>) {
        clear()
        val stored = plan.map(StoredReminder::of)
        preferences.edit { putString(PLAN_KEY, StoredReminder.encode(stored)) }
        stored.forEach(::arm)
    }

    /** Removes every reminder this app planned. */
    fun clear() {
        stored().forEach { alarms.cancel(alarmIntent(it)) }
        preferences.edit { remove(PLAN_KEY) }
    }

    /** After a restart or an update: the kept plan's reminders still ahead go back on the alarms. */
    fun rearm(now: Instant = Instant.now()) {
        stored().filter { it.fireAtMillis > now.toEpochMilli() }.forEach(::arm)
    }

    private fun stored(): List<StoredReminder> = preferences.getString(PLAN_KEY, null)?.let(StoredReminder::decode).orEmpty()

    private fun arm(reminder: StoredReminder) {
        alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, reminder.fireAtMillis, alarmIntent(reminder))
    }

    /** One broadcast per reminder, told apart by its address, so cancelling one leaves the others. */
    private fun alarmIntent(reminder: StoredReminder): PendingIntent {
        val intent =
            Intent(context, ReminderReceiver::class.java)
                .setData("workspace-reminder://${reminder.id}".toUri())
                .putExtra(ReminderReceiver.EXTRA_REMINDER, StoredReminder.encode(listOf(reminder)))
        return PendingIntent.getBroadcast(
            context,
            0,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private companion object {
        const val PREFERENCES = "notifications"
        const val PLAN_KEY = "notifications.plan"
    }
}
