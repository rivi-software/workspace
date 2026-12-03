package software.rivi.workspace.features.calendar

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import java.time.format.TextStyle
import software.rivi.workspace.design.Theme
import software.rivi.workspace.design.components.ErrorBanner
import software.rivi.workspace.design.components.WorkspaceLoader

/**
 * The screen that makes or changes an event: title and place, all day, the start and the end, the repeat, the
 * details and the colleagues invited; for an event that exists, its deletion. [onDelete] is null where there is no
 * Calendar to delete it through (a new event).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EventEditorScreen(model: EventEditorModel, onCancel: () -> Unit, onSave: () -> Unit, onDelete: (() -> Unit)?) {
    val draft = model.draft
    val format = rememberPlannerFormat()
    var confirmingDelete by rememberSaveable { mutableStateOf(false) }
    // A save on its way finishes before the screen goes, as the iPhone app's sheet does.
    BackHandler(enabled = model.busy) {}
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(if (model.existing == null) "New event" else "Edit event") },
                navigationIcon = {
                    IconButton(onClick = onCancel, enabled = !model.busy) { Icon(Icons.Rounded.Close, contentDescription = "Cancel") }
                },
                actions = {
                    if (model.busy) {
                        CircularProgressIndicator(Modifier.padding(horizontal = 16.dp).height(20.dp), strokeWidth = 2.dp)
                    } else {
                        TextButton(onClick = onSave, enabled = draft?.canSave == true) {
                            Text("Save", fontWeight = FontWeight.SemiBold)
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding ->
        if (draft == null) {
            Box(Modifier.padding(padding).fillMaxWidth().padding(top = 48.dp), contentAlignment = Alignment.Center) { WorkspaceLoader() }
            return@Scaffold
        }
        Column(
            Modifier
                .padding(padding)
                .consumeWindowInsets(padding)
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(vertical = 8.dp),
        ) {
            model.error?.let { ErrorBanner(it, Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) }
            Column(Modifier.padding(horizontal = 16.dp, vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = draft.title,
                    onValueChange = { text -> model.update { it.copy(title = text) } },
                    label = { Text("Title") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = draft.location,
                    onValueChange = { text -> model.update { it.copy(location = text) } },
                    label = { Text("Location") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            PlannerSection(null) {
                SwitchRow("All day", draft.allDay) { on -> model.update { it.withAllDay(on) } }
                HorizontalDivider(Modifier.padding(start = 16.dp))
                DateTimeRow(
                    "Starts",
                    draft.start.toLocalDate(),
                    onDate = { date -> model.update { it.withStart(date.atTime(it.start.toLocalTime())) } },
                    format = format,
                    time = if (draft.allDay) null else draft.start.toLocalTime(),
                    onTime = { time -> model.update { it.withStart(it.start.toLocalDate().atTime(time)) } },
                )
                DateTimeRow(
                    "Ends",
                    draft.end.toLocalDate(),
                    onDate = { date -> model.update { it.withEnd(date.atTime(it.end.toLocalTime())) } },
                    format = format,
                    time = if (draft.allDay) null else draft.end.toLocalTime(),
                    onTime = { time -> model.update { it.withEnd(it.end.toLocalDate().atTime(time)) } },
                    earliest = draft.start.toLocalDate(),
                )
                if (!draft.allDay) {
                    Text(
                        "Times are in ${format.zone.getDisplayName(TextStyle.FULL, format.locale)}.",
                        style = MaterialTheme.typography.bodySmall,
                        color = Theme.colors.muted,
                        modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp),
                    )
                }
            }
            RepeatSection(draft, format) { change -> model.update(change) }
            Column(Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
                OutlinedTextField(
                    value = draft.details,
                    onValueChange = { text -> model.update { it.copy(details = text) } },
                    label = { Text("Details") },
                    minLines = 4,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            InviteesSection(draft.invitees) { id -> model.update { it.toggling(id) } }
            if (model.existing != null && onDelete != null) {
                TextButton(
                    onClick = { confirmingDelete = true },
                    enabled = !model.busy,
                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                ) { Text("Delete event", color = Theme.colors.red) }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
    if (confirmingDelete && onDelete != null) {
        DeleteEventDialog(onDismiss = { confirmingDelete = false }) {
            confirmingDelete = false
            onDelete()
        }
    }
}

/** "Delete this event?", which goes for everyone invited. */
@Composable
fun DeleteEventDialog(onDismiss: () -> Unit, onConfirm: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Delete this event?") },
        text = { Text("It goes for everyone invited.") },
        confirmButton = { TextButton(onClick = onConfirm) { Text("Delete event", color = Theme.colors.red) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** A switch with its label; the whole row toggles it, and TalkBack reads it as one switch. */
@Composable
internal fun SwitchRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .toggleable(value = checked, role = Role.Switch, onValueChange = onChange)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = null)
    }
}
