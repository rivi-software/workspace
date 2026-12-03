package software.rivi.workspace.features.calendar

import java.time.ZoneId
import software.rivi.workspace.kit.models.CalendarData
import software.rivi.workspace.kit.models.DayKey
import software.rivi.workspace.kit.models.EventOccurrence
import software.rivi.workspace.kit.models.TaskPriority
import software.rivi.workspace.kit.models.TaskRow

/** A task's priority as a rank, and the open list's order. */
object PlannerPriority {
    fun rank(priority: TaskPriority): Int =
        when (priority) {
            TaskPriority.High -> 0
            TaskPriority.Normal -> 1
            TaskPriority.Low -> 2
            else -> 3
        }

    /** Due day first (none last), then priority, then creation. */
    val order: Comparator<TaskRow> =
        compareBy<TaskRow> { it.dueOn?.value ?: "9999-99-99" }
            .thenBy { rank(it.priority) }
            .thenBy { it.createdAt }
}

/** What one day holds, in the agenda's order: all-day events, timed events, tasks due. */
data class PlannerDayItems(
    val allDay: List<EventOccurrence> = emptyList(),
    val timed: List<EventOccurrence> = emptyList(),
    val tasks: List<TaskRow> = emptyList(),
) {
    val isEmpty: Boolean get() = allDay.isEmpty() && timed.isEmpty() && tasks.isEmpty()
    val count: Int get() = allDay.size + timed.size + tasks.size

    companion object {
        val Empty: PlannerDayItems = PlannerDayItems()

        private val byStart = compareBy<EventOccurrence>({ it.start }, { it.event.title })

        /**
         * Places every item of the loaded months on its days. Months overlap by their leeway days, so an occurrence or
         * a task seen twice counts once.
         */
        fun place(months: Collection<CalendarData>, zone: ZoneId = ZoneId.systemDefault()): Map<DayKey, PlannerDayItems> {
            val allDay = HashMap<DayKey, MutableList<EventOccurrence>>()
            val timed = HashMap<DayKey, MutableList<EventOccurrence>>()
            val tasks = HashMap<DayKey, MutableList<TaskRow>>()
            val seenOccurrences = HashSet<String>()
            val seenTasks = HashSet<String>()
            for (month in months) {
                for (occurrence in month.events) {
                    if (!seenOccurrences.add(occurrence.key)) continue
                    val target = if (occurrence.event.allDay) allDay else timed
                    for (day in days(occurrence, zone)) target.getOrPut(day) { mutableListOf() } += occurrence
                }
                for (task in month.tasks) {
                    if (!seenTasks.add(task.id)) continue
                    val due = task.dueOn ?: continue
                    tasks.getOrPut(due) { mutableListOf() } += task
                }
            }
            return (allDay.keys + timed.keys + tasks.keys).associateWith { day ->
                PlannerDayItems(
                    allDay = allDay[day].orEmpty().sortedWith(byStart),
                    timed = timed[day].orEmpty().sortedWith(byStart),
                    tasks = tasks[day].orEmpty().sortedWith(PlannerPriority.order),
                )
            }
        }

        /** The days an occurrence touches: an all-day one by its UTC dates, a timed one by each local day it reaches. */
        fun days(occurrence: EventOccurrence, zone: ZoneId = ZoneId.systemDefault()): List<DayKey> {
            val (first, last) =
                if (occurrence.event.allDay) {
                    PlannerDay.allDayDates(occurrence.start, occurrence.end)
                } else {
                    PlannerDay.timedDays(occurrence.start, occurrence.end, zone)
                }
            return PlannerDay.days(first, last)
        }
    }
}
