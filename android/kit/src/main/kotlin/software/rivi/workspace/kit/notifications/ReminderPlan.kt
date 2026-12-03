package software.rivi.workspace.kit.notifications

import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale
import kotlinx.serialization.Serializable
import software.rivi.workspace.kit.models.AttendeeStatus
import software.rivi.workspace.kit.models.DayKey
import software.rivi.workspace.kit.models.EventOccurrence
import software.rivi.workspace.kit.models.TaskRow

/** What the person chose for the reminders the app schedules on the phone itself. */
@Serializable
public data class ReminderSettings(
    /** A reminder before each timed event, and on the morning of an all-day one. */
    val events: Boolean = false,
    /** How long before a timed event starts; 0 is when it starts. */
    val eventLeadMinutes: Int = 10,
    /** A morning reminder of the open tasks due that day. */
    val tasks: Boolean = false,
    /** The morning reminders' time: all-day events and the tasks due that day. */
    val morningHour: Int = 8,
    val morningMinute: Int = 0,
) {
    public companion object {
        /** The leads the settings offer, in minutes. */
        public val leads: List<Int> = listOf(0, 5, 10, 15, 30, 60)

        /** The lead in words: "10 minutes", "1 hour". */
        public fun leadWords(minutes: Int): String {
            if (minutes > 0 && minutes % 60 == 0) {
                val hours = minutes / 60
                return if (hours == 1) "1 hour" else "$hours hours"
            }
            return if (minutes == 1) "1 minute" else "$minutes minutes"
        }
    }
}

/** A local notification to schedule: when, what it says, and where a tap opens the app. */
public data class PlannedReminder(
    /** The request's identifier, under [ReminderPlan.IDENTIFIER_PREFIX]. */
    val id: String,
    val fireAt: Instant,
    val title: String,
    val subtitle: String,
    val body: String,
    /** Groups reminders of a kind (a notification channel or group). */
    val group: String,
    val route: NotificationRoute,
)

/**
 * The reminders for the coming days from the events and tasks the app loaded: one before each
 * timed event the person has not declined, one on the morning of an all-day event's first day,
 * and one each morning that has open tasks due. Nothing in the past; at most [LIMIT], soonest
 * first, so the app keeps a bounded number of alarms pending.
 */
public object ReminderPlan {
    public const val IDENTIFIER_PREFIX: String = "reminder."
    public const val LIMIT: Int = 60

    /** How far ahead the app plans: it plans again each time it comes to the front. */
    public const val HORIZON_DAYS: Long = 7

    /** Plans in [zone], the reader's, and writes the times as [locale] does. */
    public fun plan(
        events: List<EventOccurrence>,
        tasks: List<TaskRow>,
        settings: ReminderSettings,
        now: Instant,
        zone: ZoneId,
        locale: Locale = Locale.getDefault(),
    ): List<PlannedReminder> {
        val horizon = now.atZone(zone).plusDays(HORIZON_DAYS).toInstant()
        val planned = mutableListOf<PlannedReminder>()
        if (settings.events) planned += events.mapNotNull { eventReminder(it, settings, zone, locale) }
        if (settings.tasks) planned += taskReminders(tasks, settings, now, zone)
        return planned
            .filter { it.fireAt > now && it.fireAt <= horizon }
            .sortedWith(compareBy<PlannedReminder> { it.fireAt }.thenBy { it.id })
            .take(LIMIT)
    }

    /** The morning reminders' moment on a day, in [zone]. */
    internal fun morning(day: DayKey, settings: ReminderSettings, zone: ZoneId): Instant? =
        day.localDate()?.atTime(settings.morningHour, settings.morningMinute)?.atZone(zone)?.toInstant()

    private fun eventReminder(
        occurrence: EventOccurrence,
        settings: ReminderSettings,
        zone: ZoneId,
        locale: Locale,
    ): PlannedReminder? {
        val event = occurrence.event
        if (event.myStatus == AttendeeStatus.Declined) return null
        val title = event.title.ifEmpty { "Untitled event" }
        val id = "${IDENTIFIER_PREFIX}event.${occurrence.key}"

        if (event.allDay) {
            // An all-day event's days are UTC midnights, read as dates, never through the zone.
            val day = DayKey.of(occurrence.start, ZoneOffset.UTC)
            val fireAt = morning(day, settings, zone) ?: return null
            return PlannedReminder(
                id, fireAt, title, event.location, "All day today", "calendar",
                NotificationRoute.Event(event.id, day, occurrence.start),
            )
        }

        val lead = maxOf(0, settings.eventLeadMinutes)
        val fireAt = occurrence.start.minusSeconds(lead * 60L)
        val at = DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withLocale(locale).withZone(zone).format(occurrence.start)
        val body = if (lead == 0) "Starting now, at $at" else "In ${ReminderSettings.leadWords(lead)}, at $at"
        return PlannedReminder(
            id, fireAt, title, event.location, body, "calendar",
            NotificationRoute.Event(event.id, DayKey.of(occurrence.start, zone), occurrence.start),
        )
    }

    private fun taskReminders(
        tasks: List<TaskRow>,
        settings: ReminderSettings,
        now: Instant,
        zone: ZoneId,
    ): List<PlannedReminder> {
        val today = DayKey.of(now, zone)
        val byDay = tasks.filter { !it.isDone }.mapNotNull { task -> task.dueOn?.let { it to task } }.groupBy({ it.first }, { it.second })
        return byDay.mapNotNull { (day, due) ->
            if (day < today) return@mapNotNull null
            val fireAt = morning(day, settings, zone) ?: return@mapNotNull null
            val titles = due.map { it.title }.sorted()
            PlannedReminder(
                id = "${IDENTIFIER_PREFIX}tasks.${day.value}",
                fireAt = fireAt,
                title = if (titles.size == 1) "Due today" else "${titles.size} tasks due today",
                subtitle = "",
                body = listed(titles),
                group = "tasks",
                route = NotificationRoute.Tasks(day),
            )
        }
    }

    /** "Send the invoice, Call Ada and 2 more". */
    private fun listed(titles: List<String>): String {
        val shown = titles.take(3).joinToString(", ")
        val rest = titles.size - 3
        return if (rest > 0) "$shown and $rest more" else shown
    }
}
