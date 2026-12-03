package software.rivi.workspace.kit.api

import java.io.ByteArrayInputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import software.rivi.workspace.kit.KIT_VERSION

/**
 * The transport on `java.net.HttpURLConnection`, which both the JVM and Android have, so the kit
 * needs no HTTP library. Its blocking calls run on `Dispatchers.IO`; a cancelled caller
 * disconnects, which on Android ends a read that would otherwise wait on the socket. A desktop
 * JVM's `HttpURLConnection` lets a read in progress finish first (its next bytes, the end of the
 * answer or [readTimeoutMillis]), so there a cancelled call ends at that point instead.
 *
 * It uses no cache and no cookies of its own (Android's `HttpURLConnection` reads none unless the
 * app installs a `CookieHandler`, which this app does not). On a desktop JVM the `Origin` header
 * is one `HttpURLConnection` drops unless the property `sun.net.http.allowRestrictedHeaders` is
 * `true`; Android sends it as it is, which the sign-in's second step needs.
 */
public class UrlConnectionTransport(
    private val connectTimeoutMillis: Int = 30_000,
    private val readTimeoutMillis: Int = 60_000,
    private val userAgent: String = "RIVIWorkspaceKit/$KIT_VERSION",
) : HttpTransport {
    override suspend fun <T> open(request: HttpRequest, read: suspend (HttpStreamingResponse) -> T): T {
        val connection = withContext(Dispatchers.IO) { request.url.toURL().openConnection() as HttpURLConnection }
        val finished = AtomicBoolean(false)
        return coroutineScope {
            // Waits for the caller's cancellation, which a blocked read never sees, and ends the
            // connection under it.
            val watcher =
                launch {
                    try {
                        awaitCancellation()
                    } finally {
                        // On a thread of its own: a desktop JVM's disconnect waits for a read in
                        // progress, and the caller's thread may be the app's main one.
                        if (!finished.get()) thread(isDaemon = true, name = "workspace-disconnect") { connection.disconnect() }
                    }
                }
            try {
                val response = withContext(Dispatchers.IO) { connect(connection, request) }
                try {
                    read(response)
                } finally {
                    withContext(NonCancellable + Dispatchers.IO) { closeQuietly(response.body) }
                }
            } finally {
                finished.set(true)
                watcher.cancel()
            }
        }
    }

    private fun connect(connection: HttpURLConnection, request: HttpRequest): HttpStreamingResponse {
        connection.requestMethod = request.method
        connection.connectTimeout = connectTimeoutMillis
        connection.readTimeout = readTimeoutMillis
        connection.useCaches = false
        connection.instanceFollowRedirects = true
        connection.setRequestProperty("User-Agent", userAgent)
        for ((name, value) in request.headers) {
            // The length is the body's, set below; HttpURLConnection refuses it as a header.
            if (!name.equals("Content-Length", ignoreCase = true)) connection.setRequestProperty(name, value)
        }
        val body = request.body
        if (body != null) {
            connection.doOutput = true
            connection.setFixedLengthStreamingMode(body.size)
            connection.outputStream.use { it.write(body) }
        }
        val status = connection.responseCode
        val fields = connection.headerFields.filterKeys { it != null }.mapKeys { (key, _) -> key.orEmpty() }
        val stream: InputStream =
            (if (status >= 400) connection.errorStream else safeInput(connection)) ?: ByteArrayInputStream(ByteArray(0))
        return HttpStreamingResponse(status, HttpHeaders(fields), stream)
    }

    /** A `4xx` throws from `inputStream` on some answers; its body is the error stream's then. */
    private fun safeInput(connection: HttpURLConnection): InputStream? =
        try {
            connection.inputStream
        } catch (_: IOException) {
            connection.errorStream
        }

    private fun closeQuietly(stream: InputStream) {
        try {
            stream.close()
        } catch (_: IOException) {
            // Closing an answer already ended has nothing left to report.
        }
    }
}
