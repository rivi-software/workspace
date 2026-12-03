package software.rivi.workspace.features.drive

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.DriveFileMove
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.automirrored.outlined.Undo
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.DeleteForever
import androidx.compose.material.icons.outlined.DriveFileRenameOutline
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import software.rivi.workspace.design.Theme
import software.rivi.workspace.design.components.rememberRowSwipeState
import software.rivi.workspace.kit.models.DriveRow

private val DriveRowAction.icon: ImageVector
    get() =
        when (this) {
            DriveRowAction.Open -> Icons.AutoMirrored.Outlined.OpenInNew
            DriveRowAction.Rename -> Icons.Outlined.DriveFileRenameOutline
            DriveRowAction.Move -> Icons.AutoMirrored.Outlined.DriveFileMove
            DriveRowAction.Share -> Icons.Outlined.Share
            DriveRowAction.Trash -> Icons.Outlined.Delete
            DriveRowAction.Restore -> Icons.AutoMirrored.Outlined.Undo
            DriveRowAction.DeleteForever -> Icons.Outlined.DeleteForever
            is DriveRowAction.Star -> if (on) Icons.Rounded.Star else Icons.Outlined.StarOutline
        }

private val DriveRowAction.destructive: Boolean
    get() = this == DriveRowAction.Trash || this == DriveRowAction.DeleteForever

/** A row's menu: its actions with their icons, the destructive ones in red below a divider. */
@Composable
fun DriveRowMenu(
    expanded: Boolean,
    actions: List<Pair<String, DriveRowAction>>,
    onDismiss: () -> Unit,
    perform: (DriveRowAction) -> Unit,
) {
    DropdownMenu(expanded = expanded, onDismissRequest = onDismiss) {
        actions.forEachIndexed { index, (label, action) ->
            if (action.destructive && index > 0 && !actions[index - 1].second.destructive) HorizontalDivider()
            val color = if (action.destructive) Theme.colors.red else Color.Unspecified
            DropdownMenuItem(
                text = { Text(label, color = color) },
                leadingIcon = { Icon(action.icon, contentDescription = null, tint = if (action.destructive) Theme.colors.red else Theme.colors.muted) },
                onClick = { perform(action) },
            )
        }
    }
}

/**
 * A row's swipes, as the iPhone's: toward the start to trash it (to delete it, in the trash), toward the end to star
 * it (to restore it, in the trash). The row springs back; what it did shows in the listing. Off while picking.
 */
@Composable
fun DriveSwipe(row: DriveRow, inTrash: Boolean, enabled: Boolean, perform: (DriveRowAction) -> Unit, content: @Composable () -> Unit) {
    val scope = rememberCoroutineScope()
    val state = rememberRowSwipeState()
    val start: Pair<DriveRowAction, Color> =
        if (inTrash) DriveRowAction.Restore to Theme.colors.accent else DriveRowAction.Star(!row.starred) to Theme.colors.star
    val end: Pair<DriveRowAction, Color> =
        (if (inTrash) DriveRowAction.DeleteForever else DriveRowAction.Trash) to Theme.colors.red
    SwipeToDismissBox(
        state = state,
        gesturesEnabled = enabled,
        onDismiss = { value ->
            when (value) {
                SwipeToDismissBoxValue.StartToEnd -> perform(start.first)
                SwipeToDismissBoxValue.EndToStart -> perform(end.first)
                SwipeToDismissBoxValue.Settled -> Unit
            }
            scope.launch { state.reset() }
        },
        backgroundContent = {
            val shown =
                when (state.dismissDirection) {
                    SwipeToDismissBoxValue.StartToEnd -> start
                    SwipeToDismissBoxValue.EndToStart -> end
                    SwipeToDismissBoxValue.Settled -> null
                }
            if (shown != null) {
                Box(
                    Modifier.fillMaxSize().background(shown.second).padding(horizontal = 24.dp),
                    contentAlignment = if (shown == start) Alignment.CenterStart else Alignment.CenterEnd,
                ) {
                    // Ink on the light star, white on the deeper hues.
                    Icon(shown.first.icon, contentDescription = null, tint = if (shown.second == Theme.colors.star) Theme.ink else Color.White)
                }
            }
        },
    ) {
        Box(Modifier.background(Theme.colors.canvas)) { content() }
    }
}
