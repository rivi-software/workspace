package software.rivi.workspace.kit

import java.time.Instant
import java.time.ZoneId
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import software.rivi.workspace.kit.models.AssistantTool
import software.rivi.workspace.kit.models.AttendeeStatus
import software.rivi.workspace.kit.models.CalendarData
import software.rivi.workspace.kit.models.ComposeData
import software.rivi.workspace.kit.models.ComposeMode
import software.rivi.workspace.kit.models.ConversationDetail
import software.rivi.workspace.kit.models.ConversationList
import software.rivi.workspace.kit.models.DayKey
import software.rivi.workspace.kit.models.DeliveryStatus
import software.rivi.workspace.kit.models.Direction
import software.rivi.workspace.kit.models.DriveListing
import software.rivi.workspace.kit.models.DrivePreview
import software.rivi.workspace.kit.models.DriveRole
import software.rivi.workspace.kit.models.DriveView
import software.rivi.workspace.kit.models.EventOccurrence
import software.rivi.workspace.kit.models.EventRepeat
import software.rivi.workspace.kit.models.IssueState
import software.rivi.workspace.kit.models.Iso8601
import software.rivi.workspace.kit.models.LabelColor
import software.rivi.workspace.kit.models.MailFolder
import software.rivi.workspace.kit.models.Me
import software.rivi.workspace.kit.models.MessageRole
import software.rivi.workspace.kit.models.NodeDetails
import software.rivi.workspace.kit.models.Part
import software.rivi.workspace.kit.models.Role
import software.rivi.workspace.kit.models.TaskPriority
import software.rivi.workspace.kit.models.TaskStatus
import software.rivi.workspace.kit.models.TasksData
import software.rivi.workspace.kit.models.ThreadDetail
import software.rivi.workspace.kit.models.ThreadList
import software.rivi.workspace.kit.models.WorkspaceJson
import software.rivi.workspace.kit.models.get
import software.rivi.workspace.kit.models.stringValue

class DecodingTests {
    private inline fun <reified T> decode(json: String): T = WorkspaceJson.decodeFromString(json)

    @Test fun me() {
        val me = decode<Me>(Samples.me)
        assertEquals(Role.Admin, me.user.role)
        assertEquals(3, me.counts.inboxUnread)
        assertEquals(2, me.counts.labels["lb_1"])
        assertEquals(LabelColor.Teal, me.labels[0].color)
        assertEquals(LabelColor("magenta"), me.labels[1].color)
        assertEquals("magenta", me.labels[1].color.raw)
        assertFalse(me.labels[1].color.isKnown)
        assertEquals(123_456_789L, me.driveUsed)
        assertEquals(listOf("Help desk"), me.mailboxes.map { it.name })
        assertEquals(4, me.mailboxes.first().counts.inboxUnread)
        assertTrue(me.github.connected)
        assertTrue(me.assistant.enabled)
        assertEquals("bob@rivi.software", me.colleagues.first().email)
    }

    @Test fun threadList() {
        val list = decode<ThreadList>(Samples.threadList)
        assertEquals(MailFolder.Inbox, list.folder)
        assertNull(list.label)
        val row = list.threads.first()
        assertEquals(Iso8601.date("2026-11-06T09:30:00Z"), row.lastMessageAt)
        assertNull(row.snoozedUntil)
        assertEquals("Finance", row.labels.first().name)
    }

    @Test fun threadDetailWithUnknownFolderAndBothDateForms() {
        val detail = decode<ThreadDetail>(Samples.threadDetail)
        assertEquals(MailFolder("outbox"), detail.thread.folder)
        assertFalse(detail.thread.folder.isKnown)
        assertNull(detail.thread.participants[1].name)
        assertEquals("ada@rivi.software", detail.thread.participants[1].displayName)
        assertEquals(detail.messages[0].date, detail.thread.lastMessageAt)
        val message = detail.messages[0]
        assertEquals(Direction.Inbound, message.direction)
        assertEquals(DeliveryStatus.Received, message.deliveryStatus)
        assertEquals("/api/files/at_1?sig=abc", message.attachments[0].url)
        assertNull(message.pgp)
        assertFalse(message.loadImages)
    }

    @Test fun drive() {
        val listing = decode<DriveListing>(Samples.drive)
        assertEquals(DriveView.Mine, listing.view)
        assertNull(listing.folder)
        assertTrue(listing.rows[0].isFolder)
        assertEquals(DriveRole.Editor, listing.rows[1].role)
        assertEquals("dn_1", listing.rows[1].parentId)
        val details = decode<NodeDetails>(Samples.node)
        assertEquals(DrivePreview.Pdf, details.preview)
        assertNull(details.shares[0].person)
        assertEquals("Ada", details.shares[1].person?.name)
    }

