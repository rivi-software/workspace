package software.rivi.workspace.features.calendar

import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import software.rivi.workspace.kit.models.DayKey
import software.rivi.workspace.kit.models.EventInput
import software.rivi.workspace.kit.models.EventRepeat
import software.rivi.workspace.kit.models.EventView

/**
 * What the event editor holds: the fields as the person sets them, the moments as wall-clock times in the phone's
 * zone, the way the pickers show them. [input] turns it into what the server takes: an all-day event as the UTC
 * midnights of its first day and the day after its last, a timed one as its moments in [zone].
 */
data class EventDraft(
    val title: String = "",
    val location: String = "",
    val details: String = "",
    val allDay: Boolean = false,
    val start: LocalDateTime,
    val end: LocalDateTime,
    val repeat: EventRepeat = EventRepeat.None,
    val hasRepeatUntil: Boolean = false,
    val repeatUntil: LocalDate,
    val invitees: Set<String> = emptySet(),
) {
    /** A new start keeps the event's length, and moves the end along only when the end would no longer follow it. */
    fun withStart(newStart: LocalDateTime): EventDraft {
        val length = Duration.between(start, end).let { if (allDay) it.coerceAtLeast(Duration.ZERO) else it.coerceAtLeast(HOUR) }
        val newEnd = if (!end.isAfter(newStart)) newStart.plus(length) else end
        return copy(start = newStart, end = newEnd)
    }

    fun withEnd(newEnd: LocalDateTime): EventDraft = copy(end = newEnd)

    /** Turning all day off gives an event that ends where it starts an hour. */
    fun withAllDay(on: Boolean): EventDraft {
        val newEnd = if (!on && !end.isAfter(start)) start.plus(HOUR) else end
        return copy(allDay = on, end = newEnd)
    }

    fun toggling(invitee: String): EventDraft = copy(invitees = if (invitee in invitees) invitees - invitee else invitees + invitee)

    val canSave: Boolean get() = title.isNotBlank()

    /** What the server takes, or the words that say what is missing. */
    fun input(zone: ZoneId): Result {
        val trimmed = title.trim()
        if (trimmed.isEmpty()) return Result.Invalid("Give the event a title.")
        val startsAt: Instant
        val endsAt: Instant
        if (allDay) {
            val firstDay = DayKey.of(start.toLocalDate())
            val lastDay = DayKey.of(end.toLocalDate()).let { if (it < firstDay) firstDay else it }
            val first = PlannerDay.utcMidnight(firstDay)
            val afterLast = PlannerDay.utcMidnight(PlannerDay.adding(1, lastDay))
            if (first == null || afterLast == null) return Result.Invalid("Those days could not be read.")
            startsAt = first
            endsAt = afterLast
        } else {
            if (!end.isAfter(start)) return Result.Invalid("The end must come after the start.")
            startsAt = start.atZone(zone).toInstant()
            endsAt = end.atZone(zone).toInstant()
        }
        val until = if (repeat != EventRepeat.None && hasRepeatUntil) PlannerDay.end(DayKey.of(repeatUntil), zone) else null
        return Result.Valid(
            EventInput(
                title = trimmed,
                description = details,
                location = location,
                startsAt = startsAt,
                endsAt = endsAt,
                allDay = allDay,
                timeZone = zone.id,
                repeat = repeat,
                repeatUntil = until,
                attendees = invitees.sorted(),
            ),
        )
    }

    sealed interface Result {
        data class Valid(val input: EventInput) : Result

        data class Invalid(val message: String) : Result
    }

    companion object {
        private val HOUR: Duration = Duration.ofHours(1)

        /** A new event on [day] at the next full hour, for an hour; on the last hour of a day it stays on that day. */
        fun new(day: DayKey, zone: ZoneId, now: Instant = Instant.now()): EventDraft {
            val hour = (now.atZone(zone).hour + 1).coerceAtMost(23)
            val start = PlannerDay.date(day, zone).atTime(LocalTime.of(hour, 0))
            val end = start.plus(HOUR)
            return EventDraft(start = start, end = end, repeatUntil = end.toLocalDate())
        }

        /** The editor's fields for an event that exists: an all-day one by its UTC dates, a timed one in [zone]. */
        fun of(event: EventView, zone: ZoneId): EventDraft {
            val (start, end) =
                if (event.allDay) {
                    val (first, last) = PlannerDay.allDayDates(event.startsAt, event.endsAt)
                    PlannerDay.date(first, zone).atStartOfDay() to PlannerDay.date(last, zone).atStartOfDay()
                } else {
                    LocalDateTime.ofInstant(event.startsAt, zone) to LocalDateTime.ofInstant(event.endsAt, zone)
                }
            return EventDraft(
                title = event.title,
                location = event.location,
                details = event.description,
                allDay = event.allDay,
                start = start,
                end = end,
                repeat = event.repeat,
                hasRepeatUntil = event.repeatUntil != null,
                repeatUntil = event.repeatUntil?.let { LocalDateTime.ofInstant(it, zone).toLocalDate() } ?: end.toLocalDate(),
                invitees = event.attendees.map { it.id }.toSet(),
            )
        }
    }
}
