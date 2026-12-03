package software.rivi.workspace.features.tasks

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler

/**
 * Opens a link outside the app (an issue on GitHub, the workspace's settings), in the app the phone picks for it. A
 * phone with nothing to open it in does nothing.
 */
class OpenOutside(private val handler: UriHandler) {
    fun open(url: String) {
        if (!url.startsWith("https://") && !url.startsWith("http://")) return
        try {
            handler.openUri(url)
        } catch (_: IllegalArgumentException) {
            // No app on the phone takes the link.
        }
    }
}

@Composable
fun rememberOpenOutside(): OpenOutside {
    val handler = LocalUriHandler.current
    return remember(handler) { OpenOutside(handler) }
}
