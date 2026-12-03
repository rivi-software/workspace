@file:UseSerializers(InstantSerializer::class)

package software.rivi.workspace.kit.models

import java.time.Instant
import kotlinx.serialization.Serializable
import kotlinx.serialization.UseSerializers

/** A mail view: the folders of the list request, and the four a conversation can sit in. */
@JvmInline
@Serializable
public value class MailFolder(override val raw: String) : WireEnum {
    override val isKnown: Boolean get() = raw in KNOWN

    override fun toString(): String = raw

    public companion object {
        public val Inbox: MailFolder = MailFolder("inbox")
        public val Starred: MailFolder = MailFolder("starred")
        public val Snoozed: MailFolder = MailFolder("snoozed")
        public val Sent: MailFolder = MailFolder("sent")
        public val Scheduled: MailFolder = MailFolder("scheduled")
        public val Drafts: MailFolder = MailFolder("drafts")
        public val Archive: MailFolder = MailFolder("archive")
        public val Spam: MailFolder = MailFolder("spam")
        public val Trash: MailFolder = MailFolder("trash")
        public val all: List<MailFolder> =
            listOf(Inbox, Starred, Snoozed, Sent, Scheduled, Drafts, Archive, Spam, Trash)
        private val KNOWN = all.map { it.raw }.toSet()
    }
}

@JvmInline
@Serializable
public value class Direction(override val raw: String) : WireEnum {
    override val isKnown: Boolean get() = raw in KNOWN

    override fun toString(): String = raw

    public companion object {
        public val Inbound: Direction = Direction("inbound")
        public val Outbound: Direction = Direction("outbound")
        private val KNOWN = setOf(Inbound.raw, Outbound.raw)
    }
}

@JvmInline
@Serializable
public value class DeliveryStatus(override val raw: String) : WireEnum {
    override val isKnown: Boolean get() = raw in KNOWN

    override fun toString(): String = raw

    public companion object {
        public val Received: DeliveryStatus = DeliveryStatus("received")
        public val Sent: DeliveryStatus = DeliveryStatus("sent")
        public val Failed: DeliveryStatus = DeliveryStatus("failed")
        private val KNOWN = setOf(Received.raw, Sent.raw, Failed.raw)
    }
}

/** A row of the conversation list. */
@Serializable
public data class ListRow(
    public val id: String,
    public val subject: String,
    public val snippet: String,
    /** "Ada Lovelace, Bob", or "me". */
    public val people: String,
    /** Messages in the conversation. */
    public val count: Int,
    public val unread: Boolean,
    public val starred: Boolean,
    public val hasAttachments: Boolean,
    public val muted: Boolean,
    /** The person wrote in it. */
    public val sent: Boolean,
    public val lastMessageAt: Instant,
    public val snoozedUntil: Instant? = null,
    public val folder: MailFolder,
    public val labels: List<LabelRef>,
)

/** A row of Drafts or Scheduled. */
@Serializable
public data class DraftRow(
    public val id: String,
    public val to: String,
    public val subject: String,
    public val snippet: String,
    public val updatedAt: Instant,
    public val scheduledAt: Instant? = null,
    public val sendError: String? = null,
)

/** `GET /mail/threads`: `drafts` is filled for Drafts and Scheduled, `threads` for every other folder. */
@Serializable
public data class ThreadList(
    public val folder: MailFolder,
    public val q: String? = null,
    public val page: Int,
    public val pageSize: Int,
    public val total: Int,
    public val label: LabelRef? = null,
    public val threads: List<ListRow>,
    public val drafts: List<DraftRow>,
)

@Serializable
public data class ThreadView(
    public val id: String,
    public val subject: String,
    public val folder: MailFolder,
    public val starred: Boolean,
    public val muted: Boolean,
    public val snoozedUntil: Instant? = null,
    public val messageCount: Int,
    public val unreadCount: Int,
    public val lastMessageAt: Instant,
    public val participants: List<Address>,
)

@Serializable
public data class Attachment(
    public val id: String,
    public val filename: String,
    public val contentType: String,
    public val size: Long,
    public val inline: Boolean,
    public val contentId: String? = null,
    /** A signed link (six hours) that needs no token; `&download=1` serves it as an attachment. */
    public val url: String,
)

@Serializable
public data class MessageView(
    public val id: String,
    public val direction: Direction,
    public val from: Address,
    public val to: List<Address>,
    public val cc: List<Address>,
    public val bcc: List<Address>,
    public val replyTo: Address? = null,
    public val subject: String,
    /** The plain text, always. */
    public val text: String,
    /** The document endpoint answers for it. */
    public val hasHtml: Boolean,
    /** The HTML loads images from the web, held back until `images=1`. */
    public val remoteImages: Boolean,
    /** Load them at once (`images=1`): the person always loads this sender's, and it is not in Spam. */
    public val loadImages: Boolean = false,
    public val date: Instant,
    public val read: Boolean,
    public val deliveryStatus: DeliveryStatus,
    public val deliveryError: String? = null,
    /** The spam filter put it in Spam when it arrived. */
    public val spam: Boolean,
    /** What OpenPGP did to it; null for mail without OpenPGP. */
    public val pgp: PgpStatus? = null,
    /** In a shared group inbox, the name of the member who wrote it; null for every other message. */
    public val sentBy: String? = null,
    public val attachments: List<Attachment>,
)

