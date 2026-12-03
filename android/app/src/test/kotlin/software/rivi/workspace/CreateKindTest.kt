package software.rivi.workspace

import org.junit.Assert.assertEquals
import org.junit.Test
import software.rivi.workspace.app.AppTab
import software.rivi.workspace.app.CreateCenter
import software.rivi.workspace.app.CreateKind
import software.rivi.workspace.app.CreateKind.Event
import software.rivi.workspace.app.CreateKind.Files
import software.rivi.workspace.app.CreateKind.Folder
import software.rivi.workspace.app.CreateKind.Message
import software.rivi.workspace.app.CreateKind.Photos
import software.rivi.workspace.app.CreateKind.Task
import software.rivi.workspace.app.CreateRequest
import software.rivi.workspace.kit.models.DayKey

class CreateKindTest {
    @Test fun aTapMakesTheShownTabsThing() {
        assertEquals(Message, CreateKind.primary(AppTab.Mail))
        assertEquals(Files, CreateKind.primary(AppTab.Drive))
        assertEquals(Event, CreateKind.primary(AppTab.Calendar))
        assertEquals(Task, CreateKind.primary(AppTab.Tasks))
    }

    @Test fun theMenuStartsWithTheShownTabsSectionItsPrimaryFirst() {
        assertEquals(listOf(listOf(Message), listOf(Event, Task), listOf(Folder, Photos, Files)), CreateKind.sections(AppTab.Mail))
        assertEquals(listOf(listOf(Files, Folder, Photos), listOf(Message), listOf(Event, Task)), CreateKind.sections(AppTab.Drive))
        assertEquals(listOf(listOf(Event, Task), listOf(Message), listOf(Folder, Photos, Files)), CreateKind.sections(AppTab.Calendar))
        assertEquals(listOf(listOf(Task, Event), listOf(Message), listOf(Folder, Photos, Files)), CreateKind.sections(AppTab.Tasks))
        for (tab in AppTab.entries) assertEquals(CreateKind.entries.toSet(), CreateKind.sections(tab).flatten().toSet())
    }

    @Test fun aRequestLandsWhereItsTabSaysOnlyFromThatTab() {
        val center = CreateCenter().apply {
            driveFolderId = "nod_1"
            calendarDay = DayKey("2026-12-24")
        }
        center.create(Folder, AppTab.Drive)
        assertEquals(CreateRequest(Folder, driveFolderId = "nod_1"), center.request)
        center.create(Files, AppTab.Mail)
        assertEquals(CreateRequest(Files, driveFolderId = ""), center.request)
        center.create(Event, AppTab.Calendar)
        assertEquals(CreateRequest(Event, day = DayKey("2026-12-24")), center.request)
        center.create(Event, AppTab.Tasks)
        assertEquals(CreateRequest(Event), center.request)
        center.driveFolderId = null
        center.create(Photos, AppTab.Drive)
        assertEquals("A listing that takes nothing sends uploads to My Drive", "", center.request?.driveFolderId)
    }
}
