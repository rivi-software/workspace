package software.rivi.workspace.features.mail

import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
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
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import software.rivi.workspace.StubTransport
import software.rivi.workspace.design.components.LoadState
import software.rivi.workspace.kit.api.WorkspaceClient
import software.rivi.workspace.kit.auth.MemoryTokenStore
import software.rivi.workspace.kit.models.ComposeSource
import software.rivi.workspace.kit.models.ThreadAction
import software.rivi.workspace.kit.models.ThreadIntent

@OptIn(ExperimentalCoroutinesApi::class)
class MailModelTest {
    @Before fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After fun tearDown() = Dispatchers.resetMain()

    private fun client(transport: StubTransport) = WorkspaceClient(URI("https://workspace.test"), MemoryTokenStore(), transport)

    private fun row(id: String, folder: String = "inbox") =
        """{"id":"$id","subject":"S $id","snippet":"","people":"Ada","count":1,"unread":true,"starred":false,
           "hasAttachments":false,"muted":false,"sent":false,"lastMessageAt":"2026-12-02T09:00:00Z","snoozedUntil":null,
           "folder":"$folder","labels":[]}"""

    private fun page(number: Int, ids: List<String>, total: Int) =
        StubTransport.Answer(
            body = """{"folder":"inbox","q":null,"page":$number,"pageSize":2,"total":$total,"label":null,
                      "threads":[${ids.joinToString(",") { row(it) }}],"drafts":[]}""",
        )

    @Test fun aReloadFetchesAsManyPagesAsWereShown() =
        runTest {
            var rows = listOf("a", "b", "c", "d", "e")
            val transport =
                StubTransport { request ->
                    val number = Regex("page=(\\d+)").find(request.url.rawQuery.orEmpty())?.groupValues?.get(1)?.toInt() ?: 1
                    page(number, rows.drop((number - 1) * 2).take(2), rows.size)
                }
            val model = MailModel()
            val client = client(transport)
            model.showMailbox("grp_1", client)
            assertEquals(listOf("a", "b"), model.threads.map { it.id })
            assertTrue(transport.requests.first().url.rawQuery.orEmpty().contains("box=grp_1"))
            model.loadMore(client)?.join()
            assertEquals(listOf("a", "b", "c", "d"), model.threads.map { it.id })

            rows = listOf("z", "a", "b", "c", "d", "e")
            model.load(client)
            assertEquals(listOf("z", "a", "b", "c"), model.threads.map { it.id })
            assertEquals(2, model.list.value?.page)
        }

    @Test fun anActionHidesWhatLeavesAndOffersTheUndo() =
        runTest {
            var archived = false
            val transport =
                StubTransport { request ->
                    when (request.url.path) {
                        "/api/v1/mail/threads/actions" -> {
                            archived = true
                            StubTransport.Answer(body = """{"ok":true,"intent":"archive","count":1,"undo":"tok_1"}""")
                        }
                        else -> page(1, if (archived) listOf("b") else listOf("a", "b"), if (archived) 1 else 2)
                    }
                }
            val model = MailModel()
            val client = client(transport)
            model.showMailbox(null, client)
            model.selection = setOf("a")
            val result = model.perform(ThreadAction(listOf("a"), ThreadIntent.Archive), client)
            assertNotNull(result)
            assertEquals(listOf("b"), model.threads.map { it.id })
            assertEquals(emptySet<String>(), model.selection)
            assertEquals("Conversation archived", model.undo?.words)
            assertEquals("tok_1", model.undo?.token)
            assertFalse(transport.requests.any { it.url.rawQuery.orEmpty().contains("box=") })
        }

    @Test fun aRefusedActionBringsTheRowsBackWithTheServersWords() =
        runTest {
            val transport =
                StubTransport { request ->
                    if (request.url.path.endsWith("/actions")) {
                        StubTransport.Answer(status = 400, body = """{"ok":false,"error":"Nothing to archive."}""")
                    } else {
                        page(1, listOf("a", "b"), 2)
                    }
                }
            val model = MailModel()
            val client = client(transport)
            model.showMailbox(null, client)
            assertNull(model.perform(ThreadAction(listOf("a"), ThreadIntent.Archive), client))
            assertEquals(listOf("a", "b"), model.threads.map { it.id })
            assertEquals("Nothing to archive.", model.actionError)
            assertNull(model.undo)
        }

    @Test fun anotherMailboxStartsFromItsInbox() =
        runTest {
            val transport = StubTransport { page(1, listOf("a"), 1) }
            val model = MailModel()
            val client = client(transport)
            model.showMailbox(null, client)
            model.searchText = "from:ada"
            model.search(client)
            assertEquals("Search", model.title)
            model.showMailbox("grp_2", client)
            assertEquals("", model.query)
            assertEquals(MailView.Inbox, model.view)
            assertEquals("grp_2", model.box)
            assertTrue(model.list is LoadState.Loaded)
        }

