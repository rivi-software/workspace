package software.rivi.workspace.features.calendar

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavHostController
import java.time.Instant
import software.rivi.workspace.app.LocalWorkspaceClient
import software.rivi.workspace.kit.models.DayKey

/**
 * The editor of an event of the person's own, pushed over its screen. Its save reads Calendar again before it goes
 * back; its deletion goes back past the event's screen, to the month.
 */
@Composable
fun CalendarEditScreen(nav: NavHostController, route: CalendarEditRoute) {
    val client = LocalWorkspaceClient.current
    val calendar = calendarModel(nav)
    val editor: EventEditorModel = viewModel { EventEditorModel(createSavedStateHandle()) }
    val (occurrence, gone) = rememberOccurrence(calendar, route.id, DayKey(route.day), route.start?.let { runCatching { Instant.parse(it) }.getOrNull() })
    OpenRemindedEvent(nav, calendar)

    LaunchedEffect(occurrence?.event?.id) { occurrence?.let { editor.begin(it.event, null) } }
    LaunchedEffect(gone) { if (gone && editor.draft == null) nav.popBackStack() }
    LaunchedEffect(editor.outcome) {
        when (editor.outcome) {
            is EventEditorModel.Outcome.Saved -> nav.popBackStack()
            EventEditorModel.Outcome.Deleted -> nav.popBackStack<CalendarRoot>(inclusive = false)
            null -> Unit
        }
    }
    EventEditorScreen(
        editor,
        onCancel = { nav.popBackStack() },
        onSave = { editor.save(client) { calendar.reloadAfterChange(client) } },
        onDelete = {
            val id = editor.existing?.id
            if (id != null) editor.delete { calendar.deleteEvent(client, id) }
        },
    )
}
