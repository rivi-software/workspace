package software.rivi.workspace.features.drive

import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import software.rivi.workspace.design.Theme
import software.rivi.workspace.design.components.AvatarView
import software.rivi.workspace.design.components.LoadState
import software.rivi.workspace.design.components.RelativeDates
import software.rivi.workspace.kit.models.DriveRole
import software.rivi.workspace.kit.models.NodeDetails

/** The top of the page: the image once it is here, else the kind's tile with the size and a way to open the file. */
@Composable
fun DriveNodeHeader(details: NodeDetails, file: LoadState<DriveLocalFile>, progress: Float?, image: ImageBitmap?, open: () -> Unit) {
    val kind = DriveFileKind.of(details.node)
    Column(
        Modifier.fillMaxWidth().padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (image != null) {
            Image(
                bitmap = image,
                contentDescription = "Open the image",
                contentScale = ContentScale.Fit,
                // As wide as the page and as tall as its shape asks, up to 320: a small picture is scaled up, not
                // shown at its pixels' size.
                modifier =
                    Modifier.heightIn(max = 320.dp)
                        .aspectRatio(image.width.coerceAtLeast(1).toFloat() / image.height.coerceAtLeast(1))
                        .clip(RoundedCornerShape(12.dp))
                        .clickable(onClickLabel = "Open the image", role = Role.Image, onClick = open),
            )
        } else {
            FileSummary(kind, details, file, progress, open)
        }
    }
}

@Composable
private fun FileSummary(kind: DriveFileKind, details: NodeDetails, file: LoadState<DriveLocalFile>, progress: Float?, open: () -> Unit) {
    DriveKindTile(kind, Modifier.padding(top = 8.dp), side = 88.dp)
    Text("${kind.label} · ${DriveNames.bytes(details.node.size)}", style = MaterialTheme.typography.bodyMedium, color = Theme.colors.muted)
    when (file) {
        LoadState.Loading -> {
            Text("Downloading", style = MaterialTheme.typography.bodyMedium)
            if (progress != null) {
                LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth(0.6f))
            } else {
                LinearProgressIndicator(Modifier.fillMaxWidth(0.6f))
            }
        }
        is LoadState.Failed -> {
            Text(file.message, style = MaterialTheme.typography.bodySmall, color = Theme.colors.red, textAlign = TextAlign.Center)
            TextButton(onClick = open) { Text("Try again") }
        }
        LoadState.Idle, is LoadState.Loaded ->
            Button(
                onClick = open,
                colors = ButtonDefaults.buttonColors(containerColor = Theme.colors.accent, contentColor = Theme.colors.onAccent),
            ) {
                Icon(Icons.AutoMirrored.Outlined.OpenInNew, contentDescription = null, modifier = Modifier.size(18.dp))
                Text(if (file.value == null) "Download and open" else "Open", modifier = Modifier.padding(start = 8.dp))
            }
    }
}

/** The file's facts, one row each. */
fun LazyListScope.driveNodeDetails(details: NodeDetails) {
    val node = details.node
    val kind = DriveFileKind.of(node)
    item(key = "details") { SectionTitle("Details") }
    val rows =
        buildList {
            add("Name" to node.name)
            add("Kind" to if (node.contentType.isEmpty() || node.isFolder) kind.label else "${kind.label} · ${node.contentType}")
            if (!node.isFolder) add("Size" to DriveNames.bytes(node.size))
            add("Owner" to node.owner.name)
            add("Created" to RelativeDates.spoken(node.createdAt))
            add("Updated" to RelativeDates.spoken(node.updatedAt))
            node.trashedAt?.let { add("Trashed" to RelativeDates.spoken(it)) }
            add("Location" to DriveNames.trail(node.role, details.crumbs.map { it.name }))
            add("Starred" to if (node.starred) "Yes" else "No")
        }
    itemsIndexed(rows, key = { _, row -> "detail-${row.first}" }) { _, (label, value) ->
        Fact(label) {
            if (label == "Owner") {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    AvatarView(value, size = 20.dp, described = false)
                    Text(value, style = MaterialTheme.typography.bodyMedium)
                }
            } else {
                Text(value, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.End)
            }
        }
    }
}

/** Who the file is shared with: each person and their role, everyone in the workspace, the link outside it; or none. */
fun LazyListScope.driveNodeSharing(details: NodeDetails) {
    val node = details.node
    item(key = "sharing") { SectionTitle("Sharing") }
    if (details.shares.isEmpty() && !node.linked && !node.shared) {
        item(key = "not-shared") {
            Text("Not shared", style = MaterialTheme.typography.bodyMedium, color = Theme.colors.muted, modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp))
        }
    }
    if (node.role != DriveRole.Owner && node.shared) {
        item(key = "shared-by") { Labeled(Icons.Outlined.Person, "Shared with you by ${node.owner.name}") }
    }
    itemsIndexed(details.shares, key = { index, _ -> "share-$index" }) { _, share ->
        val person = share.person
        Fact(label = null, leading = {
            if (person != null) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    AvatarView(person.name, size = 24.dp, described = false)
                    Text(person.name, style = MaterialTheme.typography.bodyMedium)
                }
            } else {
                Labeled(Icons.Outlined.Groups, "Everyone in the workspace", padded = false)
            }
        }) { Text(share.role.title, style = MaterialTheme.typography.bodyMedium, color = Theme.colors.muted) }
    }
    if (node.linked) {
        item(key = "linked") { Labeled(Icons.Outlined.Link, "Shared outside the workspace") }
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleSmall,
        color = Theme.colors.accent,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 20.dp, bottom = 4.dp).semantics { heading() },
    )
}

/** A label at the start and its value at the end; at large font sizes they wrap rather than clip. */
@Composable
private fun Fact(label: String?, leading: (@Composable () -> Unit)? = null, value: @Composable () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(horizontal = 16.dp, vertical = 8.dp).semantics(mergeDescendants = true) {},
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Column(Modifier.weight(1f)) {
            if (label != null) Text(label, style = MaterialTheme.typography.bodyMedium, color = Theme.colors.muted)
            leading?.invoke()
        }
        Column(Modifier.weight(1.5f, fill = false), horizontalAlignment = Alignment.End) { value() }
    }
}

@Composable
private fun Labeled(icon: ImageVector, text: String, padded: Boolean = true) {
    Row(
        (if (padded) Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(horizontal = 16.dp, vertical = 8.dp) else Modifier)
            .semantics(mergeDescendants = true) {},
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = null, tint = Theme.colors.muted, modifier = Modifier.size(20.dp))
        Text(text, style = MaterialTheme.typography.bodyMedium)
    }
}
