package software.rivi.workspace.features.mail

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DeleteForever
import androidx.compose.material.icons.outlined.Drafts
import androidx.compose.material.icons.outlined.Group
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import software.rivi.workspace.app.LocalAppModel
import software.rivi.workspace.design.Theme
import software.rivi.workspace.kit.models.FolderCounts
import software.rivi.workspace.kit.models.MailFolder

/**
 * The sheet the list's title opens: the mailboxes when the person is in a shared group inbox, the folders and the
 * mailbox's labels with their counts, then what the whole view can do.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MailFolderSheet(
    view: MailView,
    listsDrafts: Boolean,
    onDismiss: () -> Unit,
    selectMailbox: (String?) -> Unit,
    select: (MailView) -> Unit,
    readAll: () -> Unit,
    empty: () -> Unit,
) {
    val app = LocalAppModel.current
    val me = app.me
    val counts = app.mailCounts
    val labels = app.mailLabels
    fun then(action: () -> Unit): () -> Unit = {
        onDismiss()
        action()
    }
    ModalBottomSheet(onDismissRequest = onDismiss) {
        LazyColumn(Modifier.fillMaxWidth().navigationBarsPadding()) {
            if (me != null && me.mailboxes.isNotEmpty()) {
                item(key = "mailboxes") { Heading("Mailboxes") }
                item(key = "box-own") {
                    SheetRow(me.user.name, Icons.Outlined.Person, unreadDetail(me.counts.inboxUnread), app.box == null, then { selectMailbox(null) })
                }
                items(me.mailboxes, key = { "box-${it.id}" }) { box ->
                    SheetRow(box.name, Icons.Outlined.Group, unreadDetail(box.counts.inboxUnread), app.box == box.id, then { selectMailbox(box.id) })
                }
                item(key = "mailboxes-divider") { HorizontalDivider(Modifier.padding(vertical = 8.dp)) }
                item(key = "folders") { Heading("Folders") }
            }
            items(listedFolders, key = { "folder-${it.raw}" }) { folder ->
                SheetRow(folder.title, folder.icon, folderDetail(folder, counts), view == MailView.Folder(folder), then { select(MailView.Folder(folder)) })
            }
            if (labels.isNotEmpty()) {
                item(key = "labels-divider") { HorizontalDivider(Modifier.padding(vertical = 8.dp)) }
                item(key = "labels") { Heading("Labels") }
                items(labels, key = { "label-${it.id}" }) { label ->
                    SheetRow(
                        label.name,
                        null,
                        unreadDetail(counts?.labels?.get(label.id) ?: 0),
                        view == MailView.Label(label),
                        then { select(MailView.Label(label)) },
                        dot = Theme.label(label.color.raw),
                    )
                }
            }
            if (!listsDrafts || view.canEmpty) {
                item(key = "actions-divider") { HorizontalDivider(Modifier.padding(vertical = 8.dp)) }
            }
            if (!listsDrafts) {
                item(key = "read-all") { SheetRow("Mark all as read", Icons.Outlined.Drafts, null, false, then(readAll), role = Role.Button) }
            }
            if (view.canEmpty) {
                item(key = "empty") {
                    SheetRow("Empty ${view.title}", Icons.Outlined.DeleteForever, null, false, then(empty), role = Role.Button, destructive = true)
                }
            }
        }
    }
}

@Composable
private fun Heading(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleSmall,
        color = Theme.colors.accent,
        modifier = Modifier.padding(start = 24.dp, top = 8.dp, bottom = 4.dp).semantics { heading() },
    )
}

@Composable
private fun SheetRow(
    title: String,
    icon: ImageVector?,
    detail: String?,
    selected: Boolean,
    onClick: () -> Unit,
    dot: Color? = null,
    role: Role = Role.RadioButton,
    destructive: Boolean = false,
) {
    val tint = if (destructive) Theme.colors.red else if (selected) Theme.colors.accent else Theme.colors.muted
    ListItem(
        leadingContent = {
            if (icon != null) {
                Icon(icon, contentDescription = null, tint = tint)
            } else if (dot != null) {
                Box(Modifier.padding(6.dp).size(12.dp).background(dot, CircleShape))
            }
        },
        trailingContent = detail?.let { { Text(it, style = MaterialTheme.typography.labelMedium, color = Theme.colors.muted) } },
        colors = ListItemDefaults.colors(containerColor = if (selected) Theme.colors.selected else Color.Transparent),
        modifier = Modifier.selectable(selected = selected, onClick = onClick, role = role),
    ) { Text(title, color = if (destructive) Theme.colors.red else Color.Unspecified) }
}

private fun unreadDetail(unread: Int): String? = if (unread > 0) "$unread unread" else null

/** "12 unread" beside Inbox and Spam; the count beside Snoozed, Drafts and Scheduled. */
internal fun folderDetail(folder: MailFolder, counts: FolderCounts?): String? {
    counts ?: return null
    return when (folder) {
        MailFolder.Inbox -> unreadDetail(counts.inboxUnread)
        MailFolder.Spam -> unreadDetail(counts.spamUnread)
        MailFolder.Snoozed -> counts.snoozed.takeIf { it > 0 }?.toString()
        MailFolder.Drafts -> counts.drafts.takeIf { it > 0 }?.toString()
        MailFolder.Scheduled -> counts.scheduled.takeIf { it > 0 }?.toString()
        else -> null
    }
}
