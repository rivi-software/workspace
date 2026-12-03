package software.rivi.workspace.features.assistant

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import software.rivi.workspace.design.components.LoadState
import software.rivi.workspace.design.components.begin
import software.rivi.workspace.design.components.fail
import software.rivi.workspace.design.components.failureMessage
import software.rivi.workspace.design.components.finish
import software.rivi.workspace.kit.api.WorkspaceClient
import software.rivi.workspace.kit.api.endpoints.conversations
import software.rivi.workspace.kit.api.endpoints.deleteConversation
import software.rivi.workspace.kit.models.ConversationList

/** The conversations, newest first, with the opening questions when there are none yet. */
class AssistantModel : ViewModel() {
    var conversations: LoadState<ConversationList> by mutableStateOf(LoadState.Idle)
        private set

    /** What the last delete said went wrong. */
    var deleteError: String? by mutableStateOf(null)
        private set

    /** A pull to refresh on its way. */
    var refreshing: Boolean by mutableStateOf(false)
        private set

    private var loading: Job? = null
    private var loads = 0

    /** Reads the list again; a load still running gives way to it. */
    fun load(client: WorkspaceClient): Job {
        loading?.cancel()
        val generation = ++loads
        val job =
            viewModelScope.launch {
                conversations = conversations.begin()
                try {
                    conversations = conversations.finish(client.conversations())
                } catch (failure: Throwable) {
                    conversations = conversations.fail(failure)
                } finally {
                    // The pull's indicator stays until the newest load, which may have replaced the pull's, is done.
                    if (generation == loads) refreshing = false
                }
            }
        loading = job
        return job
    }

    fun refresh(client: WorkspaceClient) {
        refreshing = true
        load(client)
    }

    /**
     * Takes the conversation out of the list at once and tells the server; a refusal puts it back with the server's
     * words.
     */
    fun delete(client: WorkspaceClient, id: String): Job? {
        val list = conversations.value ?: return null
        val index = list.conversations.indexOfFirst { it.id == id }
        if (index < 0) return null
        val removed = list.conversations[index]
        conversations = conversations.finish(list.copy(conversations = list.conversations.filterIndexed { at, _ -> at != index }))
        deleteError = null
        return viewModelScope.launch {
            try {
                client.deleteConversation(id)
            } catch (failure: Throwable) {
                val message = failureMessage(failure) ?: return@launch
                deleteError = message
                val current = conversations.value ?: list
                val restored = current.conversations.toMutableList().apply { add(minOf(index, size), removed) }
                conversations = conversations.finish(current.copy(conversations = restored))
            }
        }
    }
}
