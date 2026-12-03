package software.rivi.workspace.design.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import software.rivi.workspace.design.Theme

/** The server's words when something failed, with a way to try again. TalkBack reads it as it appears. */
@Composable
fun ErrorBanner(message: String, modifier: Modifier = Modifier, retry: (suspend () -> Unit)? = null) {
    val scope = rememberCoroutineScope()
    Row(
        modifier =
            modifier
                .fillMaxWidth()
                .background(Theme.colors.redSoft, RoundedCornerShape(12.dp))
                .padding(start = 12.dp, end = if (retry == null) 12.dp else 4.dp, top = 4.dp, bottom = 4.dp)
                .semantics { liveRegion = LiveRegionMode.Polite },
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Rounded.Warning, contentDescription = null, tint = Theme.colors.red, modifier = Modifier.size(20.dp))
        Text(
            message,
            style = MaterialTheme.typography.bodyMedium,
            color = Theme.colors.foreground,
            modifier = Modifier.weight(1f).padding(vertical = 8.dp),
        )
        if (retry != null) {
            TextButton(onClick = { scope.launch { retry() } }) {
                Text("Try again", fontWeight = FontWeight.SemiBold)
            }
        }
    }
}
