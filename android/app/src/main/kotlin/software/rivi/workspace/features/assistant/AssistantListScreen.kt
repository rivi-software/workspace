package software.rivi.workspace.features.assistant

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AddComment
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.rememberTopAppBarState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import software.rivi.workspace.app.LocalWorkspaceClient
import software.rivi.workspace.app.ReloadWhileOpen
import software.rivi.workspace.design.Theme
import software.rivi.workspace.design.components.ErrorBanner
import software.rivi.workspace.design.components.LoadStateView
import software.rivi.workspace.design.components.RelativeDateText
import software.rivi.workspace.design.components.WorkspaceFab
import software.rivi.workspace.design.components.rememberRowSwipeState
import software.rivi.workspace.kit.models.ConversationRef

/**
 * The conversations, newest first: a tap opens one, a swipe deletes one after asking, and the floating button starts a
 * new one. With none yet, the opening questions, each of which starts a conversation with it.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AssistantListScreen(model: AssistantModel, onClose: () -> Unit, onOpen: (String) -> Unit, onAsk: (String?) -> Unit) {
    val client = LocalWorkspaceClient.current
    var pendingDelete by rememberSaveable { mutableStateOf<String?>(null) }
    val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior(rememberTopAppBarState())

    LaunchedEffect(model, client) { if (model.conversations.value == null) model.load(client) }
    // Back from a conversation, the titles and times moved on; and a conversation can change in the browser.
    ReloadWhileOpen { model.load(client).join() }

    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            TopAppBar(
                title = { Text("Assistant") },
                navigationIcon = {
                    IconButton(onClick = onClose) { Icon(Icons.Rounded.Close, contentDescription = "Close") }
                },
                scrollBehavior = scrollBehavior,
                colors =
                    TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.background,
                        scrolledContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                    ),
            )
        },
        floatingActionButton = { WorkspaceFab(Icons.Outlined.AddComment, "New conversation", onClick = { onAsk(null) }) },
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding ->
        PullToRefreshBox(
            isRefreshing = model.refreshing,
            onRefresh = { model.refresh(client) },
            modifier = Modifier.fillMaxSize().padding(padding),
        ) {
            LoadStateView(model.conversations, retry = { model.load(client).join() }) { list ->
                Column(Modifier.fillMaxSize()) {
                    model.deleteError?.let { ErrorBanner(it, Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) }
                    if (list.conversations.isEmpty()) {
                        Empty(list.suggestions, onAsk)
                    } else {
                        Conversations(list.conversations, onOpen, onDelete = { pendingDelete = it.id })
                    }
                }
            }
        }
    }

    val deleting = pendingDelete?.let { id -> model.conversations.value?.conversations?.firstOrNull { it.id == id } }
    if (deleting != null) {
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text("Delete this conversation?") },
            text = { Text(deleting.title) },
            confirmButton = {
                TextButton(
                    onClick = {
                        pendingDelete = null
                        model.delete(client, deleting.id)
                    },
                ) { Text("Delete", color = Theme.colors.red) }
            },
            dismissButton = { TextButton(onClick = { pendingDelete = null }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun Conversations(conversations: List<ConversationRef>, onOpen: (String) -> Unit, onDelete: (ConversationRef) -> Unit) {
    // Room at the end for the floating button.
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 88.dp)) {
        items(conversations, key = { it.id }) { conversation ->
            ConversationRow(conversation, onOpen = { onOpen(conversation.id) }, onDelete = { onDelete(conversation) })
        }
    }
}

/** A conversation; a swipe from the end asks to delete it, and TalkBack offers the same as an action. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ConversationRow(conversation: ConversationRef, onOpen: () -> Unit, onDelete: () -> Unit) {
    val swipe = rememberRowSwipeState()
    val scope = rememberCoroutineScope()
    SwipeToDismissBox(
        state = swipe,
        enableDismissFromStartToEnd = false,
        onDismiss = { value ->
            if (value == SwipeToDismissBoxValue.EndToStart) onDelete()
            // The row stays until the delete is confirmed; the dialog's answer decides.
            scope.launch { swipe.reset() }
        },
        backgroundContent = {
            // Only while swiping: at rest the row's rounded corners showed red behind them.
            if (swipe.dismissDirection == SwipeToDismissBoxValue.EndToStart) {
                Box(
                    Modifier.fillMaxSize().background(Theme.colors.red).padding(horizontal = 24.dp),
                    contentAlignment = Alignment.CenterEnd,
                ) {
                    Icon(Icons.Outlined.Delete, contentDescription = null, tint = Color.White)
                }
            }
        },
    ) {
        ListItem(
            onClick = onOpen,
            supportingContent = {
                RelativeDateText(conversation.updatedAt, color = Theme.colors.muted, style = MaterialTheme.typography.bodySmall)
            },
            colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.background),
            modifier = Modifier.semantics { customActions = listOf(CustomAccessibilityAction("Delete") { onDelete(); true }) },
        ) {
            Text(conversation.title, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** No conversations yet: what the assistant is, and the opening questions. */
@Composable
private fun Empty(suggestions: List<String>, onAsk: (String?) -> Unit) {
    // At least the screen's height, so the words sit in its middle and still scroll at the largest font sizes.
    BoxWithConstraints(Modifier.fillMaxSize()) {
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .heightIn(min = maxHeight)
                .padding(start = 32.dp, end = 32.dp, top = 24.dp, bottom = 96.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(28.dp, Alignment.CenterVertically),
        ) {
            AssistantIntro(centered = true)
            if (suggestions.isNotEmpty()) {
                AssistantSuggestions(suggestions, onSelect = { onAsk(it) }, modifier = Modifier.fillMaxWidth(), centered = true)
            }
        }
    }
}
