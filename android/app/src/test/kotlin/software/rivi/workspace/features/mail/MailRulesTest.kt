package software.rivi.workspace.features.mail

import java.net.URI
import java.time.Instant
import java.time.ZoneId
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import software.rivi.workspace.kit.models.Address
import software.rivi.workspace.kit.models.ComposeSource
import software.rivi.workspace.kit.models.LabelColor
import software.rivi.workspace.kit.models.LabelRef
import software.rivi.workspace.kit.models.ListRow
import software.rivi.workspace.kit.models.MailFolder
import software.rivi.workspace.kit.models.ReplyMode
import software.rivi.workspace.kit.models.ThreadAction
import software.rivi.workspace.kit.models.ThreadIntent

class MailRulesTest {
    private val work = LabelRef("lbl_work", "Work", LabelColor.Blue)
    private val home = LabelRef("lbl_home", "Home", LabelColor.Green)

    private fun row(
        id: String = "th_1",
        folder: MailFolder = MailFolder.Inbox,
        starred: Boolean = false,
        unread: Boolean = true,
        muted: Boolean = false,
        snoozed: Boolean = false,
        labels: List<LabelRef> = emptyList(),
    ) = ListRow(
        id = id, subject = "Hello", snippet = "Hi", people = "Ada Lovelace, Bob", count = 1, unread = unread, starred = starred,
        hasAttachments = false, muted = muted, sent = false, lastMessageAt = Instant.parse("2026-12-02T09:00:00Z"),
        snoozedUntil = if (snoozed) Instant.parse("2026-12-05T08:00:00Z") else null, folder = folder, labels = labels,
    )

    private fun leaves(row: ListRow, intent: ThreadIntent, view: MailView, query: String = "", labelId: String? = null, until: Instant? = null) =
        MailViewRules.leaves(MailViewedThread(row), ThreadAction(listOf(row.id), intent, until, labelId), view, query)

    @Test fun anActionLeavesTheViewsThatNoLongerShowIt() {
        assertTrue(leaves(row(), ThreadIntent.Archive, MailView.Inbox))
        assertFalse(leaves(row(), ThreadIntent.Star, MailView.Inbox))
        assertFalse(leaves(row(), ThreadIntent.Archive, MailView.Folder(MailFolder.Archive)))
        assertTrue(leaves(row(starred = true), ThreadIntent.Unstar, MailView.Folder(MailFolder.Starred)))
        assertTrue(leaves(row(), ThreadIntent.Mute, MailView.Inbox))
        assertTrue(leaves(row(), ThreadIntent.Snooze, MailView.Inbox, until = Instant.parse("2026-12-05T08:00:00Z")))
        assertTrue(leaves(row(labels = listOf(work)), ThreadIntent.Unlabel, MailView.Label(work), labelId = work.id))
        assertFalse(leaves(row(labels = listOf(work)), ThreadIntent.Unlabel, MailView.Label(work), labelId = home.id))
        assertTrue(leaves(row(labels = listOf(work)), ThreadIntent.Trash, MailView.Label(work)))
        assertTrue(leaves(row(folder = MailFolder.Spam), ThreadIntent.Inbox, MailView.Folder(MailFolder.Spam)))
    }

    @Test fun aDeleteLeavesEverythingAndASearchEverywhereNothing() {
        assertTrue(leaves(row(folder = MailFolder.Trash), ThreadIntent.Delete, MailView.Folder(MailFolder.Trash), query = "in:anywhere"))
        assertFalse(leaves(row(), ThreadIntent.Archive, MailView.Inbox, query = "from:ada in:Anywhere"))
        assertTrue(leaves(row(), ThreadIntent.Archive, MailView.Inbox, query = "from:ada"))
    }

    @Test fun theWordsSayWhatWasDone() {
        assertEquals("Conversation archived", MailIntentWords.done(ThreadIntent.Archive, 1))
        assertEquals("3 conversations moved to Trash", MailIntentWords.done(ThreadIntent.Trash, 3))
        assertEquals("Conversation changed", MailIntentWords.done(ThreadIntent("pin"), 1))
    }

    @Test fun aSelectionSharesWhatEveryRowHas() {
        val facts =
            MailThreadFacts.of(
                listOf(row("a", starred = true, unread = false, labels = listOf(work, home)), row("b", starred = false, labels = listOf(work))),
                fallback = MailFolder.Inbox,
            )
        assertEquals(listOf("a", "b"), facts.ids)
        assertFalse(facts.starred)
        assertTrue(facts.unread)
        assertEquals(setOf(work.id), facts.labelIds)
        assertEquals(MailFolder.Inbox, facts.folder)
        val mixed = MailThreadFacts.of(listOf(row("a", folder = MailFolder.Spam), row("b", folder = MailFolder.Trash)), MailFolder.Archive)
        assertEquals(MailFolder.Archive, mixed.folder)
        assertFalse(MailThreadFacts.of(emptyList(), MailFolder.Inbox).starred)
    }

