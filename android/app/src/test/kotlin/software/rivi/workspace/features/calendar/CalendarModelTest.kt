package software.rivi.workspace.features.calendar

import androidx.lifecycle.SavedStateHandle
import java.time.DayOfWeek
import java.time.ZoneId
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import software.rivi.workspace.StubTransport
import software.rivi.workspace.design.components.LoadState
import software.rivi.workspace.kit.models.DayKey

class CalendarModelTest {
    private val zone = ZoneId.of("Europe/Amsterdam")

    private fun model(day: String = "2026-11-03") =
        CalendarModel(SavedStateHandle(mapOf("day" to day)), zone, DayOfWeek.MONDAY)

    @Test fun loadsTheShownMonthAndPlacesItsEvents() =
        runTest {
            val transport =
                StubTransport { request ->
                    StubTransport.Answer(body = PlannerSamples.month("2026-10-31", "2026-12-02", events = PlannerSamples.STANDUP_JSON))
                }
            val model = model()
            model.load(PlannerSamples.client(transport))
            assertEquals("from=2026-10-31&to=2026-12-02", transport.requests.single().url.rawQuery)
            assertTrue(model.month is LoadState.Loaded)
            assertEquals(listOf("Standup"), model.selectedItems.timed.map { it.event.title })
            assertEquals("ev_1", model.occurrence("ev_1", DayKey("2026-11-03"), null)?.event?.id)
            assertTrue(model.hasMonth(DayKey("2026-11-20")))
        }

    @Test fun movesTheSelectionWithTheMonthAndKeepsWhatWasRead() =
        runTest {
            val transport = StubTransport { StubTransport.Answer(body = PlannerSamples.month("2026-10-31", "2026-12-02")) }
            val client = PlannerSamples.client(transport)
            val model = model()
            model.load(client)
            model.moveMonth(1)
            assertEquals(PlannerMonth(2026, 12), model.shownMonth)
            val december = PlannerMonth(2026, 12)
            val expected = if (december == PlannerMonth.current(zone)) PlannerDay.today(zone) else december.firstDay
            assertEquals("Today in this month, else its first day", expected, model.selectedDay)
            assertEquals(LoadState.Idle, model.month)
            model.moveMonth(-1)
            assertTrue("A month read before shows at once", model.month is LoadState.Loaded)
            model.select(DayKey("2027-01-15"))
            assertEquals(PlannerMonth(2027, 1), model.shownMonth)
        }

    @Test fun readsTheMonthsAWeekReachesInto() =
        runTest {
            val transport = StubTransport { StubTransport.Answer(body = PlannerSamples.month("2026-11-30", "2027-01-02")) }
            val model = model(day = "2026-11-30")
            model.changeMode(CalendarModel.Mode.Week)
            model.loadWeekNeighbors(PlannerSamples.client(transport))
            assertEquals("The week of Nov 30 reaches into December", "from=2026-11-30&to=2027-01-02", transport.requests.single().url.rawQuery)
            assertTrue(model.hasMonth(DayKey("2026-12-06")))
        }

    @Test fun keepsTheServersWordsWhenAMonthFails() =
        runTest {
            val transport = StubTransport { StubTransport.Answer(status = 500, body = """{"ok":false,"error":"The calendar is down."}""") }
            val model = model()
            model.load(PlannerSamples.client(transport))
            assertEquals(LoadState.Failed<Any>("The calendar is down.", null), model.month)
        }

    @Test fun saysWhyATaskStayedOpen() =
        runTest {
            val transport =
                StubTransport { request ->
                    if (request.url.path.endsWith("/done")) {
                        StubTransport.Answer(status = 502, body = """{"ok":false,"error":"GitHub refused to close the issue."}""")
                    } else {
                        StubTransport.Answer(body = PlannerSamples.month("2026-10-31", "2026-12-02"))
                    }
                }
            val model = model()
            model.setTaskDone(PlannerSamples.client(transport), PlannerSamples.task("tk_1", "Ship", "2026-11-03"), done = true)
            assertEquals("GitHub refused to close the issue.", model.actionError)
            assertEquals("""{"done":true}""", transport.requests.single().body?.decodeToString())
        }

    @Test fun keepsTheSelectedDayAndModeForTheNextProcess() {
        val saved = SavedStateHandle()
        val model = CalendarModel(saved, zone, DayOfWeek.MONDAY)
        model.select(DayKey("2026-12-24"))
        model.changeMode(CalendarModel.Mode.Week)
        val again = CalendarModel(saved, zone, DayOfWeek.MONDAY)
        assertEquals(DayKey("2026-12-24"), again.selectedDay)
        assertEquals(PlannerMonth(2026, 12), again.shownMonth)
        assertEquals(CalendarModel.Mode.Week, again.mode)
        assertNull(again.actionError)
    }
}
