package software.rivi.workspace.features.mail

import androidx.compose.foundation.layout.Box
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.DeleteForever
import androidx.compose.material.icons.outlined.Drafts
import androidx.compose.material.icons.outlined.Markunread
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.Text
import androidx.compose.material3.TooltipAnchorPosition
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.rememberTooltipState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import software.rivi.workspace.design.components.FloatingActionBar
import software.rivi.workspace.kit.models.MailFolder
import software.rivi.workspace.kit.models.ThreadIntent

/** The bar over a selection: archive, trash, read, star, and the rest in a menu. */
@Composable
fun MailSelectionBar(facts: MailThreadFacts, perform: (MailMenuAction) -> Unit, modifier: Modifier = Modifier) {
    val enabled = facts.ids.isNotEmpty()
    var menuOpen by remember { mutableStateOf(false) }
    FloatingActionBar(modifier) {
        BarButton(Icons.Outlined.Archive, "Archive", enabled) { perform(MailMenuAction.Intent(ThreadIntent.Archive)) }
        if (facts.folder == MailFolder.Trash) {
            BarButton(Icons.Outlined.DeleteForever, "Delete for good", enabled) { perform(MailMenuAction.DeleteForGood) }
        } else {
            BarButton(Icons.Outlined.Delete, "Move to Trash", enabled) { perform(MailMenuAction.Intent(ThreadIntent.Trash)) }
        }
        if (facts.unread) {
            BarButton(Icons.Outlined.Drafts, "Mark as read", enabled) { perform(MailMenuAction.Intent(ThreadIntent.Read)) }
        } else {
            BarButton(Icons.Outlined.Markunread, "Mark as unread", enabled) { perform(MailMenuAction.Intent(ThreadIntent.Unread)) }
        }
        if (facts.starred) {
            BarButton(Icons.Outlined.StarOutline, "Unstar", enabled) { perform(MailMenuAction.Intent(ThreadIntent.Unstar)) }
        } else {
            BarButton(Icons.Rounded.Star, "Star", enabled) { perform(MailMenuAction.Intent(ThreadIntent.Star)) }
        }
        Box {
            BarButton(Icons.Outlined.MoreVert, "More actions", enabled) { menuOpen = true }
            MailThreadMenu(expanded = menuOpen, onDismiss = { menuOpen = false }, facts = facts, perform = perform)
        }
    }
}

/** An icon button whose name a long press shows, as Material's bars do. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BarButton(icon: ImageVector, label: String, enabled: Boolean = true, onClick: () -> Unit) {
    TooltipBox(
        positionProvider = TooltipDefaults.rememberTooltipPositionProvider(TooltipAnchorPosition.Above),
        tooltip = { PlainTooltip { Text(label) } },
        state = rememberTooltipState(),
    ) {
        IconButton(onClick = onClick, enabled = enabled) { Icon(icon, contentDescription = label) }
    }
}
