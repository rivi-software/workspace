package software.rivi.workspace.features.calendar

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import software.rivi.workspace.design.components.failureMessage
import software.rivi.workspace.kit.api.WorkspaceClient
import software.rivi.workspace.kit.api.endpoints.createEvent
import software.rivi.workspace.kit.api.endpoints.updateEvent
import software.rivi.workspace.kit.models.DayKey
import software.rivi.workspace.kit.models.EventRepeat
import software.rivi.workspace.kit.models.EventView

/**
 * The event editor's state, kept through a rotation: the draft, the event it changes (none for a new one), and the
 * save or deletion on its way. The save runs in this model's scope, so a rotation does not cut it short; [outcome]
 * tells the screen it is done; the job each answers lets a test wait for it.
 */
class EventEditorModel(
    /** Where the draft is kept too, so what was typed comes back when Android ended the app in the background. */
    private val saved: SavedStateHandle,
    private val zone: ZoneId = ZoneId.systemDefault(),
) : ViewModel() {
    sealed interface Outcome {
        data class Saved(val event: EventView) : Outcome

        data object Deleted : Outcome
    }

    var draft: EventDraft? by mutableStateOf(null)
        private set

    var existing: EventView? by mutableStateOf(null)
        private set

    var error: String? by mutableStateOf(null)
        private set

    var busy: Boolean by mutableStateOf(false)
        private set

    var outcome: Outcome? by mutableStateOf(null)
        private set

    /** Starts on [event], or on a new event on [day]; a model already started keeps what the person typed. */
    fun begin(event: EventView?, day: DayKey?, now: Instant = Instant.now()) {
        if (draft != null) return
        existing = event
        draft = restored() ?: if (event != null) EventDraft.of(event, zone) else EventDraft.new(day ?: PlannerDay.today(zone), zone, now)
    }

    fun update(change: (EventDraft) -> EventDraft) {
        val next = draft?.let(change) ?: return
        draft = next
        saved[KEY_DRAFT] =
            arrayListOf(
                next.title, next.location, next.details, next.allDay.toString(), next.start.toString(), next.end.toString(),
                next.repeat.raw, next.hasRepeatUntil.toString(), next.repeatUntil.toString(), next.invitees.joinToString(","),
            )
    }

    private fun restored(): EventDraft? {
        val kept = saved.get<ArrayList<String>>(KEY_DRAFT)?.takeIf { it.size == DRAFT_FIELDS } ?: return null
        return runCatching {
            EventDraft(
                title = kept[0], location = kept[1], details = kept[2], allDay = kept[3].toBoolean(),
                start = LocalDateTime.parse(kept[4]), end = LocalDateTime.parse(kept[5]), repeat = EventRepeat(kept[6]),
                hasRepeatUntil = kept[7].toBoolean(), repeatUntil = LocalDate.parse(kept[8]),
                invitees = kept[9].split(",").filter { it.isNotEmpty() }.toSet(),
            )
        }.getOrNull()
    }

    /** Saves the draft, then runs [after] (Calendar reading itself again) before [outcome] says it is done. */
    fun save(client: WorkspaceClient, after: suspend () -> Unit = {}): Job? {
        val current = draft ?: return null
        if (busy) return null
        val input =
            when (val result = current.input(zone)) {
                is EventDraft.Result.Invalid -> {
                    error = result.message
                    return null
                }
                is EventDraft.Result.Valid -> result.input
            }
        return run {
            val id = existing?.id
            val saved = if (id != null) client.updateEvent(id, input) else client.createEvent(input)
            after()
            outcome = Outcome.Saved(saved)
        }
    }

    /** Deletes the event through [delete] (Calendar's model, which reads itself again). */
    fun delete(delete: suspend () -> Unit): Job? {
        if (busy || existing == null) return null
        return run {
            delete()
            outcome = Outcome.Deleted
        }
    }

    /** Forgets everything, for the next event. */
    fun reset() {
        saved.remove<ArrayList<String>>(KEY_DRAFT)
        draft = null
        existing = null
        error = null
        busy = false
        outcome = null
    }

    private fun run(block: suspend () -> Unit): Job {
        busy = true
        error = null
        return viewModelScope.launch {
            try {
                block()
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
        const val KEY_DRAFT = "eventDraft"
        const val DRAFT_FIELDS = 10
    }
}
