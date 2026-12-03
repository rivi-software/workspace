package software.rivi.workspace.features.assistant

import androidx.lifecycle.SavedStateHandle
import java.net.URI
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import software.rivi.workspace.StubTransport
import software.rivi.workspace.design.components.LoadState
import software.rivi.workspace.kit.api.WorkspaceClient
import software.rivi.workspace.kit.auth.Credentials
import software.rivi.workspace.kit.auth.MemoryTokenStore
import software.rivi.workspace.kit.models.ChatEvent
import software.rivi.workspace.kit.models.MessageRole

@OptIn(ExperimentalCoroutinesApi::class)
class AssistantChatModelTest {
    private val server = URI("https://work.example.com")

    @Before fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After fun tearDown() = Dispatchers.resetMain()

    private fun client(transport: StubTransport = StubTransport { StubTransport.Answer(status = 404) }) =
        WorkspaceClient(server, MemoryTokenStore(Credentials("ses_1", server, "ada@example.com")), transport)

    private fun model(id: String? = null, events: (String) -> Flow<ChatEvent>) =
        AssistantChatModel(SavedStateHandle(mapOf("conversationId" to id))) { _, _, text -> events(text) }

    private fun words(entry: AssistantEntry) = entry.blocks.filterIsInstance<AssistantBlock.Text>().joinToString("|") { it.text }

    @Test fun aNewConversationStreamsItsAnswerAndLearnsItsId() =
        runTest {
            val model =
                model {
                    flow {
                        emit(ChatEvent.Start("msg_1", "conv_1"))
                        emit(ChatEvent.TextDelta("0", "Hi "))
                        emit(ChatEvent.TextDelta("0", "Ada"))
                        emit(ChatEvent.Finish)
                    }
                }
            assertTrue(model.canSend)
            assertEquals("New conversation", model.title)
            model.send(client(), "  Hello  ")?.join()
            assertEquals("conv_1", model.conversationId)
            assertEquals(listOf(MessageRole.User, MessageRole.Assistant), model.transcript.map { it.role })
            assertEquals("Hello", model.transcript[0].text)
            assertEquals("Hi Ada", words(model.transcript[1]))
            assertNull(model.draft)
            assertNull(model.error)
            assertTrue(model.canSend)
        }

    @Test fun showsTheAnswerAsItComesAndStopKeepsIt() =
        runTest {
            val model =
                model {
                    flow {
                        emit(ChatEvent.ToolInputStart("call_1", "search_mail"))
                        emit(ChatEvent.TextDelta("0", "Looking"))
                        awaitCancellation()
                    }
                }
            val job = model.send(client(), "Find the invoice")
            assertTrue(model.isStreaming)
            assertFalse(model.canSend)
            assertFalse(model.isThinking)
            assertEquals("Looking", model.draft?.entry?.let(::words))
            model.stop()
            job?.join()
            assertFalse(model.isStreaming)
            val answer = model.transcript.last()
            assertEquals("Looking", words(answer))
            assertFalse((answer.blocks.first() as AssistantBlock.Step).step.running)
            assertFalse(answer.silent)
            assertNull(model.error)
        }

    @Test fun thinksUntilTheFirstWords() =
        runTest {
            val gate = CompletableDeferred<Unit>()
            val model =
                model {
                    flow {
                        emit(ChatEvent.Start("m", "c"))
                        gate.await()
                        emit(ChatEvent.TextDelta("0", "Done"))
                    }
                }
            val job = model.send(client(), "Hi")
            assertTrue(model.isThinking)
            gate.complete(Unit)
            job?.join()
            assertFalse(model.isThinking)
        }

    @Test fun anErrorEventIsShownAndTheAnswerKept() =
        runTest {
            val model = model { flow { emit(ChatEvent.TextDelta("0", "Part")); emit(ChatEvent.Error("The model is busy.")) } }
            model.send(client(), "Hi")?.join()
            assertEquals("The model is busy.", model.error)
            assertEquals("Part", words(model.transcript.last()))
        }

