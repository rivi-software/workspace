package software.rivi.workspace.features.calendar

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import software.rivi.workspace.kit.models.DayKey

class PlannerDatesTest {
    private val amsterdam = ZoneId.of("Europe/Amsterdam")
    private val format = PlannerFormat(amsterdam, Locale.US, hour24 = true, skeleton = PlannerFormat.FALLBACK_PATTERNS)

    private fun day(value: String) = DayKey(value)

    private fun at(value: String) = Instant.parse(value)

    @Test fun countsDaysAsDatesAcrossTheChangesOfClock() {
        // Summer time starts on March 29, 2026 and ends on October 25 in Amsterdam: those days are 23 and 25 hours long.
        assertEquals(day("2026-03-30"), PlannerDay.adding(1, day("2026-03-29")))
        assertEquals(day("2026-10-26"), PlannerDay.adding(1, day("2026-10-25")))
        assertEquals(1, PlannerDay.distance(day("2026-03-29"), day("2026-03-30")))
        assertEquals(7, PlannerDay.distance(day("2026-10-22"), day("2026-10-29")))
        assertEquals(listOf("2026-03-28", "2026-03-29", "2026-03-30"), PlannerDay.days(day("2026-03-28"), day("2026-03-30")).map { it.value })
        assertEquals(day("2027-01-01"), PlannerDay.adding(1, day("2026-12-31")))
    }

    @Test fun endsADayAtItsOwnLastSecondInTheZone() {
        assertEquals(at("2026-03-29T21:59:59Z"), PlannerDay.end(day("2026-03-29"), amsterdam))
        assertEquals(at("2026-10-25T22:59:59Z"), PlannerDay.end(day("2026-10-25"), amsterdam))
    }

    @Test fun keepsATimedEventOnTheLocalDaysItTouches() {
        // 00:30 CET to 03:30 CEST, over the hour that does not exist.
        assertEquals(day("2026-03-29") to day("2026-03-29"), PlannerDay.timedDays(at("2026-03-28T23:30:00Z"), at("2026-03-29T01:30:00Z"), amsterdam))
        // An event that ends at midnight stays on its own day.
        assertEquals(day("2026-11-10") to day("2026-11-10"), PlannerDay.timedDays(at("2026-11-10T22:00:00Z"), at("2026-11-10T23:00:00Z"), amsterdam))
        // One that runs from late on the 10th into the small hours of the 12th touches three days.
        assertEquals(day("2026-11-10") to day("2026-11-12"), PlannerDay.timedDays(at("2026-11-10T21:00:00Z"), at("2026-11-12T01:00:00Z"), amsterdam))
        // The same moments read in New York fall a day apart.
        assertEquals(
            day("2026-11-10") to day("2026-11-11"),
            PlannerDay.timedDays(at("2026-11-10T21:00:00Z"), at("2026-11-12T01:00:00Z"), ZoneId.of("America/New_York")),
        )
    }

    @Test fun readsAnAllDayEventAsItsUtcDatesInEveryZone() {
        val start = at("2026-11-10T00:00:00Z")
        val end = at("2026-11-13T00:00:00Z")
        val expected = day("2026-11-10") to day("2026-11-12")
        assertEquals(expected, PlannerDay.allDayDates(start, end))
        for (zone in listOf("America/Los_Angeles", "Pacific/Auckland", "Europe/Amsterdam")) {
            val shown = PlannerFormat(ZoneId.of(zone), Locale.US, skeleton = PlannerFormat.FALLBACK_PATTERNS)
            assertEquals("Tue, Nov 10 to Thu, Nov 12", shown.allDaySpan(start, end))
        }
        assertEquals("Tuesday, November 10, 2026", format.allDaySpan(start, at("2026-11-11T00:00:00Z")))
        // A one-day event whose end is its start still names its day.
        assertEquals(day("2026-11-10") to day("2026-11-10"), PlannerDay.allDayDates(start, start))
    }

