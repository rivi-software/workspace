package software.rivi.workspace.features.notifications

import android.content.Context
import android.os.Build
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.edit
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException
import software.rivi.workspace.kit.api.WorkspaceClient
import software.rivi.workspace.kit.api.endpoints.calendar
import software.rivi.workspace.kit.api.endpoints.tasks
import software.rivi.workspace.kit.models.DayKey
import software.rivi.workspace.kit.models.EventOccurrence
import software.rivi.workspace.kit.models.TaskRow
import software.rivi.workspace.kit.models.TaskStatus
import software.rivi.workspace.kit.models.WorkspaceJson
import software.rivi.workspace.kit.notifications.NotificationRoute
import software.rivi.workspace.kit.notifications.ReminderPlan
import software.rivi.workspace.kit.notifications.ReminderSettings

/** Whether the app may post notifications. */
enum class NotificationPermission { Unknown, NotAsked, Allowed, Denied }

/**
 * The app's notifications: the reminders of events and of tasks due, which the app schedules on the phone itself
 * ([ReminderPlan], [ReminderScheduler]) from what the API answers. This workspace's Worker sends no push, so there is
 * no notification of new mail and no device to register. The choices stay on the phone; a tapped notification's
 * [route] is where the tabs go next. `AppModel` owns it and hands it the client of the workspace signed in to.
 */
@Stable
class NotificationsModel(context: Context) {
    private val context = context.applicationContext
    private val preferences = this.context.getSharedPreferences("notifications", Context.MODE_PRIVATE)
    private val scheduler = ReminderScheduler(this.context)

    var permission: NotificationPermission by mutableStateOf(NotificationPermission.Unknown)
        private set

    var reminders: ReminderSettings by mutableStateOf(loadSettings())
        private set

    /** Where a tapped notification opens the app; the tabs take it and [consumeRoute]. */
    var route: NotificationRoute? by mutableStateOf(null)
        private set

    init {
        ReminderChannels.ensure(this.context)
    }

    // Signed in and out

    /** On launch, after a sign-in, and each time the app comes to the front: the permission may have changed in the
     * system's settings, and the days moved on. */
    suspend fun plan(client: WorkspaceClient) {
        refreshPermission()
        scheduleReminders(client)
    }

    /** Signed out, here or by the workspace: the phone forgets the reminders of that workspace. */
    fun signedOut() {
        scheduler.clear()
        NotificationManagerCompat.from(context).cancelAll()
    }

    // Choices

    /** Saves the reminders' settings and plans again. Turning one on needs the permission, which the screen asks for
     * first; without it the switches stay off. */
    suspend fun setReminders(settings: ReminderSettings, client: WorkspaceClient) {
        refreshPermission()
        var next = settings
        if (permission != NotificationPermission.Allowed) next = next.copy(events = reminders.events && next.events, tasks = reminders.tasks && next.tasks)
        reminders = next
        preferences.edit { putString(SETTINGS_KEY, WorkspaceJson.encodeToString(ReminderSettings.serializer(), next)) }
        scheduleReminders(client)
    }

    // A tap

    fun open(route: NotificationRoute) {
        this.route = route
    }

    fun consumeRoute() {
        route = null
    }

    // Permission

    /** Notes that the system's question was put, so a refusal afterwards reads as [NotificationPermission.Denied]. */
    fun permissionAsked() {
        preferences.edit { putBoolean(ASKED_KEY, true) }
        refreshPermission()
    }

    fun refreshPermission() {
        permission =
            when {
                NotificationManagerCompat.from(context).areNotificationsEnabled() -> NotificationPermission.Allowed
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !preferences.getBoolean(ASKED_KEY, false) ->
                    NotificationPermission.NotAsked
                else -> NotificationPermission.Denied
            }
    }

    // Reminders

    /**
     * Replaces the pending reminders with a plan from the events and open tasks of the coming days. A load that fails
     * keeps the reminders already planned.
     */
    private suspend fun scheduleReminders(client: WorkspaceClient) {
        val settings = reminders
        if (permission != NotificationPermission.Allowed || !(settings.events || settings.tasks) || !client.isSignedIn) {
            scheduler.clear()
            return
        }
        val now = Instant.now()
        val zone = ZoneId.systemDefault()
        val today = now.atZone(zone).toLocalDate()
        val events: List<EventOccurrence>
        val tasks: List<TaskRow>
        try {
            val from = DayKey.of(today.minusDays(1))
            val to = DayKey.of(today.plusDays(ReminderPlan.HORIZON_DAYS + 2))
            events = if (settings.events) client.calendar(from, to).events else emptyList()
            tasks = if (settings.tasks) client.tasks(TaskStatus.Open).tasks else emptyList()
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            return
        }
        val plan = ReminderPlan.plan(events, tasks, settings, now, zone)
        withContext(Dispatchers.Default) { scheduler.replace(plan) }
    }

    private fun loadSettings(): ReminderSettings {
        val raw = preferences.getString(SETTINGS_KEY, null) ?: return ReminderSettings()
        return try {
            WorkspaceJson.decodeFromString(ReminderSettings.serializer(), raw)
        } catch (_: SerializationException) {
            ReminderSettings()
        } catch (_: IllegalArgumentException) {
            ReminderSettings()
        }
    }

    private companion object {
        const val SETTINGS_KEY = "notifications.reminders"
        const val ASKED_KEY = "notifications.asked"
    }
}
