package software.rivi.workspace.features.drive

import android.content.ActivityNotFoundException
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.browser.customtabs.CustomTabsIntent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.DriveFileMove
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.automirrored.outlined.Undo
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.DeleteForever
import androidx.compose.material.icons.outlined.DriveFileRenameOutline
import androidx.compose.material.icons.outlined.SaveAlt
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.rememberTopAppBarState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.navigation.NavHostController
import kotlinx.coroutines.launch
import software.rivi.workspace.app.LocalWorkspaceClient
import software.rivi.workspace.design.Theme
import software.rivi.workspace.design.components.ErrorBanner
import software.rivi.workspace.design.components.LoadStateView
import software.rivi.workspace.design.components.failureMessage
import software.rivi.workspace.kit.models.DrivePreview
import software.rivi.workspace.kit.models.DriveRow
import software.rivi.workspace.kit.models.NodeDetails

/**
 * A file's page: the preview on top (the image once it is here, else the kind with a way to open the file in another
 * app), then its details and who it is shared with, with the star, the share and the changes in the bar.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DriveNodeScreen(model: DriveNodeModel, nav: NavHostController, fallbackTitle: String) {
    val client = LocalWorkspaceClient.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior(rememberTopAppBarState())
    var viewingImage by rememberSaveable { mutableStateOf(false) }
    var renaming by rememberSaveable { mutableStateOf(false) }
    var moving by rememberSaveable { mutableStateOf(false) }
    var confirmingDelete by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(model) { model.start(client, context.applicationContext) }
    LaunchedEffect(model.left) { if (model.left) nav.popBackStack() }

    val saver =
        rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(model.file.value?.mimeType ?: "application/octet-stream")) { target ->
            val kept = model.file.value
            if (target == null || kept == null) return@rememberLauncherForActivityResult
            scope.launch {
                val words =
                    try {
                        DriveFiles.saveTo(context, kept, target)
                        "Saved to the phone"
                    } catch (error: Exception) {
                        failureMessage(error) ?: return@launch
                    }
                snackbar.showSnackbar(words)
            }
        }

    /** Downloads when needed, then shows the file: the image viewer, or the app the person picks for the rest. */
    fun open(details: NodeDetails) {
        scope.launch {
            val kept = model.download(client, context) ?: return@launch
            if (details.preview == DrivePreview.Image && model.image != null) {
                viewingImage = true
            } else {
                DriveFiles.open(context, kept)?.let { model.actionError = it }
            }
        }
    }

    fun share() {
        scope.launch { model.download(client, context)?.let { DriveFiles.share(context, it) } }
    }

    fun save() {
        scope.launch { model.download(client, context)?.let { saver.launch(it.name) } }
    }

    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            TopAppBar(
                title = { Text(model.node?.name ?: fallbackTitle, maxLines = 1, overflow = TextOverflow.MiddleEllipsis) },
                navigationIcon = {
                    IconButton(onClick = { nav.popBackStack() }) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back") }
                },
                actions = {
                    model.node?.let { node ->
                        IconButton(onClick = { model.launch { setStar(!node.starred, client) } }) {
                            if (node.starred) {
                                Icon(Icons.Rounded.Star, contentDescription = "Unstar", tint = Theme.colors.star)
                            } else {
                                Icon(Icons.Outlined.StarOutline, contentDescription = "Star")
                            }
                        }
                        IconButton(onClick = ::share, enabled = !model.file.isLoading) { Icon(Icons.Outlined.Share, contentDescription = "Share") }
                        MoreMenu(
                            node = node,
                            onRename = { renaming = true },
                            onMove = { moving = true },
                            onTrash = { model.launch { trash(client) } },
                            onRestore = { model.launch { restore(client) } },
                            onDelete = { confirmingDelete = true },
                            onSave = ::save,
                            onOpenInWorkspace = {
                                val address = client.server.toString().removeSuffix("/") + "/drive/d/" + client.pathComponent(model.nodeId)
                                try {
                                    CustomTabsIntent.Builder().build().launchUrl(context, address.toUri())
                                } catch (_: ActivityNotFoundException) {
                                    // No browser on the phone: nothing to open it in.
                                }
                            },
                        )
                    }
                },
                scrollBehavior = scrollBehavior,
                colors =
                    TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.background,
                        scrolledContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                    ),
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding ->
        PullToRefreshBox(
            isRefreshing = model.refreshing,
            onRefresh = { model.refresh(client) },
            modifier = Modifier.padding(padding).fillMaxSize(),
        ) {
            LoadStateView(model.details, retry = { model.load(client) }) { details ->
                LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
                    model.actionError?.let { error ->
                        item(key = "error") { ErrorBanner(error, Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) }
                    }
                    item(key = "header") {
                        DriveNodeHeader(details, model.file, model.progress, model.image) { open(details) }
                    }
                    driveNodeDetails(details)
                    driveNodeSharing(details)
                }
            }
        }
    }

    val image = model.image
    if (viewingImage && image != null) {
        DriveImageViewer(image, model.node?.name.orEmpty()) { viewingImage = false }
    }
    model.node?.let { node ->
        if (renaming) {
            DriveNameDialog(
                title = "Rename",
                message = if (node.isFolder) "A new name for the folder." else "A new name for the file.",
                confirm = "Rename",
                initial = node.name,
                onDismiss = { renaming = false },
                onConfirm = { name ->
                    renaming = false
                    model.launch { rename(name, client) }
                },
            )
        }
        if (moving) {
            DriveMoveSheet(listOf(node), onDismiss = { moving = false }) { target ->
                moving = false
                model.launch { move(target, client) }
            }
        }
    }
    if (confirmingDelete) {
        DriveConfirmDialog(
            title = "Delete for good?",
            message = "It leaves the trash and cannot be brought back.",
            confirm = "Delete",
            onDismiss = { confirmingDelete = false },
            onConfirm = { model.launch { deleteForever(client) } },
        )
    }
}

@Composable
private fun MoreMenu(
    node: DriveRow,
    onRename: () -> Unit,
    onMove: () -> Unit,
    onTrash: () -> Unit,
    onRestore: () -> Unit,
    onDelete: () -> Unit,
    onSave: () -> Unit,
    onOpenInWorkspace: () -> Unit,
) {
    var open by rememberSaveable { mutableStateOf(false) }
    @Composable
    fun Item(label: String, icon: ImageVector, danger: Boolean = false, action: () -> Unit) {
        DropdownMenuItem(
            text = { Text(label, color = if (danger) Theme.colors.red else MaterialTheme.colorScheme.onSurface) },
            leadingIcon = { Icon(icon, contentDescription = null, tint = if (danger) Theme.colors.red else Theme.colors.muted) },
            onClick = {
                open = false
                action()
            },
        )
    }
    Box {
        IconButton(onClick = { open = true }) { Icon(Icons.Rounded.MoreVert, contentDescription = "More") }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            if (node.trashedAt != null) {
                Item("Restore", Icons.AutoMirrored.Outlined.Undo, action = onRestore)
                Item("Delete for good", Icons.Outlined.DeleteForever, danger = true, action = onDelete)
            } else {
                Item("Rename", Icons.Outlined.DriveFileRenameOutline, action = onRename)
                Item("Move", Icons.AutoMirrored.Outlined.DriveFileMove, action = onMove)
                Item("Trash", Icons.Outlined.Delete, danger = true, action = onTrash)
            }
            HorizontalDivider()
            Item("Save to the phone", Icons.Outlined.SaveAlt, action = onSave)
            Item("Open in the workspace", Icons.AutoMirrored.Outlined.OpenInNew, action = onOpenInWorkspace)
        }
    }
}
