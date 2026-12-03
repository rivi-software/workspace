package software.rivi.workspace.kit.api

import java.io.InputStream
import java.net.URI
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** A request as the kit sends it: the method, the address, the headers and the body, if any. */
public class HttpRequest(
    public val method: String,
    public val url: URI,
    public val headers: Map<String, String> = emptyMap(),
    public val body: ByteArray? = null,
) {
    /** A header by name, in any case. */
    public fun header(name: String): String? = headers.entries.firstOrNull { it.key.equals(name, ignoreCase = true) }?.value

    public fun with(name: String, value: String): HttpRequest =
        HttpRequest(method, url, headers.filterKeys { !it.equals(name, ignoreCase = true) } + (name to value), body)

    /** Never the headers: they hold the bearer token. */
    override fun toString(): String = "HttpRequest($method $url)"
}

/** An answer's headers, read by name in any case, with every value a repeated header carried. */
public class HttpHeaders(fields: Map<String, List<String>>) {
    private val fields: Map<String, List<String>> =
        fields.entries.groupBy({ it.key.lowercase() }, { it.value }).mapValues { (_, lists) -> lists.flatten() }

    /** The first value of a header, or null. */
    public operator fun get(name: String): String? = fields[name.lowercase()]?.firstOrNull()

    /** Every value of a header (`Set-Cookie` comes once per cookie). */
    public fun all(name: String): List<String> = fields[name.lowercase()].orEmpty()

    public companion object {
        public fun of(vararg pairs: Pair<String, String>): HttpHeaders =
            HttpHeaders(pairs.groupBy({ it.first }, { it.second }))
    }
}

/** A whole answer, its body read. */
public class HttpResponse(public val status: Int, public val headers: HttpHeaders, public val body: ByteArray) {
    public val isSuccess: Boolean get() = status in 200..299
}

/**
 * An answer whose body is still arriving: [body] gives the bytes as they come. Its reads block,
 * so read it on `Dispatchers.IO`; the transport closes it when the reader returns or its
 * coroutine is cancelled.
 */
public class HttpStreamingResponse(public val status: Int, public val headers: HttpHeaders, public val body: InputStream) {
    public val isSuccess: Boolean get() = status in 200..299
}

/**
 * Every call the kit makes goes through this, so a test passes a stub and nothing reaches the
 * network; [UrlConnectionTransport] is the real one. A transport keeps no cookies: the
 * sign-in's second step carries its one cookie by hand, so nothing of a sign-in lingers. A
 * failure to reach the workspace is an `IOException`, which passes through the kit as it is.
 */
public interface HttpTransport {
    /** Sends a request and reads the whole answer, whatever its status. */
    public suspend fun send(request: HttpRequest): HttpResponse =
        open(request) { response ->
            val body = withContext(Dispatchers.IO) { response.body.readBytes() }
            HttpResponse(response.status, response.headers, body)
        }

    /**
     * Sends a request and hands the answer to [read] while its body is still arriving (the chat's
     * events, a download), whatever its status. [read] runs in the caller's coroutine context, so
     * a `flow` may emit from it. The answer is closed once [read] returns or throws, and
     * cancelling the caller ends the connection, also in the middle of a read.
     */
    public suspend fun <T> open(request: HttpRequest, read: suspend (HttpStreamingResponse) -> T): T
}
