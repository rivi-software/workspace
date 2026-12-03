package software.rivi.workspace.design.components

import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.TextStyle
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale
import kotlin.math.abs

/**
 * A moment as a mail list shows it: "Now", the time today, the weekday this week, the day and month this year, the
 * full date before that. TalkBack reads the full date and time.
 */
@Composable
fun RelativeDateText(
    instant: Instant,
    modifier: Modifier = Modifier,
    color: Color = Color.Unspecified,
    style: TextStyle = LocalTextStyle.current,
) {
    val now = Instant.now()
    Text(
        RelativeDates.label(instant, now),
        modifier = modifier.clearAndSetSemantics { contentDescription = RelativeDates.spoken(instant) },
        color = color,
        // Figures of one width, so a column of times lines up.
        style = style.copy(fontFeatureSettings = "tnum"),
        maxLines = 1,
    )
}

/** The words [RelativeDateText] shows, apart from Compose so they are tested with a fixed clock. */
object RelativeDates {
    fun label(
        instant: Instant,
        now: Instant,
        zone: ZoneId = ZoneId.systemDefault(),
        locale: Locale = Locale.getDefault(),
        skeleton: (String, Locale) -> String = { wanted, inLocale -> android.text.format.DateFormat.getBestDateTimePattern(inLocale, wanted) },
    ): String {
        val seconds = abs(now.epochSecond - instant.epochSecond)
        if (seconds < 60) return "Now"
        val date = instant.atZone(zone)
        val today = now.atZone(zone)
        if (date.toLocalDate() == today.toLocalDate()) return time(date, locale)
        if (seconds < 6 * 86_400) return DateTimeFormatter.ofPattern("EEE", locale).format(date)
        val pattern = if (date.year == today.year) "MMMd" else "yMMMd"
        return DateTimeFormatter.ofPattern(skeleton(pattern, locale), locale).format(date)
    }

    /** "Dec 2, 2026, 9:41 AM": the whole moment, for TalkBack and a detail line. */
    fun spoken(instant: Instant, zone: ZoneId = ZoneId.systemDefault(), locale: Locale = Locale.getDefault()): String =
        DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT).withLocale(locale).format(instant.atZone(zone))

    /** The time of day as the locale writes it: "9:41 AM", "09:41". */
    fun time(date: ZonedDateTime, locale: Locale = Locale.getDefault()): String =
        DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withLocale(locale).format(date)
}
