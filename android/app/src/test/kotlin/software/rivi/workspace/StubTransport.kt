package software.rivi.workspace

import java.io.ByteArrayInputStream
import software.rivi.workspace.kit.api.HttpHeaders
import software.rivi.workspace.kit.api.HttpRequest
import software.rivi.workspace.kit.api.HttpStreamingResponse
import software.rivi.workspace.kit.api.HttpTransport

/** Answers each request from [handler] and records it, so no test reaches the network. */
class StubTransport(private val handler: (HttpRequest) -> Answer) : HttpTransport {
    class Answer(val status: Int = 200, val body: String = "{}", val headers: List<Pair<String, String>> = emptyList())

    val requests = mutableListOf<HttpRequest>()

    override suspend fun <T> open(request: HttpRequest, read: suspend (HttpStreamingResponse) -> T): T {
        requests += request
        val answer = handler(request)
        val headers = HttpHeaders((answer.headers + ("Content-Type" to "application/json")).groupBy({ it.first }, { it.second }))
        return ByteArrayInputStream(answer.body.encodeToByteArray()).use { read(HttpStreamingResponse(answer.status, headers, it)) }
    }
}
