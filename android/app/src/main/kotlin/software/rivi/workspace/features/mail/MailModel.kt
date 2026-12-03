package software.rivi.workspace.features.mail

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import java.time.Instant
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import software.rivi.workspace.design.components.LoadState
import software.rivi.workspace.design.components.begin
import software.rivi.workspace.design.components.fail
import software.rivi.workspace.design.components.failureMessage
import software.rivi.workspace.design.components.finish
import software.rivi.workspace.kit.api.WorkspaceClient
import software.rivi.workspace.kit.api.endpoints.act
import software.rivi.workspace.kit.api.endpoints.empty
import software.rivi.workspace.kit.api.endpoints.readAll
import software.rivi.workspace.kit.api.endpoints.threads
import software.rivi.workspace.kit.api.endpoints.undo
import software.rivi.workspace.kit.models.DraftRow
import software.rivi.workspace.kit.models.ListRow
import software.rivi.workspace.kit.models.MailFolder
import software.rivi.workspace.kit.models.ReadAllRequest
import software.rivi.workspace.kit.models.ThreadAction
import software.rivi.workspace.kit.models.ThreadActionResult
import software.rivi.workspace.kit.models.ThreadIntent
import software.rivi.workspace.kit.models.ThreadList

/** The rows of every page loaded so far, and where the next page starts. */
data class MailPage(
    val threads: List<ListRow>,
    val drafts: List<DraftRow>,
    val page: Int,
    val pageSize: Int,
    val total: Int,
) {
    constructor(list: ThreadList) : this(list.threads, list.drafts, list.page, list.pageSize, list.total)

    val hasMore: Boolean get() = page * pageSize < total

    /** Adds the next page; a row already shown (the list moved under us) is not shown twice. */
    fun append(list: ThreadList): MailPage {
        val knownThreads = threads.map { it.id }.toSet()
        val knownDrafts = drafts.map { it.id }.toSet()
        return copy(
            threads = threads + list.threads.filter { it.id !in knownThreads },
            drafts = drafts + list.drafts.filter { it.id !in knownDrafts },
            page = list.page,
            total = list.total,
        )
    }
}

/** An action just done, for as long as the snackbar offers to take it back. */
data class MailUndo(val id: Long, val token: String, val words: String)

/**
 * The list: its view and search, the pages loaded, the selection, the rows on their way out and the undo on offer.
 * Lives with Mail's root destination, so a conversation pushed over it tells it what it did ([note]).
 */
class MailModel : ViewModel() {
    var view: MailView by mutableStateOf(MailView.Inbox)
        private set

    /** The shared group inbox listed, or null for the person's own mailbox (`AppModel.box`). */
    var box: String? by mutableStateOf(null)
        private set

    /** Whether a mailbox has been listed yet: the first showing lists `AppModel.box`. */
    var started: Boolean = false
        private set

    /** The search box's text; [query] is what was submitted. */
    var searchText: String by mutableStateOf("")
    var query: String by mutableStateOf("")
        private set

    var list: LoadState<MailPage> by mutableStateOf(LoadState.Idle)
        private set
    var isLoadingMore: Boolean by mutableStateOf(false)
        private set
    var selection: Set<String> by mutableStateOf(emptySet())

    /** Rows hidden the moment an action on them started, until the list reloads. */
    var leaving: Set<String> by mutableStateOf(emptySet())
        private set

    /**
     * Rows whose action the server has not answered yet: a reload in the meantime still has them where they were, so
     * they stay hidden through it.
     */
    private var acting: Set<String> = emptySet()
    var undo: MailUndo? by mutableStateOf(null)
        private set

    /** What the last action said went wrong. */
    var actionError: String? by mutableStateOf(null)
    private var generation = 0
    private var undoCount = 0L

    val title: String get() = if (query.isEmpty()) view.title else "Search"

    /** A search lists conversations, whatever the folder. */
    val listsDrafts: Boolean get() = query.isEmpty() && view.listsDrafts
    val threads: List<ListRow> get() = list.value?.threads.orEmpty().filter { it.id !in leaving }
    val drafts: List<DraftRow> get() = list.value?.drafts.orEmpty()
    val isEmpty: Boolean get() = threads.isEmpty() && drafts.isEmpty()
    val isSelecting: Boolean get() = selection.isNotEmpty()

    private val folderParameter: MailFolder? get() = if (view.labelOrNull == null) view.folderOrNull else null
    private val queryParameter: String? get() = query.ifEmpty { null }

    // Views

    suspend fun show(view: MailView, client: WorkspaceClient) {
        if (view == this.view && query.isEmpty()) return
        this.view = view
        query = ""
        searchText = ""
        reset()
        load(client)
    }

    /** Lists another mailbox, from its inbox: a label or a search of one mailbox means nothing in another. */
    suspend fun showMailbox(box: String?, client: WorkspaceClient) {
        if (started && box == this.box) return
        started = true
        this.box = box
        view = MailView.Inbox
        query = ""
        searchText = ""
        undo = null
        reset()
        load(client)
    }

    suspend fun search(client: WorkspaceClient) {
        val submitted = searchText.trim()
        if (submitted == query) return
        query = submitted
        reset()
        load(client)
    }

    /** The search box was cleared or closed: back to the folder. */
    suspend fun clearSearch(client: WorkspaceClient) {
        searchText = ""
        if (query.isEmpty()) return
        query = ""
        reset()
        load(client)
    }

    private fun reset() {
        generation += 1
        list = LoadState.Idle
        selection = emptySet()
        leaving = emptySet()
        actionError = null
    }

