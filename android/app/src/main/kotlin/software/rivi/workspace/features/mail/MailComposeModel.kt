package software.rivi.workspace.features.mail

import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import java.util.UUID
import kotlinx.coroutines.CancellationException
import software.rivi.workspace.design.components.LoadState
import software.rivi.workspace.design.components.begin
import software.rivi.workspace.design.components.fail
import software.rivi.workspace.design.components.failureMessage
import software.rivi.workspace.design.components.finish
import software.rivi.workspace.kit.api.WorkspaceClient
import software.rivi.workspace.kit.api.endpoints.compose
import software.rivi.workspace.kit.api.endpoints.deleteDraft
import software.rivi.workspace.kit.api.endpoints.saveDraft
import software.rivi.workspace.kit.api.endpoints.send
import software.rivi.workspace.kit.models.ComposeData
import software.rivi.workspace.kit.models.ComposeMode
import software.rivi.workspace.kit.models.ComposeSource
import software.rivi.workspace.kit.models.DraftRequest
import software.rivi.workspace.kit.models.OutgoingFile
import software.rivi.workspace.kit.models.ReplyMode
import software.rivi.workspace.kit.models.SendRequest

/** A file picked for a message, its bytes read. */
class MailPickedFile(val name: String, val contentType: String, val data: ByteArray)

/** A file going with the message. */
data class MailOutgoingAttachment(val id: String, val name: String, val size: Int, val file: OutgoingFile) {
    companion object {
        fun of(picked: MailPickedFile): MailOutgoingAttachment =
            MailOutgoingAttachment(UUID.randomUUID().toString(), picked.name, picked.data.size, OutgoingFile.of(picked.name, picked.contentType, picked.data))
    }
}

/**
 * A composer: what it started from, the fields, the files, and the send or the draft. What was typed is kept in [saved]
 * ([keep]) and laid over the prefill when the composer is made again after Android ended the app in the background;
 * the files' bytes are not kept.
 */
