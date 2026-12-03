package software.rivi.workspace.features.mail

import android.text.format.Formatter
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AudioFile
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.PictureAsPdf
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import software.rivi.workspace.app.LocalWorkspaceClient
import software.rivi.workspace.design.Theme
import software.rivi.workspace.design.components.AvatarView
import software.rivi.workspace.design.components.PersonChip
import software.rivi.workspace.design.components.RelativeDateText
import software.rivi.workspace.design.components.RelativeDates
import software.rivi.workspace.kit.models.Address
import software.rivi.workspace.kit.models.Attachment
import software.rivi.workspace.kit.models.DeliveryStatus
import software.rivi.workspace.kit.models.MailAppearance
import software.rivi.workspace.kit.models.MessageView

/**
 * One message as a card: who wrote it (and, in a shared inbox, which member sent it), to whom, when, its body and its
 * files; one line when it is not expanded. A tap on the header expands or collapses it.
 */
@Composable
fun MailMessageCard(
    message: MessageView,
    box: String?,
    expanded: Boolean,
    images: Boolean,
    downloading: String?,
    toggle: () -> Unit,
    loadImages: () -> Unit,
    open: (Attachment) -> Unit,
    composeTo: (String) -> Unit,
) {
    var showingRecipients by rememberSaveable(message.id) { mutableStateOf(false) }
    val shape = RoundedCornerShape(16.dp)
    Column(
        Modifier
            .fillMaxWidth()
            .background(Theme.colors.elevated, shape)
            .border(1.dp, Theme.colors.border, shape)
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Header(message, expanded, showingRecipients, toggle) { showingRecipients = !showingRecipients }
        if (expanded) {
            if (showingRecipients) Recipients(message)
            Delivery(message)
            MailMessageBody(message, box, images, composeTo)
            if (message.remoteImages && !images) {
                OutlinedButton(onClick = loadImages, contentPadding = ButtonDefaults.ButtonWithIconContentPadding) {
                    Icon(Icons.Outlined.Image, contentDescription = null, modifier = Modifier.size(ButtonDefaults.IconSize))
                    Text("Load images", modifier = Modifier.padding(start = ButtonDefaults.IconSpacing))
                }
            }
            val files = message.attachments.filter { !it.inline }
            if (files.isNotEmpty()) Attachments(files, downloading, open)
        }
    }
}

