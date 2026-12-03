package software.rivi.workspace.features.mail

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.DeleteForever
import androidx.compose.material.icons.outlined.Drafts
import androidx.compose.material.icons.outlined.Email
import androidx.compose.material.icons.outlined.Markunread
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import software.rivi.workspace.app.LocalWorkspaceClient
import software.rivi.workspace.design.Theme
import software.rivi.workspace.design.components.EmptyState
import software.rivi.workspace.design.components.ErrorBanner
import software.rivi.workspace.design.components.LoadStateView
import software.rivi.workspace.design.components.WorkspaceLoader
import software.rivi.workspace.design.components.rememberRowSwipeState
import software.rivi.workspace.kit.models.ListRow
import software.rivi.workspace.kit.models.MailFolder
import software.rivi.workspace.kit.models.ThreadIntent

/**
 * The list under the bars: the conversations (or Drafts and Scheduled's drafts), pulled to refresh, the next page as
 * the last row shows, a swipe on a row (right: read or unread; left: to the trash, or for good from it), a tap to open
 * and a long press to select.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MailListContent(
    model: MailModel,
    padding: PaddingValues,
    openThread: (String) -> Unit,
    openDraft: (String) -> Unit,
    run: (MailMenuAction, List<String>, Set<String>) -> Unit,
) {
    val client = LocalWorkspaceClient.current
    val scope = rememberCoroutineScope()
    var refreshing by remember { mutableStateOf(false) }
    PullToRefreshBox(
        isRefreshing = refreshing,
        onRefresh = {
            scope.launch {
                refreshing = true
                try {
                    model.load(client)
                } finally {
                    refreshing = false
                }
            }
        },
        modifier = Modifier.fillMaxSize().padding(padding),
    ) {
        LoadStateView(model.list, retry = { model.load(client) }) {
            if (model.isEmpty) {
                Box(Modifier.fillMaxSize()) {
                    model.actionError?.let { ErrorBanner(it, Modifier.padding(16.dp)) }
                    EmptyState(emptyTitle(model), Icons.Outlined.Email, description = emptyDescription(model))
                }
            } else {
                Rows(model, openThread, openDraft, run, loadMore = { model.loadMore(client) })
            }
        }
    }
}

@Composable
private fun Rows(
    model: MailModel,
    openThread: (String) -> Unit,
    openDraft: (String) -> Unit,
    run: (MailMenuAction, List<String>, Set<String>) -> Unit,
    loadMore: () -> Unit,
) {
    val state = rememberLazyListState()
    val inSnoozed = model.view.folderOrNull == MailFolder.Snoozed
    LazyColumn(state = state, modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 96.dp)) {
        model.actionError?.let { error ->
            item(key = "error") { ErrorBanner(error, Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) }
        }
        if (model.listsDrafts) {
            items(model.drafts, key = { it.id }) { draft ->
                MailDraftRow(draft, onClick = { openDraft(draft.id) }, modifier = Modifier.animateItem())
                HorizontalDivider(Modifier.padding(start = 16.dp), color = Theme.colors.border)
                LastRowLoads(model.drafts.lastOrNull()?.id == draft.id, loadMore)
            }
        } else {
            items(model.threads, key = { it.id }) { row ->
                val selecting = model.isSelecting
                SwipeRow(row, enabled = !selecting, run = run, modifier = Modifier.animateItem()) {
                    MailThreadRow(
                        row,
                        inSnoozed = inSnoozed,
                        selected = row.id in model.selection,
                        onClick = { if (selecting) model.toggleSelection(row.id) else openThread(row.id) },
                        onLongClick = { model.toggleSelection(row.id) },
                    )
                }
                HorizontalDivider(Modifier.padding(start = 66.dp), color = Theme.colors.border)
                LastRowLoads(model.threads.lastOrNull()?.id == row.id, loadMore)
            }
        }
        if (model.isLoadingMore) {
            item(key = "more") {
                Box(Modifier.fillMaxWidth().padding(vertical = 8.dp), contentAlignment = Alignment.Center) { WorkspaceLoader(size = 18.dp) }
            }
        }
    }
}

/** Asks for the next page once the last row is composed, as it comes on screen. */
@Composable
private fun LastRowLoads(isLast: Boolean, loadMore: () -> Unit) {
    if (isLast) LaunchedEffect(Unit) { loadMore() }
}

/** A row with its swipes: right marks it read or unread, left moves it to the trash (from the trash: for good). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SwipeRow(
    row: ListRow,
    enabled: Boolean,
    run: (MailMenuAction, List<String>, Set<String>) -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val state = rememberRowSwipeState()
    val scope = rememberCoroutineScope()
    val inTrash = row.folder == MailFolder.Trash
    SwipeToDismissBox(
        state = state,
        modifier = modifier,
        gesturesEnabled = enabled,
        backgroundContent = {
            val direction = state.dismissDirection
            val (color, icon, words) =
                when (direction) {
                    SwipeToDismissBoxValue.StartToEnd ->
                        Triple(Theme.colors.accent, if (row.unread) Icons.Outlined.Drafts else Icons.Outlined.Markunread, if (row.unread) "Read" else "Unread")
                    SwipeToDismissBoxValue.EndToStart ->
                        Triple(Theme.colors.red, if (inTrash) Icons.Outlined.DeleteForever else Icons.Outlined.Delete, if (inTrash) "Delete" else "Trash")
                    else -> Triple(Color.Transparent, null, "")
                }
            Row(
                Modifier.fillMaxSize().background(color).padding(horizontal = 24.dp),
                horizontalArrangement = if (direction == SwipeToDismissBoxValue.EndToStart) Arrangement.End else Arrangement.Start,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (icon != null) {
                    val tint = if (direction == SwipeToDismissBoxValue.StartToEnd) Theme.colors.onAccent else Color.White
                    Icon(icon, contentDescription = null, tint = tint)
                    Text(words, color = tint, style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(horizontal = 8.dp))
                }
            }
        },
        onDismiss = { value ->
            when (value) {
                SwipeToDismissBoxValue.StartToEnd ->
                    run(MailMenuAction.Intent(if (row.unread) ThreadIntent.Read else ThreadIntent.Unread), listOf(row.id), emptySet())
                SwipeToDismissBoxValue.EndToStart ->
                    run(if (inTrash) MailMenuAction.DeleteForGood else MailMenuAction.Intent(ThreadIntent.Trash), listOf(row.id), emptySet())
                else -> Unit
            }
            // The row goes with the action when it leaves the view; it slides back otherwise.
            scope.launch { state.reset() }
        },
    ) { content() }
}

private fun emptyTitle(model: MailModel): String =
    when {
        model.query.isNotEmpty() -> "No results"
        model.listsDrafts -> "No drafts"
        else -> "No conversations"
    }

private fun emptyDescription(model: MailModel): String =
    if (model.query.isEmpty()) "Nothing in ${model.view.title} right now." else "Nothing matches ${model.query}."
