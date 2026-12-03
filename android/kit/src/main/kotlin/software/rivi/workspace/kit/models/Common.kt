package software.rivi.workspace.kit.models

import kotlinx.serialization.Serializable

/** A mail address with the name beside it, when there is one. */
@Serializable
public data class Address(public val email: String, public val name: String? = null) {
    /** The name, or the address when there is none. */
    public val displayName: String
        get() = if (!name.isNullOrEmpty()) name else email

    /** `Ada Lovelace <ada@acme.com>`, the form the send and draft endpoints take in their lists. */
    public val typed: String
        get() = if (!name.isNullOrEmpty()) "$name <$email>" else email
}

/** The label palette: a text color and a soft fill per name. */
@JvmInline
@Serializable
public value class LabelColor(override val raw: String) : WireEnum {
    override val isKnown: Boolean get() = raw in KNOWN

    override fun toString(): String = raw

    public companion object {
        public val Gray: LabelColor = LabelColor("gray")
        public val Red: LabelColor = LabelColor("red")
        public val Orange: LabelColor = LabelColor("orange")
        public val Amber: LabelColor = LabelColor("amber")
        public val Green: LabelColor = LabelColor("green")
        public val Teal: LabelColor = LabelColor("teal")
        public val Blue: LabelColor = LabelColor("blue")
        public val Violet: LabelColor = LabelColor("violet")
        public val Pink: LabelColor = LabelColor("pink")
        public val all: List<LabelColor> = listOf(Gray, Red, Orange, Amber, Green, Teal, Blue, Violet, Pink)
        private val KNOWN = all.map { it.raw }.toSet()
    }
}

@Serializable
public data class LabelRef(public val id: String, public val name: String, public val color: LabelColor)

/** Someone named by id: an owner, a sharer. */
@Serializable
public data class Person(public val id: String, public val name: String)

/** A colleague in the workspace, with their address. */
@Serializable
public data class Colleague(public val id: String, public val name: String, public val email: String)

/** `{ ok: true }`. */
@Serializable
public data class OKResponse(public val ok: Boolean)

/** `{ ok: true, count }`. */
@Serializable
public data class CountResponse(public val ok: Boolean, public val count: Int)

/** `{ ok: false, error }`, the shape of every problem. */
@Serializable
public data class Problem(
    public val ok: Boolean? = null,
    public val error: String? = null,
    /** What kind of refusal it is, where a client acts on it: `two_factor_required` (`403`). */
    public val code: String? = null,
) {
    public companion object {
        /**
         * The `code` of a `403` for a session signed in with one factor while the workspace requires
         * two: the session is of no use until the person signs in again with a second factor.
         */
        public const val TWO_FACTOR_REQUIRED: String = "two_factor_required"

        /** The body as a problem, or null when it is none. */
        internal fun from(body: ByteArray): Problem? =
            try {
                WorkspaceJson.decodeFromString(serializer(), body.decodeToString())
            } catch (_: IllegalArgumentException) {
                null
            }

        /** Whether an answer is that `403`. */
        internal fun owesSecondFactor(body: ByteArray, status: Int): Boolean =
            status == 403 && from(body)?.code == TWO_FACTOR_REQUIRED
    }
}

/** `{ ids }`, the body of the actions on a selection. */
@Serializable
public data class IdsRequest(public val ids: List<String>)
