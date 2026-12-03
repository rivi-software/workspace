@file:UseSerializers(InstantSerializer::class)

package software.rivi.workspace.kit.models

import java.time.Instant
import java.time.ZoneId
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.UseSerializers
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

@JvmInline
@Serializable
public value class EventRepeat(override val raw: String) : WireEnum {
    override val isKnown: Boolean get() = raw in KNOWN

    override fun toString(): String = raw

    public companion object {
        public val None: EventRepeat = EventRepeat("none")
        public val Daily: EventRepeat = EventRepeat("daily")
        public val Weekly: EventRepeat = EventRepeat("weekly")
        public val Monthly: EventRepeat = EventRepeat("monthly")
        public val Yearly: EventRepeat = EventRepeat("yearly")
        public val all: List<EventRepeat> = listOf(None, Daily, Weekly, Monthly, Yearly)
        private val KNOWN = all.map { it.raw }.toSet()
    }
}

@JvmInline
@Serializable
public value class AttendeeStatus(override val raw: String) : WireEnum {
    override val isKnown: Boolean get() = raw in KNOWN

    override fun toString(): String = raw

    public companion object {
        public val NeedsAction: AttendeeStatus = AttendeeStatus("needs-action")
        public val Accepted: AttendeeStatus = AttendeeStatus("accepted")
        public val Declined: AttendeeStatus = AttendeeStatus("declined")
        private val KNOWN = setOf(NeedsAction.raw, Accepted.raw, Declined.raw)
    }
}

@Serializable
public data class Attendee(public val id: String, public val name: String, public val status: AttendeeStatus)

/**
 * `POST /calendar/events` and `PUT /calendar/events/:id`. An all-day event's `startsAt` and
 * `endsAt` are the UTC midnights of its first day and the day after its last. `timeZone` is the
 * IANA zone it was made in, the reader's by default; `attendees` are colleagues' ids. A null
 * field is left out of the body.
 */
@Serializable
public data class EventInput(
    public val title: String,
    public val description: String? = null,
    public val location: String? = null,
    public val startsAt: Instant,
    public val endsAt: Instant,
    public val allDay: Boolean = false,
    public val timeZone: String? = ZoneId.systemDefault().id,
    public val repeat: EventRepeat? = null,
    public val repeatUntil: Instant? = null,
    public val attendees: List<String>? = null,
)

@Serializable
public data class EventView(
    public val id: String,
    public val owner: Person,
    public val mine: Boolean,
    public val title: String,
    public val description: String,
    public val location: String,
    public val startsAt: Instant,
    public val endsAt: Instant,
    public val allDay: Boolean,
    public val timeZone: String,
    public val repeat: EventRepeat,
    public val repeatUntil: Instant? = null,
    public val attendees: List<Attendee>,
    public val myStatus: AttendeeStatus? = null,
    public val updatedAt: Instant,
)

/**
 * One time a repeating event happens: the event's fields with `key`, `start` and `end` beside
 * them in the same object, which is why it has a serializer of its own.
 */
@Serializable(with = EventOccurrence.Serializer::class)
public data class EventOccurrence(
    public val event: EventView,
    public val key: String,
    public val start: Instant,
    public val end: Instant,
) {
    public val id: String get() = key

    internal object Serializer : JsonObjectSerializer<EventOccurrence>("EventOccurrence") {
        override fun toJson(value: EventOccurrence): JsonObject {
            val event = WorkspaceJson.encodeToJsonElement(EventView.serializer(), value.event) as JsonObject
            return JsonObject(
                event +
                    mapOf(
                        "key" to JsonPrimitive(value.key),
                        "start" to JsonPrimitive(Iso8601.string(value.start)),
                        "end" to JsonPrimitive(Iso8601.string(value.end)),
                    ),
            )
        }

        override fun fromJson(json: JsonObject): EventOccurrence =
            EventOccurrence(
                event = WorkspaceJson.decodeFromJsonElement(EventView.serializer(), json),
                key = json.string("key") ?: throw SerializationException("An occurrence without its key"),
                start = moment(json, "start"),
                end = moment(json, "end"),
            )

        private fun moment(json: JsonObject, key: String): Instant {
            val text = json.string(key) ?: throw SerializationException("An occurrence without its $key")
            return Iso8601.date(text) ?: throw SerializationException("Not an ISO 8601 moment: $text")
        }
    }
}

/** `GET /calendar?from&to`: `to` excluded. */
@Serializable
public data class CalendarData(
    public val from: DayKey,
    public val to: DayKey,
    public val events: List<EventOccurrence>,
    public val tasks: List<TaskRow>,
    public val colleagues: List<Colleague>,
)

@Serializable
public data class EventResult(public val ok: Boolean, public val event: EventView)

/** `POST /calendar/events/:id/respond`. */
@Serializable
public data class RespondRequest(public val status: AttendeeStatus)
