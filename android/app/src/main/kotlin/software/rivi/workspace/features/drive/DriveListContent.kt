package software.rivi.workspace.features.drive

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import software.rivi.workspace.app.LocalWorkspaceClient
import software.rivi.workspace.design.Theme
import software.rivi.workspace.design.components.EmptyState
import software.rivi.workspace.design.components.ErrorBanner
import software.rivi.workspace.design.components.LoadStateView
import software.rivi.workspace.kit.models.DriveListing
import software.rivi.workspace.kit.models.DriveRow
import software.rivi.workspace.kit.models.DriveView

/** The listing's rows under a pull to refresh: the last change's error, the uploads bound here, the rows, the storage. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DriveListContent(model: DriveModel, uploads: DriveUploads, padding: PaddingValues, perform: (DriveRow, DriveRowAction) -> Unit) {
    val client = LocalWorkspaceClient.current
    PullToRefreshBox(
        isRefreshing = model.refreshing,
        onRefresh = { model.refresh(client) },
        modifier = Modifier.padding(padding).fillMaxSize(),
    ) {
        LoadStateView(model.listing, retry = { model.load(client) }) { listing ->
            // Uploads show where they land: in their folder, and in My Drive for the root.
            val showsUploads = !model.isSearching && (!model.isRoot || model.view == DriveView.Mine)
            val pending = if (showsUploads) uploads.items(model.writeFolderId) else emptyList()
            val error = model.actionError
            if (listing.rows.isEmpty() && pending.isEmpty() && error == null) {
                EmptyState(emptyTitle(model), emptyIcon(model), description = emptyDescription(model, listing))
            } else {
                Rows(model, listing, pending, uploads, error, perform)
            }
        }
    }
}

@Composable
private fun Rows(
    model: DriveModel,
    listing: DriveListing,
    pending: List<DriveUploads.Item>,
    uploads: DriveUploads,
    error: String?,
    perform: (DriveRow, DriveRowAction) -> Unit,
) {
    val place = { row: DriveRow -> DriveRowPlace(inTrash = model.isTrash, canOpen = !(row.isFolder && model.isTrash), showsOwner = model.showsOwner) }
    // Room under the last row for the create button, so it never covers a row's menu.
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 96.dp)) {
        if (error != null) {
            item(key = "error") { ErrorBanner(error, Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) }
        }
        if (pending.isNotEmpty()) {
            item(key = "uploading") { SectionTitle("Uploading") }
            items(pending, key = { "upload-${it.id}" }) { item ->
                DriveUploadRow(item, uploads, Modifier.animateItem())
            }
        }
        items(listing.rows, key = { it.id }) { row ->
            val rowPlace = place(row)
            DriveSwipe(row, rowPlace.inTrash, enabled = !model.isSelecting, perform = { perform(row, it) }) {
                DriveRowItem(
                    row = row,
                    place = rowPlace,
                    selecting = model.isSelecting,
                    selected = row.id in model.selection,
                    downloading = model.downloadingId == row.id,
                    onToggle = { model.toggle(row.id) },
                    perform = { perform(row, it) },
                )
            }
        }
        if (model.isRoot && !model.isSearching) {
            item(key = "used") {
                Text(
                    "${DriveNames.bytes(listing.used)} used",
                    style = MaterialTheme.typography.bodySmall,
                    color = Theme.colors.muted,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                )
            }
        }
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleSmall,
        color = Theme.colors.muted,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 4.dp).semantics { heading() },
    )
}

private fun emptyTitle(model: DriveModel): String {
    if (model.isSearching) return "No results"
    if (!model.isRoot) return "This folder is empty"
    return when (model.view) {
        DriveView.Mine -> "No files yet"
        DriveView.Shared -> "Nothing shared with you"
        DriveView.Recent -> "Nothing recent"
        DriveView.Starred -> "No starred files"
        DriveView.Trash -> "The trash is empty"
        else -> "Nothing here"
    }
}

private fun emptyIcon(model: DriveModel) =
    when {
        model.isSearching -> Icons.Rounded.Search
        !model.isRoot -> Icons.Outlined.Folder
        else -> model.view.icon
    }

private fun emptyDescription(model: DriveModel, listing: DriveListing): String? {
    if (model.isSearching) return "Nothing is named like that."
    if (listing.canWrite && !model.isTrash) return "Add a folder, or upload a photo or a file."
    return null
}