    @Test fun aComposerKnowsWhenItChangedAndSendsWhatWasTyped() =
        runTest {
            val transport =
                StubTransport { request ->
                    when (request.url.path) {
                        "/api/v1/mail/compose" ->
                            StubTransport.Answer(
                                body = """{"froms":[{"email":"team@acme.com","name":"Team"},{"email":"ada@acme.com","name":"Ada"}],
                                    "signatures":[],"undoSendSeconds":0,"pgp":null,
                                    "prefill":{"draftId":"dr_1","threadId":"th_1","inReplyToId":"msg_1","mode":"reply",
                                    "from":"team@acme.com","to":"bob@acme.com","cc":"","bcc":"","subject":"Re: Hi",
                                    "text":"\n\n> Hi","html":"","signatureId":null,"files":[]}}""",
                            )
                        else -> StubTransport.Answer(body = """{"ok":true,"threadId":"th_1"}""")
                    }
                }
            val model = MailComposeModel(ComposeSource.Reply("msg_1", software.rivi.workspace.kit.models.ReplyMode.Reply), box = "grp_1", saved = androidx.lifecycle.SavedStateHandle())
            val client = client(transport)
            model.load(client)
            assertEquals("Reply", model.title)
            assertEquals("Team <team@acme.com>", model.from)
            assertFalse(model.isDirty)
            assertTrue(model.hasRecipient)
            model.text.setTextAndPlaceCursorAtEnd("Thanks" + model.text.text)
            assertTrue(model.isDirty)
            assertTrue(model.send(client))
            val sent = transport.requests.last()
            assertTrue(sent.url.rawQuery.orEmpty().contains("box=grp_1"))
            val body = sent.body?.decodeToString().orEmpty()
            assertTrue(body.contains("\"draftId\":\"dr_1\""))
            assertTrue(body.contains("\"inReplyToId\":\"msg_1\""))
            assertTrue(body.contains("Thanks"))
            assertFalse(body.contains("files"))

            assertFalse(model.fits("big.zip", 20_000_001))
            assertEquals("Attachments can be 20 MB together; big.zip does not fit.", model.error)
        }

    @Test fun whatWasTypedComesBackOverThePrefillAfterTheProcessEnded() =
        runTest {
            val transport =
                StubTransport {
                    StubTransport.Answer(
                        body = """{"froms":[{"email":"ada@acme.com","name":"Ada"}],"signatures":[],"undoSendSeconds":0,"pgp":null,
                            "prefill":{"draftId":null,"threadId":null,"inReplyToId":null,"mode":"new","from":"ada@acme.com",
                            "to":"","cc":"","bcc":"","subject":"","text":"","html":"","signatureId":null,"files":[]}}""",
                    )
                }
            val saved = androidx.lifecycle.SavedStateHandle()
            val first = MailComposeModel(ComposeSource.Blank, box = null, saved = saved)
            first.keep()
            assertNull(saved.get<ArrayList<String>>("typed"))
            first.load(client(transport))
            first.to.setTextAndPlaceCursorAtEnd("bob@acme.com")
            first.subject.setTextAndPlaceCursorAtEnd("Plans")
            first.showCcBcc = true
            first.keep()

            val again = MailComposeModel(ComposeSource.Blank, box = null, saved = saved)
            again.load(client(transport))
            assertEquals("bob@acme.com", again.to.text.toString())
            assertEquals("Plans", again.subject.text.toString())
            assertTrue(again.showCcBcc)
            assertTrue(again.isDirty)
        }

    @Test fun aConversationOpensItsUnreadAndItsLast() {
        fun message(id: String, read: Boolean) =
            software.rivi.workspace.kit.models.MessageView(
                id = id, direction = software.rivi.workspace.kit.models.Direction.Inbound,
                from = software.rivi.workspace.kit.models.Address("ada@acme.com"), to = emptyList(), cc = emptyList(), bcc = emptyList(),
                subject = "", text = "", hasHtml = false, remoteImages = false, date = java.time.Instant.EPOCH, read = read,
                deliveryStatus = software.rivi.workspace.kit.models.DeliveryStatus.Received, spam = false, attachments = emptyList(),
            )
        assertEquals(setOf("1", "2"), MailThreadModel.openAtFirst(listOf(message("1", true), message("2", true))))
        assertEquals(setOf("2", "4"), MailThreadModel.openAtFirst(listOf(message("1", true), message("2", false), message("3", true), message("4", true))))
        assertTrue(MailThreadModel.pops(ThreadIntent.Archive))
        assertFalse(MailThreadModel.pops(ThreadIntent.Star))
    }
}
