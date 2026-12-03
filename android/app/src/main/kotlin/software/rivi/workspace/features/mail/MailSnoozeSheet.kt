package software.rivi.workspace.features.mail

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.TimerOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import software.rivi.workspace.design.Theme

/**
 * When a conversation comes back: the presets on the reader's clock, a moment of the person's choosing (a date, then a
 * time), and Unsnooze when it is snoozed.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MailSnoozeSheet(snoozed: Boolean, onDismiss: () -> Unit, onPick: (Instant) -> Unit, onUnsnooze: () -> Unit) {
    var step by rememberSaveable { mutableStateOf(SnoozeStep.Presets) }
    var day by rememberSaveable { mutableStateOf<String?>(null) }
    val presets = remember { MailSnooze.presets() }
    val zone = ZoneId.systemDefault()
    val custom = remember { MailSnooze.defaultCustom().atZone(zone) }

    when (step) {
        SnoozeStep.Presets ->
            ModalBottomSheet(onDismissRequest = onDismiss) {
                Column(Modifier.verticalScroll(rememberScrollState()).navigationBarsPadding().padding(bottom = 8.dp)) {
                    Text(
                        "Snooze",
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp).semantics { heading() },
                    )
                    presets.forEach { preset ->
                        SnoozeRow(preset.title, MailSnooze.label(preset.at)) {
                            onDismiss()
                            onPick(preset.at)
                        }
                    }
                    SnoozeRow("Pick a date", null, Icons.Outlined.CalendarMonth) { step = SnoozeStep.Date }
                    if (snoozed) {
                        HorizontalDivider(Modifier.padding(vertical = 8.dp))
                        SnoozeRow("Unsnooze", null, Icons.Outlined.TimerOff) {
                            onDismiss()
                            onUnsnooze()
                        }
                    }
                }
            }
        SnoozeStep.Date -> {
            val today = LocalDate.now(zone)
            val state =
                rememberDatePickerState(
                    initialSelectedDateMillis = custom.toLocalDate().atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(),
                    selectableDates =
                        object : SelectableDates {
                            // The picker's days are UTC midnights; a day from today on can be picked.
                            override fun isSelectableDate(utcTimeMillis: Long): Boolean =
                                !Instant.ofEpochMilli(utcTimeMillis).atZone(ZoneOffset.UTC).toLocalDate().isBefore(today)

                            override fun isSelectableYear(year: Int): Boolean = year >= today.year
                        },
                )
            DatePickerDialog(
                onDismissRequest = onDismiss,
                confirmButton = {
                    TextButton(
                        onClick = {
                            val millis = state.selectedDateMillis ?: return@TextButton
                            day = Instant.ofEpochMilli(millis).atZone(ZoneOffset.UTC).toLocalDate().toString()
                            step = SnoozeStep.Time
                        },
                        enabled = state.selectedDateMillis != null,
                    ) { Text("Next") }
                },
                dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
            ) { DatePicker(state = state) }
        }
        SnoozeStep.Time -> {
            val is24Hour = android.text.format.DateFormat.is24HourFormat(LocalContext.current)
            val state = rememberTimePickerState(initialHour = custom.hour, initialMinute = custom.minute, is24Hour = is24Hour)
            AlertDialog(
                onDismissRequest = onDismiss,
                icon = { Icon(Icons.Outlined.Schedule, contentDescription = null) },
                title = { Text("Until") },
                text = { TimePicker(state = state) },
                confirmButton = {
                    TextButton(
                        onClick = {
                            val date = day?.let(LocalDate::parse) ?: custom.toLocalDate()
                            onDismiss()
                            onPick(date.atTime(LocalTime.of(state.hour, state.minute)).atZone(zone).toInstant())
                        },
                    ) { Text("Snooze") }
                },
                dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
            )
        }
    }
}

private enum class SnoozeStep { Presets, Date, Time }

@Composable
private fun SnoozeRow(title: String, detail: String?, icon: androidx.compose.ui.graphics.vector.ImageVector? = null, onClick: () -> Unit) {
    ListItem(
        leadingContent = icon?.let { { Icon(it, contentDescription = null, tint = Theme.colors.muted) } },
        trailingContent = detail?.let { { Text(it, style = MaterialTheme.typography.bodyMedium, color = Theme.colors.muted) } },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier = Modifier.clickable(onClick = onClick),
    ) { Text(title) }
}