    @Test fun startsTheWeekWhereThePersonLives() {
        assertEquals(DayOfWeek.SUNDAY, PlannerDay.firstWeekday(Locale.US))
        assertEquals(DayOfWeek.MONDAY, PlannerDay.firstWeekday(Locale.GERMANY))
        assertEquals("2026-11-29", PlannerDay.week(day("2026-12-03"), DayOfWeek.SUNDAY).first().value)
        assertEquals("2026-11-30", PlannerDay.week(day("2026-12-03"), DayOfWeek.MONDAY).first().value)
        assertEquals("2026-12-06", PlannerDay.week(day("2026-12-03"), DayOfWeek.MONDAY).last().value)
        assertEquals(listOf(DayOfWeek.SATURDAY, DayOfWeek.SUNDAY), PlannerDay.weekdays(DayOfWeek.SATURDAY).take(2))
        // December 2026 starts on a Tuesday.
        val december = PlannerMonth(2026, 12)
        assertEquals(2, december.leadingBlanks(DayOfWeek.SUNDAY))
        assertEquals(1, december.leadingBlanks(DayOfWeek.MONDAY))
        assertEquals(3, december.leadingBlanks(DayOfWeek.SATURDAY))
    }

    @Test fun loadsAMonthWithADayOfLeewayEachSide() {
        val november = PlannerMonth.containing(day("2026-11-17"))
        assertEquals(PlannerMonth(2026, 11), november)
        assertEquals("2026-10-31", november.loadFrom.value)
        assertEquals("2026-12-02", november.loadTo.value)
        assertTrue(PlannerDay.distance(november.loadFrom, november.loadTo) <= 64)
        assertEquals(PlannerMonth(2027, 1), PlannerMonth(2026, 12).adding(1))
        assertEquals(PlannerMonth(2025, 12), PlannerMonth(2026, 1).adding(-1))
        assertEquals(28, PlannerMonth(2026, 2).dayCount)
        assertTrue(day("2026-11-30") in november)
        assertTrue(day("2026-12-01") !in november)
        assertEquals("November 2026", format.monthTitle(november))
    }

    @Test fun writesDaysAndTimesAsTheAgendaDoes() {
        val today = day("2026-12-03")
        assertEquals("Today", format.relativeLabel(today, today))
        assertEquals("Tomorrow", format.relativeLabel(day("2026-12-04"), today))
        assertEquals("Yesterday", format.relativeLabel(day("2026-12-02"), today))
        assertEquals("Thu, Dec 10", format.relativeLabel(day("2026-12-10"), today))
        assertEquals("Mon, Jan 4, 2027", format.relativeLabel(day("2027-01-04"), today))
        assertEquals("1 day overdue", format.dueLabel(day("2026-12-02"), today))
        assertEquals("3 days overdue", format.dueLabel(day("2026-11-30"), today))
        assertEquals("09:00 to 10:00", format.span(at("2026-12-03T08:00:00Z"), at("2026-12-03T09:00:00Z")))
        assertEquals(
            "Thu, Dec 3, 23:00 to Fri, Dec 4, 01:00",
            format.span(at("2026-12-03T22:00:00Z"), at("2026-12-04T00:00:00Z")),
        )
        assertEquals(
            "Thursday, December 3, 2026, 09:00 to 10:00",
            format.whenLabel(false, at("2026-12-03T08:00:00Z"), at("2026-12-03T09:00:00Z")),
        )
        val twelveHour = PlannerFormat(ZoneOffset.UTC, Locale.US, hour24 = false, skeleton = PlannerFormat.FALLBACK_PATTERNS)
        assertEquals("9:41 AM", twelveHour.clock(at("2026-12-03T09:41:00Z")).replace(' ', ' '))
    }

    @Test fun takesAWallClockTimeOnTheDayOfAChangeOfClock() {
        val before = LocalDateTime.of(2026, 10, 24, 10, 0).atZone(amsterdam).toInstant()
        val after = LocalDateTime.of(2026, 10, 25, 10, 0).atZone(amsterdam).toInstant()
        assertEquals(at("2026-10-24T08:00:00Z"), before)
        assertEquals(at("2026-10-25T09:00:00Z"), after)
        assertEquals(day("2026-10-25"), PlannerDay.of(after, amsterdam))
    }
}
