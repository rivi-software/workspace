package software.rivi.workspace.features.drive

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.DriveFileMove
import androidx.compose.material.icons.automirrored.outlined.Undo
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.DeleteForever
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberTopAppBarState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import software.rivi.workspace.app.ChangeSignal
import software.rivi.workspace.app.CreateButton
import software.rivi.workspace.app.LocalCreateCenter
import software.rivi.workspace.app.LocalWorkspaceClient
import software.rivi.workspace.app.ReloadOnChange
import software.rivi.workspace.app.ReloadWhileOpen
import software.rivi.workspace.design.Theme
import software.rivi.workspace.design.components.FloatingActionBar
import software.rivi.workspace.design.components.LoadState
import software.rivi.workspace.kit.models.DriveRow

/**
 * A listing: the root in one of its views (picked from the title's menu), or a folder pushed from its row. The uploads
 * bound for it sit on top, the search and the sort are in the bar, each row has its menu and swipes, and a long press
 * starts picking several for one action. While it shows, the create button's new folders and uploads go to it where the
 * person may write.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DriveListingScreen(model: DriveModel, nav: NavHostController, fallbackTitle: String?) {
    val client = LocalWorkspaceClient.current
    val context = LocalContext.current
    val uploads = DriveUploads.current()
    val snackbar = remember { SnackbarHostState() }
    val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior(rememberTopAppBarState())
    var searchOpen by rememberSaveable { mutableStateOf(model.isSearching) }
    var renamingId by rememberSaveable { mutableStateOf<String?>(null) }
    var movingIds by rememberSaveable { mutableStateOf<List<String>?>(null) }
    var deletingIds by rememberSaveable { mutableStateOf<List<String>?>(null) }
    var emptyingTrash by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(model) { if (model.listing == LoadState.Idle) model.load(client) }
    ReloadWhileOpen { model.load(client) }
    ReloadOnChange(ChangeSignal.drive) { model.load(client) }
    TellCreateCenter(model.createFolderId)

    val shareReady = model.shareReady
    LaunchedEffect(shareReady) {
        if (shareReady != null) {
            model.shareReady = null
            DriveFiles.share(context, shareReady)
        }
    }
    val notice = model.notice
    LaunchedEffect(notice) {
        if (notice == null) return@LaunchedEffect
        val undo = notice.restoreIds
        val result = snackbar.showSnackbar(notice.message, actionLabel = if (undo.isEmpty()) null else "Undo", withDismissAction = undo.isEmpty())
        if (model.notice == notice) model.notice = null
        if (result == SnackbarResult.ActionPerformed) model.launch { restore(undo, client, announce = false) }
    }

    BackHandler(enabled = model.isSelecting) { model.clearSelection() }
    BackHandler(enabled = searchOpen && !model.isSelecting) {
        searchOpen = false
        if (model.clearSearch()) model.reload(client)
    }

    fun rows(ids: List<String>?): List<DriveRow> = model.listing.value?.rows.orEmpty().filter { ids?.contains(it.id) == true }

    fun perform(row: DriveRow, action: DriveRowAction) {
        when (action) {
            DriveRowAction.Open ->
                if (row.isFolder) nav.navigate(DriveFolder(row.id, row.name)) else nav.navigate(DriveFile(row.id, row.name))
            DriveRowAction.Rename -> renamingId = row.id
            DriveRowAction.Move -> movingIds = listOf(row.id)
            DriveRowAction.Share -> model.downloadToShare(row, client, context.applicationContext)
            DriveRowAction.Trash -> model.launch { trash(listOf(row.id), client) }
            DriveRowAction.Restore -> model.launch { restore(listOf(row.id), client) }
            DriveRowAction.DeleteForever -> deletingIds = listOf(row.id)
            is DriveRowAction.Star -> model.launch { setStar(listOf(row.id), action.on, client) }
        }
    }

    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            when {
                model.isSelecting -> DriveSelectionBar(model, scrollBehavior)
                searchOpen ->
                    DriveSearchBar(model, scrollBehavior, onClose = {
                        searchOpen = false
                        if (model.clearSearch()) model.reload(client)
                    })
                else ->
                    DriveTopBar(
                        model = model,
                        nav = nav,
                        fallbackTitle = fallbackTitle,
                        scrollBehavior = scrollBehavior,
                        onSearch = { searchOpen = true },
                        onEmptyTrash = { emptyingTrash = true },
                    )
            }
        },
        bottomBar = { if (model.isSelecting) SelectionActions(model, onMove = { movingIds = it }, onDelete = { deletingIds = it }) },
        snackbarHost = { SnackbarHost(snackbar) },
        floatingActionButton = { if (!model.isSelecting) CreateButton() },
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding ->
        DriveListContent(model, uploads, padding, ::perform)
    }

    rows(listOfNotNull(renamingId)).firstOrNull()?.let { row ->
        DriveNameDialog(
            title = "Rename",
            message = if (row.isFolder) "A new name for the folder." else "A new name for the file.",
            confirm = "Rename",
            initial = row.name,
            onDismiss = { renamingId = null },
            onConfirm = { name ->
                renamingId = null
                model.launch { rename(row, name, client) }
            },
        )
    }
    val moving = rows(movingIds)
    if (moving.isNotEmpty()) {
        DriveMoveSheet(moving, onDismiss = { movingIds = null }) { target ->
            movingIds = null
            model.launch { move(moving.map { it.id }, target, client) }
        }
    }
    val deleting = rows(deletingIds)
    if (deleting.isNotEmpty()) {
        DriveConfirmDialog(
            title = "Delete for good?",
            message = "It leaves the trash and cannot be brought back.",
            confirm = if (deleting.size == 1) "Delete ${deleting.first().name}" else "Delete ${deleting.size} items",
            onDismiss = { deletingIds = null },
            onConfirm = { model.launch { deleteForever(deleting.map { it.id }, client) } },
        )
    }
    if (emptyingTrash) {
        DriveConfirmDialog(
            title = "Empty the trash?",
            message = "Everything in it is deleted for good.",
            confirm = "Empty trash",
            onDismiss = { emptyingTrash = false },
            onConfirm = { model.launch { emptyTrash(client) } },
        )
    }
}

/**
 * Tells the create button where it adds while this listing shows, and takes it back when the listing leaves (a folder
 * pushed over it sets its own first; the root coming back sets "" again).
 */
