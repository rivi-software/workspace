package software.rivi.workspace.features.calendar

import java.time.Instant
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import software.rivi.workspace.kit.models.CalendarData
import software.rivi.workspace.kit.models.DayKey
import software.rivi.workspace.kit.models.TaskPriority

class PlannerItemsTest {
    private val losAngeles = ZoneId.of("America/Los_Angeles")

    @Test fun placesEachItemOnItsDaysOnce() {
        val allDay = PlannerSamples.occurrence("ev_1", "Offsite", "2026-11-10T00:00:00Z", "2026-11-12T00:00:00Z", allDay = true)
        val late = PlannerSamples.occurrence("ev_2", "Release", "2026-11-11T06:00:00Z", "2026-11-11T07:30:00Z")
        val early = PlannerSamples.occurrence("ev_3", "Standup", "2026-11-10T17:00:00Z", "2026-11-10T17:15:00Z")
        val high = PlannerSamples.task("tk_1", "Ship", "2026-11-10", TaskPriority.High)
        val low = PlannerSamples.task("tk_2", "Tidy", "2026-11-10", TaskPriority.Low)
        val october = CalendarData(DayKey("2026-09-30"), DayKey("2026-11-02"), listOf(allDay), listOf(low), emptyList())
        val november = CalendarData(DayKey("2026-10-31"), DayKey("2026-12-02"), listOf(allDay, late, early), listOf(low, high), emptyList())

        val items = PlannerDayItems.place(listOf(october, november), losAngeles)

        // The all-day event keeps its UTC dates in Los Angeles; the release at 22:00 there falls on the 10th.
        val tenth = items.getValue(DayKey("2026-11-10"))
        assertEquals(listOf("ev_1"), tenth.allDay.map { it.event.id })
        assertEquals(listOf("ev_3", "ev_2"), tenth.timed.map { it.event.id })
        assertEquals(listOf("tk_1", "tk_2"), tenth.tasks.map { it.id })
        assertEquals(5, tenth.count)
        assertEquals(listOf("ev_1"), items.getValue(DayKey("2026-11-11")).allDay.map { it.event.id })
        assertTrue(items.getValue(DayKey("2026-11-11")).timed.isEmpty())
        assertTrue(DayKey("2026-11-12") !in items)
    }

    @Test fun ordersOpenTasksByDayThenPriorityThenAge() {
        val tasks =
            listOf(
                PlannerSamples.task("a", "No day", null, TaskPriority.High),
                PlannerSamples.task("b", "Later", "2026-12-10", TaskPriority.High),
                PlannerSamples.task("c", "Soon, low", "2026-12-04", TaskPriority.Low),
                PlannerSamples.task("d", "Soon, high", "2026-12-04", TaskPriority.High),
                PlannerSamples.task("e", "Soon, high, newer", "2026-12-04", TaskPriority.High, created = Instant.parse("2026-12-02T00:00:00Z")),
            )
        assertEquals(listOf("d", "e", "c", "b", "a"), tasks.sortedWith(PlannerPriority.order).map { it.id })
    }
}
