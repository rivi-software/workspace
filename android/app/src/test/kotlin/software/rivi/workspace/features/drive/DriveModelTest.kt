package software.rivi.workspace.features.drive

import androidx.lifecycle.SavedStateHandle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import software.rivi.workspace.StubTransport
import software.rivi.workspace.app.ChangeSignal
import software.rivi.workspace.design.components.LoadState
import software.rivi.workspace.kit.models.DriveSort
import software.rivi.workspace.kit.models.DriveView
import software.rivi.workspace.kit.models.SortDirection

class DriveModelTest {
    private val rows = DriveSamples.listing(DriveSamples.row("dn_1", "Contracts", "folder"), DriveSamples.row("dn_2"))

    @Test fun loadsTheRootViewAFolderOrASearch() =
        runTest {
            val transport = StubTransport { StubTransport.Answer(body = rows) }
            val client = DriveSamples.client(transport)
            val root = DriveModel(null, SavedStateHandle())
            root.select(DriveView.Recent)
            root.load(client)
            assertEquals("view=recent", transport.requests.last().url.rawQuery)
            assertEquals(2, root.listing.value?.rows?.size)
            assertEquals(DriveSort.Updated, root.effectiveSort)
            assertEquals(SortDirection.Desc, root.effectiveDirection)

            val folder = DriveModel("dn_1", SavedStateHandle())
            folder.choose(DriveSort.Size)
            folder.choose(SortDirection.Asc)
            folder.load(client)
            assertEquals("folder=dn_1&sort=size&dir=asc", transport.requests.last().url.rawQuery)
            assertEquals("dn_1", folder.writeFolderId)

            root.query = "  plan "
            assertTrue(root.submitSearch())
            assertTrue(root.listing is LoadState.Loading)
            root.load(client)
            assertEquals("q=plan", transport.requests.last().url.rawQuery)
            assertEquals(DriveSort.Name, root.effectiveSort)
            assertFalse(root.submitSearch())
            assertTrue(root.clearSearch())
            assertEquals("", root.query)
            assertFalse(root.clearSearch())
        }

    @Test fun keepsTheViewSortAndSearchForAProcessComingBack() {
        val saved = SavedStateHandle()
        val first = DriveModel(null, saved)
        first.select(DriveView.Trash)
        first.choose(DriveSort.Size)
        first.query = "invoice"
        first.submitSearch()
        val again = DriveModel(null, saved)
        assertEquals(DriveView.Trash, again.view)
        assertEquals(DriveSort.Size, again.sort)
        assertEquals("invoice", again.searched)
        assertEquals("invoice", again.query)
    }

    @Test fun addsOnlyWhereThePersonMayWrite() =
        runTest {
            val model = DriveModel(null, SavedStateHandle())
            assertNull(model.createFolderId)
            model.load(DriveSamples.client(StubTransport { StubTransport.Answer(body = rows) }))
            assertEquals("", model.createFolderId)
            model.select(DriveView.Shared)
            model.load(DriveSamples.client(StubTransport { StubTransport.Answer(body = DriveSamples.listing(view = "shared", canWrite = false)) }))
            assertNull(model.createFolderId)
            assertTrue(model.showsOwner)
        }

    @Test fun picksSeveralAndActsOnThemAtOnce() =
        runTest {
            val transport =
                StubTransport { request ->
                    when (request.url.path) {
                        "/api/v1/drive/nodes/trash" -> StubTransport.Answer(body = """{"ok":true,"count":2}""")
                        else -> StubTransport.Answer(body = rows)
                    }
                }
            val client = DriveSamples.client(transport)
            val model = DriveModel(null, SavedStateHandle())
            model.load(client)
            model.toggle("dn_1")
            assertTrue(model.isSelecting)
            model.selectAll()
            assertEquals(setOf("dn_1", "dn_2"), model.selection)
            val before = ChangeSignal.drive.version
            model.trash(model.selection.toList(), client)
            assertEquals("""{"ids":["dn_1","dn_2"]}""", transport.requests.last().body?.decodeToString())
            assertTrue(model.selection.isEmpty())
            assertEquals(before + 1, ChangeSignal.drive.version)
            assertEquals(listOf("dn_1", "dn_2"), model.notice?.restoreIds)
            assertEquals("2 items moved to the trash", model.notice?.message)
        }

    @Test fun showsTheServersWordsWhenAChangeFails() =
        runTest {
            val transport =
                StubTransport { request ->
                    if (request.url.path.endsWith("/rename")) {
                        StubTransport.Answer(status = 409, body = """{"ok":false,"error":"A file with that name is already here."}""")
                    } else {
                        StubTransport.Answer(body = rows)
                    }
                }
            val client = DriveSamples.client(transport)
            val model = DriveModel(null, SavedStateHandle())
            model.load(client)
            val row = checkNotNull(model.listing.value).rows.last()
            model.toggle(row.id)
            model.rename(row, "plan 2.pdf", client)
            assertEquals("A file with that name is already here.", model.actionError)
            assertEquals(setOf(row.id), model.selection)
        }

    @Test fun dropsFromTheSelectionWhatLeftTheListing() =
        runTest {
            var answer = rows
            val client = DriveSamples.client(StubTransport { StubTransport.Answer(body = answer) })
            val model = DriveModel(null, SavedStateHandle())
            model.load(client)
            model.selectAll()
            answer = DriveSamples.listing(DriveSamples.row("dn_2"))
            model.load(client)
            assertEquals(setOf("dn_2"), model.selection)
        }

    @Test fun keepsWhatWasShownWhenAReloadFails() =
        runTest {
            var fail = false
            val client =
                DriveSamples.client(
                    StubTransport { if (fail) StubTransport.Answer(status = 500, body = """{"error":"Down for a moment."}""") else StubTransport.Answer(body = rows) },
                )
            val model = DriveModel(null, SavedStateHandle())
            model.load(client)
            fail = true
            model.load(client)
            val state = model.listing
            assertTrue(state is LoadState.Failed)
            assertEquals("Down for a moment.", (state as LoadState.Failed).message)
            assertEquals(2, state.value?.rows?.size)
        }
}
