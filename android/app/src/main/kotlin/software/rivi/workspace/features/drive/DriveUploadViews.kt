package software.rivi.workspace.features.drive

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CloudUpload
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Cancel
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import software.rivi.workspace.design.Theme
import kotlin.math.roundToInt

/** An upload on its way: the name, how far it is, a cancel; once failed, its words with a retry and a dismiss. */
@Composable
fun DriveUploadRow(item: DriveUploads.Item, uploads: DriveUploads, modifier: Modifier = Modifier) {
    val failed = item.error != null
    Row(
        modifier.fillMaxWidth().heightIn(min = 64.dp).padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (failed) {
            DriveTile(Icons.Rounded.Warning, Theme.colors.red, Theme.colors.redSoft)
        } else {
            DriveTile(Icons.Rounded.ArrowUpward, Theme.colors.accent, Theme.colors.accentSoft)
        }
        Column(Modifier.weight(1f).semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }, verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(item.name, maxLines = 1, overflow = TextOverflow.MiddleEllipsis, style = MaterialTheme.typography.bodyLarge)
            val error = item.error
            val progress = item.progress
            when {
                error != null -> Text(error, style = MaterialTheme.typography.bodySmall, color = Theme.colors.red)
                !item.started -> Text("Waiting", style = MaterialTheme.typography.bodySmall, color = Theme.colors.muted)
                progress != null -> {
                    LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
                    Text("${(progress * 100).roundToInt()}% of ${DriveNames.bytes(item.size)}", style = MaterialTheme.typography.bodySmall, color = Theme.colors.muted)
                }
                else -> LinearProgressIndicator(Modifier.fillMaxWidth())
            }
            if (error != null || progress == null) {
                Text(DriveNames.bytes(item.size), style = MaterialTheme.typography.bodySmall, color = Theme.colors.muted)
            }
        }
        if (failed) {
            IconButton(onClick = { uploads.retry(item.id) }) { Icon(Icons.Rounded.Refresh, contentDescription = "Try again") }
            IconButton(onClick = { uploads.dismiss(item.id) }) { Icon(Icons.Rounded.Cancel, contentDescription = "Dismiss", tint = Theme.colors.muted) }
        } else {
            IconButton(onClick = { uploads.cancel(item.id) }) { Icon(Icons.Rounded.Cancel, contentDescription = "Cancel upload", tint = Theme.colors.muted) }
        }
    }
}

/**
 * The uploads at a glance, in the bar while any are going or failed: the count on the icon, and a tap shows them all,
 * wherever they are bound.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DriveUploadsButton() {
    val uploads = DriveUploads.current()
    val items = uploads.items
    var open by rememberSaveable { mutableStateOf(false) }
    // The sheet closes once the last upload went, and does not come back with the next.
    LaunchedEffect(items.isEmpty()) { if (items.isEmpty()) open = false }
    if (items.isEmpty()) return
    val failed = items.count { it.error != null }
    val label = if (failed > 0) "Uploads, $failed failed" else "Uploads, ${items.size} going"
    IconButton(onClick = { open = true }) {
        BadgedBox(
            badge = {
                Badge(containerColor = if (failed > 0) Theme.colors.red else Theme.colors.accent, contentColor = Theme.colors.onAccent) {
                    Text(items.size.toString())
                }
            },
        ) { Icon(Icons.Outlined.CloudUpload, contentDescription = label) }
    }
    if (open) {
        ModalBottomSheet(onDismissRequest = { open = false }) {
            Text(
                "Uploads",
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )
            LazyColumn(Modifier.navigationBarsPadding()) {
                items(items, key = { it.id }) { item -> DriveUploadRow(item, uploads, Modifier.animateItem()) }
            }
        }
    }
}
