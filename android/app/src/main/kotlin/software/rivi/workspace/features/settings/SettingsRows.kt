package software.rivi.workspace.features.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import software.rivi.workspace.design.Theme

// Settings' rows: Material list items in rounded groups, each row a whole target, so they read with TalkBack as one
// control and wrap at large font sizes.

/** A titled group of rows, with a footnote under it. */
@Composable
fun SettingsSection(
    title: String?,
    modifier: Modifier = Modifier,
    footer: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
        if (title != null) {
            Text(
                title,
                style = MaterialTheme.typography.titleSmall,
                color = Theme.colors.accent,
                modifier = Modifier.padding(start = 16.dp, bottom = 8.dp).semantics { heading() },
            )
        }
        Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh) {
            Column(content = content)
        }
        if (footer != null) {
            Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp)) {
                CompositionLocalProvider(
                    LocalContentColor provides Theme.colors.muted,
                    LocalTextStyle provides MaterialTheme.typography.bodySmall,
                ) { footer() }
            }
        }
    }
}

private val rowColors @Composable get() = ListItemDefaults.colors(containerColor = Color.Transparent)

/** A label and its value, the value under the label, so a long one wraps rather than squeezes. */
@Composable
fun SettingsValueRow(label: String, value: String, modifier: Modifier = Modifier) {
    ListItem(
        supportingContent = { Text(value, color = Theme.colors.muted) },
        colors = rowColors,
        modifier = modifier,
    ) { Text(label) }
}

/** A row that does something when tapped. */
@Composable
fun SettingsActionRow(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    value: String? = null,
    color: Color = Color.Unspecified,
    enabled: Boolean = true,
) {
    ListItem(
        onClick = onClick,
        enabled = enabled,
        supportingContent = value?.let { { Text(it, color = Theme.colors.muted) } },
        leadingContent = icon?.let { { Icon(it, contentDescription = null, tint = if (color == Color.Unspecified) Theme.colors.muted else color) } },
        colors = rowColors,
        modifier = modifier,
    ) { Text(label, color = if (enabled) color else Theme.colors.faint) }
}

/** A switch with its label; the whole row toggles it, and TalkBack reads it as one switch. */
@Composable
fun SettingsSwitchRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit, modifier: Modifier = Modifier) {
    ListItem(
        trailingContent = { Switch(checked = checked, onCheckedChange = null) },
        colors = rowColors,
        modifier = modifier.toggleable(value = checked, role = Role.Switch, onValueChange = onChange),
    ) { Text(label) }
}
