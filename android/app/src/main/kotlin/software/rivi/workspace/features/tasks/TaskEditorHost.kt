package software.rivi.workspace.features.tasks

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

/**
 * The create button's new task. Presents itself (the task editor, full screen over the tabs) and calls [onClose] once,
 * with whether it made the task; `CreateFlows` then moves `ChangeSignal.planner`.
 */
@Composable
fun NewTaskHost(onClose: (made: Boolean) -> Unit) {
    val client = LocalWorkspaceClient.current
    // One editor at a time; kept by the activity, so a rotation keeps the draft and the save on its way.
    val model: TaskEditorModel = viewModel(key = "new-task") { TaskEditorModel(createSavedStateHandle()) }
    val close by rememberUpdatedState(onClose)
    var visible by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        model.begin(null)
        visible = true
    }
    fun finish(made: Boolean) {
        model.reset()
        close(made)
    }
    LaunchedEffect(model.finished) { if (model.finished) finish(true) }
    FullScreenSheet(visible = visible, onDismiss = { if (!model.busy) finish(false) }) {
        TaskEditorScreen(model, onCancel = { finish(false) }, onSave = { model.save(client) }, onDelete = {})
    }
}
