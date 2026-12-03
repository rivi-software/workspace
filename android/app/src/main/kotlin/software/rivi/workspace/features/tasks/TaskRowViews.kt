package software.rivi.workspace.features.tasks

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import software.rivi.workspace.design.Theme
import software.rivi.workspace.design.components.rememberRowSwipeState
import software.rivi.workspace.features.calendar.PlannerCheckbox
import software.rivi.workspace.features.calendar.PlannerFormat
import software.rivi.workspace.features.calendar.PlannerIssueChip
import software.rivi.workspace.features.calendar.PlannerPriorityMark
import software.rivi.workspace.kit.models.DayKey
import software.rivi.workspace.kit.models.GitHubIssue
import software.rivi.workspace.kit.models.TaskRow

/**
 * A task in the list: the checkbox, the title with its priority, the notes, the due label and the chip of the issue it
 * came from. The checkbox is its own button; the rest opens the editor. A swipe from the end asks to delete it, and
 * TalkBack offers the same as an action.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TaskRowView(task: TaskRow, format: PlannerFormat, onToggle: () -> Job, onOpen: () -> Unit, onDelete: () -> Unit) {
    val swipe = rememberRowSwipeState()
    val scope = rememberCoroutineScope()
    SwipeToDismissBox(
        state = swipe,
        enableDismissFromStartToEnd = false,
        onDismiss = {
            onDelete()
            scope.launch { swipe.reset() }
        },
        backgroundContent = {
            // Only while swiping: at rest the row's rounded corners showed red behind them.
            if (swipe.dismissDirection == SwipeToDismissBoxValue.EndToStart) {
                Box(
                    Modifier.fillMaxSize().background(Theme.colors.red).padding(horizontal = 24.dp),
                    contentAlignment = Alignment.CenterEnd,
                ) {
                    Icon(Icons.Outlined.Delete, contentDescription = null, tint = Theme.colors.onAccent)
                }
            }
        },
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                .heightIn(min = 56.dp)
                .semantics { customActions = listOf(CustomAccessibilityAction("Delete") { onDelete(); true }) }
                .padding(start = 4.dp),
            verticalAlignment = Alignment.Top,
        ) {
            PlannerCheckbox(task.isDone, onToggle, Modifier.padding(top = 2.dp))
            Column(
                Modifier
                    .weight(1f)
                    .clickable(onClickLabel = "Open the task", onClick = onOpen)
                    .padding(start = 4.dp, end = 16.dp, top = 14.dp, bottom = 12.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        task.title,
                        style = MaterialTheme.typography.bodyLarge,
                        textDecoration = if (task.isDone) TextDecoration.LineThrough else null,
                        color = if (task.isDone) Theme.colors.muted else Theme.colors.foreground,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    PlannerPriorityMark(task.priority)
                }
                if (task.notes.isNotEmpty()) {
                    Text(
                        task.notes,
                        style = MaterialTheme.typography.bodyMedium,
                        color = Theme.colors.muted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                val due = task.dueOn
                val completed = task.completedAt
                if (due != null || completed != null || task.github != null) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                        itemVerticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (task.isDone && completed != null) {
                            Text(
                                "Completed ${format.mediumDate(DayKey.of(completed, format.zone))}",
                                style = MaterialTheme.typography.bodySmall,
                                color = Theme.colors.muted,
                            )
                        } else if (due != null) {
                            Text(
                                format.dueLabel(due),
                                style = MaterialTheme.typography.bodySmall,
                                color = if (due < format.today) Theme.colors.red else Theme.colors.muted,
                            )
                        }
                        task.github?.let { PlannerIssueChip(it) }
                    }
                }
            }
        }
    }
}

/** A group's name and how many it holds; Overdue in red, Today in the accent. */
@Composable
fun TasksBucketHeader(bucket: TasksModel.Bucket, count: Int) {
    val color =
        when (bucket) {
            TasksModel.Bucket.Overdue -> Theme.colors.red
            TasksModel.Bucket.Today -> Theme.colors.accent
            else -> Theme.colors.muted
        }
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(bucket.title, style = MaterialTheme.typography.titleSmall, color = color)
        Text("$count", style = MaterialTheme.typography.titleSmall.copy(fontFeatureSettings = "tnum"), color = Theme.colors.faint)
    }
}

/** An issue: its repository and number, its title and labels, and "Add as task" or a check once added. */
@Composable
fun TaskIssueRow(issue: GitHubIssue, added: Boolean, onAdd: () -> Unit) {
    val open = rememberOpenOutside()
    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(
            Modifier
                .weight(1f)
                .clickable(onClickLabel = "Open the issue on GitHub") { open.open(issue.url) }
                .padding(start = 16.dp, end = 8.dp, top = 10.dp, bottom = 10.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Text(
                "${issue.repo}#${issue.number}",
                style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                color = Theme.colors.muted,
            )
            Text(issue.title, style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (issue.labels.isNotEmpty()) {
                Text(
                    issue.labels.joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall,
                    color = Theme.colors.muted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Box(Modifier.padding(end = 12.dp)) {
            if (added) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Icon(Icons.Rounded.Check, contentDescription = null, tint = Theme.colors.accent, modifier = Modifier.size(16.dp))
                    Text("Added", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Medium, color = Theme.colors.accent)
                }
            } else {
                OutlinedButton(onClick = onAdd) { Text("Add as task", style = MaterialTheme.typography.labelMedium) }
            }
        }
    }
}
