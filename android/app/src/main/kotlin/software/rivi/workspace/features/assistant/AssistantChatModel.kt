package software.rivi.workspace.features.assistant

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import software.rivi.workspace.design.components.LoadState
import software.rivi.workspace.design.components.begin
import software.rivi.workspace.design.components.fail
import software.rivi.workspace.design.components.failureMessage
import software.rivi.workspace.design.components.finish
import software.rivi.workspace.kit.api.WorkspaceClient
import software.rivi.workspace.kit.api.endpoints.chat
import software.rivi.workspace.kit.api.endpoints.conversation
import software.rivi.workspace.kit.models.ChatEvent
import software.rivi.workspace.kit.models.MessageRole

/**
 * One conversation: its stored messages, what was sent here, and the answer as it streams. The conversation's id and
 * whether the opening question went are kept in [saved] (the route's arguments are there too), so a new conversation
 * that got its id comes back as that conversation after the process was ended.
 */
class AssistantChatModel(
    private val saved: SavedStateHandle,
    /** The answer's events for a question; the workspace's chat, or what a test scripts. */
    private val ask: (WorkspaceClient, String?, String) -> Flow<ChatEvent> = { client, id, text -> client.chat(id, text) },
) : ViewModel() {
    var conversationId: String? by mutableStateOf(saved.get<String>(KEY_ID))
        private set

    var title: String by mutableStateOf(if (conversationId == null) "New conversation" else "Conversation")
        private set

    /** The stored messages on their way; a new conversation has none and is loaded at once. */
    var history: LoadState<List<AssistantEntry>> by mutableStateOf(if (conversationId == null) LoadState.Loaded(emptyList()) else LoadState.Idle)
        private set

    /** The messages as shown: the history, then what was sent and answered here. */
    val transcript = mutableStateListOf<AssistantEntry>()

    /** The answer on its way, null between answers. */
    var draft: AnswerDraft? by mutableStateOf(null)
        private set

    /** What the stream said went wrong. */
    var error: String? by mutableStateOf(null)
        private set

    /** Counts the questions sent here, so the chat scrolls down to each. */
    var sent: Int by mutableIntStateOf(0)
        private set

    private var stream: Job? = null
    private var loading: Job? = null
    private var stopped = false

    val isStreaming: Boolean get() = draft != null

    val isEmpty: Boolean get() = transcript.isEmpty() && draft == null

    /** The meter until the answer's first words. */
    val isThinking: Boolean get() = draft?.hasText == false

    /** A question can go once the history is here and no answer is on its way. */
    val canSend: Boolean get() = history.value != null && !isStreaming

    /** Loads the stored messages once; a retry after a failure loads them again. */
    fun load(client: WorkspaceClient): Job? {
        val id = conversationId ?: return null
        if (history is LoadState.Loaded || loading?.isActive == true) return loading
        return viewModelScope.launch {
            history = history.begin()
            try {
                val detail = client.conversation(id)
                val entries = detail.messages.map(AssistantEntry::stored)
                title = detail.conversation.title
                transcript.clear()
                transcript.addAll(entries)
                history = history.finish(entries)
            } catch (failure: Throwable) {
                history = history.fail(failure)
            }
        }.also { loading = it }
    }

    /** Asks [opening] (a suggestion tapped in the list) once, as soon as the conversation is ready for it. */
    fun sendOpening(client: WorkspaceClient, opening: String?) {
        if (opening.isNullOrBlank() || saved.get<Boolean>(KEY_OPENING_SENT) == true || !canSend || !isEmpty) return
        saved[KEY_OPENING_SENT] = true
        send(client, opening)
    }

    /** Sends the question and reads the answer as it comes; [stop] ends it, and so does leaving the conversation. */
    fun send(client: WorkspaceClient, text: String): Job? {
        val question = text.trim()
        if (question.isEmpty() || !canSend) return null
        error = null
        stopped = false
        val stamp = UUID.randomUUID().toString()
        transcript += AssistantEntry("sent-$stamp", MessageRole.User, listOf(AssistantBlock.Text("sent-$stamp-text", "", question)))
        draft = AnswerDraft("draft-$stamp")
        sent++
        val events = ask(client, conversationId, question)
        val job =
            viewModelScope.launch {
                try {
                    events.collect(::apply)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (failure: Throwable) {
                    failureMessage(failure)?.let { error = it }
                } finally {
                    settle()
                }
            }
        // An answer that ended at once has settled already.
        if (job.isActive) stream = job
        return job
    }

    /** Ends the answer where it is; what came stays in the transcript. */
    fun stop() {
        if (stream?.isActive != true) return
        stopped = true
        stream?.cancel()
    }

    private fun apply(event: ChatEvent) {
        if (event is ChatEvent.Start && conversationId == null && event.conversationId != null) {
            conversationId = event.conversationId
            saved[KEY_ID] = event.conversationId
        }
        val next = draft?.apply(event) ?: return
        draft = next
        if (event is ChatEvent.Error) error = next.error
    }

    private fun settle() {
        val finished = draft?.settled(explained = stopped || error != null)
        if (finished != null) transcript += finished
        draft = null
        stream = null
    }

    companion object {
        /** The route's argument, and where a new conversation's id is kept once the stream names it. */
        const val KEY_ID = "conversationId"
        private const val KEY_OPENING_SENT = "openingSent"
    }
}
