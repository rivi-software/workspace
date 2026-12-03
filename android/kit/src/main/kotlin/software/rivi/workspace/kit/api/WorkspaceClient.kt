package software.rivi.workspace.kit.api

import java.io.File
import java.net.URI
import java.net.URISyntaxException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.DeserializationStrategy
import kotlinx.serialization.SerializationStrategy
import kotlinx.serialization.serializer
import software.rivi.workspace.kit.auth.Credentials
import software.rivi.workspace.kit.auth.TokenStore
import software.rivi.workspace.kit.models.MailAppearance
import software.rivi.workspace.kit.models.PercentEncoding
import software.rivi.workspace.kit.models.Problem
import software.rivi.workspace.kit.models.WorkspaceJson

/** A query string's items in order; a null value is left out. */
public typealias Query = List<Pair<String, String?>>

/** What a web view loads for a message's HTML document: the address and the headers to send with it. */
public data class DocumentRequest(public val url: URI, public val headers: Map<String, String>)

/**
 * The Workspace API over an [HttpTransport]: the workspace's address as base, the session token
 * as a bearer header, JSON in and out. The session has no refresh: a `401` means it ended (signed
 * out in the console, "Sign out everywhere", a new password, a deactivation), so the sign-in goes,
 * the handler runs and the app shows the sign-in screen. Safe to share between threads: the
 * sign-in is the only state, read and changed under a lock.
 */
