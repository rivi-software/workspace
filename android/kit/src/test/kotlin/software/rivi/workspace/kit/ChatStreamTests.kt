package software.rivi.workspace.kit

import java.io.InputStream
import java.util.concurrent.LinkedBlockingQueue
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import software.rivi.workspace.kit.api.ApiError
import software.rivi.workspace.kit.api.SSEParser
import software.rivi.workspace.kit.api.endpoints.chat
import software.rivi.workspace.kit.models.ChatEvent

class ChatStreamTests {
    private val expected: List<ChatEvent> =
        listOf(
            ChatEvent.Start("am_9", "ac_7"),
            ChatEvent.StartStep,
            ChatEvent.ToolInputStart("call_1", "search_mail"),
            ChatEvent.ToolInputAvailable("call_1", "search_mail", JsonObject(mapOf("query" to JsonPrimitive("invoice")))),
            ChatEvent.ToolOutputAvailable("call_1", JsonObject(mapOf("count" to JsonPrimitive(3)))),
            ChatEvent.FinishStep,
            ChatEvent.StartStep,
            ChatEvent.TextStart("t1"),
            ChatEvent.TextDelta("t1", "Three conversations "),
            ChatEvent.TextDelta("t1", "mention an invoice."),
            ChatEvent.TextEnd("t1"),
            ChatEvent.FinishStep,
            ChatEvent.Finish,
        )

    @Test fun parsesTheSampleStream() {
        val parser = SSEParser()
        assertEquals(expected, parser.feed(Samples.chatStream))
        assertTrue(parser.isDone)
        assertEquals(0, parser.dropped)
    }

    @Test fun chunksSplitMidLineAndMidUtf8() {
        val parser = SSEParser()
        val events = mutableListOf<ChatEvent>()
        val bytes = Samples.chatStream.encodeToByteArray()
        for (start in bytes.indices step 7) {
            events += parser.feed(bytes, start, minOf(7, bytes.size - start))
        }
        assertEquals(expected, events)
        assertTrue(parser.isDone)
        val umlaut = SSEParser()
        val line = """data: {"type":"text-delta","id":"t","delta":"Köln"}""".encodeToByteArray() + byteArrayOf(10)
        // The cut falls between the two bytes of "ö".
        val cut = line.indexOf(0xC3.toByte()) + 1
        val out = umlaut.feed(line, 0, cut) + umlaut.feed(line, cut, line.size - cut)
        assertEquals(listOf(ChatEvent.TextDelta("t", "Köln")), out)
    }

    @Test fun withoutBlankLinesCrlfAndWithoutDone() {
        val parser = SSEParser()
        val events = parser.feed("data: {\"type\":\"start-step\"}\r\ndata: {\"type\":\"finish\"}").toMutableList()
        assertEquals(listOf(ChatEvent.StartStep), events)
        parser.finish()?.let(events::add)
        assertEquals(listOf(ChatEvent.StartStep, ChatEvent.Finish), events)
        assertFalse(parser.isDone)
    }

    @Test fun unknownErrorAndBrokenLines() {
        val parser = SSEParser()
        val text =
            """
            : a comment
            event: message
            data: {"type":"reasoning-delta","id":"r"}
            data: {"type":"error","errorText":"The model is busy."}
            data: not json
            data: {"type":"start"}
            data: [DONE]
            data: {"type":"finish"}

            """.trimIndent()
        assertEquals(
            listOf(ChatEvent.Unknown("reasoning-delta"), ChatEvent.Error("The model is busy."), ChatEvent.Start(null, null)),
            parser.feed(text),
        )
        assertEquals(1, parser.dropped)
        assertTrue(parser.isDone)
    }

    @Test fun streamsFromTheClientAndMapsAProblem() =
        runTest {
            val signed =
                signedIn { call ->
                    when {
                        call.path != "/api/v1/assistant/chat" -> StubTransport.Answer.json("""{"ok":false,"error":"Not found"}""", 404)
                        call.text.contains("busy") -> StubTransport.Answer.json("""{"ok":false,"error":"Ask something shorter."}""", 400)
                        else -> StubTransport.Answer.bytes(Samples.chatStream.encodeToByteArray(), "text/event-stream")
                    }
                }
            assertEquals(expected, signed.client.chat(null, "Find the invoice", timeZone = "Europe/Amsterdam").toList())
            val request = signed.transport.calls.first()
            assertEquals("ses_token", request.bearer)
            assertEquals("text/event-stream", request.header("Accept"))
            assertEquals("application/json", request.header("Content-Type"))
            assertTrue(request.text.contains(""""conversationId":null"""))
            assertTrue(request.text.contains(""""timeZone":"Europe/Amsterdam""""))
            try {
                signed.client.chat("ac_1", "busy").toList()
                fail("Expected the problem")
            } catch (error: ApiError) {
                assertEquals(ApiError.Server(400, "Ask something shorter."), error)
            }
        }

    @Test fun aSessionThatOwesASecondFactorEndsInTheStream() =
        runTest {
            val signed =
                signedIn {
                    StubTransport.Answer.json(
                        """{"ok":false,"error":"This workspace requires two-factor sign-in.","code":"two_factor_required"}""",
                        403,
                    )
                }
            var lost = 0
            signed.client.onAuthenticationLost { lost++ }
            val error = runCatching { signed.client.chat(null, "Hi").toList() }.exceptionOrNull()
            assertEquals(ApiError.SecondFactorRequired(), error)
            assertEquals(1, lost)
            assertFalse(signed.client.isSignedIn)
        }

    /** The first event reaches the collector while the rest of the answer has not been written. */
    @Test fun deliversEachEventAsItArrives() =
        runBlocking {
            val chunks = LinkedBlockingQueue<ByteArray>()
            val body =
                object : InputStream() {
                    private var current = ByteArray(0)
                    private var position = 0

                    override fun read(): Int {
                        if (position == current.size) {
                            current = chunks.take()
                            position = 0
                            if (current.isEmpty()) return -1
                        }
                        return current[position++].toInt() and 0xFF
                    }

                    override fun read(b: ByteArray, off: Int, len: Int): Int {
                        if (position == current.size) {
                            current = chunks.take()
                            position = 0
                            if (current.isEmpty()) return -1
                        }
                        val count = minOf(len, current.size - position)
                        System.arraycopy(current, position, b, off, count)
                        position += count
                        return count
                    }
                }
            val signed = signedIn { StubTransport.Answer(200, { body }, "text/event-stream") }
            chunks.put("data: {\"type\":\"start-step\"}\n\n".encodeToByteArray())
            // Nothing more is written until the first event has been read: a stream that waited for
            // the whole answer would wait here for good, and the timeout would fail the test.
            val first = withTimeout(5_000) { signed.client.chat(null, "Hi").first() }
            assertEquals(ChatEvent.StartStep, first)
        }
}
