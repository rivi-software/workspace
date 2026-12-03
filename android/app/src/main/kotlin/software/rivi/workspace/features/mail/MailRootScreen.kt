package software.rivi.workspace.features.mail

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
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
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.compose.composable
import androidx.navigation.toRoute
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import software.rivi.workspace.app.AccountButton
import software.rivi.workspace.app.AssistantButton
import software.rivi.workspace.app.ChangeSignal
import software.rivi.workspace.app.CreateButton
import software.rivi.workspace.app.LocalAppModel
import software.rivi.workspace.app.LocalWorkspaceClient
import software.rivi.workspace.app.ReloadOnChange
import software.rivi.workspace.app.ReloadWhileOpen
import software.rivi.workspace.design.Theme
import software.rivi.workspace.kit.models.ComposeSource
import software.rivi.workspace.kit.models.ThreadIntent

/** The Mail tab's start destination. */
@Serializable
data object MailRoot

/** A conversation, in the mailbox [box] (a shared inbox's id; null for the person's own). */
@Serializable
data class MailThread(val id: String, val box: String? = null)

/**
 * The Mail tab's destinations, in the tab's own navigation host (`MainScreen`): the list, and a conversation pushed
 * over it, which tells the list's model what it did so the list offers the undo.
 */
fun NavGraphBuilder.mailGraph(nav: NavHostController) {
    composable<MailRoot> { MailRootScreen(nav) }
    composable<MailThread> { entry ->
        val route = entry.toRoute<MailThread>()
        val rootEntry = remember(entry) { runCatching { nav.getBackStackEntry<MailRoot>() }.getOrNull() }
        val list: MailModel? = rootEntry?.let { viewModel(it) }
        MailThreadScreen(
            threadId = route.id,
            box = route.box,
            onBack = { nav.popBackStack() },
            onAction = { action, result -> list?.note(result, action) },
        )
    }
}

/** A tapped notification's conversation, opened on Mail's back stack over the root. */
fun NavHostController.openMailThread(threadId: String) {
    val ready = runCatching { graph }.isSuccess
    if (!ready) {
        // The tab's host has not composed yet; its root opens it once it does.
        MailPendingThread.id = threadId
        return
    }
    navigate(MailThread(threadId)) {
        popUpTo<MailRoot>()
        launchSingleTop = true
    }
}

/** A conversation a notification asked for before Mail's host was ready. */
internal object MailPendingThread {
    var id: String? by mutableStateOf(null)
}

