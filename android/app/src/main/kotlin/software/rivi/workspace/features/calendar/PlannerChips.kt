package software.rivi.workspace.features.calendar

import androidx.compose.animation.Crossfade
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Circle
import androidx.compose.material.icons.outlined.TaskAlt
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import software.rivi.workspace.design.Theme
import software.rivi.workspace.kit.models.AttendeeStatus
import software.rivi.workspace.kit.models.IssueState
import software.rivi.workspace.kit.models.TaskIssue
import software.rivi.workspace.kit.models.TaskPriority

// Small pieces Calendar and Tasks share: colors by state, the checkbox, the chips, the sections.

/** The colors both planners read. */
object PlannerColor {
    @Composable
    fun priority(priority: TaskPriority): Color =
        when (priority) {
            TaskPriority.High -> Theme.colors.red
            TaskPriority.Low -> Theme.colors.muted
            else -> Theme.colors.foreground
        }

    @Composable
    fun attendee(status: AttendeeStatus): Color =
        when (status) {
            AttendeeStatus.Accepted -> Theme.label("green")
            AttendeeStatus.Declined -> Theme.colors.red
            else -> Theme.colors.muted
        }
}

/** An attendee's answer in words. */
fun attendeeLabel(status: AttendeeStatus): String =
    when (status) {
        AttendeeStatus.Accepted -> "Accepted"
        AttendeeStatus.Declined -> "Declined"
        AttendeeStatus.NeedsAction -> "Not answered"
        else -> status.raw.replaceFirstChar { it.uppercase() }
    }

/** "High" in red or "Low" in the muted color beside a task; nothing for normal. */
@Composable
fun PlannerPriorityMark(priority: TaskPriority) {
    val text =
        when (priority) {
            TaskPriority.High -> "High"
            TaskPriority.Low -> "Low"
            else -> return
        }
    Text(text, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, color = PlannerColor.priority(priority))
}

/**
 * A round checkbox: an empty circle, a filled check once done. It answers the tap at once (the check fills, with a
 * tap felt) while [onToggle] tells the server, and settles on what the data says once that job ends. [onToggle] runs
 * in its model's scope and answers the job, so a row that leaves the list (a task done) does not cut the call short.
 */
@Composable
fun PlannerCheckbox(done: Boolean, onToggle: () -> Job, modifier: Modifier = Modifier) {
    var pending by remember { mutableStateOf<Boolean?>(null) }
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    val shown = pending ?: done
    IconButton(
        onClick = {
            if (pending != null) return@IconButton
            pending = !done
            if (!done) haptics.performHapticFeedback(HapticFeedbackType.Confirm)
            val job = onToggle()
            scope.launch {
                job.join()
                pending = null
            }
        },
        modifier = modifier,
    ) {
        Crossfade(shown, label = "checkbox") { checked ->
            Icon(
                if (checked) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
                contentDescription = if (checked) "Mark as open" else "Mark as done",
                tint = if (checked) Theme.colors.accent else Theme.colors.faint,
                modifier = Modifier.size(28.dp),
            )
        }
    }
}

/** A small capsule with a symbol and a short text: a link, a label, an answer. */
@Composable
fun PlannerChip(text: String, modifier: Modifier = Modifier, icon: ImageVector? = null, color: Color = Theme.colors.muted) {
    Row(
        modifier
            .background(MaterialTheme.colorScheme.surfaceContainerHighest, CircleShape)
            .padding(horizontal = 8.dp, vertical = 3.dp),
        horizontalArrangement = Arrangement.spacedBy(3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) Icon(icon, contentDescription = null, tint = color, modifier = Modifier.size(12.dp))
        Text(
            text,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Medium,
            color = color,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** "repo#123" for a task made from a GitHub issue, with a check once the issue is closed. */
@Composable
fun PlannerIssueChip(issue: TaskIssue, modifier: Modifier = Modifier) {
    val repo = issue.repo.substringAfterLast('/')
    val closed = issue.state == IssueState.Closed
    PlannerChip(
        "$repo#${issue.number}",
        icon = if (closed) Icons.Outlined.TaskAlt else Icons.Outlined.Circle,
        modifier =
            modifier.clearAndSetSemantics {
                contentDescription = "GitHub issue ${issue.repo} number ${issue.number}${if (closed) ", closed" else ""}"
            },
    )
}

/** "Accepted", "Declined" or "Not answered" in a small capsule. */
@Composable
fun CalendarAnswerBadge(status: AttendeeStatus, modifier: Modifier = Modifier) {
    PlannerChip(attendeeLabel(status), modifier, color = PlannerColor.attendee(status))
}

/** A quiet line for a day or a section with nothing in it. */
@Composable
fun PlannerQuietRow(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        style = MaterialTheme.typography.bodyMedium,
        color = Theme.colors.muted,
        modifier = modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
    )
}

/**
 * A titled group of rows in one rounded surface, as Settings draws its groups: the lists' sections. [header] replaces
 * the plain title when a section heads itself (a count, a color).
 */
@Composable
fun PlannerSection(
    title: String?,
    modifier: Modifier = Modifier,
    titleColor: Color = Theme.colors.muted,
    header: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) {
        if (header != null) {
            Row(Modifier.padding(start = 16.dp, bottom = 6.dp, top = 4.dp).semantics(mergeDescendants = true) { heading() }) { header() }
        } else if (title != null) {
            Text(
                title,
                style = MaterialTheme.typography.titleSmall,
                color = titleColor,
                modifier = Modifier.padding(start = 16.dp, bottom = 6.dp, top = 4.dp).semantics { heading() },
            )
        }
        Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh) {
            Column(content = content)
        }
    }
}
