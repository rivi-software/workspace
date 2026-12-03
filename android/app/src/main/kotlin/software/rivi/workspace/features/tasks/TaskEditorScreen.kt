package software.rivi.workspace.features.tasks

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import software.rivi.workspace.design.Theme
import software.rivi.workspace.design.components.ErrorBanner
import software.rivi.workspace.design.components.WorkspaceLoader
import software.rivi.workspace.features.calendar.DateTimeRow
import software.rivi.workspace.features.calendar.PlannerSection
import software.rivi.workspace.features.calendar.SwitchRow
import software.rivi.workspace.features.calendar.rememberPlannerFormat
import software.rivi.workspace.kit.models.IssueState
import software.rivi.workspace.kit.models.TaskIssue
import software.rivi.workspace.kit.models.TaskPriority

/**
 * The screen that makes or changes a task: title, notes, a due day, the priority, and the GitHub issue it was made
 * from; for a task that exists, its deletion.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TaskEditorScreen(model: TaskEditorModel, onCancel: () -> Unit, onSave: () -> Unit, onDelete: () -> Unit) {
    val draft = model.draft
    val format = rememberPlannerFormat()
    var confirmingDelete by rememberSaveable { mutableStateOf(false) }
    // A save on its way finishes before the screen goes.
    BackHandler(enabled = model.busy) {}
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(if (model.existing == null) "New task" else "Edit task") },
                navigationIcon = {
                    IconButton(onClick = onCancel, enabled = !model.busy) { Icon(Icons.Rounded.Close, contentDescription = "Cancel") }
                },
                actions = {
                    if (model.busy) {
                        CircularProgressIndicator(Modifier.padding(horizontal = 16.dp).size(20.dp), strokeWidth = 2.dp)
                    } else {
                        TextButton(onClick = onSave, enabled = draft?.canSave == true) { Text("Save", fontWeight = FontWeight.SemiBold) }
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
        Column(Modifier.padding(padding).consumeWindowInsets(padding).imePadding().verticalScroll(rememberScrollState()).padding(vertical = 8.dp)) {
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
                    value = draft.notes,
                    onValueChange = { text -> model.update { it.copy(notes = text) } },
                    label = { Text("Notes") },
                    minLines = 4,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            PlannerSection(null) {
                SwitchRow("Has a due day", draft.hasDue) { on -> model.update { it.copy(hasDue = on) } }
                if (draft.hasDue) {
                    HorizontalDivider(Modifier.padding(start = 16.dp))
                    DateTimeRow("Due", draft.due, onDate = { date -> model.update { it.copy(due = date) } }, format = format)
                }
            }
            PlannerSection("Priority") {
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(16.dp)) {
                    TaskPriority.all.forEachIndexed { index, priority ->
                        SegmentedButton(
                            selected = draft.priority == priority,
                            onClick = { model.update { it.copy(priority = priority) } },
                            shape = SegmentedButtonDefaults.itemShape(index, TaskPriority.all.size),
                        ) { Text(priorityName(priority)) }
                    }
                }
            }
            model.existing?.github?.let { IssueLink(it) }
            if (model.existing != null) {
                TextButton(
                    onClick = { confirmingDelete = true },
                    enabled = !model.busy,
                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                ) { Text("Delete task", color = Theme.colors.red) }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
    if (confirmingDelete) {
        DeleteTaskDialog(null, onDismiss = { confirmingDelete = false }) {
            confirmingDelete = false
            onDelete()
        }
    }
}

internal fun priorityName(priority: TaskPriority): String =
    when (priority) {
        TaskPriority.Low -> "Low"
        TaskPriority.High -> "High"
        else -> "Normal"
    }

/** "Delete this task?", with the task's title under it when the list asks. */
@Composable
internal fun DeleteTaskDialog(title: String?, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Delete this task?") },
        text = title?.let { { Text(it) } },
        confirmButton = { TextButton(onClick = onConfirm) { Text("Delete task", color = Theme.colors.red) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** The GitHub issue the task was made from, read-only, with a link out. Marking the task done closes the issue. */
@Composable
private fun IssueLink(issue: TaskIssue) {
    val open = rememberOpenOutside()
    Column {
        PlannerSection("GitHub") {
            ListItem(
                headlineContent = { Text("${issue.repo}#${issue.number}", maxLines = 2) },
                supportingContent = {
                    Text(if (issue.state == IssueState.Closed) "Closed on GitHub" else "Opens on GitHub", color = Theme.colors.muted)
                },
                trailingContent = { Icon(Icons.AutoMirrored.Outlined.OpenInNew, contentDescription = null, tint = Theme.colors.muted) },
                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                modifier = Modifier.heightIn(min = 56.dp).clickable(onClickLabel = "Open on GitHub") { open.open(issue.url) },
            )
        }
        Row(Modifier.padding(start = 32.dp, end = 32.dp, bottom = 8.dp)) {
            Text(
                "Marking the task done closes the issue, and reopening it reopens the issue.",
                style = MaterialTheme.typography.bodySmall,
                color = Theme.colors.muted,
            )
        }
    }
}
