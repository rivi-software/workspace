package software.rivi.workspace.features.mail

import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import software.rivi.workspace.design.components.DialogSystemBars
import software.rivi.workspace.design.components.EmptyState
import software.rivi.workspace.design.components.WorkspaceLoader

/**
 * A downloaded image, full screen: pinch to zoom, a double tap to fit again, and the ways to share it or open it in
 * another app. Another kind of file opens in the app that reads it ([MailAttachments.openExternally]).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MailImagePreview(file: MailAttachmentFile, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val window = LocalWindowInfo.current.containerSize
    // Twice the window's longer side leaves room to zoom without decoding a camera's full picture.
    val side = maxOf(window.width, window.height, 1024) * 2
    val image by produceState<ImageResult>(ImageResult.Loading, file) {
        value = MailAttachments.decode(file.file, side)?.let { ImageResult.Ready(it.asImageBitmap()) } ?: ImageResult.Failed
    }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        DialogSystemBars()
        Scaffold(
            topBar = {
                TopAppBar(
                    title = { Text(file.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    navigationIcon = { IconButton(onClick = onDismiss) { Icon(Icons.Rounded.Close, contentDescription = "Done") } },
                    actions = {
                        IconButton(onClick = { MailAttachments.share(context, file) }) { Icon(Icons.Outlined.Share, contentDescription = "Share") }
                        IconButton(onClick = { MailAttachments.openExternally(context, file) }) {
                            Icon(Icons.AutoMirrored.Outlined.OpenInNew, contentDescription = "Open in another app")
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                )
            },
            containerColor = MaterialTheme.colorScheme.background,
        ) { padding ->
            Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                when (val shown = image) {
                    ImageResult.Loading -> WorkspaceLoader()
                    ImageResult.Failed ->
                        EmptyState("No preview", Icons.AutoMirrored.Outlined.OpenInNew, description = "Open it in another app to see it.")
                    is ImageResult.Ready -> ZoomableImage(shown.bitmap, file.name)
                }
            }
        }
    }
}

private sealed interface ImageResult {
    data object Loading : ImageResult

    data object Failed : ImageResult

    data class Ready(val bitmap: ImageBitmap) : ImageResult
}

@Composable
private fun ZoomableImage(bitmap: ImageBitmap, description: String) {
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    val state =
        rememberTransformableState { _, zoom, pan, _ ->
            scale = (scale * zoom).coerceIn(1f, 5f)
            offset = if (scale == 1f) Offset.Zero else offset + pan
        }
    Image(
        bitmap,
        contentDescription = description,
        contentScale = ContentScale.Fit,
        modifier =
            Modifier
                .fillMaxSize()
                .pointerInput(Unit) {
                    detectTapGestures(
                        onDoubleTap = {
                            scale = 1f
                            offset = Offset.Zero
                        },
                    )
                }
                .transformable(state)
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                    translationX = offset.x
                    translationY = offset.y
                },
    )
}
