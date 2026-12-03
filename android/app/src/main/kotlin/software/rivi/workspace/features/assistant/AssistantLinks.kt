package software.rivi.workspace.features.assistant

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import androidx.browser.customtabs.CustomTabsIntent
import androidx.compose.ui.platform.UriHandler
import androidx.core.net.toUri
import java.net.URI
import java.net.URISyntaxException

/**
 * Where a link in an answer may go. An answer links paths of the console (`/mail/t/<id>`, `/drive/d/<id>`) and, for a
 * GitHub issue, its address; a model can be talked into writing anything else, so only http(s), mailto and a path on
 * the workspace open, and every other scheme (`javascript:`, `intent:`, `file:`, `data:`) is no link at all.
 */
object AssistantLinks {
    sealed interface Target {
        /** A page of the workspace, opened in the browser where the person's session is. */
        data class Workspace(val uri: URI) : Target

        /** A page elsewhere on the web. */
        data class Web(val uri: URI) : Target

        /** An address to write to, for the phone's mail app. */
        data class Mail(val uri: URI) : Target
    }

    private val WEB_SCHEMES = setOf("http", "https")

    /** Whether [link] may be a link at all, before anyone knows the workspace: the Markdown reader's check. */
    fun isAllowed(link: String): Boolean {
        val uri = parse(link) ?: return false
        val scheme = uri.scheme?.lowercase() ?: return true
        return when (scheme) {
            in WEB_SCHEMES -> !uri.host.isNullOrEmpty()
            "mailto" -> !uri.schemeSpecificPart.isNullOrEmpty()
            else -> false
        }
    }

    /**
     * Where [link] goes from the workspace at [server]: a path resolved against it, an address on its host as the
     * workspace's own, any other web address as the web's, mailto as mail; null for anything else.
     */
    fun target(link: String, server: URI): Target? {
        if (!isAllowed(link)) return null
        val uri = parse(link) ?: return null
        if (uri.scheme?.lowercase() == "mailto") return Target.Mail(uri)
        // A server without a path would join a relative link onto its host name.
        val base = if (server.rawPath.isNullOrEmpty()) server.resolve("/") else server
        val resolved =
            try {
                if (uri.scheme == null) base.resolve(uri) else uri
            } catch (_: IllegalArgumentException) {
                return null
            }
        val scheme = resolved.scheme?.lowercase()
        val host = resolved.host?.lowercase()
        if (scheme !in WEB_SCHEMES || host.isNullOrEmpty()) return null
        return if (host == server.host?.lowercase()) Target.Workspace(resolved) else Target.Web(resolved)
    }

    private fun parse(link: String): URI? {
        val trimmed = link.trim()
        // A control character or a space never belongs in an address, and a browser would drop some of them.
        if (trimmed.isEmpty() || trimmed.any { it.isISOControl() || it.isWhitespace() }) return null
        return try {
            URI(trimmed)
        } catch (_: URISyntaxException) {
            null
        }
    }
}

/**
 * Opens what an answer links, for `LocalUriHandler`: a page of the workspace or the web in a Custom Tab (the iPhone
 * app's Safari view), so the person's browser session applies; an address in the phone's mail app; nothing else.
 */
class AssistantUriHandler(private val context: Context, private val server: URI) : UriHandler {
    override fun openUri(uri: String) {
        try {
            when (val target = AssistantLinks.target(uri, server)) {
                is AssistantLinks.Target.Workspace -> browse(target.uri)
                is AssistantLinks.Target.Web -> browse(target.uri)
                is AssistantLinks.Target.Mail -> {
                    val intent = Intent(Intent.ACTION_SENDTO, target.uri.toString().toUri())
                    context.startActivity(intent)
                }
                null -> Unit
            }
        } catch (_: ActivityNotFoundException) {
            // Nothing on the phone opens it: the link stays as it is.
        }
    }

    private fun browse(uri: URI) {
        CustomTabsIntent.Builder().setShowTitle(true).build().launchUrl(context, uri.toString().toUri())
    }
}
