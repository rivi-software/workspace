package software.rivi.workspace.features.mail

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.browser.customtabs.CustomTabsIntent
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewFeature
import java.net.URI
import java.net.URLDecoder
import software.rivi.workspace.kit.api.DocumentRequest

/**
 * A message's HTML document in a web view as tall as its content, so it scrolls with the conversation around it and
 * never on its own: the workspace serves the document sanitised with its own CSP, and the view adds JavaScript off, no
 * file or content access, no storage, no cookies and no other window. The bearer token goes with the document's own
 * request and only to the workspace's origin; every other navigation is cancelled, and one the person tapped opens
 * outside ([onLink]). [onFailed] hears when the document does not load.
 */
@Composable
fun MailHtmlView(
    request: DocumentRequest,
    server: URI,
    onLink: (Uri) -> Unit,
    onFailed: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val link by rememberUpdatedState(onLink)
    val failed by rememberUpdatedState(onFailed)
    if (!MailDocuments.sameOrigin(request.url, server)) {
        // Never the case for a document the client made; were it, the token would not go there.
        LaunchedEffect(request.url) { failed() }
        return
    }
    // A new document (the other appearance, the images loaded) is a new web view: nothing of the last one lingers.
    key(request.url) {
        AndroidView(
            factory = { context ->
                messageWebView(context, request, { link(it) }, { failed() }).also { view ->
                    view.loadUrl(request.url.toString(), request.headers)
                }
            },
            onRelease = { view ->
                view.stopLoading()
                view.destroy()
            },
            modifier = modifier.fillMaxWidth(),
        )
    }
}

private fun messageWebView(context: Context, request: DocumentRequest, onLink: (Uri) -> Unit, onFailed: () -> Unit): WebView =
    WebView(context).apply {
        // As tall as the document: the conversation's own scroll moves it.
        layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        isVerticalScrollBarEnabled = false
        isHorizontalScrollBarEnabled = false
        overScrollMode = View.OVER_SCROLL_NEVER
        setBackgroundColor(Color.TRANSPARENT)
        with(settings) {
            javaScriptEnabled = false
            javaScriptCanOpenWindowsAutomatically = false
            allowFileAccess = false
            allowContentAccess = false
            domStorageEnabled = false
            setGeolocationEnabled(false)
            setSupportMultipleWindows(false)
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            // A newsletter laid out wider than the phone is shown whole, as a mail app does.
            useWideViewPort = true
            loadWithOverviewMode = true
            setSupportZoom(false)
            builtInZoomControls = false
        }
        // The workspace renders the document for the appearance itself; the web view must not darken it again.
        if (WebViewFeature.isFeatureSupported(WebViewFeature.ALGORITHMIC_DARKENING)) {
            WebSettingsCompat.setAlgorithmicDarkeningAllowed(settings, false)
        }
        CookieManager.getInstance().setAcceptThirdPartyCookies(this, false)
        setDownloadListener(null)
        webViewClient = MessageClient(request.url.toString(), onLink, onFailed)
    }

private class MessageClient(
    private val document: String,
    private val onLink: (Uri) -> Unit,
    private val onFailed: () -> Unit,
) : WebViewClient() {
    override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
        // The document's own load, and nothing else: a redirect could carry the token to another site.
        if (request.isForMainFrame && !request.isRedirect && request.url.toString() == document) return false
        if (request.hasGesture() && !request.isRedirect) onLink(request.url)
        return true
    }

    override fun onReceivedHttpError(view: WebView, request: WebResourceRequest, errorResponse: WebResourceResponse) {
        if (request.isForMainFrame) onFailed()
    }

    override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
        if (request.isForMainFrame) onFailed()
    }

    /** The renderer went (out of memory): this view is dropped rather than the app. */
    override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
        onFailed()
        return true
    }
}

/** Where a message's links and documents may go. */
object MailDocuments {
    /** Whether [url] is on the workspace's own origin: scheme, host and port. */
    fun sameOrigin(url: URI, server: URI): Boolean =
        url.scheme.equals(server.scheme, ignoreCase = true) &&
            url.host.equals(server.host, ignoreCase = true) &&
            port(url) == port(server)

    private fun port(uri: URI): Int =
        when {
            uri.port != -1 -> uri.port
            uri.scheme.equals("https", ignoreCase = true) -> 443
            uri.scheme.equals("http", ignoreCase = true) -> 80
            else -> -1
        }

    /** The address of a `mailto:` link, without its query; null for any other link. */
    fun mailtoAddress(link: String): String? {
        if (!link.startsWith("mailto:", ignoreCase = true)) return null
        val raw = link.substring("mailto:".length).substringBefore('?')
        val address =
            try {
                URLDecoder.decode(raw.replace("+", "%2B"), "UTF-8").trim()
            } catch (_: IllegalArgumentException) {
                raw.trim()
            }
        return address.ifEmpty { null }
    }

    /** Opens a web link in a Custom Tab and any other in the app that takes it; a mail link is [compose]'s. */
    fun open(context: Context, uri: Uri, compose: (String) -> Unit) {
        val link = uri.toString()
        mailtoAddress(link)?.let {
            compose(it)
            return
        }
        try {
            when (uri.scheme?.lowercase()) {
                "http", "https" -> CustomTabsIntent.Builder().setShowTitle(true).build().launchUrl(context, uri)
                "mailto" -> Unit
                else -> context.startActivity(Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
        } catch (_: ActivityNotFoundException) {
            // Nothing on the phone opens it.
        }
    }
}
