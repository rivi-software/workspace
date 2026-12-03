package software.rivi.workspace.features.tasks

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import software.rivi.workspace.app.ChangeSignal
import software.rivi.workspace.design.components.LoadState
import software.rivi.workspace.design.components.begin
import software.rivi.workspace.design.components.fail
import software.rivi.workspace.design.components.failureMessage
import software.rivi.workspace.design.components.finish
import software.rivi.workspace.features.calendar.PlannerPriority
import software.rivi.workspace.kit.api.WorkspaceClient
import software.rivi.workspace.kit.api.endpoints.deleteTask
import software.rivi.workspace.kit.api.endpoints.setTaskDone
import software.rivi.workspace.kit.api.endpoints.taskFromIssue
import software.rivi.workspace.kit.api.endpoints.tasks
import software.rivi.workspace.kit.models.DayKey
import software.rivi.workspace.kit.models.GitHubIssue
import software.rivi.workspace.kit.models.TaskRow
import software.rivi.workspace.kit.models.TaskStatus
import software.rivi.workspace.kit.models.TasksData

/**
 * Tasks' state: the open and done views, the open tasks in their groups, and what the last change said. Every change
 * reloads the shown view; the other is read again when it is shown. The view outlives the process ([saved]).
 */
class TasksModel(private val saved: SavedStateHandle) : ViewModel() {
    /** The open list's groups, in order. */
    enum class Bucket(val title: String) {
        Overdue("Overdue"),
        Today("Today"),
        Upcoming("Upcoming"),
        NoDate("No date"),
    }

    data class Grouped(val bucket: Bucket, val tasks: List<TaskRow>)

    var view: TaskStatus by mutableStateOf(if (saved.get<String>(VIEW) == TaskStatus.Done.raw) TaskStatus.Done else TaskStatus.Open)
        private set

    var open: LoadState<TasksData> by mutableStateOf(LoadState.Idle)
        private set

    var done: LoadState<TasksData> by mutableStateOf(LoadState.Idle)
        private set

    /** What the last change said went wrong. */
    var actionError: String? by mutableStateOf(null)

    /** A short confirmation for a snackbar, with a number that moves each time so the same words show again. */
    var toast: String? by mutableStateOf(null)
        private set
    var toastCount: Int by mutableIntStateOf(0)
        private set

    var showAllIssues: Boolean by mutableStateOf(false)

    val current: LoadState<TasksData> get() = if (view == TaskStatus.Done) done else open

    /** Open tasks in their groups; a group without tasks is left out. */
    fun sections(today: DayKey): List<Grouped> = open.value?.tasks?.let { group(it, today) }.orEmpty()

    /** Done tasks, the last completed first. */
    val doneTasks: List<TaskRow>
        get() = done.value?.tasks.orEmpty().sortedByDescending { it.completedAt?.toEpochMilli() ?: Long.MIN_VALUE }

    /** The issues (`owner/name#123`) every open task was made from. */
    val linkedIssues: Set<String>
        get() = open.value?.tasks.orEmpty().mapNotNull { task -> task.github?.let { "${it.repo}#${it.number}" } }.toSet()

    /** A task of either loaded view, for its editor. */
    fun task(id: String): TaskRow? = (open.value?.tasks.orEmpty() + done.value?.tasks.orEmpty()).firstOrNull { it.id == id }

    fun show(view: TaskStatus) {
        this.view = view
        saved[VIEW] = view.raw
    }

    // Loading

    /** Loads the shown view. */
    suspend fun load(client: WorkspaceClient) {
        val target = view
        val update: (LoadState<TasksData>) -> Unit = { if (target == TaskStatus.Done) done = it else open = it }
        val state = if (target == TaskStatus.Done) done else open
        update(state.begin())
        try {
            val data = client.tasks(target)
            update((if (target == TaskStatus.Done) done else open).finish(data))
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            update((if (target == TaskStatus.Done) done else open).fail(error))
        }
    }

    /** After a change: the shown view reloads and the other is forgotten until it is shown. */
    suspend fun reloadAfterChange(client: WorkspaceClient) {
        if (view == TaskStatus.Done) open = LoadState.Idle else done = LoadState.Idle
        load(client)
    }

    // Changes

    /** Marks a task done or open; the server's words land in [actionError], and the task stays as it was. */
    suspend fun setDone(client: WorkspaceClient, task: TaskRow, done: Boolean) =
        change {
            client.setTaskDone(task.id, done)
            announce()
            reloadAfterChange(client)
        }

    suspend fun delete(client: WorkspaceClient, task: TaskRow) =
        change {
            client.deleteTask(task.id)
            announce()
            reloadAfterChange(client)
        }

    /** Adds a GitHub issue as a task; done there closes the issue. */
    suspend fun addIssue(client: WorkspaceClient, issue: GitHubIssue) =
        change {
            val result = client.taskFromIssue(issue)
            showToast(if (result.existed) "Already a task" else "Added as a task")
            if (!result.existed) announce()
            reloadAfterChange(client)
        }

    /** After an edit or a deletion in the editor. */
    suspend fun changed(client: WorkspaceClient) {
        announce()
        reloadAfterChange(client)
    }

    private suspend fun change(block: suspend () -> Unit) {
        actionError = null
        try {
            block()
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            actionError = failureMessage(error)
        }
    }

    /** The confirmation to show, once: a screen shown again does not show it a second time. */
    fun takeToast(): String? = toast.also { toast = null }

    private fun showToast(text: String) {
        toast = text
        toastCount += 1
    }

    /** The version of `ChangeSignal.planner` this model moved itself, which it need not read again for. */
    private var announcedVersion = -1

    /** Whether [version] of `ChangeSignal.planner` is the one this model's own change made. */
    fun announced(version: Int): Boolean = version == announcedVersion

    /** Tells Calendar, which shows the tasks due, that a task changed. */
    private fun announce() {
        ChangeSignal.planner.bump()
        announcedVersion = ChangeSignal.planner.version
    }

    /** Runs [block] in this model's scope, so a row that leaves the list does not cut it short. */
    fun launch(block: suspend () -> Unit): Job = viewModelScope.launch { block() }

    companion object {
        /** A long section shows this many rows until "Show all". */
        const val COLLAPSED_COUNT = 8

        private const val VIEW = "view"

        /** Overdue, today, upcoming, no date; within a group by due day, priority, then creation. */
        fun group(tasks: List<TaskRow>, today: DayKey): List<Grouped> {
            val buckets =
                tasks.groupBy { task ->
                    val due = task.dueOn
                    when {
                        due == null -> Bucket.NoDate
                        due < today -> Bucket.Overdue
                        due == today -> Bucket.Today
                        else -> Bucket.Upcoming
                    }
                }
            return Bucket.entries.mapNotNull { bucket ->
                buckets[bucket]?.takeIf { it.isNotEmpty() }?.let { Grouped(bucket, it.sortedWith(PlannerPriority.order)) }
            }
        }
    }
}
