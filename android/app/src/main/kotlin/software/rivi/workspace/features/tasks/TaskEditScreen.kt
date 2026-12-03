package software.rivi.workspace.features.tasks

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavHostController
import software.rivi.workspace.app.LocalWorkspaceClient
import software.rivi.workspace.design.components.LoadState

/**
 * The editor of a task of the list, pushed over it. Its save or deletion reads the list again before it goes back. A
 * task the list no longer has (deleted elsewhere) closes it.
 */
@Composable
fun TaskEditScreen(nav: NavHostController, route: TaskEditRoute) {
    val client = LocalWorkspaceClient.current
    val tasks = tasksModel(nav)
    val editor: TaskEditorModel = viewModel { TaskEditorModel(createSavedStateHandle()) }
    val task = tasks.task(route.id)
    val loaded = tasks.current is LoadState.Loaded

    LaunchedEffect(Unit) { if (tasks.current.value == null) tasks.load(client) }
    LaunchedEffect(task?.id) { task?.let(editor::begin) }
    LaunchedEffect(loaded, task) { if (loaded && task == null && editor.draft == null) nav.popBackStack() }
    LaunchedEffect(editor.finished) { if (editor.finished) nav.popBackStack() }
    TaskEditorScreen(
        editor,
        onCancel = { nav.popBackStack() },
        onSave = { editor.save(client) { tasks.changed(client) } },
        onDelete = { editor.delete(client) { tasks.changed(client) } },
    )
}
