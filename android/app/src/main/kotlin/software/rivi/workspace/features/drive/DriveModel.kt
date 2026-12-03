package software.rivi.workspace.features.drive

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import software.rivi.workspace.app.ChangeSignal
import software.rivi.workspace.design.components.LoadState
import software.rivi.workspace.design.components.begin
import software.rivi.workspace.design.components.fail
import software.rivi.workspace.design.components.failureMessage
import software.rivi.workspace.design.components.finish
import software.rivi.workspace.kit.api.WorkspaceClient
import software.rivi.workspace.kit.api.endpoints.deleteForever
import software.rivi.workspace.kit.api.endpoints.downloadFile
import software.rivi.workspace.kit.api.endpoints.drive
import software.rivi.workspace.kit.api.endpoints.emptyDriveTrash
import software.rivi.workspace.kit.api.endpoints.move
import software.rivi.workspace.kit.api.endpoints.rename
import software.rivi.workspace.kit.api.endpoints.restore
import software.rivi.workspace.kit.api.endpoints.star
import software.rivi.workspace.kit.api.endpoints.trash
import software.rivi.workspace.kit.models.DriveListing
import software.rivi.workspace.kit.models.DriveRow
import software.rivi.workspace.kit.models.DriveSort
import software.rivi.workspace.kit.models.DriveView
import software.rivi.workspace.kit.models.SortDirection

/** What a change says once it is done, with the ids an Undo puts back from the trash. */
data class DriveNotice(val message: String, val restoreIds: List<String> = emptyList())

/**
 * One listing: the root in one of its views, or a folder ([folderId]), with the sort, the search and the selection on
 * it. The view, the sort and the search are kept in [saved], so they come back after the process was let go.
 */
class DriveModel(val folderId: String?, private val saved: SavedStateHandle) : ViewModel() {
    var view: DriveView by mutableStateOf(DriveView(saved.get<String>(VIEW) ?: DriveView.Mine.raw))
        private set

    /** The sort the person chose; null leaves the server's default (name, or updated in Recent). */
    var sort: DriveSort? by mutableStateOf(saved.get<String>(SORT)?.let { raw -> DriveSort.entries.firstOrNull { it.raw == raw } })
        private set

    var direction: SortDirection? by mutableStateOf(saved.get<String>(DIRECTION)?.let { raw -> SortDirection.entries.firstOrNull { it.raw == raw } })
        private set

    /** The search field's text. */
    var query: String by mutableStateOf(saved.get<String>(SEARCHED).orEmpty())

    /** The search in effect, once submitted. */
    var searched: String? by mutableStateOf(saved.get<String>(SEARCHED))
        private set

    var listing: LoadState<DriveListing> by mutableStateOf(LoadState.Idle)
        private set

    /** A pull to refresh is running. */
    var refreshing: Boolean by mutableStateOf(false)
        private set

    /** What the last change said went wrong. */
    var actionError: String? by mutableStateOf(null)

    /** What the last change did, for the snackbar. */
    var notice: DriveNotice? by mutableStateOf(null)

    /** The rows picked for an action on several at once; empty outside selection. */
    var selection: Set<String> by mutableStateOf(emptySet())
        private set

    /** The row whose file is downloading to be shared. */
    var downloadingId: String? by mutableStateOf(null)
        private set

    /** A download that landed, for the screen to hand to the share sheet once. */
    var shareReady: DriveLocalFile? by mutableStateOf(null)

    /** Counts the loads, so a slow one cannot land over a later one's answer. */
    private var generation = 0

    val isRoot: Boolean get() = folderId == null
    val isSearching: Boolean get() = searched != null
    val isTrash: Boolean get() = isRoot && !isSearching && view == DriveView.Trash
    val showsOwner: Boolean get() = isRoot && !isSearching && view == DriveView.Shared
    val isSelecting: Boolean get() = selection.isNotEmpty()

    val effectiveSort: DriveSort
        get() = sort ?: if (isRoot && !isSearching && view == DriveView.Recent) DriveSort.Updated else DriveSort.Name

    val effectiveDirection: SortDirection
        get() = direction ?: if (effectiveSort == DriveSort.Name) SortDirection.Asc else SortDirection.Desc

    /** Where an upload or a new folder goes: the folder's id, or "" for the root, which the server reads as the root. */
    val writeFolderId: String get() = folderId.orEmpty()

    /** The folder the create button adds to while this listing shows, or null when the person may not write here. */
    val createFolderId: String?
        get() = if (listing.value?.canWrite == true && !isTrash) writeFolderId else null

    /** The selected rows the listing still has. */
    val selectedRows: List<DriveRow>
        get() = listing.value?.rows.orEmpty().filter { it.id in selection }

    // What is shown

    fun select(view: DriveView) {
        if (view == this.view) return
        this.view = view
        saved[VIEW] = view.raw
        listing = LoadState.Loading
        actionError = null
        selection = emptySet()
    }

