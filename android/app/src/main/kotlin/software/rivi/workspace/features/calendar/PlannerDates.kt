package software.rivi.workspace.features.calendar

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters
import java.time.temporal.WeekFields
import java.util.Locale
import software.rivi.workspace.kit.models.DayKey

// Days and months for Calendar and Tasks. A day is a `DayKey` in the reader's zone, counted as a date, so no day is 23
// or 25 hours long across a change of clocks; only an all-day event's dates are read in UTC.

/** A month of the grid, with its days and the range it loads. */
data class PlannerMonth(val year: Int, val month: Int) {
    private val yearMonth: YearMonth get() = YearMonth.of(year, month)

    /** `YYYY-MM`: the cache's key and the prefix of every day in the month. */
    val key: String get() = "%04d-%02d".format(year, month)

    val firstDay: DayKey get() = day(1)

    val dayCount: Int get() = yearMonth.lengthOfMonth()

    /** Day [number] of this month. */
    fun day(number: Int): DayKey = DayKey("%04d-%02d-%02d".format(year, month, number))

    /** Empty cells before the first day, for a week that starts on [firstWeekday]. */
    fun leadingBlanks(firstWeekday: DayOfWeek): Int = (yearMonth.atDay(1).dayOfWeek.value - firstWeekday.value + 7) % 7

    fun adding(months: Int): PlannerMonth = yearMonth.plusMonths(months.toLong()).let { PlannerMonth(it.year, it.monthValue) }

    operator fun contains(day: DayKey): Boolean = day.value.startsWith("$key-")

    /** What `/calendar` is asked for: the month with a day of leeway each side, `to` excluded (33 days at most). */
    val loadFrom: DayKey get() = PlannerDay.adding(-1, firstDay)
    val loadTo: DayKey get() = PlannerDay.adding(1, adding(1).firstDay)

    companion object {
        /** The month [day] falls in. */
        fun containing(day: DayKey): PlannerMonth {
            val parts = day.value.split("-").map { it.toIntOrNull() }
            return PlannerMonth(parts.getOrNull(0) ?: 1970, (parts.getOrNull(1) ?: 1).coerceIn(1, 12))
        }

        fun current(zone: ZoneId = ZoneId.systemDefault()): PlannerMonth = containing(PlannerDay.today(zone))
    }
}

/** Days in the reader's zone. */
object PlannerDay {
    fun today(zone: ZoneId = ZoneId.systemDefault()): DayKey = DayKey.of(Instant.now(), zone)

    fun adding(days: Int, day: DayKey): DayKey = day.localDate()?.plusDays(days.toLong())?.let(DayKey::of) ?: day

    /** [from] through [to], both included, capped at a year. */
    fun days(from: DayKey, through: DayKey): List<DayKey> {
        val start = from.localDate() ?: return emptyList()
        val end = through.localDate() ?: return emptyList()
        val days = mutableListOf<DayKey>()
        var date = start
        while (!date.isAfter(end) && days.size < 366) {
            days += DayKey.of(date)
            date = date.plusDays(1)
        }
        return days
    }

    /** How many days [to] lies after [from]; negative when before. */
    fun distance(from: DayKey, to: DayKey): Int {
        val start = from.localDate() ?: return 0
        val end = to.localDate() ?: return 0
        return ChronoUnit.DAYS.between(start, end).toInt()
    }

    /** The day a week starts on where the person lives. */
    fun firstWeekday(locale: Locale = Locale.getDefault()): DayOfWeek = WeekFields.of(locale).firstDayOfWeek

    /** The seven days of the week [day] falls in, from [firstWeekday]. */
    fun week(day: DayKey, firstWeekday: DayOfWeek = firstWeekday()): List<DayKey> {
        val date = day.localDate() ?: return listOf(day)
        val first = date.with(TemporalAdjusters.previousOrSame(firstWeekday))
        return (0L until 7L).map { DayKey.of(first.plusDays(it)) }
    }

    /** The weekdays in the grid's order, from [firstWeekday]. */
    fun weekdays(firstWeekday: DayOfWeek = firstWeekday()): List<DayOfWeek> = (0L until 7L).map { firstWeekday.plus(it) }

    /** The last moment of [day] in [zone], just before the next one starts: a repeat's last day as the server reads it. */
    fun end(day: DayKey, zone: ZoneId = ZoneId.systemDefault()): Instant? = adding(1, day).date(zone)?.minusSeconds(1)

    /** The day a moment falls on in [zone]. */
    fun of(instant: Instant, zone: ZoneId = ZoneId.systemDefault()): DayKey = DayKey.of(instant, zone)

    /** The date an all-day event's UTC midnight stands for, whatever the phone's zone. */
    fun utc(instant: Instant): DayKey = DayKey.of(instant, ZoneOffset.UTC)

    /** The UTC midnight that starts [day], how an all-day event's bounds go to the server. */
    fun utcMidnight(day: DayKey): Instant? = day.localDate()?.atStartOfDay(ZoneOffset.UTC)?.toInstant()

    /**
     * The first and the last date of an all-day event, read from its UTC midnights: the end is the midnight after the
     * last day, so an event of one day ends on the next one.
     */
    fun allDayDates(start: Instant, end: Instant): Pair<DayKey, DayKey> {
        val first = utc(start)
        val afterLast = utc(end)
        val last = if (afterLast > first) adding(-1, afterLast) else first
        return first to last
    }

    /**
     * The local days a timed moment span touches in [zone]: an event that ends at midnight stays on its own day, and one
     * past midnight shows on each day it reaches.
     */
    fun timedDays(start: Instant, end: Instant, zone: ZoneId = ZoneId.systemDefault()): Pair<DayKey, DayKey> {
        val first = of(start, zone)
        val lastMoment = if (end.isAfter(start)) end.minusSeconds(1) else start
        val last = of(lastMoment, zone).let { if (it < first) first else it }
        return first to last
    }

    /** A date as a `LocalDate`, today when the string is no day. */
    fun date(day: DayKey, zone: ZoneId = ZoneId.systemDefault()): LocalDate = day.localDate() ?: LocalDate.now(zone)
}
