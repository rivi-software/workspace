package software.rivi.workspace.kit

import java.net.URI
import java.nio.file.Files
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import software.rivi.workspace.kit.api.ApiError
import software.rivi.workspace.kit.api.WorkspaceClient
import software.rivi.workspace.kit.api.endpoints.act
import software.rivi.workspace.kit.api.endpoints.calendar
import software.rivi.workspace.kit.api.endpoints.compose
import software.rivi.workspace.kit.api.endpoints.contacts
import software.rivi.workspace.kit.api.endpoints.createLabel
import software.rivi.workspace.kit.api.endpoints.deleteDraft
import software.rivi.workspace.kit.api.endpoints.download
import software.rivi.workspace.kit.api.endpoints.downloadFile
import software.rivi.workspace.kit.api.endpoints.drive
import software.rivi.workspace.kit.api.endpoints.empty
import software.rivi.workspace.kit.api.endpoints.me
import software.rivi.workspace.kit.api.endpoints.move
import software.rivi.workspace.kit.api.endpoints.readAll
import software.rivi.workspace.kit.api.endpoints.saveDraft
import software.rivi.workspace.kit.api.endpoints.send
import software.rivi.workspace.kit.api.endpoints.setTaskDone
import software.rivi.workspace.kit.api.endpoints.thread
import software.rivi.workspace.kit.api.endpoints.threads
import software.rivi.workspace.kit.api.endpoints.undo
import software.rivi.workspace.kit.api.endpoints.upload
import software.rivi.workspace.kit.auth.Credentials
import software.rivi.workspace.kit.auth.MemoryTokenStore
import software.rivi.workspace.kit.models.Attachment
import software.rivi.workspace.kit.models.ComposeMode
import software.rivi.workspace.kit.models.ComposeSource
import software.rivi.workspace.kit.models.DayKey
import software.rivi.workspace.kit.models.DraftRequest
import software.rivi.workspace.kit.models.MailAppearance
import software.rivi.workspace.kit.models.MailFolder
import software.rivi.workspace.kit.models.NewLabel
import software.rivi.workspace.kit.models.ReadAllRequest
import software.rivi.workspace.kit.models.ReplyMode
import software.rivi.workspace.kit.models.SendRequest
import software.rivi.workspace.kit.models.ThreadAction
import software.rivi.workspace.kit.models.ThreadIntent

class WorkspaceClientTests {
    private suspend fun failure(block: suspend () -> Unit): Throwable? =
        try {
            block()
            null
        } catch (error: ApiError) {
            error
        }

    @Test fun sendsTheSessionTokenAsABearer() =
        runTest {
            val signed =
                signedIn { call ->
                    if (call.bearer == "ses_token") StubTransport.Answer.json(Samples.me) else StubTransport.Answer.json("{}", 401)
                }
            assertEquals("Ada Lovelace", signed.client.me().user.name)
            assertEquals(listOf("/api/v1/me"), signed.transport.calls.map { it.path })
            assertEquals("application/json", signed.transport.calls.first().header("Accept"))
        }

    @Test fun signsOutOnceWhenTheWorkspaceEndsTheSession() =
        runTest {
            val signed = signedIn { StubTransport.Answer.json("""{"ok":false,"error":"Sign in again."}""", 401) }
            var lost = 0
            signed.client.onAuthenticationLost { lost++ }
            assertEquals(ApiError.Unauthenticated(), failure { signed.client.me() })
            assertEquals(ApiError.Unauthenticated(), failure { signed.client.me() })
            assertEquals(1, lost)
            assertNull(signed.store.load())
            assertFalse(signed.client.isSignedIn)
            // Nothing goes out without a session: the second request carried no bearer.
            assertNull(signed.transport.calls.last().bearer)
        }

    @Test fun signsOutWhenTheWorkspaceRequiresASecondFactorOfTheSession() =
        runTest {
            val signed =
                signedIn { call ->
                    if (call.path == "/api/v1/me") {
                        StubTransport.Answer.json(
                            """{"ok":false,"error":"This workspace requires two-factor sign-in.","code":"two_factor_required"}""",
                            403,
                        )
                    } else {
                        StubTransport.Answer.json("""{"ok":false,"error":"Only an admin can do that."}""", 403)
                    }
                }
            var lost = 0
            signed.client.onAuthenticationLost { lost++ }
            assertEquals(ApiError.SecondFactorRequired(), failure { signed.client.me() })
            assertEquals(1, lost)
            assertNull(signed.store.load())
            assertFalse(signed.client.isSignedIn)
        }

    @Test fun keepsTheSessionOnAnotherRefusal() =
        runTest {
            val signed = signedIn { StubTransport.Answer.json("""{"ok":false,"error":"Only an admin can do that."}""", 403) }
            assertEquals(ApiError.Server(403, "Only an admin can do that."), failure { signed.client.me() })
            assertEquals("ses_token", signed.store.load()?.token)
        }

