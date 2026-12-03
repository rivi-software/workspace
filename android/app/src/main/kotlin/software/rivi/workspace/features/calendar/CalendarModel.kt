package software.rivi.workspace.features.calendar

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import java.time.DayOfWeek
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import software.rivi.workspace.app.ChangeSignal
import software.rivi.workspace.design.components.LoadState
import software.rivi.workspace.design.components.begin
import software.rivi.workspace.design.components.fail
import software.rivi.workspace.design.components.failureMessage
import software.rivi.workspace.design.components.finish
import software.rivi.workspace.kit.api.WorkspaceClient
import software.rivi.workspace.kit.api.endpoints.calendar
import software.rivi.workspace.kit.api.endpoints.deleteEvent
import software.rivi.workspace.kit.api.endpoints.respond
import software.rivi.workspace.kit.api.endpoints.setTaskDone
import software.rivi.workspace.kit.models.AttendeeStatus
import software.rivi.workspace.kit.models.CalendarData
import software.rivi.workspace.kit.models.DayKey
import software.rivi.workspace.kit.models.EventOccurrence
import software.rivi.workspace.kit.models.EventView
import software.rivi.workspace.kit.models.TaskRow

/**
 * Calendar's state: the selected day, the shown month, every month loaded so far, and the items placed on their days.
 * One `/calendar` call per month, a day of leeway each side. The selected day and the mode outlive the process
 * ([saved]); the months are read again.
 */
