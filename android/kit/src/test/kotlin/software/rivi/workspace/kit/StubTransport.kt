package software.rivi.workspace.kit

import java.io.ByteArrayInputStream
import java.io.InputStream
import java.net.URI
import software.rivi.workspace.kit.api.HttpHeaders
import software.rivi.workspace.kit.api.HttpRequest
import software.rivi.workspace.kit.api.HttpStreamingResponse
import software.rivi.workspace.kit.api.HttpTransport
import software.rivi.workspace.kit.api.WorkspaceClient
import software.rivi.workspace.kit.auth.Credentials
import software.rivi.workspace.kit.auth.MemoryTokenStore
import software.rivi.workspace.kit.models.WorkspaceJson
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive

/** Answers requests from a handler and records them, so tests reach no network. */
class StubTransport(private val handler: (Call) -> Answer) : HttpTransport {
    class Call(val request: HttpRequest) {
        val method: String get() = request.method
        val path: String get() = request.url.rawPath
        val query: String? get() = request.url.rawQuery
        val body: ByteArray get() = request.body ?: ByteArray(0)
        val text: String get() = body.decodeToString()
        val bearer: String? get() = request.header("Authorization")?.removePrefix("Bearer ")

        fun header(name: String): String? = request.header(name)

        /** The body as a flat object of strings. */
        fun json(): Map<String, String> =
            try {
                (WorkspaceJson.parseToJsonElement(text) as JsonObject).mapValues { it.value.jsonPrimitive.content }
            } catch (_: Exception) {
                emptyMap()
            }
    }

    class Answer(
        val status: Int = 200,
        val body: () -> InputStream,
        val contentType: String = "application/json",
        val headers: List<Pair<String, String>> = emptyList(),
    ) {
        companion object {
            fun json(json: String, status: Int = 200, headers: List<Pair<String, String>> = emptyList()): Answer =
                Answer(status, { ByteArrayInputStream(json.encodeToByteArray()) }, "application/json", headers)

            fun bytes(bytes: ByteArray, contentType: String, status: Int = 200, headers: List<Pair<String, String>> = emptyList()): Answer =
                Answer(status, { ByteArrayInputStream(bytes) }, contentType, headers)
        }
    }

    private val recorded = mutableListOf<Call>()

    val calls: List<Call> get() = synchronized(recorded) { recorded.toList() }

    override suspend fun <T> open(request: HttpRequest, read: suspend (HttpStreamingResponse) -> T): T {
        val call = Call(request)
        synchronized(recorded) { recorded += call }
        val answer = handler(call)
        val headers = answer.headers + ("Content-Type" to answer.contentType)
        val body = answer.body()
        return body.use { read(HttpStreamingResponse(answer.status, HttpHeaders(headers.groupBy({ it.first }, { it.second })), it)) }
    }
}

const val HOST = "workspace.test"
val SERVER: URI = URI("https://$HOST")

class Signed(val client: WorkspaceClient, val store: MemoryTokenStore, val transport: StubTransport)

/** A signed-in client of the stub, with the session token [token]. */
fun signedIn(token: String = "ses_token", handler: (StubTransport.Call) -> StubTransport.Answer): Signed {
    val transport = StubTransport(handler)
    val store = MemoryTokenStore(Credentials(token, SERVER, "ada@example.com"))
    return Signed(WorkspaceClient(SERVER, store, transport), store, transport)
}
