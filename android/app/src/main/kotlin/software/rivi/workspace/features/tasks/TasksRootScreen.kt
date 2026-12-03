package software.rivi.workspace.features.tasks

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.compose.composable
import androidx.navigation.toRoute
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import software.rivi.workspace.app.ChangeSignal
import software.rivi.workspace.app.LocalWorkspaceClient
import software.rivi.workspace.app.ReloadOnChange
import software.rivi.workspace.app.ReloadWhileOpen
import software.rivi.workspace.app.TabScaffold
import software.rivi.workspace.design.components.ErrorBanner
import software.rivi.workspace.design.components.LoadState
import software.rivi.workspace.design.components.LoadingRow
import software.rivi.workspace.features.calendar.rememberPlannerFormat
import software.rivi.workspace.kit.models.GitHubIssue
import software.rivi.workspace.kit.models.TaskRow
import software.rivi.workspace.kit.models.TaskStatus

/** The Tasks tab's start destination. */
@Serializable
data object TasksRoot

/** The editor of a task of the list. */
@Serializable
data class TaskEditRoute(val id: String)

/** The Tasks tab's destinations: the list and a task's editor. */
fun NavGraphBuilder.tasksGraph(nav: NavHostController) {
    composable<TasksRoot> { TasksRootScreen(nav) }
    composable<TaskEditRoute> { entry -> TaskEditScreen(nav, entry.toRoute()) }
}

/** Tasks' one model, kept with the tab's root so the editor pushed over it reads the same lists. */
@Composable
internal fun tasksModel(nav: NavHostController): TasksModel {
    // Keyed on the entry on show, so a pushed screen finds the root of the stack it is on.
    val current = nav.currentBackStackEntry
    val root = remember(current) { nav.getBackStackEntry<TasksRoot>() }
    return viewModel(root) { TasksModel(createSavedStateHandle()) }
}

/**
 * Tasks: the open list in its groups with the GitHub issues assigned to the person under it, or the done list; a row
 * opens its editor, and a new task starts from the create button.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TasksRootScreen(nav: NavHostController) {
    val client = LocalWorkspaceClient.current
    val model = tasksModel(nav)
    val format = rememberPlannerFormat()
    val scope = rememberCoroutineScope()
    val list = rememberLazyListState()
    val snackbars = remember { SnackbarHostState() }
    var refreshing by remember { mutableStateOf(false) }
    var pendingDelete by rememberSaveable { mutableStateOf<String?>(null) }
    val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()

    LaunchedEffect(model.view) { if (model.current.value == null) model.load(client) }
    ReloadWhileOpen { model.load(client) }
    // A task made from the create button, or one marked done in Calendar.
    ReloadOnChange(ChangeSignal.planner) { if (!model.announced(ChangeSignal.planner.version)) model.reloadAfterChange(client) }
    LaunchedEffect(model.toastCount) { model.takeToast()?.let { snackbars.showSnackbar(it) } }
    LaunchedEffect(model.actionError) { if (model.actionError != null) list.animateScrollToItem(0) }

    val rows =
        remember(model, nav, client) {
            TaskActions(
                toggle = { task, done -> model.launch { model.setDone(client, task, done) } },
                open = { task -> nav.navigate(TaskEditRoute(task.id)) },
                delete = { task -> pendingDelete = task.id },
                addIssue = { issue -> model.launch { model.addIssue(client, issue) } },
            )
        }

    TabScaffold(
        title = { Text("Tasks") },
        scrollBehavior = scrollBehavior,
        snackbarHost = { SnackbarHost(snackbars) },
    ) { padding ->
        PullToRefreshBox(
            isRefreshing = refreshing,
            onRefresh = {
                scope.launch {
                    refreshing = true
                    model.load(client)
                    refreshing = false
                }
            },
            modifier = Modifier.fillMaxSize().padding(padding),
        ) {
            LazyColumn(
                state = list,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = 96.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                item(key = "view") { ViewPicker(model.view, model::show) }
                model.actionError?.let { error ->
                    item(key = "action-error") { ErrorBanner(error, Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) }
                }
                when (val state = model.current) {
                    LoadState.Idle, LoadState.Loading -> item(key = "loading") { LoadingRow() }
                    is LoadState.Failed ->
                        item(key = "failed") {
                            ErrorBanner(state.message, Modifier.padding(horizontal = 16.dp, vertical = 4.dp), retry = { model.load(client) })
                        }
                    is LoadState.Loaded -> Unit
                }
                if (model.view == TaskStatus.Done) {
                    doneSections(model, format, rows)
                } else {
                    openSections(model, format, rows)
                }
            }
        }
    }

    val deleting = pendingDelete?.let(model::task)
    if (deleting != null) {
        DeleteTaskDialog(deleting.title, onDismiss = { pendingDelete = null }) {
            pendingDelete = null
            model.launch { model.delete(client, deleting) }
        }
    }
}

@Composable
private fun ViewPicker(view: TaskStatus, onChange: (TaskStatus) -> Unit) {
    val views = listOf(TaskStatus.Open to "Open", TaskStatus.Done to "Done")
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
        views.forEachIndexed { index, (option, label) ->
            SegmentedButton(
                selected = view == option,
                onClick = { onChange(option) },
                shape = SegmentedButtonDefaults.itemShape(index, views.size),
            ) { Text(label) }
        }
    }
}

/** What a row of the list does. */
internal class TaskActions(
    val toggle: (TaskRow, Boolean) -> Job,
    val open: (TaskRow) -> Unit,
    val delete: (TaskRow) -> Unit,
    val addIssue: (GitHubIssue) -> Unit,
)
