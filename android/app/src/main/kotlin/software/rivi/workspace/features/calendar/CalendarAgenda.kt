package software.rivi.workspace.features.calendar

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.Place
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Job
import software.rivi.workspace.design.Theme
import software.rivi.workspace.kit.models.DayKey
import software.rivi.workspace.kit.models.EventOccurrence
import software.rivi.workspace.kit.models.TaskRow

// The list sections under the grid: one day's agenda, or the seven days of a week.

/** From this font scale on, an event's time stands over its title instead of in a column beside it. */
private const val STACKED_FONT_SCALE = 1.5f

/** What a row of the agenda does: open an event, mark a task done or open. */
class AgendaActions(val open: (EventOccurrence, DayKey) -> Unit, val toggle: (TaskRow) -> Job)

/** The selected day: its events (all-day first) and the tasks due. */
fun LazyListScope.calendarDaySections(day: DayKey, items: PlannerDayItems, format: PlannerFormat, actions: AgendaActions) {
    item(key = "day-${day.value}", contentType = "section") {
        PlannerSection(format.longLabel(day)) {
            if (items.allDay.isEmpty() && items.timed.isEmpty() && items.tasks.isEmpty()) PlannerQuietRow("Nothing planned")
            EventRows(day, items.allDay + items.timed, format, actions)
        }
    }
    if (items.tasks.isNotEmpty()) {
        item(key = "tasks-${day.value}", contentType = "section") {
            PlannerSection("Tasks due") { TaskRows(items.tasks, actions) }
        }
    }
}

/** The seven days of the selected week, each with its items or a quiet line. */
fun LazyListScope.calendarWeekSections(
    days: List<DayKey>,
    items: Map<DayKey, PlannerDayItems>,
    format: PlannerFormat,
    actions: AgendaActions,
) {
    days.forEach { day ->
        item(key = "week-${day.value}", contentType = "section") {
            val dayItems = items[day] ?: PlannerDayItems.Empty
            val isToday = day == format.today
            PlannerSection(
                if (isToday) "Today, ${format.shortLabel(day)}" else format.shortLabel(day),
                titleColor = if (isToday) Theme.colors.accent else Theme.colors.muted,
            ) {
                if (dayItems.isEmpty) PlannerQuietRow("Nothing planned")
                EventRows(day, dayItems.allDay + dayItems.timed, format, actions)
                if (dayItems.tasks.isNotEmpty() && (dayItems.allDay.isNotEmpty() || dayItems.timed.isNotEmpty())) {
                    HorizontalDivider(Modifier.padding(start = 16.dp))
                }
                TaskRows(dayItems.tasks, actions)
            }
        }
    }
}

@Composable
private fun EventRows(day: DayKey, occurrences: List<EventOccurrence>, format: PlannerFormat, actions: AgendaActions) {
    occurrences.forEachIndexed { index, occurrence ->
        if (index > 0) HorizontalDivider(Modifier.padding(start = 16.dp))
        CalendarEventRow(occurrence, format) { actions.open(occurrence, day) }
    }
}

@Composable
private fun TaskRows(tasks: List<TaskRow>, actions: AgendaActions) {
    tasks.forEachIndexed { index, task ->
        if (index > 0) HorizontalDivider(Modifier.padding(start = 64.dp))
        CalendarTaskRow(task) { actions.toggle(task) }
    }
}

/**
 * An event on the agenda: a time column (the start over the end, or "All day"), then the title, the place and the
 * answer asked of the reader. Someone else's event shows whose it is. At large font scales the time stands over the
 * title, which keeps the width for the words.
 */
@Composable
fun CalendarEventRow(occurrence: EventOccurrence, format: PlannerFormat, onOpen: () -> Unit) {
    val event = occurrence.event
    val stacked = LocalDensity.current.fontScale >= STACKED_FONT_SCALE
    val whenLabel = if (event.allDay) "All day" else format.span(occurrence.start, occurrence.end)
    val spoken =
        buildList {
            add(whenLabel)
            add(event.title)
            if (event.location.isNotEmpty()) add(event.location)
            if (!event.mine) add(event.owner.name)
            event.myStatus?.let { add(attendeeLabel(it)) }
        }.joinToString(", ")
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clickable(onClick = onOpen)
            .clearAndSetSemantics {
                contentDescription = spoken
                role = Role.Button
                onClick(label = "Open the event") { onOpen(); true }
            }
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (stacked) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                TimeText(if (event.allDay) "All day" else whenLabel, accent = event.allDay)
                EventDetails(occurrence)
            }
        } else {
            Column(Modifier.width(with(LocalDensity.current) { 64.sp.toDp() })) {
                if (event.allDay) {
                    TimeText("All day", accent = true)
                } else {
                    TimeText(format.clock(occurrence.start), accent = false)
                    Text(
                        format.clock(occurrence.end),
                        style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                        color = Theme.colors.muted,
                        maxLines = 1,
                    )
                }
            }
            EventDetails(occurrence, Modifier.weight(1f))
        }
        event.myStatus?.let { CalendarAnswerBadge(it, Modifier.padding(top = 2.dp)) }
    }
}

@Composable
private fun TimeText(text: String, accent: Boolean) {
    Text(
        text,
        style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"),
        fontWeight = FontWeight.SemiBold,
        color = if (accent) Theme.colors.accent else Theme.colors.foreground,
    )
}

@Composable
private fun EventDetails(occurrence: EventOccurrence, modifier: Modifier = Modifier) {
    val event = occurrence.event
    Column(modifier, verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(event.title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
        if (event.location.isNotEmpty()) DetailLine(Icons.Outlined.Place, event.location)
        if (!event.mine) DetailLine(Icons.Outlined.Person, event.owner.name)
    }
}

@Composable
private fun DetailLine(icon: ImageVector, text: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Icon(icon, contentDescription = null, tint = Theme.colors.muted, modifier = Modifier.size(14.dp))
        Text(text, style = MaterialTheme.typography.bodySmall, color = Theme.colors.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** A task due on the day, with its checkbox marking it done through the calendar's model. */
@Composable
fun CalendarTaskRow(task: TaskRow, onToggle: () -> Job) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(start = 4.dp, end = 16.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        PlannerCheckbox(task.isDone, onToggle)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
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
            task.github?.let { PlannerIssueChip(it) }
        }
    }
}