class CalendarModel(
    private val saved: SavedStateHandle,
    private val zone: ZoneId = ZoneId.systemDefault(),
    private val firstWeekday: DayOfWeek = PlannerDay.firstWeekday(),
) : ViewModel() {
    enum class Mode { Day, Week }

    var selectedDay: DayKey by mutableStateOf(saved.get<String>(DAY)?.let(::DayKey) ?: PlannerDay.today(zone))
        private set

    var shownMonth: PlannerMonth by mutableStateOf(PlannerMonth.containing(selectedDay))
        private set

    var mode: Mode by mutableStateOf(saved.get<String>(MODE)?.let { runCatching { Mode.valueOf(it) }.getOrNull() } ?: Mode.Day)
        private set

    /** The shown month's data. */
    var month: LoadState<CalendarData> by mutableStateOf(LoadState.Idle)
        private set

    /** What the last action (an answer, a deletion, a task marked done) said went wrong. */
    var actionError: String? by mutableStateOf(null)

    /** Every day's items, from every month in the cache. */
    var items: Map<DayKey, PlannerDayItems> by mutableStateOf(emptyMap())
        private set

    private val cache = HashMap<String, CalendarData>()

    val selectedItems: PlannerDayItems get() = items(selectedDay)

    /** The seven days of the selected day's week. */
    val weekDays: List<DayKey> get() = PlannerDay.week(selectedDay, firstWeekday)

    fun items(day: DayKey): PlannerDayItems = items[day] ?: PlannerDayItems.Empty

    /** The occurrence of an event on a day, the one starting at [start] when it repeats. */
    fun occurrence(eventId: String, day: DayKey, start: Instant?): EventOccurrence? {
        val shown = items(day)
        return (shown.allDay + shown.timed).firstOrNull { it.event.id == eventId && (start == null || it.start == start) }
    }

    /**
     * The event's occurrence nearest [near] on any loaded day: the event after an edit moved it off the day it was
     * opened on.
     */
    fun occurrenceAnywhere(eventId: String, near: Instant?): EventOccurrence? =
        items.values
            .asSequence()
            .flatMap { it.allDay.asSequence() + it.timed.asSequence() }
            .filter { it.event.id == eventId }
            .minByOrNull { if (near == null) 0L else kotlin.math.abs(it.start.toEpochMilli() - near.toEpochMilli()) }

    /** Whether the month [day] is in has been read. */
    fun hasMonth(day: DayKey): Boolean = PlannerMonth.containing(day).key in cache

    // Moving around

    /** Shows a month; the selection moves into it when it was elsewhere. A cached month shows at once and reloads. */
    fun show(month: PlannerMonth) {
        if (month == shownMonth) return
        shownMonth = month
        if (selectedDay !in month) {
            setSelected(if (month == PlannerMonth.current(zone)) PlannerDay.today(zone) else month.firstDay)
        }
        this.month = cache[month.key]?.let { LoadState.Loaded(it) } ?: LoadState.Idle
    }

    fun moveMonth(months: Int) = show(shownMonth.adding(months))

    fun select(day: DayKey) {
        setSelected(day)
        if (day !in shownMonth) show(PlannerMonth.containing(day))
    }

    fun goToToday() = select(PlannerDay.today(zone))

    fun changeMode(mode: Mode) {
        this.mode = mode
        saved[MODE] = mode.name
    }

    private fun setSelected(day: DayKey) {
        selectedDay = day
        saved[DAY] = day.value
    }

    // Loading

    /** Loads the shown month; what is cached stays on screen while it runs. */
    suspend fun load(client: WorkspaceClient) {
        val target = shownMonth
        month = month.begin()
        try {
            val data = fetch(client, target)
            if (target == shownMonth) month = month.finish(data)
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            if (target == shownMonth) month = month.fail(error)
        }
    }

    /**
     * Loads the months the selected week reaches into beyond the shown one, for the week list. A failure here shows
     * nothing: the shown month's own state carries the words.
     */
    suspend fun loadWeekNeighbors(client: WorkspaceClient) {
        val neighbors = weekDays.map(PlannerMonth::containing).toSet() - shownMonth
        for (neighbor in neighbors) {
            if (neighbor.key in cache) continue
            fetchQuietly(client, neighbor)
        }
    }

    /** Reads the month [day] is in when it is not cached: an event opened from a reminder, or after the process ended. */
    suspend fun ensureMonth(client: WorkspaceClient, day: DayKey) {
        val wanted = PlannerMonth.containing(day)
        if (wanted.key in cache) return
        if (wanted == shownMonth) load(client) else fetchQuietly(client, wanted)
    }

    /** After a change every cached month is stale: forget them and read the shown one again, and the week's neighbors. */
    suspend fun reloadAfterChange(client: WorkspaceClient) {
        cache.clear()
        load(client)
        if (mode == Mode.Week) loadWeekNeighbors(client)
    }

    private suspend fun fetch(client: WorkspaceClient, target: PlannerMonth): CalendarData {
        val data = client.calendar(target.loadFrom, target.loadTo)
        cache[target.key] = data
        items = PlannerDayItems.place(cache.values, zone)
        return data
    }

    private suspend fun fetchQuietly(client: WorkspaceClient, target: PlannerMonth) {
        try {
            fetch(client, target)
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            // The shown month's state says what went wrong; a neighbor stays unread until the next try.
        }
    }

    // Changes

    /** Answers an invitation; the event comes back as the server has it now. */
    suspend fun respond(client: WorkspaceClient, eventId: String, status: AttendeeStatus): EventView {
        val event = client.respond(eventId, status)
        reloadAfterChange(client)
        return event
    }

    suspend fun deleteEvent(client: WorkspaceClient, id: String) {
        client.deleteEvent(id)
        reloadAfterChange(client)
    }

    /** Marks a task due on the agenda done or open; the server's words land in [actionError]. */
    suspend fun setTaskDone(client: WorkspaceClient, task: TaskRow, done: Boolean) {
        actionError = null
        try {
            client.setTaskDone(task.id, done)
            announce()
            reloadAfterChange(client)
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            actionError = failureMessage(error)
        }
    }

    /** The version of `ChangeSignal.planner` this model moved itself, which it need not read again for. */
    private var announcedVersion = -1

    /** Whether [version] of `ChangeSignal.planner` is the one this model's own change made. */
    fun announced(version: Int): Boolean = version == announcedVersion

    /** Tells Tasks a task changed here, without this screen reading itself twice. */
    private fun announce() {
        ChangeSignal.planner.bump()
        announcedVersion = ChangeSignal.planner.version
    }

    /** Runs [block] in this model's scope, so leaving the screen does not cut it short. */
    fun launch(block: suspend () -> Unit): Job = viewModelScope.launch { block() }

    private companion object {
        const val DAY = "day"
        const val MODE = "mode"
    }
}
