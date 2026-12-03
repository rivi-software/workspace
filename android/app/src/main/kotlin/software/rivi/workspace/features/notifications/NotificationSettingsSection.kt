package software.rivi.workspace.features.notifications

import android.Manifest
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.core.app.ActivityCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import kotlinx.coroutines.launch
import software.rivi.workspace.app.LocalAppModel
import software.rivi.workspace.design.components.RelativeDates
import software.rivi.workspace.features.settings.SettingsActionRow
import software.rivi.workspace.features.settings.SettingsSection
import software.rivi.workspace.features.settings.SettingsSwitchRow
import software.rivi.workspace.kit.notifications.ReminderSettings

/**
 * Settings' notifications: the reminders the phone plans itself (events before they start, and each morning the
 * tasks due that day). Turning one on asks for the permission the first time; once it was refused, the footer leads
 * to the system's settings for the app's notifications.
 */
@Composable
fun NotificationSettingsSection() {
    val app = LocalAppModel.current
    val notifications = app.notifications
    val context = LocalContext.current
    val activity = LocalActivity.current
    val scope = rememberCoroutineScope()
    val reminders = notifications.reminders
    // The settings waiting on the system's answer to the permission's question.
    var pending by remember { mutableStateOf<ReminderSettings?>(null) }
    var choosingLead by remember { mutableStateOf(false) }
    var choosingMorning by rememberSaveable { mutableStateOf(false) }

    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        notifications.permissionAsked()
        val next = pending
        pending = null
        if (next != null) scope.launch { notifications.setReminders(next, app.client) }
    }

    // Back from the system's settings, the person may have turned notifications on or off.
    LifecycleResumeEffect(notifications) {
        notifications.refreshPermission()
        onPauseOrDispose {}
    }

    fun change(next: ReminderSettings) {
        val turningOn = (next.events && !reminders.events) || (next.tasks && !reminders.tasks)
        val canAsk =
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                (
                    notifications.permission == NotificationPermission.NotAsked ||
                        (activity != null && ActivityCompat.shouldShowRequestPermissionRationale(activity, Manifest.permission.POST_NOTIFICATIONS))
                )
        if (turningOn && notifications.permission != NotificationPermission.Allowed && canAsk) {
            pending = next
            ask.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            scope.launch { notifications.setReminders(next, app.client) }
        }
    }

    SettingsSection(
        title = "Notifications",
        footer = {
            if (notifications.permission == NotificationPermission.Denied) {
                Text("Notifications are off for Workspace on this phone.")
                TextButton(
                    onClick = {
                        context.startActivity(
                            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                                .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName),
                        )
                    },
                ) { Text("Turn them on in Settings", fontWeight = FontWeight.SemiBold) }
            } else {
                Text("All-day events and tasks due that day remind you at the morning time.")
            }
        },
    ) {
        SettingsSwitchRow("Calendar events", reminders.events, { change(reminders.copy(events = it)) })
        if (reminders.events) {
            Box {
                SettingsActionRow("Remind me", { choosingLead = true }, value = leadLabel(reminders.eventLeadMinutes))
                DropdownMenu(expanded = choosingLead, onDismissRequest = { choosingLead = false }) {
                    ReminderSettings.leads.forEach { minutes ->
                        DropdownMenuItem(
                            text = { Text(leadLabel(minutes)) },
                            onClick = {
                                choosingLead = false
                                change(reminders.copy(eventLeadMinutes = minutes))
                            },
                        )
                    }
                }
            }
        }
        SettingsSwitchRow("Tasks due today", reminders.tasks, { change(reminders.copy(tasks = it)) })
        if (reminders.events || reminders.tasks) {
            val morning = LocalTime.of(reminders.morningHour, reminders.morningMinute)
            SettingsActionRow(
                "Morning reminders",
                { choosingMorning = true },
                value = RelativeDates.time(morning.atDate(LocalDate.now()).atZone(ZoneId.systemDefault())),
            )
        }
    }

    if (choosingMorning) {
        MorningTimeDialog(
            hour = reminders.morningHour,
            minute = reminders.morningMinute,
            onDismiss = { choosingMorning = false },
            onConfirm = { hour, minute ->
                choosingMorning = false
                change(reminders.copy(morningHour = hour, morningMinute = minute))
            },
        )
    }
}

/** "When it starts", "10 minutes before". */
fun leadLabel(minutes: Int): String = if (minutes == 0) "When it starts" else "${ReminderSettings.leadWords(minutes)} before"

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MorningTimeDialog(hour: Int, minute: Int, onDismiss: () -> Unit, onConfirm: (Int, Int) -> Unit) {
    val context = LocalContext.current
    val state = rememberTimePickerState(hour, minute, is24Hour = android.text.format.DateFormat.is24HourFormat(context))
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Morning reminders") },
        text = { TimePicker(state) },
        confirmButton = { TextButton(onClick = { onConfirm(state.hour, state.minute) }) { Text("Done") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
