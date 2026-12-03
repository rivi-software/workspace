package software.rivi.workspace.features.mail

import java.time.Duration
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import software.rivi.workspace.design.components.RelativeDates

/** A moment the snooze menu offers. */
data class MailSnoozePreset(val id: String, val title: String, val at: Instant)

/** The moments the snooze menu offers, on the reader's clock: the console's `snoozePresets`. */
object MailSnooze {
    private const val MORNING = 8
    private const val EVENING = 18
    private val SOON_ENOUGH: Duration = Duration.ofMinutes(90)
    private val THREE_HOURS: Duration = Duration.ofHours(3)

    fun presets(now: Instant = Instant.now(), zone: ZoneId = ZoneId.systemDefault()): List<MailSnoozePreset> {
        val local = now.atZone(zone)
        val presets = mutableListOf<MailSnoozePreset>()
        // Later today: the evening, or three hours on when the evening is near or gone.
        val eveningToday = at(local, 0, EVENING)
        val laterToday =
            if (Duration.between(now, eveningToday.toInstant()) > SOON_ENOUGH) eveningToday else local.plus(THREE_HOURS)
        if (laterToday.toLocalDate() == local.toLocalDate()) {
            presets += MailSnoozePreset("later", "Later today", laterToday.toInstant())
        }
        presets += MailSnoozePreset("tomorrow", "Tomorrow morning", at(local, 1, MORNING).toInstant())
        // Sunday is 0, as the console counts; this weekend is Saturday morning, from Saturday on the next one.
        val day = local.dayOfWeek.value % 7
        val toSaturday = if (day == 6) 7 else 6 - day
        presets += MailSnoozePreset("weekend", "This weekend", at(local, toSaturday, MORNING).toInstant())
        val toMonday = if (day == 0) 1 else 8 - day
        presets += MailSnoozePreset("week", "Next week", at(local, toMonday, MORNING).toInstant())
        val seen = mutableSetOf<Instant>()
        return presets.filter { seen.add(it.at) }
    }

    /** Tomorrow morning: where the date picker starts. */
    fun defaultCustom(now: Instant = Instant.now(), zone: ZoneId = ZoneId.systemDefault()): Instant =
        at(now.atZone(zone), 1, MORNING).toInstant()

    private fun at(base: ZonedDateTime, days: Int, hour: Int): ZonedDateTime =
        base.toLocalDate().plusDays(days.toLong()).atTime(LocalTime.of(hour, 0)).atZone(base.zone)

    /**
     * "Today, 6:00 PM", "Tomorrow, 8:00 AM", "Sat, 8:00 AM" or "Nov 8, 8:00 AM": a snooze moment as the row and the menu
     * show it.
     */
    fun label(
        instant: Instant,
        now: Instant = Instant.now(),
        zone: ZoneId = ZoneId.systemDefault(),
        locale: Locale = Locale.getDefault(),
        skeleton: (String, Locale) -> String = { wanted, inLocale ->
            android.text.format.DateFormat.getBestDateTimePattern(inLocale, wanted)
        },
    ): String {
        val date = instant.atZone(zone)
        val today = now.atZone(zone).toLocalDate()
        val time = RelativeDates.time(date, locale)
        if (date.toLocalDate() == today) return "Today, $time"
        if (date.toLocalDate() == today.plusDays(1)) return "Tomorrow, $time"
        if (Duration.between(now, instant) < Duration.ofDays(7)) {
            return "${DateTimeFormatter.ofPattern("EEE", locale).format(date)}, $time"
        }
        val pattern = if (date.year == now.atZone(zone).year) "MMMd" else "yMMMd"
        return "${DateTimeFormatter.ofPattern(skeleton(pattern, locale), locale).format(date)}, $time"
    }
}