    @Test fun keepsTheSessionOnAnotherFailure() =
        runTest {
            val signed = signedIn { StubTransport.Answer.bytes("down".encodeToByteArray(), "text/plain", 503) }
            assertEquals(ApiError.BadResponse(503), failure { signed.client.me() })
            assertEquals("ses_token", signed.store.load()?.token)
        }

    @Test fun readsOnlyTheSignInOfItsOwnServer() {
        val store = MemoryTokenStore(Credentials("ses_token", URI("https://one.example.com"), "ada@example.com"))
        val other = WorkspaceClient(URI("https://two.example.com"), store, StubTransport { StubTransport.Answer.json("{}") })
        assertFalse(other.isSignedIn)
    }

    @Test fun carriesTheServersWordsAndAnOkFalseBody() =
        runTest {
            val signed =
                signedIn { call ->
                    when (call.path) {
                        "/api/v1/tasks/tk_1/done" -> StubTransport.Answer.json("""{"ok":false,"error":"That task is not yours."}""")
                        "/api/v1/mail/threads/missing" ->
                            StubTransport.Answer.json("""{"ok":false,"error":"That conversation is not yours."}""", 404)
                        "/api/v1/drive" -> StubTransport.Answer.bytes("bad gateway".encodeToByteArray(), "text/html", 502)
                        "/api/v1/me" -> StubTransport.Answer.json("""{"user":{}}""")
                        else -> StubTransport.Answer.json("{}", 404)
                    }
                }
            assertEquals(ApiError.Server(200, "That task is not yours."), failure { signed.client.setTaskDone("tk_1", true) })
            assertEquals(ApiError.Server(404, "That conversation is not yours."), failure { signed.client.thread("missing") })
            assertEquals(ApiError.BadResponse(502), failure { signed.client.drive() })
            assertTrue(failure { signed.client.me() } is ApiError.Decoding)
            assertEquals("Nope", ApiError.Server(404, "Nope").message)
        }

    @Test fun buildsPathsQueriesAndBodies() =
        runTest {
            val signed =
                signedIn(token = "new") { call ->
                    when (call.path) {
                        "/api/v1/mail/threads" -> StubTransport.Answer.json(Samples.threadList)
                        "/api/v1/calendar" -> StubTransport.Answer.json(Samples.calendar)
                        "/api/v1/drive/nodes/move" -> StubTransport.Answer.json("""{"ok":true,"count":2}""")
                        "/api/v1/mail/threads/th%2F1" -> StubTransport.Answer.json(Samples.threadDetail)
                        "/api/v1/drive/upload" -> StubTransport.Answer.json("""{"ok":true,"node":${Samples.driveRow}}""")
                        else -> StubTransport.Answer.json("""{"ok":false,"error":"Not found ${call.path}"}""", 404)
                    }
                }
            val client = signed.client
            client.threads(folder = MailFolder.Starred, q = "from:bob has:attachment", page = 2)
            client.calendar(DayKey("2026-11-02"), DayKey("2026-11-10"))
            assertEquals(2, client.move(listOf("dn_1", "dn_2"), null))
            client.thread("th/1", keepUnread = true)
            val node = client.upload("hello".encodeToByteArray(), "dn_1", "a b.txt", "text/plain")
            assertEquals("dn_2", node.id)
            val calls = signed.transport.calls
            assertEquals("folder=starred&q=from%3Abob%20has%3Aattachment&page=2", calls[0].query)
            assertEquals("from=2026-11-02&to=2026-11-10", calls[1].query)
            assertEquals("POST", calls[2].method)
            assertTrue(calls[2].text.contains(""""targetId":null"""))
            assertEquals("application/json", calls[2].header("Content-Type"))
            assertEquals("keepUnread=1", calls[3].query)
            assertEquals("PUT", calls[4].method)
            assertEquals("folder=dn_1&name=a%20b.txt", calls[4].query)
            assertEquals("text/plain", calls[4].header("Content-Type"))
            assertEquals("hello", calls[4].text)
            val document = client.documentRequest("m_1", MailAppearance.Dark, images = true)
            assertEquals("https://$HOST/api/v1/mail/messages/m_1/document?appearance=dark&images=1", document.url.toString())
            assertEquals("Bearer new", document.headers["Authorization"])
        }

