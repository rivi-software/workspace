package software.rivi.workspace.features.calendar

import android.text.format.DateFormat
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLocale
import java.time.DayOfWeek
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.format.TextStyle
import java.util.Locale
import software.rivi.workspace.kit.models.DayKey

/**
 * How this phone writes days and times: its zone, its language, and its 12 or 24 hour clock. [skeleton] turns the
 * fields wanted into the locale's pattern (Android's `getBestDateTimePattern`); a test passes [FALLBACK_PATTERNS].
 */
class PlannerFormat(
    val zone: ZoneId = ZoneId.systemDefault(),
    val locale: Locale = Locale.getDefault(),
    val hour24: Boolean = false,
    private val skeleton: (String, Locale) -> String = { wanted, inLocale -> DateFormat.getBestDateTimePattern(inLocale, wanted) },
) {
    private val formatters = HashMap<String, DateTimeFormatter>()

    private fun pattern(wanted: String): DateTimeFormatter =
        formatters.getOrPut(wanted) { DateTimeFormatter.ofPattern(skeleton(wanted, locale), locale) }

    val today: DayKey get() = PlannerDay.today(zone)

    val firstWeekday: DayOfWeek get() = PlannerDay.firstWeekday(locale)

    /** "November 2026". */
    fun monthTitle(month: PlannerMonth): String = pattern("MMMMy").format(PlannerDay.date(month.firstDay, zone))

    /** "Mon" for the grid's header, and "Monday" for TalkBack. */
    fun weekday(day: DayOfWeek, full: Boolean = false): String =
        day.getDisplayName(if (full) TextStyle.FULL_STANDALONE else TextStyle.SHORT_STANDALONE, locale)

    /** The time of day: "9:41 AM", or "09:41" on a 24 hour phone. */
    fun clock(instant: Instant): String = pattern(if (hour24) "Hm" else "hm").format(instant.atZone(zone))

    /** "Mon, Nov 10" in the locale's order. */
    fun shortLabel(day: DayKey): String = day.localDate()?.let { pattern("EEEMMMd").format(it) } ?: day.value

    /** "Monday, November 10, 2026". */
    fun longLabel(day: DayKey): String =
        day.localDate()?.let { DateTimeFormatter.ofLocalizedDate(FormatStyle.FULL).withLocale(locale).format(it) } ?: day.value

    /** "Nov 10, 2026": a repeat's last day, a task's completion. */
    fun mediumDate(day: DayKey): String =
        day.localDate()?.let { DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale).format(it) } ?: day.value

    /** "Today", "Tomorrow", "Yesterday", else the short label, with the year when it is another. */
    fun relativeLabel(day: DayKey, today: DayKey = this.today): String {
        when (PlannerDay.distance(today, day)) {
            0 -> return "Today"
            1 -> return "Tomorrow"
            -1 -> return "Yesterday"
        }
        val date = day.localDate() ?: return day.value
        if (date.year == today.localDate()?.year) return shortLabel(day)
        return pattern("EEEMMMdy").format(date)
    }

    /** A task's due label: "Today", "Tomorrow", "3 days overdue", else the day. */
    fun dueLabel(day: DayKey, today: DayKey = this.today): String {
        val gap = PlannerDay.distance(today, day)
        if (gap < 0) return if (gap == -1) "1 day overdue" else "${-gap} days overdue"
        return relativeLabel(day, today)
    }

    /** "09:00 to 10:00" on one day; with the days when the span crosses one. */
    fun span(start: Instant, end: Instant): String {
        val (startDay, endDay) = PlannerDay.timedDays(start, end, zone)
        if (startDay == endDay) return "${clock(start)} to ${clock(end)}"
        return "${shortLabel(startDay)}, ${clock(start)} to ${shortLabel(endDay)}, ${clock(end)}"
    }

    /** The days of an all-day event, read as UTC dates: the day, or "Mon, Nov 10 to Wed, Nov 12". */
    fun allDaySpan(start: Instant, end: Instant): String {
        val (first, last) = PlannerDay.allDayDates(start, end)
        if (first == last) return longLabel(first)
        return "${shortLabel(first)} to ${shortLabel(last)}"
    }

    /** When an event happens, as its screen heads it: the day and the hours, or "All day" and its days. */
    fun whenLabel(allDay: Boolean, start: Instant, end: Instant): String {
        if (allDay) return "All day, ${allDaySpan(start, end)}"
        val (startDay, endDay) = PlannerDay.timedDays(start, end, zone)
        if (startDay == endDay) return "${longLabel(startDay)}, ${span(start, end)}"
        return span(start, end)
    }

    companion object {
        /** Fixed English patterns for the tests, where Android's own are not there. */
        val FALLBACK_PATTERNS: (String, Locale) -> String = { wanted, _ ->
            when (wanted) {
                "MMMMy" -> "MMMM y"
                "Hm" -> "HH:mm"
                "hm" -> "h:mm a"
                "EEEMMMd" -> "EEE, MMM d"
                "EEEMMMdy" -> "EEE, MMM d, y"
                else -> wanted
            }
        }
    }
}

/** The phone's way of writing days and times, read again when its language or clock setting changes. */
@Composable
fun rememberPlannerFormat(): PlannerFormat {
    val context = LocalContext.current
    val locale = LocalLocale.current.platformLocale
    val hour24 = DateFormat.is24HourFormat(context)
    val zone = ZoneId.systemDefault()
    return remember(locale, hour24, zone) { PlannerFormat(zone, locale, hour24) }
}
