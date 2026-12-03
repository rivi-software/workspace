package software.rivi.workspace.features.mail

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Label
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.DeleteForever
import androidx.compose.material.icons.outlined.Drafts
import androidx.compose.material.icons.outlined.Markunread
import androidx.compose.material.icons.outlined.MoveToInbox
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.NotificationsOff
import androidx.compose.material.icons.outlined.Report
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.vector.ImageVector
import software.rivi.workspace.design.Theme
import software.rivi.workspace.kit.models.MailFolder
import software.rivi.workspace.kit.models.ThreadIntent

/**
 * The actions on a conversation, as the selection bar's menu and the conversation's own menu list them: the iPhone
 * app's menu, with Snooze and Labels opening their sheets (the presets, a date, Unsnooze; each label, a new one).
 */
@Composable
fun MailThreadMenu(expanded: Boolean, onDismiss: () -> Unit, facts: MailThreadFacts, perform: (MailMenuAction) -> Unit) {
    DropdownMenu(expanded = expanded, onDismissRequest = onDismiss) {
        val run: (MailMenuAction) -> Unit = { action ->
            onDismiss()
            perform(action)
        }
        if (facts.starred) {
            MenuItem("Unstar", Icons.Outlined.StarOutline) { run(MailMenuAction.Intent(ThreadIntent.Unstar)) }
        } else {
            MenuItem("Star", Icons.Rounded.Star) { run(MailMenuAction.Intent(ThreadIntent.Star)) }
        }
        if (facts.folder != MailFolder.Archive) {
            MenuItem("Archive", Icons.Outlined.Archive) { run(MailMenuAction.Intent(ThreadIntent.Archive)) }
        }
        if (facts.folder != MailFolder.Trash) {
            MenuItem("Move to Trash", Icons.Outlined.Delete) { run(MailMenuAction.Intent(ThreadIntent.Trash)) }
        }
        if (facts.folder == MailFolder.Spam) {
            MenuItem("Not spam", Icons.Outlined.VerifiedUser) { run(MailMenuAction.Intent(ThreadIntent.Inbox)) }
        } else {
            MenuItem("Mark as spam", Icons.Outlined.Report) { run(MailMenuAction.Intent(ThreadIntent.Spam)) }
        }
        if (facts.unread) {
            MenuItem("Mark as read", Icons.Outlined.Drafts) { run(MailMenuAction.Intent(ThreadIntent.Read)) }
        } else {
            MenuItem("Mark as unread", Icons.Outlined.Markunread) { run(MailMenuAction.Intent(ThreadIntent.Unread)) }
        }
        if (facts.muted) {
            MenuItem("Unmute", Icons.Outlined.Notifications) { run(MailMenuAction.Intent(ThreadIntent.Unmute)) }
        } else {
            MenuItem("Mute", Icons.Outlined.NotificationsOff) { run(MailMenuAction.Intent(ThreadIntent.Mute)) }
        }
        MenuItem("Snooze", Icons.Outlined.Schedule) { run(MailMenuAction.PickSnooze) }
        MenuItem("Labels", Icons.AutoMirrored.Outlined.Label) { run(MailMenuAction.PickLabels) }
        if (facts.folder != MailFolder.Inbox && facts.folder != MailFolder.Spam) {
            MenuItem("Move to Inbox", Icons.Outlined.MoveToInbox) { run(MailMenuAction.Intent(ThreadIntent.Inbox)) }
        }
        if (facts.folder == MailFolder.Trash || facts.folder == MailFolder.Spam) {
            HorizontalDivider()
            MenuItem("Delete for good", Icons.Outlined.DeleteForever, destructive = true) { run(MailMenuAction.DeleteForGood) }
        }
    }
}

@Composable
private fun MenuItem(text: String, icon: ImageVector, destructive: Boolean = false, onClick: () -> Unit) {
    val color = if (destructive) Theme.colors.red else null
    DropdownMenuItem(
        text = { if (color != null) Text(text, color = color) else Text(text) },
        leadingIcon = { if (color != null) Icon(icon, contentDescription = null, tint = color) else Icon(icon, contentDescription = null) },
        onClick = onClick,
    )
}
