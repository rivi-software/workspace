package software.rivi.workspace.features.calendar

import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import software.rivi.workspace.kit.models.DayKey
import software.rivi.workspace.kit.models.EventRepeat

class EventDraftTest {
    private val amsterdam = ZoneId.of("Europe/Amsterdam")

    private fun valid(draft: EventDraft) = (draft.input(amsterdam) as EventDraft.Result.Valid).input

    @Test fun startsANewEventAtTheNextFullHourOnTheDay() {
        val draft = EventDraft.new(DayKey("2026-12-10"), amsterdam, now = Instant.parse("2026-12-03T08:20:00Z"))
        assertEquals(LocalDateTime.of(2026, 12, 10, 10, 0), draft.start)
        assertEquals(LocalDateTime.of(2026, 12, 10, 11, 0), draft.end)
        val late = EventDraft.new(DayKey("2026-12-10"), amsterdam, now = Instant.parse("2026-12-03T22:40:00Z"))
        assertEquals(LocalDateTime.of(2026, 12, 10, 23, 0), late.start)
    }

    @Test fun movesTheEndAlongWithTheStart() {
        val draft = EventDraft.new(DayKey("2026-12-10"), amsterdam, now = Instant.parse("2026-12-03T08:20:00Z")).copy(title = "Review")
        val later = draft.withStart(LocalDateTime.of(2026, 12, 10, 15, 0))
        assertEquals(LocalDateTime.of(2026, 12, 10, 16, 0), later.end)
        val earlier = draft.withStart(LocalDateTime.of(2026, 12, 10, 9, 0))
        assertEquals("An end still after the start stays", draft.end, earlier.end)
        val allDayOff = draft.copy(allDay = true, end = draft.start).withAllDay(false)
        assertEquals(draft.start.plusHours(1), allDayOff.end)
    }

    @Test fun sendsATimedEventAsItsMomentsInTheZone() {
        val draft =
            EventDraft.new(DayKey("2026-10-25"), amsterdam, now = Instant.parse("2026-10-20T08:00:00Z"))
                .copy(title = "  Planning  ", start = LocalDateTime.of(2026, 10, 25, 10, 0), end = LocalDateTime.of(2026, 10, 25, 11, 0))
        val input = valid(draft)
        assertEquals("Planning", input.title)
        assertEquals(Instant.parse("2026-10-25T09:00:00Z"), input.startsAt)
        assertEquals(Instant.parse("2026-10-25T10:00:00Z"), input.endsAt)
        assertEquals("Europe/Amsterdam", input.timeZone)
        assertEquals(false, input.allDay)
        assertNull(input.repeatUntil)
    }

    @Test fun sendsAnAllDayEventAsUtcMidnights() {
        val draft =
            EventDraft.new(DayKey("2026-11-10"), amsterdam)
                .copy(title = "Offsite", allDay = true, start = LocalDateTime.of(2026, 11, 10, 9, 0), end = LocalDateTime.of(2026, 11, 12, 9, 0))
        val input = valid(draft)
        assertEquals(Instant.parse("2026-11-10T00:00:00Z"), input.startsAt)
        assertEquals(Instant.parse("2026-11-13T00:00:00Z"), input.endsAt)
        assertEquals(true, input.allDay)
        // And reads it back as the same days, whatever the zone.
        val event = PlannerSamples.event("ev_1", "Offsite", "2026-11-10T00:00:00Z", "2026-11-13T00:00:00Z", allDay = true)
        val again = EventDraft.of(event, ZoneId.of("America/Los_Angeles"))
        assertEquals(LocalDate.of(2026, 11, 10), again.start.toLocalDate())
        assertEquals(LocalDate.of(2026, 11, 12), again.end.toLocalDate())
    }

    @Test fun endsARepeatAtTheLastSecondOfItsDay() {
        val draft =
            EventDraft.new(DayKey("2026-11-10"), amsterdam)
                .copy(title = "Standup", repeat = EventRepeat.Weekly, hasRepeatUntil = true, repeatUntil = LocalDate.of(2026, 12, 15))
        assertEquals(Instant.parse("2026-12-15T22:59:59Z"), valid(draft).repeatUntil)
        assertNull("No repeat, no end to it", valid(draft.copy(repeat = EventRepeat.None)).repeatUntil)
    }

    @Test fun saysWhatIsMissing() {
        val draft = EventDraft.new(DayKey("2026-11-10"), amsterdam)
        assertEquals(EventDraft.Result.Invalid("Give the event a title."), draft.copy(title = " ").input(amsterdam))
        assertEquals(
            EventDraft.Result.Invalid("The end must come after the start."),
            draft.copy(title = "Call", end = draft.start).input(amsterdam),
        )
        assertEquals(listOf("u_2", "u_3"), valid(draft.copy(title = "Call").toggling("u_3").toggling("u_2")).attendees)
        assertEquals(emptySet<String>(), draft.toggling("u_2").toggling("u_2").invitees)
    }
}