public class WorkspaceClient(
    /** The workspace this client talks to. */
    public val server: URI,
    private val tokenStore: TokenStore,
    internal val transport: HttpTransport = UrlConnectionTransport(),
) {
    /** `<server>/api/v1`. */
    public val apiBase: URI = URI(server.toString().removeSuffix("/") + "/api/v1")

    private val lock = Any()
    private var credentials: Credentials? = null
    private var lostHandler: (() -> Unit)? = null

    init {
        val kept =
            try {
                tokenStore.load()
            } catch (_: Exception) {
                // A sign-in the store cannot read counts as none: the person signs in again.
                null
            }
        if (kept != null && kept.server == server) credentials = kept
    }

    /** Called once the workspace refuses the session (`401`, or a second factor it requires): the app shows sign-in. */
    public fun onAuthenticationLost(handler: () -> Unit) {
        synchronized(lock) { lostHandler = handler }
    }

    public val isSignedIn: Boolean get() = synchronized(lock) { credentials != null }

    public val currentCredentials: Credentials? get() = synchronized(lock) { credentials }

    /** After a sign-in (its credentials, for this client's server) or a sign-out (null); the store follows. */
    public fun setCredentials(credentials: Credentials?) {
        synchronized(lock) {
            if (credentials != null) {
                require(credentials.server == server) { "A sign-in for ${credentials.server} on the client of $server" }
                tokenStore.save(credentials)
            } else {
                tokenStore.clear()
            }
            this.credentials = credentials
        }
    }

    // Typed requests

    public suspend inline fun <reified T> get(path: String, query: Query = emptyList()): T =
        call("GET", path, query, null, null, serializer<T>())

    public suspend inline fun <reified B, reified T> post(path: String, query: Query = emptyList(), body: B): T =
        call("POST", path, query, jsonBody(serializer<B>(), body), JSON, serializer<T>())

    public suspend inline fun <reified T> post(path: String, query: Query = emptyList()): T =
        call("POST", path, query, null, null, serializer<T>())

    public suspend inline fun <reified B, reified T> put(path: String, query: Query = emptyList(), body: B): T =
        call("PUT", path, query, jsonBody(serializer<B>(), body), JSON, serializer<T>())

    /** A raw body (a Drive upload) with its content type. */
    public suspend inline fun <reified T> put(path: String, query: Query, data: ByteArray, contentType: String): T =
        call("PUT", path, query, data, contentType, serializer<T>())

    public suspend inline fun <reified T> delete(path: String, query: Query = emptyList()): T =
        call("DELETE", path, query, null, null, serializer<T>())

    /**
     * Downloads a file's bytes under the API (a Drive file) to a file of its own in a new folder
     * under [directory] (the system's temporary one by default); move it where it belongs.
     * [onProgress] hears the bytes written and the whole length when the answer names it, on the
     * thread that writes.
     */
    public suspend fun download(
        path: String,
        query: Query = emptyList(),
        directory: File? = null,
        onProgress: ((written: Long, total: Long?) -> Unit)? = null,
    ): DownloadedFile = download(request("GET", path, query), bearer = true, directory, onProgress)

    /** Downloads a signed link (a message's attachment), which needs no token. */
    public suspend fun download(
        url: URI,
        directory: File? = null,
        onProgress: ((written: Long, total: Long?) -> Unit)? = null,
    ): DownloadedFile = download(HttpRequest("GET", url), bearer = false, directory, onProgress)

    /** A request a web view can load for a message's HTML document, the bearer header on it. */
    public fun documentRequest(
        messageId: String,
        appearance: MailAppearance = MailAppearance.Light,
        images: Boolean = false,
        box: String? = null,
    ): DocumentRequest {
        val request =
            prepare(
                request(
                    "GET",
                    "/mail/messages/${pathComponent(messageId)}/document",
                    listOf("appearance" to appearance.raw, "images" to (if (images) "1" else null), "box" to box),
                ),
            )
        return DocumentRequest(request.url, request.headers)
    }

    /** Resolves a link the server gave (a signed attachment URL, absolute or a path) against the workspace. */
    public fun resolve(link: String): URI? =
        try {
            server.resolve(URI(link))
        } catch (_: URISyntaxException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        }

    /** Escapes an id for a path segment. */
    public fun pathComponent(id: String): String = PercentEncoding.encode(id)

    // Requests

    @PublishedApi
    internal fun <B> jsonBody(serializer: SerializationStrategy<B>, body: B): ByteArray =
        WorkspaceJson.encodeToString(serializer, body).encodeToByteArray()

    /** One request: sent once, its answer checked, then decoded. */
    @PublishedApi
    internal suspend fun <T> call(
        method: String,
        path: String,
        query: Query,
        body: ByteArray?,
        contentType: String?,
        deserializer: DeserializationStrategy<T>,
    ): T {
        var request = request(method, path, query, body)
        if (contentType != null) request = request.with("Content-Type", contentType)
        return decode(perform(request), deserializer)
    }

    internal fun url(path: String, query: Query = emptyList()): URI {
        val queryString = PercentEncoding.query(query)
        val text = apiBase.toString() + path + if (queryString.isEmpty()) "" else "?$queryString"
        return URI(text)
    }

    internal fun request(method: String, path: String, query: Query = emptyList(), body: ByteArray? = null): HttpRequest =
        HttpRequest(method, url(path, query), mapOf("Accept" to JSON), body)

    // Sending

    /** Attaches the bearer header. */
    internal fun prepare(request: HttpRequest): HttpRequest {
        val token = synchronized(lock) { credentials?.token } ?: return request
        return request.with("Authorization", "Bearer $token")
    }

    /**
     * Sends once; throws [ApiError] on any failure, and signs out on `401` and on the `403` of a
     * session that owes a second factor.
     */
    internal suspend fun perform(request: HttpRequest): ByteArray {
        val response = transport.send(prepare(request))
        endedSession(response.body, response.status)?.let { throw it }
        return validated(response.body, response.status)
    }

    /**
     * The error of an answer that ends the session, after forgetting it: `401`, or the `403` of a
     * workspace that requires two-factor sign-in of a session signed in with one factor.
     */
    internal fun endedSession(body: ByteArray, status: Int): ApiError? {
        if (status == 401) return lose(ApiError.Unauthenticated())
        if (Problem.owesSecondFactor(body, status)) return lose(ApiError.SecondFactorRequired())
        return null
    }

    private suspend fun download(
        request: HttpRequest,
        bearer: Boolean,
        directory: File?,
        onProgress: ((Long, Long?) -> Unit)?,
    ): DownloadedFile =
        transport.open(if (bearer) prepare(request) else request) { response ->
            if (!response.isSuccess) {
                val body = withContext(Dispatchers.IO) { response.body.readBytes() }
                if (bearer) endedSession(body, response.status)?.let { throw it }
                throw problem(body, response.status)
            }
            val suggested = suggestedFilename(response.headers["Content-Disposition"], request.url)
            val file = withContext(Dispatchers.IO) { save(response, directory, suggested ?: "file", onProgress) }
            DownloadedFile(file, response.headers["Content-Type"], suggested)
        }

    /** The body of a `2xx` answer, unless it says `ok: false`; the problem otherwise. */
    internal fun validated(body: ByteArray, status: Int): ByteArray {
        if (status !in 200..299) throw problem(body, status)
        val problem = Problem.from(body)
        if (problem?.ok == false) throw ApiError.Server(status, problem.error ?: "The request failed.")
        return body
    }

    internal fun problem(body: ByteArray, status: Int): ApiError {
        if (status == 401) return ApiError.Unauthenticated()
        val message = Problem.from(body)?.error ?: return ApiError.BadResponse(status)
        return ApiError.Server(status, message)
    }

    internal fun <T> decode(body: ByteArray, deserializer: DeserializationStrategy<T>): T =
        try {
            WorkspaceJson.decodeFromString(deserializer, body.decodeToString())
        } catch (error: IllegalArgumentException) {
            throw ApiError.Decoding(error.message ?: error.toString())
        }

    // Losing the session

    /** The workspace refused the session: it goes from here and the store, and the handler runs once for it. */
    internal fun lose(reason: ApiError): ApiError {
        val handler =
            synchronized(lock) {
                if (credentials == null) return reason
                credentials = null
                try {
                    tokenStore.clear()
                } catch (_: Exception) {
                    // The session is gone from this client either way; a store that cannot clear
                    // offers it again only to be refused again.
                }
                lostHandler
            }
        handler?.invoke()
        return reason
    }

    @PublishedApi
    internal companion object {
        const val JSON: String = "application/json"
    }
}
