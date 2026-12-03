package software.rivi.workspace.kit.models

import java.time.DateTimeException
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * A string enum the server may extend. Each one is a value class over its string with its known
 * values as constants, so a value a newer workspace sends decodes as itself instead of failing:
 * every `when` over one keeps an `else` for it.
 */
public interface WireEnum {
    /** The value as the wire writes it. */
    public val raw: String

    /** Whether this app knows the value. */
    public val isKnown: Boolean
}

/**
 * A day as the server writes it, `YYYY-MM-DD` in the reader's zone (a task's due day, a calendar
 * range). It stays a string on the wire; [date] gives that day's local midnight.
 */
@JvmInline
@Serializable
public value class DayKey(public val value: String) : Comparable<DayKey> {
    /** The day as a date, or null when the string is no day. */
    public fun localDate(): LocalDate? {
        val parts = value.split("-").map { it.toIntOrNull() }
        if (parts.size != 3) return null
        val (year, month, day) = parts
        if (year == null || month == null || day == null) return null
        return try {
            LocalDate.of(year, month, day)
        } catch (_: DateTimeException) {
            null
        }
    }

    /** Midnight at the start of this day in [zone], or null when the string is no day. */
    public fun date(zone: ZoneId = ZoneId.systemDefault()): Instant? =
        localDate()?.atStartOfDay(zone)?.toInstant()

    override fun compareTo(other: DayKey): Int = value.compareTo(other.value)

    override fun toString(): String = value

    public companion object {
        /** The day [instant] falls on in [zone]. */
        public fun of(instant: Instant, zone: ZoneId = ZoneId.systemDefault()): DayKey =
            of(instant.atZone(zone).toLocalDate())

        public fun of(date: LocalDate): DayKey =
            DayKey("%04d-%02d-%02d".format(date.year, date.monthValue, date.dayOfMonth))
    }
}

/**
 * A tool's input and output in the Assistant's parts, which the contract leaves open, are
 * [JsonElement]s; these read them the way the Swift package's `JSONValue` does.
 */
public operator fun JsonElement.get(key: String): JsonElement? = (this as? JsonObject)?.get(key)

/** The string, when this is a JSON string. */
public val JsonElement.stringValue: String?
    get() = (this as? JsonPrimitive)?.takeIf { it.isString }?.content
