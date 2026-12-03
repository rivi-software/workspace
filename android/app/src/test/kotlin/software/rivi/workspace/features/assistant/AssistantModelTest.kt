package software.rivi.workspace.features.assistant

import java.net.URI
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import software.rivi.workspace.StubTransport
import software.rivi.workspace.kit.api.WorkspaceClient
import software.rivi.workspace.kit.auth.Credentials
import software.rivi.workspace.kit.auth.MemoryTokenStore

@OptIn(ExperimentalCoroutinesApi::class)
class AssistantModelTest {
    private val server = URI("https://work.example.com")
    private val list =
        """{"conversations":[{"id":"c1","title":"Invoices","updatedAt":"2026-12-02T10:00:00Z"},
        {"id":"c2","title":"Trip","updatedAt":"2026-12-01T10:00:00Z"}],"suggestions":["What is new?"]}"""

    @Before fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After fun tearDown() = Dispatchers.resetMain()

    private fun client(deleteAnswer: StubTransport.Answer) =
        WorkspaceClient(
            server,
            MemoryTokenStore(Credentials("ses_1", server, "ada@example.com")),
            StubTransport { request -> if (request.method == "DELETE") deleteAnswer else StubTransport.Answer(body = list) },
        )

    @Test fun loadsAndRefreshes() =
        runTest {
            val model = AssistantModel()
            val client = client(StubTransport.Answer(body = """{"ok":true}"""))
            model.load(client).join()
            assertEquals(listOf("c1", "c2"), model.conversations.value?.conversations?.map { it.id })
            assertEquals(listOf("What is new?"), model.conversations.value?.suggestions)
            model.refresh(client)
            // The stub answers at once on another thread; wait for the load the pull started.
            model.load(client).join()
            assertFalse(model.refreshing)
        }

    @Test fun deletesAtOnce() =
        runTest {
            val model = AssistantModel()
            val client = client(StubTransport.Answer(body = """{"ok":true}"""))
            model.load(client).join()
            model.delete(client, "c1")?.join()
            assertEquals(listOf("c2"), model.conversations.value?.conversations?.map { it.id })
            assertNull(model.deleteError)
        }

    @Test fun aRefusedDeletePutsTheConversationBackWithTheWords() =
        runTest {
            val model = AssistantModel()
            val client = client(StubTransport.Answer(status = 404, body = """{"ok":false,"error":"No such conversation."}"""))
            model.load(client).join()
            model.delete(client, "c1")?.join()
            assertEquals(listOf("c1", "c2"), model.conversations.value?.conversations?.map { it.id })
            assertEquals("No such conversation.", model.deleteError)
        }
}
