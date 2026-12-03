package software.rivi.workspace.features.tasks

import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import software.rivi.workspace.app.LocalWorkspaceClient
import software.rivi.workspace.features.calendar.PlannerFormat
import software.rivi.workspace.features.calendar.PlannerQuietRow
import software.rivi.workspace.features.calendar.PlannerSection
import software.rivi.workspace.kit.models.TaskRow
import software.rivi.workspace.kit.models.TasksGitHub

// The list's sections: the open tasks in their groups with the GitHub issues under them, or the done tasks.

internal fun LazyListScope.openSections(model: TasksModel, format: PlannerFormat, actions: TaskActions) {
    val data = model.open.value ?: return
    if (data.tasks.isEmpty()) {
        item(key = "open-empty") { PlannerSection(null) { PlannerQuietRow("No open tasks. Everything is done.") } }
    }
    model.sections(format.today).forEach { group ->
        item(key = "bucket-${group.bucket.name}", contentType = "section") {
            PlannerSection(null, header = { TasksBucketHeader(group.bucket, group.tasks.size) }) {
                TaskRows(group.tasks, format, actions, done = true)
            }
        }
    }
    issuesSection(data.github, model, actions)
}

internal fun LazyListScope.doneSections(model: TasksModel, format: PlannerFormat, actions: TaskActions) {
    if (model.done.value == null) return
    item(key = "done", contentType = "section") {
        PlannerSection(null) {
            val tasks = model.doneTasks
            if (tasks.isEmpty()) PlannerQuietRow("Nothing done yet")
            TaskRows(tasks, format, actions, done = false)
        }
    }
}

/** Rows whose checkbox marks the task [done]. */
@Composable
private fun TaskRows(tasks: List<TaskRow>, format: PlannerFormat, actions: TaskActions, done: Boolean) {
    tasks.forEachIndexed { index, task ->
        if (index > 0) HorizontalDivider(Modifier.padding(start = 56.dp))
        key(task.id) {
            TaskRowView(
                task,
                format,
                onToggle = { actions.toggle(task, done) },
                onOpen = { actions.open(task) },
                onDelete = { actions.delete(task) },
            )
        }
    }
}

/**
 * The open GitHub issues assigned to the person, each with a way to add it as a task; a line saying so while GitHub
 * does not answer, so an empty list never reads as "none". While GitHub is not connected, where to connect it.
 */
private fun LazyListScope.issuesSection(github: TasksGitHub, model: TasksModel, actions: TaskActions) {
    if (!github.connected) {
        item(key = "github-off") {
            val client = LocalWorkspaceClient.current
            val open = rememberOpenOutside()
            PlannerSection("GitHub") {
                PlannerQuietRow("Connect GitHub in the workspace's settings to see the issues assigned to you here.")
                TextButton(
                    onClick = { open.open(client.server.toString().trimEnd('/') + "/settings?tab=tasks") },
                    modifier = Modifier.padding(start = 4.dp, bottom = 4.dp),
                ) { Text("Open the workspace's settings") }
            }
        }
        return
    }
    item(key = "github", contentType = "section") {
        val linked = model.linkedIssues
        PlannerSection("Your GitHub issues") {
            val issues = github.issues
            if (issues == null) {
                PlannerQuietRow("GitHub did not answer. Pull to try again.")
                return@PlannerSection
            }
            if (issues.isEmpty()) PlannerQuietRow("No open issues assigned to you")
            val shown = if (model.showAllIssues) issues else issues.take(TasksModel.COLLAPSED_COUNT)
            shown.forEachIndexed { index, issue ->
                if (index > 0) HorizontalDivider(Modifier.padding(start = 16.dp))
                key(issue.id) {
                    TaskIssueRow(issue, added = issue.id in linked) { actions.addIssue(issue) }
                }
            }
            if (issues.size > TasksModel.COLLAPSED_COUNT) {
                TextButton(onClick = { model.showAllIssues = !model.showAllIssues }, modifier = Modifier.padding(start = 4.dp)) {
                    Text(if (model.showAllIssues) "Show fewer" else "Show all ${issues.size}")
                }
            }
        }
    }
}
