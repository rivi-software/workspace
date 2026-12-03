package software.rivi.workspace.design.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import software.rivi.workspace.design.Theme
import software.rivi.workspace.kit.models.Address

/** A correspondent as a small chip: their initials and name, the whole address for TalkBack. */
@Composable
fun PersonChip(address: Address, modifier: Modifier = Modifier) {
    Row(
        modifier
            .background(Theme.colors.sidebar, CircleShape)
            .padding(start = 3.dp, end = 10.dp, top = 3.dp, bottom = 3.dp)
            .clearAndSetSemantics { contentDescription = address.typed },
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AvatarView(address.displayName, size = 20.dp, described = false)
        Text(
            address.displayName,
            style = MaterialTheme.typography.bodyMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
