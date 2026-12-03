package software.rivi.workspace.features.drive

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.People
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import software.rivi.workspace.design.Theme
import software.rivi.workspace.design.components.RelativeDateText
import software.rivi.workspace.design.components.RelativeDates
import software.rivi.workspace.kit.models.DriveRow

/** What a row's menu and swipes offer. */
sealed interface DriveRowAction {
    data object Open : DriveRowAction

    data object Rename : DriveRowAction

    data object Move : DriveRowAction

    data object Share : DriveRowAction

    data object Trash : DriveRowAction

    data object Restore : DriveRowAction

    data object DeleteForever : DriveRowAction

    data class Star(val on: Boolean) : DriveRowAction
}

/** Where a row sits, which decides what it offers. */
data class DriveRowPlace(val inTrash: Boolean, val canOpen: Boolean, val showsOwner: Boolean)

/**
 * One node in a listing: its kind's tile, the name, the size and the moment, the markers, and its menu. A tap opens it
 * (or picks it while picking), a long press starts picking; swipes star and trash, as on the iPhone.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun DriveRowItem(
    row: DriveRow,
    place: DriveRowPlace,
    selecting: Boolean,
    selected: Boolean,
    downloading: Boolean,
    onToggle: () -> Unit,
    perform: (DriveRowAction) -> Unit,
) {
    val kind = DriveFileKind.of(row)
    val large = LocalDensity.current.fontScale >= 1.5f
    val detail = if (row.isFolder) kind.label else DriveNames.bytes(row.size)
    val markers = listOfNotNull("Starred".takeIf { row.starred }, "Shared".takeIf { row.shared }, "Shared outside the workspace".takeIf { row.linked })
    val spoken =
        (listOfNotNull(row.name, row.owner.name.takeIf { place.showsOwner }, detail, RelativeDates.spoken(row.updatedAt)) + markers)
            .joinToString(", ")
    val actions = rowActions(row, place)
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 64.dp)
            .combinedClickable(
                onClick = { if (selecting) onToggle() else if (place.canOpen) perform(DriveRowAction.Open) },
                onClickLabel = if (selecting) (if (selected) "Deselect" else "Select") else if (place.canOpen) "Open" else null,
                onLongClick = onToggle,
                onLongClickLabel = if (selected) "Deselect" else "Select",
            )
            .semantics(mergeDescendants = true) {
                contentDescription = spoken
                if (selecting) this.selected = selected
                customActions = actions.map { (label, action) -> CustomAccessibilityAction(label) { perform(action); true } }
            }
            .padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (selected) {
            DriveTile(Icons.Rounded.Check, Theme.colors.onAccent, Theme.colors.accent)
        } else {
            DriveKindTile(kind)
        }
        Column(Modifier.weight(1f).clearAndSetSemantics {}, verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                row.name,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = if (row.isFolder) FontWeight.Medium else FontWeight.Normal,
                maxLines = if (large) 3 else 1,
                // A file's name keeps its extension in sight; a folder's reads from the start.
                overflow = if (large || row.isFolder) TextOverflow.Ellipsis else TextOverflow.MiddleEllipsis,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                val style = MaterialTheme.typography.bodySmall
                if (place.showsOwner) {
                    Text(row.owner.name, style = style, color = Theme.colors.muted, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                    Text("·", style = style, color = Theme.colors.muted)
                }
                Text(detail, style = style, color = Theme.colors.muted, maxLines = 1)
                Text("·", style = style, color = Theme.colors.muted)
                RelativeDateText(row.updatedAt, color = Theme.colors.muted, style = style)
            }
        }
        Row(Modifier.clearAndSetSemantics {}, horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            if (row.starred) Icon(Icons.Rounded.Star, contentDescription = null, tint = Theme.colors.star, modifier = Modifier.size(16.dp))
            if (row.shared) Icon(Icons.Outlined.People, contentDescription = null, tint = Theme.colors.muted, modifier = Modifier.size(16.dp))
            if (row.linked) Icon(Icons.Outlined.Link, contentDescription = null, tint = Theme.colors.muted, modifier = Modifier.size(16.dp))
            if (downloading) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
        }
        if (selecting) {
            Box(Modifier.size(12.dp))
        } else {
            RowMenu(row, actions, perform)
        }
    }
}

@Composable
private fun RowMenu(row: DriveRow, actions: List<Pair<String, DriveRowAction>>, perform: (DriveRowAction) -> Unit) {
    var open by rememberSaveable(row.id) { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }, modifier = Modifier.clearAndSetSemantics {}) {
            Icon(Icons.Rounded.MoreVert, contentDescription = null, tint = Theme.colors.muted)
        }
        DriveRowMenu(expanded = open, actions = actions, onDismiss = { open = false }) {
            open = false
            perform(it)
        }
    }
}

/**
 * The actions a row offers, labeled, in the menu's order: in the trash restore and delete; elsewhere open, rename,
 * move, star, share for a file, and trash.
 */
fun rowActions(row: DriveRow, place: DriveRowPlace): List<Pair<String, DriveRowAction>> =
    if (place.inTrash) {
        listOf("Restore" to DriveRowAction.Restore, "Delete for good" to DriveRowAction.DeleteForever)
    } else {
        buildList {
            if (place.canOpen) add("Open" to DriveRowAction.Open)
            add("Rename" to DriveRowAction.Rename)
            add("Move" to DriveRowAction.Move)
            add((if (row.starred) "Unstar" else "Star") to DriveRowAction.Star(!row.starred))
            if (!row.isFolder) add("Download and share" to DriveRowAction.Share)
            add("Trash" to DriveRowAction.Trash)
        }
    }
