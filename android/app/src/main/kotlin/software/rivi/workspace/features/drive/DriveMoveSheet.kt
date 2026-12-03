package software.rivi.workspace.features.drive

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import software.rivi.workspace.app.LocalWorkspaceClient
import software.rivi.workspace.design.Theme
import software.rivi.workspace.design.components.EmptyState
import software.rivi.workspace.design.components.LoadState
import software.rivi.workspace.design.components.LoadStateView
import software.rivi.workspace.design.components.PrimaryActionButton
import software.rivi.workspace.design.components.fail
import software.rivi.workspace.kit.api.endpoints.drive
import software.rivi.workspace.kit.models.DriveListing
import software.rivi.workspace.kit.models.DriveRow

/**
 * Picks a new folder for [rows]: the person's own tree from My Drive down, folders only (never one being moved, so
 * nothing goes into itself), with "Move here" on the folder in view. [onChoose] gets the folder's id, null for My
 * Drive.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DriveMoveSheet(rows: List<DriveRow>, onDismiss: () -> Unit, onChoose: (String?) -> Unit) {
    val client = LocalWorkspaceClient.current
    // The folders gone down into, as two lists so they keep through a rotation.
    var ids by rememberSaveable { mutableStateOf(listOf<String>()) }
    var names by rememberSaveable { mutableStateOf(listOf<String>()) }
    val folderId = ids.lastOrNull()
    var attempt by remember { mutableIntStateOf(0) }
    val listing by produceState<LoadState<DriveListing>>(LoadState.Loading, folderId, attempt) {
        value = LoadState.Loading
        value =
            try {
                LoadState.Loaded(if (folderId == null) client.drive() else client.drive(folder = folderId))
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                LoadState.Loading.fail(error)
            }
    }
    val moving = rows.map { it.id }.toSet()
    val alreadyHere = rows.all { it.parentId == folderId }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberBottomSheetState(SheetValue.Hidden, setOf(SheetValue.Hidden, SheetValue.Expanded))) {
        Column(Modifier.fillMaxHeight(0.8f).navigationBarsPadding()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                if (ids.isNotEmpty()) {
                    IconButton(onClick = {
                        ids = ids.dropLast(1)
                        names = names.dropLast(1)
                    }) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Up") }
                } else {
                    Box(Modifier.size(12.dp))
                }
                Text(
                    listing.value?.folder?.name ?: names.lastOrNull() ?: "My Drive",
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f).semantics { heading() },
                )
                TextButton(onClick = onDismiss) { Text("Cancel") }
            }
            Box(Modifier.weight(1f)) {
                LoadStateView(listing, retry = { attempt += 1 }) { loaded ->
                    val folders = loaded.rows.filter { it.isFolder && it.id !in moving }
                    if (folders.isEmpty()) {
                        EmptyState("No folders here", Icons.Outlined.Folder, description = "Move it here, or go back.")
                    } else {
                        LazyColumn {
                            items(folders, key = { it.id }) { folder ->
                                FolderRow(folder) {
                                    ids = ids + folder.id
                                    names = names + folder.name
                                }
                            }
                        }
                    }
                }
            }
            PrimaryActionButton(
                text = "Move here",
                onClick = { onChoose(folderId) },
                enabled = !alreadyHere && listing.value != null,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
            )
        }
    }
}

@Composable
private fun FolderRow(folder: DriveRow, onOpen: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp).clickable(onClickLabel = "Open", onClick = onOpen).padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        DriveKindTile(DriveFileKind.Folder, side = 32.dp)
        // A sheet's content color is the muted one; a folder's name reads as any row's.
        Text(
            folder.name,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null, tint = Theme.colors.faint)
    }
}