    @Test fun carriesTheSharedInboxOnEveryMailCall() =
        runTest {
            val signed =
                signedIn { call ->
                    when (call.path) {
                        "/api/v1/mail/threads" -> StubTransport.Answer.json(Samples.threadList)
                        "/api/v1/mail/threads/th_1" -> StubTransport.Answer.json(Samples.threadDetail)
                        "/api/v1/mail/threads/actions" ->
                            StubTransport.Answer.json("""{"ok":true,"intent":"archive","count":1,"undo":null}""")
                        "/api/v1/mail/compose" -> StubTransport.Answer.json(Samples.compose)
                        "/api/v1/mail/send" -> StubTransport.Answer.json("""{"ok":true,"threadId":"th_1"}""")
                        "/api/v1/mail/drafts" ->
                            StubTransport.Answer.json("""{"ok":true,"draftId":"dr_1","savedAt":"2026-11-06T09:30:00.000Z"}""")
                        "/api/v1/mail/contacts" -> StubTransport.Answer.json("""{"contacts":[{"email":"bob@acme.com","name":"Bob"}]}""")
                        "/api/v1/mail/labels" ->
                            StubTransport.Answer.json("""{"ok":true,"label":{"id":"lb_9","name":"Ops","color":"blue"}}""")
                        "/api/v1/mail/folders/trash/empty" -> StubTransport.Answer.json("""{"ok":true,"count":3}""")
                        else -> StubTransport.Answer.json("""{"ok":true}""")
                    }
                }
            val client = signed.client
            val box = "usr_help"
            client.threads(folder = MailFolder.Inbox, box = box)
            client.thread("th_1", box = box)
            client.act(ThreadAction(listOf("th_1"), ThreadIntent.Archive), box = box)
            client.undo("u_1", box = box)
            client.readAll(ReadAllRequest(folder = MailFolder.Inbox), box = box)
            assertEquals(3, client.empty(MailFolder.Trash, box = box).count)
            client.compose(ComposeSource.Reply("m_1", ReplyMode.All), box = box)
            client.send(SendRequest(from = "help@rivi.software", to = "bob@acme.com", subject = "Re", text = "Done"), box = box)
            client.saveDraft(DraftRequest(mode = ComposeMode.New, from = "help@rivi.software", to = "", subject = "", text = ""), box = box)
            client.deleteDraft("dr_1", box = box)
            assertEquals("Bob", client.contacts("bo", box = box).first().name)
            assertEquals("lb_9", client.createLabel(NewLabel("Ops"), box = box).id)
            client.threads(folder = MailFolder.Inbox)
            val document = client.documentRequest("m_1", box = box)
            val queries = signed.transport.calls.map { it.query }
            assertEquals(
                listOf(
                    "folder=inbox&box=usr_help", "box=usr_help", "box=usr_help", "box=usr_help", "box=usr_help", "box=usr_help",
                    "reply=m_1&mode=all&box=usr_help", "box=usr_help", "box=usr_help", "box=usr_help", "q=bo&box=usr_help",
                    "box=usr_help", "folder=inbox",
                ),
                queries,
            )
            assertEquals("appearance=light&box=usr_help", document.url.rawQuery)
            assertEquals("DELETE", signed.transport.calls[9].method)
        }

    @Test fun downloadsAFileAndAnAttachment() =
        runTest {
            val folder = Files.createTempDirectory("kit-download").toFile()
            val signed =
                signedIn { call ->
                    when (call.path) {
                        "/api/v1/drive/files/dn_2" ->
                            StubTransport.Answer.bytes(
                                "pdf bytes".encodeToByteArray(),
                                "application/pdf",
                                headers = listOf("Content-Disposition" to "attachment; filename=\"plan.pdf\"; filename*=UTF-8''plan%20v2.pdf"),
                            )
                        "/api/files/at_1" -> StubTransport.Answer.bytes("invoice".encodeToByteArray(), "application/pdf")
                        else -> StubTransport.Answer.json("""{"ok":false,"error":"That file is not yours."}""", 404)
                    }
                }
            var progress = 0L
            val file = signed.client.downloadFile("dn_2", asAttachment = true, directory = folder) { written, _ -> progress = written }
            assertEquals("plan v2.pdf", file.suggestedFilename)
            assertEquals("pdf bytes", file.file.readText())
            assertEquals(9L, progress)
            assertEquals("application/pdf", file.contentType)
            assertEquals("download=1", signed.transport.calls[0].query)
            assertEquals("ses_token", signed.transport.calls[0].bearer)

            val attachment = Attachment("at_1", "invoice.pdf", "application/pdf", 7, false, null, "/api/files/at_1?sig=abc")
            val saved = signed.client.download(attachment, asAttachment = true)
            assertEquals("invoice", saved.file.readText())
            assertEquals("sig=abc&download=1", signed.transport.calls[1].query)
            // A signed link carries no token.
            assertNull(signed.transport.calls[1].bearer)

            assertEquals(ApiError.Server(404, "That file is not yours."), failure { signed.client.downloadFile("dn_x", directory = folder) })
            assertTrue(signed.client.isSignedIn)
            folder.deleteRecursively()
            saved.file.parentFile?.deleteRecursively()
        }
}
