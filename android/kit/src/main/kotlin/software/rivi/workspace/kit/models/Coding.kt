package software.rivi.workspace.kit.models

import java.net.URI
import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerializationException
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.descriptors.buildClassSerialDescriptor
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonEncoder
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/** Moments on the wire: ISO 8601 in UTC, with or without fractional seconds. */
public object Iso8601 {
    private val writer: DateTimeFormatter =
        DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'").withZone(ZoneOffset.UTC)

    /** An offset written without its colon (`+0100`), which `ISO_OFFSET_DATE_TIME` does not read. */
    private val bareOffset = Regex("([+-]\\d{2})(\\d{2})$")

    /** Reads `2026-11-06T09:30:00.000Z`, `2026-11-06T09:30:00Z` and an offset form of either. */
    public fun date(from: String): Instant? {
        val text = from.trim()
        val candidates = listOf(text, bareOffset.replace(text) { "${it.groupValues[1]}:${it.groupValues[2]}" })
        for (candidate in candidates) {
            try {
                return OffsetDateTime.parse(candidate, DateTimeFormatter.ISO_OFFSET_DATE_TIME).toInstant()
            } catch (_: DateTimeParseException) {
                continue
            }
        }
        return null
    }

    /** Writes a moment as the server does: UTC with milliseconds. */
    public fun string(from: Instant): String = writer.format(from)
}

/** Every `Instant` in the models goes through this, so the tolerant reading holds everywhere. */
public object InstantSerializer : KSerializer<Instant> {
    override val descriptor: SerialDescriptor =
        PrimitiveSerialDescriptor("software.rivi.workspace.kit.Instant", PrimitiveKind.STRING)

    override fun serialize(encoder: Encoder, value: Instant) {
        encoder.encodeString(Iso8601.string(value))
    }

    override fun deserialize(decoder: Decoder): Instant {
        val text = decoder.decodeString()
        return Iso8601.date(text) ?: throw SerializationException("Not an ISO 8601 moment: $text")
    }
}

/** A workspace's address in a kept sign-in, as its string. */
public object UriSerializer : KSerializer<URI> {
    override val descriptor: SerialDescriptor =
        PrimitiveSerialDescriptor("software.rivi.workspace.kit.URI", PrimitiveKind.STRING)

    override fun serialize(encoder: Encoder, value: URI) {
        encoder.encodeString(value.toString())
    }

    override fun deserialize(decoder: Decoder): URI {
        val text = decoder.decodeString()
        return try {
            URI(text)
        } catch (error: java.net.URISyntaxException) {
            throw SerializationException("Not an address: ${error.reason}")
        }
    }
}

/**
 * The JSON of every answer and request body. Unknown keys are skipped, so a field a newer
 * workspace adds never fails a decode; a null field is left out of a request, as Swift's
 * synthesized coding does, and the few the contract wants as `null` write it themselves.
 */
@OptIn(ExperimentalSerializationApi::class)
public val WorkspaceJson: Json = Json {
    ignoreUnknownKeys = true
    explicitNulls = false
    encodeDefaults = true
}

/**
 * Percent-encoding for query strings and form bodies: everything but the unreserved characters
 * (RFC 3986) is escaped, a space as `%20`, so a `+` in a search term stays a plus.
 */
public object PercentEncoding {
    private const val UNRESERVED = "-._~"
    private const val HEX = "0123456789ABCDEF"

    public fun encode(value: String): String {
        val out = StringBuilder(value.length)
        for (byte in value.encodeToByteArray()) {
            val code = byte.toInt() and 0xFF
            val char = code.toChar()
            if (code < 0x80 && (char.isLetterOrDigit() || char in UNRESERVED)) {
                out.append(char)
            } else {
                out.append('%').append(HEX[code shr 4]).append(HEX[code and 0x0F])
            }
        }
        return out.toString()
    }

    /** `a=1&b=two%20words`, in the order given, null values left out. */
    public fun query(items: List<Pair<String, String?>>): String =
        items.mapNotNull { (key, value) -> value?.let { "${encode(key)}=${encode(it)}" } }.joinToString("&")

    /** An `application/x-www-form-urlencoded` body. */
    public fun form(items: List<Pair<String, String>>): ByteArray = query(items).encodeToByteArray()
}

/**
 * A request body written as a JSON object by hand: the shapes whose contract wants a field as
 * `null` rather than left out ([WorkspaceJson] leaves every other null out). A [JsonNull] inside
 * the object is written as it is.
 */
public abstract class JsonObjectSerializer<T>(name: String) : KSerializer<T> {
    override val descriptor: SerialDescriptor = buildClassSerialDescriptor(name)

    protected abstract fun toJson(value: T): JsonObject

    protected abstract fun fromJson(json: JsonObject): T

    override fun serialize(encoder: Encoder, value: T) {
        val json = encoder as? JsonEncoder ?: throw SerializationException("${descriptor.serialName} is JSON only")
        json.encodeJsonElement(toJson(value))
    }

    override fun deserialize(decoder: Decoder): T {
        val json = decoder as? JsonDecoder ?: throw SerializationException("${descriptor.serialName} is JSON only")
        val element = json.decodeJsonElement()
        return fromJson(element as? JsonObject ?: throw SerializationException("Not an object: ${descriptor.serialName}"))
    }

    /** A string field, or null when it is missing or `null`. */
    protected fun JsonObject.string(key: String): String? = (get(key) as? JsonPrimitive)?.contentOrNull

    /** A string field, or null when it is missing or `null`, as [JsonNull] for the explicit ones. */
    protected fun String?.orJsonNull(): JsonElement = this?.let(::JsonPrimitive) ?: JsonNull
}