/**
 * Mail: the mailbox Mail shows (`LocalAppModel.current.box`), its folders and conversations. The title opens the
 * folders, labels and mailboxes; search, a selection with its bar, the undo snackbar and the sheets the menus ask for.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MailRootScreen(nav: NavHostController) {
    val app = LocalAppModel.current
    val client = LocalWorkspaceClient.current
    val model: MailModel = viewModel()
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    var searching by rememberSaveable { mutableStateOf(model.query.isNotEmpty()) }
    var showingFolders by rememberSaveable { mutableStateOf(false) }
    var compose by rememberSaveable { mutableStateOf<String?>(null) }
    var snoozing by rememberSaveable { mutableStateOf<List<String>?>(null) }
    var snoozingSnoozed by rememberSaveable { mutableStateOf(false) }
    var labeling by rememberSaveable { mutableStateOf<List<String>?>(null) }
    var labelingApplied by rememberSaveable { mutableStateOf(emptyList<String>()) }
    var deleting by rememberSaveable { mutableStateOf<List<String>?>(null) }
    var confirmingEmpty by rememberSaveable { mutableStateOf(false) }
    val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior(rememberTopAppBarState())

    // The first showing, another mailbox from the folders, or the shared inbox on show gone: the list follows.
    LaunchedEffect(app.box) { if (!model.started || model.box != app.box) model.showMailbox(app.box, client) else model.load(client) }
    ReloadWhileOpen { model.load(client) }
    ReloadOnChange(ChangeSignal.mail) {
        // A message sent or a draft kept moves the counts the folders show too.
        app.refreshMe()
        model.load(client)
    }
    LaunchedEffect(MailPendingThread.id) {
        val pending = MailPendingThread.id ?: return@LaunchedEffect
        MailPendingThread.id = null
        nav.navigate(MailThread(pending)) { launchSingleTop = true }
    }
    val undo = model.undo
    LaunchedEffect(undo?.id) {
        undo ?: return@LaunchedEffect
        val result = snackbar.showSnackbar(undo.words, actionLabel = "Undo", duration = SnackbarDuration.Short)
        if (result == SnackbarResult.ActionPerformed) model.undoLast(client) { app.refreshMe() } else model.undoShown(undo.id)
    }
    BackHandler(enabled = model.isSelecting) { model.selection = emptySet() }

    /** Runs what a menu, a swipe or the bar asked for on [ids]. */
    fun perform(action: MailMenuAction, ids: List<String>, labelIds: Set<String>) {
        when (action) {
            is MailMenuAction.Intent -> model.act(action.intent, ids, client, action.until, action.labelId) { app.refreshMe() }
            MailMenuAction.PickSnooze -> {
                snoozingSnoozed = model.facts(ids.toSet()).snoozed
                snoozing = ids
            }
            MailMenuAction.PickLabels -> {
                labelingApplied = labelIds.toList()
                labeling = ids
            }
            MailMenuAction.DeleteForGood -> deleting = ids
        }
    }

    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            when {
                model.isSelecting ->
                    TopAppBar(
                        title = { Text("${model.selection.size} selected") },
                        navigationIcon = {
                            IconButton(onClick = { model.selection = emptySet() }) { Icon(Icons.Rounded.Close, contentDescription = "Done") }
                        },
                        colors = TopAppBarDefaults.topAppBarColors(containerColor = Theme.colors.selected),
                    )
                searching ->
                    MailSearchBar(
                        text = model.searchText,
                        onText = { text ->
                            model.searchText = text
                            if (text.isEmpty()) scope.launch { model.clearSearch(client) }
                        },
                        onSubmit = { scope.launch { model.search(client) } },
                        onClose = {
                            searching = false
                            scope.launch { model.clearSearch(client) }
                        },
                    )
                else ->
                    TopAppBar(
                        title = { FolderTitle(title(model, app.mailbox?.name)) { showingFolders = true } },
                        navigationIcon = { AssistantButton() },
                        actions = {
                            IconButton(onClick = { searching = true }) { Icon(Icons.Outlined.Search, contentDescription = "Search") }
                            AccountButton()
                        },
                        scrollBehavior = scrollBehavior,
                        colors =
                            TopAppBarDefaults.topAppBarColors(
                                containerColor = MaterialTheme.colorScheme.background,
                                scrolledContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                            ),
                    )
            }
        },
        bottomBar = {
            if (model.isSelecting) {
                val facts = model.facts(model.selection)
                MailSelectionBar(facts, perform = { action -> perform(action, facts.ids, facts.labelIds) })
            }
        },
        snackbarHost = { SnackbarHost(snackbar) },
        floatingActionButton = { if (!model.isSelecting) CreateButton() },
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding ->
        MailListContent(
            model,
            padding,
            openThread = { id -> nav.navigate(MailThread(id, model.box)) },
            openDraft = { id -> compose = MailComposeRequest.encode(ComposeSource.Draft(id)) },
            run = ::perform,
        )
    }

    if (showingFolders) {
        MailFolderSheet(
            view = model.view,
            listsDrafts = model.listsDrafts,
            onDismiss = { showingFolders = false },
            selectMailbox = { box -> app.showMailbox(box) },
            select = { view ->
                searching = false
                scope.launch { model.show(view, client) }
            },
            readAll = { model.readAll(client) { app.refreshMe() } },
            empty = { confirmingEmpty = true },
        )
    }
    compose?.let { encoded ->
        MailComposeDialog(MailComposeRequest.decode(encoded), box = model.box) { changed ->
            compose = null
            if (changed) ChangeSignal.mail.bump()
        }
    }
    snoozing?.let { ids ->
        MailSnoozeSheet(
            snoozed = snoozingSnoozed,
            onDismiss = { snoozing = null },
            onPick = { until -> perform(MailMenuAction.Intent(ThreadIntent.Snooze, until = until), ids, emptySet()) },
            onUnsnooze = { perform(MailMenuAction.Intent(ThreadIntent.Unsnooze), ids, emptySet()) },
        )
    }
    labeling?.let { ids ->
        MailLabelPicker(ids, labelingApplied.toSet(), model.box, onDismiss = { labeling = null }) {
            scope.launch { model.load(client) }
            app.refreshMe()
        }
    }
    deleting?.let { ids ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text("Delete for good?") },
            text = { Text("What is deleted for good cannot be brought back.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        deleting = null
                        perform(MailMenuAction.Intent(ThreadIntent.Delete), ids, emptySet())
                    },
                ) { Text(if (ids.size == 1) "Delete conversation" else "Delete ${ids.size} conversations", color = Theme.colors.red) }
            },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("Cancel") } },
        )
    }
    if (confirmingEmpty) {
        val name = model.view.title
        AlertDialog(
            onDismissRequest = { confirmingEmpty = false },
            title = { Text("Empty $name?") },
            text = { Text("Every conversation in it is deleted for good.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmingEmpty = false
                        model.empty(client) { app.refreshMe() }
                    },
                ) { Text("Empty $name", color = Theme.colors.red) }
            },
            dismissButton = { TextButton(onClick = { confirmingEmpty = false }) { Text("Cancel") } },
        )
    }
}

/** The folder's title; in a shared group inbox its name, beside the folder unless it is the inbox. */
internal fun title(model: MailModel, mailboxName: String?): String {
    if (mailboxName == null) return model.title
    return if (model.title == MailView.Inbox.title) mailboxName else "${model.title} · $mailboxName"
}

/** The title as a button that opens the folders, with the menu's arrow. */
@Composable
private fun FolderTitle(text: String, onClick: () -> Unit) {
    TextButton(onClick = onClick) {
        Text(text, style = MaterialTheme.typography.titleLarge, color = Theme.colors.foreground, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Icon(Icons.Rounded.ArrowDropDown, contentDescription = "Folders and labels", tint = Theme.colors.muted, modifier = Modifier.size(24.dp))
    }
}
