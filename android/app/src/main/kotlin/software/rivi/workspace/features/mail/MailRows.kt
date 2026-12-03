package software.rivi.workspace.features.mail

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AttachFile
import androidx.compose.material.icons.outlined.NotificationsOff
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import software.rivi.workspace.design.Theme
import software.rivi.workspace.design.components.AvatarView
import software.rivi.workspace.design.components.RelativeDateText
import software.rivi.workspace.kit.models.DraftRow
import software.rivi.workspace.kit.models.LabelRef
import software.rivi.workspace.kit.models.ListRow

/** A label's name on its soft fill, as the console's chips. */
@Composable
fun MailLabelChip(label: LabelRef, modifier: Modifier = Modifier) {
    Text(
        label.name,
        style = MaterialTheme.typography.labelSmall,
        fontWeight = FontWeight.Medium,
        color = Theme.label(label.color.raw),
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier.background(Theme.labelSoft(label.color.raw), CircleShape).padding(horizontal = 7.dp, vertical = 2.dp),
    )
}

/**
 * A conversation in the list, as a mail app reads: the people first and strongest, then the subject, then the snippet,
 * with the first person's initials and, when unread, the lit dot. While a selection is on, the disc shows whether the
 * row is in it. A tap opens it (or adds it to the selection), a long press selects it.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun MailThreadRow(
    row: ListRow,
    inSnoozed: Boolean,
    selected: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    // At the largest font sizes the words need the width more than the disc does.
    val roomy = LocalDensity.current.fontScale < 1.5f
    Row(
        modifier
            .fillMaxWidth()
            .background(if (selected) Theme.colors.selected else MaterialTheme.colorScheme.background)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick, onLongClickLabel = "Select")
            .padding(start = 8.dp, end = 16.dp, top = 10.dp, bottom = 10.dp)
            .clearAndSetSemantics {
                contentDescription = spokenRow(row)
                this.selected = selected
            },
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(
            Modifier
                .padding(top = 16.dp)
                .size(8.dp)
                .background(if (row.unread) Theme.colors.accent else Color.Transparent, CircleShape),
        )
        if (roomy || selected) {
            if (selected) {
                Box(
                    Modifier.size(40.dp).background(Theme.colors.accent, CircleShape),
                    contentAlignment = Alignment.Center,
                ) { Icon(Icons.Rounded.Check, contentDescription = null, tint = Theme.colors.onAccent) }
            } else {
                AvatarView(firstPerson(row.people), size = 40.dp, described = false)
            }
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                // The people and their count take all the width the marks and the time leave, the count right after
                // the names; a spacer beside them would take half of it.
                Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        row.people,
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = if (row.unread) FontWeight.SemiBold else FontWeight.Normal,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (row.count > 1) {
                        Text(row.count.toString(), style = MaterialTheme.typography.labelMedium, color = Theme.colors.muted)
                    }
                }
                RowMarks(row)
                if (inSnoozed && row.snoozedUntil != null) {
                    Text(MailSnooze.label(row.snoozedUntil ?: row.lastMessageAt), style = MaterialTheme.typography.labelMedium, color = Theme.colors.amber)
                } else {
                    RelativeDateText(
                        row.lastMessageAt,
                        color = if (row.unread) Theme.colors.accent else Theme.colors.muted,
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = if (row.unread) FontWeight.Medium else FontWeight.Normal),
                    )
                }
            }
            Text(
                row.subject.ifEmpty { "(No subject)" },
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = if (row.unread) FontWeight.Medium else FontWeight.Normal,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                row.snippet,
                style = MaterialTheme.typography.bodyMedium,
                color = Theme.colors.muted,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (row.labels.isNotEmpty()) {
                FlowRow(
                    Modifier.padding(top = 3.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) { row.labels.forEach { MailLabelChip(it) } }
            }
        }
    }
}

@Composable
private fun RowMarks(row: ListRow) {
    val small = Modifier.size(14.dp)
    if (row.muted) Icon(Icons.Outlined.NotificationsOff, contentDescription = null, tint = Theme.colors.muted, modifier = small)
    if (row.hasAttachments) Icon(Icons.Outlined.AttachFile, contentDescription = null, tint = Theme.colors.muted, modifier = small)
    if (row.starred) Icon(Icons.Rounded.Star, contentDescription = null, tint = Theme.colors.star, modifier = small)
}

/** "Ada Lovelace, Bob" gives "Ada Lovelace", whose initials the disc shows. */
internal fun firstPerson(people: String): String = people.split(",").firstOrNull()?.trim().orEmpty().ifEmpty { people }

/** What TalkBack reads for a row. */
internal fun spokenRow(row: ListRow): String {
    val parts = mutableListOf(if (row.unread) "Unread" else "Read", row.people, row.subject, row.snippet)
    if (row.starred) parts += "Starred"
    if (row.hasAttachments) parts += "Has attachments"
    if (row.muted) parts += "Muted"
    parts += row.labels.map { it.name }
    return parts.filter { it.isNotEmpty() }.joinToString(", ")
}

/** A row of Drafts or Scheduled; a tap opens it in the composer. */
@Composable
fun MailDraftRow(draft: DraftRow, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Column(
        modifier
            .fillMaxWidth()
            .combinedClickable(onClick = onClick, onClickLabel = "Edit")
            .padding(horizontal = 16.dp, vertical = 10.dp)
            .semantics(mergeDescendants = true) {},
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                draft.to.ifEmpty { "No recipient" },
                style = MaterialTheme.typography.bodyMedium,
                color = if (draft.to.isEmpty()) Theme.colors.muted else Theme.colors.foreground,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            val scheduledAt = draft.scheduledAt
            if (scheduledAt != null) {
                Icon(Icons.Outlined.Schedule, contentDescription = null, tint = Theme.colors.amber, modifier = Modifier.size(14.dp))
                Text(MailSnooze.label(scheduledAt), style = MaterialTheme.typography.labelMedium, color = Theme.colors.amber)
            } else {
                RelativeDateText(draft.updatedAt, color = Theme.colors.muted, style = MaterialTheme.typography.labelMedium)
            }
        }
        Text(draft.subject.ifEmpty { "(No subject)" }, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(draft.snippet, style = MaterialTheme.typography.bodyMedium, color = Theme.colors.muted, maxLines = 2, overflow = TextOverflow.Ellipsis)
        val error = draft.sendError
        if (error != null) {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Warning, contentDescription = null, tint = Theme.colors.red, modifier = Modifier.size(14.dp))
                Text(error, style = MaterialTheme.typography.labelMedium, color = Theme.colors.red)
            }
        }
    }
}