    @Test fun theViewsKnowWhatTheyList() {
        assertTrue(MailView.Folder(MailFolder.Drafts).listsDrafts)
        assertTrue(MailView.Folder(MailFolder.Spam).canEmpty)
        assertFalse(MailView.Inbox.canEmpty)
        assertEquals("All mail", MailView.Folder(MailFolder.Archive).title)
        assertEquals("Work", MailView.Label(work).title)
        assertEquals("12 unread", folderDetail(MailFolder.Inbox, software.rivi.workspace.kit.models.FolderCounts(inboxUnread = 12)))
        assertNull(folderDetail(MailFolder.Sent, software.rivi.workspace.kit.models.FolderCounts(inboxUnread = 12)))
        assertEquals("Ada Lovelace", firstPerson("Ada Lovelace, Bob"))
    }

    @Test fun snoozePresetsFollowTheReadersClock() {
        val zone = ZoneId.of("Europe/Amsterdam")
        // Wednesday 2 December 2026, 10:00 in Amsterdam.
        val wednesday = Instant.parse("2026-12-02T09:00:00Z")
        val presets = MailSnooze.presets(wednesday, zone).associate { it.id to it.at.atZone(zone).toLocalDateTime().toString() }
        assertEquals("2026-12-02T18:00", presets["later"])
        assertEquals("2026-12-03T08:00", presets["tomorrow"])
        assertEquals("2026-12-05T08:00", presets["weekend"])
        assertEquals("2026-12-07T08:00", presets["week"])

        // Late on Saturday: no later today, the weekend is the next one.
        val saturdayNight = Instant.parse("2026-12-05T21:30:00Z")
        val late = MailSnooze.presets(saturdayNight, zone).associate { it.id to it.at.atZone(zone).toLocalDateTime().toString() }
        assertNull(late["later"])
        assertEquals("2026-12-12T08:00", late["weekend"])
        assertEquals("2026-12-07T08:00", late["week"])

        // Near the evening: three hours on.
        val afternoon = Instant.parse("2026-12-02T16:00:00Z")
        assertEquals("2026-12-02T20:00", MailSnooze.presets(afternoon, zone).first().at.atZone(zone).toLocalDateTime().toString())
    }

    @Test fun snoozeLabelsReadAsTheRowShowsThem() {
        val zone = ZoneId.of("UTC")
        val now = Instant.parse("2026-12-02T09:00:00Z")
        fun label(at: String) = MailSnooze.label(Instant.parse(at), now, zone, Locale.US) { _, _ -> "MMM d" }
        assertTrue(label("2026-12-02T18:00:00Z").startsWith("Today, 6:00"))
        assertTrue(label("2026-12-03T08:00:00Z").startsWith("Tomorrow, "))
        assertTrue(label("2026-12-05T08:00:00Z").startsWith("Sat, "))
        assertTrue(label("2026-12-20T08:00:00Z").startsWith("Dec 20, "))
    }

    @Test fun aComposerRequestSurvivesAsWords() {
        val sources = listOf(ComposeSource.Blank, ComposeSource.Draft("dr_1"), ComposeSource.Reply("msg:1", ReplyMode.All), ComposeSource.To("ada@acme.com"))
        sources.forEach { assertEquals(it, MailComposeRequest.decode(MailComposeRequest.encode(it))) }
        assertEquals(ComposeSource.Blank, MailComposeRequest.decode("reply:sideways:msg"))
    }

    @Test fun recipientsTakeTheContactInPlaceOfWhatIsTyped() {
        val ada = Address("ada@acme.com", "Ada Lovelace")
        assertEquals("ad", MailRecipients.term("bob@acme.com, ad"))
        assertEquals("Ada Lovelace <ada@acme.com>, ", MailRecipients.insert("ad", ada))
        assertEquals("bob@acme.com, Ada Lovelace <ada@acme.com>, ", MailRecipients.insert("bob@acme.com,  ad", ada))
    }

    @Test fun theDocumentAndItsLinksStayWhereTheyBelong() {
        val server = URI("https://workspace.acme.com")
        assertTrue(MailDocuments.sameOrigin(URI("https://workspace.acme.com:443/api/v1/mail/messages/m/document"), server))
        assertFalse(MailDocuments.sameOrigin(URI("https://evil.example/api/v1"), server))
        assertFalse(MailDocuments.sameOrigin(URI("http://workspace.acme.com/api/v1"), server))
        assertFalse(MailDocuments.sameOrigin(URI("https://workspace.acme.com:8443/api/v1"), server))
        assertEquals("ada+news@acme.com", MailDocuments.mailtoAddress("mailto:ada+news@acme.com?subject=Hi"))
        assertEquals("bob@acme.com", MailDocuments.mailtoAddress("MAILTO:bob%40acme.com"))
        assertNull(MailDocuments.mailtoAddress("https://acme.com"))
        assertEquals("a-b.pdf", MailAttachments.safeName("a/b.pdf"))
        assertEquals("attachment", MailAttachments.safeName(".."))
    }
}