@Composable
private fun Header(message: MessageView, expanded: Boolean, showingRecipients: Boolean, toggle: () -> Unit, toggleRecipients: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClickLabel = if (expanded) "Collapse" else "Expand", role = Role.Button, onClick = toggle),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        AvatarView(message.from.displayName, size = 36.dp)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    message.from.displayName,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (expanded) {
                    Text(RelativeDates.spoken(message.date), style = MaterialTheme.typography.labelSmall, color = Theme.colors.muted)
                } else {
                    RelativeDateText(message.date, color = Theme.colors.muted, style = MaterialTheme.typography.labelSmall)
                }
            }
            message.sentBy?.let { sentBy ->
                // In a shared group inbox, which member wrote it, as the console shows.
                Text("Sent by $sentBy", style = MaterialTheme.typography.labelMedium, color = Theme.colors.muted, maxLines = 1)
            }
            if (expanded) {
                if (message.from.name != null) {
                    Text(message.from.email, style = MaterialTheme.typography.labelMedium, color = Theme.colors.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Row(
                    Modifier
                        .clickable(onClickLabel = if (showingRecipients) "Hide recipients" else "Show recipients", onClick = toggleRecipients)
                        .padding(vertical = 4.dp)
                        .semantics { stateDescription = if (showingRecipients) "Shown" else "Hidden" },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        recipientsLine(message),
                        style = MaterialTheme.typography.labelMedium,
                        color = Theme.colors.muted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    Icon(
                        if (showingRecipients) Icons.Rounded.KeyboardArrowUp else Icons.Rounded.KeyboardArrowDown,
                        contentDescription = null,
                        tint = Theme.colors.muted,
                        modifier = Modifier.size(16.dp),
                    )
                }
            } else {
                Text(snippet(message.text), style = MaterialTheme.typography.bodyMedium, color = Theme.colors.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/** "to Ada, Bob, cc Carol": who got it, on one line. */
internal fun recipientsLine(message: MessageView): String {
    val parts = mutableListOf<String>()
    if (message.to.isNotEmpty()) parts += "to ${message.to.joinToString(", ") { it.displayName }}"
    if (message.cc.isNotEmpty()) parts += "cc ${message.cc.joinToString(", ") { it.displayName }}"
    if (message.bcc.isNotEmpty()) parts += "bcc ${message.bcc.joinToString(", ") { it.displayName }}"
    return if (parts.isEmpty()) "No recipients" else parts.joinToString(", ")
}

/** The first line of the text, for the collapsed card. */
internal fun snippet(text: String): String = text.lineSequence().firstOrNull { it.isNotBlank() }?.trim().orEmpty()

@Composable
private fun Recipients(message: MessageView) {
    Column(
        Modifier.fillMaxWidth().background(Theme.colors.canvas, RoundedCornerShape(10.dp)).padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        RecipientRow("To", message.to)
        if (message.cc.isNotEmpty()) RecipientRow("Cc", message.cc)
        if (message.bcc.isNotEmpty()) RecipientRow("Bcc", message.bcc)
        message.replyTo?.let { RecipientRow("Reply to", listOf(it)) }
    }
}

@Composable
private fun RecipientRow(title: String, people: List<Address>) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(title, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, color = Theme.colors.muted)
        people.forEach { person ->
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                PersonChip(person)
                if (person.name != null) {
                    Text(person.email, style = MaterialTheme.typography.labelMedium, color = Theme.colors.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

@Composable
private fun Delivery(message: MessageView) {
    val words = message.deliveryError ?: if (message.deliveryStatus == DeliveryStatus.Failed) "Not delivered" else return
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Rounded.Warning, contentDescription = null, tint = Theme.colors.red, modifier = Modifier.size(16.dp))
        Text(words, style = MaterialTheme.typography.bodyMedium, color = Theme.colors.red)
    }
}

/** The message's body: its HTML document in a web view, or its text, which also stands in when the document fails. */
@Composable
private fun MailMessageBody(message: MessageView, box: String?, images: Boolean, composeTo: (String) -> Unit) {
    val client = LocalWorkspaceClient.current
    val context = LocalContext.current
    val appearance = if (Theme.colors.dark) MailAppearance.Dark else MailAppearance.Light
    var failed by remember(message.id, appearance, images) { mutableStateOf(false) }
    if (message.hasHtml && !failed) {
        val request = remember(message.id, appearance, images, box) { client.documentRequest(message.id, appearance, images, box) }
        MailHtmlView(
            request,
            server = client.server,
            onLink = { uri -> MailDocuments.open(context, uri, composeTo) },
            onFailed = { failed = true },
        )
    } else {
        if (failed) {
            Text("The formatted message didn’t load, so here is its text.", style = MaterialTheme.typography.bodySmall, color = Theme.colors.red)
        }
        SelectionContainer {
            Text(message.text, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.fillMaxWidth())
        }
    }
}

@Composable
private fun Attachments(files: List<Attachment>, downloading: String?, open: (Attachment) -> Unit) {
    val context = LocalContext.current
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        files.forEach { file ->
            val size = Formatter.formatShortFileSize(context, file.size)
            Row(
                Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surfaceContainer, RoundedCornerShape(10.dp))
                    .clickable(enabled = downloading == null, onClickLabel = "Open", onClick = { open(file) })
                    .padding(horizontal = 10.dp, vertical = 8.dp)
                    .semantics(mergeDescendants = true) { contentDescription = "${file.filename}, $size" },
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(icon(file.contentType), contentDescription = null, tint = Theme.colors.accent)
                Column(Modifier.weight(1f)) {
                    Text(file.filename, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(size, style = MaterialTheme.typography.labelSmall, color = Theme.colors.muted)
                }
                if (downloading == file.id) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
            }
        }
    }
}

private fun icon(contentType: String): ImageVector =
    when {
        contentType.startsWith("image/") -> Icons.Outlined.Image
        contentType == "application/pdf" -> Icons.Outlined.PictureAsPdf
        contentType.startsWith("video/") -> Icons.Outlined.Movie
        contentType.startsWith("audio/") -> Icons.Outlined.AudioFile
        else -> Icons.Outlined.Description
    }
