package software.rivi.workspace.features.calendar

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewmodel.compose.viewModel
import software.rivi.workspace.app.FullScreenSheet
import software.rivi.workspace.app.LocalWorkspaceClient
import software.rivi.workspace.kit.models.DayKey

/**
 * The create button's new event, starting on [day] (Calendar's selected day when made from its tab; null for today).
 * Presents itself (the event editor, full screen over the tabs) and calls [onClose] once, with whether it made the
 * event; `CreateFlows` then moves `ChangeSignal.planner`, which Calendar reads itself again on.
 */
@Composable
fun NewEventHost(day: DayKey?, onClose: (made: Boolean) -> Unit) {
    val client = LocalWorkspaceClient.current
    // One editor at a time; kept by the activity, so a rotation keeps the draft and the save on its way.
    val model: EventEditorModel = viewModel(key = "new-event") { EventEditorModel(createSavedStateHandle()) }
    val close by rememberUpdatedState(onClose)
    var visible by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        model.begin(null, day)
        visible = true
    }
    fun finish(made: Boolean) {
        model.reset()
        close(made)
    }
    LaunchedEffect(model.outcome) { if (model.outcome != null) finish(true) }
    FullScreenSheet(visible = visible, onDismiss = { if (!model.busy) finish(false) }) {
        EventEditorScreen(model, onCancel = { finish(false) }, onSave = { model.save(client) }, onDelete = null)
    }
}
