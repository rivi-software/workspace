package software.rivi.workspace.features.drive

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SelectAll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.TopAppBarScrollBehavior
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavHostController
import androidx.navigation.toRoute
import software.rivi.workspace.app.AccountButton
import software.rivi.workspace.app.AssistantButton
import software.rivi.workspace.app.LocalWorkspaceClient
import software.rivi.workspace.design.Theme
import software.rivi.workspace.kit.models.DriveSort
import software.rivi.workspace.kit.models.SortDirection

@OptIn(ExperimentalMaterial3Api::class)
private val TopAppBarScrollBehavior?.colors
    @Composable get() =
        TopAppBarDefaults.topAppBarColors(
            containerColor = MaterialTheme.colorScheme.background,
            scrolledContainerColor = MaterialTheme.colorScheme.surfaceContainer,
        )

/**
 * The listing's bar: at the root the Assistant, the view's title with its menu and the avatar, as every tab's root; in
 * a folder the way back, the folder's name with where it sits under it (a tap on it goes up the trail). Both carry the
 * search, the uploads and the sort.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DriveTopBar(
    model: DriveModel,
    nav: NavHostController,
    fallbackTitle: String?,
    scrollBehavior: TopAppBarScrollBehavior,
    onSearch: () -> Unit,
    onEmptyTrash: () -> Unit,
) {
    TopAppBar(
        title = { if (model.isRoot) ViewPicker(model) else FolderTitle(model, nav, fallbackTitle ?: "Folder") },
        navigationIcon = {
            if (model.isRoot) {
                AssistantButton()
            } else {
                IconButton(onClick = { nav.popBackStack() }) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back") }
            }
        },
        actions = {
            IconButton(onClick = onSearch) { Icon(Icons.Rounded.Search, contentDescription = "Search by name") }
            DriveUploadsButton()
            SortMenu(model, onEmptyTrash)
            if (model.isRoot) AccountButton()
        },
        scrollBehavior = scrollBehavior,
        colors = scrollBehavior.colors,
    )
}

/** The root's title: the view on show, and a menu of the views, as the iPhone's title menu. */
@Composable
private fun ViewPicker(model: DriveModel) {
    val client = LocalWorkspaceClient.current
    var open by rememberSaveable { mutableStateOf(false) }
    Box {
        Row(
            Modifier.clickable(onClickLabel = "Change the view", role = Role.DropdownList) { open = true },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(model.view.title, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.semantics { heading() })
            Icon(Icons.Rounded.ArrowDropDown, contentDescription = null)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            DRIVE_VIEWS.forEach { view ->
                DropdownMenuItem(
                    text = { Text(view.title) },
                    leadingIcon = { Icon(view.icon, contentDescription = null) },
                    trailingIcon = { if (view == model.view) Icon(Icons.Rounded.Check, contentDescription = "Shown") },
                    onClick = {
                        open = false
                        if (view != model.view) {
                            model.select(view)
                            model.reload(client)
                        }
                    },
                )
            }
        }
    }
}

/** A folder's name, and the trail above it; a tap opens the trail to go up to any folder on it. */
@Composable
private fun FolderTitle(model: DriveModel, nav: NavHostController, fallback: String) {
    val listing = model.listing.value
    val name = listing?.folder?.name ?: fallback
    val crumbs = listing?.crumbs.orEmpty()
    val top = DriveNames.trail(listing?.folder?.role, emptyList())
    var open by rememberSaveable { mutableStateOf(false) }
    Box {
        Column(
            Modifier.clickable(enabled = listing != null, onClickLabel = "Go up", role = Role.DropdownList) { open = true },
        ) {
            Text(name, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.semantics { heading() })
            if (listing != null) {
                Text(
                    DriveNames.trail(listing.folder?.role, crumbs.map { it.name }),
                    style = MaterialTheme.typography.bodySmall,
                    color = Theme.colors.muted,
                    maxLines = 1,
                    overflow = TextOverflow.StartEllipsis,
                )
            }
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            DropdownMenuItem(text = { Text(top) }, onClick = {
                open = false
                nav.popBackStack<DriveRoot>(inclusive = false)
            })
            crumbs.forEach { crumb ->
                DropdownMenuItem(text = { Text(crumb.name) }, onClick = {
                    open = false
                    nav.goUpTo(crumb.id, crumb.name)
                })
            }
        }
    }
}

/** Back to a folder on the trail: popped back to where it is on the stack, else opened over My Drive. */
private fun NavHostController.goUpTo(folderId: String, name: String) {
    while (true) {
        val previous = previousBackStackEntry ?: break
        if (!previous.destination.hasRoute<DriveFolder>()) break
        popBackStack()
        if (previous.toRoute<DriveFolder>().id == folderId) return
    }
    navigate(DriveFolder(folderId, name)) { popUpTo<DriveRoot> { inclusive = false } }
}

