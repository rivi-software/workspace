@file:UseSerializers(InstantSerializer::class)

package software.rivi.workspace.kit.models

import java.time.Instant
import java.util.Base64
import kotlinx.serialization.Serializable
import kotlinx.serialization.UseSerializers

// The composer's shapes, beside Mail.kt so neither file grows past a screen's reading.

@JvmInline
@Serializable
public value class ComposeMode(override val raw: String) : WireEnum {
    override val isKnown: Boolean get() = raw in KNOWN

    override fun toString(): String = raw

    public companion object {
        public val New: ComposeMode = ComposeMode("new")
        public val Reply: ComposeMode = ComposeMode("reply")
        public val Forward: ComposeMode = ComposeMode("forward")
        private val KNOWN = setOf(New.raw, Reply.raw, Forward.raw)
    }
}

/** `GET /mail/compose?reply=<messageId>&mode=`. */
public enum class ReplyMode(public val raw: String) {
    Reply("reply"),
    All("all"),
    Forward("forward"),
}

/** Where a composer starts from. */
public sealed interface ComposeSource {
    public data object Blank : ComposeSource

    public data class Reply(val messageId: String, val mode: ReplyMode) : ComposeSource

    public data class Draft(val id: String) : ComposeSource

    public data class To(val address: String) : ComposeSource
}

@Serializable
public data class MailSignature(
    public val id: String,
    public val name: String,
    public val text: String,
    public val html: String? = null,
)

@Serializable
public data class PrefillFile(
    public val id: String,
    public val filename: String,
    public val contentType: String,
    public val size: Long,
)

@Serializable
public data class ComposePrefill(
    public val draftId: String? = null,
    public val threadId: String? = null,
    public val inReplyToId: String? = null,
    public val mode: ComposeMode,
    public val from: String,
    public val to: String,
    public val cc: String,
    public val bcc: String,
    public val subject: String,
    public val text: String,
    public val html: String,
    public val signatureId: String? = null,
    public val files: List<PrefillFile>,
    public val pgpSign: Boolean = false,
    public val pgpEncrypt: Boolean = false,
)

/** Whether the person has an OpenPGP key, and whether Settings → Mail signs every message. */
@Serializable
public data class ComposePgp(public val hasKey: Boolean, public val signByDefault: Boolean)

/** `GET /mail/compose`. */
@Serializable
public data class ComposeData(
    public val froms: List<Address>,
    public val signatures: List<MailSignature>,
    public val prefill: ComposePrefill,
    public val undoSendSeconds: Int,
    public val pgp: ComposePgp? = null,
)

/** A file sent with a message, its bytes as base64. */
@Serializable
public data class OutgoingFile(
    public val filename: String,
    public val contentType: String,
    public val base64: String,
) {
    public companion object {
        public fun of(filename: String, contentType: String, data: ByteArray): OutgoingFile =
            OutgoingFile(filename, contentType, Base64.getEncoder().encodeToString(data))
    }
}

/**
 * `POST /mail/send`: `to`, `cc` and `bcc` are typed lists (`Ada <ada@acme.com>, bob@acme.com`),
 * `from` one of `ComposeData.froms`, the address alone or its `typed` form, `draftId` deletes the
 * draft once sent. The files together are at most 20 MB. `pgpSign` and `pgpEncrypt` are left out
 * unless set, so the workspace's own default holds.
 */
@Serializable
public data class SendRequest(
    public val from: String,
    public val to: String,
    public val cc: String = "",
    public val bcc: String = "",
    public val subject: String,
    public val text: String,
    public val inReplyToId: String? = null,
    public val signatureId: String? = null,
    public val draftId: String? = null,
    public val files: List<OutgoingFile>? = null,
    public val pgpSign: Boolean? = null,
    public val pgpEncrypt: Boolean? = null,
)

@Serializable
public data class SendResult(public val ok: Boolean, public val threadId: String)

/** `POST /mail/drafts`: with `id` it updates that draft. */
@Serializable
public data class DraftRequest(
    public val id: String? = null,
    public val threadId: String? = null,
    public val inReplyToId: String? = null,
    public val mode: ComposeMode,
    public val from: String,
    public val to: String,
    public val cc: String = "",
    public val bcc: String = "",
    public val subject: String,
    public val text: String,
    public val signatureId: String? = null,
    public val pgpSign: Boolean? = null,
    public val pgpEncrypt: Boolean? = null,
)

@Serializable
public data class DraftResult(public val ok: Boolean, public val draftId: String, public val savedAt: Instant)
