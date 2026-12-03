package software.rivi.workspace.features.calendar

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimeInput
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneOffset
import software.rivi.workspace.kit.models.DayKey

// The editors' date and time fields: a button that shows the value and opens Material's picker for it. The date
// picker counts in UTC midnights, so a date goes in and out as one, never through the phone's zone.

private fun LocalDate.pickerMillis(): Long = atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()

private fun pickedDate(millis: Long): LocalDate = Instant.ofEpochMilli(millis).atZone(ZoneOffset.UTC).toLocalDate()

/**
 * A labeled row with the date, and the time when [time] is given, each a button that opens its picker. The buttons
 * wrap under the label at large font sizes.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DateTimeRow(
    label: String,
    date: LocalDate,
    onDate: (LocalDate) -> Unit,
    format: PlannerFormat,
    modifier: Modifier = Modifier,
    time: LocalTime? = null,
    onTime: (LocalTime) -> Unit = {},
    earliest: LocalDate? = null,
) {
    var picking by rememberSaveable { mutableStateOf(Picking.None) }
    FlowRow(
        modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 16.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.Center,
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f).padding(vertical = 8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val dayText = format.mediumDate(DayKey.of(date))
            FilledTonalButton(
                onClick = { picking = Picking.Date },
                modifier = Modifier.semantics { contentDescription = "$label, ${format.longLabel(DayKey.of(date))}" },
            ) { Text(dayText) }
            if (time != null) {
                val timeText = format.clock(date.atTime(time).atZone(format.zone).toInstant())
                FilledTonalButton(
                    onClick = { picking = Picking.Time },
                    modifier = Modifier.semantics { contentDescription = "$label at $timeText" },
                ) { Text(timeText) }
            }
        }
    }
    when (picking) {
        Picking.Date -> DateDialog(date, earliest, onDismiss = { picking = Picking.None }) { onDate(it) }
        Picking.Time -> if (time != null) TimeDialog(time, format.hour24, onDismiss = { picking = Picking.None }) { onTime(it) }
        Picking.None -> Unit
    }
}

private enum class Picking { None, Date, Time }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DateDialog(date: LocalDate, earliest: LocalDate?, onDismiss: () -> Unit, onPick: (LocalDate) -> Unit) {
    val floor = earliest?.pickerMillis()
    val state =
        rememberDatePickerState(
            initialSelectedDateMillis = date.pickerMillis(),
            selectableDates =
                object : SelectableDates {
                    override fun isSelectableDate(utcTimeMillis: Long): Boolean = floor == null || utcTimeMillis >= floor

                    override fun isSelectableYear(year: Int): Boolean = earliest == null || year >= earliest.year
                },
        )
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(
                onClick = {
                    state.selectedDateMillis?.let { onPick(pickedDate(it)) }
                    onDismiss()
                },
                enabled = state.selectedDateMillis != null,
            ) { Text("Done") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    ) {
        DatePicker(state)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TimeDialog(time: LocalTime, hour24: Boolean, onDismiss: () -> Unit, onPick: (LocalTime) -> Unit) {
    val state = rememberTimePickerState(initialHour = time.hour, initialMinute = time.minute, is24Hour = hour24)
    // The dial needs room the largest font sizes leave it without; the fields then take the time as typed.
    val dial = LocalDensity.current.fontScale < 1.5f
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(
                onClick = {
                    onPick(LocalTime.of(state.hour, state.minute))
                    onDismiss()
                },
            ) { Text("Done") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
        text = { if (dial) TimePicker(state) else TimeInput(state) },
    )
}