@Composable
private fun TellCreateCenter(folderId: String?) {
    val center = LocalCreateCenter.current
    DisposableEffect(center, folderId) {
        center.driveFolderId = folderId
        onDispose { if (center.driveFolderId == folderId) center.driveFolderId = null }
    }
}

/** The actions on the picked rows, floating over the listing: star, move and trash, or restore and delete in the trash. */
@Composable
private fun SelectionActions(model: DriveModel, onMove: (List<String>) -> Unit, onDelete: (List<String>) -> Unit) {
    val client = LocalWorkspaceClient.current
    val rows = model.selectedRows
    val ids = rows.map { it.id }
    Box(Modifier.navigationBarsPadding()) {
        FloatingActionBar {
            if (model.isTrash) {
                BarAction("Restore", Icons.AutoMirrored.Outlined.Undo) { model.launch { restore(ids, client) } }
                BarAction("Delete", Icons.Outlined.DeleteForever, danger = true) { onDelete(ids) }
            } else {
                val starring = rows.any { !it.starred }
                BarAction(if (starring) "Star" else "Unstar", if (starring) Icons.Rounded.Star else Icons.Outlined.StarOutline) {
                    model.launch { setStar(ids, starring, client) }
                }
                BarAction("Move", Icons.AutoMirrored.Outlined.DriveFileMove) { onMove(ids) }
                BarAction("Trash", Icons.Outlined.Delete, danger = true) { model.launch { trash(ids, client) } }
            }
        }
    }
}

@Composable
private fun BarAction(label: String, icon: ImageVector, danger: Boolean = false, onClick: () -> Unit) {
    val color = if (danger) Theme.colors.red else Theme.colors.foreground
    TextButton(onClick = onClick) {
        Icon(icon, contentDescription = null, tint = color)
        Spacer(Modifier.width(6.dp))
        Text(label, color = color)
    }
}
