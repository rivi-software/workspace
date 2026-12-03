package software.rivi.workspace.features.tasks

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import software.rivi.workspace.design.components.failureMessage
import software.rivi.workspace.kit.api.WorkspaceClient
import software.rivi.workspace.kit.api.endpoints.createTask
import software.rivi.workspace.kit.api.endpoints.deleteTask
import software.rivi.workspace.kit.api.endpoints.updateTask
import software.rivi.workspace.kit.models.DayKey
import software.rivi.workspace.kit.models.DueDay
import software.rivi.workspace.kit.models.TaskInput
import software.rivi.workspace.kit.models.TaskPriority
import software.rivi.workspace.kit.models.TaskRow

/** What the task editor holds. The due day is a date, sent as a `DayKey`, never a moment. */
data class TaskDraft(
    val title: String = "",
    val notes: String = "",
    val hasDue: Boolean = false,
    val due: LocalDate,
    val priority: TaskPriority = TaskPriority.Normal,
) {
    val canSave: Boolean get() = title.isNotBlank()

    /**
     * What the server takes. A due day turned off on a task that had one is sent as an explicit null, which clears it;
     * on a task that had none it is left out.
     */
    fun input(existing: TaskRow?): TaskInput {
        val dueOn =
            when {
                hasDue -> DueDay.On(DayKey.of(due))
                existing?.dueOn == null -> DueDay.Unchanged
                else -> DueDay.Cleared
            }
        return TaskInput(title = title.trim(), notes = notes, dueOn = dueOn, priority = priority)
    }

    companion object {
        fun of(task: TaskRow?, zone: ZoneId = ZoneId.systemDefault()): TaskDraft =
            TaskDraft(
                title = task?.title.orEmpty(),
                notes = task?.notes.orEmpty(),
                hasDue = task?.dueOn != null,
                due = task?.dueOn?.localDate() ?: LocalDate.now(zone),
                priority = knownPriority(task?.priority ?: TaskPriority.Normal),
            )

        /** The picker knows three priorities; another word from the server shows as normal. */
        fun knownPriority(priority: TaskPriority): TaskPriority = if (priority in TaskPriority.all) priority else TaskPriority.Normal
    }
}

/**
 * The task editor's state, kept through a rotation: the draft, the task it changes (none for a new one), and the save
 * or deletion on its way, which runs in this model's scope. [finished] tells the screen it is done. The draft is kept
 * in [saved] too, so what was typed comes back when Android ended the app in the background.
 */
class TaskEditorModel(private val saved: SavedStateHandle) : ViewModel() {
    var draft: TaskDraft? by mutableStateOf(null)
        private set

    var existing: TaskRow? by mutableStateOf(null)
        private set

    var error: String? by mutableStateOf(null)
        private set

    var busy: Boolean by mutableStateOf(false)
        private set

    var finished: Boolean by mutableStateOf(false)
        private set

    /** Starts on [task], or on a new one; a model already started keeps what the person typed. */
    fun begin(task: TaskRow?) {
        if (draft != null) return
        existing = task
        draft = restored() ?: TaskDraft.of(task)
    }

    fun update(change: (TaskDraft) -> TaskDraft) {
        val next = draft?.let(change) ?: return
        draft = next
        saved[KEY_DRAFT] = arrayListOf(next.title, next.notes, next.hasDue.toString(), next.due.toString(), next.priority.raw)
    }

    private fun restored(): TaskDraft? {
        val kept = saved.get<ArrayList<String>>(KEY_DRAFT)?.takeIf { it.size == DRAFT_FIELDS } ?: return null
        val due = runCatching { LocalDate.parse(kept[3]) }.getOrNull() ?: return null
        return TaskDraft(kept[0], kept[1], kept[2].toBoolean(), due, TaskPriority(kept[4]))
    }

    /** Saves the draft, then runs [after] (the list reading itself again) before [finished] says it is done. */
    fun save(client: WorkspaceClient, after: suspend () -> Unit = {}): Job? {
        val current = draft ?: return null
        if (busy || !current.canSave) return null
        return run {
            val input = current.input(existing)
            val id = existing?.id
            if (id != null) client.updateTask(id, input) else client.createTask(input)
            after()
        }
    }

    fun delete(client: WorkspaceClient, after: suspend () -> Unit = {}): Job? {
        val id = existing?.id ?: return null
        if (busy) return null
        return run {
            client.deleteTask(id)
            after()
        }
    }

    /** Forgets everything, for the next task. */
    fun reset() {
        saved.remove<ArrayList<String>>(KEY_DRAFT)
        draft = null
        existing = null
        error = null
        busy = false
        finished = false
    }

    private fun run(block: suspend () -> Unit): Job {
        busy = true
        error = null
        return viewModelScope.launch {
            try {
                block()
                finished = true
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                error = failureMessage(failure)
            } finally {
                busy = false
            }
        }
    }

    private companion object {
        const val KEY_DRAFT = "taskDraft"
        const val DRAFT_FIELDS = 5
    }
}
