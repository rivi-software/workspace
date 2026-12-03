package software.rivi.workspace.features.calendar

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import software.rivi.workspace.design.Theme
import software.rivi.workspace.design.components.AvatarView
import software.rivi.workspace.kit.models.AttendeeStatus
import software.rivi.workspace.kit.models.EventView

/** What the reader answered, and the two answers to give. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun AnswerRow(event: EventView, status: AttendeeStatus, busy: Boolean, onAnswer: (AttendeeStatus) -> Unit) {
    // As wide as the card around it, as the people below are.
    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(currentAnswer(status, event.owner.name), style = MaterialTheme.typography.bodyMedium, color = Theme.colors.muted)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = { onAnswer(AttendeeStatus.Accepted) },
                enabled = !busy && status != AttendeeStatus.Accepted,
                colors = ButtonDefaults.buttonColors(containerColor = Theme.colors.accent, contentColor = Theme.colors.onAccent),
            ) { Text("Accept") }
            OutlinedButton(onClick = { onAnswer(AttendeeStatus.Declined) }, enabled = !busy && status != AttendeeStatus.Declined) {
                Text("Decline")
            }
        }
    }
}

/** The organizer, then everyone invited with what they answered. */
@Composable
internal fun EventPeople(event: EventView) {
    PlannerSection("People") {
        PersonRow(event.owner.name) {
            Text("Organizer", style = MaterialTheme.typography.labelMedium, color = Theme.colors.muted)
        }
        event.attendees.forEach { attendee ->
            HorizontalDivider(Modifier.padding(start = 56.dp))
            PersonRow(attendee.name) { CalendarAnswerBadge(attendee.status) }
        }
    }
}

@Composable
private fun PersonRow(name: String, trailing: @Composable () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .semantics(mergeDescendants = true) {}
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        AvatarView(name, size = 28.dp, described = false)
        Text(name, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        trailing()
    }
}
