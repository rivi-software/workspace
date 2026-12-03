package software.rivi.workspace.features.mail

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import java.time.Instant
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import software.rivi.workspace.design.components.LoadState
import software.rivi.workspace.design.components.begin
import software.rivi.workspace.design.components.fail
import software.rivi.workspace.design.components.failureMessage
import software.rivi.workspace.design.components.finish
import software.rivi.workspace.kit.api.WorkspaceClient
import software.rivi.workspace.kit.api.endpoints.act
import software.rivi.workspace.kit.api.endpoints.thread
import software.rivi.workspace.kit.models.Attachment
import software.rivi.workspace.kit.models.MessageView
import software.rivi.workspace.kit.models.ThreadAction
import software.rivi.workspace.kit.models.ThreadActionResult
import software.rivi.workspace.kit.models.ThreadDetail
import software.rivi.workspace.kit.models.ThreadIntent

/** One conversation: its messages, which of them show whole, and the attachment on its way to a preview. */
class MailThreadModel(
    val threadId: String,
    /** The shared group inbox it is in, or null for the person's own mailbox. */
    val box: String?,
) : ViewModel() {
    var detail: LoadState<ThreadDetail> by mutableStateOf(LoadState.Idle)
        private set

    /** The messages shown whole; the rest are one line. */
    var expanded: Set<String> by mutableStateOf(emptySet())
        private set

    /** The messages whose images from the web the person asked for. */
    var imagesLoaded: Set<String> by mutableStateOf(emptySet())
        private set

    /** What the last action or download said went wrong. */
    var actionError: String? by mutableStateOf(null)
    var isActing: Boolean by mutableStateOf(false)
        private set
    var preview: MailAttachmentFile? by mutableStateOf(null)
    var downloading: String? by mutableStateOf(null)
        private set
    private var hasOpened = false

    val facts: MailThreadFacts? get() = detail.value?.let { MailThreadFacts.of(it.thread, it.labels) }

    /** Reads the conversation; the server marks it read. [opened] runs after the first answer (the counts change). */
    suspend fun load(client: WorkspaceClient, opened: () -> Unit = {}) {
        detail = detail.begin()
        try {
            val answer = client.thread(threadId, box = box)
            val first = !hasOpened
            if (first) {
                expanded = openAtFirst(answer.messages)
                imagesLoaded = answer.messages.filter { it.loadImages }.map { it.id }.toSet()
                hasOpened = true
            }
            detail = detail.finish(answer)
            if (first) opened()
        } catch (error: Exception) {
            detail = detail.fail(error)
        }
    }

    fun toggle(messageId: String) {
        expanded = if (messageId in expanded) expanded - messageId else expanded + messageId
    }

    fun loadImages(messageId: String) {
        imagesLoaded = imagesLoaded + messageId
    }

    /**
     * Does [intent] to this conversation; [done] hears the action and its result once the server took it. Nothing
     * happens after a refusal but the words.
     */
    fun act(
        intent: ThreadIntent,
        client: WorkspaceClient,
        until: Instant? = null,
        labelId: String? = null,
        done: suspend (ThreadAction, ThreadActionResult) -> Unit,
    ) {
        if (isActing) return
        val action = ThreadAction(listOf(threadId), intent, until, labelId)
        actionError = null
        isActing = true
        viewModelScope.launch {
            val result =
                try {
                    client.act(action, box)
                } catch (error: Exception) {
                    if (error is CancellationException) throw error
                    actionError = failureMessage(error)
                    null
                } finally {
                    isActing = false
                }
            if (result != null) done(action, result)
        }
    }

    /** Downloads an attachment into the cache under its own name, for the preview or another app. */
    fun open(attachment: Attachment, client: WorkspaceClient, context: Context, ready: (MailAttachmentFile) -> Unit) {
        if (downloading != null) return
        downloading = attachment.id
        actionError = null
        viewModelScope.launch {
            try {
                ready(MailAttachments.download(context.applicationContext, client, attachment))
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                actionError = failureMessage(error)
            } finally {
                downloading = null
            }
        }
    }

    companion object {
        /** Every message when there are two or fewer; else the last one and the unread ones. */
        fun openAtFirst(messages: List<MessageView>): Set<String> {
            if (messages.size <= 2) return messages.map { it.id }.toSet()
            return messages.filter { !it.read }.map { it.id }.toSet() + listOfNotNull(messages.lastOrNull()?.id)
        }

        /** The actions after which the conversation is no longer the one to read: back to the list. */
        fun pops(intent: ThreadIntent): Boolean =
            when (intent) {
                ThreadIntent.Archive, ThreadIntent.Trash, ThreadIntent.Spam, ThreadIntent.Inbox, ThreadIntent.Delete,
                ThreadIntent.Snooze, ThreadIntent.Unread, ThreadIntent.Mute,
                -> true
                else -> false
            }
    }
}