/** The search by name, in the bar: Enter searches, an emptied field shows the listing again. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DriveSearchBar(model: DriveModel, scrollBehavior: TopAppBarScrollBehavior, onClose: () -> Unit) {
    val client = LocalWorkspaceClient.current
    val keyboard = LocalSoftwareKeyboardController.current
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { if (!model.isSearching) focus.requestFocus() }
    TopAppBar(
        navigationIcon = {
            IconButton(onClick = onClose) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Close search") }
        },
        title = {
            TextField(
                value = model.query,
                onValueChange = { text ->
                    model.query = text
                    if (text.isEmpty() && model.isSearching && model.clearSearch()) model.reload(client)
                },
                placeholder = { Text("Search by name") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions =
                    KeyboardActions(onSearch = {
                        keyboard?.hide()
                        if (model.submitSearch()) model.reload(client)
                    }),
                colors =
                    TextFieldDefaults.colors(
                        focusedContainerColor = Color.Transparent,
                        unfocusedContainerColor = Color.Transparent,
                        focusedIndicatorColor = Color.Transparent,
                        unfocusedIndicatorColor = Color.Transparent,
                    ),
                modifier = Modifier.focusRequester(focus),
            )
        },
        actions = {
            if (model.query.isNotEmpty()) {
                IconButton(onClick = {
                    model.query = ""
                    if (model.clearSearch()) model.reload(client)
                    focus.requestFocus()
                }) { Icon(Icons.Rounded.Close, contentDescription = "Clear") }
            }
        },
        scrollBehavior = scrollBehavior,
        colors = scrollBehavior.colors,
    )
}

/** The bar while picking: how many, all of them, and the way out. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DriveSelectionBar(model: DriveModel, scrollBehavior: TopAppBarScrollBehavior) {
    TopAppBar(
        navigationIcon = {
            IconButton(onClick = { model.clearSelection() }) { Icon(Icons.Rounded.Close, contentDescription = "Stop selecting") }
        },
        title = { Text("${model.selection.size} selected") },
        actions = {
            IconButton(onClick = { model.selectAll() }) { Icon(Icons.Rounded.SelectAll, contentDescription = "Select all") }
        },
        scrollBehavior = scrollBehavior,
        colors = TopAppBarDefaults.topAppBarColors(containerColor = Theme.colors.selected, scrolledContainerColor = Theme.colors.selected),
    )
}

/** The sort and its order, and in the trash the way to empty it. */
@Composable
private fun SortMenu(model: DriveModel, onEmptyTrash: () -> Unit) {
    val client = LocalWorkspaceClient.current
    var open by rememberSaveable { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }) { Icon(Icons.AutoMirrored.Rounded.Sort, contentDescription = "Sort and more") }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            Text("Sort by", style = MaterialTheme.typography.labelMedium, color = Theme.colors.muted, modifier = Modifier.menuHeader())
            listOf(DriveSort.Name to "Name", DriveSort.Updated to "Updated", DriveSort.Size to "Size").forEach { (sort, label) ->
                Choice(label, model.effectiveSort == sort) {
                    open = false
                    model.choose(sort)
                    model.reload(client)
                }
            }
            HorizontalDivider()
            Text("Order", style = MaterialTheme.typography.labelMedium, color = Theme.colors.muted, modifier = Modifier.menuHeader())
            listOf(SortDirection.Asc to "Ascending", SortDirection.Desc to "Descending").forEach { (direction, label) ->
                Choice(label, model.effectiveDirection == direction) {
                    open = false
                    model.choose(direction)
                    model.reload(client)
                }
            }
            if (model.isTrash) {
                HorizontalDivider()
                DropdownMenuItem(
                    text = { Text("Empty trash", color = Theme.colors.red) },
                    leadingIcon = { Icon(Icons.Outlined.DeleteSweep, contentDescription = null, tint = Theme.colors.red) },
                    onClick = {
                        open = false
                        onEmptyTrash()
                    },
                )
            }
        }
    }
}

@Composable
private fun Choice(label: String, chosen: Boolean, onClick: () -> Unit) {
    DropdownMenuItem(
        text = { Text(label) },
        trailingIcon = { if (chosen) Icon(Icons.Rounded.Check, contentDescription = "Chosen") },
        onClick = onClick,
        modifier = Modifier.semantics { selected = chosen },
    )
}

private fun Modifier.menuHeader(): Modifier = semantics { heading() }.padding(horizontal = 12.dp, vertical = 8.dp)
