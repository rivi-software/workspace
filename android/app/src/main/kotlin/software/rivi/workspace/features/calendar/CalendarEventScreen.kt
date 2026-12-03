package software.rivi.workspace.features.calendar

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.outlined.CalendarToday
import androidx.compose.material.icons.outlined.EventBusy
import androidx.compose.material.icons.outlined.Place
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import java.time.Instant
import kotlinx.coroutines.launch
import software.rivi.workspace.app.LocalWorkspaceClient
import software.rivi.workspace.design.Theme
import software.rivi.workspace.design.components.EmptyState
import software.rivi.workspace.design.components.ErrorBanner
import software.rivi.workspace.design.components.WorkspaceLoader
import software.rivi.workspace.design.components.failureMessage
import software.rivi.workspace.kit.models.AttendeeStatus
import software.rivi.workspace.kit.models.DayKey
import software.rivi.workspace.kit.models.EventOccurrence
import software.rivi.workspace.kit.models.EventView

/**
 * Finds the occurrence a Calendar destination names in the model, reading its month when it is not there (a
 * reminder, or the app back after the process ended). Null while it loads, and once it is nowhere ([gone]).
 */
@Composable
internal fun rememberOccurrence(model: CalendarModel, id: String, day: DayKey, start: Instant?): Pair<EventOccurrence?, Boolean> {
    val client = LocalWorkspaceClient.current
    var tried by remember(id, day) { mutableStateOf(model.hasMonth(day)) }
    LaunchedEffect(id, day) {
        if (!model.hasMonth(day)) model.ensureMonth(client, day)
        tried = true
    }
    val found = model.occurrence(id, day, start) ?: model.occurrence(id, day, null) ?: model.occurrenceAnywhere(id, start)
    return found to (found == null && tried && model.hasMonth(day))
}

/**
 * One event: when and where, the details, the repeat, who is invited and what they answered. An invitee accepts or
 * declines here; the owner edits or deletes.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CalendarEventScreen(nav: NavHostController, route: CalendarEventRoute) {
    val client = LocalWorkspaceClient.current
    val model = calendarModel(nav)
    val format = rememberPlannerFormat()
    val scope = rememberCoroutineScope()
    val day = DayKey(route.day)
    val start = route.start?.let { runCatching { Instant.parse(it) }.getOrNull() }
    val (occurrence, gone) = rememberOccurrence(model, route.id, day, start)
    // What the last answer brought back, until the model's reload has it too.
    var answered by remember { mutableStateOf<EventView?>(null) }
    var error by rememberSaveable { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var confirmingDelete by rememberSaveable { mutableStateOf(false) }
    val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()
    OpenRemindedEvent(nav, model)

    val event = listOfNotNull(occurrence?.event, answered).maxByOrNull { it.updatedAt }

    fun act(block: suspend () -> Unit) {
        busy = true
        error = null
        scope.launch {
            try {
                block()
            } catch (failure: Exception) {
                error = failureMessage(failure) ?: throw failure
            } finally {
                busy = false
            }
        }
    }

    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            TopAppBar(
                title = { Text("Event") },
                navigationIcon = {
                    IconButton(onClick = { nav.popBackStack() }) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    if (event?.mine == true && occurrence != null) {
                        TextButton(onClick = { nav.navigate(CalendarEditRoute(route.id, route.day, route.start)) }) { Text("Edit") }
                    }
                },
                scrollBehavior = scrollBehavior,
                colors =
                    TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.background,
                        scrolledContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                    ),
            )
        },
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding ->
        if (event == null) {
            Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                if (gone) {
                    EmptyState("This event is gone", Icons.Outlined.EventBusy, description = "It may have been deleted or moved.")
                } else {
                    WorkspaceLoader()
                }
            }
            return@Scaffold
        }
        val shownStart = occurrence?.start ?: event.startsAt
        val shownEnd = occurrence?.end ?: event.endsAt
        Column(Modifier.padding(padding).verticalScroll(rememberScrollState()).padding(vertical = 8.dp)) {
            error?.let { ErrorBanner(it, Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) }
            EventHeader(event, format.whenLabel(event.allDay, shownStart, shownEnd), repeatLabel(event, format))
            if (event.description.isNotEmpty()) {
                PlannerSection("Details") {
                    Text(event.description, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(16.dp))
                }
            }
            event.myStatus?.let { status ->
                PlannerSection("Your answer") {
                    AnswerRow(event, status, busy) { answer ->
                        act { answered = model.respond(client, event.id, answer) }
                    }
                }
            }
            EventPeople(event)
            if (event.mine) {
                TextButton(
                    onClick = { confirmingDelete = true },
                    enabled = !busy,
                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                ) { Text("Delete event", color = Theme.colors.red) }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
    if (confirmingDelete && event != null) {
        DeleteEventDialog(onDismiss = { confirmingDelete = false }) {
            confirmingDelete = false
            act {
                model.deleteEvent(client, event.id)
                nav.popBackStack()
            }
        }
    }
}

@Composable
private fun EventHeader(event: EventView, whenLabel: String, repeat: String?) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            event.title,
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.semantics { heading() },
        )
        HeaderLine(if (event.allDay) Icons.Outlined.CalendarToday else Icons.Outlined.Schedule, whenLabel)
        if (event.location.isNotEmpty()) HeaderLine(Icons.Outlined.Place, event.location)
        repeat?.let { HeaderLine(Icons.Rounded.Repeat, it) }
    }
}

@Composable
private fun HeaderLine(icon: ImageVector, text: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Icon(icon, contentDescription = null, tint = Theme.colors.muted, modifier = Modifier.padding(top = 2.dp))
        Text(text, style = MaterialTheme.typography.bodyMedium, color = Theme.colors.muted)
    }
}

/** "Every week until Nov 30, 2026", or null for an event that happens once. */
internal fun repeatLabel(event: EventView, format: PlannerFormat): String? {
    if (event.repeat == software.rivi.workspace.kit.models.EventRepeat.None) return null
    val every = repeatChoice(event.repeat)
    val until = event.repeatUntil ?: return every
    return "$every until ${format.mediumDate(PlannerDay.of(until, format.zone))}"
}

/** "You accepted.", what the organizer asked; for an unknown answer its own word. */
internal fun currentAnswer(status: AttendeeStatus, organizer: String): String =
    when (status) {
        AttendeeStatus.Accepted -> "You accepted."
        AttendeeStatus.Declined -> "You declined."
        AttendeeStatus.NeedsAction -> "$organizer invited you."
        else -> "Your answer: ${status.raw}."
    }
