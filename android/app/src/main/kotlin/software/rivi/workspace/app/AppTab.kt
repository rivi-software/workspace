package software.rivi.workspace.app

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Checklist
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Mail
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.Checklist
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Mail
import androidx.compose.ui.graphics.vector.ImageVector

/** The app's tabs, in the bottom bar's order; a tapped notification selects one. */
enum class AppTab(val title: String, val icon: ImageVector, val selectedIcon: ImageVector) {
    Mail("Mail", Icons.Outlined.Mail, Icons.Filled.Mail),
    Drive("Drive", Icons.Outlined.Folder, Icons.Filled.Folder),
    Calendar("Calendar", Icons.Outlined.CalendarMonth, Icons.Filled.CalendarMonth),
    Tasks("Tasks", Icons.Outlined.Checklist, Icons.Filled.Checklist),
}
