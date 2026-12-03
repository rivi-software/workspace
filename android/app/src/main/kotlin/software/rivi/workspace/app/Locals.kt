package software.rivi.workspace.app

import androidx.compose.runtime.staticCompositionLocalOf
import software.rivi.workspace.kit.api.WorkspaceClient

/** The app's state; `MainActivity` provides its one `AppModel`. */
val LocalAppModel = staticCompositionLocalOf<AppModel> { error("No AppModel: compose under WorkspaceRoot") }

/** The client every feature talks through; a new one after a sign-in to another workspace. */
val LocalWorkspaceClient = staticCompositionLocalOf<WorkspaceClient> { error("No WorkspaceClient: compose under WorkspaceRoot") }

/** The tab a screen is in, which the create button makes things for; `MainScreen` sets it on each tab. */
val LocalAppTab = staticCompositionLocalOf { AppTab.Mail }

/** Between the create buttons and `CreateFlows`; `MainScreen` provides it. */
val LocalCreateCenter = staticCompositionLocalOf<CreateCenter> { error("No CreateCenter: compose under MainScreen") }

/** The tabs and the full-screen overlays (the Assistant, Settings); `MainScreen` provides it. */
val LocalMainScreen = staticCompositionLocalOf<MainScreenState> { error("No MainScreenState: compose under MainScreen") }
