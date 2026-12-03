package software.rivi.workspace.app

import androidx.compose.foundation.layout.Box
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import software.rivi.workspace.design.components.WorkspaceFab

/**
 * The create button every tab's root carries, a floating action button in the accent: a tap makes the shown tab's
 * thing (a message, an upload, an event, a task), and a long press opens a menu of everything the workspace makes, the
 * shown tab's section first. [CreateFlows] opens what it asks for. The tab comes from `LocalAppTab`, so a pushed Drive
 * folder can carry it too.
 */
@Composable
fun CreateButton(modifier: Modifier = Modifier) {
    val tab = LocalAppTab.current
    val center = LocalCreateCenter.current
    val haptics = LocalHapticFeedback.current
    var menuOpen by rememberSaveable { mutableStateOf(false) }
    val primary = CreateKind.primary(tab)
    Box(modifier) {
        WorkspaceFab(
            icon = if (primary == CreateKind.Message) Icons.Outlined.Edit else Icons.Rounded.Add,
            label = primary.title,
            onClick = { center.create(primary, tab) },
            onLongClick = {
                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                menuOpen = true
            },
            onLongClickLabel = "More to create",
        )
        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
            CreateKind.sections(tab).forEachIndexed { index, section ->
                if (index > 0) HorizontalDivider()
                section.forEach { kind ->
                    DropdownMenuItem(
                        text = { Text(kind.title) },
                        leadingIcon = { Icon(kind.icon, contentDescription = null) },
                        onClick = {
                            menuOpen = false
                            center.create(kind, tab)
                        },
                    )
                }
            }
        }
    }
}