class MailComposeModel(
    val source: ComposeSource,
    /** The shared group inbox it is written in, or null for the person's own mailbox: what it sends from, where the draft is kept. */
    val box: String?,
    private val saved: SavedStateHandle,
) : ViewModel() {
    var data: LoadState<ComposeData> by mutableStateOf(LoadState.Idle)
        private set
    var from: String by mutableStateOf("")
    val to: TextFieldState = TextFieldState()
    val cc: TextFieldState = TextFieldState()
    val bcc: TextFieldState = TextFieldState()
    val subject: TextFieldState = TextFieldState()
    val text: TextFieldState = TextFieldState()
    var signatureId: String? by mutableStateOf(null)
    var showCcBcc: Boolean by mutableStateOf(false)
    var attachments: List<MailOutgoingAttachment> by mutableStateOf(emptyList())
        private set
    var isSending: Boolean by mutableStateOf(false)
        private set
    var isSaving: Boolean by mutableStateOf(false)
        private set

    /** What the server said went wrong, or why a file was refused. */
    var error: String? by mutableStateOf(null)
    private var start: Fields? = null

    private data class Fields(
        val from: String,
        val to: String,
        val cc: String,
        val bcc: String,
        val subject: String,
        val text: String,
        val signatureId: String?,
    )

    private val fields: Fields
        get() = Fields(from, to.text.toString(), cc.text.toString(), bcc.text.toString(), subject.text.toString(), text.text.toString(), signatureId)

    val title: String
        get() =
            when (data.value?.prefill?.mode) {
                ComposeMode.Reply -> "Reply"
                ComposeMode.Forward -> "Forward"
                else -> "New message"
            }

    val hasRecipient: Boolean get() = listOf(to, cc, bcc).any { it.text.isNotBlank() }

    /** Something was typed, or a file added, since the composer opened. */
    val isDirty: Boolean
        get() {
            val start = start ?: return false
            return fields != start || attachments.isNotEmpty()
        }

    /** The draft this composer edits, when it came from one. */
    val draftId: String? get() = data.value?.prefill?.draftId

    val attachmentBytes: Int get() = attachments.sumOf { it.size }

    suspend fun load(client: WorkspaceClient) {
        if (data.value != null) return
        data = data.begin()
        try {
            val answer = client.compose(source, box)
            apply(answer)
            data = data.finish(answer)
        } catch (error: Exception) {
            data = data.fail(error)
        }
    }

    private fun apply(answer: ComposeData) {
        val prefill = answer.prefill
        // The From picker's values are the typed forms; the prefill may name the address alone.
        val match = answer.froms.firstOrNull { it.email == prefill.from || it.typed == prefill.from }
        from = match?.typed ?: prefill.from.ifEmpty { answer.froms.firstOrNull()?.typed.orEmpty() }
        to.setTextAndPlaceCursorAtEnd(prefill.to)
        cc.setTextAndPlaceCursorAtEnd(prefill.cc)
        bcc.setTextAndPlaceCursorAtEnd(prefill.bcc)
        subject.setTextAndPlaceCursorAtEnd(prefill.subject)
        text.setTextAndPlaceCursorAtEnd(prefill.text)
        signatureId = prefill.signatureId
        showCcBcc = prefill.cc.isNotEmpty() || prefill.bcc.isNotEmpty()
        start = fields
        restore()
    }

    /** Keeps what is typed, so it outlives the process; nothing before the prefill is in. */
    fun keep() {
        if (start == null) return
        val now = fields
        saved[KEY_TYPED] = arrayListOf(now.from, now.to, now.cc, now.bcc, now.subject, now.text, now.signatureId.orEmpty())
        saved[KEY_CC_BCC] = showCcBcc
    }

    /** What [keep] kept from before the process ended, over the prefill. */
    private fun restore() {
        val typed = saved.get<ArrayList<String>>(KEY_TYPED)?.takeIf { it.size == TYPED_FIELDS } ?: return
        from = typed[0]
        to.setTextAndPlaceCursorAtEnd(typed[1])
        cc.setTextAndPlaceCursorAtEnd(typed[2])
        bcc.setTextAndPlaceCursorAtEnd(typed[3])
        subject.setTextAndPlaceCursorAtEnd(typed[4])
        text.setTextAndPlaceCursorAtEnd(typed[5])
        signatureId = typed[6].ifEmpty { null }
        showCcBcc = saved.get<Boolean>(KEY_CC_BCC) ?: showCcBcc
    }

    /** The fields [keep] watches. */
    fun typed(): List<Any?> = listOf(fields, showCcBcc)

    // Files

    /** Whether a file of [size] bytes still fits beside the others; says why not when it does not. */
    fun fits(name: String, size: Long): Boolean {
        if (attachmentBytes + size <= MAX_ATTACHMENT_BYTES) return true
        error = "Attachments can be 20 MB together; $name does not fit."
        return false
    }

    /** Keeps a picked file, unless the files together would pass 20 MB. */
    fun add(picked: MailPickedFile) {
        if (!fits(picked.name, picked.data.size.toLong())) return
        attachments = attachments + MailOutgoingAttachment.of(picked)
    }

    fun remove(id: String) {
        attachments = attachments.filter { it.id != id }
    }

    // Sending and drafts

    /** Sends; true once it went. The error stays on the screen otherwise. */
    suspend fun send(client: WorkspaceClient): Boolean {
        val answer = data.value ?: return false
        if (isSending) return false
        error = null
        isSending = true
        val request =
            SendRequest(
                from = from,
                to = to.text.toString(),
                cc = cc.text.toString(),
                bcc = bcc.text.toString(),
                subject = subject.text.toString(),
                text = text.text.toString(),
                inReplyToId = answer.prefill.inReplyToId,
                signatureId = signatureId,
                draftId = draftId,
                files = attachments.takeIf { it.isNotEmpty() }?.map { it.file },
            )
        return attempt({ isSending = false }) { client.send(request, box) }
    }

    /** Saves the fields as a draft, the one this came from when it did. */
    suspend fun saveDraft(client: WorkspaceClient): Boolean {
        val answer = data.value ?: return false
        if (isSaving) return false
        error = null
        isSaving = true
        val request =
            DraftRequest(
                id = draftId,
                threadId = answer.prefill.threadId,
                inReplyToId = answer.prefill.inReplyToId,
                mode = answer.prefill.mode,
                from = from,
                to = to.text.toString(),
                cc = cc.text.toString(),
                bcc = bcc.text.toString(),
                subject = subject.text.toString(),
                text = text.text.toString(),
                signatureId = signatureId,
            )
        return attempt({ isSaving = false }) { client.saveDraft(request, box) }
    }

    /** Deletes the draft this came from; nothing to do without one. */
    suspend fun deleteDraft(client: WorkspaceClient): Boolean {
        val id = draftId ?: return true
        error = null
        return attempt({}) { client.deleteDraft(id, box) }
    }

    /** The composer closed: the files' bytes go, since the model may outlive it in the activity's store. */
    fun discard() {
        attachments = emptyList()
    }

    private suspend fun attempt(finally: () -> Unit, call: suspend () -> Unit): Boolean =
        try {
            call()
            true
        } catch (failure: Exception) {
            if (failure is CancellationException) throw failure
            error = failureMessage(failure)
            false
        } finally {
            finally()
        }

    companion object {
        /** The files together, as the API allows. */
        const val MAX_ATTACHMENT_BYTES: Long = 20_000_000
        private const val KEY_TYPED = "typed"
        private const val KEY_CC_BCC = "showCcBcc"
        private const val TYPED_FIELDS = 7
    }
}

/** Where a composer starts from, as a string a saved state keeps across a rotation. */
object MailComposeRequest {
    fun encode(source: ComposeSource): String =
        when (source) {
            ComposeSource.Blank -> "blank"
            is ComposeSource.Draft -> "draft:${source.id}"
            is ComposeSource.Reply -> "reply:${source.mode.raw}:${source.messageId}"
            is ComposeSource.To -> "to:${source.address}"
        }

    fun decode(encoded: String): ComposeSource {
        val kind = encoded.substringBefore(':')
        val rest = encoded.substringAfter(':', "")
        return when (kind) {
            "draft" -> ComposeSource.Draft(rest)
            "reply" -> {
                val mode = ReplyMode.entries.firstOrNull { it.raw == rest.substringBefore(':') }
                if (mode == null) ComposeSource.Blank else ComposeSource.Reply(rest.substringAfter(':'), mode)
            }
            "to" -> ComposeSource.To(rest)
            else -> ComposeSource.Blank
        }
    }
}