/** `GET /mail/threads/:id`, oldest message first. */
@Serializable
public data class ThreadDetail(
    public val thread: ThreadView,
    public val labels: List<LabelRef>,
    public val messages: List<MessageView>,
)

/** What OpenPGP did to a message. */
@Serializable
public data class PgpStatus(
    /** `mime` or `inline`. */
    public val format: String,
    /** Inline only: text or files beside the blocks were neither signed nor encrypted. */
    public val partial: Boolean,
    public val encrypted: Boolean,
    /** Encrypted and opened with the person's key: `text` and the files are the opened ones. */
    public val decrypted: Boolean,
    /** Why an encrypted message stayed shut. */
    public val error: String? = null,
    public val signature: PgpSignature? = null,
)

@Serializable
public data class PgpSignature(
    public val state: SignatureState,
    /** 16 hex digits. */
    public val keyId: String,
    public val fingerprint: String? = null,
    /** Where the checking key came from: `workspace`, `imported`, `autocrypt` or `wkd`. */
    public val source: String? = null,
    /** Why a `bad` signature failed. */
    public val reason: String? = null,
)

@JvmInline
@Serializable
public value class SignatureState(override val raw: String) : WireEnum {
    override val isKnown: Boolean get() = raw in KNOWN

    override fun toString(): String = raw

    public companion object {
        public val Good: SignatureState = SignatureState("good")
        public val Bad: SignatureState = SignatureState("bad")
        public val UnknownKey: SignatureState = SignatureState("unknown-key")
        public val OtherAddress: SignatureState = SignatureState("other-address")
        private val KNOWN = setOf(Good.raw, Bad.raw, UnknownKey.raw, OtherAddress.raw)
    }
}

/** The appearance a message's document is rendered for. */
public enum class MailAppearance(public val raw: String) {
    Light("light"),
    Dark("dark"),
}

/** What an action on conversations does. */
@JvmInline
@Serializable
public value class ThreadIntent(override val raw: String) : WireEnum {
    override val isKnown: Boolean get() = raw in KNOWN

    override fun toString(): String = raw

    public companion object {
        public val Star: ThreadIntent = ThreadIntent("star")
        public val Unstar: ThreadIntent = ThreadIntent("unstar")
        public val Archive: ThreadIntent = ThreadIntent("archive")
        public val Trash: ThreadIntent = ThreadIntent("trash")
        public val Spam: ThreadIntent = ThreadIntent("spam")
        public val Inbox: ThreadIntent = ThreadIntent("inbox")
        public val Read: ThreadIntent = ThreadIntent("read")
        public val Unread: ThreadIntent = ThreadIntent("unread")
        public val Delete: ThreadIntent = ThreadIntent("delete")
        public val Mute: ThreadIntent = ThreadIntent("mute")
        public val Unmute: ThreadIntent = ThreadIntent("unmute")
        public val Snooze: ThreadIntent = ThreadIntent("snooze")
        public val Unsnooze: ThreadIntent = ThreadIntent("unsnooze")
        public val Label: ThreadIntent = ThreadIntent("label")
        public val Unlabel: ThreadIntent = ThreadIntent("unlabel")
        private val KNOWN =
            listOf(
                Star, Unstar, Archive, Trash, Spam, Inbox, Read, Unread, Delete, Mute, Unmute, Snooze,
                Unsnooze, Label, Unlabel,
            ).map { it.raw }.toSet()
    }
}

/** `POST /mail/threads/actions`: `until` with `snooze`, `labelId` with `label` and `unlabel`. */
@Serializable
public data class ThreadAction(
    public val ids: List<String>,
    public val intent: ThreadIntent,
    public val until: Instant? = null,
    public val labelId: String? = null,
)

@Serializable
public data class ThreadActionResult(
    public val ok: Boolean,
    public val intent: ThreadIntent,
    public val count: Int,
    /** Pass it to `undo` to take the action back. */
    public val undo: String? = null,
)

/** `POST /mail/read-all`: the list whose conversations become read. */
@Serializable
public data class ReadAllRequest(
    public val folder: MailFolder? = null,
    public val label: String? = null,
    public val q: String? = null,
)

@Serializable
public data class ContactsResponse(public val contacts: List<Address>)

@Serializable
public data class LabelResult(public val ok: Boolean, public val label: LabelRef)

@Serializable
public data class NewLabel(public val name: String, public val color: LabelColor? = null)

@Serializable
internal data class UndoRequest(val undo: String)
