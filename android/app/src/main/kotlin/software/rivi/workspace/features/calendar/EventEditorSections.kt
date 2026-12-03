package software.rivi.workspace.features.calendar

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenu
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import software.rivi.workspace.app.LocalAppModel
import software.rivi.workspace.design.Theme
import software.rivi.workspace.design.components.AvatarView
import software.rivi.workspace.kit.models.Colleague
import software.rivi.workspace.kit.models.EventRepeat

/** More colleagues than this, and the invitees get a search field. */
private const val SEARCH_THRESHOLD = 10

/** How a repeat reads in the picker. */
fun repeatChoice(repeat: EventRepeat): String =
    when (repeat) {
        EventRepeat.None -> "Never"
        EventRepeat.Daily -> "Every day"
        EventRepeat.Weekly -> "Every week"
        EventRepeat.Monthly -> "Every month"
        EventRepeat.Yearly -> "Every year"
        else -> "Repeats ${repeat.raw}"
    }

/** The repeat, and the day it ends on when it has one. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun RepeatSection(draft: EventDraft, format: PlannerFormat, update: ((EventDraft) -> EventDraft) -> Unit) {
    var open by rememberSaveable { mutableStateOf(false) }
    // No heading of its own: the field says "Repeat", and a heading above it said it twice.
    PlannerSection(null) {
        ExposedDropdownMenuBox(expanded = open, onExpandedChange = { open = it }, modifier = Modifier.padding(16.dp)) {
            OutlinedTextField(
                value = repeatChoice(draft.repeat),
                onValueChange = {},
                readOnly = true,
                label = { Text("Repeat") },
                trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = open) },
                modifier = Modifier.fillMaxWidth().menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable),
            )
            ExposedDropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                EventRepeat.all.forEach { choice ->
                    DropdownMenuItem(
                        text = { Text(repeatChoice(choice)) },
                        onClick = {
                            update { it.copy(repeat = choice) }
                            open = false
                        },
                        contentPadding = ExposedDropdownMenuDefaults.ItemContentPadding,
                    )
                }
            }
        }
        if (draft.repeat != EventRepeat.None) {
            HorizontalDivider(Modifier.padding(start = 16.dp))
            SwitchRow("Until a day", draft.hasRepeatUntil) { on -> update { it.copy(hasRepeatUntil = on) } }
            if (draft.hasRepeatUntil) {
                DateTimeRow(
                    "Until",
                    draft.repeatUntil,
                    onDate = { date -> update { it.copy(repeatUntil = date) } },
                    format = format,
                    earliest = draft.start.toLocalDate(),
                )
            }
        }
    }
}

/** The colleagues to invite, each a row that toggles; a search by name once there are many. */
@Composable
internal fun InviteesSection(invitees: Set<String>, onToggle: (String) -> Unit) {
    val colleagues = LocalAppModel.current.me?.colleagues.orEmpty()
    var search by rememberSaveable { mutableStateOf("") }
    val term = search.trim()
    val shown = if (term.isEmpty()) colleagues else colleagues.filter { it.name.contains(term, ignoreCase = true) }
    PlannerSection(if (invitees.isEmpty()) "Invitees" else "Invitees (${invitees.size})") {
        if (colleagues.isEmpty()) PlannerQuietRow("No colleagues in the workspace yet")
        if (colleagues.size > SEARCH_THRESHOLD) {
            OutlinedTextField(
                value = search,
                onValueChange = { search = it },
                label = { Text("Search by name") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None),
                modifier = Modifier.fillMaxWidth().padding(16.dp),
            )
        }
        shown.forEachIndexed { index, colleague ->
            if (index > 0) HorizontalDivider(Modifier.padding(start = 56.dp))
            InviteeRow(colleague, colleague.id in invitees) { onToggle(colleague.id) }
        }
    }
}

@Composable
private fun InviteeRow(colleague: Colleague, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clickable(onClick = onClick)
            .semantics(mergeDescendants = true) { this.selected = selected }
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        AvatarView(colleague.name, size = 28.dp, described = false)
        Column(Modifier.weight(1f)) {
            Text(colleague.name, style = MaterialTheme.typography.bodyLarge)
            Text(colleague.email, style = MaterialTheme.typography.bodySmall, color = Theme.colors.muted)
        }
        if (selected) Icon(Icons.Rounded.Check, contentDescription = null, tint = Theme.colors.accent)
    }
}
