package software.rivi.workspace.features.drive

import androidx.compose.runtime.Composable
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.compose.composable
import androidx.navigation.toRoute
import kotlinx.serialization.Serializable

/** The Drive tab's start destination. */
@Serializable
data object DriveRoot

/** A folder's listing, pushed from its row, with the name the row showed (the title until the listing is in). */
@Serializable
data class DriveFolder(val id: String, val name: String)

/** A file's page, pushed from its row, with the name the row showed. */
@Serializable
data class DriveFile(val id: String, val name: String)

/** The Drive tab's destinations: the root in one of its views, and the folders and files it pushes. */
fun NavGraphBuilder.driveGraph(nav: NavHostController) {
    composable<DriveRoot> { DriveRootScreen(nav) }
    composable<DriveFolder> { entry ->
        val route = entry.toRoute<DriveFolder>()
        val model = viewModel { DriveModel(route.id, createSavedStateHandle()) }
        DriveListingScreen(model, nav, fallbackTitle = route.name)
    }
    composable<DriveFile> { entry ->
        val route = entry.toRoute<DriveFile>()
        val model = viewModel { DriveNodeModel(route.id) }
        DriveNodeScreen(model, nav, fallbackTitle = route.name)
    }
}

/**
 * Drive: My Drive and its other views, picked from the title's menu. While a listing the person may write to shows, it
 * tells `LocalCreateCenter.current.driveFolderId` its folder ("" for My Drive), so the create button adds there.
 */
@Composable
fun DriveRootScreen(nav: NavHostController) {
    val model = viewModel { DriveModel(null, createSavedStateHandle()) }
    DriveListingScreen(model, nav, fallbackTitle = null)
}
