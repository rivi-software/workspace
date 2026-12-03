package software.rivi.workspace

import java.time.Instant
import java.time.ZoneOffset
import java.util.Locale
import kotlinx.coroutines.CancellationException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.fail
import org.junit.Test
import software.rivi.workspace.design.components.Avatars
import software.rivi.workspace.design.components.LoadState
import software.rivi.workspace.design.components.RelativeDates
import software.rivi.workspace.design.components.begin
import software.rivi.workspace.design.components.fail
import software.rivi.workspace.design.components.finish
import software.rivi.workspace.features.notifications.StoredReminder
import software.rivi.workspace.kit.api.ApiError
import software.rivi.workspace.kit.models.DayKey
import software.rivi.workspace.kit.notifications.NotificationRoute
import software.rivi.workspace.kit.notifications.PlannedReminder

class LoadStateTest {
    @Test fun keepsWhatIsShownThroughAReloadAndAFailure() {
        var state: LoadState<List<Int>> = LoadState.Idle
        state = state.begin()
        assertEquals(LoadState.Loading, state)
        state = state.finish(listOf(1, 2))
        state = state.begin()
        assertEquals(listOf(1, 2), state.value)
        state = state.fail(ApiError.Server(500, "The workspace is down."))
        assertEquals(LoadState.Failed("The workspace is down.", listOf(1, 2)), state)
    }

    @Test fun aCancelledLoadChangesNothingAndEndsTheCoroutine() {
        val state: LoadState<Int> = LoadState.Loaded(1)
        try {
            state.fail(CancellationException("gone"))
            fail("The cancellation goes on up")
        } catch (_: CancellationException) {
            assertSame(1, state.value)
        }
    }
}

class RelativeDatesTest {
    private val zone = ZoneOffset.UTC
    private val now = Instant.parse("2026-12-03T15:00:00Z")
    private val skeleton = { pattern: String, _: Locale -> if (pattern == "MMMd") "MMM d" else "MMM d, y" }

    private fun label(at: String) = RelativeDates.label(Instant.parse(at), now, zone, Locale.US, skeleton)

    @Test fun showsAMomentAsAMailListDoes() {
        assertEquals("Now", label("2026-12-03T14:59:30Z"))
        assertEquals("9:41 AM", label("2026-12-03T09:41:00Z").replace('\u202F', ' '))
        assertEquals("Mon", label("2026-11-30T10:00:00Z"))
        assertEquals("Nov 2", label("2026-11-02T10:00:00Z"))
        assertEquals("Dec 24, 2025", label("2025-12-24T10:00:00Z"))
    }
}

class AvatarsTest {
    @Test fun takesTheFirstLettersOfTwoWords() {
        assertEquals("AL", Avatars.initials("Ada Lovelace"))
        assertEquals("AB", Avatars.initials("ada  byron king"))
        assertEquals("?", Avatars.initials("  "))
        assertEquals(Avatars.hue("Ada Lovelace"), Avatars.hue("Ada Lovelace"))
    }
}

class StoredReminderTest {
    @Test fun keepsAReminderWithItsRoute() {
        val route = NotificationRoute.Event("evt_1", DayKey("2026-12-04"), Instant.parse("2026-12-04T09:00:00Z"))
        val planned = PlannedReminder("reminder.event.1", Instant.parse("2026-12-04T08:50:00Z"), "Standup", "Room 2", "In 10 minutes, at 9:00 AM", "calendar", route)
        val stored = StoredReminder.of(planned)
        val back = StoredReminder.decode(StoredReminder.encode(listOf(stored))).single()
        assertEquals(stored, back)
        assertEquals(route, NotificationRoute.from(back.route))
        assertEquals(emptyList<StoredReminder>(), StoredReminder.decode("not json"))
        assertNull(NotificationRoute.from(emptyMap()))
    }
}