    fun choose(sort: DriveSort) {
        this.sort = sort
        saved[SORT] = sort.raw
    }

    fun choose(direction: SortDirection) {
        this.direction = direction
        saved[DIRECTION] = direction.raw
    }

    /** Puts the search in effect; an empty one clears it. Answers whether the listing must load again. */
    fun submitSearch(): Boolean {
        val text = query.trim()
        if (text.isEmpty()) return clearSearch()
        if (text == searched) return false
        searched = text
        saved[SEARCHED] = text
        listing = LoadState.Loading
        selection = emptySet()
        return true
    }

    /** Leaves the search; answers whether the listing must load again. */
    fun clearSearch(): Boolean {
        query = ""
        if (searched == null) return false
        searched = null
        saved[SEARCHED] = null
        listing = LoadState.Loading
        selection = emptySet()
        return true
    }

    // Selection

    fun toggle(id: String) {
        selection = if (id in selection) selection - id else selection + id
    }

    fun selectAll() {
        selection = listing.value?.rows.orEmpty().map { it.id }.toSet()
    }

    fun clearSelection() {
        selection = emptySet()
    }

    // Loading

    fun reload(client: WorkspaceClient) {
        viewModelScope.launch { load(client) }
    }

    fun refresh(client: WorkspaceClient) {
        viewModelScope.launch {
            refreshing = true
            try {
                load(client)
            } finally {
                refreshing = false
            }
        }
    }

    suspend fun load(client: WorkspaceClient) {
        generation += 1
        val mine = generation
        listing = listing.begin()
        try {
            val result = fetch(client)
            if (mine != generation) return
            listing = listing.finish(result)
            // A selected row that left the listing (trashed elsewhere) leaves the selection.
            val ids = result.rows.map { it.id }.toSet()
            if (selection.any { it !in ids }) selection = selection.intersect(ids)
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            if (mine != generation) return
            listing = listing.fail(error)
        }
    }

    private suspend fun fetch(client: WorkspaceClient): DriveListing {
        searched?.let { return client.drive(q = it, sort = sort, direction = direction) }
        folderId?.let { return client.drive(folder = it, sort = sort, direction = direction) }
        return client.drive(view = view, sort = sort, direction = direction)
    }

    // Changes, in the model's scope so leaving the screen never stops one halfway

    fun launch(work: suspend DriveModel.() -> Unit) {
        viewModelScope.launch { work() }
    }

    suspend fun setStar(ids: List<String>, on: Boolean, client: WorkspaceClient) {
        change { client.star(ids, on) }
    }

    suspend fun trash(ids: List<String>, client: WorkspaceClient) {
        if (change { client.trash(ids) }) {
            notice = DriveNotice(if (ids.size == 1) "Moved to the trash" else "${ids.size} items moved to the trash", ids)
        }
    }

    suspend fun restore(ids: List<String>, client: WorkspaceClient, announce: Boolean = true) {
        if (change { client.restore(ids) } && announce) {
            notice = DriveNotice(if (ids.size == 1) "Restored" else "${ids.size} items restored")
        }
    }

    suspend fun deleteForever(ids: List<String>, client: WorkspaceClient) {
        change { client.deleteForever(ids) }
    }

    suspend fun rename(row: DriveRow, name: String, client: WorkspaceClient) {
        change { client.rename(row.id, name) }
    }

    suspend fun move(ids: List<String>, targetId: String?, client: WorkspaceClient) {
        if (change { client.move(ids, targetId) }) {
            notice = DriveNotice(if (ids.size == 1) "Moved" else "${ids.size} items moved")
        }
    }

    suspend fun emptyTrash(client: WorkspaceClient) {
        change { client.emptyDriveTrash() }
    }

    /** Downloads the file under its name, then offers it to the share sheet ([shareReady]). */
    fun downloadToShare(row: DriveRow, client: WorkspaceClient, context: Context) {
        if (downloadingId != null) return
        downloadingId = row.id
        actionError = null
        viewModelScope.launch {
            try {
                val download = client.downloadFile(row.id, directory = DriveFiles.downloads(context))
                shareReady = DriveFiles.keep(context, download, row.id, row.name)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                actionError = failureMessage(error)
            } finally {
                downloadingId = null
            }
        }
    }

    /** Runs a change and tells every listing to read again; a failure shows its words here. */
    private suspend fun change(work: suspend () -> Unit): Boolean {
        actionError = null
        return try {
            work()
            selection = emptySet()
            ChangeSignal.drive.bump()
            true
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            actionError = failureMessage(error)
            false
        }
    }

    private companion object {
        const val VIEW = "view"
        const val SORT = "sort"
        const val DIRECTION = "direction"
        const val SEARCHED = "searched"
    }
}
