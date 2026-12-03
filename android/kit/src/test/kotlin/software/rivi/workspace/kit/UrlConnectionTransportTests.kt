package software.rivi.workspace.kit

import com.sun.net.httpserver.HttpServer
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.URI
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import software.rivi.workspace.kit.api.HttpRequest
import software.rivi.workspace.kit.api.UrlConnectionTransport
import software.rivi.workspace.kit.api.WorkspaceClient
import software.rivi.workspace.kit.api.endpoints.chat
import software.rivi.workspace.kit.auth.Credentials
import software.rivi.workspace.kit.auth.MemoryTokenStore
import software.rivi.workspace.kit.models.ChatEvent

/**
 * The real transport against a server on this machine's loopback address, which no network
 * carries: a body each way, an error's body, and an answer read while it is still arriving.
 */
class UrlConnectionTransportTests {
    private lateinit var server: HttpServer
    private lateinit var base: URI
    private val streamHeld = CountDownLatch(1)

    @Before fun start() {
        server = HttpServer.create(InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0)
        server.executor = Executors.newCachedThreadPool()
        server.createContext("/echo") { exchange ->
            val body = exchange.requestBody.readBytes()
            val answer = "${exchange.requestMethod} ${exchange.requestHeaders.getFirst("X-Test")} ${body.decodeToString()}".encodeToByteArray()
            exchange.responseHeaders.add("Set-Cookie", "a=1; Path=/")
            exchange.responseHeaders.add("Set-Cookie", "b=2; Path=/")
            exchange.sendResponseHeaders(201, answer.size.toLong())
            exchange.responseBody.use { it.write(answer) }
        }
        server.createContext("/missing") { exchange ->
            val answer = """{"ok":false,"error":"Not here."}""".encodeToByteArray()
            exchange.sendResponseHeaders(404, answer.size.toLong())
            exchange.responseBody.use { it.write(answer) }
        }
        server.createContext("/api/v1/assistant/chat") { exchange ->
            exchange.requestBody.use { it.transferTo(java.io.OutputStream.nullOutputStream()) }
            exchange.responseHeaders.add("Content-Type", "text/event-stream")
            exchange.sendResponseHeaders(200, 0)
            val out = exchange.responseBody
            out.write("data: {\"type\":\"start-step\"}\n\n".encodeToByteArray())
            out.flush()
            // The rest never comes while the test runs: only a stream read as it arrives sees the first event.
            streamHeld.await(10, TimeUnit.SECONDS)
            try {
                out.close()
            } catch (_: java.io.IOException) {
                // The client hung up first.
            }
        }
        server.start()
        base = URI("http://127.0.0.1:${server.address.port}")
    }

    @After fun stop() {
        streamHeld.countDown()
        server.stop(0)
    }

    @Test fun sendsABodyAndReadsTheAnswerAndItsHeaders() =
        runBlocking {
            val transport = UrlConnectionTransport()
            val response =
                transport.send(HttpRequest("POST", base.resolve("/echo"), mapOf("X-Test" to "yes"), "hello".encodeToByteArray()))
            assertEquals(201, response.status)
            assertEquals("POST yes hello", response.body.decodeToString())
            assertEquals(listOf("a=1; Path=/", "b=2; Path=/"), response.headers.all("set-cookie").sorted())
            val missing = transport.send(HttpRequest("GET", base.resolve("/missing")))
            assertEquals(404, missing.status)
            assertEquals("""{"ok":false,"error":"Not here."}""", missing.body.decodeToString())
        }

    @Test fun streamsTheChatAndHangsUpWhenTheCollectorStops() =
        runBlocking {
            val client =
                WorkspaceClient(base, MemoryTokenStore(Credentials("ses_token", base, "ada@example.com")), UrlConnectionTransport())
            val first = withTimeout(5_000) { client.chat(null, "Hi").first() }
            assertEquals(ChatEvent.StartStep, first)
        }

    /**
     * A call cancelled while its read waits on the socket ends as cancelled without the caller
     * waiting for the whole answer. A desktop JVM lets the read in progress see its next bytes
     * first, which the server sends once the call is cancelled; Android ends it at once.
     */
    @Test fun cancellingEndsABlockedRead() =
        runBlocking {
            val transport = UrlConnectionTransport()
            val reading =
                async(Dispatchers.Default) {
                    transport.open(HttpRequest("POST", base.resolve("/api/v1/assistant/chat"), body = ByteArray(0))) { response ->
                        withContext(Dispatchers.IO) { response.body.readBytes() }
                    }
                }
            // Let the read reach the socket, where it waits on the held answer.
            Thread.sleep(300)
            reading.cancel()
            streamHeld.countDown()
            withTimeout(5_000) { runCatching { reading.await() } }
            assertTrue(reading.isCancelled)
        }
}
