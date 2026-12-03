package software.rivi.workspace.kit.api

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException
import software.rivi.workspace.kit.models.ChatEvent
import software.rivi.workspace.kit.models.ChatRequest

/**
 * Reads server-sent events as the bytes come, in any chunking: each `data:` line is one JSON
 * event (the AI SDK sends one per line), `data: [DONE]` ends the stream, comments and other
 * fields are skipped, a line that is no event is counted in [dropped] and skipped, and nothing
 * after `[DONE]` is read. A line is decoded only once it is whole, so a character split between
 * two chunks reads as itself.
 */
public class SSEParser {
    private var line = ByteArray(256)
    private var length = 0

    public var isDone: Boolean = false
        private set

    public var dropped: Int = 0
        private set

    /** Feeds a chunk; answers the events its complete lines held. */
    public fun feed(bytes: ByteArray, offset: Int = 0, count: Int = bytes.size - offset): List<ChatEvent> {
        val events = mutableListOf<ChatEvent>()
        for (index in offset until offset + count) {
            feed(bytes[index])?.let(events::add)
        }
        return events
    }

    public fun feed(text: String): List<ChatEvent> = feed(text.encodeToByteArray())

    /** Feeds one byte; answers an event when it completes a line that holds one. */
    public fun feed(byte: Byte): ChatEvent? {
        if (isDone) return null
        if (byte != NEWLINE) {
            if (length == line.size) line = line.copyOf(line.size * 2)
            line[length++] = byte
            return null
        }
        return flushLine()
    }

    /** The end of the bytes: a last line without its newline. */
    public fun finish(): ChatEvent? = if (length == 0 || isDone) null else flushLine()

    private fun flushLine(): ChatEvent? {
        var end = length
        length = 0
        if (end > 0 && line[end - 1] == RETURN) end--
        if (end == 0 || line[0] == COLON) return null
        val text = String(line, 0, end, Charsets.UTF_8)
        if (!text.startsWith("data:")) return null
        val payload = text.removePrefix("data:").removePrefix(" ")
        if (payload == "[DONE]") {
            isDone = true
            return null
        }
        return try {
            ChatEvent.parse(payload)
        } catch (_: SerializationException) {
            dropped++
            null
        } catch (_: IllegalArgumentException) {
            dropped++
            null
        }
    }

    private companion object {
        const val NEWLINE: Byte = '\n'.code.toByte()
        const val RETURN: Byte = '\r'.code.toByte()
        const val COLON: Byte = ':'.code.toByte()
    }
}

/**
 * `POST /assistant/chat` as a flow of events, ending at `data: [DONE]` or the end of the bytes.
 * A problem before the stream starts (`400`, `404`) or a lost connection throws; a `401` signs
 * out, as every request's does, and so does the `403` of a session that owes a second factor.
 * Cancelling the collector ends the connection.
 */
public fun WorkspaceClient.chatEvents(chat: ChatRequest): Flow<ChatEvent> =
    flow {
        val request =
            request("POST", "/assistant/chat", body = jsonBody(ChatRequest.serializer(), chat))
                .with("Content-Type", "application/json")
                .with("Accept", "text/event-stream")
        transport.open(prepare(request)) { response ->
            if (response.status == 401) throw lose(ApiError.Unauthenticated())
            if (!response.isSuccess) {
                val body = withContext(Dispatchers.IO) { response.body.readBytes() }
                // A session that owes the workspace a second factor ends as a `401` does.
                endedSession(body, response.status)?.let { throw it }
                throw problem(body, response.status)
            }
            val parser = SSEParser()
            val buffer = ByteArray(8 * 1024)
            while (!parser.isDone) {
                val read = withContext(Dispatchers.IO) { response.body.read(buffer) }
                if (read < 0) break
                // Whatever follows `[DONE]` in the chunk the parser leaves unread.
                for (event in parser.feed(buffer, 0, read)) emit(event)
            }
            if (!parser.isDone) parser.finish()?.let { emit(it) }
        }
    }