    @Test fun aFailedStreamSaysSoWithoutASilentAnswer() =
        runTest {
            val model = model { flow { throw java.io.IOException("reset") } }
            model.send(client(), "Hi")?.join()
            assertEquals("Couldn’t reach the workspace. Check your connection and try again.", model.error)
            assertEquals(1, model.transcript.size)
        }

    @Test fun anAnswerWithoutWordsIsSilent() =
        runTest {
            val model = model { flow { emit(ChatEvent.Start("m", "c")); emit(ChatEvent.Finish) } }
            model.send(client(), "Hi")?.join()
            assertTrue(model.transcript.last().silent)
        }

    @Test fun refusesAnEmptyQuestionOrOneWhileAnswering() =
        runTest {
            val model = model { flow { awaitCancellation() } }
            assertNull(model.send(client(), "   "))
            model.send(client(), "First")
            assertNull(model.send(client(), "Second"))
            model.stop()
        }

    @Test fun loadsAStoredConversationThroughTheWorkspace() =
        runTest {
            val transport =
                StubTransport {
                    StubTransport.Answer(
                        body =
                            """{"conversation":{"id":"conv_1","title":"Invoices","updatedAt":"2026-12-01T10:00:00Z"},
                            "messages":[{"id":"m1","role":"user","parts":[{"type":"text","text":"Find it"}]},
                            {"id":"m2","role":"assistant","parts":[{"type":"step-start"},{"type":"text","text":"Here."}]}]}""",
                    )
                }
            val model = model("conv_1") { flow { } }
            assertFalse(model.canSend)
            model.load(client(transport))?.join()
            assertEquals("Invoices", model.title)
            assertEquals(2, model.transcript.size)
            assertTrue(model.history is LoadState.Loaded)
            assertTrue(model.canSend)
            assertEquals("/api/v1/assistant/conversations/conv_1", transport.requests.single().url.path)
        }

    @Test fun sendsTheOpeningQuestionOnce() =
        runTest {
            val asked = mutableListOf<String>()
            val saved = SavedStateHandle(mapOf("conversationId" to null))
            val model = AssistantChatModel(saved) { _, _, text -> asked += text; flow { emit(ChatEvent.TextDelta("0", "ok")) } }
            model.sendOpening(client(), "What is due today?")
            model.sendOpening(client(), "What is due today?")
            assertEquals(listOf("What is due today?"), asked)
            // After the process ended, the restored model does not ask again.
            AssistantChatModel(saved) { _, _, text -> asked += text; flow { } }.sendOpening(client(), "What is due today?")
            assertEquals(1, asked.size)
        }

    @Test fun streamsThroughTheWorkspaceChat() =
        runTest {
            val body =
                listOf(
                    """{"type":"start","messageId":"msg_1","messageMetadata":{"conversationId":"conv_9"}}""",
                    """{"type":"start-step"}""",
                    """{"type":"tool-input-start","toolCallId":"call_1","toolName":"search_mail"}""",
                    """{"type":"tool-input-available","toolCallId":"call_1","toolName":"search_mail","input":{"query":"invoice"}}""",
                    """{"type":"tool-output-available","toolCallId":"call_1","output":{"results":[]}}""",
                    """{"type":"finish-step"}""",
                    """{"type":"start-step"}""",
                    """{"type":"text-start","id":"0"}""",
                    """{"type":"text-delta","id":"0","delta":"Nothing found."}""",
                    """{"type":"text-end","id":"0"}""",
                    """{"type":"finish"}""",
                ).joinToString("") { "data: $it\n\n" } + "data: [DONE]\n\n"
            val transport = StubTransport { StubTransport.Answer(body = body) }
            val model = AssistantChatModel(SavedStateHandle())
            model.send(client(transport), "Find the invoice")?.join()
            assertEquals("conv_9", model.conversationId)
            val answer = model.transcript.last()
            assertEquals("invoice", (answer.blocks[0] as AssistantBlock.Step).step.summary)
            assertEquals("Nothing found.", words(answer))
        }
}