    @Test fun calendarOccurrences() {
        val data = decode<CalendarData>(Samples.calendar)
        assertEquals(DayKey("2026-11-02"), data.from)
        val occurrence = data.events.first()
        assertEquals("ev_1:2026-11-03", occurrence.key)
        assertEquals(EventRepeat.Weekly, occurrence.event.repeat)
        assertEquals(AttendeeStatus.Accepted, occurrence.event.attendees[0].status)
        assertNull(occurrence.event.myStatus)
        assertEquals(occurrence.event.startsAt, occurrence.start)
        val encoded = WorkspaceJson.encodeToString(EventOccurrence.serializer(), occurrence)
        assertEquals(occurrence, WorkspaceJson.decodeFromString(EventOccurrence.serializer(), encoded))
    }

    @Test fun tasks() {
        val data = decode<TasksData>(Samples.tasks)
        assertEquals(TaskStatus.Open, data.view)
        assertEquals(TaskPriority.High, data.tasks[0].priority)
        assertEquals(DayKey("2026-11-07"), data.tasks[0].dueOn)
        assertNull(data.tasks[0].github)
        assertEquals("acme/app", data.tasks[1].github?.repo)
        assertEquals(IssueState.Open, data.tasks[1].github?.state)
        assertTrue(data.github.connected)
        assertEquals("acme/app#14", data.github.issues?.first()?.id)
        assertEquals(listOf("bug"), data.github.issues?.first()?.labels)
    }

    @Test fun assistantParts() {
        val detail = decode<ConversationDetail>(Samples.conversation)
        assertEquals(MessageRole.User, detail.messages[0].role)
        assertEquals("Find the invoice", detail.messages[0].text)
        val parts = detail.messages[1].parts
        assertEquals(Part.StepStart, parts[0])
        val step = (parts[1] as Part.Tool).step
        assertEquals(AssistantTool.SearchMail, step.tool)
        assertEquals("Searched mail", step.tool.stepLabel)
        assertEquals("invoice", step.input?.get("query")?.stringValue)
        assertEquals(JsonPrimitive(3), step.output?.get("count"))
        assertEquals(Part.Other("reasoning"), parts[3])
        assertEquals("Worked on it", AssistantTool("summon_cat").stepLabel)
        assertEquals("Organized mail", AssistantTool.OrganizeMail.stepLabel)
        val list = decode<ConversationList>("""{"conversations":[],"suggestions":["Hi"]}""")
        assertEquals(listOf("Hi"), list.suggestions)
        // A stored part writes back as it came.
        val again = WorkspaceJson.decodeFromString<ConversationDetail>(WorkspaceJson.encodeToString(ConversationDetail.serializer(), detail))
        assertEquals(detail, again)
    }

    @Test fun compose() {
        val compose = decode<ComposeData>(Samples.compose)
        assertEquals(ComposeMode.Reply, compose.prefill.mode)
        assertEquals("Ada Lovelace <ada@rivi.software>", compose.froms[0].typed)
        assertNull(compose.pgp)
        assertFalse(compose.prefill.pgpSign)
    }

    @Test fun dayKey() {
        val day = DayKey("2026-11-07")
        val zone = ZoneId.of("Europe/Amsterdam")
        val midnight = checkNotNull(day.date(zone))
        assertEquals(day, DayKey.of(midnight, zone))
        assertEquals(DayKey("2026-11-06"), DayKey.of(midnight.minusSeconds(60), zone))
        assertNull(DayKey("x").date())
        assertTrue(DayKey("2026-01-02") < DayKey("2026-01-10"))
    }

    @Test fun datesInEitherForm() {
        val withFraction = Iso8601.date("2026-11-06T09:30:00.000Z")
        val without = Iso8601.date("2026-11-06T09:30:00Z")
        assertNotNull(withFraction)
        assertEquals(withFraction, without)
        assertEquals(withFraction, Iso8601.date("2026-11-06T10:30:00+01:00"))
        assertEquals(withFraction, Iso8601.date("2026-11-06T10:30:00.000+0100"))
        assertNull(Iso8601.date("not a date"))
        assertEquals("1970-01-01T00:00:00.000Z", Iso8601.string(Instant.EPOCH))
    }

    @Test fun aMomentThatIsNoneFailsTheDecode() {
        val broken = Samples.threadList.replace("2026-11-06T09:30:00.000Z", "yesterday")
        assertTrue(runCatching { decode<ThreadList>(broken) }.isFailure)
    }
}
