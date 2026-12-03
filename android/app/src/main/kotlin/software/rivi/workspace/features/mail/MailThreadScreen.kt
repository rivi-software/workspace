package software.rivi.workspace.features.mail

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Forward
import androidx.compose.material.icons.automirrored.outlined.Reply
import androidx.compose.material.icons.automirrored.outlined.ReplyAll
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.NotificationsOff
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.launch
import software.rivi.workspace.app.ChangeSignal
import software.rivi.workspace.app.LocalAppModel
import software.rivi.workspace.app.LocalWorkspaceClient
import software.rivi.workspace.design.Theme
import software.rivi.workspace.design.components.ErrorBanner
import software.rivi.workspace.design.components.LoadStateView
import software.rivi.workspace.kit.models.ComposeSource
import software.rivi.workspace.kit.models.MailFolder
import software.rivi.workspace.kit.models.ReplyMode
import software.rivi.workspace.kit.models.ThreadAction
import software.rivi.workspace.kit.models.ThreadActionResult
import software.rivi.workspace.kit.models.ThreadDetail
import software.rivi.workspace.kit.models.ThreadIntent

/**
 * A conversation: its subject and labels, the messages oldest first, reply, reply all and forward under them, and the
 * actions on it in the bar and its menu. [onAction] hears an action that succeeded, before the screen goes back.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MailThreadScreen(threadId: String, box: String?, onBack: () -> Unit, onAction: (ThreadAction, ThreadActionResult) -> Unit) {
    val app = LocalAppModel.current
    val client = LocalWorkspaceClient.current
    val context = LocalContext.current
    val model: MailThreadModel = viewModel(key = "mail-thread-$threadId-${box.orEmpty()}") { MailThreadModel(threadId, box) }
    val scope = rememberCoroutineScope()
    var compose by rememberSaveable { mutableStateOf<String?>(null) }
    var pickingSnooze by rememberSaveable { mutableStateOf(false) }
    var pickingLabels by rememberSaveable { mutableStateOf(false) }
    var confirmingDelete by rememberSaveable { mutableStateOf(false) }
    var menuOpen by rememberSaveable { mutableStateOf(false) }
    var refreshing by rememberSaveable { mutableStateOf(false) }
    val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior(rememberTopAppBarState())

    LaunchedEffect(model) { if (model.detail.value == null) model.load(client) { app.refreshMe() } }

    fun run(action: MailMenuAction) {
        when (action) {
            is MailMenuAction.Intent ->
                model.act(action.intent, client, action.until, action.labelId) { done, result ->
                    onAction(done, result)
                    app.refreshMe()
                    if (MailThreadModel.pops(done.intent)) onBack() else model.load(client)
                }
            MailMenuAction.PickSnooze -> pickingSnooze = true
            MailMenuAction.PickLabels -> pickingLabels = true
            MailMenuAction.DeleteForGood -> confirmingDelete = true
        }
    }

    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            TopAppBar(
                title = { Text(model.detail.value?.thread?.subject.orEmpty(), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back") } },
                actions = {
                    val facts = model.facts
                    val enabled = facts != null && !model.isActing
                    if (facts != null && facts.folder != MailFolder.Archive) {
                        BarButton(Icons.Outlined.Archive, "Archive", enabled) { run(MailMenuAction.Intent(ThreadIntent.Archive)) }
                    }
                    if (facts != null && facts.folder != MailFolder.Trash) {
                        BarButton(Icons.Outlined.Delete, "Move to Trash", enabled) { run(MailMenuAction.Intent(ThreadIntent.Trash)) }
                    }
                    Box {
                        BarButton(Icons.Outlined.MoreVert, "More", enabled) { menuOpen = true }
                        if (facts != null) MailThreadMenu(menuOpen, { menuOpen = false }, facts, ::run)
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
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding ->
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
            LoadStateView(model.detail, retry = { model.load(client) }) { detail ->
                Conversation(
                    detail,
                    model,
                    reply = { mode ->
                        detail.messages.lastOrNull()?.let { last ->
                            compose = MailComposeRequest.encode(ComposeSource.Reply(last.id, mode))
                        }
                    },
                    openAttachment = { attachment ->
                        model.open(attachment, client, context) { file ->
                            if (file.isImage) model.preview = file else MailAttachments.openExternally(context, file)
                        }
                    },
                    composeTo = { address -> compose = MailComposeRequest.encode(ComposeSource.To(address)) },
                )
            }
        }
    }

    compose?.let { encoded ->
        MailComposeDialog(MailComposeRequest.decode(encoded), box = box) { changed ->
            compose = null
            if (changed) {
                scope.launch { model.load(client) }
                // The list behind and the folders' counts show the reply or the draft too.
                ChangeSignal.mail.bump()
            }
        }
    }
    if (pickingSnooze) {
        MailSnoozeSheet(
            snoozed = model.facts?.snoozed == true,
            onDismiss = { pickingSnooze = false },
            onPick = { until -> run(MailMenuAction.Intent(ThreadIntent.Snooze, until = until)) },
            onUnsnooze = { run(MailMenuAction.Intent(ThreadIntent.Unsnooze)) },
        )
    }
    if (pickingLabels) {
        MailLabelPicker(listOf(threadId), model.facts?.labelIds.orEmpty(), box, onDismiss = { pickingLabels = false }) {
            scope.launch { model.load(client) }
            app.refreshMe()
        }
    }
    model.preview?.let { file -> MailImagePreview(file) { model.preview = null } }
    if (confirmingDelete) {
        AlertDialog(
            onDismissRequest = { confirmingDelete = false },
            title = { Text("Delete for good?") },
            text = { Text("What is deleted for good cannot be brought back.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmingDelete = false
                        run(MailMenuAction.Intent(ThreadIntent.Delete))
                    },
                ) { Text("Delete conversation", color = Theme.colors.red) }
            },
            dismissButton = { TextButton(onClick = { confirmingDelete = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun Conversation(
    detail: ThreadDetail,
    model: MailThreadModel,
    reply: (ReplyMode) -> Unit,
    openAttachment: (software.rivi.workspace.kit.models.Attachment) -> Unit,
    composeTo: (String) -> Unit,
) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        model.actionError?.let { ErrorBanner(it) }
        Header(detail)
        detail.messages.forEach { message ->
            MailMessageCard(
                message = message,
                box = model.box,
                expanded = message.id in model.expanded,
                images = message.id in model.imagesLoaded,
                downloading = model.downloading,
                toggle = { model.toggle(message.id) },
                loadImages = { model.loadImages(message.id) },
                open = openAttachment,
                composeTo = composeTo,
            )
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            ReplyButton("Reply", Icons.AutoMirrored.Outlined.Reply) { reply(ReplyMode.Reply) }
            ReplyButton("Reply all", Icons.AutoMirrored.Outlined.ReplyAll) { reply(ReplyMode.All) }
            ReplyButton("Forward", Icons.AutoMirrored.Outlined.Forward) { reply(ReplyMode.Forward) }
        }
    }
}

@Composable
private fun Header(detail: ThreadDetail) {
    Column(Modifier.padding(bottom = 4.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            detail.thread.subject.ifEmpty { "(No subject)" },
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.semantics { heading() },
        )
        val until = detail.thread.snoozedUntil
        if (detail.labels.isNotEmpty() || until != null || detail.thread.muted) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                detail.labels.forEach { MailLabelChip(it) }
                if (until != null) Mark(Icons.Outlined.Schedule, MailSnooze.label(until), Theme.colors.amber)
                if (detail.thread.muted) Mark(Icons.Outlined.NotificationsOff, "Muted", Theme.colors.muted)
            }
        }
    }
}

@Composable
private fun Mark(icon: ImageVector, text: String, color: androidx.compose.ui.graphics.Color) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Icon(icon, contentDescription = null, tint = color, modifier = Modifier.size(14.dp))
        Text(text, style = MaterialTheme.typography.labelMedium, color = color)
    }
}

@Composable
private fun ReplyButton(text: String, icon: ImageVector, onClick: () -> Unit) {
    OutlinedButton(onClick = onClick, contentPadding = ButtonDefaults.ButtonWithIconContentPadding) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(ButtonDefaults.IconSize))
        Text(text, modifier = Modifier.padding(start = ButtonDefaults.IconSpacing))
    }
}
