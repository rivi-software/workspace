package software.rivi.workspace.design.components

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FloatingActionButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import software.rivi.workspace.design.Theme

// Material's counterparts of the iPhone app's glass pieces. The system's bars, sheets and menus stay Material's own;
// these are a screen's one primary action, its floating action, and what floats over content.

/**
 * A screen's one primary action (sign in, send): a full-width filled button in the accent, its words in the color that
 * reads on it in either appearance. While [busy] a spinner leads its words, and it takes no second tap.
 */
@Composable
fun PrimaryActionButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    busy: Boolean = false,
) {
    Button(
        onClick = onClick,
        enabled = enabled && !busy,
        modifier = modifier.fillMaxWidth().defaultMinSize(minHeight = 52.dp),
        colors = ButtonDefaults.buttonColors(containerColor = Theme.colors.accent, contentColor = Theme.colors.onAccent),
    ) {
        if (busy) {
            CircularProgressIndicator(
                modifier = Modifier.size(18.dp),
                strokeWidth = 2.dp,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f),
            )
            Box(Modifier.size(8.dp))
        }
        Text(text, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.titleSmall)
    }
}

/**
 * A screen's floating primary action in the accent, for a Scaffold's `floatingActionButton` slot (the Assistant's new
 * conversation; the tabs' create button is [software.rivi.workspace.app.CreateButton], built on this). A long press
 * runs [onLongClick] when there is one, and TalkBack offers it as [onLongClickLabel].
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun WorkspaceFab(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onLongClick: (() -> Unit)? = null,
    onLongClickLabel: String? = null,
) {
    val shape = FloatingActionButtonDefaults.shape
    Surface(
        shape = shape,
        color = Theme.colors.accent,
        contentColor = Theme.colors.onAccent,
        shadowElevation = 6.dp,
        modifier = modifier.semantics { contentDescription = label },
    ) {
        Box(
            Modifier
                .combinedClickable(
                    onClick = onClick,
                    onClickLabel = label,
                    onLongClick = onLongClick,
                    onLongClickLabel = onLongClickLabel,
                    role = Role.Button,
                    indication = ripple(),
                    interactionSource = null,
                )
                .size(56.dp),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, contentDescription = null)
        }
    }
}

/**
 * A row of actions floating at the bottom of a screen over its content (the actions on a selection), in one raised
 * rounded surface, so neighbors read as one group. Put it in a Scaffold's `bottomBar`, or aligned at the bottom.
 */
@Composable
fun FloatingActionBar(modifier: Modifier = Modifier, content: @Composable RowScope.() -> Unit) {
    Surface(
        modifier = modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
        shape = RoundedCornerShape(28.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shadowElevation = 6.dp,
        tonalElevation = 3.dp,
    ) {
        Row(
            Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically,
            content = content,
        )
    }
}

/** A short status in a capsule over content ("3 selected", "Offline"). */
@Composable
fun StatusPill(text: String, modifier: Modifier = Modifier, icon: ImageVector? = null) {
    Surface(
        modifier = modifier,
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shadowElevation = 3.dp,
    ) {
        Row(
            Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (icon != null) Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp))
            Text(text, style = MaterialTheme.typography.labelLarge)
        }
    }
}
