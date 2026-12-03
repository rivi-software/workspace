package software.rivi.workspace.kit

import java.time.Instant
import java.time.ZoneId
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import software.rivi.workspace.kit.models.AttendeeStatus
import software.rivi.workspace.kit.models.DayKey
import software.rivi.workspace.kit.models.EventOccurrence
import software.rivi.workspace.kit.models.EventRepeat
import software.rivi.workspace.kit.models.EventView
import software.rivi.workspace.kit.models.Person
import software.rivi.workspace.kit.models.TaskPriority
import software.rivi.workspace.kit.models.TaskRow
import software.rivi.workspace.kit.models.TaskStatus
import software.rivi.workspace.kit.notifications.NotificationRoute
import software.rivi.workspace.kit.notifications.ReminderPlan
import software.rivi.workspace.kit.notifications.ReminderSettings

class NotificationRouteTests {
    @Test fun readsTheNewMailPushTheWorkerSends() {
        val info: Map<Any, Any> = mapOf("kind" to "mail", "threadId" to "th_1", "aps" to mapOf("badge" to 2))
        assertEquals(NotificationRoute.Mail("th_1"), NotificationRoute.fromAny(info))
    }

    @Test fun roundTripsTheRemindersRoutes() {
        val routes =
            listOf(
                NotificationRoute.Event("ev_1", DayKey("2026-11-09"), Instant.parse("2026-11-09T09:00:00Z")),
                NotificationRoute.Event("ev_2", DayKey("2026-11-10"), null),
                NotificationRoute.Tasks(DayKey("2026-11-09")),
            )
        assertEquals(routes, routes.map { NotificationRoute.from(it.userInfo) })
        assertEquals("2026-11-09T09:00:00Z", routes[0].userInfo["start"])
    }

    @Test fun ignoresAKindItDoesNotKnow() {
        assertNull(NotificationRoute.from(mapOf("kind" to "drive", "nodeId" to "dn_1")))
        assertNull(NotificationRoute.from(mapOf("kind" to "mail")))
    }
}

class ReminderPlanTests {
    private val zone = ZoneId.of("Europe/Amsterdam")
    private val locale = Locale.UK

    private fun at(iso: String): Instant = Instant.parse(iso)

    private fun occurrence(
        id: String,
        title: String = "Standup",
        start: String,
        allDay: Boolean = false,
        status: AttendeeStatus? = null,
        location: String = "",
    ): EventOccurrence {
        val begins = at(start)
        val event =
            EventView(
                id = id, owner = Person("u_1", "Ada"), mine = true, title = title, description = "", location = location,
                startsAt = begins, endsAt = begins.plusSeconds(if (allDay) 86_400 else 900), allDay = allDay,
                timeZone = "Europe/Amsterdam", repeat = EventRepeat.None, repeatUntil = null, attendees = emptyList(),
                myStatus = status, updatedAt = begins,
            )
        return EventOccurrence(event, "$id:$start", begins, event.endsAt)
    }

    private fun task(title: String, due: String?, done: Boolean = false): TaskRow =
        TaskRow(
            id = "tk_$title", title = title, notes = "", status = if (done) TaskStatus.Done else TaskStatus.Open,
            priority = TaskPriority.Normal, dueOn = due?.let(::DayKey), completedAt = null, github = null,
            updatedAt = at("2026-11-01T00:00:00Z"), createdAt = at("2026-11-01T00:00:00Z"),
        )

    @Test fun remindsBeforeATimedEventInTheReadersZone() {
        val plan =
            ReminderPlan.plan(
                events = listOf(occurrence("ev_1", start = "2026-11-09T09:00:00Z", location = "Room 4")),
                tasks = emptyList(),
                settings = ReminderSettings(events = true, eventLeadMinutes = 15),
                now = at("2026-11-06T12:00:00Z"),
                zone = zone,
                locale = locale,
            )
        val reminder = plan.first()
        assertEquals(at("2026-11-09T08:45:00Z"), reminder.fireAt)
        assertEquals(listOf("Standup", "Room 4", "In 15 minutes, at 10:00"), listOf(reminder.title, reminder.subtitle, reminder.body))
        assertEquals(NotificationRoute.Event("ev_1", DayKey("2026-11-09"), at("2026-11-09T09:00:00Z")), reminder.route)
    }

    @Test fun remindsOfAnAllDayEventOnItsMorningAndSkipsADeclinedOne() {
        val plan =
            ReminderPlan.plan(
                events =
                    listOf(
                        occurrence("ev_day", title = "Offsite", start = "2026-11-10T00:00:00Z", allDay = true),
                        occurrence("ev_no", start = "2026-11-09T09:00:00Z", status = AttendeeStatus.Declined),
                    ),
                tasks = emptyList(),
                settings = ReminderSettings(events = true, morningHour = 7, morningMinute = 30),
                now = at("2026-11-06T12:00:00Z"),
                zone = zone,
                locale = locale,
            )
        assertEquals(listOf("Offsite"), plan.map { it.title })
        assertEquals(at("2026-11-10T06:30:00Z"), plan.first().fireAt)
        assertEquals("All day today", plan.first().body)
    }

    @Test fun gathersEachMorningsOpenTasksAndLeavesOutThePast() {
        val tasks =
            listOf(
                task("Send the invoice", "2026-11-07"),
                task("Call Ada", "2026-11-07"),
                task("Done already", "2026-11-07", done = true),
                task("Yesterday", "2026-11-05"),
                task("Someday", null),
                task("Ship it", "2026-11-06"),
            )
        // 09:30 in Amsterdam: this morning's 08:00 has passed.
        val plan =
            ReminderPlan.plan(emptyList(), tasks, ReminderSettings(tasks = true), at("2026-11-06T08:30:00Z"), zone, locale)
        assertEquals(listOf("reminder.tasks.2026-11-07"), plan.map { it.id })
        assertEquals(listOf("2 tasks due today", "Call Ada, Send the invoice"), listOf(plan.first().title, plan.first().body))
        assertEquals(at("2026-11-07T07:00:00Z"), plan.first().fireAt)
    }

    @Test fun plansNothingTheSettingsLeaveOffAndAtMostTheLimit() {
        val events =
            (0 until 80).map { index ->
                occurrence("ev_$index", start = "2026-11-07T%02d:0%d:00Z".format(index % 24, index / 24))
            }
        val now = at("2026-11-06T12:00:00Z")
        val off = ReminderPlan.plan(events, emptyList(), ReminderSettings(), now, zone, locale)
        val on = ReminderPlan.plan(events, emptyList(), ReminderSettings(events = true, eventLeadMinutes = 0), now, zone, locale)
        assertTrue(off.isEmpty())
        assertEquals(ReminderPlan.LIMIT, on.size)
        assertEquals(on.map { it.fireAt }.sorted(), on.map { it.fireAt })
        // The JVM's en-GB short time is two-digit hours; Apple's reads it as "1:00".
        assertEquals("Starting now, at 01:00", on.first().body)
    }

    @Test fun saysTheLeadInWords() {
        assertEquals(
            listOf("0 minutes", "5 minutes", "10 minutes", "15 minutes", "30 minutes", "1 hour"),
            ReminderSettings.leads.map(ReminderSettings::leadWords),
        )
    }
}