    // Loading

    /**
     * Loads the list again, as many pages as were shown, so a reload (after an action, back from a conversation, the
     * minute's tick) leaves the person where they scrolled to. What is shown stays while it runs.
     */
    suspend fun load(client: WorkspaceClient) {
        generation += 1
        val mine = generation
        val pages = list.value?.page ?: 1
        list = list.begin()
        try {
            var fresh = MailPage(page(1, client))
            for (number in 2..pages) {
                if (!fresh.hasMore) break
                if (mine != generation) return
                fresh = fresh.append(page(number, client))
            }
            if (mine != generation) return
            leaving = leaving intersect acting
            list = list.finish(fresh)
        } catch (error: Exception) {
            if (error is CancellationException) {
                // A load cut off before its answer: the loader goes, what was shown stays.
                if (mine == generation && list == LoadState.Loading) list = LoadState.Idle
                throw error
            }
            if (mine != generation) return
            list = list.fail(error)
        }
    }

    /** The next page, once the last row shows; its work, or null when there is none to fetch. */
    fun loadMore(client: WorkspaceClient): Job? {
        val page = list.value ?: return null
        if (!page.hasMore || isLoadingMore) return null
        val mine = generation
        isLoadingMore = true
        return viewModelScope.launch {
            try {
                val answer = page(page.page + 1, client)
                val current = list.value
                if (mine == generation && current != null) list = list.finish(current.append(answer))
            } catch (error: Exception) {
                if (mine == generation) actionError = failureMessage(error)
                if (error is CancellationException) throw error
            } finally {
                isLoadingMore = false
            }
        }
    }

    /** One page of this view and search. */
    private suspend fun page(number: Int, client: WorkspaceClient): ThreadList =
        client.threads(folder = folderParameter, label = view.labelOrNull?.id, q = queryParameter, page = number, box = box)

    // Actions

    /**
     * Does [intent] to [ids]: the rows it takes out of this view go at once, the snackbar offers to undo it and the list
     * reloads; the rows come back when the server refuses. [done] runs once it went (the counts in `/me`).
     */
    fun act(
        intent: ThreadIntent,
        ids: List<String>,
        client: WorkspaceClient,
        until: Instant? = null,
        labelId: String? = null,
        done: () -> Unit = {},
    ) {
        viewModelScope.launch {
            if (perform(ThreadAction(ids, intent, until, labelId), client) != null) done()
        }
    }

    /** [act]'s work, awaited. Null when the server refused. */
    suspend fun perform(action: ThreadAction, client: WorkspaceClient): ThreadActionResult? {
        actionError = null
        hide(action)
        selection = selection - action.ids.toSet()
        acting = acting + action.ids
        return try {
            val result = client.act(action, box)
            acting = acting - action.ids.toSet()
            offerUndo(result, action)
            load(client)
            result
        } catch (error: Exception) {
            acting = acting - action.ids.toSet()
            leaving = leaving - action.ids.toSet()
            if (error is CancellationException) throw error
            actionError = failureMessage(error)
            null
        }
    }

    /**
     * The conversation screen did an action: its row goes when the action takes it out of this view and the snackbar
     * offers to undo it. The list reloads as the root comes back.
     */
    fun note(result: ThreadActionResult, action: ThreadAction) {
        hide(action)
        offerUndo(result, action)
    }

    /** What the selected conversations have in common, for the action bar's menu. */
    fun facts(ids: Set<String>): MailThreadFacts =
        MailThreadFacts.of(threads.filter { it.id in ids }, fallback = view.folderOrNull ?: MailFolder.Inbox)

    fun toggleSelection(id: String) {
        selection = if (id in selection) selection - id else selection + id
    }

    private fun hide(action: ThreadAction) {
        val gone =
            list.value?.threads.orEmpty()
                .filter { it.id in action.ids && MailViewRules.leaves(MailViewedThread(it), action, view, query) }
                .map { it.id }
        leaving = leaving + gone
    }

    private fun offerUndo(result: ThreadActionResult, action: ThreadAction) {
        val token = result.undo
        undo = if (token == null) null else MailUndo(++undoCount, token, MailIntentWords.done(action.intent, result.count))
    }

    /** The snackbar for [id] went without a tap. */
    fun undoShown(id: Long) {
        if (undo?.id == id) undo = null
    }

    /** Takes the last action back and reloads. */
    fun undoLast(client: WorkspaceClient, done: () -> Unit = {}) {
        val offered = undo ?: return
        undo = null
        actionError = null
        viewModelScope.launch {
            try {
                client.undo(offered.token, box)
                load(client)
                done()
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                actionError = failureMessage(error)
            }
        }
    }

    /** Every conversation of this view becomes read. */
    fun readAll(client: WorkspaceClient, done: () -> Unit = {}) {
        actionError = null
        viewModelScope.launch {
            try {
                client.readAll(ReadAllRequest(folder = folderParameter, label = view.labelOrNull?.id, q = queryParameter), box)
                load(client)
                done()
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                actionError = failureMessage(error)
            }
        }
    }

    /** Deletes everything in the trash or Spam for good. */
    fun empty(client: WorkspaceClient, done: () -> Unit = {}) {
        val folder = view.folderOrNull
        if (!view.canEmpty || folder == null) return
        actionError = null
        viewModelScope.launch {
            try {
                client.empty(folder, box)
                load(client)
                done()
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                actionError = failureMessage(error)
            }
        }
    }
}
